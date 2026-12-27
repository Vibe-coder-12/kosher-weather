package org.kosherweather;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/** The temperature as a line and the rain as bars, for about a day of hours. */
final class Graph extends View {
    private static final int LINE = 0xFFFFC83D, BAR = 0xFF3F7FC4, TEXT = 0xFFFFFFFF, DIM = 0xFFA8B4C4;
    private final List<Forecast.Hour> hours;
    private final ZoneId zone;
    private final Units units;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    Graph(Context c, List<Forecast.Hour> hours, ZoneId zone, Units units) {
        super(c);
        this.hours = hours;
        this.zone = zone;
        this.units = units;
        setContentDescription("Graph of the temperature and the rain");
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round(118 * getResources().getDisplayMetrics().density));
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float left = 12 * d, right = getWidth() - 12 * d, bottom = getHeight() - 16 * d, top = 20 * d;
        long from = hours.get(0).time;
        Forecast.Hour last = hours.get(hours.size() - 1);
        float each = (right - left) / Math.max(1, (last.time - from) / 3600f);
        double low = Double.NaN, high = Double.NaN;
        boolean chances = false;
        for (Forecast.Hour h : hours) {
            low = Forecast.min(low, h.temp);
            high = Forecast.max(high, h.temp);
            chances |= !Double.isNaN(h.chance);
        }
        double span = Math.max(4, high - low);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(BAR);
        for (Forecast.Hour h : hours) {
            // The chance of rain, or where a source gives only the amount: 4 mm in an hour is a full bar
            double part = chances ? h.chance / 100 : h.rain / h.hours / 4;
            if (!(part >= 0.02)) continue;
            float x = left + (h.time - from) / 3600f * each, half = Math.max(1, each * 0.38f);
            c.drawRect(x - half, bottom - (float) Math.min(1, part) * (bottom - top), x + half, bottom, paint);
        }

        Path line = new Path();
        boolean begun = false;
        for (Forecast.Hour h : hours) {
            if (Double.isNaN(h.temp)) continue;
            float x = left + (h.time - from) / 3600f * each, y = y(h.temp, low, span, top, bottom);
            if (begun) line.lineTo(x, y);
            else line.moveTo(x, y);
            begun = true;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.5f * d);
        paint.setColor(LINE);
        c.drawPath(line, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        for (Forecast.Hour h : hours) {
            if (Instant.ofEpochSecond(h.time).atZone(zone).getHour() % 4 != 0) continue;
            float x = left + (h.time - from) / 3600f * each;
            paint.setColor(DIM);
            paint.setTextSize(11 * d);
            c.drawText(units.hour(h.time, zone), x, getHeight() - 3 * d, paint);
            if (Double.isNaN(h.temp)) continue;
            float y = y(h.temp, low, span, top, bottom);
            paint.setColor(LINE);
            c.drawCircle(x, y, 3 * d, paint);
            paint.setColor(TEXT);
            paint.setTextSize(12 * d);
            paint.setFakeBoldText(true);
            c.drawText(units.temp(h.temp), x + 2 * d, y - 7 * d, paint);
            paint.setFakeBoldText(false);
        }
    }

    private static float y(double t, double low, double span, float top, float bottom) {
        return (float) (bottom - 14 * (bottom - top) / 90 - (t - low) / span * (bottom - top) * 0.8);
    }
}
