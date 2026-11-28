package tv.home.glass;

import android.content.Context;
import android.graphics.Typeface;

/** Outfit (variable font, SIL OFL) at a given weight, with a system fallback. */
final class Fonts {
    private Fonts() { }

    static Typeface outfit(Context c, int weight) {
        try {
            return new Typeface.Builder(c.getAssets(), "Outfit.ttf")
                    .setFontVariationSettings("'wght' " + weight).build();
        } catch (Throwable t) {
            return Typeface.create(weight < 350 ? "sans-serif-light" : "sans-serif", Typeface.NORMAL);
        }
    }
}
