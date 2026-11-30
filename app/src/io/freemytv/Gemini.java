package io.freemytv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Gemini do app": what was said to the remote's mic on Explore's Buscar, sent to the Gemini API (generateContent,
 * stateless) with the person's own key, which goes only in the x-goog-api-key header, never in a URL, and is never
 * logged (only a request's status code is). At most MAX_CALLS a day (filesDir/gemini-calls.json), each ask within
 * GeminiPrompt.ASK_MS, no redirects. The answer comes back on the main thread, whatever happened: Explore must never
 * wait on it or crash.
 */
final class Gemini {
    private Gemini() {}

    static final String API = "https://generativelanguage.googleapis.com/v1beta/";
    private static final String FILE = "gemini-calls.json";
    private static final int MAX_CALLS = 200, MAX_BODY = 64 * 1024;
    /** Reply.status. */
    static final int OK = 0, REFUSED = 1, LIMIT = 2, FAILED = 3;

    /** Gemini's answer: an app's launch intent when it named one that is installed. */
    static final class Reply {
        final int status;
        final GeminiPrompt.Answer answer;   // null unless OK
        final Intent launch;                // the app to open, or null
        final String appLabel;

        Reply(int status, GeminiPrompt.Answer answer, Intent launch, String appLabel) {
            this.status = status;
            this.answer = answer;
            this.launch = launch;
            this.appLabel = appLabel;
        }
    }

    interface Callback { void done(Reply reply); }

    /** The setup of the last try that worked (a later ask starts there), or null: GeminiPrompt.first(MODEL). */
    private static volatile GeminiPrompt.Try worked;
    /** Its own thread: a slow answer never holds Explore's TMDB loads. */
    private static final java.util.concurrent.ThreadPoolExecutor NET = Safe.pool("gemini", 1);
    private static String day = "";   // guarded by Gemini.class
    private static int calls = -1;

    /** A Gemini key is set (given on the TV or built in). */
    static boolean on() {
        return !Recs.geminiKey().isEmpty();
    }

    /** Asks Gemini off the UI thread; cb on main, always once. */
    static void ask(Context c, String said, String language, Handler main, Callback cb) {
        final Context app = c.getApplicationContext();
        NET.execute(new Safe.Job("gemini", Tmdb.NOW) {
            @Override void work() {
                Reply r;
                try {
                    r = Gemini.run(app, said, language);
                } catch (Throwable t) {
                    Safe.log("gemini", t);
                    r = new Reply(FAILED, null, null, null);
                }
                final Reply reply = r;
                Safe.post(main, "gemini", () -> cb.done(reply));
            }
        });
    }

    private static Reply run(Context app, String said, String language) throws IOException, JSONException {
        String key = Recs.geminiKey();
        if (key.isEmpty()) return new Reply(FAILED, null, null, null);
        long start = android.os.SystemClock.elapsedRealtime();
        GeminiPrompt.Try t = worked != null ? worked : GeminiPrompt.first(GeminiPrompt.MODEL);
        while (t != null) {
            int timeout = GeminiPrompt.timeout(android.os.SystemClock.elapsedRealtime() - start);
            if (timeout <= 0) break;   // the ask's deadline
            if (!count(app)) return new Reply(LIMIT, null, null, null);
            int[] code = new int[1];
            String body = post(key, t.model, GeminiPrompt.body(t.model, said, language, t.schema, t.thinking), code, timeout);
            AppLog.w("gemini " + code[0]);
            int status = GeminiPrompt.status(code[0], body);
            if (status == GeminiPrompt.REFUSED) return new Reply(REFUSED, null, null, null);
            if (status == GeminiPrompt.LIMIT) return new Reply(LIMIT, null, null, null);
            if (status != GeminiPrompt.OK) {
                t = GeminiPrompt.next(t, status);   // 404: the fallback model; 400: barer, then the fallback
                continue;
            }
            worked = t;
            GeminiPrompt.Answer a = parse(body);
            if (a == null) return new Reply(FAILED, null, null, null);
            if (a.kind == GeminiPrompt.APP) {
                Object[] found = findApp(app.getPackageManager(), app.getPackageName(), a.app);
                if (found != null) return new Reply(OK, a, (Intent) found[0], (String) found[1]);
            }
            return new Reply(OK, a, null, null);
        }
        return new Reply(FAILED, null, null, null);
    }

    /** candidates[0]'s text parts (not its thoughts), as an Answer; null when there's no JSON object in it. */
    private static GeminiPrompt.Answer parse(String body) throws JSONException {
        JSONArray candidates = new JSONObject(body).optJSONArray("candidates");
        JSONObject content = candidates == null ? null : candidates.optJSONObject(0);
        content = content == null ? null : content.optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null) return null;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject p = parts.optJSONObject(i);
            if (p == null || p.optBoolean("thought")) continue;
            text.append(p.optString("text", ""));
        }
        String json = GeminiPrompt.jsonText(text.toString());
        if (json == null) return null;
        JSONObject o = new JSONObject(json);
        JSONArray list = o.optJSONArray("titles");
        int n = list == null ? 0 : Math.min(list.length(), 12);
        String[] types = new String[n], titles = new String[n];
        int[] years = new int[n];
        for (int i = 0; i < n; i++) {
            JSONObject t = list.optJSONObject(i);
            if (t == null) continue;
            types[i] = str(t, "type");
            titles[i] = str(t, "title");
            years[i] = t.isNull("year") ? 0 : t.optInt("year", 0);
        }
        return GeminiPrompt.answer(str(o, "kind"), str(o, "answer"), types, titles, years, str(o, "app"));
    }

    /** A string field, or "" (optString turns a JSON null into the text "null"). */
    private static String str(JSONObject o, String name) {
        return o.isNull(name) ? "" : o.optString(name, "");
    }

    /** {launch intent, label} of the installed TV app the model named, or null. */
    private static Object[] findApp(PackageManager pm, String self, String name) {
        List<ResolveInfo> found = new ArrayList<>();
        try {
            found.addAll(pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0));
            found.addAll(pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0));
        } catch (RuntimeException e) {
            Safe.log("gemini apps", e);
            return null;
        }
        List<String> pkgs = new ArrayList<>(), labels = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo r : found) {
            if (r.activityInfo == null || !seen.add(r.activityInfo.packageName)) continue;
            if (self.equals(r.activityInfo.packageName)) continue;
            CharSequence label = r.loadLabel(pm);
            pkgs.add(r.activityInfo.packageName);
            labels.add(label == null ? "" : label.toString());
        }
        int at = GeminiPrompt.appPick(name, labels.toArray(new String[0]));
        if (at < 0) return null;
        String pkg = pkgs.get(at);
        Intent launch = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (launch == null) launch = pm.getLaunchIntentForPackage(pkg);
        return launch == null ? null : new Object[] {launch, labels.get(at)};
    }

    /** One more call today, if today's MAX_CALLS aren't spent (the count is kept in a file, across restarts). */
    private static synchronized boolean count(Context app) {
        File f = new File(app.getFilesDir(), FILE);
        String today = TmdbPaths.today(System.currentTimeMillis());
        if (calls < 0) {
            calls = 0;
            if (f.exists() && f.length() < 4096) {
                try (InputStream in = new FileInputStream(f)) {
                    JSONObject o = new JSONObject(read(in, 4096));
                    day = o.optString("day", "");
                    calls = Math.max(0, o.optInt("calls", 0));
                } catch (IOException | JSONException e) {
                    Safe.log("gemini count", e);
                }
            }
        }
        if (!today.equals(day)) {
            day = today;
            calls = 0;
        }
        if (calls >= MAX_CALLS) return false;
        calls++;
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(new JSONObject().put("day", day).put("calls", calls).toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            Safe.log("gemini count", e);
        }
        return true;
    }

    /** POSTs the request: the answer's body (or the error's), and its HTTP code in code[0]. */
    private static String post(String key, String m, String json, int[] code, int timeout) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(API + "models/" + m + ":generateContent").openConnection();
        c.setInstanceFollowRedirects(false);   // the key would go along
        c.setConnectTimeout(timeout);
        c.setReadTimeout(timeout);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("x-goog-api-key", key);
        try {
            byte[] data = json.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(data);
            }
            code[0] = c.getResponseCode();
            InputStream in = code[0] >= 400 ? c.getErrorStream() : c.getInputStream();
            return in == null ? "" : read(in, MAX_BODY);
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in, int max) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) {
                if (out.size() + n > max) throw new IOException("too long");
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
