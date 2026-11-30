package io.freemytv;

public final class VoiceFlagTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        // The remote's mic sends one of these (android.view.KeyEvent's values); the system would hand it to the Assistant.
        check(VoiceFlag.SEARCH == 84 && VoiceFlag.ASSIST == 219 && VoiceFlag.VOICE_ASSIST == 231, "KeyEvent's codes");
        check(VoiceFlag.voiceKey(VoiceFlag.ASSIST) && VoiceFlag.voiceKey(VoiceFlag.VOICE_ASSIST) && VoiceFlag.voiceKey(VoiceFlag.SEARCH),
                "the mic's keys");
        check(!VoiceFlag.voiceKey(VoiceFlag.SEARCH + 1) && !VoiceFlag.voiceKey(23), "not others");

        // Our screen in front writes its pid; the key service believes it only if that pid is still one of our screens.
        check(VoiceFlag.pid("1234\n") == 1234 && VoiceFlag.pid(" 77 ") == 77, "a pid");
        check(VoiceFlag.pid("") < 0 && VoiceFlag.pid(null) < 0 && VoiceFlag.pid("x") < 0 && VoiceFlag.pid("0") < 0
                && VoiceFlag.pid("-5") < 0 && VoiceFlag.pid("12a") < 0 && VoiceFlag.pid("99999999999") < 0, "not a pid");
        check(VoiceFlag.pid("2147483647") == 2147483647, "the largest pid");
        check(VoiceFlag.ours("io.freemytv:explore\u0000"), "Explore's process (cmdline ends in a NUL)");
        check(VoiceFlag.ours("io.freemytv:explore"), "without the NUL");
        check(VoiceFlag.ours("io.freemytv:home\u0000"), "the home screen's process");
        check(!VoiceFlag.ours("io.freemytv:explorer") && !VoiceFlag.ours("io.freemytv:homex") && !VoiceFlag.ours(null)
                        && !VoiceFlag.ours("") && !VoiceFlag.ours("io.freemytv") && !VoiceFlag.ours("io.freemytv:keys\u0000")
                        && !VoiceFlag.ours("com.other:explore"),
                "another process (a pid used again after ours died, our main or key process)");

        // One file per process (no read-then-delete across processes): each names only its own process's pid.
        check(!VoiceFlag.HOME_FILE.equals(VoiceFlag.EXPLORE_FILE) && VoiceFlag.FILES.length == 2, "two files");
        check(VoiceFlag.owns(VoiceFlag.EXPLORE_FILE, "io.freemytv:explore\u0000"), "Explore's file, Explore's pid");
        check(VoiceFlag.owns(VoiceFlag.HOME_FILE, "io.freemytv:home\u0000"), "the home screen's file, its pid");
        check(!VoiceFlag.owns(VoiceFlag.HOME_FILE, "io.freemytv:explore\u0000") && !VoiceFlag.owns(VoiceFlag.EXPLORE_FILE, "io.freemytv:home"),
                "a pid of the other process");
        check(!VoiceFlag.owns(VoiceFlag.HOME_FILE, "com.other:home") && !VoiceFlag.owns("x", "io.freemytv:home") && !VoiceFlag.owns(null, null),
                "neither ours");
        // Two apps answer "recognize speech" (Katniss and Google's TTS app): ours picks one, so no chooser shows.
        check("com.google.android.katniss".equals(VoiceFlag.recognizer(new String[] {
                "com.google.android.tts", "com.google.android.katniss"})), "Google TV's own recognizer first");
        check("com.google.android.googlequicksearchbox".equals(VoiceFlag.recognizer(new String[] {
                "com.google.android.tts", "com.google.android.googlequicksearchbox"})), "then the Google app");
        check("com.other.voice".equals(VoiceFlag.recognizer(new String[] {"com.other.voice", "com.google.android.tts"})),
                "another recognizer before Google's TTS app");
        check("com.google.android.tts".equals(VoiceFlag.recognizer(new String[] {"com.google.android.tts"})), "the only one");
        check(VoiceFlag.recognizer(new String[0]) == null && VoiceFlag.recognizer(null) == null, "none");
        System.out.println("VoiceFlag: " + assertions + " assertions passed");
    }
}
