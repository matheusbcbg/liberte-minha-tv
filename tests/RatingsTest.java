package io.freemytv;

import java.util.Locale;

public final class RatingsTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        // IMDb's score, as OMDb sends it ("7.8", "N/A").
        check(Ratings.imdbScore("7.8") == 78, "7.8 is 78 tenths");
        check(Ratings.imdbScore("10.0") == 100, "10.0");
        check(Ratings.imdbScore("N/A") < 0, "N/A is none");
        check(Ratings.imdbScore("") < 0 && Ratings.imdbScore(null) < 0, "empty and null are none");
        check(Ratings.imdbScore("11.2") < 0 && Ratings.imdbScore("-1") < 0 && Ratings.imdbScore("0.0") < 0, "out of range is none");
        check(Ratings.imdbText(78, Locale.US).equals("7.8"), "7.8 in English");
        check(Ratings.imdbText(78, new Locale("pt", "BR")).equals("7,8"), "7,8 in Portuguese");

        // Rotten Tomatoes' Tomatometer ("94%"), from OMDb's Ratings list.
        check(Ratings.tomatometer("94%") == 94, "94%");
        check(Ratings.tomatometer("0%") == 0, "0% is a score");
        check(Ratings.tomatometer("100%") == 100, "100%");
        check(Ratings.tomatometer("N/A") < 0 && Ratings.tomatometer(null) < 0 && Ratings.tomatometer("94") < 0, "not a percentage");
        check(Ratings.tomatometer("101%") < 0, "over 100");
        check(Ratings.fresh(60) && !Ratings.fresh(59), "fresh from 60%");

        // IMDb's page: only a real title id, so nothing else can be opened.
        check("https://www.imdb.com/title/tt0111161/".equals(Ratings.imdbUrl("tt0111161")), "imdb url");
        check("https://www.imdb.com/title/tt15398776/".equals(Ratings.imdbUrl("tt15398776")), "8-digit id");
        check(Ratings.imdbUrl("tt12") == null && Ratings.imdbUrl("nm0000138") == null, "not a title id");
        check(Ratings.imdbUrl("tt0111161/../x") == null && Ratings.imdbUrl(null) == null, "nothing else");

        // Rotten Tomatoes' page: OMDb's address when it's RT's, else RT's search for the title.
        check("https://www.rottentomatoes.com/m/the_shawshank_redemption".equals(
                Ratings.rtUrl("https://www.rottentomatoes.com/m/the_shawshank_redemption", "Um Sonho de Liberdade", "The Shawshank Redemption")),
                "OMDb's RT address");
        check("https://www.rottentomatoes.com/m/x".equals(Ratings.rtUrl("http://www.rottentomatoes.com/m/x", "a", "b")), "http becomes https");
        check("https://www.rottentomatoes.com/search?search=The%20Shawshank%20Redemption".equals(
                Ratings.rtUrl("N/A", "Um Sonho de Liberdade", "The Shawshank Redemption")), "search by the original title");
        check("https://www.rottentomatoes.com/search?search=Cidade%20de%20Deus".equals(Ratings.rtUrl(null, "Cidade de Deus", null)), "search by the title");
        check(Ratings.rtUrl("https://evil.example/m/x", "Coringa", "Joker").startsWith("https://www.rottentomatoes.com/search?"), "another host isn't opened");
        check(Ratings.rtUrl("https://www.rottentomatoes.com.evil.example/m/x", "Coringa", "Joker").startsWith("https://www.rottentomatoes.com/search?"), "a lookalike host isn't opened");
        check(Ratings.rtUrl(null, null, null) == null && Ratings.rtUrl(null, " ", "") == null, "nothing to search");

        // OMDb's request: by IMDb id, the key encoded.
        check("/?i=tt0111161&apikey=ab%2Bc".equals(Ratings.omdbPath("tt0111161", "ab+c")), "omdb path");
        check(Ratings.omdbPath("x", "k") == null, "only an IMDb title id");
        // Opening a site: Android TV's stub "browser" (an error screen) doesn't count as one.
        check(!Ratings.realBrowser("com.google.android.tv.frameworkpackagestubs"), "Google TV's stubs");
        check(!Ratings.realBrowser("com.android.tv.frameworkpackagestubs"), "Android TV's stubs");
        check(!Ratings.realBrowser(null) && !Ratings.realBrowser("") && !Ratings.realBrowser("io.freemytv"), "nothing, or ourselves");
        check(Ratings.realBrowser("com.android.chrome") && Ratings.realBrowser("com.phlox.tvwebbrowser"), "real browsers");
        System.out.println("Ratings: " + assertions + " assertions passed");
    }
}
