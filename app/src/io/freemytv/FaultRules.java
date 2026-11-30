package io.freemytv;

/** SettingsActivity.SetFaults' rule, in pure Java (tests/FaultRulesTest.java). */
final class FaultRules {
    /** How recent a dead process's mark must be to count as a crash. */
    static final long CRASH_MS = 10 * 60_000L;

    private FaultRules() {}

    /**
     * The new settings screen's mark was left by a process that's gone (written at markAt): a crash only when recent and
     * the app wasn't updated since (updatedAt, 0 unknown). An install kills the app's processes, the screen with them.
     */
    static boolean crashed(long markAt, long now, long updatedAt) {
        if (markAt > now || now - markAt >= CRASH_MS) return false;
        return updatedAt <= 0 || updatedAt < markAt;
    }
}
