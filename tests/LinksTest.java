package io.freemytv;

public final class LinksTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        // freemytv://title/<movie|tv>/<id>: a title's page in Explore.
        check("movie/603".equals(Links.target("freemytv://title/movie/603")), "a film");
        check("tv/1399".equals(Links.target("freemytv://title/tv/1399")), "a series");
        check("tv/1399".equals(Links.target("FREEMYTV://title/tv/1399/")), "scheme case, a trailing slash");
        check(Links.target("freemytv://title/movie/0") == null, "id 0");
        check(Links.target("freemytv://title/movie/1234567890") == null, "id too long");
        check(Links.target("freemytv://title/person/5") == null && Links.target("freemytv://title/movie/x") == null, "other kinds");
        check(Links.target("freemytv://title/movie/603/../../x") == null && Links.target("freemytv://title/movie/603?x=1") == null, "nothing more");
        check(Links.target("https://title/movie/603") == null && Links.target("freemytv://other/movie/603") == null, "only ours");
        check(Links.target(null) == null && Links.target("") == null && Links.target("::") == null, "not a link");

        // freemytv://search?q=<words>: Explore's search, opening the title when one result is clearly it.
        check("duna".equals(Links.searchQuery("freemytv://search?q=duna")), "a search");
        check("a odisseia".equals(Links.searchQuery("freemytv://search?q=a%20odisseia")), "encoded spaces");
        check("a odisseia".equals(Links.searchQuery("freemytv://search?q=a+odisseia")), "plus as a space");
        check("coração".equals(Links.searchQuery("freemytv://search?q=cora%C3%A7%C3%A3o")), "UTF-8");
        check(Links.searchQuery("freemytv://search?x=duna") == null && Links.searchQuery("freemytv://search") == null, "no q");
        check(Links.searchQuery("freemytv://title/movie/603") == null, "a title isn't a search");
        check(Links.searchQuery("freemytv://search?q=%ZZ") == null, "bad encoding");

        // Any query (a link's, or android.intent.action.SEARCH's): 2 to 60 characters, no control characters.
        check("duna".equals(Links.query("  duna  ")), "trimmed");
        check("duna parte dois".equals(Links.query("duna\n\tparte   dois")), "spaces made one");
        check(Links.query("a") == null && Links.query(" ") == null && Links.query(null) == null, "too short");
        check(Links.query("x\u0000y") .equals("x y"), "control characters out");
        String longer = "abcdefghij abcdefghij abcdefghij abcdefghij abcdefghij abcdefghij";
        check(Links.query(longer).length() == 60, "cut at 60");
        String emoji = "abcdefghij abcdefghij abcdefghij abcdefghij abcdefghij abcd\uD83D\uDE00x";
        check(!Character.isHighSurrogate(Links.query(emoji).charAt(Links.query(emoji).length() - 1)), "an emoji isn't cut in half");
        System.out.println("Links: " + assertions + " assertions passed");
    }
}
