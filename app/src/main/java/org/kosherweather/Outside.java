package org.kosherweather;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.icu.util.HebrewCalendar;
import android.icu.util.TimeZone;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

/** What the app shows outside its own screen: the home screen widget and the morning notification. */
final class Outside {
    private static final String CHANNEL = "morning";

    private Outside() { }

    /** The chosen place, or null. */
    private static Place place(Store s) {
        List<Place> all = s.places();
        long id = s.prefs.getLong("place", 0);
        for (Place p : all) if (p.id == id) return p;
        return all.isEmpty() ? null : all.get(0);
    }

    private static Sources.Source source(Store s, Place p) {
        Sources.Source chosen = Sources.of(s.prefs.getString("source", "best"));
        return chosen.covers(p) ? chosen : Sources.ALL.get(0);
    }

    /**
     * The forecast for the chosen place, downloaded if the saved one is older than age. A receiver may take
     * only about 10 seconds, so after 8 the saved one has to do. Not on the main thread. May be null.
     */
    private static Forecast forecast(Context c, Store s, Place p, long age) {
        Sources.Source from = source(s, p);
        String key = p.key() + "_" + from.id;
        Forecast old = s.load(key);
        if (old != null && System.currentTimeMillis() - old.fetched < age) return old;
        Forecast[] got = {null};
        Thread t = new Thread(() -> {
            try {
                Forecast f = Sources.fetch(c, from, p, old);
                s.save(key, f);
                got[0] = f;
            } catch (Exception e) {
                // no connection: the saved one
            }
        });
        t.start();
        try {
            t.join(8000);
        } catch (InterruptedException e) {
            // the saved one
        }
        return got[0] != null ? got[0] : old;
    }

    private static PendingIntent open(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, WeatherActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    // --- the widget

    public static final class Widget extends AppWidgetProvider {
        @Override
        public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
            draw(c);
            PendingResult result = goAsync();
            new Thread(() -> {
                try {
                    Store s = new Store(c);
                    Place p = place(s);
                    if (p != null) {
                        forecast(c, s, p, 25 * 60_000L);
                        draw(c);
                    }
                } finally {
                    if (result != null) result.finish();
                }
            }).start();
        }
    }

    /** Draws every widget from the saved forecast. */
    static void draw(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;      // a phone without widgets
        ComponentName name = new ComponentName(c, Widget.class);
        if (m.getAppWidgetIds(name).length > 0) m.updateAppWidget(name, widget(c));
    }

    static RemoteViews widget(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setOnClickPendingIntent(R.id.widget, open(c));
        Store s = new Store(c);
        Units u = new Units(c);
        Place p = place(s);
        Forecast f = p == null ? null : s.load(p.key() + "_" + source(s, p).id);
        long now = System.currentTimeMillis() / 1000;
        Forecast.Hour h = f == null ? null : f.current(now);
        Forecast.Day d = f == null || f.daysFrom(now).isEmpty() ? null : f.daysFrom(now).get(0);
        if (h == null && d == null) {
            v.setTextViewText(R.id.widget_temp, "");
            v.setTextViewText(R.id.widget_place, p == null ? "Kosher Weather" : p.name);
            v.setTextViewText(R.id.widget_sky, p == null ? "Open to choose a place" : "Open to update");
            v.setImageViewBitmap(R.id.widget_symbol, picture(c, Sky.PARTLY, false));
            return v;
        }
        int code = h != null && h.code != Sky.UNKNOWN ? h.code : d == null ? Sky.UNKNOWN : d.code;
        String sky = h != null && !h.sky().isEmpty() ? h.sky() : d == null ? "" : d.sky();
        v.setTextViewText(R.id.widget_temp, u.temp(h != null ? h.temp : Double.isNaN(d.high) ? d.low : d.high));
        v.setTextViewText(R.id.widget_place, p.name);
        v.setTextViewText(R.id.widget_sky, d == null ? sky : u.range(d.high, d.low) + " \u00b7 " + sky);
        v.setImageViewBitmap(R.id.widget_symbol, picture(c, code, h != null && h.night));
        return v;
    }

    private static Bitmap picture(Context c, int code, boolean night) {
        int size = Math.round(48 * c.getResources().getDisplayMetrics().density);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Symbol s = new Symbol(code, night);
        s.setBounds(0, 0, size, size);
        s.draw(new Canvas(b));
        return b;
    }

    // --- the morning notification. Pref "morning": minutes after midnight, or -1 for off

    public static final class Morning extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            schedule(c);        // the next one; after the phone was switched on or the app updated, that is all
            if (i.getAction() != null || restDay(LocalDate.now())) return;
            PendingResult result = goAsync();
            new Thread(() -> {
                try {
                    morning(c);
                } finally {
                    if (result != null) result.finish();
                }
            }).start();
        }
    }

    static void schedule(Context c) {
        AlarmManager m = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent p = PendingIntent.getBroadcast(c, 1, new Intent(c, Morning.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        m.cancel(p);
        int at = new Store(c).prefs.getInt("morning", -1);
        if (at < 0) return;
        LocalDateTime now = LocalDateTime.now(), next = LocalDate.now().atTime(LocalTime.of(at / 60, at % 60));
        // A minute's room, or an alarm that comes a moment early would come twice
        if (!next.isAfter(now.plusMinutes(1))) next = next.plusDays(1);
        m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), p);
    }

    /** Shabbos and Yom Tov (two days, as outside Israel): no notification. */
    static boolean restDay(LocalDate d) {
        if (d.getDayOfWeek().getValue() == 6) return true;
        HebrewCalendar h = new HebrewCalendar(TimeZone.GMT_ZONE);
        h.setTimeInMillis(d.toEpochDay() * 86_400_000L + 43_200_000L);
        int month = h.get(HebrewCalendar.MONTH), day = h.get(HebrewCalendar.DAY_OF_MONTH);
        switch (month) {
            case HebrewCalendar.TISHRI: return day <= 2 || day == 10 || day == 15 || day == 16 || day == 22 || day == 23;
            case HebrewCalendar.NISAN: return day == 15 || day == 16 || day == 21 || day == 22;
            case HebrewCalendar.SIVAN: return day == 6 || day == 7;
            default: return false;
        }
    }

    static void morning(Context c) {
        Store s = new Store(c);
        Place p = place(s);
        if (p == null) return;
        Forecast f = forecast(c, s, p, 30 * 60_000L);
        if (f == null) return;
        Units u = new Units(c);
        long now = System.currentTimeMillis() / 1000;
        Forecast.Day d = null;
        for (Forecast.Day x : f.days) if (x.date.equals(f.date(now))) d = x;
        if (d == null) return;      // the saved forecast is from too long ago
        String title = p.name + ": " + u.range(d.high, d.low) + (d.sky().isEmpty() ? "" : ", " + d.sky());
        StringBuilder text = new StringBuilder();
        String outlook = Advice.outlook(f, u, now);
        if (outlook != null) text.append(outlook);
        else if (!Double.isNaN(d.chance)) text.append("Rain ").append(Units.percent(d.chance));
        for (String w : f.warnings) text.append(text.length() > 0 ? "\n" : "").append("Warning: ").append(w);
        NotificationManager m = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        m.createNotificationChannel(new NotificationChannel(CHANNEL, "Morning forecast", NotificationManager.IMPORTANCE_DEFAULT));
        m.notify(1, new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_cloud).setContentTitle(title).setContentText(text.toString().split("\n")[0])
                .setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(open(c)).setAutoCancel(true).build());
        draw(c);
    }
}
