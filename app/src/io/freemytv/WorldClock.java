package io.freemytv;

import java.util.TimeZone;

/** The second clock, beside the TV's own and as large: Casablanca's. */
final class WorldClock {
    private WorldClock() {}

    static final String CITY = "Casablanca";
    /**
     * Morocco went back to GMT all year on 2026-09-20 (tzdata 2026). Not "Africa/Casablanca": a TV with older rules
     * still adds the hour it dropped.
     */
    static final TimeZone ZONE = TimeZone.getTimeZone("GMT");

    static DayPhase phase(long now) { return DayPhase.at(now, 33.5731, -7.5898, ZONE); }
}
