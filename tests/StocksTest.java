package io.freemytv;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Calendar;

/** The S&P 500 and the Nasdaq: the day's line, and what week, month and year are counted from. */
public final class StocksTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    private static long ny(int y, int m, int d, int h, int min) {
        return ZonedDateTime.of(y, m, d, h, min, 0, 0, ZoneId.of("America/New_York")).toInstant().toEpochMilli();
    }

    public static void main(String[] args) {
        double nan = Double.NaN;
        long open = ny(2026, 12, 29, 9, 30), close = ny(2026, 12, 29, 16, 0), step = 5 * 60_000L;
        Stocks.Day d = Stocks.line(open, close, 200, 210, open + 12 * 60_000L,
                new long[] {open, open + step, open + 2 * step}, new double[] {202, nan, 206});
        check(d.times.length == 2 && d.times[0] == open + step, "a step without a price is skipped, the others end their 5 minutes");
        check(d.times[1] == open + 12 * 60_000L && d.last() == 210, "the line ends now, at the price of now");
        check(d.moved(0) == 1 && d.changes()[0] == 5, "today is from the close before");
        check(Double.isNaN(d.changes()[1]), "no week without its closes");

        long[] days = {ny(2025, 12, 30, 9, 30), ny(2025, 12, 31, 9, 30), ny(2026, 1, 2, 9, 30), ny(2026, 11, 30, 9, 30),
                ny(2026, 12, 1, 9, 30), ny(2026, 12, 24, 9, 30), ny(2026, 12, 28, 9, 30)};
        Stocks.since(d, days, new double[] {90, 100, 101, 150, 151, 175, 200});
        check(d.week == 175 && d.month == 150 && d.year == 100, "week from Friday's close (Thursday's, before a holiday), month and year alike");
        check(Math.abs(d.changes()[1] - 20) < 1e-9 && Math.abs(d.changes()[3] - 110) < 1e-9, "each in percent");
        Stocks.since(d, days, new double[] {90, nan, 101, 150, 151, 175, 200});
        check(d.year == 90, "a missing close is skipped");

        check(Stocks.start(ny(2026, 12, 27, 20, 0), Calendar.WEEK_OF_YEAR) == ny(2026, 12, 21, 0, 0), "Sunday ends the week");
        check(Stocks.start(ny(2026, 12, 28, 9, 30), Calendar.WEEK_OF_YEAR) == ny(2026, 12, 28, 0, 0), "Monday begins it");
        check(Stocks.start(ny(2027, 1, 1, 12, 0), Calendar.WEEK_OF_YEAR) == ny(2026, 12, 28, 0, 0), "a week over New Year");
        check(Stocks.today(open, ny(2026, 12, 29, 23, 0)) && !Stocks.today(open, ny(2026, 12, 30, 8, 0)), "today until midnight in New York");
        check(Stocks.every(open) == step && Stocks.every(ny(2026, 12, 29, 9, 0)) > step && Stocks.every(ny(2026, 12, 26, 12, 0)) > step,
                "often only in the market's hours");
        check(Stocks.closesUrl(0, open).contains("%5EGSPC?period1=" + ny(2025, 12, 20, 0, 0) / 1000 + "&"), "closes from the year before");

        Stocks.Day a = Stocks.line(open, close, 200, 204, open + 12 * 60_000L,
                new long[] {open, open + step, open + 2 * step}, new double[] {202, 198, 206});
        Stocks.Day b = Stocks.line(open, close, 1000, 960, open + 11 * 60_000L,
                new long[] {open, open + step, open + 2 * step}, new double[] {1030, nan, 1000});
        a.week = 102; b.week = 960; a.month = b.month = a.year = b.year = 100;
        Stocks.Day m = Stocks.market(new Stocks.Day[] {a, b}, true, true);
        check(Math.abs(m.moved(0) - 2) < 1e-9 && Math.abs(m.moved(1) - 1) < 1e-9, "one line: the average, a missed step at the price before");
        check(m.times[2] == a.times[2] && Math.abs(m.changes()[0] + 1) < 1e-9 && Math.abs(m.moved(2) + 1) < 1e-9, "it ends at both indexes' price of now");
        check(Math.abs(m.changes()[1] - 50) < 1e-9, "the week's average");
        check(Math.abs(Stocks.market(new Stocks.Day[] {a, b}, false, true).changes()[0] + 4) < 1e-9, "one index off: the other alone");
        check(Stocks.market(new Stocks.Day[2], true, true) == null, "nothing yet");
        b.open -= 24 * 3_600_000L;
        check(Math.abs(Stocks.market(new Stocks.Day[] {a, b}, true, true).changes()[0] - 2) < 1e-9, "yesterday's isn't mixed with today's");

        Stocks.Movers v = new Stocks.Movers();
        v.add("AAA", -1);
        v.add("BBB", nan);
        v.add("CCC", 3);
        v.add("DDD", -2);
        check(v.best.equals("CCC") && v.up == 3 && v.worst.equals("DDD") && v.down == -2 && v.seen == 3, "the best and the worst");
        StringBuilder csv = new StringBuilder("Symbol,Security\nBRK.B,Berkshire\n");
        for (int i = 0; i < 450; i++) csv.append((char) ('A' + i / 26)).append((char) ('A' + i % 26)).append(",\"X, Inc.\"\n");
        check(Stocks.companies(csv.toString()).size() == 451 && Stocks.companies(csv.toString()).get(0).equals("BRK-B"), "Yahoo's symbols");
        check(Stocks.moversDue(a, open, open + 20 * 60_000L) && !Stocks.moversDue(a, open, open + 10 * 60_000L), "every 15 minutes");
        check(!Stocks.moversDue(a, close + 21 * 60_000L, close + 90 * 60_000L) && Stocks.moversDue(a, close, close + 21 * 60_000L), "once after the close");

        boolean refused = false;
        try { Stocks.line(open, close, 200, 210, open, new long[0], new double[0]); } catch (IllegalArgumentException e) { refused = true; }
        check(refused, "a day without prices is refused");
        System.out.println("StocksTest: " + assertions + " assertions");
    }
}
