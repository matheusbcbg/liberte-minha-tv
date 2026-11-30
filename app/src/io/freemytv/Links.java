package io.freemytv;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The links that open Explore from outside (TitleLinkActivity, exported: any app can send them, so only these exact
 * forms pass): freemytv://title/<movie|tv>/<id> opens a title's page, freemytv://search?q=<words> searches. Pure Java,
 * tested by tests/LinksTest.java.
 */
final class Links {
    static final int MAX_QUERY = 60;
    private static final Pattern TITLE = Pattern.compile("^freemytv://title/(movie|tv)/([1-9]\\d{0,8})/?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEARCH = Pattern.compile("^freemytv://search/?\\?(.*)$", Pattern.CASE_INSENSITIVE);

    private Links() {}

    /** Explore's target ("movie/603") for a title link, or null. */
    static String target(String uri) {
        if (uri == null) return null;
        Matcher m = TITLE.matcher(uri.trim());
        if (!m.matches()) return null;
        return m.group(1).toLowerCase(Locale.ROOT) + "/" + m.group(2);
    }

    /** The words of a search link, cleaned (query), or null. */
    static String searchQuery(String uri) {
        if (uri == null) return null;
        Matcher m = SEARCH.matcher(uri.trim());
        if (!m.matches()) return null;
        for (String part : m.group(1).split("&")) {
            if (!part.startsWith("q=")) continue;
            try {
                return query(URLDecoder.decode(part.substring(2), "UTF-8"));
            } catch (IllegalArgumentException | UnsupportedEncodingException e) {
                return null;
            }
        }
        return null;
    }

    /** A query to search: control characters and runs of spaces made one space, 2 to MAX_QUERY characters, or null. */
    static String query(String q) {
        if (q == null) return null;
        StringBuilder b = new StringBuilder(Math.min(q.length(), 200));
        for (int i = 0; i < q.length() && b.length() < 200; i++) {
            char c = q.charAt(i);
            b.append(Character.isISOControl(c) || Character.isWhitespace(c) ? ' ' : c);
        }
        String s = b.toString().trim().replaceAll(" {2,}", " ");
        if (s.length() > MAX_QUERY) {
            int end = Character.isHighSurrogate(s.charAt(MAX_QUERY - 1)) ? MAX_QUERY - 1 : MAX_QUERY;   // not half an emoji
            s = s.substring(0, end).trim();
        }
        return s.length() >= 2 ? s : null;
    }
}
