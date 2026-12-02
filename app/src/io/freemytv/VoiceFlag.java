package io.freemytv;

/**
 * The remote's mic on our own screens. The home screen and Explore each write their pid to a file of their own
 * (filesDir/voice-target-*) while they're in front (RemoteKeys.voiceTarget); the key service (RemoteKeys.onKey) then
 * takes the mic's key for Explore's voice search instead of the system's assistant, but only if that pid is still the
 * file's process (a pid can be used again after ours died). Plain Java (tested on the JDK): the key codes are
 * android.view.KeyEvent's.
 */
final class VoiceFlag {
    private VoiceFlag() {}

    /** KeyEvent.KEYCODE_SEARCH, KEYCODE_ASSIST and KEYCODE_VOICE_ASSIST. */
    static final int SEARCH = 84, ASSIST = 219, VOICE_ASSIST = 231;
    /** One file per process, which only that process writes and deletes (no read-then-delete across processes). */
    static final String HOME_FILE = "voice-target-home", EXPLORE_FILE = "voice-target-explore";
    static final String[] FILES = {HOME_FILE, EXPLORE_FILE};
    private static final String EXPLORE = "io.freemytv:explore", HOME = "io.freemytv:home";

    /** A key the remote's mic sends. */
    static boolean voiceKey(int keyCode) {
        return keyCode == SEARCH || keyCode == ASSIST || keyCode == VOICE_ASSIST;
    }

    /** The file's pid (digits only, 1 to 2^31-1), or -1. */
    static int pid(String text) {
        if (text == null) return -1;
        String t = text.trim();
        if (t.isEmpty() || t.length() > 10) return -1;
        long n = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch < '0' || ch > '9') return -1;
            n = n * 10 + (ch - '0');
        }
        return n >= 1 && n <= Integer.MAX_VALUE ? (int) n : -1;
    }

    /** /proc/<pid>/cmdline is one of the processes with our screens (it ends in a NUL). */
    static boolean ours(String cmdline) {
        String name = name(cmdline);
        return name.equals(EXPLORE) || name.equals(HOME);
    }

    /** /proc/<pid>/cmdline is the process that writes this file. */
    static boolean owns(String file, String cmdline) {
        String name = name(cmdline);
        return HOME_FILE.equals(file) ? name.equals(HOME) : EXPLORE_FILE.equals(file) && name.equals(EXPLORE);
    }

    private static String name(String cmdline) {
        if (cmdline == null) return "";
        int end = cmdline.indexOf('\u0000');
        return end >= 0 ? cmdline.substring(0, end) : cmdline;
    }

    /**
     * Recognizers in the order to pick them (no chooser on the TV). From Android 12 (API 31), Google's Speech
     * Recognition & Synthesis app (com.google.android.tts) provides TranscriptionActivity and comes first, because
     * Katniss's VoiceInputActivity omits finish() in onResults and stays frozen on screen; on older Android TVs TTS
     * comes last.
     */
    private static final String[] RECOGNIZERS = {"com.google.android.katniss", "com.google.android.googlequicksearchbox"};
    private static final String TTS = "com.google.android.tts";

    /** The recognizer to send speech to among the packages that answer it, or null. */
    static String recognizer(String[] packages, int sdkInt) {
        if (packages == null || packages.length == 0) return null;
        if (sdkInt >= 31) {
            for (String p : packages) if (TTS.equals(p)) return p;
        }
        for (String want : RECOGNIZERS) for (String p : packages) if (want.equals(p)) return p;
        for (String p : packages) if (p != null && !TTS.equals(p)) return p;
        for (String p : packages) if (p != null) return p;
        return null;
    }
}
