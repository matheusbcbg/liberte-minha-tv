package io.freemytv;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;

/**
 * A title's IMDb score and Rotten Tomatoes Tomatometer (from OMDb, by IMDb id) and the two sites' pages. Pure Java
 * (no android.*, no org.json), so tests/RatingsTest.java checks it on the plain JDK.
 */
final class Ratings {
    static final String IMDB_HOST = "www.imdb.com", RT_HOST = "www.rottentomatoes.com";

    final String imdbId;
    final int imdb;        // tenths (78 = 7.8), or -1
    final int tomatometer; // 0 to 100, or -1
    final String rtUrl;    // RT's page or its search, or null

    Ratings(String imdbId, int imdb, int tomatometer, String rtUrl) {
        this.imdbId = imdbId;
        this.imdb = imdb;
        this.tomatometer = tomatometer;
        this.rtUrl = rtUrl;
    }

    boolean any() { return imdb > 0 || tomatometer >= 0; }

    /** OMDb's imdbRating ("7.8"), in tenths; -1 when missing or out of range. */
    static int imdbScore(String s) {
        if (s == null || !s.trim().matches("^\\d{1,2}(\\.\\d)?$")) return -1;
        int tenths = Math.round(Float.parseFloat(s.trim()) * 10);
        return tenths >= 1 && tenths <= 100 ? tenths : -1;
    }

    static String imdbText(int tenths, Locale l) {
        return String.format(l, "%.1f", tenths / 10f);
    }

    /** The Rotten Tomatoes value of OMDb's Ratings ("94%"); -1 when it isn't a percentage. */
    static int tomatometer(String s) {
        if (s == null || !s.trim().matches("^\\d{1,3}%$")) return -1;
        int n = Integer.parseInt(s.trim().substring(0, s.trim().length() - 1));
        return n <= 100 ? n : -1;
    }

    /** Rotten Tomatoes' own split: Fresh from 60%. */
    static boolean fresh(int tomatometer) { return tomatometer >= 60; }

    static boolean imdbTitleId(String id) {
        return id != null && id.matches("^tt\\d{7,10}$");
    }

    static String imdbUrl(String imdbId) {
        return imdbTitleId(imdbId) ? "https://" + IMDB_HOST + "/title/" + imdbId + "/" : null;
    }

    /** OMDb's tomatoURL when it is Rotten Tomatoes' (as https), else RT's search for the original title or the title. */
    static String rtUrl(String tomatoUrl, String title, String original) {
        if (tomatoUrl != null) {
            String u = tomatoUrl.trim();
            if (u.startsWith("http://")) u = "https://" + u.substring(7);
            if (u.startsWith("https://" + RT_HOST + "/") && u.matches("^[A-Za-z0-9:/._~%-]+$")) return u;
        }
        String q = original != null && !original.trim().isEmpty() ? original.trim() : title == null ? "" : title.trim();
        if (q.isEmpty()) return null;
        return "https://" + RT_HOST + "/search?search=" + encode(q);
    }

    /** OMDb's request path for a title (the key encoded), or null when imdbId isn't a title id. */
    static String omdbPath(String imdbId, String key) {
        if (!imdbTitleId(imdbId)) return null;
        return "/?i=" + imdbId + "&apikey=" + encode(key == null ? "" : key);
    }

    /** A browser that shows the page: not Android TV's stubs (an "no app" error screen), nor ourselves. */
    static boolean realBrowser(String pkg) {
        return pkg != null && !pkg.isEmpty() && !pkg.endsWith(".frameworkpackagestubs") && !pkg.equals("io.freemytv");
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
