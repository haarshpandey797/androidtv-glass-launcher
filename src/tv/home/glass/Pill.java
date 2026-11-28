package tv.home.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Frosted pill button for the top bar, with a small hand-drawn icon. */
final class Pill extends View {
    static final int INPUT = 0, WIFI = 1, SETTINGS = 2;

    private final int icon;
    private final boolean chevron;
    private String text;
    private boolean focused;
    private final float hgt, pad, iconSize, gap, dp;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ic = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();

    Pill(Context c, int icon, String text, boolean chevron, Typeface tf, float dp) {
        super(c);
        this.icon = icon;
        this.text = text;
        this.chevron = chevron;
        this.dp = dp;
        setFocusable(false);
        hgt = 44 * dp;
        pad = 18 * dp;
        iconSize = 18 * dp;
        gap = 9 * dp;
        txt.setTypeface(tf);
        txt.setTextSize(17 * dp);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1 * dp);
        stroke.setColor(0x2EFFFFFF);
        ic.setStyle(Paint.Style.STROKE);
        ic.setStrokeCap(Paint.Cap.ROUND);
        ic.setStrokeJoin(Paint.Join.ROUND);
        ic.setStrokeWidth(1.8f * dp);
    }

    void setText(String t) {
        if (t.equals(text)) return;
        text = t;
        requestLayout();
        invalidate();
    }

    void setFocusedState(boolean f) {
        if (f == focused) return;
        focused = f;
        animate().scaleX(f ? 1.07f : 1f).scaleY(f ? 1.07f : 1f).setDuration(160).start();
        invalidate();
    }

    int desiredWidth() {
        float w = pad + iconSize + gap + txt.measureText(text) + pad;
        if (chevron) w += gap + 9 * dp;
        return (int) Math.ceil(w);
    }

    int desiredHeight() { return (int) hgt; }

    @Override protected void onMeasure(int wms, int hms) {
        setMeasuredDimension(desiredWidth(), desiredHeight());
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        r.set(0, 0, w, h);
        bg.setColor(focused ? 0xF2FFFFFF : 0x24FFFFFF);
        c.drawRoundRect(r, h / 2, h / 2, bg);
        if (!focused) {
            r.inset(stroke.getStrokeWidth() / 2, stroke.getStrokeWidth() / 2);
            c.drawRoundRect(r, h / 2, h / 2, stroke);
        }
        int fg = focused ? 0xFF0B0B0D : 0xF2FFFFFF;
        ic.setColor(fg);
        txt.setColor(fg);
        float cx = pad + iconSize / 2, cy = h / 2, s = iconSize;
        drawIcon(c, cx, cy, s);
        Paint.FontMetrics fm = txt.getFontMetrics();
        float tx = pad + iconSize + gap;
        float base = cy - (fm.ascent + fm.descent) / 2;
        c.drawText(text, tx, base, txt);
        if (chevron) {
            float x0 = tx + txt.measureText(text) + gap, cw = 9 * dp;
            path.reset();
            path.moveTo(x0, cy - cw * 0.25f);
            path.lineTo(x0 + cw / 2, cy + cw * 0.25f);
            path.lineTo(x0 + cw, cy - cw * 0.25f);
            c.drawPath(path, ic);
        }
    }

    private void drawIcon(Canvas c, float cx, float cy, float s) {
        ic.setStyle(Paint.Style.STROKE);
        if (icon == INPUT) {
            // a small screen with a stand
            r.set(cx - s * 0.5f, cy - s * 0.38f, cx + s * 0.5f, cy + s * 0.24f);
            c.drawRoundRect(r, s * 0.1f, s * 0.1f, ic);
            c.drawLine(cx - s * 0.22f, cy + s * 0.45f, cx + s * 0.22f, cy + s * 0.45f, ic);
        } else if (icon == WIFI) {
            float by = cy + s * 0.38f;
            for (int i = 1; i <= 3; i++) {
                float rad = s * 0.24f * i;
                r.set(cx - rad, by - rad, cx + rad, by + rad);
                c.drawArc(r, 225, 90, false, ic);
            }
            ic.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, by - s * 0.02f, s * 0.09f, ic);
        } else {
            // gear: ring plus eight teeth
            float sw = ic.getStrokeWidth();
            c.drawCircle(cx, cy, s * 0.27f, ic);
            ic.setStrokeWidth(s * 0.15f);
            ic.setStrokeCap(Paint.Cap.BUTT);
            for (int i = 0; i < 8; i++) {
                double a = Math.PI / 4 * i;
                float x1 = (float) (cx + Math.cos(a) * s * 0.34f), y1 = (float) (cy + Math.sin(a) * s * 0.34f);
                float x2 = (float) (cx + Math.cos(a) * s * 0.5f), y2 = (float) (cy + Math.sin(a) * s * 0.5f);
                c.drawLine(x1, y1, x2, y2, ic);
            }
            ic.setStrokeWidth(sw);
            ic.setStrokeCap(Paint.Cap.ROUND);
        }
        ic.setStyle(Paint.Style.STROKE);
    }
}
