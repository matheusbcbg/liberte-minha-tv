package io.freemytv;

public final class GeminiPromptTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        // The request: what was said (escaped), the language, JSON out; thinking set only where the model has levels.
        String b = GeminiPrompt.body(GeminiPrompt.MODEL, "filme do \"Batman\"\nde 2022", "pt-BR", true);
        check(b.startsWith("{") && b.endsWith("}"), "an object");
        check(b.contains("\"systemInstruction\"") && b.contains("\"contents\"") && b.contains("\"role\":\"user\""), "the parts");
        check(b.contains("filme do \\\"Batman\\\"\\nde 2022"), "what was said, escaped");
        check(b.contains("pt-BR"), "the language");
        check(b.contains("\"responseMimeType\":\"application/json\"") && b.contains("\"responseSchema\""), "JSON with a schema");
        check(b.contains("\"thinkingLevel\":\"MINIMAL\""), "Gemini 3: minimal thinking");
        check(b.contains("\"maxOutputTokens\":2048"), "headroom so default thinking on a retry never starves JSON");
        check(!b.contains("AIza"), "never a key");
        check(GeminiPrompt.FALLBACK.equals("gemini-3.1-flash-lite") && !GeminiPrompt.FALLBACK.startsWith("gemini-2"),
                "active 3.1 Flash-Lite fallback (2.5 is deprecated)");
        String fbDefault = GeminiPrompt.body(GeminiPrompt.FALLBACK, "oi", "en", false);
        check(fbDefault.contains("\"thinkingLevel\":\"MINIMAL\"") && !fbDefault.contains("responseSchema"),
                "3.1 Flash-Lite without schema still sets minimal thinking");
        String legacy = GeminiPrompt.body("gemini-2.0-flash", "oi", "en", false);
        check(!legacy.contains("thinkingConfig"), "2.x models: a thinking level would be refused");
        String plain = GeminiPrompt.body(GeminiPrompt.MODEL, "oi", "en", false, false);
        check(!plain.contains("thinkingConfig") && !plain.contains("responseSchema"), "a try without schema or thinking");

        // Tries: a 400 drops the schema and the thinking level together, a second one moves to the fallback model.
        GeminiPrompt.Try first = GeminiPrompt.first(GeminiPrompt.MODEL);
        check(first.model.equals(GeminiPrompt.MODEL) && first.schema && first.thinking, "first: schema and minimal thinking");
        check(GeminiPrompt.first(GeminiPrompt.FALLBACK).thinking, "3.1 fallback: minimal thinking");
        GeminiPrompt.Try bare = GeminiPrompt.next(first, GeminiPrompt.BAD);
        check(bare != null && bare.model.equals(GeminiPrompt.MODEL) && !bare.schema && !bare.thinking, "400: no schema, no thinking");
        GeminiPrompt.Try fb = GeminiPrompt.next(bare, GeminiPrompt.BAD);
        check(fb != null && fb.model.equals(GeminiPrompt.FALLBACK) && !fb.schema && !fb.thinking, "400 again: the fallback model");
        check(GeminiPrompt.next(fb, GeminiPrompt.BAD) == null, "400 on the fallback, bare: give up");
        GeminiPrompt.Try missing = GeminiPrompt.next(first, GeminiPrompt.NOT_FOUND);
        check(missing != null && missing.model.equals(GeminiPrompt.FALLBACK) && missing.schema && missing.thinking,
                "404: the 3.1 fallback, with schema and minimal thinking");
        GeminiPrompt.Try missingBare = GeminiPrompt.next(missing, GeminiPrompt.BAD);
        check(missingBare != null && missingBare.model.equals(GeminiPrompt.FALLBACK) && !missingBare.schema && !missingBare.thinking,
                "400 on the fallback after 404: retry fallback bare");
        check(GeminiPrompt.next(missingBare, GeminiPrompt.BAD) == null, "400 on the bare fallback: give up");
        check(GeminiPrompt.next(missing, GeminiPrompt.NOT_FOUND) == null, "404 on the fallback: give up");
        check(GeminiPrompt.next(first, GeminiPrompt.FAILED) == null && GeminiPrompt.next(first, GeminiPrompt.OK) == null
                && GeminiPrompt.next(first, GeminiPrompt.LIMIT) == null && GeminiPrompt.next(first, GeminiPrompt.REFUSED) == null, "no retry");
        String fbBody = GeminiPrompt.body(fb.model, "oi", "en", fb.schema, fb.thinking);
        check(!fbBody.contains("thinkingConfig") && !fbBody.contains("responseSchema"), "the fallback's bare body");

        // One ask has a deadline: each try's timeout is what's left (at most 15 s), and none starts with too little.
        check(GeminiPrompt.timeout(0) == 15_000, "a full try");
        check(GeminiPrompt.timeout(GeminiPrompt.ASK_MS - 5_000) == 5_000, "what's left");
        check(GeminiPrompt.timeout(GeminiPrompt.ASK_MS - 1_000) == 0 && GeminiPrompt.timeout(GeminiPrompt.ASK_MS + 9_000) == 0, "too late");
        check(GeminiPrompt.ASK_MS <= 30_000, "an ask never takes much longer than half a minute");
        check(GeminiPrompt.quote("a\\b\t\u0001").equals("\"a\\\\b\\t\\u0001\""), "control characters escaped");

        // Keys: the soft shape check (the API decides).
        check(GeminiPrompt.cleanKey(" AIzaSyA1234567890abcdefghijklmnopqrstu \n").equals("AIzaSyA1234567890abcdefghijklmnopqrstu"), "a key");
        check(GeminiPrompt.cleanKey("AIza Sy-_9").isEmpty(), "too short");
        // AI Studio's newer keys: "AQ." and a longer token with dots (2026).
        String aq = "AQ.Ab8RN6Ixyz0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ_-0123456789.abcdEFGH";
        check(GeminiPrompt.cleanKey(" " + aq + "\n").equals(aq), "a new AQ. key");
        check(GeminiPrompt.cleanKey("AQ." + "x".repeat(300)).isEmpty(), "too long");
        check(GeminiPrompt.cleanKey("....................................").isEmpty(), "only dots");
        check(GeminiPrompt.cleanKey("<script>alert(1)</script>xxxxxxxxxxxxxxxxxxx").isEmpty() && GeminiPrompt.cleanKey(null).isEmpty(), "not a key");

        // Errors: a refused key, the free limit, a missing model, the rest.
        String invalid = "{\"error\":{\"code\":400,\"message\":\"API key not valid. Please pass a valid API key.\",\"status\":\"INVALID_ARGUMENT\","
                + "\"details\":[{\"@type\":\"type.googleapis.com/google.rpc.ErrorInfo\",\"reason\":\"API_KEY_INVALID\"}]}}";
        check(GeminiPrompt.status(200, "") == GeminiPrompt.OK, "200");
        check(GeminiPrompt.status(400, invalid) == GeminiPrompt.REFUSED, "API_KEY_INVALID");
        check(GeminiPrompt.status(403, "{\"error\":{\"status\":\"PERMISSION_DENIED\"}}") == GeminiPrompt.REFUSED, "403");
        check(GeminiPrompt.status(401, null) == GeminiPrompt.REFUSED, "401");
        check(GeminiPrompt.status(429, "{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}") == GeminiPrompt.LIMIT, "429");
        check(GeminiPrompt.status(404, "") == GeminiPrompt.NOT_FOUND, "404");
        check(GeminiPrompt.status(400, "{\"error\":{\"status\":\"INVALID_ARGUMENT\",\"message\":\"Unknown name responseSchema\"}}") == GeminiPrompt.BAD, "another 400");
        check(GeminiPrompt.status(500, "") == GeminiPrompt.FAILED && GeminiPrompt.status(503, null) == GeminiPrompt.FAILED, "5xx");

        // The model's text: the JSON object in it, fenced or not.
        check("{\"kind\":\"app\"}".equals(GeminiPrompt.jsonText("```json\n{\"kind\":\"app\"}\n```")), "fenced");
        check("{\"a\":{\"b\":1}}".equals(GeminiPrompt.jsonText(" {\"a\":{\"b\":1}} ")), "plain");
        check(GeminiPrompt.jsonText("no json") == null && GeminiPrompt.jsonText(null) == null && GeminiPrompt.jsonText("}{") == null, "none");

        // The answer: plain text, short, no markdown.
        check(GeminiPrompt.plainText("**Duna** é um *filme*  de\n\n2021.", 280).equals("Duna é um filme de 2021."), "markdown out");
        check(GeminiPrompt.plainText("# Título\n- um\n- dois", 280).equals("Título um dois"), "headings and bullets out");
        String longText = new String(new char[400]).replace('\0', 'a');
        String cut = GeminiPrompt.plainText(longText, 280);
        check(cut.length() == 280 && cut.endsWith("…"), "at most 280 characters");
        check(GeminiPrompt.plainText(null, 280).isEmpty(), "null");

        // Intent: titles, an app or an answer; anything unclear becomes an answer.
        GeminiPrompt.Answer t = GeminiPrompt.answer("titles", "Dois filmes:", new String[] {"movie", "tv", "song"},
                new String[] {"Dune", "The Bear", "Hello"}, new int[] {2021, 2022, 1983}, "");
        check(t.kind == GeminiPrompt.TITLES && t.titles.length == 3, "three titles");
        check(t.types[0] == GeminiPrompt.MOVIE && t.types[1] == GeminiPrompt.TV && t.types[2] == GeminiPrompt.ANY, "their types");
        check(t.years[0] == 2021 && t.text.equals("Dois filmes:"), "years and text");
        GeminiPrompt.Answer y = GeminiPrompt.answer("titles", "", new String[] {"movie"}, new String[] {"Metropolis"}, new int[] {12}, null);
        check(y.years[0] == 0, "a year that can't be one");
        GeminiPrompt.Answer many = GeminiPrompt.answer("titles", "", null, new String[] {"a1", "b2", "c3", "d4", "e5", "f6", "g7", "h8"}, null, null);
        check(many.titles.length == GeminiPrompt.MAX_TITLES && many.types[0] == GeminiPrompt.ANY, "at most six");
        GeminiPrompt.Answer blank = GeminiPrompt.answer("titles", "Nada.", null, new String[] {" ", null}, null, null);
        check(blank.kind == GeminiPrompt.ANSWER && blank.titles.length == 0, "no titles: an answer");
        GeminiPrompt.Answer app = GeminiPrompt.answer("app", "Abrindo.", null, null, null, " YouTube ");
        check(app.kind == GeminiPrompt.APP && app.app.equals("YouTube"), "an app");
        check(GeminiPrompt.answer("app", "?", null, null, null, "").kind == GeminiPrompt.ANSWER, "an app without a name");
        check(GeminiPrompt.answer("weather", "Sol.", null, null, null, null).kind == GeminiPrompt.ANSWER, "unknown kind");
        check(GeminiPrompt.answer(null, null, null, null, null, null).text.isEmpty(), "nothing");

        // The title's TMDB search and its pick: "title year" lets TitleMatch.voicePick check the year.
        check(GeminiPrompt.pickQuery("Dune", 2021).equals("Dune 2021") && GeminiPrompt.pickQuery("Dune", 0).equals("Dune"), "pick query");

        // Apps by label: accents, case and spaces don't count; exact first, then one that begins with the name.
        String[] labels = {"Netflix", "YouTube Kids", "YouTube", "Globoplay", "Prime Video", "Disney+", "Max"};
        check(GeminiPrompt.appPick("youtube", labels) == 2, "exact beats Kids");
        check(GeminiPrompt.appPick("Glóboplay", labels) == 3, "accents");
        check(GeminiPrompt.appPick("Prime", labels) == 4, "the start of the name");
        check(GeminiPrompt.appPick("Disney Plus", labels) == 5, "+ reads plus");
        check(GeminiPrompt.appPick("Spotify", labels) == -1 && GeminiPrompt.appPick("", labels) == -1 && GeminiPrompt.appPick(null, labels) == -1,
                "not installed");
        check(GeminiPrompt.appPick("You", new String[] {"YouTube", "YouTube Music"}) == -1, "two that begin with it: none sure");
        check(GeminiPrompt.appPick("M", labels) == -1, "one letter isn't a name");
        System.out.println("GeminiPrompt: " + assertions + " assertions passed");
    }
}
