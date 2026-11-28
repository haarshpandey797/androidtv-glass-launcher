package tv.home.glass;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * Apple TV style home screen for a 720p Android TV.
 * All layout is done in a 1280x720 design space and scaled to the real screen.
 * Focus is handled here (not by Android's focus search) so the D-pad is predictable:
 * Up/Down always move exactly one row, the ends of every row are walls.
 */
public class HomeActivity extends Activity {

    // ---- design-space geometry (1280 x 720) ----
    private static final int MX = 64;                 // side margin
    private static final int BAND_PAD = 22;           // padding inside the dock band
    private static final int TILE_W = 252, TILE_H = 142, GAP = 33;
    private static final int BAND_H = TILE_H + BAND_PAD * 2;
    private static final int BAND_TOP = 720 - 34 - BAND_H;
    private static final int GRID_TOP = 720 + 30;     // grid starts just below the first screen
    private static final int GRID_TILES = GRID_TOP + 52;
    private static final int PITCH = 200;             // grid row pitch
    private static final int COLS = 4;
    private static final int MAX_DOCK = 5;            // the dock shrinks its tiles to fit 5
    private static final int DOCK5_GAP = 24;
    private static final int BAR_Y = 40;
    private static final float TILE_RADIUS = 14, FOCUS_SCALE = 1.08f;

    // focus model: row -1 = top bar, row 0 = dock, rows 1..n = grid rows
    private int fRow = 0, fCol = 0, lastDockCol = 0, lastBarCol = 0, scroll = 0;
    private boolean okDown, longFired, resumed, menuOpen;

    private float dp;
    private Typeface fThin, fLight, fRegular, fMedium;
    private FrameLayout root, content;
    private TextView greeting, clock, date, title, appsHeader;
    private View glow, band;
    private GradientDrawable glowDrawable;
    private int glowColor = 0xFF4A5A7A;
    private boolean unicorn;
    private ValueAnimator glowAnim;
    private Glass glass;
    private PhotoStage stage;
    private View gridDim, scrim, side;
    private TextView ambientClock, ambientPlace;
    private boolean ambient;
    private long idleMs;
    private TextView place;
    private Pill[] pills;
    private InputMenu menu;
    private final List<AppEntry> dockApps = new ArrayList<>();
    private final List<AppEntry> gridApps = new ArrayList<>();
    private final List<Tile> dockTiles = new ArrayList<>();
    private final List<Tile> gridTiles = new ArrayList<>();
    private final List<TextView> gridNames = new ArrayList<>();
    private SharedPreferences prefs;
    private final Handler handler = new Handler();

    // ------------------------------------------------------------------ lifecycle

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        DisplayMetrics m = getResources().getDisplayMetrics();
        dp = Math.max(m.widthPixels, m.heightPixels) / 1280f;
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        unicorn = getResources().getBoolean(R.bool.unicorn_theme);
        if (unicorn) glowColor = 0xFFFF78C2;
        fThin = font(200);
        fLight = font(300);
        fRegular = font(400);
        fMedium = font(500);

        root = new FrameLayout(this);
        root.setBackgroundColor(getResources().getColor(R.color.background, null));
        int wall = getResources().getIdentifier("wallpaper", "drawable", getPackageName());
        if (wall != 0) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageResource(wall);
            root.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            View dim = new View(this);
            dim.setBackgroundColor(getResources().getInteger(R.integer.wallpaper_dim) << 24);
            root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        } else if (getResources().getBoolean(R.bool.landscapes_enabled)) {
            // Rotating landscape photos behind everything, with a scrim so text stays readable.
            stage = new PhotoStage(this, getResources().getInteger(R.integer.landscape_seconds));
            root.addView(stage, new FrameLayout.LayoutParams(-1, -1));
            scrim = new View(this);
            GradientDrawable sd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0xB3000000, 0x40000000, 0x4D000000, 0xE6000000});
            scrim.setBackground(sd);
            root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
            side = new View(this);
            side.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0x66000000, 0x00000000}));
            root.addView(side, new FrameLayout.LayoutParams(px(700), -1));
        }
        gridDim = new View(this);
        gridDim.setBackgroundColor(0xC7000000);
        gridDim.setAlpha(0f);
        root.addView(gridDim, new FrameLayout.LayoutParams(-1, -1));
        content = new FrameLayout(this);
        content.setClipChildren(false);
        root.addView(content, new FrameLayout.LayoutParams(-1, px(720)));

        buildStatic();
        if (stage != null) {
            idleMs = getResources().getInteger(R.integer.idle_screensaver_minutes) * 60000L;
            ambientClock = new TextView(this);
            ambientClock.setTypeface(fThin);
            ambientClock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 84 * dp);
            ambientClock.setTextColor(0xF2FFFFFF);
            ambientClock.setIncludeFontPadding(false);
            ambientClock.setShadowLayer(px(20), 0, 0, 0x80000000);
            ambientClock.setAlpha(0f);
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
            cl.leftMargin = px(64);
            cl.bottomMargin = px(84);
            root.addView(ambientClock, cl);
            ambientPlace = text(18, fRegular, 0xC0FFFFFF);
            ambientPlace.setShadowLayer(px(10), 0, 0, 0x99000000);
            ambientPlace.setAlpha(0f);
            FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(px(900), -2, Gravity.BOTTOM | Gravity.START);
            pl.leftMargin = px(66);
            pl.bottomMargin = px(52);
            root.addView(ambientPlace, pl);
        }
        setContentView(root);

        reloadApps();
        restoreFocus();
        applyFocus(false);

        IntentFilter time = new IntentFilter(Intent.ACTION_TIME_TICK);
        time.addAction(Intent.ACTION_TIME_CHANGED);
        time.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, time);
        IntentFilter net = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
        net.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        registerReceiver(netReceiver, net);
        IntentFilter pk = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        pk.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pk.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pk.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pk.addDataScheme("package");
        registerReceiver(pkgReceiver, pk);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        updateClock();
        updateNetwork();
        if (stage != null) stage.start();
        exitAmbient(false);
        scheduleIdle();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        closeMenu();
        if (stage != null) stage.stop();
        handler.removeCallbacks(idle);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already on the home screen: go back to the dock.
        if (resumed) {
            closeMenu();
            fRow = 0;
            fCol = Math.min(lastDockCol, Math.max(0, dockApps.size() - 1));
            applyFocus(true);
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(timeReceiver);
        unregisterReceiver(netReceiver);
        unregisterReceiver(pkgReceiver);
    }

    @Override public void onBackPressed() {
        // A launcher never finishes.
    }

    // ------------------------------------------------------------------ building

    private Typeface font(int weight) { return Fonts.outfit(this, weight); }

    private int px(float v) { return Math.round(v * dp); }

    private TextView text(float size, Typeface tf, int color) {
        TextView t = new TextView(this);
        t.setTypeface(tf);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * dp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setFocusable(false);
        return t;
    }

    private void place(View v, float x, float y, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = px(x);
        lp.topMargin = px(y);
        if (v.getParent() == null) content.addView(v, lp); else v.setLayoutParams(lp);
    }

    private void buildStatic() {
        // ambient glow behind the dock title
        glow = new View(this);
        glowDrawable = new GradientDrawable();
        glowDrawable.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glowDrawable.setGradientCenter(0.32f, 0.517f);
        glowDrawable.setGradientRadius(px(560));
        setGlowColors(glowColor);
        glow.setBackground(glowDrawable);
        // tall enough that the gradient fades out completely before the view's edges
        place(glow, -160, -150, px(1180), px(1200));
        if (unicorn) glow.setAlpha(0.72f);

        greeting = text(21, fRegular, 0xA6FFFFFF);
        place(greeting, MX + 2, 44, -2, -2);
        clock = text(112, fThin, 0xFFFFFFFF);
        clock.setLetterSpacing(-0.01f);
        place(clock, MX - 4, 70, -2, -2);
        date = text(22, fLight, 0xA6FFFFFF);
        place(date, MX + 2, 214, -2, -2);
        if (stage != null) {
            glow.setAlpha(0.55f);
            place = text(16, fRegular, 0x99FFFFFF);
            place.setEllipsize(android.text.TextUtils.TruncateAt.END);
            place.setShadowLayer(px(8), 0, 0, 0x99000000);
            place(place, MX + 2, 250, px(640), -2);
            stage.setCaptionListener(new PhotoStage.CaptionListener() {
                @Override public void onCaption(final String c) {
                    place.animate().alpha(0f).setDuration(300).withEndAction(new Runnable() {
                        @Override public void run() {
                            place.setText(c);
                            place.animate().alpha(1f).setDuration(600).start();
                            if (ambientPlace != null) ambientPlace.setText(c);
                        }
                    }).start();
                }
            });
        }

        band = new View(this);
        GradientDrawable bd = new GradientDrawable();
        bd.setCornerRadius(px(30));
        bd.setColor(unicorn ? 0x2BFF9ED6 : 0x17FFFFFF);
        bd.setStroke(Math.max(1, px(1)), unicorn ? 0x40FFFFFF : 0x12FFFFFF);
        band.setBackground(bd);
        place(band, MX, BAND_TOP, px(1280 - 2 * MX), px(BAND_H));

        title = text(46, fLight, 0xFFFFFFFF);
        title.setShadowLayer(px(24), 0, 0, 0x66000000);
        place(title, MX + BAND_PAD, BAND_TOP - 78, px(900), -2);

        appsHeader = text(22, fRegular, 0x99FFFFFF);
        appsHeader.setText("All apps");
        place(appsHeader, MX + BAND_PAD, GRID_TOP, -2, -2);

        pills = new Pill[]{
                new Pill(this, Pill.INPUT, "Inputs", true, fMedium, dp),
                new Pill(this, Pill.WIFI, "Wi-Fi", false, fMedium, dp),
                new Pill(this, Pill.SETTINGS, "Settings", false, fMedium, dp)};
        layoutPills();

        glass = new Glass(this, px(TILE_RADIUS) * FOCUS_SCALE, dp, unicorn ? 0xFFFF8FD0 : 0xFFFFFFFF);
        glass.setAlpha(0f);
        content.addView(glass, new FrameLayout.LayoutParams(-1, -1));

        List<String> labels = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        for (int id : inputIds()) {
            String l = inputLabel(id);
            if (l != null) { labels.add(l); ids.add(id); }
        }
        labels.add("All inputs…");
        ids.add(-1);
        menu = new InputMenu(this, labels, ids, fRegular, dp);
        menu.setVisibility(View.GONE);
        menu.setPivotY(0);
        content.addView(menu, new FrameLayout.LayoutParams(-2, -2));
        updateClock();
    }

    private void layoutPills() {
        float right = 1280 - MX;
        for (int i = pills.length - 1; i >= 0; i--) {
            Pill p = pills[i];
            float w = p.desiredWidth() / dp;
            right -= w;
            place(p, right, BAR_Y, p.desiredWidth(), p.desiredHeight());
            right -= 12;
        }
    }

    private void setGlowColors(int c) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        glowDrawable.setColors(new int[]{Color.argb(0x66, r, g, b), Color.argb(0x24, r, g, b), Color.argb(0, r, g, b)});
    }

    private void animateGlow(int to) {
        if (unicorn) return;
        if (to == glowColor) return;
        if (glowAnim != null) glowAnim.cancel();
        glowAnim = ValueAnimator.ofObject(new ArgbEvaluator(), glowColor, to);
        glowAnim.setDuration(420);
        glowAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                glowColor = (Integer) a.getAnimatedValue();
                setGlowColors(glowColor);
            }
        });
        glowAnim.start();
    }

    // ------------------------------------------------------------------ apps

    private void reloadApps() {
        PackageManager pm = getPackageManager();
        Set<String> hidden = new HashSet<>(Arrays.asList(getResources().getStringArray(R.array.hidden_packages)));
        hidden.add(getPackageName());
        LinkedHashMap<String, AppEntry> all = new LinkedHashMap<>();
        Intent lb = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(lb, 0)) add(pm, ri, true, hidden, all);
        Intent l = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(l, 0)) add(pm, ri, false, hidden, all);

        dockApps.clear();
        for (String p : getResources().getStringArray(R.array.dock_packages)) {
            AppEntry e = all.remove(p);
            if (e != null && dockApps.size() < MAX_DOCK) dockApps.add(e);
        }
        gridApps.clear();
        gridApps.addAll(all.values());
        Collections.sort(gridApps, new Comparator<AppEntry>() {
            @Override public int compare(AppEntry a, AppEntry b) { return a.label.compareToIgnoreCase(b.label); }
        });
        rebuildTiles();
    }

    private void add(PackageManager pm, ResolveInfo ri, boolean leanback, Set<String> hidden,
                     LinkedHashMap<String, AppEntry> out) {
        ActivityInfo ai = ri.activityInfo;
        if (ai == null || hidden.contains(ai.packageName) || out.containsKey(ai.packageName)) return;
        if (!ai.enabled || !ai.applicationInfo.enabled) return;
        String label = String.valueOf(ri.loadLabel(pm));
        Drawable art = null;
        try { art = ai.loadBanner(pm); } catch (Throwable ignored) { }
        boolean banner = art != null;
        if (art == null) art = ri.loadIcon(pm);
        out.put(ai.packageName, new AppEntry(ai.packageName, new ComponentName(ai.packageName, ai.name),
                label, art, banner, leanback, sampleColor(art)));
    }

    /** Picks the most vivid hue of a drawable, for the ambient glow. */
    private static int sampleColor(Drawable d) {
        int bw = 32, bh = 18;
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, bw, bh);
        d.draw(c);
        float[] hsv = new float[3];
        double sx = 0, sy = 0, ws = 0, sat = 0;
        for (int y = 0; y < bh; y++) {
            for (int x = 0; x < bw; x++) {
                int p = b.getPixel(x, y);
                if (Color.alpha(p) < 128) continue;
                Color.colorToHSV(p, hsv);
                double w = hsv[1] * hsv[2];
                w = w * w;
                if (w < 0.01) continue;
                double a = Math.toRadians(hsv[0]);
                sx += Math.cos(a) * w;
                sy += Math.sin(a) * w;
                ws += w;
                sat += hsv[1] * w;
            }
        }
        b.recycle();
        if (ws < 0.5) return 0xFF6E7787;
        float hue = (float) Math.toDegrees(Math.atan2(sy, sx));
        if (hue < 0) hue += 360;
        float s = (float) Math.max(0.5, Math.min(0.9, sat / ws));
        return Color.HSVToColor(new float[]{hue, s, 0.95f});
    }

    private void rebuildTiles() {
        for (Tile t : dockTiles) content.removeView(t);
        for (Tile t : gridTiles) content.removeView(t);
        for (TextView t : gridNames) content.removeView(t);
        dockTiles.clear();
        gridTiles.clear();
        gridNames.clear();

        // Up to 4 apps keep the big tiles; 5 share the same band width with slightly smaller
        // 16:9 tiles, and the band and title move down to hug them.
        int n = dockApps.size();
        float dw = TILE_W, dh = TILE_H, dgap = GAP;
        if (n > 4) {
            dgap = DOCK5_GAP;
            dw = (1280 - 2 * MX - 2 * BAND_PAD - (n - 1) * dgap) / (float) n;
            dh = dw * 9f / 16f;
        }
        float bandH = dh + BAND_PAD * 2, bandTop = 720 - 34 - bandH;
        place(band, MX, bandTop, px(1280 - 2 * MX), px(bandH));
        place(title, MX + BAND_PAD, bandTop - 78, px(900), -2);
        for (int i = 0; i < n; i++) {
            Tile t = makeTile(dockApps.get(i), MX + BAND_PAD + i * (dw + dgap), bandTop + BAND_PAD, dw, dh);
            dockTiles.add(t);
        }
        for (int k = 0; k < gridApps.size(); k++) {
            int col = k % COLS, row = k / COLS;
            float x = MX + BAND_PAD + col * (TILE_W + GAP), y = GRID_TILES + row * PITCH;
            gridTiles.add(makeTile(gridApps.get(k), x, y));
            TextView name = text(17, fRegular, 0xF2FFFFFF);
            name.setGravity(Gravity.CENTER_HORIZONTAL);
            name.setText(gridApps.get(k).label);
            name.setAlpha(0f);
            place(name, x, y + TILE_H + 16, px(TILE_W), -2);
            gridNames.add(name);
        }
        appsHeader.setVisibility(gridApps.isEmpty() ? View.GONE : View.VISIBLE);
        int rows = gridRows();
        int h = rows == 0 ? 720 : Math.max(GRID_TILES + rows * PITCH + 40, GRID_TOP - 64 + 720);
        ViewGroup.LayoutParams lp = content.getLayoutParams();
        lp.height = px(Math.max(720, h));
        content.setLayoutParams(lp);
        glass.bringToFront();
        menu.bringToFront();
        clampFocus();
    }

    private Tile makeTile(AppEntry a, float x, float y) { return makeTile(a, x, y, TILE_W, TILE_H); }

    private Tile makeTile(AppEntry a, float x, float y, float w, float h) {
        Tile t = new Tile(this, a, px(TILE_RADIUS), fMedium, 15 * dp);
        t.x = px(x);
        t.y = px(y);
        t.w = px(w);
        t.h = px(h);
        place(t, x, y, t.w, t.h);
        return t;
    }

    // ------------------------------------------------------------------ focus

    private int gridRows() { return (gridApps.size() + COLS - 1) / COLS; }

    private int rowLen(int row) {
        if (row == -1) return pills.length;
        if (row == 0) return dockApps.size();
        int rows = gridRows();
        if (row < 1 || row > rows) return 0;
        return row < rows ? COLS : gridApps.size() - (rows - 1) * COLS;
    }

    private void clampFocus() {
        if (fRow > gridRows()) fRow = gridRows();
        while (fRow >= 0 && rowLen(fRow) == 0) fRow--;
        if (fRow < -1) fRow = -1;
        fCol = Math.max(0, Math.min(fCol, rowLen(fRow) - 1));
    }

    private void restoreFocus() {
        int row = prefs.getInt("row", 0);
        String pkg = prefs.getString("pkg", null);
        lastDockCol = prefs.getInt("dockCol", 0);
        fRow = 0;
        fCol = lastDockCol;
        if (row > 0 && pkg != null) {
            for (int i = 0; i < gridApps.size(); i++) {
                if (gridApps.get(i).pkg.equals(pkg)) { fRow = 1 + i / COLS; fCol = i % COLS; break; }
            }
        }
        clampFocus();
    }

    private View focusedView() {
        if (fRow == -1) return pills[fCol];
        if (fRow == 0) return fCol < dockTiles.size() ? dockTiles.get(fCol) : null;
        int i = (fRow - 1) * COLS + fCol;
        return i < gridTiles.size() ? gridTiles.get(i) : null;
    }

    private AppEntry focusedApp() {
        if (fRow == 0 && fCol < dockApps.size()) return dockApps.get(fCol);
        if (fRow > 0) {
            int i = (fRow - 1) * COLS + fCol;
            if (i < gridApps.size()) return gridApps.get(i);
        }
        return null;
    }

    private void move(int dr, int dc) {
        if (dr != 0) {
            int nr = fRow + dr;
            while (nr >= -1 && nr <= gridRows() && rowLen(nr) == 0) nr += dr;
            if (nr < -1 || nr > gridRows()) return;
            if (nr == -1) fCol = lastBarCol;
            else if (fRow == -1 && nr == 0) fCol = lastDockCol;
            fRow = nr;
            fCol = Math.max(0, Math.min(fCol, rowLen(fRow) - 1));
        } else {
            int nc = fCol + dc;
            if (nc < 0 || nc >= rowLen(fRow)) return;   // walls: never fall through
            fCol = nc;
        }
        if (fRow == 0) lastDockCol = fCol;
        if (fRow == -1) lastBarCol = fCol;
        applyFocus(true);
    }

    private void applyFocus(boolean animate) {
        View target = focusedView();
        for (Pill p : pills) p.setFocusedState(p == target);
        for (Tile t : dockTiles) scaleTile(t, t == target, animate);
        for (int i = 0; i < gridTiles.size(); i++) {
            Tile t = gridTiles.get(i);
            scaleTile(t, t == target, animate);
            gridNames.get(i).animate().alpha(t == target ? 1f : 0f).setDuration(animate ? 180 : 0).start();
        }
        if (target instanceof Tile) {
            Tile t = (Tile) target;
            float dx = t.w * (FOCUS_SCALE - 1) / 2 + px(3), dy = t.h * (FOCUS_SCALE - 1) / 2 + px(3);
            RectF r = new RectF(t.x - dx, t.y - dy, t.x + t.w + dx, t.y + t.h + dy);
            boolean wasHidden = glass.getAlpha() < 0.5f;
            glass.moveTo(r, animate && !wasHidden);
            glass.animate().alpha(1f).setDuration(animate ? 160 : 0).start();
        } else {
            glass.animate().alpha(0f).setDuration(animate ? 160 : 0).start();
        }

        if (fRow == 0 && fCol < dockApps.size()) {
            AppEntry a = dockApps.get(fCol);
            title.setText(a.label);
            animateGlow(a.glow);
        } else if (title.getText().length() == 0 && !dockApps.isEmpty()) {
            title.setText(dockApps.get(Math.min(lastDockCol, dockApps.size() - 1)).label);
            animateGlow(dockApps.get(Math.min(lastDockCol, dockApps.size() - 1)).glow);
        }
        title.animate().alpha(fRow == 0 ? 1f : 0.45f).setDuration(animate ? 200 : 0).start();
        gridDim.animate().alpha(fRow > 0 ? 1f : 0f).setDuration(animate ? 380 : 0).start();

        int s = 0;
        if (fRow > 0) {
            int g = fRow - 1;
            s = GRID_TOP - 64 + Math.max(0, g - 2) * PITCH;
            int max = Math.max(0, (int) (content.getLayoutParams().height / dp) - 720);
            s = Math.min(s, max);
        }
        if (s != scroll || !animate) {
            scroll = s;
            content.animate().translationY(-px(s)).setDuration(animate ? 420 : 0)
                    .setInterpolator(new DecelerateInterpolator(2.2f)).start();
        }

        AppEntry fa = focusedApp();
        prefs.edit().putInt("row", fRow).putInt("dockCol", lastDockCol)
                .putString("pkg", fa != null ? fa.pkg : null).apply();
    }

    private void scaleTile(Tile t, boolean on, boolean animate) {
        float s = on ? FOCUS_SCALE : 1f;
        if (t.getScaleX() == s) return;
        t.animate().scaleX(s).scaleY(s).setDuration(animate ? 220 : 0)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    // ------------------------------------------------------------------ keys

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        scheduleIdle();
        if (ambient) {
            // the first key press only wakes the home screen up
            if (e.getAction() == KeyEvent.ACTION_UP) exitAmbient(true);
            return k != KeyEvent.KEYCODE_HOME && k != KeyEvent.KEYCODE_POWER || super.dispatchKeyEvent(e);
        }
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A;
        boolean dpad = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!ok && !dpad && k != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);

        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (ok) {
                if (e.getRepeatCount() == 0) { okDown = true; longFired = false; }
                else if (okDown && !longFired && e.getEventTime() - e.getDownTime() > 650) {
                    longFired = true;
                    onLongPress();
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_BACK) {
                if (e.getRepeatCount() == 0) onBack();
                return true;
            }
            if (menuOpen) {
                if (k == KeyEvent.KEYCODE_DPAD_UP) menu.move(-1);
                else if (k == KeyEvent.KEYCODE_DPAD_DOWN) menu.move(1);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) move(-1, 0);
            else if (k == KeyEvent.KEYCODE_DPAD_DOWN) move(1, 0);
            else if (k == KeyEvent.KEYCODE_DPAD_LEFT) move(0, -1);
            else move(0, 1);
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_UP && ok) {
            if (okDown && !longFired) activate();
            okDown = false;
        }
        return true;
    }

    private void onBack() {
        if (menuOpen) { closeMenu(); return; }
        if (fRow != 0) {
            fRow = 0;
            fCol = Math.min(lastDockCol, Math.max(0, dockApps.size() - 1));
            clampFocus();
            applyFocus(true);
        }
    }

    private void activate() {
        if (menuOpen) {
            int id = menu.ids.get(menu.sel);
            closeMenu();
            if (id < 0) openNativeInputs(); else switchInput(id);
            return;
        }
        if (fRow == -1) {
            if (fCol == 0) openMenu();
            else if (fCol == 1) openSettings(Settings.ACTION_WIFI_SETTINGS);
            else openSettings(Settings.ACTION_SETTINGS);
            return;
        }
        AppEntry a = focusedApp();
        if (a != null) launch(a);
    }

    private void onLongPress() {
        AppEntry a = focusedApp();
        if (a == null || menuOpen) return;
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            toast("App info is not available");
        }
    }

    // ------------------------------------------------------------------ actions

    private void launch(AppEntry a) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(a.isLeanback ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
        i.setComponent(a.component);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
        } catch (Throwable t) {
            Intent alt = getPackageManager().getLaunchIntentForPackage(a.pkg);
            if (alt == null) alt = getPackageManager().getLeanbackLaunchIntentForPackage(a.pkg);
            if (alt != null) {
                try { startActivity(alt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; } catch (Throwable ignored) { }
            }
            toast("Can't open " + a.label);
        }
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {
                toast("Settings are not available");
            }
        }
    }

    private void openMenu() {
        Pill p = pills[0];
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) p.getLayoutParams();
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(menu.desiredWidth(), menu.desiredHeight());
        ml.gravity = Gravity.TOP | Gravity.START;
        ml.leftMargin = lp.leftMargin;
        ml.topMargin = lp.topMargin + p.desiredHeight() + px(12);
        menu.setLayoutParams(ml);
        menu.sel = 0;
        menu.setVisibility(View.VISIBLE);
        menu.setAlpha(0f);
        menu.setScaleY(0.92f);
        menu.animate().alpha(1f).scaleY(1f).setDuration(160).setInterpolator(new DecelerateInterpolator()).start();
        menu.invalidate();
        menuOpen = true;
    }

    private void closeMenu() {
        if (!menuOpen) return;
        menuOpen = false;
        menu.animate().alpha(0f).setDuration(120).withEndAction(new Runnable() {
            @Override public void run() { if (!menuOpen) menu.setVisibility(View.GONE); }
        }).start();
    }

    private void openNativeInputs() {
        try {
            startActivity(new Intent("com.vstv.android.intent.action.TV_INPUT_BUTTON").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            toast("Press the Input button on the remote");
        }
    }

    /**
     * Third-party apps can't switch sources on this TV, so open the TV's own input panel and
     * let InputSwitcher tap the chosen entry. Without the service the panel simply stays open.
     */
    private void switchInput(int id) {
        String target = nativeLabel(id);
        if (target != null && InputSwitcher.isEnabled(this)) InputSwitcher.request(target);
        openNativeInputs();
    }

    /** How the TV's own input panel spells each source. */
    private static String nativeLabel(int id) {
        switch (id) {
            case 3: return "AV";
            case 4: return "AV2";
            case 6: return "VGA";
            case 7: return "YPbPr";
            case 9: return "HDMI1";
            case 10: return "HDMI2";
            case 11: return "HDMI3";
            case 12: return "HDMI4";
            case 0: case 1: case 2: case 18: case 19: case 20: case 21: return "TV";
            default: return null;
        }
    }

    private static int inputKey(int id) {
        switch (id) {
            case 9: return KeyEvent.KEYCODE_TV_INPUT_HDMI_1;
            case 10: return KeyEvent.KEYCODE_TV_INPUT_HDMI_2;
            case 11: return KeyEvent.KEYCODE_TV_INPUT_HDMI_3;
            case 12: return KeyEvent.KEYCODE_TV_INPUT_HDMI_4;
            case 3: return KeyEvent.KEYCODE_TV_INPUT_COMPOSITE_1;
            case 4: return KeyEvent.KEYCODE_TV_INPUT_COMPOSITE_2;
            case 7: return KeyEvent.KEYCODE_TV_INPUT_COMPONENT_1;
            case 8: return KeyEvent.KEYCODE_TV_INPUT_COMPONENT_2;
            case 6: return KeyEvent.KEYCODE_TV_INPUT_VGA_1;
            case 0: case 1: case 2: case 18: case 19: case 20: case 21: return KeyEvent.KEYCODE_TV;
            default: return 0;
        }
    }

    private static String inputLabel(int id) {
        switch (id) {
            case 0: case 1: case 2: case 18: case 19: case 20: case 21: return "Live TV";
            case 3: return "AV";
            case 4: return "AV 2";
            case 5: return "AV 3";
            case 6: return "VGA";
            case 7: return "Component";
            case 8: return "Component 2";
            case 9: return "HDMI 1";
            case 10: return "HDMI 2";
            case 11: return "HDMI 3";
            case 12: return "HDMI 4";
            default: return null;
        }
    }

    private List<Integer> inputIds() {
        String raw = sysprop("vs.input.list");
        if (raw == null || raw.trim().isEmpty()) raw = getString(R.string.input_list_fallback);
        List<Integer> out = new ArrayList<>();
        boolean tv = false;
        for (String s : raw.replace("[", "").replace("]", "").split(",")) {
            try {
                int id = Integer.parseInt(s.trim());
                boolean isTv = inputKey(id) == KeyEvent.KEYCODE_TV;
                if (isTv && tv) continue;       // one "Live TV" entry is enough
                tv |= isTv;
                out.add(id);
            } catch (NumberFormatException ignored) { }
        }
        // Live TV first, then AV, then HDMI ports, like the remote's own menu.
        Collections.sort(out, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) { return rank(a) - rank(b); }
            int rank(int id) { return inputKey(id) == KeyEvent.KEYCODE_TV ? -1 : id; }
        });
        return out;
    }

    private static String sysprop(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            return (String) c.getMethod("get", String.class).invoke(null, key);
        } catch (Throwable t) {
            return null;
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ------------------------------------------------------------------ clock & network

    // ------------------------------------------------------------------ idle screensaver

    /** After a few idle minutes on the home screen, everything fades away except the photos and a clock. */
    private final Runnable idle = new Runnable() {
        @Override public void run() { enterAmbient(); }
    };

    private void scheduleIdle() {
        handler.removeCallbacks(idle);
        if (stage != null && idleMs > 0 && resumed && !ambient) handler.postDelayed(idle, idleMs);
    }

    private void enterAmbient() {
        if (stage == null || ambient || menuOpen) return;
        ambient = true;
        content.animate().alpha(0f).setDuration(1200).start();
        gridDim.animate().alpha(0f).setDuration(1200).start();
        scrim.animate().alpha(0.35f).setDuration(1200).start();
        side.animate().alpha(0f).setDuration(1200).start();
        ambientClock.setText(clock.getText());
        ambientPlace.setText(place.getText());
        ambientClock.animate().alpha(1f).setDuration(1200).start();
        ambientPlace.animate().alpha(1f).setDuration(1200).start();
    }

    private void exitAmbient(boolean animate) {
        if (stage == null) return;
        boolean was = ambient;
        ambient = false;
        int d = animate ? 400 : 0;
        content.animate().alpha(1f).setDuration(d).start();
        scrim.animate().alpha(1f).setDuration(d).start();
        side.animate().alpha(1f).setDuration(d).start();
        ambientClock.animate().alpha(0f).setDuration(d).start();
        ambientPlace.animate().alpha(0f).setDuration(d).start();
        if (was) applyFocus(false);
        scheduleIdle();
    }

    private void updateClock() {
        Calendar now = Calendar.getInstance();
        boolean h24 = DateFormat.is24HourFormat(this);
        clock.setText(DateFormat.format(h24 ? "HH:mm" : "h:mm", now));
        if (ambientClock != null) ambientClock.setText(clock.getText());
        date.setText(DateFormat.format("EEEE, d MMMM", now));
        int h = now.get(Calendar.HOUR_OF_DAY);
        String g = h >= 5 && h < 12 ? "Good morning" : h >= 12 && h < 17 ? "Good afternoon"
                : h >= 17 && h < 22 ? "Good evening" : "Good night";
        String name = getString(R.string.greeting_name).trim();
        greeting.setText(name.isEmpty() ? g : g + ", " + name);
    }

    private void updateNetwork() {
        String label = "Offline";
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni != null && ni.isConnected()) {
                if (ni.getType() == ConnectivityManager.TYPE_ETHERNET) {
                    label = "Ethernet";
                } else {
                    label = "Wi-Fi";
                    WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                    WifiInfo wi = wm.getConnectionInfo();
                    String ssid = wi != null ? wi.getSSID() : null;
                    if (ssid == null || ssid.contains("unknown ssid")) ssid = ni.getExtraInfo();
                    if (ssid != null && !ssid.contains("unknown ssid") && !ssid.trim().isEmpty()) {
                        label = ssid.replace("\"", "");
                    }
                }
            }
        } catch (Throwable ignored) { }
        if (label.length() > 18) label = label.substring(0, 17) + "…";
        pills[1].setText(label);
        layoutPills();
    }

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateClock(); }
    };

    private final BroadcastReceiver netReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateNetwork(); }
    };

    private final Runnable reload = new Runnable() {
        @Override public void run() {
            AppEntry keep = focusedApp();
            reloadApps();
            if (keep != null && fRow > 0) {
                for (int i = 0; i < gridApps.size(); i++) {
                    if (gridApps.get(i).pkg.equals(keep.pkg)) { fRow = 1 + i / COLS; fCol = i % COLS; break; }
                }
                clampFocus();
            }
            applyFocus(false);
        }
    };

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            handler.removeCallbacks(reload);
            handler.postDelayed(reload, 600);
        }
    };
}
