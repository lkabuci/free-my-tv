package io.freemytv;

import java.time.Instant;
import java.util.Locale;

/** Casablanca's clock: GMT all year, and its own day. */
public final class WorldClockTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        long winter = Instant.parse("2026-12-27T05:12:00Z").toEpochMilli(), summer = Instant.parse("2027-07-01T17:05:00Z").toEpochMilli();
        check(WorldClock.ZONE.getOffset(winter) == 0, "GMT in winter");
        check(WorldClock.ZONE.getOffset(summer) == 0, "no summer time");
        check(WorldClock.phase(winter) == DayPhase.EARLY_MORNING, "before dawn there");
        check(WorldClock.phase(summer) == DayPhase.AFTERNOON, "a July afternoon there");
        System.out.println("WorldClockTest: " + assertions + " assertions");
    }
}
