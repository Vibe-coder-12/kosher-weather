package org.kosherweather;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The one screen: the place at the top, five tabs, and the page. No pictures except the weather
 * symbols (Symbol), no links and no web pages.
 *
 * Keys: 2/8 or up/down move, 4/6 or left/right change tab (on one day's page: the day), OK/5 chooses, 1/3 previous/next place,
 * 0 updates, * chooses the source (on a saved place: move or remove it), # searches, Menu opens the
 * settings, Back goes back.
 */
public class WeatherActivity extends Activity {
    static final int BG = Color.rgb(0x12, 0x1A, 0x26);
    static final int CARD = Color.rgb(0x1F, 0x2B, 0x3D);
    private static final int ACCENT = Color.rgb(0x3D, 0x8B, 0xFD);
    private static final int LIGHT = Color.rgb(0x7F, 0xB5, 0xFF);
    private static final int TEXT = Color.WHITE;
    private static final int DIM = Color.rgb(0xA8, 0xB4, 0xC4);
    private static final int WARM = Color.rgb(0xFF, 0xC8, 0x3D);

    // The pages: the five tabs, then those that open over them
    static final int NOW = 0, HOURS = 1, DAYS = 2, COMPARE = 3, PLACES = 4, DAY = 5, DETAILS = 6, SOURCES = 7, SETTINGS = 8, SEARCH = 9, ABOUT = 10;
    private static final String[] TABS = {"Now", "Hours", "Days", "Compare", "Places"};

    /** A forecast this old is downloaded again when it is looked at. */
    private static final long STALE = 20 * 60_000L, COMPARE_STALE = 60 * 60_000L, RETRY = 2 * 60_000L;

    private Store store;
    private Units units;
    private GestureDetector swipes;
    private List<Place> places;
    private Place place;
    private Sources.Source source;
    private int page = NOW;
    private int tab = NOW;
    private LocalDate openDay;

    private TextView title, state;
    private final Button[] tabs = new Button[TABS.length];
    private View tabBar, sourceBar;
    private TextView sourceName;
    private EditText box;
    private ScrollView scroll;
    private LinearLayout list;

    /** Forecasts by place and source, and what happened to their downloads. */
    private final Map<String, Forecast> forecasts = new HashMap<>();
    private final Set<String> loading = new HashSet<>();
    private final Map<String, String> failed = new HashMap<>();
    private final Map<String, Long> tried = new HashMap<>();
    private boolean locating;
    private String locateProblem;

    private List<Place> found = new ArrayList<>();
    private String searchNote = "";
    private int searchNumber;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService background = Executors.newFixedThreadPool(4);
    private final ExecutorService searching = Executors.newSingleThreadExecutor();
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            update(false);
            draw(true);
            handler.postDelayed(this, 60_000);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        units = new Units(this);
        swipes = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent from, MotionEvent to, float vx, float vy) {
                if (page != DAY || from == null || to == null) return false;
                float x = to.getX() - from.getX(), y = to.getY() - from.getY();
                if (Math.abs(x) < dp(50) || Math.abs(x) < 1.5f * Math.abs(y)) return false;
                stepDay(x < 0 ? 1 : -1);
                return true;
            }
        });
        places = store.places();
        source = Sources.of(store.prefs.getString("source", "best"));
        long id = store.prefs.getLong("place", 0);
        for (Place p : places) if (p.id == id) place = p;
        if (place == null && !places.isEmpty()) place = places.get(0);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        build();
        open(NOW);
        background.execute(store::tidy);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (place != null && place.here()) locate(false);
        handler.removeCallbacks(tick);
        tick.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Outside.draw(this);
        handler.removeCallbacks(tick);      // nothing is downloaded while the app is not looked at
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        background.shutdown();
        searching.shutdown();
    }

    // --- the parts that stay

    private void build() {
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        root.setPadding(dp(6), dp(4), dp(6), 0);

        LinearLayout top = row();
        LinearLayout names = column();
        names.setPadding(dp(8), dp(2), dp(4), dp(2));
        title = text("", 18, TEXT, true);
        state = text("", 12, DIM, false);
        for (TextView t : new TextView[]{title, state}) {
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            names.addView(t);
        }
        names.setOnClickListener(v -> open(PLACES));
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(icon(R.drawable.ic_search, "Search", v -> open(SEARCH)), new LinearLayout.LayoutParams(dp(40), dp(40)));
        top.addView(icon(R.drawable.ic_refresh, "Update", v -> refresh()), new LinearLayout.LayoutParams(dp(40), dp(40)));
        top.addView(icon(R.drawable.ic_settings, "Settings", v -> open(SETTINGS)), new LinearLayout.LayoutParams(dp(40), dp(40)));
        root.addView(top);

        LinearLayout bar = row();
        bar.setBackground(round(CARD, 18));
        bar.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < TABS.length; i++) {
            final int t = i;
            Button b = new Button(this);
            b.setText(TABS[i]);
            b.setAllCaps(false);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            b.setSingleLine(true);
            b.setPadding(0, 0, 0, 0);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setStateListAnimator(null);
            b.setFocusable(false);      // the keys 4/6 and left/right change tab
            b.setOnClickListener(v -> open(t));
            tabs[i] = b;
            bar.addView(b, new LinearLayout.LayoutParams(0, dp(30), i == COMPARE ? 1.3f : 1));
        }
        tabBar = bar;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(3);
        root.addView(bar, lp);

        // The source, on every page with weather
        LinearLayout from = row();
        from.setBackground(selectable(10));
        from.setPadding(dp(12), dp(5), dp(12), dp(5));
        sourceName = line("", 13, TEXT, true);
        from.addView(sourceName, new LinearLayout.LayoutParams(0, -2, 1));
        from.addView(text("Change \u25be", 12, LIGHT, false));
        from.setFocusable(true);
        from.setFocusableInTouchMode(false);
        from.setOnClickListener(v -> open(SOURCES));
        sourceBar = from;
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(4);
        root.addView(from, lp);

        box = new EditText(this);
        box.setHint("Town, village or area");
        box.setSingleLine(true);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        box.setTextColor(TEXT);
        box.setHintTextColor(DIM);
        box.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.setBackground(selectable(8));
        box.setOnEditorActionListener((v, action, ev) -> {
            hideKeyboard();
            search(true);
            return true;
        });
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence t, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable t) {
                handler.removeCallbacks(searchNow);
                handler.postDelayed(searchNow, 300);
            }
        });
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(3);
        root.addView(box, lp);

        scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setFillViewport(false);
        list = column();
        list.setPadding(0, dp(4), 0, dp(8));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        // On keypad phones the system navigation bar wastes space: the physical keys do the same thing
        if (getResources().getConfiguration().keyboard == Configuration.KEYBOARD_12KEY) {
            getWindow().getDecorView().setSystemUiVisibility(
                getWindow().getDecorView().getSystemUiVisibility()
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    // --- moving between pages

    private void open(int to) {
        if (to == HOURS || to == NOW || to == DAYS || to == COMPARE || to == PLACES) tab = to;
        page = to;
        if (to == SEARCH) {
            box.setText("");
            found.clear();
            searchNote = "";
        } else {
            hideKeyboard();
        }
        update(false);
        draw(false);
        if (to == SEARCH) {
            box.requestFocus();
            InputMethodManager m = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            box.post(() -> m.showSoftInput(box, InputMethodManager.SHOW_IMPLICIT));
        }
    }

    private boolean back() {
        if (page == ABOUT) open(SETTINGS);
        else if (page > PLACES) open(tab);
        else if (page != NOW) open(NOW);
        else return false;
        return true;
    }

    @Override
    public void onBackPressed() {
        if (!back()) moveTaskToBack(true);
    }

    private void choosePlace(Place p) {
        place = p;
        store.prefs.edit().putLong("place", p.id).apply();
        if (p.here()) locate(false);
        open(NOW);
    }

    private void addPlace(Place p) {
        for (int i = 0; i < places.size(); i++) if (places.get(i).id == p.id) {
            places.set(i, p);
            store.places(places);
            choosePlace(p);
            return;
        }
        places.add(p.here() ? 0 : places.size(), p);
        store.places(places);
        choosePlace(p);
    }

    private void step(int by) {
        if (places.size() < 2 || page == SEARCH) return;
        place = places.get(Math.floorMod(places.indexOf(place) + by, places.size()));
        store.prefs.edit().putLong("place", place.id).apply();
        if (place.here()) locate(false);
        if (page == DAY) page = tab = DAYS;
        update(false);
        draw(false);
    }

    private void placeMenu(Place p) {
        int at = places.indexOf(p);
        if (at < 0) return;
        List<String> what = new ArrayList<>();
        if (at > 0) what.add("Move to the top");
        if (at > 0) what.add("Move up");
        if (at < places.size() - 1) what.add("Move down");
        what.add("Remove");
        new AlertDialog.Builder(this).setTitle(p.name).setItems(what.toArray(new String[0]), (d, i) -> {
            places.remove(p);
            switch (what.get(i)) {
                case "Move to the top": places.add(0, p); break;
                case "Move up": places.add(at - 1, p); break;
                case "Move down": places.add(at + 1, p); break;
                default:
                    if (p == place) place = places.isEmpty() ? null : places.get(0);
            }
            store.places(places);
            store.prefs.edit().putLong("place", place == null ? 0 : place.id).apply();
            update(false);
            draw(true);
        }).show();
    }

    // --- my location

    private void useMyLocation() {
        locateProblem = null;
        if (!Locator.allowed(this)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
            return;
        }
        locate(true);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request == 2) {
            if (results.length > 0 && results[0] != PackageManager.PERMISSION_GRANTED) {
                store.prefs.edit().putInt("morning", -1).apply();       // Android won't show it
                Outside.schedule(this);
                draw(true);
            }
            return;
        }
        for (int r : results) if (r == PackageManager.PERMISSION_GRANTED) {
            locate(true);
            return;
        }
        locateProblem = "The app is not allowed to see the location. You can allow it in the phone's settings, or search for your town.";
        draw(true);
    }

    /** add: it was asked for; otherwise it is only kept up to date. */
    private void locate(boolean add) {
        if (locating) return;
        if (!Locator.allowed(this) || !Locator.on(this)) {
            locateProblem = Locator.allowed(this) ? "Location is switched off on this phone." : "The app is not allowed to see the location.";
            draw(true);
            if (add && Locator.allowed(this)) askForLocation();
            return;
        }
        locateProblem = null;
        locating = true;
        draw(true);
        Locator.find(this, where -> {
            if (where == null) {
                locating = false;
                locateProblem = "Your location could not be found. Try near a window, or search for your town.";
                draw(true);
                return;
            }
            if (background.isShutdown()) return;
            background.execute(() -> {
                Place p;
                try {
                    p = Places.here(this, where.getLatitude(), where.getLongitude(), TimeZone.getDefault().getID());
                } catch (IOException e) {
                    p = new Place(Place.HERE, "My location", "", "", where.getLatitude(), where.getLongitude(), TimeZone.getDefault().getID());
                }
                final Place here = p;
                handler.post(() -> {
                    locating = false;
                    if (add) {
                        addPlace(here);
                        return;
                    }
                    for (int i = 0; i < places.size(); i++) if (places.get(i).here()) {
                        if (place == places.get(i)) place = here;
                        places.set(i, here);
                    }
                    store.places(places);
                    update(false);
                    draw(true);
                });
            });
        });
    }

    private void askForLocation() {
        new AlertDialog.Builder(this).setTitle("Location is off")
                .setMessage("Switch on location in the phone's settings, then come back and try again.")
                .setPositiveButton("Settings", (d, i) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                    } catch (ActivityNotFoundException e) {
                        // this phone has no such page
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    // --- downloading

    private static String key(Place p, Sources.Source s) {
        return p.key() + "_" + s.id;
    }

    /** The source used for a place: the chosen one, or Best match where the chosen one has no forecasts. */
    private Sources.Source sourceFor(Place p) {
        return source.covers(p) ? source : Sources.ALL.get(0);
    }

    private Forecast forecast(Place p, Sources.Source s) {
        String k = key(p, s);
        if (!forecasts.containsKey(k)) forecasts.put(k, store.load(k));
        return forecasts.get(k);
    }

    /** Downloads what the open page needs, if it is old (or in any case: now). */
    private void update(boolean now) {
        if (place == null) return;
        if (page == COMPARE) {
            for (Sources.Source s : Sources.ALL) if (s.covers(place)) download(place, s, now ? 0 : s == sourceFor(place) ? STALE : COMPARE_STALE);
        } else if (page == PLACES) {
            for (Place p : places) download(p, sourceFor(p), now ? 0 : p == place ? STALE : COMPARE_STALE);
        } else {
            download(place, sourceFor(place), now ? 0 : STALE);
        }
    }

    private void refresh() {
        if (place != null && place.here()) locate(false);
        update(true);
        draw(true);
    }

    private void download(Place p, Sources.Source s, long age) {
        String k = key(p, s);
        long time = System.currentTimeMillis();
        Forecast old = forecast(p, s);
        if (loading.contains(k) || background.isShutdown()) return;
        if (age > 0) {
            if (old != null && Math.abs(time - old.fetched) < age) return;
            Long last = tried.get(k);
            if (last != null && Math.abs(time - last) < RETRY) return;
        }
        loading.add(k);
        tried.put(k, time);
        background.execute(() -> {
            Forecast f = null;
            String problem = null;
            try {
                f = Sources.fetch(this, s, p, old);
                store.save(k, f);
            } catch (Net.Refused e) {
                problem = e.code == 404 || e.code == 400 ? "This source has no forecast here"
                        : e.code == 429 ? "This source is busy, try again later" : "This source did not answer properly";
            } catch (IOException e) {
                problem = "No connection";
            } catch (Exception e) {
                problem = "This source's answer could not be read";
            }
            final Forecast got = f;
            final String why = problem;
            handler.post(() -> {
                loading.remove(k);
                if (got != null) {
                    forecasts.put(k, got);
                    failed.remove(k);
                } else {
                    failed.put(k, why);
                }
                draw(true);
            });
        });
    }

    // --- searching

    private final Runnable searchNow = () -> search(false);

    /** all: also at Open-Meteo, for smaller places; otherwise only in the app's own list. */
    private void search(boolean all) {
        handler.removeCallbacks(searchNow);
        if (page != SEARCH) return;
        String typed = box.getText().toString().trim();
        int number = ++searchNumber;
        if (typed.length() < 2) {
            found.clear();
            searchNote = "";
            draw(true);
            return;
        }
        if (all) {
            searchNote = "Searching for more\u2026";
            draw(true);
        }
        searching.execute(() -> {
            List<Place> got;
            String note = "";
            try {
                got = Places.search(this, typed, 30);
            } catch (IOException e) {
                got = new ArrayList<>();
                note = "The list of places could not be read";
            }
            if (all) {
                try {
                    for (Place p : Places.online(typed)) {
                        boolean known = false;
                        for (Place g : got) if (g.id == p.id || g.name.equals(p.name) && Math.abs(g.lat - p.lat) + Math.abs(g.lon - p.lon) < 0.05) known = true;
                        if (!known) got.add(p);
                    }
                    if (got.isEmpty()) note = "Nothing found. Try another spelling, or a town nearby.";
                } catch (Exception e) {
                    note = "No connection: only the app's own list was searched";
                }
            }
            final List<Place> places = got;
            final String say = note;
            handler.post(() -> {
                if (number != searchNumber) return;
                found = places;
                searchNote = say;
                if (page == SEARCH) draw(true);
            });
        });
    }

    // --- drawing the page

    /** keep: stay at the same row and scroll. */
    private void draw(boolean keep) {
        int row = list.indexOfChild(list.getFocusedChild()), y = scroll.getScrollY();
        box.setVisibility(page == SEARCH ? View.VISIBLE : View.GONE);
        tabBar.setVisibility(page == SEARCH ? View.GONE : View.VISIBLE);
        for (int i = 0; i < tabs.length; i++) {
            boolean on = i == page || page == DAY && i == DAYS || page == DETAILS && i == NOW;
            tabs[i].setTextColor(on ? TEXT : DIM);
            tabs[i].setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
            tabs[i].setBackground(on ? round(ACCENT, 15) : new ColorDrawable(Color.TRANSPARENT));
        }
        sourceBar.setVisibility(page <= DETAILS && place != null ? View.VISIBLE : View.GONE);
        header();
        // Without this the search box would take the selection while the rows are changed
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        boolean typing = box.hasFocus() && page == SEARCH, onSource = keep && sourceBar.hasFocus();
        list.removeAllViews();
        if (page == SEARCH) drawSearch();
        else if (page == SETTINGS) drawSettings();
        else if (page == SOURCES) drawSources();
        else if (page == ABOUT) drawAbout();
        else if (page == PLACES) drawPlaces();
        else if (place == null) drawWelcome();
        else if (page == COMPARE) drawCompare();
        else drawForecast();
        if (typing || onSource) return;
        View to = keep && row >= 0 && row < list.getChildCount() ? list.getChildAt(row) : null;
        if (to == null || !to.isFocusable()) to = firstRow();
        if (page == SOURCES && !keep) to = list.getChildAt(Sources.ALL.indexOf(source));
        if (to != null) to.requestFocus();
        if (page == SOURCES && !keep) {
            final View chosen = to;
            list.post(() -> select(chosen));
            return;
        }
        final int back = keep ? y : 0;
        scroll.scrollTo(0, back);
        scroll.post(() -> scroll.scrollTo(0, back));
    }

    private View firstRow() {
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i).isFocusable()) return list.getChildAt(i);
        return null;
    }

    private void header() {
        if (page == SEARCH || page == SETTINGS || page == SOURCES || page == ABOUT) {
            title.setText(page == SEARCH ? "Search for a place" : page == SETTINGS ? "Settings" : page == SOURCES ? "Choose the source" : "About the sources");
            state.setText(page == SEARCH ? "English or Hebrew" : "Back returns to the weather");
            return;
        }
        if (place == null) {
            title.setText("Kosher Weather");
            state.setText("No place chosen yet");
            return;
        }
        title.setText(place.name);
        Sources.Source s = sourceFor(place);
        String k = key(place, s);
        Forecast f = forecast(place, s);
        sourceName.setText(s.id.equals("best") ? "Best match: " + Sources.bestIs(place) : "Source: " + s.name);
        String line = place.here() ? "My location" : place.region.isEmpty() || place.country.equals("PS") ? place.where() : place.region;
        if (locating) line = "Finding your location\u2026";
        else if (loading.contains(k)) line += " \u00b7 updating\u2026";
        else if (failed.containsKey(k)) line = failed.get(k) + (f == null ? "" : " \u00b7 from " + when(f.fetched));
        else if (f != null) line = "Updated " + when(f.fetched) + (line.isEmpty() ? "" : " \u00b7 " + line);
        state.setText(line);
        state.setTextColor(failed.containsKey(k) && !loading.contains(k) ? WARM : DIM);
    }

    private String when(long millis) {
        ZoneId z = ZoneId.systemDefault();
        LocalDate d = Instant.ofEpochMilli(millis).atZone(z).toLocalDate();
        String t = clock(millis / 1000, z);
        return d.equals(LocalDate.now(z)) ? t : dayName(d) + " " + t;
    }

    private void drawWelcome() {
        LinearLayout c = column();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(12), dp(14), dp(12), dp(10));
        c.addView(symbol(Sky.PARTLY, false, 64));
        TextView t = text("Where would you like the weather for?", 16, TEXT, true);
        t.setGravity(Gravity.CENTER);
        c.addView(t);
        list.addView(c);
        myLocationRow();
        add(action("Search for a place", "170,000 towns, also without internet", v -> open(SEARCH)));
        add(action("Choose the source", "Now: " + source.name, v -> open(SOURCES)));
    }

    private void myLocationRow() {
        String under = locating ? "Finding it\u2026 this can take up to a minute" : locateProblem != null ? locateProblem : "Follows the phone";
        add(action("Use my location", under, v -> useMyLocation()));
    }

    private void drawForecast() {
        Sources.Source s = sourceFor(place);
        Forecast f = forecast(place, s);
        long now = System.currentTimeMillis() / 1000;
        if (s != source) note(source.name + " has no forecasts for this place, so this is " + s.name + ".");
        if (f == null) {
            String k = key(place, s);
            if (failed.containsKey(k) && !loading.contains(k)) {
                add(action("Try again", failed.get(k), v -> refresh()));
                add(action("Choose another source", "Now: " + s.name, v -> open(SOURCES)));
            } else {
                note("Getting the weather\u2026");
            }
            return;
        }
        if (page == NOW) drawNow(f, s, now);
        else if (page == HOURS) drawHours(f, now);
        else if (page == DETAILS) drawDetails(f, now);
        else if (page == DAYS) drawDays(f, now);
        else drawDay(f, now);
    }

    private void drawNow(Forecast f, Sources.Source s, long now) {
        Forecast.Hour h = f.current(now);
        List<Forecast.Day> days = f.daysFrom(now);
        LocalDate today = f.date(now);
        Forecast.Day day = days.isEmpty() || !days.get(0).date.equals(today) ? null : days.get(0);
        if (h == null && day == null) {
            note("This saved forecast is too old. It will update when there is a connection.");
            return;
        }
        for (String w : f.warnings) {
            TextView t = text("\u26A0 " + w, 14, WARM, true);
            t.setPadding(dp(12), dp(8), dp(12), dp(8));
            t.setBackground(selectable(10));
            add(t);
        }

        LinearLayout card = card();
        LinearLayout top = row();
        boolean night = h != null ? h.night : Sun.night(now, place.lat, place.lon);
        int code = h != null && h.code != Sky.UNKNOWN ? h.code : day == null ? Sky.UNKNOWN : day.code;
        top.addView(symbol(code, night, 76));
        LinearLayout right = column();
        right.setPadding(dp(10), 0, 0, 0);
        right.addView(text(h != null ? temp(h.temp) : range(day), h != null ? 40 : 28, TEXT, true));
        String sky = h != null && !h.sky().isEmpty() ? h.sky() : day == null ? "" : day.sky();
        right.addView(text(sky, 16, TEXT, false));
        if (h != null && day != null) right.addView(text(range(day), 14, DIM, false));
        top.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(top);
        String outlook = Advice.outlook(f, units, now);
        if (outlook != null) {
            TextView t = text(outlook, 14, LIGHT, true);
            t.setPadding(dp(2), dp(6), 0, 0);
            card.addView(t);
        }
        add(card);

        List<String[]> facts = new ArrayList<>();
        if (h != null) {
            fact(facts, "Feels like", temp(h.feels));
            double chance = Double.isNaN(h.chance) && day != null ? day.chance : h.chance;
            fact(facts, Double.isNaN(h.chance) ? "Rain today" : "Rain chance", percent(chance));
            fact(facts, "Wind", wind(h.wind, h.from));
            fact(facts, "Gusts", wind(h.gust, Double.NaN));
            fact(facts, "Humidity", percent(h.humidity));
            fact(facts, "Pressure", Double.isNaN(h.pressure) ? "" : Math.round(h.pressure) + " mb");
        } else {
            fact(facts, "Rain chance", percent(day.chance));
            fact(facts, "Wind", wind(day.wind, day.from));
        }
        if (day != null) fact(facts, "Rain today", rain(day.rain));
        if (day != null) fact(facts, "Highest UV", uv(day.uv));
        sun(facts, today, f.zone);
        facts(facts);

        add(action("More details", "Rain, wind, air, sun and moon", v -> open(DETAILS)));

        // The next hours, without leaving the page
        List<Forecast.Hour> hours = f.from(now);
        if (hours.size() > 3) {
            LinearLayout next = card();
            next.setOrientation(LinearLayout.HORIZONTAL);
            next.setPadding(dp(2), dp(6), dp(2), dp(6));
            for (int i = 1; i <= 5 && i * 2 < hours.size() + 1; i++) {
                Forecast.Hour x = hours.get(Math.min(i * 2 - 1, hours.size() - 1));
                LinearLayout c = column();
                c.setGravity(Gravity.CENTER_HORIZONTAL);
                c.addView(text(clock(x.time, f.zone), 12, DIM, false), wrap());
                c.addView(symbol(x.code, x.night, 28));
                c.addView(text(temp(x.temp), 14, TEXT, true), wrap());
                next.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
            }
            next.setOnClickListener(v -> open(HOURS));
            add(next);
        }
        if (f.town != null) note(s.name + " gives this for " + f.town + ", the nearest place it has.");
    }

    /** Everything the source gives about now, and what the coming hours add to it. */
    private void drawDetails(Forecast f, long now) {
        Forecast.Hour h = f.current(now);
        LocalDate today = f.date(now);
        Forecast.Day day = null;
        for (Forecast.Day d : f.days) if (d.date.equals(today)) day = d;
        List<Forecast.Hour> left = f.from(now);
        // A measurement says less than the forecast for the hour: fill in from that
        Forecast.Hour hour = left.isEmpty() ? null : left.get(0);
        if (h == null) h = hour;
        Forecast.Hour[] x = Advice.extremes(f, now, 24);

        List<String[]> facts = new ArrayList<>();
        if (h != null) {
            fact(facts, "Now", temp(h.temp));
            fact(facts, "Feels like", temp(h.feels));
            fact(facts, "Dew point", temp(Double.isNaN(h.dew) ? Advice.dew(h.temp, h.humidity) : h.dew));
        }
        section("Temperature", facts);
        if (left.size() >= 12) {
            fact(facts, "Warmest", at(f, x[0], temp(x[0] == null ? Double.NaN : x[0].temp)));
            fact(facts, "Coldest", at(f, x[1], temp(x[1] == null ? Double.NaN : x[1].temp)));
            section("Next 24 hours", facts);
        }

        if (hour != null) {
            fact(facts, "Chance this hour", hour.hours == 1 ? percent(hour.chance) : "");
            fact(facts, "This hour", hour.hours == 1 ? rain(hour.rain) : "");
            for (int n : new int[]{3, 12, 24}) {
                double[] fall = Advice.falling(f, now, n);
                fact(facts, "Next " + n + " hours", join(percent(fall[1]), rain(fall[0])));
            }
            double snow = Advice.falling(f, now, 24)[2];
            if (snow >= 0.05) fact(facts, "Snow, next 24 hours", units.snow(snow));
            if (hour.lying >= 0.5) fact(facts, "Snow on the ground", units.snow(hour.lying));
        } else if (day != null) {
            fact(facts, "Chance today", percent(day.chance));
            fact(facts, "Today", rain(day.rain));
        }
        section("Rain", facts);

        if (h != null) {
            fact(facts, "Speed", wind(h.wind, h.from));
            fact(facts, "Strength", Advice.wind(h.wind));
            fact(facts, "Gusts", wind(h.gust, Double.NaN));
            if (x[2] != null && left.size() >= 12) fact(facts, "Strongest in 24 hours", at(f, x[2], wind(Advice.strength(x[2]), Double.NaN)));
        }
        section("Wind", facts);

        if (h != null) {
            fact(facts, "Humidity", percent(h.humidity));
            fact(facts, "Cloud cover", percent(h.cloud));
            String way = Advice.pressure(f, now);
            fact(facts, "Pressure", Double.isNaN(h.pressure) ? "" : Math.round(h.pressure) + " mb" + (way.isEmpty() ? "" : ", " + way));
            fact(facts, "Visibility", h.seen != null ? h.seen : units.far(h.sight));
        }
        section("Air", facts);

        sun(facts, today, f.zone);
        long[] t = Sun.times(today, place.lat, place.lon);
        if (t != null) fact(facts, "Length of day", Units.length(t[1] - t[0]));
        if (day != null) fact(facts, "Sunshine today", Double.isNaN(day.shine) ? "" : Units.length(Math.round(day.shine)));
        if (h != null) fact(facts, "UV now", uv(h.uv));
        if (day != null) fact(facts, "Highest UV today", uv(day.uv));
        fact(facts, "Moon", Advice.moon(now));
        section("Sun and moon", facts);
        note("Each source gives different details. What " + sourceFor(place).name + " doesn't give is left out.");
    }

    /** "12° at 14:00". */
    private String at(Forecast f, Forecast.Hour h, String what) {
        return h == null || what.isEmpty() ? "" : what + " at " + clock(h.time, f.zone);
    }

    /** A heading and its card, if there is anything to put in it; empties the list for the next one. */
    private void section(String name, List<String[]> facts) {
        if (facts.isEmpty()) return;
        heading(name);
        facts(facts);
        facts.clear();
    }

    /** Parts of a day side by side. */
    private void parts(String name, List<Advice.Part> all) {
        LinearLayout c = card();
        c.setPadding(dp(4), dp(6), dp(4), dp(6));
        if (name != null) {
            TextView t = text(name, 13, LIGHT, true);
            t.setPadding(dp(6), 0, 0, dp(4));
            c.addView(t);
        }
        LinearLayout r = row();
        for (Advice.Part p : all) {
            LinearLayout one = column();
            one.setGravity(Gravity.CENTER_HORIZONTAL);
            one.addView(text(p.name, 12, DIM, false), wrap());
            one.addView(symbol(p.code, p.name.contains("ight"), 30));
            boolean same = temp(p.high).equals(temp(p.low));
            one.addView(text(same ? temp(p.high) : temp(p.high) + " / " + temp(p.low), 14, TEXT, true), wrap());
            one.addView(text(!Double.isNaN(p.chance) ? "rain " + percent(p.chance) : Double.isNaN(p.rain) ? "" : rain(p.rain), 11, LIGHT, false), wrap());
            r.addView(one, new LinearLayout.LayoutParams(0, -2, 1));
        }
        c.addView(r);
        add(c);
    }

    /** The graph of these hours, if there are enough of them. */
    private void graph(List<Forecast.Hour> hours, ZoneId zone) {
        if (hours.size() < 6) return;
        LinearLayout c = card();
        c.setPadding(dp(4), dp(6), dp(4), dp(4));
        boolean chances = false;
        for (Forecast.Hour h : hours) chances |= !Double.isNaN(h.chance);
        TextView t = text("Yellow: temperature \u00b7 Blue: " + (chances ? "chance of rain" : "rain"), 11, DIM, false);
        t.setPadding(dp(6), 0, 0, 0);
        c.addView(t);
        c.addView(new Graph(this, hours, zone, units));
        add(c);
    }

    private void drawHours(Forecast f, long now) {
        List<Forecast.Hour> hours = f.from(now);
        if (hours.isEmpty()) {
            noHours();
            return;
        }
        List<Forecast.Hour> next = new ArrayList<>();
        for (Forecast.Hour h : hours) if (h.time <= now + 24 * 3600) next.add(h);
        graph(next, f.zone);
        LocalDate day = null;
        for (Forecast.Hour h : hours) {
            if (h.time > now + 72 * 3600) break;
            LocalDate d = f.date(h.time);
            if (!d.equals(day)) heading(dayName(d, f.date(now)));
            day = d;
            hour(f, h);
        }
    }

    private void noHours() {
        note(sourceFor(place).name + " doesn't give the weather hour by hour in this app.");
        add(action("Choose another source", "Best match, Met Office and Yr do", v -> open(SOURCES)));
    }

    private void hour(Forecast f, Forecast.Hour h) {
        LinearLayout r = card();
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(8), dp(4), dp(8), dp(4));
        r.addView(text(clock(h.time, f.zone), 14, DIM, true), new LinearLayout.LayoutParams(dp(units.twelve() ? 58 : 44), -2));
        r.addView(symbol(h.code, h.night, 32));
        TextView t = text(temp(h.temp), 18, TEXT, true);
        t.setGravity(Gravity.CENTER);
        r.addView(t, new LinearLayout.LayoutParams(dp(48), -2));
        LinearLayout more = column();
        more.addView(line(h.sky(), 13, TEXT));
        List<String> parts = new ArrayList<>();
        if (!Double.isNaN(h.chance)) parts.add("Rain " + percent(h.chance));
        if (h.rain >= 0.05) parts.add(rain(h.rain));
        String w = wind(h.wind, h.from);
        if (!w.isEmpty()) parts.add(w);
        more.addView(line(TextUtils.join(" \u00b7 ", parts), 11, DIM));
        r.addView(more, new LinearLayout.LayoutParams(0, -2, 1));
        add(r);
    }

    private void drawDays(Forecast f, long now) {
        LocalDate today = f.date(now);
        List<Forecast.Day> days = f.daysFrom(now);
        if (days.isEmpty()) note("This saved forecast is too old. It will update when there is a connection.");
        for (Forecast.Day d : days) {
            LinearLayout r = card();
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(10), dp(6), dp(10), dp(6));
            LinearLayout left = column();
            left.addView(line(dayName(d.date, today), 15, TEXT, true));
            left.addView(line(date(d.date), 11, DIM));
            left.addView(line(join(d.sky(), Double.isNaN(d.chance) ? d.rain >= 0.1 ? rain(d.rain) : "" : "rain " + percent(d.chance)), 12, LIGHT));
            r.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
            r.addView(symbol(d.code, false, 38));
            LinearLayout temps = column();
            temps.setGravity(Gravity.END);
            temps.addView(text(temp(d.high), 18, TEXT, true), wrap());
            temps.addView(text(temp(d.low), 14, DIM, false), wrap());
            r.addView(temps, new LinearLayout.LayoutParams(dp(48), -2));
            r.setOnClickListener(v -> {
                openDay = d.date;
                open(DAY);
            });
            add(r);
        }
        if (f.town != null) note(sourceFor(place).name + " gives this for " + f.town + ", the nearest place it has.");
    }

    private void drawDay(Forecast f, long now) {
        // The day's name, with an arrow on each side
        List<Forecast.Day> days = f.daysFrom(now);
        int at = -1;
        for (int i = 0; i < days.size(); i++) if (days.get(i).date.equals(openDay)) at = i;
        LinearLayout bar = row();
        bar.addView(arrow("\u2039", "The day before", at > 0, -1), new LinearLayout.LayoutParams(dp(52), dp(38)));
        TextView name = line(dayName(openDay, f.date(now)) + ", " + date(openDay), 16, LIGHT, true);
        name.setGravity(Gravity.CENTER);
        bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(arrow("\u203a", "The day after", at >= 0 && at < days.size() - 1, 1), new LinearLayout.LayoutParams(dp(52), dp(38)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(4);
        list.addView(bar, lp);
        for (Forecast.Day d : f.days) if (d.date.equals(openDay)) {
            LinearLayout card = card();
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.addView(symbol(d.code, false, 52));
            LinearLayout right = column();
            right.setPadding(dp(10), 0, 0, 0);
            right.addView(text(range(d), 20, TEXT, true));
            right.addView(text(d.sky(), 15, TEXT, false));
            card.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
            add(card);
            List<String[]> facts = new ArrayList<>();
            fact(facts, "Rain chance", percent(d.chance));
            fact(facts, "Rain", rain(d.rain));
            fact(facts, "Strongest wind", wind(d.wind, d.from));
            fact(facts, "Gusts", wind(d.gust, Double.NaN));
            fact(facts, "Highest UV", uv(d.uv));
            sun(facts, openDay, f.zone);
            facts(facts);
        }
        List<Forecast.Hour> hours = new ArrayList<>();
        for (Forecast.Hour h : f.from(now)) if (f.date(h.time).equals(openDay)) hours.add(h);
        List<Advice.Part> parts = Advice.parts(f, openDay, now);
        if (parts.size() > 1) parts(null, parts);
        graph(hours, f.zone);
        for (Forecast.Hour h : hours) hour(f, h);
    }

    private View arrow(String sign, String what, boolean on, int by) {
        TextView t = text(sign, 26, on ? TEXT : Color.rgb(0x4A, 0x56, 0x68), true);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setBackground(round(CARD, 10));
        t.setContentDescription(what);
        if (on) t.setOnClickListener(v -> stepDay(by));
        return t;
    }

    /** To the day before or after, on the page of one day. */
    private void stepDay(int by) {
        Forecast f = page == DAY && place != null ? forecast(place, sourceFor(place)) : null;
        if (f == null) return;
        LocalDate to = openDay.plusDays(by);
        for (Forecast.Day d : f.daysFrom(System.currentTimeMillis() / 1000)) if (d.date.equals(to)) {
            openDay = to;
            draw(false);
            return;
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (swipes.onTouchEvent(e)) e.setAction(MotionEvent.ACTION_CANCEL);     // a swipe doesn't also press what is under it
        return super.dispatchTouchEvent(e);
    }

    private void drawCompare() {
        long now = System.currentTimeMillis() / 1000;
        LocalDate today = LocalDate.now(ZoneId.of(place.zone));
        for (int i = 0; i < 3; i++) {
            LocalDate d = today.plusDays(i);
            heading(dayName(d, today) + " \u00b7 what each source says");
            for (Sources.Source s : Sources.ALL) {
                if (!s.covers(place)) continue;
                Forecast f = forecast(place, s);
                Forecast.Day day = null;
                if (f != null) for (Forecast.Day x : f.days) if (x.date.equals(d)) day = x;
                LinearLayout r = card();
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(dp(10), dp(4), dp(10), dp(4));
                boolean chosen = s == sourceFor(place);
                TextView name = line(s.name, 14, chosen ? LIGHT : TEXT);
                if (chosen) name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                r.addView(name, new LinearLayout.LayoutParams(0, -2, 1.25f));
                String k = key(place, s);
                if (day == null) {
                    r.setMinimumHeight(dp(38));
                    r.addView(line(loading.contains(k) ? "\u2026" : failed.containsKey(k) ? failed.get(k) : "\u2013", 12, DIM), new LinearLayout.LayoutParams(0, -2, 1.5f));
                } else {
                    r.addView(symbol(day.code, false, 30));
                    TextView t = text(range(day), 14, TEXT, true);
                    t.setGravity(Gravity.CENTER);
                    r.addView(t, new LinearLayout.LayoutParams(dp(78), -2));
                    TextView w = text(!Double.isNaN(day.chance) ? percent(day.chance) : rain(day.rain), 12, LIGHT, false);
                    w.setGravity(Gravity.END);
                    r.addView(w, new LinearLayout.LayoutParams(dp(48), -2));
                }
                r.setOnClickListener(v -> chooseSource(s));
                add(r);
            }
        }
        note("The last number is the chance of rain, or how much rain where a source gives only that. In the evening some sources count only what is left of today. Choose a line to use that source.");
    }

    private void drawPlaces() {
        long now = System.currentTimeMillis() / 1000;
        boolean here = false;
        for (Place p : places) {
            here |= p.here();
            LinearLayout r = card();
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(10), dp(5), dp(10), dp(5));
            LinearLayout left = column();
            left.addView(line(p.name, 16, p == place ? LIGHT : TEXT, true));
            left.addView(line(p.here() ? "My location" : p.where(), 12, DIM));
            r.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
            Forecast f = forecast(p, sourceFor(p));
            Forecast.Hour h = f == null ? null : f.current(now);
            Forecast.Day d = f == null || f.daysFrom(now).isEmpty() ? null : f.daysFrom(now).get(0);
            if (h != null || d != null) {
                r.addView(symbol(h != null && h.code != Sky.UNKNOWN ? h.code : d == null ? Sky.UNKNOWN : d.code, h != null && h.night, 34));
                TextView t = text(temp(h != null ? h.temp : d.high), 20, TEXT, true);
                t.setGravity(Gravity.END);
                r.addView(t, new LinearLayout.LayoutParams(dp(54), -2));
            }
            r.setTag(p);
            r.setOnClickListener(v -> choosePlace(p));
            r.setOnLongClickListener(v -> {
                placeMenu(p);
                return true;
            });
            add(r);
        }
        if (!here) myLocationRow();
        else if (locateProblem != null) note(locateProblem);
        add(action("Add a place", "Search for a town", v -> open(SEARCH)));
        if (!places.isEmpty()) note("Hold a place, or press * on it, to move or remove it. Keys 1 and 3 change place from any page.");
    }

    private void drawSearch() {
        String typed = box.getText().toString().trim();
        if (typed.length() < 2) {
            myLocationRow();
            return;
        }
        for (Place p : found) add(action(p.name, p.where(), v -> addPlace(p)));
        if (!searchNote.isEmpty()) note(searchNote);
        else add(action("Search for more", "Smaller places, needs internet", v -> search(true)));
    }

    private void drawSources() {
        for (Sources.Source s : Sources.ALL) {
            boolean no = place != null && !s.covers(place);
            add(action((s == source ? "\u2713 " : "") + s.name, no ? "US places only" : s.id.equals("best") && place != null ? "For " + place.name + ": " + Sources.bestIs(place) : s.about, v -> chooseSource(s)));
        }
        add(action("About the sources", "Who makes the forecasts", v -> open(ABOUT)));
    }

    private void chooseSource(Sources.Source s) {
        source = s;
        store.prefs.edit().putString("source", s.id).apply();
        Outside.draw(this);
        open(tab == PLACES || tab == COMPARE ? NOW : tab);      // back to the page it was changed from
    }

    private void drawSettings() {
        add(action("Source", source.name, v -> open(SOURCES)));
        setting("Temperature", "fahrenheit", units.fahrenheit(), "\u00b0F", "\u00b0C");
        setting("Wind", "mph", units.mph(), "miles an hour", "km an hour");
        setting("Rain", "inches", units.inches(), "inches", "millimetres");
        setting("Clock", "twelve", units.twelve(), "12 hours (3 pm)", "24 hours (15:00)");
        int at = store.prefs.getInt("morning", -1);
        add(action("Morning notification", at < 0 ? "Off" : "Every day about " + time(at) + ", not on Shabbos or Yom Tov", v -> chooseMorning()));
        add(action("About the sources", "Who makes the forecasts", v -> open(ABOUT)));
        note("There is also a widget: hold an empty spot on the phone's home screen and choose Widgets, if your phone has them.");
        heading("Keys");
        note("2 8 or up/down: move\n4 6 or left/right: change tab, or the day when one is open\n5 or OK: choose\n1 3: previous or next place\n0: update now\n*: choose the source\n#: search for a place\nMenu: these settings");
    }

    private String time(int minutes) {
        return clock(minutes * 60L, java.time.ZoneOffset.UTC);
    }

    private void chooseMorning() {
        int[] times = {-1, 330, 360, 390, 420, 450, 480, 510, 540};
        String[] names = new String[times.length];
        for (int i = 0; i < times.length; i++) names[i] = times[i] < 0 ? "Off" : time(times[i]);
        new AlertDialog.Builder(this).setTitle("Morning notification").setItems(names, (d, i) -> {
            store.prefs.edit().putInt("morning", times[i]).apply();
            Outside.schedule(this);
            if (times[i] >= 0 && android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
            }
            draw(true);
        }).show();
    }

    private void setting(String name, String pref, boolean on, String yes, String no) {
        add(action(name, on ? yes : no, v -> {
            store.prefs.edit().putBoolean(pref, !on).apply();
            draw(true);
        }));
    }

    private void drawAbout() {
        about("BBC Weather", "From the BBC's public weather feeds. \u00a9 BBC. This app is not made or approved by the BBC. It gives three days, and the last measurement near the place.");
        about("Yr (Norway)", "Data from MET Norway, the Norwegian Meteorological Institute. Licence CC BY 4.0. The figures for each day are worked out by this app from the hours.");
        about("US Weather Service", "From the National Weather Service (NOAA), with its official warnings. US places only.");
        about("Met Office, ECMWF, NOAA GFS, DWD, Canada, Best match", "These services' own computer forecasts, delivered by Open-Meteo.com. Licence CC BY 4.0; Met Office data CC BY-SA 4.0, \u00a9 Crown copyright. They can differ a little from what the services show on their own sites. Best match lets Open-Meteo choose; it puts together several, and the one named beside it comes first in that country.");
        about("Places", "From GeoNames. Licence CC BY 4.0.");
        about("Your location", "Stays on the phone, except that the weather services are asked about a point rounded to about 1 km.");
        about("Sunrise and sunset", "Worked out by this app and only approximate. Do not use them for zmanim.");
    }

    private void about(String name, String what) {
        LinearLayout c = card();
        c.addView(text(name, 15, TEXT, true));
        c.addView(text(what, 13, DIM, false));
        add(c);
    }

    // --- how things are written

    private String temp(double c) {
        return units.temp(c);
    }

    private String range(Forecast.Day d) {
        return units.range(d.high, d.low);
    }

    private static String percent(double v) {
        return Units.percent(v);
    }

    private String wind(double kmh, double from) {
        return units.wind(kmh, from);
    }

    private String rain(double mm) {
        return units.rain(mm);
    }

    private static String uv(double v) {
        if (Double.isNaN(v)) return "";
        long n = Math.round(v);
        return n + (n < 3 ? " low" : n < 6 ? " medium" : n < 8 ? " high" : " very high");
    }

    private String clock(long time, ZoneId zone) {
        return units.clock(time, zone);
    }

    private static String dayName(LocalDate d) {
        return d.getDayOfWeek().getValue() == 6 ? "Shabbos" : d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }

    private static String dayName(LocalDate d, LocalDate today) {
        return d.equals(today) ? "Today" : d.equals(today.plusDays(1)) ? "Tomorrow" : dayName(d);
    }

    private static String date(LocalDate d) {
        return d.getDayOfMonth() + " " + d.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
    }

    private static String join(String a, String b) {
        return a.isEmpty() ? b : b.isEmpty() ? a : a + " \u00b7 " + b;
    }

    private static void fact(List<String[]> all, String name, String value) {
        if (!value.isEmpty()) all.add(new String[]{name, value});
    }

    private void sun(List<String[]> all, LocalDate d, ZoneId zone) {
        long[] t = Sun.times(d, place.lat, place.lon);
        if (t == null) return;
        fact(all, "Sunrise", clock(t[0], zone));
        fact(all, "Sunset", clock(t[1], zone));
    }

    // --- the pieces rows are made of

    private void add(View v) {
        v.setFocusable(true);
        v.setFocusableInTouchMode(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(4);
        list.addView(v, lp);
    }

    private void heading(String s) {
        TextView t = text(s, 13, LIGHT, true);
        t.setPadding(dp(8), dp(6), dp(8), dp(4));
        list.addView(t);
    }

    private void note(String s) {
        TextView t = text(s, 13, DIM, false);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        t.setBackground(selectable(10, BG));
        add(t);
    }

    /** Names and values, two in a line. */
    private void facts(List<String[]> all) {
        LinearLayout c = card();
        c.setPadding(dp(10), dp(4), dp(10), dp(4));
        for (int i = 0; i < all.size(); i += 2) {
            LinearLayout r = row();
            for (int j = i; j < i + 2; j++) {
                LinearLayout one = column();
                one.setPadding(0, dp(3), 0, dp(3));
                if (j < all.size()) {
                    one.addView(text(all.get(j)[0], 11, DIM, false));
                    one.addView(text(all.get(j)[1], 15, TEXT, true));
                }
                r.addView(one, new LinearLayout.LayoutParams(0, -2, 1));
            }
            c.addView(r);
        }
        add(c);
    }

    private LinearLayout action(String name, String under, View.OnClickListener click) {
        LinearLayout c = card();
        c.setPadding(dp(12), dp(6), dp(12), dp(6));
        c.addView(text(name, 16, TEXT, true));
        if (!under.isEmpty()) c.addView(text(under, 12, DIM, false));
        c.setOnClickListener(click);
        return c;
    }

    private LinearLayout card() {
        LinearLayout c = column();
        c.setBackground(selectable(10));
        c.setPadding(dp(10), dp(8), dp(10), dp(8));
        return c;
    }

    /** As wide as the text, so that the column can place it. */
    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(-2, -2);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false);
        return l;
    }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private TextView line(String s, int size, int color) {
        return line(s, size, color, false);
    }

    private TextView line(String s, int size, int color, boolean bold) {
        TextView t = text(s, size, color, bold);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private View symbol(int code, boolean night, int size) {
        ImageView v = new ImageView(this);
        v.setImageDrawable(new Symbol(code, night));
        v.setContentDescription(Sky.name(code, night));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return v;
    }

    private View icon(int drawable, String name, View.OnClickListener click) {
        ImageView v = new ImageView(this);
        v.setImageResource(drawable);
        v.setImageTintList(ColorStateList.valueOf(DIM));
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setContentDescription(name);
        v.setOnClickListener(click);
        v.setFocusable(false);      // each has its key: # 0 Menu
        return v;
    }

    private Drawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private Drawable selectable(int radius) {
        return selectable(radius, CARD);
    }

    /** A card with a blue outline when the keys have selected it. */
    private Drawable selectable(int radius, int color) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable on = (GradientDrawable) round(CARD, radius);
        on.setStroke(dp(2), ACCENT);
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{android.R.attr.state_pressed}, on);
        s.addState(new int[]{}, round(color, radius));
        return s;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void hideKeyboard() {
        InputMethodManager m = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        m.hideSoftInputFromWindow(box.getWindowToken(), 0);
    }

    // --- the keys

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean typing = page == SEARCH && box.hasFocus();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        int move = k == KeyEvent.KEYCODE_DPAD_UP ? -1 : k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
        if (!typing && k == KeyEvent.KEYCODE_2) move = -1;
        if (!typing && k == KeyEvent.KEYCODE_8) move = 1;
        if (move != 0) {
            if (down) move(move);
            return true;
        }
        if (typing) return super.dispatchKeyEvent(e);
        switch (k) {
            case KeyEvent.KEYCODE_5: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: {
                View v = sourceBar.hasFocus() ? sourceBar : list.getFocusedChild();
                if (first && v == null) move(1);
                else if (first && v.hasOnClickListeners()) v.performClick();
                return true;
            }
            case KeyEvent.KEYCODE_4: case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_6: case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (page == DAY) {
                    if (down) stepDay(k == KeyEvent.KEYCODE_4 || k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                } else if (down) open(Math.floorMod(tab + (k == KeyEvent.KEYCODE_4 || k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1), TABS.length));
                return true;
            case KeyEvent.KEYCODE_1:
                if (first) step(-1);
                return true;
            case KeyEvent.KEYCODE_3:
                if (first) step(1);
                return true;
            case KeyEvent.KEYCODE_0:
                if (first) refresh();
                return true;
            case KeyEvent.KEYCODE_STAR:
                if (first) {
                    View v = list.getFocusedChild();
                    if (page == PLACES && v != null && v.getTag() instanceof Place) placeMenu((Place) v.getTag());
                    else open(SOURCES);
                }
                return true;
            case KeyEvent.KEYCODE_POUND: case KeyEvent.KEYCODE_SEARCH:
                if (!down) open(SEARCH);        // when let go, or the # would be typed in the box
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (first) open(page == SETTINGS ? tab : SETTINGS);
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    /** To the next row; a row taller than the screen is scrolled through first. */
    private void move(int by) {
        View now = list.getFocusedChild();
        if (page == SEARCH && box.hasFocus()) {
            if (by > 0 && firstRow() != null) {
                hideKeyboard();
                select(firstRow());
            }
            return;
        }
        if (now == null) {
            if (by > 0 || !sourceBar.hasFocus()) select(firstRow());
            return;
        }
        int height = scroll.getHeight(), y = scroll.getScrollY(), step = height / 2;
        if (by > 0 && now.getBottom() > y + height || by < 0 && now.getTop() < y) {
            scroll.smoothScrollBy(0, by * Math.min(step, by > 0 ? now.getBottom() - y - height + dp(8) : y - now.getTop() + dp(8)));
            return;
        }
        for (int i = list.indexOfChild(now) + by; i >= 0 && i < list.getChildCount(); i += by) {
            if (list.getChildAt(i).isFocusable()) {
                select(list.getChildAt(i));
                return;
            }
        }
        if (by < 0 && page == SEARCH) box.requestFocus();
        else if (by < 0 && sourceBar.getVisibility() == View.VISIBLE) {
            scroll.smoothScrollTo(0, 0);
            select(sourceBar);
        }
        else scroll.smoothScrollTo(0, by < 0 ? 0 : list.getHeight());
    }

    private void select(View v) {
        if (v == null) return;
        // A touch takes the selection away, and Android gives it back only for its own arrow keys
        if (!v.requestFocus()) {
            v.setFocusableInTouchMode(true);
            v.requestFocus();
        }
        if (v == sourceBar) return;
        int height = scroll.getHeight(), y = scroll.getScrollY();
        int top = v.getTop() - dp(26), bottom = v.getBottom() + dp(8);      // with a heading above it
        if (top < y || v.getHeight() + dp(34) > height) scroll.smoothScrollTo(0, Math.max(0, top));
        else if (bottom > y + height) scroll.smoothScrollTo(0, bottom - height);
    }
}
