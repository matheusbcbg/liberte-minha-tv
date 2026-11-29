package io.freemytv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A title's IMDb score and Rotten Tomatoes Tomatometer from OMDb (by IMDb id), looked up only when a detail page
 * opens with an OMDb key set, and kept in filesDir/explore-ratings.json (800 titles, 7 days, "none" too). At most 300
 * calls a day (the free key allows 1,000); the key travels in the URL, so only a request's status code is ever logged.
 */
final class TitleRatings {
    private static final String FILE = "explore-ratings.json";
    private static final String HOST = "www.omdbapi.com";
    private static final long TTL = 7L * 24 * 3600_000L;
    private static final int MAX_TITLES = 800, MAX_CALLS = 300;
    private static final long BACKOFF = 10 * 60_000L;

    private static TitleRatings instance;

    static synchronized TitleRatings get(Context c) {
        if (instance == null && c != null) instance = new TitleRatings(c.getApplicationContext());
        return instance;
    }

    /** Refused key's hashCode (OMDb said "Invalid API key!") and when, from the file; 0 = none. */
    private static volatile int refused;
    private static volatile long refusedAt;
    private static volatile boolean keySaved;
    private static final long REFUSED_FOR = 24 * 3600_000L;   // a new key works once its e-mail's link is opened

    /** An OMDb key is set and OMDb hasn't refused it in the last day. */
    static boolean on() {
        String key = Recs.omdbKey();
        if (key.isEmpty()) return false;
        long since = System.currentTimeMillis() - refusedAt;
        return refused == 0 || refused != key.hashCode() || since > REFUSED_FOR || since < 0;
    }

    /** A key was saved in Settings (OMDb just accepted it): a refusal from before doesn't count. */
    static void keySaved() {
        keySaved = true;   // the file, if not read yet, mustn't bring the refusal back
        refused = 0;
        refusedAt = 0;
        TitleRatings r = instance;
        if (r != null) r.write();
    }

    private static final class Entry {
        final long at;
        final Ratings r;   // null: OMDb has nothing for it

        Entry(long at, Ratings r) {
            this.at = at;
            this.r = r;
        }
    }

    private final File file;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Set<String> looking = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private volatile boolean loaded;
    private volatile long retryAt;
    private String day = "";
    private int calls;   // today's, guarded by this

    private TitleRatings(Context app) {
        file = new File(app.getFilesDir(), FILE);
        Safe.IO.execute(Safe.wrap("ratings read", this::read));
    }

    /** UI-safe: what OMDb said about the title, or null (not known yet, or nothing). */
    Ratings cached(String imdbId) {
        if (imdbId == null) return null;
        Entry e = entries.get(imdbId);
        return e == null || System.currentTimeMillis() - e.at > TTL ? null : e.r;
    }

    /** Looks the title up once (NOW priority: the page is open); onDone on the main thread, whatever happened. */
    void lookup(String imdbId, String title, String original, Runnable onDone) {
        Entry known = imdbId == null ? null : entries.get(imdbId);
        boolean fresh = known != null && System.currentTimeMillis() - known.at < TTL;
        if (fresh || !Ratings.imdbTitleId(imdbId) || !on() || SystemClock.elapsedRealtime() < retryAt || !looking.add(imdbId)) {
            done(onDone);
            return;
        }
        Tmdb.NET.execute(new Safe.Job("ratings", Tmdb.NOW) {
            @Override
            void work() {
                try {
                    find(imdbId, title, original);
                } finally {
                    looking.remove(imdbId);
                    done(onDone);
                }
            }
        });
    }

    private void done(Runnable onDone) {
        if (onDone != null) Safe.post(main, "ratings", onDone);
    }

    // MARK: - Worker

    private static final class Refused extends IOException {
        Refused() { super("refused"); }
    }

    private void find(String imdbId, String title, String original) {
        if (!loaded) read();
        Entry known = entries.get(imdbId);
        if (known != null && System.currentTimeMillis() - known.at < TTL) return;   // it was in the file
        String key = Recs.omdbKey();
        if (key.isEmpty()) return;
        try {
            JSONObject o = new JSONObject(call(Ratings.omdbPath(imdbId, key)));
            store(imdbId, parse(o, imdbId, title, original));
        } catch (Refused e) {
            refused = key.hashCode();
            refusedAt = System.currentTimeMillis();
            write();
        } catch (IOException | JSONException | RuntimeException e) {
            retryAt = SystemClock.elapsedRealtime() + BACKOFF;   // the day's limit or the network: not again right away
            Safe.log("omdb", e);
        }
    }

