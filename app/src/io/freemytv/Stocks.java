package io.freemytv;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * The S&P 500 and the Nasdaq Composite: their daily closes from FRED (the St. Louis Fed's public data, no key), one CSV
 * for both. Closes, not live prices: FRED has a day's some hours after the market shuts.
 */
final class Stocks {
    private Stocks() {}

    /** FRED's series, in the order the tiles show them. */
    static final String[] SERIES = {"SP500", "NASDAQCOM"};
    static final String[] NAMES = {"S&P 500", "Nasdaq"};
    /** The last close and the five trading days before it: a week, from one weekday to the same one without holidays. */
    static final int POINTS = 6;
    private static final long DAY = 24 * 60 * 60_000L;

    /** One index's week, oldest first. */
    static final class Week {
        final long[] days;   // noon of each day on the given clock
        final double[] closes;

        Week(long[] days, double[] closes) {
            this.days = days;
            this.closes = closes;
        }

        double last() { return closes[closes.length - 1]; }

        /** From the first close shown to the last (%). */
        double change() { return (last() - closes[0]) / closes[0] * 100; }
    }

    /** The last 16 days, enough for six closes around the holidays; FRED wants the start once per series. */
    static String url(long now) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(now - 16 * DAY);
        String from = String.format(java.util.Locale.ROOT, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH));
        return "https://fred.stlouisfed.org/graph/fredgraph.csv?id=" + String.join(",", SERIES) + "&cosd=" + from + "," + from;
    }

    /**
     * The CSV's weeks, in SERIES' order; null for an index with fewer than two closes. A holiday, or a close one index
     * has before the other, is an empty cell ("." in older files): that index skips the day.
     */
    static Week[] parse(String csv, TimeZone zone) {
        String[] lines = csv.trim().split("\r?\n");
        String[] head = lines[0].split(",", -1);
        Week[] out = new Week[SERIES.length];
        for (int s = 0; s < SERIES.length; s++) {
            int col = java.util.Arrays.asList(head).indexOf(SERIES[s]);
            if (col < 0) throw new IllegalArgumentException("no " + SERIES[s] + " in FRED's answer");
            List<Long> days = new ArrayList<>();
            List<Double> closes = new ArrayList<>();
            for (int i = 1; i < lines.length; i++) {
                String[] cells = lines[i].split(",", -1);
                if (cells.length <= col || cells[col].isEmpty() || cells[col].equals(".")) continue;
                double v = Double.parseDouble(cells[col]);
                if (!(v > 0)) continue;
                String[] d = cells[0].split("-");
                Calendar c = Calendar.getInstance(zone);
                c.clear();
                c.set(Integer.parseInt(d[0]), Integer.parseInt(d[1]) - 1, Integer.parseInt(d[2]), 12, 0);
                days.add(c.getTimeInMillis());
                closes.add(v);
            }
            int n = Math.min(POINTS, closes.size()), first = closes.size() - n;
            if (n < 2) continue;
            long[] at = new long[n];
            double[] v = new double[n];
            for (int i = 0; i < n; i++) {
                at[i] = days.get(first + i);
                v[i] = closes.get(first + i);
            }
            out[s] = new Week(at, v);
        }
        return out;
    }
}
