package io.freemytv;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Gemini's side that needs no Android (tested on the JDK): the generateContent request, what its errors mean, and what
 * the model's JSON answer becomes (titles to look up on TMDB, an app to open, or a short answer to show). Gemini reads
 * it; the key never goes in here.
 */
final class GeminiPrompt {
    private GeminiPrompt() {}

    /** The free tier's light model (thinking minimal by default), and the one asked when it isn't served (404). */
    static final String MODEL = "gemini-3.5-flash-lite", FALLBACK = "gemini-2.5-flash-lite";
    static final int MAX_TITLES = 6, MAX_TEXT = 280;
    /** status(): what an HTTP answer means. */
    static final int OK = 0, REFUSED = 1, LIMIT = 2, NOT_FOUND = 3, BAD = 4, FAILED = 5;
    /** Answer.kind. */
    static final int ANSWER = 0, TITLES = 1, APP = 2;
    /** Answer.types. */
    static final int ANY = 0, MOVIE = 1, TV = 2;

    private static final String SYSTEM =
            "Você é o assistente de voz de uma TV, dentro do Liberte minha TV, um app brasileiro de tela inicial para Google TV. "
            + "A pessoa falou pelo microfone do controle remoto. Entenda o pedido e responda SOMENTE com um objeto JSON: "
            + "{\"kind\":\"titles\"|\"app\"|\"answer\",\"answer\":texto,\"titles\":[{\"type\":\"movie\"|\"tv\",\"title\":título,\"year\":ano}],\"app\":nome}. "
            + "Use \"titles\" quando ela quer ver, achar ou receber sugestões de filmes ou séries: até 6, cada um com o título "
            + "original (ou em inglês) e o ano de lançamento, e em \"answer\" uma frase sobre eles. "
            + "Use \"app\" quando ela quer abrir um aplicativo: o nome dele em \"app\", como aparece na TV (Netflix, YouTube, Globoplay...). "
            + "Para qualquer outra coisa use \"answer\". Em \"answer\", até 280 caracteres, texto simples sem markdown, "
            + "no idioma da pessoa: %s. Não invente títulos que não existem.";

    private static final String SCHEMA = "{\"type\":\"OBJECT\",\"properties\":{"
            + "\"kind\":{\"type\":\"STRING\",\"enum\":[\"titles\",\"app\",\"answer\"]},"
            + "\"answer\":{\"type\":\"STRING\"},"
            + "\"titles\":{\"type\":\"ARRAY\",\"items\":{\"type\":\"OBJECT\",\"properties\":{"
            + "\"type\":{\"type\":\"STRING\",\"enum\":[\"movie\",\"tv\"]},\"title\":{\"type\":\"STRING\"},\"year\":{\"type\":\"INTEGER\"}},"
            + "\"required\":[\"type\",\"title\"]}},"
            + "\"app\":{\"type\":\"STRING\"}},"
            + "\"required\":[\"kind\",\"answer\"]}";

    /**
     * generateContent's body. schema: structured output (responseSchema); without it the prompt alone asks for JSON.
     * Gemini 3 and newer take a thinking level (minimal); older models refuse one, and 2.5 Flash-Lite thinks not at all.
     */
    static String body(String model, String said, String language, boolean schema) {
        return body(model, said, language, schema, thinks(model));
    }

    /** As above, with the thinking level only when asked for (a try that was refused goes without it). */
    static String body(String model, String said, String language, boolean schema, boolean thinking) {
        StringBuilder b = new StringBuilder(2048);
        b.append("{\"systemInstruction\":{\"parts\":[{\"text\":")
                .append(quote(String.format(Locale.ROOT, SYSTEM, language == null || language.isEmpty() ? "pt-BR" : language)))
                .append("}]},\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":").append(quote(said == null ? "" : said))
                .append("}]}],\"generationConfig\":{\"responseMimeType\":\"application/json\"");
        if (schema) b.append(",\"responseSchema\":").append(SCHEMA);
        if (thinking) b.append(",\"thinkingConfig\":{\"thinkingLevel\":\"MINIMAL\"}");
        b.append(",\"maxOutputTokens\":512}}");
        return b.toString();
    }

    /** Gemini 3 and newer take a thinking level; 2.x models refuse one. */
    static boolean thinks(String model) {
        return model != null && !model.startsWith("gemini-2");
    }

    /** One try's setup: the model, and whether it gets the schema and the thinking level. */
    static final class Try {
        final String model;
        final boolean schema, thinking;

        Try(String model, boolean schema, boolean thinking) {
            this.model = model;
            this.schema = schema;
            this.thinking = thinking;
        }
    }

    static Try first(String model) {
        return new Try(model, true, thinks(model));
    }

    /**
     * The try after one that failed, or null to stop: a model not served (404) moves to FALLBACK; a refused request
     * (400) goes once more without the schema and the thinking level, then to FALLBACK, bare.
     */
    static Try next(Try t, int status) {
        if (t == null) return null;
        if (status == NOT_FOUND) return FALLBACK.equals(t.model) ? null : new Try(FALLBACK, t.schema, false);
        if (status != BAD) return null;
        if (t.schema || t.thinking) return new Try(t.model, false, false);
        return FALLBACK.equals(t.model) ? null : new Try(FALLBACK, false, false);
    }

    /** One ask's deadline: the tries together stop after this. */
    static final int ASK_MS = 25_000, TRY_MS = 15_000, MIN_TRY_MS = 3_000;

    /** A try's timeout, this long into the ask: what's left, at most TRY_MS; 0 when too little is left to start one. */
    static int timeout(long elapsedMs) {
        long left = ASK_MS - Math.max(0, elapsedMs);
        return left < MIN_TRY_MS ? 0 : (int) Math.min(TRY_MS, left);
    }

    /** A JSON string literal. */
    static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 16).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private static final Pattern KEY = Pattern.compile("(?=.*[A-Za-z0-9])[A-Za-z0-9._-]{30,256}");

