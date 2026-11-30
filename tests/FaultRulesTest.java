package io.freemytv;

public final class FaultRulesTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        long now = 1_800_000_000_000L, minute = 60_000L;
        // The new settings screen was open in a process that's gone: a crash, unless an update ended that process.
        check(FaultRules.crashed(now - 2 * minute, now, now - 60 * minute), "died with the screen open, no update since");
        check(!FaultRules.crashed(now - 2 * minute, now, now - minute), "the app was updated after: an install killed it (not a crash)");
        check(!FaultRules.crashed(now - 2 * minute, now, now - 2 * minute), "updated the same moment");
        check(!FaultRules.crashed(now - 11 * minute, now, 0), "too long ago to tell");
        check(FaultRules.crashed(now - 2 * minute, now, 0), "the update time unknown: as before");
        check(!FaultRules.crashed(now + 5 * minute, now, 0), "a mark from the future (the clock moved): not a crash");
        System.out.println("FaultRules: " + assertions + " assertions passed");
    }
}
