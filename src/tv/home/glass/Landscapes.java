package tv.home.glass;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Real landscape photos for the home screen and screensaver.
 * Once a week it picks a few random galleries of Wikimedia Commons' featured nature photos
 * (Commons:Featured pictures/Places/Natural/<country>, photos voted the best on Commons),
 * downloads 1280px copies of landscape-shaped ones and keeps them on the TV.
 * Between refreshes it works fully offline. Nothing is polled.
 */
final class Landscapes {
    static final String TAG = "TVHome";
    private static final String UA = "TVHome/1.2 (personal Android TV home screen)";
    private static final String API = "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2";

    static final class Photo {
        final File file;
        final String caption;
        Photo(File file, String caption) { this.file = file; this.caption = caption; }
    }

    interface Listener { void onPhotosChanged(); }

    /** Used when the online query fails. All are Commons featured pictures. */
    private static final String[][] FALLBACK = {
            {"Peyto Lake in winter.jpg", "Peyto Lake, Canada"},
            {"Sunrise at Maligne lake 2.jpg", "Maligne Lake, Canada"},
            {"Parc du réservoir Beaudet.jpg", "Réservoir Beaudet, Canada"},
            {"Tuscan Landscape 7.JPG", "Tuscany, Italy"},
    };

    private static Landscapes instance;

