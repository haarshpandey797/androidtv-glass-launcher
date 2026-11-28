package tv.home.glass;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * The single translucent "glass" focus highlight. It lives above the tiles and springs
 * from one tile to the next instead of each tile drawing its own border.
 */
final class Glass extends View {
    /** Under-damped spring: a little overshoot, settles quickly. */
    static final TimeInterpolator SPRING = new TimeInterpolator() {
        @Override public float getInterpolation(float t) {
            return (float) (1 - Math.exp(-8 * t) * Math.cos(9.5 * t));
        }
    };

    private final RectF cur = new RectF(), from = new RectF(), to = new RectF();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final LinearGradient sheenShader;
    private final float radius;
    private ValueAnimator anim;
    private boolean placed;

    Glass(Context c, float radius, float dp, int tint) {
        super(c);
        this.radius = radius;
        setFocusable(false);
        int r = Color.red(tint), g = Color.green(tint), b = Color.blue(tint);
        fill.setColor(Color.argb(0x16, r, g, b));
        sheenShader = new LinearGradient(0, 0, 0.35f, 1f,
                new int[]{Color.argb(0x55, r, g, b), Color.argb(0x10, r, g, b), Color.argb(0, r, g, b)},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        sheen.setShader(sheenShader);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(1.6f * dp);
        edge.setColor(Color.argb(0x8C, r, g, b));
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeWidth(5f * dp);
        halo.setColor(Color.argb(0x14, r, g, b));
    }

    void moveTo(RectF target, boolean animate) {
        if (anim != null) anim.cancel();
        to.set(target);
        if (!placed || !animate) {
            cur.set(target);
            placed = true;
            invalidate();
            return;
        }
        from.set(cur);
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(480);
        anim.setInterpolator(SPRING);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float p = (Float) a.getAnimatedValue();
                cur.set(from.left + (to.left - from.left) * p,
                        from.top + (to.top - from.top) * p,
                        from.right + (to.right - from.right) * p,
                        from.bottom + (to.bottom - from.bottom) * p);
                invalidate();
            }
        });
        anim.start();
    }

    @Override protected void onDraw(Canvas c) {
        if (!placed) return;
        float h = halo.getStrokeWidth() / 2f + edge.getStrokeWidth();
        RectF outer = new RectF(cur.left - h, cur.top - h, cur.right + h, cur.bottom + h);
        c.drawRoundRect(outer, radius + h, radius + h, halo);
        c.drawRoundRect(cur, radius, radius, fill);
        m.setScale(cur.width(), cur.height());
        m.postTranslate(cur.left, cur.top);
        sheenShader.setLocalMatrix(m);
        c.drawRoundRect(cur, radius, radius, sheen);
        c.drawRoundRect(cur, radius, radius, edge);
    }
}
