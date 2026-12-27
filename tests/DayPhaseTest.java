package io.freemytv;

import java.time.Instant;
import java.util.TimeZone;

/** The time of day at a place, against known sunrises and sunsets. */
public final class DayPhaseTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    private static double height(String utc, double lat, double lon) {
        return DayPhase.sun(Instant.parse(utc).toEpochMilli(), lat, lon)[0];
    }

    private static void is(DayPhase want, String utc) {
        DayPhase got = DayPhase.at(Instant.parse(utc).toEpochMilli(), 33.5731, -7.5898, TimeZone.getTimeZone("GMT"));
        check(got == want, utc + " in Casablanca is " + got + ", not " + want);
    }

    public static void main(String[] args) {
        // London, 21 June 2026: sunrise 03:43 and sunset 20:21 UTC. Equator, equinox: overhead at noon.
        check(Math.abs(height("2026-06-21T03:43:00Z", 51.5074, -0.1278) + 0.833) < 0.3, "London's sunrise");
        check(Math.abs(height("2026-06-21T20:21:00Z", 51.5074, -0.1278) + 0.833) < 0.3, "London's sunset");
        check(height("2026-03-20T12:07:00Z", 0, 0) > 89, "overhead at the equinox");
        is(DayPhase.MIDNIGHT, "2026-12-27T00:10:00Z");
        is(DayPhase.LATE_NIGHT, "2026-12-27T02:00:00Z");
        is(DayPhase.EARLY_MORNING, "2026-12-27T05:12:00Z");
        is(DayPhase.DAWN, "2026-12-27T07:00:00Z");
        is(DayPhase.SUNRISE, "2026-12-27T07:45:00Z");
        is(DayPhase.MORNING, "2026-12-27T09:30:00Z");
        is(DayPhase.LATE_MORNING, "2026-12-27T10:45:00Z");
        is(DayPhase.NOON, "2026-12-27T12:00:00Z");
        is(DayPhase.AFTERNOON, "2026-12-27T15:00:00Z");
        is(DayPhase.GOLDEN_HOUR, "2026-12-27T16:45:00Z");
        is(DayPhase.SUNSET, "2026-12-27T17:20:00Z");
        is(DayPhase.DUSK, "2026-12-27T18:00:00Z");
        is(DayPhase.EVENING, "2026-12-27T20:00:00Z");
        is(DayPhase.NIGHT, "2026-12-27T22:30:00Z");
        is(DayPhase.MIDNIGHT, "2026-12-27T23:40:00Z");
        TimeZone pacific = TimeZone.getTimeZone("America/Los_Angeles");
        long same = Instant.parse("2026-12-27T07:45:00Z").toEpochMilli();
        check(DayPhase.at(same, 34.05, -118.24, pacific) == DayPhase.MIDNIGHT, "each place has its own: midnight in Los Angeles then");
        System.out.println("DayPhaseTest: " + assertions + " assertions");
    }
}
