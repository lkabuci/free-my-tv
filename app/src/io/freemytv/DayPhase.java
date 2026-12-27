package io.freemytv;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * The time of day at a place, from where the sun is over it (worked out here, offline) and, for noon, the evening and
 * midnight, from its clock.
 */
enum DayPhase {
    MIDNIGHT("Midnight", "clear_night"), LATE_NIGHT("Late night", "clear_night"), EARLY_MORNING("Early morning", "clear_night"),
    DAWN("Dawn", "sunrise"), SUNRISE("Sunrise", "sunrise"), MORNING("Morning", "sunny"), LATE_MORNING("Late morning", "sunny"),
    NOON("Noon", "sunny"), AFTERNOON("Afternoon", "sunny"), GOLDEN_HOUR("Golden hour", "sunset"), SUNSET("Sunset", "sunset"),
    DUSK("Dusk", "sunset"), EVENING("Evening", "clear_night"), NIGHT("Night", "clear_night");

    final String label, symbol;

    DayPhase(String label, String symbol) {
        this.label = label;
        this.symbol = symbol;
    }

    /**
     * The sun's height in degrees: its edge at the horizon, seen through the air; up to LOW it's still sunrise (or
     * sunset already); an afternoon sun under GOLDEN is golden; the first and the last light are at LIGHT.
     */
    private static final double HORIZON = -0.833, LOW = 4, GOLDEN = 10, LIGHT = -12;

    static DayPhase at(long now, double latitude, double longitude, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(now);
        int minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        double[] sun = sun(now, latitude, longitude);
        boolean rising = sun[1] < 0;
        if (sun[0] >= LOW) {
            if (minute >= 11 * 60 + 30 && minute < 12 * 60 + 30) return NOON;
            if (minute < 12 * 60) return minute < 10 * 60 ? MORNING : LATE_MORNING;
            return !rising && sun[0] < GOLDEN ? GOLDEN_HOUR : AFTERNOON;
        }
        if (sun[0] >= HORIZON) return rising ? SUNRISE : SUNSET;
        if (sun[0] >= LIGHT) return rising ? DAWN : DUSK;
        if (minute >= 23 * 60 + 30 || minute < 30) return MIDNIGHT;
        if (minute < 4 * 60) return LATE_NIGHT;
        if (minute < 12 * 60) return EARLY_MORNING;
        return minute < 22 * 60 ? EVENING : NIGHT;
    }

    /** The sun's height over the horizon and its hour angle (negative until it's highest), in degrees, to about 0.1. */
    static double[] sun(long now, double latitude, double longitude) {
        double d = now / 86_400_000.0 - 10957.5;   // days since 2000-01-01 12:00 UTC
        double g = Math.toRadians(357.529 + 0.98560028 * d);
        double l = Math.toRadians(280.459 + 0.98564736 * d + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g));
        double tilt = Math.toRadians(23.439 - 0.00000036 * d);
        double right = Math.toDegrees(Math.atan2(Math.cos(tilt) * Math.sin(l), Math.cos(l)));
        double declination = Math.asin(Math.sin(tilt) * Math.sin(l));
        double hour = (280.46061837 + 360.98564736629 * d + longitude - right) % 360;
        if (hour < -180) hour += 360;
        if (hour >= 180) hour -= 360;
        double lat = Math.toRadians(latitude);
        double height = Math.asin(Math.sin(lat) * Math.sin(declination)
                + Math.cos(lat) * Math.cos(declination) * Math.cos(Math.toRadians(hour)));
        return new double[] {Math.toDegrees(height), hour};
    }
}
