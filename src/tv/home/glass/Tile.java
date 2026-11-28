package tv.home.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;
import android.view.ViewOutlineProvider;

/** A rounded app tile. Banners fill the tile; plain icons sit on a tinted card with the name. */
final class Tile extends View {
    final AppEntry app;
    /** Position inside the scrolling content, in pixels. */
    int x, y, w, h;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    Tile(Context c, AppEntry app, final float radius, Typeface tf, float textPx) {
        super(c);
        this.app = app;
        setFocusable(false);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        setClipToOutline(true);
        label.setColor(0xF2FFFFFF);
        label.setTypeface(tf);
        label.setTextSize(textPx);
        label.setTextAlign(Paint.Align.CENTER);
    }

    @Override protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        int base = app.glow;
        bg.setShader(new LinearGradient(0, 0, 0, nh, scale(base, 0.42f), scale(base, 0.16f), Shader.TileMode.CLAMP));
    }

    private static int scale(int c, float f) {
        return Color.rgb((int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f));
    }

    @Override protected void onDraw(Canvas c) {
        int cw = getWidth(), ch = getHeight();
        if (app.isBanner) {
            c.drawColor(0xFF1A1A1C);
            app.art.setBounds(0, 0, cw, ch);
            app.art.draw(c);
            return;
        }
        c.drawRect(0, 0, cw, ch, bg);
        int s = (int) (ch * 0.44f);
        int l = (cw - s) / 2, t = (int) (ch * 0.14f);
        app.art.setBounds(l, t, l + s, t + s);
        app.art.draw(c);
        CharSequence name = TextUtils.ellipsize(app.label, label, cw * 0.86f, TextUtils.TruncateAt.END);
        c.drawText(name, 0, name.length(), cw / 2f, ch * 0.86f, label);
    }
}
