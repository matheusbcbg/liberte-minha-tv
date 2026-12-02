package io.freemytv;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    final int season;      // a series' Tomatometer is this season's (RT gives the series none), or 0
    final Map<Integer, Integer> seasonScores; // season number -> Tomatometer (0..100)

    Ratings(String imdbId, int imdb, int tomatometer, String rtUrl) {
        this(imdbId, imdb, tomatometer, rtUrl, 0, null);
    }

    Ratings(String imdbId, int imdb, int tomatometer, String rtUrl, int season) {
        this(imdbId, imdb, tomatometer, rtUrl, season, null);
    }

    Ratings(String imdbId, int imdb, int tomatometer, String rtUrl, int season, Map<Integer, Integer> seasonScores) {
        this.imdbId = imdbId;
        this.imdb = imdb;
        this.tomatometer = tomatometer;
        this.rtUrl = rtUrl;
        this.season = tomatometer >= 0 && season > 0 ? season : 0;
        if (seasonScores == null || seasonScores.isEmpty()) {
            this.seasonScores = Collections.emptyMap();
        } else {
            TreeMap<Integer, Integer> copy = new TreeMap<>();
            for (Map.Entry<Integer, Integer> e : seasonScores.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && e.getKey() > 0
                        && e.getValue() >= 0 && e.getValue() <= 100) {
                    copy.put(e.getKey(), e.getValue());
                }
            }
            this.seasonScores = copy.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(copy);
        }
    }

    int seasonScore(int n) {
        if (n < 1 || seasonScores.isEmpty()) return -1;
        Integer s = seasonScores.get(n);
        return s == null ? -1 : s;
    }

    /** Cache key in explore-ratings.json: IMDb id when known, else TMDB kind:id. */
    static String cacheKey(String imdbId, boolean tv, int tmdbId) {
        if (imdbTitleId(imdbId)) return imdbId;
        return tmdbId > 0 ? (tv ? "tv:" : "movie:") + tmdbId : null;
    }

    /** How long a lookup is kept: 7 days, or 2 when a score was missing (a film out this week gets one soon). */
    static long keepFor(boolean missing) {
        return (missing ? 2L : 7L) * 24 * 3600_000L;
    }

    boolean any() { return imdb > 0 || tomatometer >= 0 || !seasonScores.isEmpty(); }

    /** OMDb's imdbRating ("7.8"), in tenths; -1 when missing or out of range. */
    static int imdbScore(String s) {
        if (s == null || !s.trim().matches("^\\d{1,2}(\\.\\d)?$")) return -1;
        int tenths = Math.round(Float.parseFloat(s.trim()) * 10);
        return tenths >= 1 && tenths <= 100 ? tenths : -1;
    }

    /** OMDb's Ratings entry for Internet Movie Database ("7.8/10"), in tenths; -1 otherwise. */
    static int imdbScoreFromFraction(String s) {
        if (s == null) return -1;
        String t = s.trim();
        if (!t.endsWith("/10")) return -1;
        return imdbScore(t.substring(0, t.length() - 3));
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

    /** OMDb's title search path when TMDB has no IMDb id yet. */
    static String omdbSearchPath(String title, boolean tv, int year, String key) {
        if (title == null || title.trim().isEmpty()) return null;
        return "/?t=" + encode(title.trim()) + "&type=" + (tv ? "series" : "movie")
                + (year > 0 ? "&y=" + year : "") + "&apikey=" + encode(key == null ? "" : key);
    }

    /** Checks that an OMDb title-search response matches the expected media type and release year. */
    static boolean omdbAccept(String response, String type, String yearStr, boolean tv, int expectedYear) {
        if (!"True".equalsIgnoreCase(response == null ? "" : response.trim())) return false;
        String wantType = tv ? "series" : "movie";
        if (!wantType.equalsIgnoreCase(type == null ? "" : type.trim())) return false;
        if (expectedYear <= 0) return true;
        int y = yearOf(yearStr);
        return y > 0 && Math.abs(y - expectedYear) <= 1;
    }

    /** What HeroView (and DetailPage.Header) draws for a title's meta rating. */
    static final class HeroScore {
        final boolean isRt;
        final int tomatometer;
        final boolean fresh;
        final float tmdbVote;

        HeroScore(boolean isRt, int tomatometer, boolean fresh, float tmdbVote) {
            this.isRt = isRt;
            this.tomatometer = tomatometer;
            this.fresh = fresh;
            this.tmdbVote = tmdbVote;
        }
    }

    /** Movies before "More info" (!detail) prefer Rotten Tomatoes when available, falling back to TMDB. */
    static HeroScore heroScore(boolean movie, boolean detail, Ratings r, float tmdbVote, int tmdbVotes) {
        if (movie && !detail && r != null && r.tomatometer >= 0) {
            return new HeroScore(true, r.tomatometer, fresh(r.tomatometer), 0);
        }
        if (tmdbVote > 0 && tmdbVotes >= 5) {
            return new HeroScore(false, -1, false, tmdbVote);
        }
        return null;
    }

    /** A browser that shows the page: not Android TV's stubs (an "no app" error screen), nor ourselves. */
    static boolean realBrowser(String pkg) {
        return pkg != null && !pkg.isEmpty() && !pkg.endsWith(".frameworkpackagestubs") && !pkg.equals("io.freemytv");
    }

    // MARK: - Rotten Tomatoes' search page

    /** A title found on RT's search page: its page, and its Tomatometer (or -1, none yet). */
    static final class RtHit {
        final String url;
        final int score;

        RtHit(String url, int score) {
            this.url = url;
            this.score = score;
        }
    }

    /** RT's search page for a name, or null. */
    static String rtSearchUrl(String name) {
        if (name == null || name.trim().isEmpty()) return null;
        return "https://" + RT_HOST + "/search?search=" + encode(name.trim());
    }

    private static final Pattern SECTION = Pattern.compile("<search-page-result\\b([^>]*)>(.*?)</search-page-result>", Pattern.DOTALL);
    private static final Pattern ROW = Pattern.compile("<search-page-media-row\\b([^>]*)>(.*?)</search-page-media-row>", Pattern.DOTALL);
    private static final Pattern ATTR = Pattern.compile("([A-Za-z][A-Za-z-]*)=\"([^\"]*)\"");
    private static final Pattern NAME = Pattern.compile("<a\\b([^>]*data-qa=\"info-name\"[^>]*)>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern RT_PAGE = Pattern.compile("^https://www\\.rottentomatoes\\.com/(m|tv)/[A-Za-z0-9_-]+/?$");
    private static final Pattern RT_SERIES_SUFFIX = Pattern.compile(
            "(?iu)(?:\\s*[:\\-–—]\\s*(?:limited series|miniseries|mini-series|season\\s+\\d+)|\\s*\\((?:limited series|miniseries|mini-series|season\\s+\\d+|(?:19|20)\\d\\d)\\))+\\s*$");

    /** RT shows at most this many titles per list: a full one may have cut the right title off. */
    private static final int RT_LIST = 10;

    /**
     * The film (or series, tv) of that name on RT's search page: the same name as one of names (accents, case and
     * punctuation aside), in the right list, released in year, or a year off (release dates differ by country) when
     * the list isn't full. Without a year (0), the only one of that name. Two of that name at the same distance (three
     * Odysseys of 2026, two Draculas of 2025) are told apart by the cast RT lists, against cast (TMDB's); null when
     * nothing is sure.
     */
    static RtHit rtFind(String html, boolean tv, int year, String... names) {
        return rtFind(html, tv, year, null, names);
    }

    static RtHit rtFind(String html, boolean tv, int year, String[] cast, String[] names) {
        if (html == null || names == null) return null;
        Set<String> people = new HashSet<>();
        for (int i = 0; cast != null && i < cast.length; i++) {
            String k = plain(cast[i]);
            if (!k.isEmpty()) people.add(k);
        }
        Set<String> wanted = new HashSet<>();
        for (String n : names) {
            String k = plain(n);
            if (!k.isEmpty()) wanted.add(k);
        }
        if (wanted.isEmpty()) return null;
        String type = tv ? "tvSeries" : "movie";
        RtHit best = null, byCast = null, otherName = null;
        int bestOff = Integer.MAX_VALUE, atBest = 0, found = 0, rows = 0, castMost = 0, castTies = 0, otherNames = 0;
        Matcher s = SECTION.matcher(html);
        while (s.find()) {
            if (!type.equals(attrs(s.group(1)).get("type"))) continue;
            Matcher r = ROW.matcher(s.group(2));
            while (r.find()) {
                rows++;
                Matcher a = NAME.matcher(r.group(2));
                if (!a.find()) continue;
                String url = attrs(a.group(1)).get("href");
                if (url != null) {
                    url = url.trim();
                    if (url.startsWith("/m/") || url.startsWith("/tv/")) url = "https://" + RT_HOST + url;
                }
                if (url == null || !RT_PAGE.matcher(url).matches() || !url.contains(tv ? "/tv/" : "/m/")) continue;
                Map<String, String> at = attrs(r.group(1));
                int y = tv ? yearOf(at.get("startyear")) : yearOf(at.get("releaseyear"));
                if (tv && y < 0) y = yearOf(at.get("releaseyear"));
                String rawName = a.group(2);
                String plainName = plain(rawName);
                String cleanName = decodeEntities(rawName.replaceAll("<[^>]*>", " ")).trim();
                String strippedName = plain(RT_SERIES_SUFFIX.matcher(cleanName).replaceFirst(""));
                if (!wanted.contains(plainName) && !(tv && !strippedName.isEmpty() && wanted.contains(strippedName))) {
                    // Another name (RT calls Kalki 2898 AD "KALKI"): the same year and two of the same cast.
                    if (year > 0 && y == year && shared(at.get("cast"), people) >= 2) {
                        int score = number(at.get("tomatometerscore"));
                        otherName = new RtHit(url, score <= 100 ? score : -1);
                        otherNames++;
                    }
                    continue;
                }
                int off = year > 0 ? (y > 0 ? Math.abs(y - year) : Integer.MAX_VALUE) : 0;
                if (off > 1) continue;
                found++;
                if (off > bestOff) continue;
                int score = number(at.get("tomatometerscore"));
                RtHit hit = new RtHit(url, score <= 100 ? score : -1);
                if (off < bestOff) {
                    best = hit;
                    bestOff = off;
                    atBest = 0;
                    byCast = null;
                    castMost = 0;
                    castTies = 0;
                }
                atBest++;
                int shared = shared(at.get("cast"), people);
                if (shared > castMost) {
                    byCast = hit;
                    castMost = shared;
                    castTies = 1;
                } else if (shared == castMost && shared > 0) {
                    castTies++;
                }
            }
        }
        if (atBest > 1) best = castTies == 1 ? byCast : null;
        if (found == 0 && otherNames == 1) return otherName;
        if (best == null) return null;
        if (year <= 0) return found == 1 || atBest > 1 ? best : null;
        return bestOff > 0 && rows >= RT_LIST ? null : best;
    }

    /** How many of RT's cast ("A,B,C") are in people. */
    private static int shared(String rtCast, Set<String> people) {
        if (rtCast == null || people.isEmpty()) return 0;
        int n = 0;
        for (String name : rtCast.split(",")) if (people.contains(plain(name))) n++;
        return n;
    }

    private static final Pattern SEASON_TILE = Pattern.compile(
            "<tile-season\\b[^>]*href=\"(?:https://www\\.rottentomatoes\\.com)?/tv/[A-Za-z0-9_-]+/s(\\d{1,3})/?(?:\\?[^\"]*)?\"[^>]*>(.*?)</tile-season>", Pattern.DOTALL);
    private static final Pattern SEASON_SCORE = Pattern.compile("slot=\"critics(?:-score|Score)\"[^>]*>(?:\\s|<[^>]+>)*(\\d{1,3})%");
    private static final Pattern MEDIA_SCORECARD = Pattern.compile("<media-scorecard\\b([^>]*)>(.*?)</media-scorecard>", Pattern.DOTALL);
    private static final Pattern SCORE_BOARD = Pattern.compile("<score-board\\b([^>]*)>(.*?)</score-board>", Pattern.DOTALL);
    private static final Pattern RT_TILE_OR_ROW = Pattern.compile("<(?:tile-[a-z-]+|search-page-media-row)\\b[^>]*>.*?</(?:tile-[a-z-]+|search-page-media-row)>", Pattern.DOTALL);
    private static final Pattern SERIES_SCORE_TAG = Pattern.compile("slot=\"critics(?:-score|Score)\"[^>]*>(?:\\s|<[^>]+>)*(\\d{1,3})%");
    private static final Pattern SERIES_SCORE_ATTR = Pattern.compile("tomatometer-?score=\"(\\d{1,3})\"");
    private static final Pattern SERIES_SCORE_JSON = Pattern.compile("\"aggregateRating\"\\s*:\\s*\\{[^}]*\"ratingValue\"\\s*:\\s*\"?(\\d{1,3})(?![.\\d])\"?");

    /** All scored seasons on a series page: season number -> Tomatometer (0..100). */
    static Map<Integer, Integer> rtSeasons(String html) {
        if (html == null) return Collections.emptyMap();
        TreeMap<Integer, Integer> out = new TreeMap<>();
        Matcher t = SEASON_TILE.matcher(html);
        while (t.find()) {
            Matcher m = SEASON_SCORE.matcher(t.group(2));
            if (!m.find()) continue;
            int season = Integer.parseInt(t.group(1)), score = Integer.parseInt(m.group(1));
            if (season >= 1 && score <= 100) out.put(season, score);
        }
        return out.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(out);
    }

    /** Overall Tomatometer on a series page (e.g. limited series scorecard), or -1 if none. */
    static int rtSeriesScore(String html) {
        if (html == null || html.isEmpty()) return -1;
        String stripped = SEASON_TILE.matcher(html).replaceAll("");
        boolean hasScorecard = false;
        Matcher sc = MEDIA_SCORECARD.matcher(stripped);
        if (sc.find()) {
            hasScorecard = true;
            int score = scorecardScore(sc.group(1), sc.group(2));
            if (score >= 0) return score;
        } else {
            Matcher sb = SCORE_BOARD.matcher(stripped);
            if (sb.find()) {
                hasScorecard = true;
                int score = scorecardScore(sb.group(1), sb.group(2));
                if (score >= 0) return score;
            } else {
                String clean = RT_TILE_OR_ROW.matcher(stripped).replaceAll("");
                int score = scorecardScore(clean, clean);
                if (score >= 0) return score;
            }
        }
        if (hasScorecard && !rtSeasons(html).isEmpty()) return -1;
        Matcher json = SERIES_SCORE_JSON.matcher(stripJsonKey(stripped, "\"containsSeason\""));
        if (json.find()) {
            int score = Integer.parseInt(json.group(1));
            if (score <= 100) return score;
        }
        return -1;
    }

    /** Strips `"key": [...]` or `"key": {...}` blocks (e.g. containsSeason) without regex backtracking. */
    private static String stripJsonKey(String s, String key) {
        int pos = s.indexOf(key);
        if (pos < 0) return s;
        StringBuilder out = new StringBuilder(s.length());
        int from = 0;
        while (pos >= 0) {
            int i = pos + key.length();
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
            if (i < s.length() && s.charAt(i) == ':') {
                i++;
                while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
                if (i < s.length() && (s.charAt(i) == '[' || s.charAt(i) == '{')) {
                    char open = s.charAt(i), close = open == '[' ? ']' : '}';
                    int depth = 1;
                    boolean inStr = false, esc = false;
                    i++;
                    while (i < s.length() && depth > 0) {
                        char ch = s.charAt(i++);
                        if (inStr) {
                            if (esc) esc = false;
                            else if (ch == '\\') esc = true;
                            else if (ch == '"') inStr = false;
                        } else if (ch == '"') {
                            inStr = true;
                        } else if (ch == open) {
                            depth++;
                        } else if (ch == close) {
                            depth--;
                        }
                    }
                    out.append(s, from, pos);
                    from = i;
                    pos = s.indexOf(key, from);
                    continue;
                }
            }
            pos = s.indexOf(key, pos + key.length());
        }
        out.append(s, from, s.length());
        return out.toString();
    }

    private static int scorecardScore(String attrText, String bodyText) {
        Matcher m = SERIES_SCORE_TAG.matcher(bodyText);
        if (m.find()) {
            int score = Integer.parseInt(m.group(1));
            if (score <= 100) return score;
        }
        Matcher attr = SERIES_SCORE_ATTR.matcher(attrText + " " + bodyText);
        if (attr.find()) {
            int score = Integer.parseInt(attr.group(1));
            if (score <= 100) return score;
        }
        return -1;
    }

    /** A series page's latest season with a Tomatometer: {season, score}, or null (RT gives the series none). */
    static int[] rtSeason(String html) {
        Map<Integer, Integer> all = rtSeasons(html);
        if (all.isEmpty()) return null;
        int latest = 0, score = -1;
        for (Map.Entry<Integer, Integer> e : all.entrySet()) {
            if (e.getKey() > latest) {
                latest = e.getKey();
                score = e.getValue();
            }
        }
        return latest > 0 && score >= 0 ? new int[] {latest, score} : null;
    }

    static boolean seriesPage(String url) {
        return url != null && RT_PAGE.matcher(url).matches() && url.startsWith("https://" + RT_HOST + "/tv/");
    }

    /** A name RT's search can find: it has Latin letters (a name in Hangul or kana gets an empty page). */
    static boolean latin(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            if (Character.isLetter(c) && Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN) return true;
            i += Character.charCount(c);
        }
        return false;
    }

    /** A tag's attributes, names lowercased without hyphens (RT has served both release-year and releaseyear). */
    private static Map<String, String> attrs(String tag) {
        Map<String, String> m = new HashMap<>();
        Matcher a = ATTR.matcher(tag);
        while (a.find()) m.put(a.group(1).replace("-", "").toLowerCase(Locale.ROOT), a.group(2));
        return m;
    }

    private static int number(String s) {
        return s != null && s.trim().matches("^\\d{1,4}$") ? Integer.parseInt(s.trim()) : -1;
    }

    private static final Pattern YEAR_PREFIX = Pattern.compile("^\\s*((?:19|20)\\d{2})(?:\\D.*)?$");

    private static int yearOf(String s) {
        if (s == null) return -1;
        Matcher m = YEAR_PREFIX.matcher(s);
        return m.matches() ? Integer.parseInt(m.group(1)) : -1;
    }

    private static final Pattern NUM_ENTITY = Pattern.compile("&#(?:[xX]([0-9A-Fa-f]+)|(\\d+));");

    private static String decodeEntities(String s) {
        if (s.indexOf('&') < 0) return s.replace('\u00A0', ' ');
        s = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&rsquo;", "'").replace("&lsquo;", "'")
                .replace("&ldquo;", "\"").replace("&rdquo;", "\"")
                .replace("&nbsp;", " ").replace('\u00A0', ' ')
                .replace("&ndash;", "-").replace("&mdash;", "-")
                .replace("&hellip;", "...");
        if (s.indexOf("&#") < 0) return s;
        Matcher m = NUM_ENTITY.matcher(s);
        if (!m.find()) return s;
        StringBuffer sb = new StringBuffer(s.length());
        do {
            String hex = m.group(1), rep = null;
            try {
                int cp = Integer.parseInt(hex != null ? hex : m.group(2), hex != null ? 16 : 10);
                if (cp == 0xA0) rep = " ";
                else if (cp >= 0x20 && cp <= 0x10FFFF && (cp < 0xD800 || cp > 0xDFFF)) {
                    rep = new String(Character.toChars(cp));
                }
            } catch (NumberFormatException ignored) {}
            m.appendReplacement(sb, rep == null ? "" : Matcher.quoteReplacement(rep));
        } while (m.find());
        m.appendTail(sb);
        return sb.toString();
    }

    /** A name to compare: entities decoded, no accents, lowercase, words of letters and digits. */
    static String plain(String s) {
        if (s == null) return "";
        s = decodeEntities(s.replaceAll("<[^>]*>", " ")).replace("&", " and ");
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        return s.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