    static synchronized Landscapes get(Context c) {
        if (instance == null) instance = new Landscapes(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final File dir;
    private final SharedPreferences prefs;
    private final List<Photo> photos = new ArrayList<>();
    private final List<Listener> listeners = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile boolean refreshing;

    private Landscapes(Context c) {
        ctx = c;
        dir = new File(c.getFilesDir(), "landscapes");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        prefs = c.getSharedPreferences("landscapes", Context.MODE_PRIVATE);
        loadIndex();
    }

    synchronized List<Photo> list() { return new ArrayList<>(photos); }

    void addListener(Listener l) { synchronized (listeners) { listeners.add(l); } }

    void removeListener(Listener l) { synchronized (listeners) { listeners.remove(l); } }

    private void notifyChanged() {
        main.post(new Runnable() {
            @Override public void run() {
                List<Listener> copy;
                synchronized (listeners) { copy = new ArrayList<>(listeners); }
                for (Listener l : copy) l.onPhotosChanged();
            }
        });
    }

    void refreshIfStale() {
        int days = ctx.getResources().getInteger(R.integer.landscape_refresh_days);
        long last = prefs.getLong("fetched", 0);
        boolean stale = System.currentTimeMillis() - last > days * 86400000L;
        if ((!stale && list().size() >= 3) || refreshing) return;
        refreshing = true;
        io.execute(new Runnable() {
            @Override public void run() {
                try {
                    fetch();
                } catch (Throwable t) {
                    Log.w(TAG, "landscape refresh failed: " + t);
                } finally {
                    refreshing = false;
                }
            }
        });
    }

    // ------------------------------------------------------------------ fetching

    private void fetch() throws Exception {
        String prefix = ctx.getString(R.string.landscape_galleries);
        int want = ctx.getResources().getInteger(R.integer.landscape_count);
        boolean themed = ctx.getResources().getBoolean(R.bool.unicorn_theme);
        List<String[]> candidates = new ArrayList<>();   // {url, caption}
        Set<String> seen = new HashSet<>();
        if (themed) {
            fetchThemed(want, candidates, seen);
        } else try {
            // 1. Commons keeps its featured nature photos in one gallery page per country.
            String list = API + "&list=allpages&apnamespace=4&aplimit=300&apprefix="
                    + URLEncoder.encode(prefix, "UTF-8");
            JSONObject lr = new JSONObject(new String(httpGet(list), "UTF-8"));
            JSONArray pagesArr = lr.getJSONObject("query").getJSONArray("allpages");
            List<String> galleries = new ArrayList<>();
            for (int i = 0; i < pagesArr.length(); i++) galleries.add(pagesArr.getJSONObject(i).getString("title"));
            Collections.shuffle(galleries);
            Log.i(TAG, "landscapes: " + galleries.size() + " galleries");
            // 2. Take the photos from a few random galleries until there are plenty to choose from.
            for (int g = 0; g < galleries.size() && g < 10 && candidates.size() < want * 2; g++) {
                String url = API + "&generator=images&gimlimit=50&titles=" + URLEncoder.encode(galleries.get(g), "UTF-8")
                        + "&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiurlwidth=1280"
                        + "&iiextmetadatafilter=ObjectName%7CArtist&iiextmetadatalanguage=en";
                JSONObject root = new JSONObject(new String(httpGet(url), "UTF-8"));
                JSONObject q = root.optJSONObject("query");
                JSONArray pages = q == null ? null : q.optJSONArray("pages");
                String country = galleries.get(g).substring(galleries.get(g).lastIndexOf('/') + 1);
                for (int i = 0; pages != null && i < pages.length(); i++) {
                    JSONObject p = pages.getJSONObject(i);
                    JSONArray infos = p.optJSONArray("imageinfo");
                    if (infos == null || infos.length() == 0) continue;
                    JSONObject ii = infos.getJSONObject(0);
                    int w = ii.optInt("width"), h = ii.optInt("height");
                    String thumb = ii.optString("thumburl", "");
                    if (h == 0 || w < 1280 || thumb.isEmpty() || !seen.add(thumb)) continue;
                    if (!"image/jpeg".equals(ii.optString("mime"))) continue;   // photos only, no flags or drawings
                    double ratio = w / (double) h;
                    if (ratio < 1.4 || ratio > 2.0) continue;      // keep it TV-shaped
                    JSONObject meta = ii.optJSONObject("extmetadata");
                    String name = metaValue(meta, "ObjectName");
                    if (name.isEmpty()) name = p.optString("title", "");
                    String full = clean(name);
                    boolean hasCountry = full.toLowerCase().contains(country.toLowerCase());
                    String place = shorten(full, hasCountry ? 52 : 40);
                    String caption = place.isEmpty() ? country : hasCountry ? place : place + ", " + country;
                    String artist = clean(metaValue(meta, "Artist"));
                    if (!artist.isEmpty() && artist.length() <= 26 && caption.length() + artist.length() <= 66) {
                        caption = caption + "  \u00b7  " + artist;
                    }
                    candidates.add(new String[]{thumb, caption});
                }
            }
            Log.i(TAG, "landscapes: " + candidates.size() + " candidates from Commons");
        } catch (Throwable t) {
            Log.w(TAG, "landscape query failed: " + t);
        }
        if (candidates.size() < 3 && !ctx.getResources().getBoolean(R.bool.unicorn_theme)) {
            for (String[] f : FALLBACK) {
                candidates.add(new String[]{"https://commons.wikimedia.org/wiki/Special:FilePath/"
                        + URLEncoder.encode(f[0].replace(' ', '_'), "UTF-8").replace("+", "%20") + "?width=1280", f[1]});
            }
        }
        Collections.shuffle(candidates);

        boolean firstRun = list().isEmpty();
        List<Photo> fresh = new ArrayList<>();
        long stamp = System.currentTimeMillis();
        for (int i = 0; i < candidates.size() && fresh.size() < want; i++) {
            String[] c = candidates.get(i);
            File out = new File(dir, "p" + stamp + "_" + i + ".jpg");
            try {
                byte[] data = httpGet(c[0]);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, o);
                if (o.outWidth < 640) continue;
                OutputStream os = new FileOutputStream(out);
                try { os.write(data); } finally { os.close(); }
                fresh.add(new Photo(out, c[1]));
                Log.i(TAG, "landscape: " + c[1]);
                if (firstRun) { setPhotos(fresh); }      // show the first ones as soon as they land
            } catch (Throwable t) {
                Log.w(TAG, "landscape download failed: " + c[0] + " " + t);
                //noinspection ResultOfMethodCallIgnored
                out.delete();
            }
        }
        if (fresh.size() >= 3 || (firstRun && !fresh.isEmpty())) {
            setPhotos(fresh);
            prefs.edit().putLong("fetched", System.currentTimeMillis()).apply();
            Log.i(TAG, "landscapes: " + fresh.size() + " photos ready");
        }
    }

    /**
     * Themed mode (the pink / unicorn TV): pull live imagery from a few Wikimedia Commons
     * categories (cherry blossoms, pink flowers, rainbows, unicorn art…) instead of the nature
     * galleries. Still refreshed on the same weekly schedule, just from a prettier, pinker source.
     */
    private void fetchThemed(int want, List<String[]> candidates, Set<String> seen) {
        for (String cat : ctx.getString(R.string.theme_categories).split("\\|")) {
            if (candidates.size() >= want * 2) break;
            cat = cat.trim();
            if (cat.isEmpty()) continue;
            try {
                String url = API + "&generator=categorymembers&gcmtype=file&gcmlimit=120&gcmtitle="
                        + URLEncoder.encode("Category:" + cat, "UTF-8")
                        + "&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiurlwidth=1280"
                        + "&iiextmetadatafilter=ObjectName&iiextmetadatalanguage=en";
                collectThemed(url, candidates, seen, cat);
            } catch (Throwable t) {
                Log.w(TAG, "theme category failed " + cat + ": " + t);
            }
        }
        // If the categories were thin, top up with a text search so the screen is never empty.
        if (candidates.size() < Math.max(6, want)) {
            for (String term : ctx.getString(R.string.theme_search).split("\\|")) {
                if (candidates.size() >= want * 2) break;
                term = term.trim();
                if (term.isEmpty()) continue;
                try {
                    String url = API + "&generator=search&gsrnamespace=6&gsrlimit=60&gsrsearch="
                            + URLEncoder.encode(term, "UTF-8")
                            + "&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiurlwidth=1280"
                            + "&iiextmetadatafilter=ObjectName&iiextmetadatalanguage=en";
                    collectThemed(url, candidates, seen, term);
                } catch (Throwable t) {
                    Log.w(TAG, "theme search failed " + term + ": " + t);
                }
            }
        }
    }

    private void collectThemed(String url, List<String[]> candidates, Set<String> seen, String label) throws Exception {
        JSONObject root = new JSONObject(new String(httpGet(url), "UTF-8"));
        JSONObject q = root.optJSONObject("query");
        JSONArray pages = q == null ? null : q.optJSONArray("pages");
        int added = 0;
        for (int i = 0; pages != null && i < pages.length(); i++) {
            JSONObject p = pages.getJSONObject(i);
            JSONArray infos = p.optJSONArray("imageinfo");
            if (infos == null || infos.length() == 0) continue;
            JSONObject ii = infos.getJSONObject(0);
            int w = ii.optInt("width"), h = ii.optInt("height");
            String thumb = ii.optString("thumburl", "");
            String mime = ii.optString("mime", "");
            if (h == 0 || w < 800 || thumb.isEmpty() || !seen.add(thumb)) continue;
            if (!"image/jpeg".equals(mime) && !"image/png".equals(mime)) continue;
            double ratio = w / (double) h;
            if (ratio < 1.15 || ratio > 2.5) continue;        // landscape-ish; the rest is center-cropped
            String name = metaValue(ii.optJSONObject("extmetadata"), "ObjectName");
            if (name.isEmpty()) name = p.optString("title", "");
            candidates.add(new String[]{thumb, shorten(clean(name), 48)});
            added++;
        }
        Log.i(TAG, "theme '" + label + "': +" + added + " (" + candidates.size() + " total)");
    }

    private synchronized void setPhotos(List<Photo> fresh) {
        photos.clear();
        photos.addAll(fresh);
        saveIndex();
        Set<String> keep = new HashSet<>();
        for (Photo p : photos) keep.add(p.file.getName());
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) if (!keep.contains(f.getName())) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        notifyChanged();
    }