    /**
     * A key as pasted (spaces taken out), or "" when it can't be one: AI Studio's older keys are "AIza" and 35 more, its
     * newer ones "AQ." and a longer token with dots. Only a soft shape check: the API decides.
     */
    static String cleanKey(String pasted) {
        String key = pasted == null ? "" : pasted.replaceAll("\\s+", "");
        return KEY.matcher(key).matches() ? key : "";
    }

    /** What an HTTP answer means: a refused key (never retried), the free limit, a model not served, or a failure. */
    static int status(int http, String errorBody) {
        if (http >= 200 && http < 300) return OK;
        if (http == 401 || http == 403) return REFUSED;
        if (http == 400) return errorBody != null && errorBody.contains("API_KEY_INVALID") ? REFUSED : BAD;
        if (http == 429) return LIMIT;
        if (http == 404) return NOT_FOUND;
        return FAILED;
    }

    /** The JSON object in the model's text (it may come in a ```json fence), or null. */
    static String jsonText(String text) {
        if (text == null) return null;
        int a = text.indexOf('{'), z = text.lastIndexOf('}');
        return a >= 0 && z > a ? text.substring(a, z + 1) : null;
    }

    private static final Pattern LINE_MARK = Pattern.compile("(?m)^[ \\t]*(#{1,6}|[-*•]|\\d{1,2}[.)])[ \\t]+");

    /** Plain text for one note: no markdown, one line, at most max characters (an ellipsis when cut). */
    static String plainText(String s, int max) {
        if (s == null) return "";
        String t = LINE_MARK.matcher(s).replaceAll("");
        t = t.replace("**", "").replace("__", "").replace("`", "").replace("*", "");
        t = t.replaceAll("\\s+", " ").trim();
        if (t.length() > max) t = t.substring(0, max - 1) + "…";
        return t;
    }

    /** The model's answer, checked: kind, its text, the titles (with their types and years) and the app's name. */
    static final class Answer {
        final int kind;
        final String text;
        final String[] titles;
        final int[] types, years;
        final String app;

        Answer(int kind, String text, String[] titles, int[] types, int[] years, String app) {
            this.kind = kind;
            this.text = text;
            this.titles = titles;
            this.types = types;
            this.years = years;
            this.app = app;
        }
    }

    /** What the model said becomes an Answer; titles without names or an app without one make it a plain answer. */
    static Answer answer(String kind, String text, String[] types, String[] titles, int[] years, String app) {
        String[] names = new String[MAX_TITLES];
        int[] kinds = new int[MAX_TITLES], ys = new int[MAX_TITLES];
        int n = 0;
        for (int i = 0; titles != null && i < titles.length && n < MAX_TITLES; i++) {
            String t = titles[i] == null ? "" : titles[i].replaceAll("\\s+", " ").trim();
            if (t.isEmpty()) continue;
            if (t.length() > 100) t = t.substring(0, 100);
            String type = types != null && i < types.length ? types[i] : null;
            int y = years != null && i < years.length ? years[i] : 0;
            names[n] = t;
            kinds[n] = "movie".equals(type) ? MOVIE : "tv".equals(type) ? TV : ANY;
            ys[n] = y >= 1870 && y <= 2100 ? y : 0;
            n++;
        }
        String a = app == null ? "" : app.replaceAll("\\s+", " ").trim();
        if (a.length() > 60) a = a.substring(0, 60);
        int k = "titles".equals(kind) && n > 0 ? TITLES : "app".equals(kind) && !a.isEmpty() ? APP : ANSWER;
        return new Answer(k, plainText(text, MAX_TEXT), java.util.Arrays.copyOf(names, n), java.util.Arrays.copyOf(kinds, n),
                java.util.Arrays.copyOf(ys, n), a);
    }

    /** What TitleMatch.voicePick is given for a title: "Dune 2021" (the year checked), or the name alone. */
    static String pickQuery(String title, int year) {
        return year > 0 ? title + " " + year : title;
    }

    /**
     * The installed app the model named, by label: the same name (case, accents, spaces and "+" as "plus" don't count),
     * else the only label that begins with it as a word ("Prime" → "Prime Video"). -1 when none is sure.
     */
    static int appPick(String wanted, String[] labels) {
        String w = TitleMatch.plain(wanted);
        if (w.length() < 2 || labels == null) return -1;
        String tight = w.replace(" ", "");
        for (int i = 0; i < labels.length; i++) if (TitleMatch.plain(labels[i]).replace(" ", "").equals(tight)) return i;
        int found = -1;
        for (int i = 0; i < labels.length; i++) {
            if (!TitleMatch.plain(labels[i]).startsWith(w + " ")) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }
}
