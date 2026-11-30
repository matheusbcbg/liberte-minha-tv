package io.freemytv;

public final class TitleMatchTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        check(TitleMatch.accept("Coringa", 2019, "Coringa", "Joker", 2019, 50, true), "same title, same year");
        check(TitleMatch.accept("Coringa", 0, "Coringa", "Joker", 2019, 1, false), "same title, no year asked");
        check(!TitleMatch.accept("Coringa", 2019, "Coringa: Delírio a Dois", "Joker: Folie à Deux", 2024, 80, true), "a sequel fails");
        check(!TitleMatch.accept("Coringa", 0, "Coringa: Delírio a Dois", "Joker: Folie à Deux", 2024, 80, true), "a sequel fails without a year");
        check("claro video".equals(TitleMatch.plain("Claro Vídeo")), "plain drops accents and case");
        check(TitleMatch.plain("Disney+").equals("disney plus"), "plus");
        check(TitleMatch.plain(null).isEmpty(), "null plain");
        check(TitleMatch.accept("CLARO VÍDEO!", 0, "Claro video", null, 0, 0, false), "plain equality");
        check(TitleMatch.accept("Joker", 2019, "Coringa", "Joker", 2019, 5, false), "the original title passes");
        check(TitleMatch.accept("Joker", 2019, "Coringa", "Joker", 2020, 5, false), "year +1 passes");
        check(!TitleMatch.accept("Joker", 2019, "Coringa", "Joker", 2021, 5, false), "year +2 fails an exact title");
        check(!TitleMatch.accept("Joker", 2019, "Coringa", "Joker", 0, 5, false), "a result without a year fails a known year");
        check(!TitleMatch.accept("Coringa (dublado)", 0, "Coringa", null, 2019, 90, true), "first result without a year asked fails");
        check(TitleMatch.accept("Coringa (dublado)", 2019, "Coringa", null, 2018, 10, true), "first, year -1, popularity 10 passes");
        check(TitleMatch.accept("Coringa (dublado)", 2019, "Coringa", null, 2020, 55.5, true), "first, year +1, popular passes");
        check(!TitleMatch.accept("Coringa (dublado)", 2019, "Coringa", null, 2021, 90, true), "first, year +2 fails");
        check(!TitleMatch.accept("Coringa (dublado)", 2019, "Coringa", null, 2019, 9, true), "first, popularity 9 fails");
        check(!TitleMatch.accept("Coringa (dublado)", 2019, "Coringa", null, 2019, 90, false), "not first fails");
        check(!TitleMatch.accept("", 0, "", "", 0, 100, true), "empty wanted fails");
        check(!TitleMatch.accept(null, 2019, null, null, 2019, 100, true), "null wanted fails");
        check(!TitleMatch.key("com.wbd.stream", "Coringa", true).equals(TitleMatch.key("com.wbd.stream", "Coringa", false)), "key: movie and tv differ");
        check(TitleMatch.key("com.wbd.stream", "Coringa", true).equals(TitleMatch.key("com.wbd.stream", "CORINGA", true)), "key: plain title");
        check(!TitleMatch.key("com.wbd.stream", "Coringa", true).equals(TitleMatch.key("com.netflix.ninja", "Coringa", true)), "key: per app");
        java.util.List<String> q = TitleMatch.queries("Rick and Morty: S7 E3");
        check(q.size() == 2 && q.get(1).equals("Rick and Morty"), "queries: season and episode dropped " + q);
        check(TitleMatch.queries("Rick and Morty - Temporada 7").contains("Rick and Morty"), "queries: temporada dropped");
        check(TitleMatch.queries("Rick and Morty (2013)").contains("Rick and Morty"), "queries: year dropped");
        check(TitleMatch.queries("Rick and Morty: Pickle Rick").get(1).equals("Rick and Morty"), "queries: before the colon");
        check(TitleMatch.queries("Coringa").size() == 1, "queries: a plain title is one search");
        check(TitleMatch.queries(null).isEmpty(), "queries: null");
        check(TitleMatch.accept("Rick & Morty", 0, "Rick and Morty", "Rick and Morty", 2013, 300, true), "& reads as and");
        check(TitleMatch.queries("Rick & Morty").contains("Rick and Morty"), "queries: & as and " + TitleMatch.queries("Rick & Morty"));
        check(!TitleMatch.accept("Rick & Morty", 0, "Rick", null, 2013, 300, false), "core still needs every other word");
        // A spoken search opens the title straight away only when one result is clearly it.
        String[] t = {"Duna", "Duna: Parte Dois", "Duna", "Dune: The Sisterhood"};
        String[] o = {"Dune", "Dune: Part Two", "Dune", "Dune: Prophecy"};
        int[] y = {2021, 2024, 1984, 2024};
        float[] p = {90, 120, 20, 40};
        check(TitleMatch.voicePick("duna", t, o, y, p) == 0, "two Dunas: the far more popular one");
        check(TitleMatch.voicePick("Duna 1984", t, o, y, p) == 2, "a year said picks that one");
        check(TitleMatch.voicePick("Dune 2021", t, o, y, p) == 0, "by the original name and year");
        check(TitleMatch.voicePick("duna parte dois", t, o, y, p) == 1, "the whole name");
        check(TitleMatch.voicePick("Duna 2", t, o, y, p) == -1, "not a name of any: the list");
        check(TitleMatch.voicePick("duna 1990", t, o, y, p) == -1, "no Duna of that year: the list");
        check(TitleMatch.voicePick("Coringa", new String[] {"Coringa", "Coringa"}, new String[] {"Joker", "Joker"},
                new int[] {2019, 2010}, new float[] {50, 30}) == -1, "two of the name, neither far ahead: the list");
        check(TitleMatch.voicePick("a odisseia", new String[] {"A Odisseia"}, new String[] {"The Odyssey"},
                new int[] {2026}, new float[] {300}) == 0, "the only one");
        check(TitleMatch.voicePick("", t, o, y, p) == -1 && TitleMatch.voicePick(null, t, o, y, p) == -1, "nothing said");
        check(TitleMatch.voicePick("duna", new String[0], new String[0], new int[0], new float[0]) == -1, "no results");
        check(TitleMatch.voicePick("1917", new String[] {"1917"}, new String[] {"1917"}, new int[] {2019}, new float[] {30}) == 0,
                "a name that is a year");
        // A name that ends in a year is a name first (Blade Runner 2049, Wonder Woman 1984).
        check(TitleMatch.voicePick("Blade Runner 2049", new String[] {"Blade Runner 2049", "Blade Runner"},
                new String[] {"Blade Runner 2049", "Blade Runner"}, new int[] {2017, 1982}, new float[] {50, 40}) == 0, "the whole name, a year in it");
        check(TitleMatch.voicePick("Wonder Woman 1984", new String[] {"Mulher-Maravilha 1984", "Mulher-Maravilha"},
                new String[] {"Wonder Woman 1984", "Wonder Woman"}, new int[] {2020, 2017}, new float[] {30, 60}) == 0, "by its original name");
        check("duna".equals(TitleMatch.withoutYear("duna 1984")) && "blade runner".equals(TitleMatch.withoutYear("blade runner 2049"))
                && TitleMatch.withoutYear("duna") == null && TitleMatch.withoutYear("1917") == null, "the name before a year");
        // "a", "i", "e" are words of names, not "and": "Robot" isn't "I, Robot".
        check(TitleMatch.voicePick("Robot", new String[] {"Eu, Robô", "Robot"}, new String[] {"I, Robot", "Robot"},
                new int[] {2004, 2010}, new float[] {30, 5}) == 1, "Robot, not I, Robot");
        check(TitleMatch.voicePick("A Freira", new String[] {"Freira"}, new String[] {"Nun"}, new int[] {2018}, new float[] {9}) == -1, "an article counts");
        check(TitleMatch.voicePick("Rick e Morty", new String[] {"Rick and Morty"}, new String[] {"Rick and Morty"},
                new int[] {2013}, new float[] {90}) == 0, "and said in another language");
        System.out.println("TitleMatch: " + assertions + " assertions passed");
    }
}