    private static String metaValue(JSONObject meta, String key) {
        if (meta == null) return "";
        JSONObject o = meta.optJSONObject(key);
        return o == null ? "" : o.optString("value", "");
    }

    /** Turns a Commons title or HTML field into a short readable caption. */
    static String clean(String s) {
        if (s == null) return "";
        s = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString();
        s = s.replaceFirst("^File:", "").replaceAll("(?i)\\.(jpe?g|png|tiff?|webp)$", "").replace('_', ' ');
        s = s.replaceAll(",?\\s*\\(?\\d{4}-\\d{2}-\\d{2}.*$", "");     // dates and anything after
        s = s.replaceAll(",?\\s*\\b\\d{8}\\b.*$", "");
        s = s.replaceAll("(?i)\\b(img|dsc|dscf|pano|pan)[ _-]?\\d*\\b", "").replaceAll("\\b\\d{2}-\\d{4}\\b", "");
        s = s.replaceAll("\\s*\\(\\d+\\)$", "").replaceAll("[\\s_-]+\\d+$", "").replaceAll("[\\s,;:-]+$", "");
        return s.replaceAll("\\s+", " ").trim();
    }

    /** Cuts at a comma or space so captions stay on one line. */
    static String shorten(String s, int max) {
        if (s.length() <= max) return s;
        String cut = s.substring(0, max);
        int at = Math.max(cut.lastIndexOf(", "), cut.lastIndexOf(' '));
        if (at > max / 2) cut = cut.substring(0, at);
        return cut.replaceAll("[\\s,;:-]+$", "") + "…";
    }

    private static byte[] httpGet(String url) throws Exception {
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestProperty("User-Agent", UA);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                url = new URL(new URL(url), c.getHeaderField("Location")).toString();
                c.disconnect();
                continue;
            }
            if (code != 200) { c.disconnect(); throw new Exception("HTTP " + code); }
            InputStream in = c.getInputStream();
            try {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toByteArray();
            } finally {
                in.close();
                c.disconnect();
            }
        }
        throw new Exception("too many redirects");
    }

    // ------------------------------------------------------------------ index & decoding

    private void loadIndex() {
        try {
            JSONArray a = new JSONArray(prefs.getString("index", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                File f = new File(dir, o.getString("f"));
                if (f.exists()) photos.add(new Photo(f, o.optString("c", "")));
            }
        } catch (Throwable ignored) { }
    }

    private void saveIndex() {
        try {
            JSONArray a = new JSONArray();
            for (Photo p : photos) a.put(new JSONObject().put("f", p.file.getName()).put("c", p.caption));
            prefs.edit().putString("index", a.toString()).apply();
        } catch (Throwable ignored) { }
    }

    /** Decodes a photo at roughly screen size, 16-bit, to keep memory low. */
    static Bitmap decode(File f, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = s;
        d.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(f.getPath(), d);
    }
}
