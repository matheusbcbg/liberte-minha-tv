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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A title's IMDb score (from OMDb, by IMDb id, with an OMDb key) and Rotten Tomatoes Tomatometer, looked up only when
 * a detail page opens, and kept in filesDir/explore-ratings.json (800 titles, 7 days, "none" too). OMDb gives no
 * Tomatometer for series and often none for recent films, so then it comes from RT's own search page (the owner
 * allowed it, 2026-11): one or two pages per title, by name, in the film or series list, within a year of its release.
 * At most 300 calls a day to each; OMDb's key travels in the URL, so only a request's status code is ever logged.
 */
final class TitleRatings {
    private static final String FILE = "explore-ratings.json";
    private static final String HOST = "www.omdbapi.com";
    private static final long TTL = Ratings.keepFor(false);
    /** The file's rules: from 4, RT matches series qualifiers, reads series scorecards, caches per-season scores, and supports fallback keys. */
    private static final int VERSION = 4;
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
    private static int keyGen;
    private static boolean keyCleared;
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
        keySaved(null);
    }

    static void keySaved(Context c) {
        final int gen;
        synchronized (TitleRatings.class) {
            gen = ++keyGen;
            keyCleared = true;
            refused = 0;
            refusedAt = 0;
        }
        TitleRatings r = instance != null ? instance : get(c);
        if (r != null) {
            r.omdbRetryAt = 0;
            r.clearRefusal(gen);
        }
    }

    private static final class Entry {
        final long at;
        final Ratings r;       // null: nothing known
        final boolean omdb;    // OMDb was asked (else there was no key): IMDb's score is settled
        final boolean rt;      // the Tomatometer is settled (OMDb's, or RT's search was read)
        final boolean tv;      // TV series
        final boolean seasons; // RT series page was checked for per-season Tomatometers
        final String en;       // OMDb's (IMDb's English) title, for RT's search; null if not asked

        Entry(long at, Ratings r, boolean omdb, boolean rt, boolean tv, boolean seasons, String en) {
            this.at = at;
            this.r = r;
            this.omdb = omdb;
            this.rt = rt;
            this.tv = tv;
            this.seasons = seasons;
            this.en = en;
        }

        /** Kept 7 days, or 2 when a score asked for was missing (Ratings.keepFor). */
        boolean fresh(long now) {
            boolean missing = (omdb && (r == null || r.imdb <= 0)) || (rt && (r == null || r.tomatometer < 0));
            return now - at < Ratings.keepFor(missing) && now >= at;
        }
    }

    private final File file;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Map<String, List<Runnable>> looking = new ConcurrentHashMap<>();   // the pages waiting for each
    private volatile boolean loaded;
    private volatile long omdbRetryAt, rtRetryAt, fileMtime;   // each source's backoff: one failing doesn't stop the other
    private String day = "";
    private int calls, rtCalls;   // today's, guarded by this

    private TitleRatings(Context app) {
        file = new File(app.getFilesDir(), FILE);
        Safe.IO.execute(Safe.wrap("ratings read", this::read));
    }

    private static boolean validKey(String key) {
        return Ratings.imdbTitleId(key) || (key != null && key.matches("^(tv|movie):\\d+$"));
    }

    /** UI-safe: what's known about the title, or null (not known yet, or nothing). */
    Ratings cached(String key) {
        if (key == null) return null;
        Entry e = entries.get(key);
        return e == null || !e.fresh(System.currentTimeMillis()) ? null : e.r;
    }

    /** UI-safe: a lookup would bring something (nothing kept, or OMDb's key came since, or RT wasn't read yet). */
    boolean wanted(String key) {
        return wanted(key, false, 0);
    }

    boolean wanted(String key, boolean tv, int seasonsCount) {
        if (!validKey(key)) return false;
        Entry e = entries.get(key);
        Entry fresh = e != null && e.fresh(System.currentTimeMillis()) ? e : null;
        return omdbWanted(fresh) || rtWanted(fresh, tv, seasonsCount);
    }

    private boolean omdbWanted(Entry fresh) {
        return (fresh == null || !fresh.omdb) && on() && SystemClock.elapsedRealtime() >= omdbRetryAt;
    }

    private boolean rtWanted(Entry fresh, boolean tv, int seasonsCount) {
        if (SystemClock.elapsedRealtime() < rtRetryAt) return false;
        if (fresh == null || !fresh.rt) return true;
        return tv && seasonsCount > 1 && !fresh.seasons && fresh.r != null && Ratings.seriesPage(fresh.r.rtUrl);
    }

    /**
     * Looks the title up once; onDone on the main thread, whatever happened, also when the same title's lookup was
     * already on its way (a page opened again).
     */
    void lookup(String imdbId, boolean tv, int year, String title, String original, String[] cast, Runnable onDone) {
        lookup(imdbId, imdbId, tv, 0, year, title, original, cast, Tmdb.NOW, onDone);
    }

    void lookup(String cacheKey, String imdbId, boolean tv, int seasonsCount, int year, String title, String original,
                String[] cast, int priority, Runnable onDone) {
        if (!wanted(cacheKey, tv, seasonsCount)) {
            done(onDone);
            return;
        }
        List<Runnable> waiting = new ArrayList<>();
        if (onDone != null) waiting.add(onDone);
        synchronized (looking) {
            List<Runnable> already = looking.get(cacheKey);
            if (already != null) {
                if (onDone != null) already.add(onDone);
                return;
            }
            looking.put(cacheKey, waiting);
        }
        Tmdb.NET.execute(new Safe.Job("ratings", priority) {
            @Override
            void work() {
                try {
                    find(cacheKey, imdbId, tv, seasonsCount, year, title, original, cast);
                } finally {
                    List<Runnable> all;
                    synchronized (looking) {
                        all = looking.remove(cacheKey);
                    }
                    if (all != null) for (Runnable r : all) done(r);
                }
            }
        });
    }

    private void done(Runnable onDone) {
        if (onDone != null) Safe.post(main, "ratings", onDone);
    }

    /** Reloads the cache file on Safe.IO if another process updated it; onChanged runs on main only when it changed. */
    void sync(Runnable onChanged) {
        Safe.IO.execute(Safe.wrap("ratings sync", () -> {
            if (readIfChanged() && onChanged != null) done(onChanged);
        }));
    }

    // MARK: - Worker

    private static final class Refused extends IOException {
        Refused() { super("refused"); }
    }

    private void find(String cacheKey, String imdbId, boolean tv, int seasonsCount, int year, String title,
                      String original, String[] cast) {
        readIfChanged();   // at once when it's done (synchronized with the first read), or if another process updated the file
        if (!wanted(cacheKey, tv, seasonsCount)) return;   // it was in the file
        long now = System.currentTimeMillis();
        Entry known = entries.get(cacheKey);
        if (known != null && !known.fresh(now)) known = null;
        boolean omdbDone = known != null && known.omdb, rtDone = known != null && known.rt;
        boolean seasonsDone = known != null && known.seasons;
        String resolvedImdb = Ratings.imdbTitleId(imdbId) ? imdbId
                : (known != null && known.r != null && Ratings.imdbTitleId(known.r.imdbId) ? known.r.imdbId : null);
        int imdb = known != null && known.omdb && known.r != null ? known.r.imdb : -1;
        int tomato = known != null && known.rt && known.r != null ? known.r.tomatometer : -1;
        String rtUrl = known != null && known.rt && known.r != null ? known.r.rtUrl : null;
        int season = known != null && known.rt && known.r != null ? known.r.season : 0;
        Map<Integer, Integer> seasonScores = known != null && known.rt && known.r != null ? known.r.seasonScores : null;
        String en = known != null ? known.en : null;
        boolean rtNeeded = rtWanted(known, tv, seasonsCount);
        // Kept by 2.0.3 without OMDb's English title: asked again, once, for RT's search (Parasite, City of God).
        boolean omdbNeeded = omdbWanted(known) || (rtNeeded && omdbDone && en == null && known.omdb && on()
                && SystemClock.elapsedRealtime() >= omdbRetryAt);

        String key = Recs.omdbKey();
        if (omdbNeeded && !key.isEmpty()) {
            try {
                if (Ratings.imdbTitleId(resolvedImdb)) {
                    JSONObject json = new JSONObject(call(HOST, Ratings.omdbPath(resolvedImdb, key), false));
                    Ratings o = parse(json, resolvedImdb, title, original);
                    omdbDone = true;
                    en = json.optString("Title", "").trim();
                    if (o != null) {
                        imdb = o.imdb;
                        if (o.tomatometer >= 0) {
                            tomato = o.tomatometer;
                            rtUrl = o.rtUrl;
                            rtDone = true;
                        }
                    }
                } else {
                    List<String> qNames = new ArrayList<>();
                    Set<String> seenQ = new HashSet<>();
                    for (String n : new String[] {original, title}) {
                        if (n == null || !Ratings.latin(n) || !seenQ.add(Ratings.plain(n))) continue;
                        qNames.add(n.trim());
                    }
                    for (int i = 0; i < qNames.size() && i < 2; i++) {
                        String path = Ratings.omdbSearchPath(qNames.get(i), tv, year, key);
                        if (path == null) continue;
                        JSONObject json = new JSONObject(call(HOST, path, false));
                        if (!Ratings.omdbAccept(json.optString("Response"), json.optString("Type"), json.optString("Year"), tv, year)) continue;
                        String foundId = json.optString("imdbID", "").trim();
                        if (Ratings.imdbTitleId(foundId)) resolvedImdb = foundId;
                        en = json.optString("Title", "").trim();
                        Ratings o = parse(json, resolvedImdb, title, original);
                        if (o != null) {
                            imdb = o.imdb;
                            if (o.tomatometer >= 0) {
                                tomato = o.tomatometer;
                                rtUrl = o.rtUrl;
                                rtDone = true;
                            }
                        }
                        break;
                    }
                    omdbDone = true;
                }
            } catch (Refused e) {
                synchronized (TitleRatings.class) {
                    refused = key.hashCode();
                    refusedAt = System.currentTimeMillis();
                }
            } catch (IOException | JSONException | RuntimeException e) {
                omdbRetryAt = SystemClock.elapsedRealtime() + BACKOFF;   // the day's limit or the network: not again right away
                Safe.log("omdb", e);
            }
        }
        boolean needSeriesSeasons = tv && seasonsCount > 1 && !seasonsDone && Ratings.seriesPage(rtUrl);
        if ((!rtDone || needSeriesSeasons) && SystemClock.elapsedRealtime() >= rtRetryAt) {
            try {
                if (!rtDone) {
                    Ratings.RtHit hit = searchRt(tv, year, title, original, en, cast);
                    if (hit != null) {
                        tomato = hit.score;
                        rtUrl = hit.url;
                        season = 0;
                        if (tv && Ratings.seriesPage(hit.url) && (hit.score < 0 || seasonsCount > 1)) {
                            String html = call(Ratings.RT_HOST, hit.url.substring(("https://" + Ratings.RT_HOST).length()), true);
                            seasonScores = Ratings.rtSeasons(html);
                            seasonsDone = true;
                            if (hit.score < 0) {
                                int overall = Ratings.rtSeriesScore(html);
                                if (overall >= 0) {
                                    tomato = overall;
                                } else {
                                    int[] s = Ratings.rtSeason(html);
                                    if (s != null) {
                                        season = s[0];
                                        tomato = s[1];
                                    }
                                }
                            }
                        }
                    }
                    rtDone = true;
                } else if (needSeriesSeasons) {
                    String html = call(Ratings.RT_HOST, rtUrl.substring(("https://" + Ratings.RT_HOST).length()), true);
                    seasonScores = Ratings.rtSeasons(html);
                    seasonsDone = true;
                    if (tomato < 0) {
                        int overall = Ratings.rtSeriesScore(html);
                        if (overall >= 0) {
                            tomato = overall;
                        } else {
                            int[] s = Ratings.rtSeason(html);
                            if (s != null) {
                                season = s[0];
                                tomato = s[1];
                            }
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                rtRetryAt = SystemClock.elapsedRealtime() + BACKOFF;
                Safe.log("rt", e);
            }
        }
        if (!omdbDone && !rtDone) {
            write();   // a refusal, at most
            return;
        }
        Ratings r = new Ratings(resolvedImdb, imdb, tomato, rtUrl, season, seasonScores);
        store(cacheKey, new Entry(System.currentTimeMillis(), r.any() || rtUrl != null || resolvedImdb != null ? r : null,
                omdbDone, rtDone, tv, seasonsDone, en));
    }

    /**
     * RT's search: by IMDb's English title (RT names Parasite and City of God in English), the original name and the
     * title shown, skipping names RT can't search (no Latin letters) and repeats; the first page with a sure match.
     */
    private Ratings.RtHit searchRt(boolean tv, int year, String title, String original, String en, String[] cast) throws IOException {
        List<String> names = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String n : new String[] {en, original, title}) {
            if (n == null || !Ratings.latin(n) || !seen.add(Ratings.plain(n))) continue;
            names.add(n.trim());
        }
        String[] accept = {en, original, title};
        for (int i = 0; i < names.size() && i < 2; i++) {
            String url = Ratings.rtSearchUrl(names.get(i));
            if (url == null) continue;
            String path = url.substring(("https://" + Ratings.RT_HOST).length());
            Ratings.RtHit hit = Ratings.rtFind(call(Ratings.RT_HOST, path, true), tv, year, cast, accept);
            if (hit != null) return hit;
        }
        return null;
    }

    /** OMDb's answer: IMDb's score and the Rotten Tomatoes entry of its Ratings; null when it has neither. */
    static Ratings parse(JSONObject o, String imdbId, String title, String original) {
        if (o == null || !"True".equalsIgnoreCase(o.optString("Response"))) return null;
        int imdb = Ratings.imdbScore(o.optString("imdbRating", null));
        int rt = -1;
        JSONArray list = o.optJSONArray("Ratings");
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            if (r == null) continue;
            String src = r.optString("Source");
            if ("Rotten Tomatoes".equals(src)) rt = Ratings.tomatometer(r.optString("Value", null));
            else if (imdb <= 0 && "Internet Movie Database".equals(src)) imdb = Ratings.imdbScoreFromFraction(r.optString("Value", null));
        }
        if (imdb <= 0 && rt < 0) return null;
        return new Ratings(imdbId, imdb, rt, rt >= 0 ? Ratings.rtUrl(o.optString("tomatoURL", null), title, original) : null);
    }

    private String call(String host, String path, boolean rt) throws IOException {
        if (path == null) throw new IOException("id");
        synchronized (this) {
            String today = TmdbPaths.today(System.currentTimeMillis());
            if (!today.equals(day)) {
                day = today;
                calls = 0;
                rtCalls = 0;
            }
            if ((rt ? rtCalls : calls) >= MAX_CALLS) throw new IOException("quota");
            if (rt) rtCalls++;
            else calls++;
        }
        URL url = new URL("https://" + host + path);
        if (!host.equals(url.getHost())) throw new IOException("host");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(6000);
        c.setReadTimeout(10000);
        c.setRequestProperty("Accept", rt ? "text/html" : "application/json");
        c.setRequestProperty("User-Agent", rt ? "Mozilla/5.0 (Linux; Android TV) FreeMyTV" : "FreeMyTV");
        int code = c.getResponseCode();
        if (code != 200) {
            AppLog.w((rt ? "rt " : "omdb ") + code);
            InputStream err = c.getErrorStream();
            String body = err == null ? "" : read(err, 64 << 10);
            // OMDb answers 401 both to a wrong key and to the day's limit: only the first is the key's fault.
            if (!rt && code == 401 && body.contains("Invalid API key")) throw new Refused();
            throw new IOException("http");
        }
        return read(c.getInputStream(), rt ? 1 << 20 : 256 << 10);
    }

    private static String read(InputStream in, int max) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
                if (out.size() > max) throw new IOException("too big");
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } finally {
            in.close();
        }
    }

    // MARK: - The file

    private void store(String imdbId, Entry e) {
        entries.put(imdbId, e);
        if (entries.size() > MAX_TITLES) {
            List<Map.Entry<String, Entry>> all = new ArrayList<>(entries.entrySet());
            Collections.sort(all, (a, b) -> Long.compare(a.getValue().at, b.getValue().at));
            for (int i = 0; i < all.size() - MAX_TITLES; i++) entries.remove(all.get(i).getKey());
        }
        write();
    }

    private synchronized void read() {
        read(true);
    }

    private synchronized void read(boolean applyRefused) {
        if (loaded) return;
        try {
            readFile(applyRefused);
        } finally {
            loaded = true;
        }
    }

    private synchronized boolean readIfChanged() {
        return readIfChanged(true);
    }

    private synchronized boolean readIfChanged(boolean applyRefused) {
        if (!loaded) {
            read(applyRefused);
            return fileMtime != 0;
        }
        long m = file.isFile() ? file.lastModified() : 0;
        if (m != 0 && m != fileMtime) {
            readFile(applyRefused);
            return true;
        }
        return false;
    }

    private void readFile(boolean applyRefused) {
        if (!file.isFile()) return;
        fileMtime = file.lastModified();
        final int g;
        synchronized (TitleRatings.class) {
            g = keyGen;
        }
        try (InputStream in = new FileInputStream(file)) {
            JSONObject o = new JSONObject(read(in, 4 << 20));
            if (applyRefused) {
                synchronized (TitleRatings.class) {
                    if (g == keyGen && !keyCleared) {
                        refused = o.optInt("refused", 0);
                        refusedAt = o.optLong("refusedAt", 0);
                    }
                }
            }
            day = o.optString("day", "");
            calls = o.optInt("calls", 0);
            rtCalls = o.optInt("rtCalls", 0);
            JSONObject titles = o.optJSONObject("titles");
            boolean older = o.optInt("v", 0) < VERSION;
            long now = System.currentTimeMillis();
            for (Iterator<String> i = titles == null ? null : titles.keys(); i != null && i.hasNext(); ) {
                String id = i.next();
                JSONObject t = titles.optJSONObject(id);
                if (t == null || !validKey(id)) continue;
                long at = t.optLong("at");
                if (now - at > TTL || now < at) continue;   // 7 days at most; fresh() drops a miss after 2
                int imdb = t.optInt("i", -1), rt = t.optInt("rt", -1);
                String u = t.optString("u", "");
                String rtUrl = u.startsWith("https://" + Ratings.RT_HOST + "/") ? u : null;
                int se = t.optInt("se", 0);
                String rid = t.optString("id", "");
                String resolvedImdb = Ratings.imdbTitleId(id) ? id : (Ratings.imdbTitleId(rid) ? rid : null);
                Map<Integer, Integer> ss = null;
                JSONObject sso = t.optJSONObject("ss");
                if (sso != null) {
                    ss = new HashMap<>();
                    for (Iterator<String> si = sso.keys(); si.hasNext(); ) {
                        String sk = si.next();
                        try {
                            int sn = Integer.parseInt(sk), sc = sso.optInt(sk, -1);
                            if (sn > 0 && sc >= 0 && sc <= 100) ss.put(sn, sc);
                        } catch (NumberFormatException ignored) {}
                    }
                }
                Ratings r = new Ratings(resolvedImdb, imdb >= 1 && imdb <= 100 ? imdb : -1, rt >= 0 && rt <= 100 ? rt : -1, rtUrl,
                        se > 0 && se < 1000 ? se : 0, ss);
                if (!r.any() && rtUrl == null && resolvedImdb == null) r = null;
                // Kept by 2.0.3 (no "o"): OMDb only, so RT is settled only where OMDb had its score.
                boolean omdb = t.optBoolean("o", true), rtKnown = t.has("s") ? t.optBoolean("s") : r != null && r.tomatometer >= 0;
                boolean isTv = t.optBoolean("tv", id.startsWith("tv:") || Ratings.seriesPage(rtUrl));
                boolean seasons = t.optBoolean("sc", false);
                if (older && (r == null || r.tomatometer < 0 || (isTv && r.seasonScores.isEmpty()))) rtKnown = false;
                String en = t.has("n") ? t.optString("n", "") : null;
                Entry cur = entries.get(id);
                if (cur == null || at > cur.at) entries.put(id, new Entry(at, r, omdb, rtKnown, isTv, seasons, en));
            }
        } catch (IOException | JSONException | RuntimeException e) {
            Safe.log("ratings read", e);
        }
    }

    /** Reloads any newer entries from disk before persisting the cleared refusal so :home never clobbers :explore's cache. */
    private void clearRefusal(final int gen) {
        Safe.IO.execute(Safe.wrap("ratings write", () -> {
            synchronized (this) {
                readIfChanged(false);
                synchronized (TitleRatings.class) {
                    refused = 0;
                    refusedAt = 0;
                }
                if (writeNow()) {
                    synchronized (TitleRatings.class) {
                        if (keyGen == gen) keyCleared = false;
                    }
                }
            }
        }));
    }

    /** On Safe.IO: the whole file again (.part, then renamed). */
    private void write() {
        Safe.IO.execute(Safe.wrap("ratings write", this::writeNow));
    }

    private boolean writeNow() {
        try {
            JSONObject o = new JSONObject();
            synchronized (this) {
                o.put("day", day);
                o.put("calls", calls);
                o.put("rtCalls", rtCalls);
                o.put("v", VERSION);
            }
            synchronized (TitleRatings.class) {
                o.put("refused", refused);
                o.put("refusedAt", refusedAt);
            }
            JSONObject titles = new JSONObject();
            Set<String> ids = new HashSet<>(entries.keySet());
            for (String id : ids) {
                Entry e = entries.get(id);
                if (e == null) continue;
                JSONObject t = new JSONObject();
                t.put("at", e.at);
                t.put("o", e.omdb);
                t.put("s", e.rt);
                if (e.tv) t.put("tv", true);
                if (e.seasons) t.put("sc", true);
                if (e.en != null) t.put("n", e.en);
                if (e.r != null) {
                    if (e.r.imdbId != null && !e.r.imdbId.equals(id)) t.put("id", e.r.imdbId);
                    t.put("i", e.r.imdb);
                    t.put("rt", e.r.tomatometer);
                    if (e.r.rtUrl != null) t.put("u", e.r.rtUrl);
                    if (e.r.season > 0) t.put("se", e.r.season);
                    if (!e.r.seasonScores.isEmpty()) {
                        JSONObject sso = new JSONObject();
                        for (Map.Entry<Integer, Integer> se : e.r.seasonScores.entrySet()) {
                            sso.put(String.valueOf(se.getKey()), se.getValue());
                        }
                        t.put("ss", sso);
                    }
                }
                titles.put(id, t);
            }
            o.put("titles", titles);
            BrProviders.writeAtomically(file, o.toString().getBytes(StandardCharsets.UTF_8));
            fileMtime = file.lastModified();
            return true;
        } catch (IOException | JSONException e) {
            Safe.log("ratings write", e);
            return false;
        }
    }
}
