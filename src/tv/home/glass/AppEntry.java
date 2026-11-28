package tv.home.glass;

import android.content.ComponentName;
import android.graphics.drawable.Drawable;

/** One launchable app: what to start, what to draw and the colour its glow uses. */
final class AppEntry {
    final String pkg;
    final ComponentName component;
    final String label;
    final Drawable art;
    final boolean isBanner;
    final boolean isLeanback;
    final int glow;

    AppEntry(String pkg, ComponentName component, String label, Drawable art,
             boolean isBanner, boolean isLeanback, int glow) {
        this.pkg = pkg;
        this.component = component;
        this.label = label;
        this.art = art;
        this.isBanner = isBanner;
        this.isLeanback = isLeanback;
        this.glow = glow;
    }
}
