package io.freemytv;

import java.util.Calendar;
import java.util.TimeZone;

/** FRED's CSV of the S&P 500 and the Nasdaq: the week each tile shows. */
public final class StocksTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        TimeZone zone = TimeZone.getTimeZone("America/New_York");
        String csv = "observation_date,SP500,NASDAQCOM\n2026-01-01,,50\n2026-01-02,100,60\n2026-01-05,101,.\n2026-01-06,102,62\n"
                + "2026-01-07,103,63\n2026-01-08,104,64\n2026-01-09,105,65\n2026-01-12,110,66\n2026-01-13,,54\n";
        Stocks.Week[] all = Stocks.parse(csv, zone), w = Stocks.shown(all, true, false);
        check(w[1] == null && w[0].closes.length == 6 && w[0].closes[0] == 101 && w[0].last() == 110, "one index: its last six closes");
        check(Math.abs(w[0].change() - 900.0 / 101) < 1e-9 && w[0].moved(0) == 0, "the change is from the first close shown");
        w = Stocks.shown(all, false, true);
        check(w[0] == null && w[1].closes[0] == 62 && w[1].last() == 54 && w[1].change() < 0, "an index skips its own empty days");
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(w[1].days[5]);
        check(c.get(Calendar.DAY_OF_WEEK) == Calendar.TUESDAY && c.get(Calendar.HOUR_OF_DAY) == 12, "a close keeps its weekday");
        w = Stocks.shown(all, true, true);
        check(java.util.Arrays.equals(w[0].days, w[1].days), "together, the same days");
        check(w[0].last() == 110 && w[1].last() == 66 && w[0].closes[0] == 100 && w[1].closes[0] == 60,
                "a day only one index has is left out of both");
        w = Stocks.shown(Stocks.parse("observation_date,SP500,NASDAQCOM\r\n2026-01-02,,60\r\n2026-01-05,7,61\r\n", zone), true, true);
        check(w[0] == null && w[1] == null, "one day in common is no line");
        boolean refused = false;
        try { Stocks.parse("<html>busy</html>", zone); } catch (IllegalArgumentException e) { refused = true; }
        check(refused, "a page that isn't the CSV is refused");
        check(Stocks.url(1767268800000L).endsWith("?id=SP500,NASDAQCOM&cosd=2025-12-16,2025-12-16"), "16 days back, once per series");
        System.out.println("StocksTest: " + assertions + " assertions");
    }
}
