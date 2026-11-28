package tv.home.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.List;

/** Compact glass dropdown listing the TV's inputs. */
final class InputMenu extends View {
    final List<String> labels;
    final List<Integer> ids;
    int sel;
    private final float itemH, pad, dp;
    private final Paint panel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hi = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    InputMenu(Context c, List<String> labels, List<Integer> ids, Typeface tf, float dp) {
        super(c);
        this.labels = labels;
        this.ids = ids;
        this.dp = dp;
        setFocusable(false);
        itemH = 46 * dp;
        pad = 8 * dp;
        panel.setColor(0xEE1C1C1F);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(1 * dp);
        edge.setColor(0x33FFFFFF);
        hi.setColor(0xF2FFFFFF);
        txt.setTypeface(tf);
        txt.setTextSize(18 * dp);
        dot.setColor(0x66FFFFFF);
    }

    int desiredWidth() { return (int) (230 * dp); }

    int desiredHeight() { return (int) (pad * 2 + itemH * labels.size()); }

    @Override protected void onMeasure(int wms, int hms) {
        setMeasuredDimension(desiredWidth(), desiredHeight());
    }

    void move(int d) {
        int n = Math.max(0, Math.min(labels.size() - 1, sel + d));
        if (n != sel) { sel = n; invalidate(); }
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), rad = 18 * dp;
        r.set(0, 0, w, h);
        c.drawRoundRect(r, rad, rad, panel);
        r.inset(0.5f * dp, 0.5f * dp);
        c.drawRoundRect(r, rad, rad, edge);
        Paint.FontMetrics fm = txt.getFontMetrics();
        for (int i = 0; i < labels.size(); i++) {
            float top = pad + i * itemH;
            boolean on = i == sel;
            if (on) {
                r.set(pad, top + 2 * dp, w - pad, top + itemH - 2 * dp);
                c.drawRoundRect(r, 12 * dp, 12 * dp, hi);
            }
            txt.setColor(on ? 0xFF0B0B0D : 0xF2FFFFFF);
            float base = top + itemH / 2 - (fm.ascent + fm.descent) / 2;
            c.drawText(labels.get(i), pad + 16 * dp, base, txt);
            if (ids.get(i) < 0 && !on) {
                // "All inputs" gets a hairline above it
                c.drawRect(pad + 16 * dp, top, w - pad - 16 * dp, top + 1 * dp, dot);
            }
        }
    }
}
