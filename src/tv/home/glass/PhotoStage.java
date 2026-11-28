package tv.home.glass;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full-screen landscape slideshow: two image views that cross-fade. Decodes off the UI thread. */
final class PhotoStage extends FrameLayout implements Landscapes.Listener {
    interface CaptionListener { void onCaption(String caption); }

    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor();

    private final ImageView a, b;
    private final Handler handler = new Handler();
    private final int periodMs;
    private boolean showingA, running, loading;
    private Bitmap current;
    private int index = -1;
    private CaptionListener captionListener;

    private final Runnable tick = new Runnable() {
        @Override public void run() { next(); }
    };

    PhotoStage(Context c, int periodSeconds) {
        super(c);
        periodMs = Math.max(8, periodSeconds) * 1000;
        a = image();
        b = image();
        addView(a, new LayoutParams(-1, -1));
        addView(b, new LayoutParams(-1, -1));
        setFocusable(false);
    }

    private ImageView image() {
        ImageView v = new ImageView(getContext());
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setAlpha(0f);
        v.setFocusable(false);
        return v;
    }

    void setCaptionListener(CaptionListener l) { captionListener = l; }

    void start() {
        if (running) return;
        running = true;
        Landscapes land = Landscapes.get(getContext());
        land.addListener(this);
        land.refreshIfStale();
        if (current == null) next(); else schedule();
    }

    void stop() {
        running = false;
        handler.removeCallbacks(tick);
        Landscapes.get(getContext()).removeListener(this);
    }

    @Override public void onPhotosChanged() {
        if (running && current == null) next();
    }

    private void schedule() {
        handler.removeCallbacks(tick);
        if (running) handler.postDelayed(tick, periodMs);
    }

    private void next() {
        List<Landscapes.Photo> list = Landscapes.get(getContext()).list();
        if (list.isEmpty() || loading) return;
        if (index < 0) index = new Random().nextInt(list.size()) - 1;
        index = (index + 1) % list.size();
        final Landscapes.Photo p = list.get(index);
        final int w = getWidth() > 0 ? getWidth() : 1280, h = getHeight() > 0 ? getHeight() : 720;
        loading = true;
        DECODER.execute(new Runnable() {
            @Override public void run() {
                Bitmap bm = null;
                try { bm = Landscapes.decode(p.file, w, h); } catch (Throwable ignored) { }
                final Bitmap fbm = bm;
                post(new Runnable() { @Override public void run() { show(fbm, p.caption); } });
            }
        });
    }

    private void show(Bitmap bm, String caption) {
        loading = false;
        if (bm == null) { schedule(); return; }
        if (!running && current != null) { bm.recycle(); return; }
        final ImageView in = showingA ? b : a;
        final ImageView out = showingA ? a : b;
        showingA = !showingA;
        final Bitmap old = current;
        current = bm;
        in.setImageBitmap(bm);
        in.setAlpha(0f);
        in.bringToFront();
        in.animate().alpha(1f).setDuration(1600).withEndAction(new Runnable() {
            @Override public void run() {
                out.setImageDrawable(null);
                out.setAlpha(0f);
                if (old != null && old != current) old.recycle();
            }
        }).start();
        if (captionListener != null) captionListener.onCaption(caption);
        schedule();
    }
}