    /** OMDb's answer: IMDb's score and the Rotten Tomatoes entry of its Ratings; null when it has neither. */
    static Ratings parse(JSONObject o, String imdbId, String title, String original) {
        if (o == null || !"True".equalsIgnoreCase(o.optString("Response"))) return null;
        int imdb = Ratings.imdbScore(o.optString("imdbRating", null));
        int rt = -1;
        JSONArray list = o.optJSONArray("Ratings");
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            if (r != null && "Rotten Tomatoes".equals(r.optString("Source"))) rt = Ratings.tomatometer(r.optString("Value", null));
        }
        if (imdb <= 0 && rt < 0) return null;
        return new Ratings(imdbId, imdb, rt, rt >= 0 ? Ratings.rtUrl(o.optString("tomatoURL", null), title, original) : null);
    }

    private String call(String path) throws IOException {
        if (path == null) throw new IOException("id");
        synchronized (this) {
            String today = TmdbPaths.today(System.currentTimeMillis());
            if (!today.equals(day)) {
                day = today;
                calls = 0;
            }
            if (calls >= MAX_CALLS) throw new IOException("quota");
            calls++;
        }
        URL url = new URL("https://" + HOST + path);
        if (!HOST.equals(url.getHost())) throw new IOException("host");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(6000);
        c.setReadTimeout(10000);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "FreeMyTV");
        int code = c.getResponseCode();
        if (code != 200) {
            AppLog.w("omdb " + code);
            InputStream err = c.getErrorStream();
            String body = err == null ? "" : read(err);
            // OMDb answers 401 both to a wrong key and to the day's limit: only the first is the key's fault.
            if (code == 401 && body.contains("Invalid API key")) throw new Refused();
            throw new IOException("http");
        }
        return read(c.getInputStream());
    }

    private static String read(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
                if (out.size() > (256 << 10)) throw new IOException("too big");
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } finally {
            in.close();
        }
    }

    // MARK: - The file

    private void store(String imdbId, Ratings r) {
        entries.put(imdbId, new Entry(System.currentTimeMillis(), r));
        if (entries.size() > MAX_TITLES) {
            List<Map.Entry<String, Entry>> all = new ArrayList<>(entries.entrySet());
            Collections.sort(all, (a, b) -> Long.compare(a.getValue().at, b.getValue().at));
            for (int i = 0; i < all.size() - MAX_TITLES; i++) entries.remove(all.get(i).getKey());
        }
        write();
    }

    private synchronized void read() {
        if (loaded) return;
        loaded = true;
        if (!file.isFile()) return;
        try (InputStream in = new FileInputStream(file)) {
            JSONObject o = new JSONObject(read(in));
            if (!keySaved) {
                refused = o.optInt("refused", 0);
                refusedAt = o.optLong("refusedAt", 0);
            }
            day = o.optString("day", "");
            calls = o.optInt("calls", 0);
            JSONObject titles = o.optJSONObject("titles");
            long now = System.currentTimeMillis();
            for (Iterator<String> i = titles == null ? null : titles.keys(); i != null && i.hasNext(); ) {
                String id = i.next();
                JSONObject t = titles.optJSONObject(id);
                if (t == null || !Ratings.imdbTitleId(id)) continue;
                long at = t.optLong("at");
                if (now - at > TTL || now < at) continue;
                Ratings r = null;
                if (t.has("i") || t.has("rt")) {
                    int imdb = t.optInt("i", -1), rt = t.optInt("rt", -1);
                    String u = t.optString("u", "");
                    String rtUrl = u.startsWith("https://" + Ratings.RT_HOST + "/") ? u : null;
                    r = new Ratings(id, imdb >= 1 && imdb <= 100 ? imdb : -1, rt >= 0 && rt <= 100 ? rt : -1, rtUrl);
                    if (!r.any()) r = null;
                }
                entries.put(id, new Entry(at, r));
            }
        } catch (IOException | JSONException | RuntimeException e) {
            Safe.log("ratings read", e);
        }
    }

    /** On Safe.IO: the whole file again (.part, then renamed). */
    private void write() {
        Safe.IO.execute(Safe.wrap("ratings write", () -> {
            try {
                JSONObject o = new JSONObject();
                synchronized (this) {
                    o.put("day", day);
                    o.put("calls", calls);
                }
                o.put("refused", refused);
                o.put("refusedAt", refusedAt);
                JSONObject titles = new JSONObject();
                Set<String> ids = new HashSet<>(entries.keySet());
                for (String id : ids) {
                    Entry e = entries.get(id);
                    if (e == null) continue;
                    JSONObject t = new JSONObject();
                    t.put("at", e.at);
                    if (e.r != null) {
                        t.put("i", e.r.imdb);
                        t.put("rt", e.r.tomatometer);
                        if (e.r.rtUrl != null) t.put("u", e.r.rtUrl);
                    }
                    titles.put(id, t);
                }
                o.put("titles", titles);
                BrProviders.writeAtomically(file, o.toString().getBytes(StandardCharsets.UTF_8));
            } catch (IOException | JSONException e) {
                Safe.log("ratings write", e);
            }
        }));
    }
}
