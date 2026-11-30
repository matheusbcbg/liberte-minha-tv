package io.freemytv;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Whether a TMDB search result is the Watch Next title (SPEC2 §3.5): an exact title after plain(), the year within one
 * when known; or, for the first result only, a known year within one and a popular title. Plain Java (tested on the JDK).
 */
final class TitleMatch {
    private TitleMatch() {}

    /** The least popularity TMDB gives a title the first result may be taken on its year alone. */
    static final double POPULAR = 10;

    /** Recs.plain's rule, copied (the tests can't load Recs): no case, accents or punctuation; "+" reads " plus". */
    static String plain(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).replace("+", " plus").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** "and" in the languages apps write titles in: "Rick & Morty" (Max) is TMDB's "Rick and Morty". */
    private static final java.util.Set<String> AND = new java.util.HashSet<>(java.util.Arrays.asList(
            "and", "e", "y", "et", "und", "en", "og", "och", "i", "a"));

    /** plain() without "&" and the words for "and": only for comparing, never a key. */
    static String core(String s) {
        String p = plain(s);
        if (p.isEmpty()) return p;
        StringBuilder b = new StringBuilder(p.length());
        for (String w : p.split(" ")) {
            if (AND.contains(w)) continue;
            if (b.length() > 0) b.append(' ');
            b.append(w);
        }
        return b.length() == 0 ? p : b.toString();
    }

    /** WatchMatch's cache key: the app, a film or a show, and the plain title. */
    static String key(String pkg, String title, boolean movie) {
        return (movie ? "m|" : "t|") + (pkg == null ? "" : pkg) + "|" + plain(title);
    }

    /** "Rick and Morty: S7 E3", "Rick and Morty - Temporada 7", "Rick and Morty (2013)": what follows the show's name. */
    private static final java.util.regex.Pattern DECORATION = java.util.regex.Pattern.compile(
            "(?iu)\\s*(?:[-–—:|•]\\s*)?(?:\\b(?:s|t)\\s?\\d+\\s*[:.]?\\s*e\\s?\\d+|\\b(?:season|temporada|temp\\.|staffel|saison)\\s*\\d+"
                    + "|\\b(?:episode|episódio|episodio|ep\\.?)\\s*\\d+|\\(\\s*\\d{4}\\s*\\)).*$");

    /**
     * The searches worth trying for a Watch Next title, best first: the title as given, then without the season or
     * episode an app may have put in it, then the part before a ":" or " - " (a show's name before an episode's).
     * At most 3, no two the same after plain().
     */
    static java.util.List<String> queries(String title) {
        java.util.List<String> out = new java.util.ArrayList<>(3);
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (title == null) return out;
        String t = title.trim();
        add(out, seen, t);
        if (t.contains("&")) add(out, seen, t.replace("&", "and").replaceAll("\\s+", " "));
        add(out, seen, DECORATION.matcher(t).replaceFirst("").trim());
        for (String sep : new String[] {": ", " - ", " – ", " | "}) {
            int i = t.indexOf(sep);
            if (i > 0) {
                add(out, seen, t.substring(0, i).trim());
                break;
            }
        }
        while (out.size() > 3) out.remove(out.size() - 1);
        return out;
    }

    private static void add(java.util.List<String> out, java.util.Set<String> seen, String q) {
        String p = plain(q);
        if (p.length() >= 2 && seen.add(p)) out.add(q);
    }

    /**
     * wanted / wantYear: the Watch Next title and its year (0 unknown; shows always 0). title / original / year /
     * popularity: the result's. first: it is the search's first result.
     */
    static boolean accept(String wanted, int wantYear, String title, String original, int year, double popularity, boolean first) {
        String w = plain(wanted);
        if (w.isEmpty()) return false;
        boolean near = wantYear > 0 && year > 0 && Math.abs(year - wantYear) <= 1;
        boolean same = w.equals(plain(title)) || w.equals(plain(original))
                || core(wanted).equals(core(title)) || core(wanted).equals(core(original));
        if (same && (wantYear <= 0 || near)) return true;
        return first && near && popularity >= POPULAR;
    }

    /** How far ahead of the next same-name title the most popular must be to be taken without asking. */
    static final float CLEARLY = 3;
    private static final java.util.regex.Pattern SAID_YEAR = java.util.regex.Pattern.compile("^(.+?)\\s+((?:19|20)\\d\\d)$");

    /** The name before a year that ends the query ("duna 1984" → "duna"), or null. */
    static String withoutYear(String query) {
        if (query == null) return null;
        java.util.regex.Matcher m = SAID_YEAR.matcher(query.trim());
        return m.matches() ? m.group(1).trim() : null;
    }

    /**
     * A spoken (or linked) search's one sure result, or -1 for the list: the results whose title or original title is
     * the name said; failing that, the name before a year that ends it ("Duna 1984", that year within one). One of
     * them, or the most popular when CLEARLY ahead of the next. "and" said another way ("Rick e Morty") counts only
     * when the query has such a word: "a" and "i" are words of names too ("Robot" isn't "I, Robot").
     */
    static int voicePick(String query, String[] titles, String[] originals, int[] years, float[] popularity) {
        if (query == null || titles == null) return -1;
        int at = pick(query.trim(), 0, titles, originals, years, popularity);
        if (at != NONE) return at;
        String name = withoutYear(query);
        if (name == null) return -1;
        at = pick(name, Integer.parseInt(query.trim().substring(query.trim().length() - 4)), titles, originals, years, popularity);
        return at == NONE ? -1 : at;
    }

    /** "&", or an "and" word between two others ("Rick e Morty"; not "A Freira"'s article). */
    private static boolean saysAnd(String raw, String plain) {
        if (raw.contains("&")) return true;
        String[] w = plain.split(" ");
        for (int i = 1; i < w.length - 1; i++) if (AND.contains(w[i])) return true;
        return false;
    }

    private static final int NONE = -2;   // no result of that name (else -1: several, none sure)

    private static int pick(String name, int year, String[] titles, String[] originals, int[] years, float[] popularity) {
        String p = plain(name);
        if (p.isEmpty()) return NONE;
        boolean and = saysAnd(name, p);
        String c = core(name);
        int best = -1, count = 0;
        float bestPop = -1, nextPop = -1;
        for (int i = 0; i < titles.length; i++) {
            String t = titles[i], o = originals != null && i < originals.length ? originals[i] : null;
            boolean same = p.equals(plain(t)) || p.equals(plain(o)) || (and && (c.equals(core(t)) || c.equals(core(o))));
            if (!same) continue;
            int y = years != null && i < years.length ? years[i] : 0;
            if (year > 0 && (y <= 0 || Math.abs(y - year) > 1)) continue;
            float pop = popularity != null && i < popularity.length ? popularity[i] : 0;
            count++;
            if (pop > bestPop) {
                nextPop = bestPop;
                bestPop = pop;
                best = i;
            } else if (pop > nextPop) {
                nextPop = pop;
            }
        }
        if (count == 0) return NONE;
        if (count == 1) return best;
        return bestPop > 0 && bestPop >= CLEARLY * Math.max(nextPop, 0.01f) ? best : -1;
    }
}
