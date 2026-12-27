package org.kosherweather;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** The weather symbols, drawn by the app itself in a square of 24 units. */
final class Symbol extends Drawable {
    private static final int SUN = 0xFFFFC83D, MOON = 0xFFF1E3B0, CLOUD = 0xFFE9EFF6, GREY = 0xFF8FA1B8, DROP = 0xFF5DB2FF, SNOW = 0xFFFFFFFF, BOLT = 0xFFFFD84A;

    private final int code;
    private final boolean night;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

    Symbol(int code, boolean night) {
        this.code = code;
        this.night = night;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        c.save();
        float s = Math.min(b.width(), b.height()) / 24f;
        c.translate(b.left + (b.width() - 24 * s) / 2, b.top + (b.height() - 24 * s) / 2);
        c.scale(s, s);
        paint(c);
        c.restore();
    }

    private void paint(Canvas c) {
        if (code == Sky.UNKNOWN) {
            line.setColor(GREY);
            line.setStrokeWidth(1.6f);
            c.drawLine(9, 12, 15, 12, line);
        } else if (code == Sky.CLEAR) {
            sky(c, 12, 12, 5.2f);
        } else if (code == Sky.FAIR) {
            sky(c, 11, 11, 4.8f);
            cloud(c, CLOUD, 11.5f, 12.5f, 0.55f);
        } else if (code == Sky.PARTLY) {
            sky(c, 8.5f, 8.5f, 4.2f);
            cloud(c, CLOUD, 5, 7, 0.85f);
        } else if (code == Sky.CLOUDY) {
            cloud(c, GREY, 7, 2.5f, 0.75f);
            cloud(c, CLOUD, 1.5f, 5.5f, 0.9f);
        } else if (code == 45 || code == 48) {
            cloud(c, CLOUD, 2.5f, 0, 0.85f);
            line.setColor(GREY);
            line.setStrokeWidth(1.5f);
            c.drawLine(4, 17, 20, 17, line);
            c.drawLine(6.5f, 20, 17.5f, 20, line);
            c.drawLine(9, 23, 15, 23, line);
        } else {
            boolean heavy = code == 65 || code == 82 || code == 75 || code == 86 || code == 55 || code == 67;
            boolean light = code == 51 || code == 53 || code == 61 || code == 71 || code == 80 || code == 56;
            if (Sky.showers(code)) sky(c, 7.5f, 6.5f, 3.6f);
            cloud(c, heavy || Sky.thunder(code) ? GREY : CLOUD, 2.5f, Sky.showers(code) ? 1.2f : 0, 0.85f);
            if (Sky.thunder(code)) {
                fill.setColor(BOLT);
                Path p = new Path();
                p.moveTo(12.8f, 12.5f);
                p.lineTo(8.8f, 18.4f);
                p.lineTo(11.6f, 18.4f);
                p.lineTo(10.4f, 23.4f);
                p.lineTo(15.4f, 16.6f);
                p.lineTo(12.5f, 16.6f);
                p.lineTo(14.6f, 12.5f);
                p.close();
                c.drawPath(p, fill);
                falling(c, 6.5f, code != Sky.THUNDER);
                falling(c, 18, code != Sky.THUNDER);
            } else if (light) {
                falling(c, 9, Sky.snow(code) || Sky.sleet(code));
                falling(c, 15.5f, Sky.snow(code));
            } else {
                falling(c, 7.2f, Sky.snow(code));
                falling(c, 12.2f, Sky.snow(code) || Sky.sleet(code));
                falling(c, 17.2f, Sky.snow(code));
                if (heavy) {
                    c.save();
                    c.translate(0, 3.4f);
                    falling(c, 9.7f, Sky.snow(code));
                    falling(c, 14.7f, Sky.snow(code));
                    c.restore();
                }
            }
        }
    }

    private void falling(Canvas c, float x, boolean ice) {
        if (ice) {
            fill.setColor(SNOW);
            c.drawCircle(x, 18.6f, 1.25f, fill);
        } else {
            line.setColor(DROP);
            line.setStrokeWidth(1.6f);
            c.drawLine(x + 0.5f, 17.2f, x - 0.5f, 19.8f, line);
        }
    }

    private void sky(Canvas c, float x, float y, float r) {
        if (night) {
            fill.setColor(MOON);
            Path full = new Path(), bite = new Path();
            float m = r * 1.25f;
            full.addCircle(x, y, m, Path.Direction.CW);
            bite.addCircle(x + m * 0.55f, y - m * 0.35f, m * 0.85f, Path.Direction.CW);
            full.op(bite, Path.Op.DIFFERENCE);
            c.drawPath(full, fill);
            return;
        }
        fill.setColor(SUN);
        c.drawCircle(x, y, r, fill);
        line.setColor(SUN);
        line.setStrokeWidth(r * 0.32f);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * i / 4;
            float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
            c.drawLine(x + dx * r * 1.45f, y + dy * r * 1.45f, x + dx * r * 1.85f, y + dy * r * 1.85f, line);
        }
    }

    /** A cloud whose box begins at x, y; at size 1 it is about 22 wide and 16 high. */
    private void cloud(Canvas c, int color, float x, float y, float size) {
        Path p = new Path(), q = new Path();
        p.addCircle(6, 12, 4.5f, Path.Direction.CW);
        q.addCircle(11.5f, 8.5f, 6, Path.Direction.CW);
        p.op(q, Path.Op.UNION);
        q.reset();
        q.addCircle(17.3f, 12, 4.5f, Path.Direction.CW);
        p.op(q, Path.Op.UNION);
        q.reset();
        q.addRect(6, 9.5f, 17.3f, 16.5f, Path.Direction.CW);
        p.op(q, Path.Op.UNION);
        c.save();
        c.translate(x, y);
        c.scale(size, size);
        // An edge in the background's colour sets it off from the sun behind it
        line.setColor(WeatherActivity.CARD);
        line.setStrokeWidth(1.6f / size);
        c.drawPath(p, line);
        fill.setColor(color);
        c.drawPath(p, fill);
        c.restore();
    }

    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
