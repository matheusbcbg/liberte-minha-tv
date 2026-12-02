package io.freemytv;

import java.util.Locale;

public final class RatingsTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    /** One result list of RT's search page, as it serves it (search-page-result, type movie or tvSeries). */
    private static String section(String type, String rows) {
        return "<search-page-result\n data-qa=\"search-result\"\n skeleton=\"panel\"\n type=\"" + type + "\"\n>\n<ul slot=\"list\">"
                + rows + "</ul>\n</search-page-result>\n";
    }

    private static String row(String attrs, String url, String name) {
        return "\n<search-page-media-row\n skeleton=\"panel\"\n cast=\"\"\n " + attrs + "\n>\n"
                + "<a href=\"" + url + "\" class=\"unset\" data-qa=\"thumbnail-link\" slot=\"thumbnail\"><img alt=\"" + name + "\"></a>\n"
                + "<a href=\"" + url + "\" class=\"unset\" data-qa=\"info-name\" slot=\"title\">\n    " + name + "\n</a>\n"
                + "</search-page-media-row>\n";
    }

    private static long TitleRatings_ttl(boolean missing) {
        return Ratings.keepFor(missing);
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
        // Rotten Tomatoes' own search page, where OMDb has no Tomatometer (series, recent films).
        check("https://www.rottentomatoes.com/search?search=The%20Odyssey".equals(Ratings.rtSearchUrl("The Odyssey")), "search url");
        check(Ratings.rtSearchUrl(" ") == null && Ratings.rtSearchUrl(null) == null, "nothing to search for");
        String page = section("movie",
                row("release-year=\"1997\" tomatometer-score=\"60\"", "https://www.rottentomatoes.com/m/the_odyssey_1997", "The Odyssey")
                + row("release-year=\"2026\" tomatometer-score=\"94\" cast=\"Matt Damon,Tom Holland,Anne Hathaway\"", "https://www.rottentomatoes.com/m/the_odyssey_2026", "The Odyssey")
                + row("release-year=\"2026\" tomatometer-score=\"\"", "https://www.rottentomatoes.com/m/the_odyssey_2026_2", "The Odyssey"))
                + section("tvSeries",
                row("startyear=\"2022\" tomatometerscore=\"91\"", "https://www.rottentomatoes.com/tv/the_gilded_age", "The Gilded Age")
                + row("startyear=\"2008\" tomatometerscore=\"40\"", "https://www.rottentomatoes.com/tv/the_odyssey", "The Odyssey"));
        String[] odysseyCast = {"Matt Damon", "Tom Holland", "Zendaya"};
        Ratings.RtHit hit = Ratings.rtFind(page, false, 2026, odysseyCast, new String[] {"A Odisseia", "The Odyssey"});
        check(hit != null && hit.score == 94 && hit.url.equals("https://www.rottentomatoes.com/m/the_odyssey_2026"), "two of that name and year: the one with its cast");
        check(Ratings.rtFind(page, false, 2026, "The Odyssey") == null, "two of that name and year, no cast to tell them apart");
        check(Ratings.rtFind(page, false, 2026, new String[] {"Mia Goth"}, new String[] {"The Odyssey"}) == null, "nor a cast in neither");
        hit = Ratings.rtFind(page, false, 1998, "the odyssey");
        check(hit != null && hit.score == 60, "a year off is the same film (release dates differ by country)");
        check(Ratings.rtFind(page, false, 2010, "The Odyssey") == null, "no film of that year");
        hit = Ratings.rtFind(page, true, 2022, "A Era Dourada", "The Gilded Age");
        check(hit != null && hit.score == 91 && hit.url.endsWith("/tv/the_gilded_age"), "a series, by its original name, older attribute names");
        hit = Ratings.rtFind(page, true, 2008, "The Odyssey");
        check(hit != null && hit.score == 40, "a series isn't taken for the film of the same name");
        check(Ratings.rtFind(page, true, 2026, "The Odyssey") == null, "nor the film for a series");
        check(Ratings.rtFind(page, false, 2026, "Odyssey") == null, "only the whole name");
        hit = Ratings.rtFind(section("movie", row("release-year=\"2026\" tomatometer-score=\"\"", "https://www.rottentomatoes.com/m/x_2026", "X")), false, 2026, "X");
        check(hit != null && hit.score < 0 && hit.url.endsWith("/m/x_2026"), "no Tomatometer yet: the page, without a score");
        check(Ratings.rtFind(section("movie", row("release-year=\"2001\" tomatometer-score=\"97\"",
                "https://www.rottentomatoes.com/m/amelie", "Amélie")), false, 2001, "Amelie").score == 97, "accents don't count");
        check(Ratings.rtFind(section("movie", row("release-year=\"1994\" tomatometer-score=\"91\"",
                "https://www.rottentomatoes.com/m/four_weddings", "Four Weddings &amp; a Funeral")), false, 1994, "Four Weddings & a Funeral").score == 91, "entities in the name");
        check(Ratings.rtFind(section("movie", row("release-year=\"2026\" tomatometer-score=\"94\"",
                "https://evil.example/m/x", "X")), false, 2026, "X") == null, "only Rotten Tomatoes' own pages");
        check(Ratings.rtFind(section("movie", row("release-year=\"2026\" tomatometer-score=\"940\"",
                "https://www.rottentomatoes.com/m/x", "X")), false, 2026, "X").score < 0, "a score out of range is none");
        check(Ratings.rtFind(page, false, 0, "The Odyssey") == null, "no year: several films of that name, none taken");
        check(Ratings.rtFind(page, true, 0, "The Gilded Age").score == 91, "no year, one series of that name");
        check(Ratings.rtFind("", false, 2026, "X") == null && Ratings.rtFind(null, false, 2026, "X") == null, "an empty page");
        check(Ratings.rtFind(page, false, 2026, (String) null) == null, "no name");
        // Two of that name at the same distance (RT lists Besson's and Radu Jude's Dracula, both 2025): none is sure.
        String dracula = section("movie",
                row("release-year=\"2025\" tomatometer-score=\"54\"", "https://www.rottentomatoes.com/m/dracula_2025_2", "Dracula")
                + row("release-year=\"2025\" tomatometer-score=\"\"", "https://www.rottentomatoes.com/m/dracula_2025", "Dracula")
                + row("release-year=\"1992\" tomatometer-score=\"80\"", "https://www.rottentomatoes.com/m/dracula_1992", "Dracula"));
        check(Ratings.rtFind(dracula, false, 2025, "Drácula", "Dracula") == null, "two of that name and year");
        check(Ratings.rtFind(dracula, false, 1992, "Dracula").score == 80, "the only one of its year");
        String around = section("movie",
                row("release-year=\"2009\" tomatometer-score=\"50\"", "https://www.rottentomatoes.com/m/x_2009", "X")
                + row("release-year=\"2011\" tomatometer-score=\"70\"", "https://www.rottentomatoes.com/m/x_2011", "X"));
        check(Ratings.rtFind(around, false, 2010, "X") == null, "one a year before, one a year after");
        // A full list (RT shows 10): the right one may be cut off, so a year off isn't enough.
        StringBuilder full = new StringBuilder();
        for (int i = 0; i < 9; i++) full.append(row("release-year=\"19" + (60 + i) + "\" tomatometer-score=\"50\"", "https://www.rottentomatoes.com/m/it_" + i, "It " + i));
        full.append(row("release-year=\"2017\" tomatometer-score=\"85\"", "https://www.rottentomatoes.com/m/it_2017", "It"));
        check(Ratings.rtFind(section("movie", full.toString()), false, 2018, "It") == null, "a full list: only the exact year");
        check(Ratings.rtFind(section("movie", full.toString()), false, 2017, "It").score == 85, "a full list, the exact year");
        // "&" and "and" are the same name.
        check(Ratings.rtFind(section("tvSeries", row("startyear=\"2008\" tomatometerscore=\"70\"",
                "https://www.rottentomatoes.com/tv/fire_and_ice", "Fire &amp; Ice")), true, 2008, "Fire and Ice").score == 70, "& is and");
        // Searching by a name in another script finds nothing on RT: it's skipped.
        check(Ratings.latin("Parasite") && Ratings.latin("Amélie") && Ratings.latin("Cidade de Deus"), "latin names");
        check(!Ratings.latin("기생충") && !Ratings.latin("オッペンハイマー") && !Ratings.latin("") && !Ratings.latin(null), "other scripts");
        // A name RT writes otherwise (Kalki 2898 AD is "KALKI"): the one of that year sharing two of its cast.
        String kalki = section("movie",
                row("release-year=\"2024\" tomatometer-score=\"76\" cast=\"Prabhas,Amitabh Bachchan,Deepika Padukone\"",
                        "https://www.rottentomatoes.com/m/kalki_2898_ad", "KALKI")
                + row("release-year=\"2024\" tomatometer-score=\"50\" cast=\"Someone Else,Amitabh Bachchan\"",
                        "https://www.rottentomatoes.com/m/other_2024", "Other"));
        String[] kalkiCast = {"Prabhas", "Amitabh Bachchan", "Kamal Haasan", "Deepika Padukone"};
        hit = Ratings.rtFind(kalki, false, 2024, kalkiCast, new String[] {"Kalki 2898 A.D", "Kalki 2898-AD"});
        check(hit != null && hit.score == 76 && hit.url.endsWith("/m/kalki_2898_ad"), "another name, its year and cast");
        check(Ratings.rtFind(kalki, false, 2024, new String[] {"Amitabh Bachchan"}, new String[] {"Kalki 2898 A.D"}) == null, "one shared name isn't enough");
        check(Ratings.rtFind(kalki, false, 2022, kalkiCast, new String[] {"Kalki 2898 A.D"}) == null, "another name needs the exact year");
        check(Ratings.rtFind(kalki, true, 2024, kalkiCast, new String[] {"Kalki 2898 A.D"}) == null, "and the right list");

        // A series RT gives no overall Tomatometer (The Rookie): its latest season with one, from the series page.
        String seasons = "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s09\" skeleton=\"panel\"><rt-text slot=\"critics-score\" size=\"0.75\" context=\"label\"></rt-text></tile-season>"
                + "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s02\" skeleton=\"panel\"><rt-text slot=\"critics-score\" size=\"0.75\" context=\"label\"></rt-text></tile-season>"
                + "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s01\" skeleton=\"panel\"><rt-text slot=\"critics-score\" size=\"0.75\" context=\"label\">68%</rt-text></tile-season>";
        int[] season = Ratings.rtSeason(seasons);
        check(season != null && season[0] == 1 && season[1] == 68, "season 1, 68%");
        String two = seasons.replace("/s02\" skeleton=\"panel\"><rt-text slot=\"critics-score\" size=\"0.75\" context=\"label\"></rt-text>",
                "/s02\" skeleton=\"panel\"><rt-text slot=\"critics-score\" size=\"0.75\" context=\"label\">90%</rt-text>");
        season = Ratings.rtSeason(two);
        check(season != null && season[0] == 2 && season[1] == 90, "the latest season with a score");
        check(Ratings.rtSeason(seasons.replace("68%", "")) == null && Ratings.rtSeason(null) == null, "no season has one");
        check(Ratings.rtSeason(seasons.replace("68%", "680%")) == null, "out of range");
        check(Ratings.seriesPage("https://www.rottentomatoes.com/tv/the_rookie") && !Ratings.seriesPage("https://www.rottentomatoes.com/m/x"), "a series page");

        // A score that's missing may come soon (a film out this week): asked again after 2 days, not 7.
        check(TitleRatings_ttl(true) < TitleRatings_ttl(false), "missing scores expire sooner");

        // R1: Series ratings (Blade Runner 2099 & Black Lotus case studies).
        // 1. RT names limited series with ": Limited Series" / ": Miniseries" / ": Season N" suffixes.
        String bladeRunnerSearch = section("movie",
                row("release-year=\"1982\" tomatometer-score=\"89\"", "https://www.rottentomatoes.com/m/blade_runner", "Blade Runner")
                + row("release-year=\"2017\" tomatometer-score=\"88\"", "https://www.rottentomatoes.com/m/blade_runner_2049", "Blade Runner 2049"))
                + section("tvSeries",
                row("startyear=\"2026\" tomatometerscore=\"\"", "https://www.rottentomatoes.com/tv/blade_runner_2099", "Blade Runner 2099: Limited Series")
                + row("startyear=\"2021-2022\" tomatometerscore=\"\"", "/tv/blade_runner_black_lotus", "Blade Runner: Black Lotus: Season 1"));
        hit = Ratings.rtFind(bladeRunnerSearch, true, 2026, "Blade Runner 2099");
        check(hit != null && hit.url.equals("https://www.rottentomatoes.com/tv/blade_runner_2099"), "Blade Runner 2099 matched despite : Limited Series suffix");
        hit = Ratings.rtFind(bladeRunnerSearch, true, 2021, "Blade Runner: Black Lotus");
        check(hit != null && hit.url.equals("https://www.rottentomatoes.com/tv/blade_runner_black_lotus"), "Black Lotus matched with year range and relative url");
        // Release-year attribute on tvSeries rows (instead of startyear) still matches.
        String tvReleaseYear = section("tvSeries",
                row("release-year=\"2026\" tomatometer-score=\"70\"", "https://www.rottentomatoes.com/tv/blade_runner_2099", "Blade Runner 2099"));
        hit = Ratings.rtFind(tvReleaseYear, true, 2026, "Blade Runner 2099");
        check(hit != null && hit.score == 70, "tvSeries row using release-year matches");
        // Suffix stripping still respects year and doesn't match wrong years.
        check(Ratings.rtFind(bladeRunnerSearch, true, 2020, "Blade Runner 2099") == null, "wrong year rejected even with suffix");

        // 2. Series page overall Tomatometer (limited series / media-scorecard without scored season tiles).
        String limitedSeriesPage = "<media-scorecard><rt-text slot=\"criticsScore\" size=\"1.5\">69%</rt-text></media-scorecard>";
        check(Ratings.rtSeriesScore(limitedSeriesPage) == 69, "series scorecard criticsScore");
        String jsonLdPage = "<script type=\"application/ld+json\">{\"@type\":\"TVSeries\",\"aggregateRating\":{\"@type\":\"AggregateRating\",\"ratingValue\":71}}</script>";
        check(Ratings.rtSeriesScore(jsonLdPage) == 71, "series json-ld aggregateRating");
        String decimalJsonLd = "<script type=\"application/ld+json\">{\"aggregateRating\":{\"ratingValue\":7.8}}</script>";
        check(Ratings.rtSeriesScore(decimalJsonLd) < 0, "decimal ratingValue is not a Tomatometer");
        String tenZeroJsonLd = "<script type=\"application/ld+json\">{\"aggregateRating\":{\"ratingValue\":10.0}}</script>";
        check(Ratings.rtSeriesScore(tenZeroJsonLd) < 0, "10.0 decimal ratingValue is not a Tomatometer");
        check(Ratings.rtSeriesScore("<media-scorecard><rt-text slot=\"criticsScore\">105%</rt-text></media-scorecard>") < 0, "series score out of range");
        check(Ratings.rtSeriesScore(null) < 0 && Ratings.rtSeriesScore("") < 0, "empty series page");
        String titled2099 = section("tvSeries",
                row("startyear=\"2026\" tomatometerscore=\"70\"", "https://www.rottentomatoes.com/tv/blade_runner_2099", "Blade Runner 2099 (2026)"));
        check(Ratings.rtFind(titled2099, true, 2026, "Blade Runner 2099").score == 70, "parenthesized year stripped");
        check(Ratings.rtFind(titled2099, true, 2026, "Blade Runner") == null, "2099 not stripped from Blade Runner 2099");
        String multiQualifiers = section("tvSeries",
                row("startyear=\"2026\" tomatometerscore=\"72\"", "https://www.rottentomatoes.com/tv/blade_runner_2099", "Blade Runner 2099: Limited Series (2026)&nbsp;"));
        check(Ratings.rtFind(multiQualifiers, true, 2026, "Blade Runner 2099").score == 72, "multiple trailing series qualifiers and nbsp stripped");
        String entityQualifiers = section("tvSeries",
                row("startyear=\"2026\" tomatometerscore=\"73\"", "https://www.rottentomatoes.com/tv/blade_runner_2099", "Blade Runner 2099 &ndash; Limited Series&#160;\u00A0"));
        check(Ratings.rtFind(entityQualifiers, true, 2026, "Blade Runner 2099") != null
                && Ratings.rtFind(entityQualifiers, true, 2026, "Blade Runner 2099").score == 73, "ndash and numeric/unicode nbsp qualifiers stripped");
        String numericDashAndParenSeason = section("tvSeries",
                row("startyear=\"2021\" tomatometerscore=\"74\"", "https://www.rottentomatoes.com/tv/blade_runner_black_lotus", "Blade Runner: Black Lotus &#8211; (Season 1)"));
        check(Ratings.rtFind(numericDashAndParenSeason, true, 2021, "Blade Runner: Black Lotus") != null
                && Ratings.rtFind(numericDashAndParenSeason, true, 2021, "Blade Runner: Black Lotus").score == 74, "numeric dash and parenthesized season stripped");
        String movieEntities = section("movie",
                row("release-year=\"2007\" tomatometer-score=\"91\"", "https://www.rottentomatoes.com/m/blade_runner_the_final_cut", "Blade Runner &#8211; The Final Cut")
                + row("release-year=\"2026\" tomatometer-score=\"85\"", "https://www.rottentomatoes.com/m/blade_runner_2099_film", "Blade Runner&#160;Next"));
        hit = Ratings.rtFind(movieEntities, false, 2007, "Blade Runner - The Final Cut");
        check(hit != null && hit.score == 91, "movie title with numeric ndash entity matched");
        hit = Ratings.rtFind(movieEntities, false, 2026, "Blade Runner Next");
        check(hit != null && hit.score == 85, "movie title with numeric nbsp entity matched");
        String apostropheSeries = section("tvSeries",
                row("startyear=\"2013\" tomatometerscore=\"95\"", "https://www.rottentomatoes.com/tv/marvels_agents_of_shield", "Marvel&#8217;s Agents of S.H.I.E.L.D.")
                + row("startyear=\"2026\" tomatometerscore=\"81\"", "https://www.rottentomatoes.com/tv/blade_runner_s", "Blade Runner&#039;s Echo"));
        hit = Ratings.rtFind(apostropheSeries, true, 2013, "Marvel's Agents of S.H.I.E.L.D.");
        check(hit != null && hit.score == 95, "series title with curly apostrophe entity matched");
        hit = Ratings.rtFind(apostropheSeries, true, 2026, "Blade Runner's Echo");
        check(hit != null && hit.score == 81, "zero-padded &#039; entity decoded cleanly");
        String unicodeAndQuotes = section("movie",
                row("release-year=\"2001\" tomatometer-score=\"97\"", "https://www.rottentomatoes.com/m/amelie", "Am&#233;lie")
                + row("release-year=\"2026\" tomatometer-score=\"84\"", "https://www.rottentomatoes.com/m/quoted", "&ldquo;Blade Runner&rdquo;&hellip;"));
        hit = Ratings.rtFind(unicodeAndQuotes, false, 2001, "Amélie");
        check(hit != null && hit.score == 97, "numeric accent entity &#233; decoded");
        hit = Ratings.rtFind(unicodeAndQuotes, false, 2026, "Blade Runner");
        check(hit != null && hit.score == 84, "curly quote and ellipsis entities decoded");
        check("bad".equals(Ratings.plain("bad&#99999999;&#xD800;")), "out-of-range and surrogate numeric entities ignored safely");
        check("fire and ice".equals(Ratings.plain("Fire &#38; Ice")) && "fire and ice".equals(Ratings.plain("Fire &#x26; Ice")), "numeric ampersand entities become and");
        String emptyScorecardWithRelated = "<media-scorecard><rt-text slot=\"criticsScore\" size=\"1.5\"></rt-text></media-scorecard>"
                + "<section><tile-dynamic tomatometerscore=\"95\"><rt-text slot=\"critics-score\">95%</rt-text></tile-dynamic></section>"
                + "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s01\"><rt-text slot=\"critics-score\">68%</rt-text></tile-season>";
        check(Ratings.rtSeriesScore(emptyScorecardWithRelated) < 0, "empty media-scorecard does not steal related tile score");
        int[] fallbackSeason = Ratings.rtSeason(emptyScorecardWithRelated);
        check(fallbackSeason != null && fallbackSeason[0] == 1 && fallbackSeason[1] == 68, "season fallback still works with related tiles");
        String multiSeasonJsonLd = "<media-scorecard><rt-text slot=\"criticsScore\" size=\"1.5\"></rt-text></media-scorecard>"
                + "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s01\"><rt-text slot=\"critics-score\">68%</rt-text></tile-season>"
                + "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s02\"><rt-text slot=\"critics-score\">90%</rt-text></tile-season>"
                + "<script type=\"application/ld+json\">{\"@type\":\"TVSeries\",\"name\":\"The Rookie\",\"containsSeason\":[{\"@type\":\"TVSeason\",\"seasonNumber\":1,\"aggregateRating\":{\"@type\":\"AggregateRating\",\"ratingValue\":68}}]}</script>";
        check(Ratings.rtSeriesScore(multiSeasonJsonLd) < 0, "empty scorecard with containsSeason JSON-LD does not steal season 1 score");
        int[] latestAfterJsonLd = Ratings.rtSeason(multiSeasonJsonLd);
        check(latestAfterJsonLd != null && latestAfterJsonLd[0] == 2 && latestAfterJsonLd[1] == 90, "latest season wins over containsSeason JSON-LD");
        String seriesAndSeasonJsonLd = "<script type=\"application/ld+json\">{\"@type\":\"TVSeries\",\"containsSeason\":[{\"@type\":\"TVSeason\",\"aggregateRating\":{\"ratingValue\":68}}],\"aggregateRating\":{\"ratingValue\":81}}</script>";
        check(Ratings.rtSeriesScore(seriesAndSeasonJsonLd) == 81, "top-level TVSeries aggregateRating wins over containsSeason");

        // 3. Cache key & OMDb fallback when TMDB lacks imdb_id.
        check("tt18224594".equals(Ratings.cacheKey("tt18224594", true, 171802)), "valid imdbId used as cache key");
        check("tv:171802".equals(Ratings.cacheKey(null, true, 171802)), "tv fallback cache key");
        check("movie:603".equals(Ratings.cacheKey("bad", false, 603)), "movie fallback cache key");
        check(Ratings.cacheKey(null, true, 0) == null, "no key when both missing");
        check("/?t=Blade%20Runner%202099&type=series&y=2026&apikey=k".equals(
                Ratings.omdbSearchPath("Blade Runner 2099", true, 2026, "k")), "omdb series title search path");
        check("/?t=Matrix&type=movie&apikey=k".equals(
                Ratings.omdbSearchPath("Matrix", false, 0, "k")), "omdb movie title search path without year");
        check(Ratings.omdbAccept("True", "series", "2026", true, 2026), "omdb series accepted");
        check(Ratings.omdbAccept("True", "series", "2021-2022", true, 2021), "omdb series range year accepted");
        check(Ratings.omdbAccept("True", "series", "2021\u20132022", true, 2021), "omdb series en-dash range year accepted");
        check(Ratings.omdbAccept("True", "series", "2021\u2013", true, 2021), "omdb ongoing series year accepted");
        check(!Ratings.omdbAccept("True", "movie", "2026", true, 2026), "omdb movie rejected for tv");
        check(!Ratings.omdbAccept("True", "series", "2020", true, 2026), "omdb wrong year rejected");
        check(Ratings.imdbScoreFromFraction("7.5/10") == 75, "fraction score parsed");
        check(Ratings.imdbScoreFromFraction("N/A") < 0 && Ratings.imdbScoreFromFraction(null) < 0, "bad fraction rejected");

        // R2: Individual per-season RT ratings for multi-season series.
        String multiSeason = "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s09\" skeleton=\"panel\"><rt-text slot=\"critics-score\" size=\"0.75\"></rt-text></tile-season>"
                + "<tile-season slot=\"tile\" href=\"https://www.rottentomatoes.com/tv/the_rookie/s03?cmp=1\" skeleton=\"panel\"><rt-text slot=\"criticsScore\">95%</rt-text></tile-season>"
                + "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s2\" skeleton=\"panel\"><rt-text slot=\"critics-score\">90%</rt-text></tile-season>"
                + "<tile-season slot=\"tile\" href=\"/tv/the_rookie/s01\" skeleton=\"panel\"><rt-text slot=\"critics-score\">68%</rt-text></tile-season>";
        java.util.Map<Integer, Integer> bySeason = Ratings.rtSeasons(multiSeason);
        check(bySeason.size() == 3 && bySeason.get(1) == 68 && bySeason.get(2) == 90 && bySeason.get(3) == 95, "all scored seasons parsed");
        Ratings withSeasons = new Ratings("tt7587890", 80, 95, "https://www.rottentomatoes.com/tv/the_rookie", 3, bySeason);
        check(withSeasons.seasonScore(1) == 68 && withSeasons.seasonScore(2) == 90 && withSeasons.seasonScore(3) == 95, "Ratings exposes seasonScore");
        check(withSeasons.seasonScore(9) < 0 && withSeasons.seasonScore(0) < 0, "unscored season returns -1");

        // R3: Default rating on movies before clicking "More info" (HeroView) is Rotten Tomatoes when available.
        Ratings movieRt = new Ratings("tt1856101", 80, 88, "https://www.rottentomatoes.com/m/blade_runner_2049");
        Ratings.HeroScore heroMovie = Ratings.heroScore(true, false, movieRt, 7.6f, 12000);
        check(heroMovie != null && heroMovie.isRt && heroMovie.tomatometer == 88 && heroMovie.fresh, "hero movie uses RT when available");
        Ratings movieRotten = new Ratings("tt0000001", 55, 42, "https://www.rottentomatoes.com/m/x");
        Ratings.HeroScore heroRotten = Ratings.heroScore(true, false, movieRotten, 5.5f, 100);
        check(heroRotten != null && heroRotten.isRt && heroRotten.tomatometer == 42 && !heroRotten.fresh, "hero movie shows rotten RT score");
        Ratings movieZero = new Ratings("tt0000003", 30, 0, "https://www.rottentomatoes.com/m/z");
        Ratings.HeroScore heroZero = Ratings.heroScore(true, false, movieZero, 3.0f, 100);
        check(heroZero != null && heroZero.isRt && heroZero.tomatometer == 0 && !heroZero.fresh, "hero movie shows 0% RT score");
        Ratings movieNoRt = new Ratings("tt0000002", 75, -1, null);
        Ratings.HeroScore heroFallback = Ratings.heroScore(true, false, movieNoRt, 7.4f, 50);
        check(heroFallback != null && !heroFallback.isRt && Math.abs(heroFallback.tmdbVote - 7.4f) < 0.01f, "hero movie falls back to TMDB when no RT");
        Ratings.HeroScore heroNullFallback = Ratings.heroScore(true, false, null, 7.4f, 50);
        check(heroNullFallback != null && !heroNullFallback.isRt, "hero movie falls back to TMDB when ratings null");
        check(Ratings.heroScore(true, false, null, 7.4f, 4) == null, "hero movie hides TMDB when too few votes");
        Ratings.HeroScore detailMovie = Ratings.heroScore(true, true, movieRt, 7.6f, 12000);
        check(detailMovie != null && !detailMovie.isRt, "detail page meta stays TMDB");
        Ratings.HeroScore heroTv = Ratings.heroScore(false, false, movieRt, 8.1f, 500);
        check(heroTv != null && !heroTv.isRt, "hero series stays TMDB");

        System.out.println("Ratings: " + assertions + " assertions passed");
    }
}
