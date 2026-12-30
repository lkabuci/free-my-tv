package io.freemytv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Iterator;
import java.util.List;
import java.util.TimeZone;

/**
 * The S&P 500 and the Nasdaq Composite: the day's line, and how far each is up or down today, this week, this month and
 * this year. From Yahoo Finance's chart service (no key, and no promise either: it's what their own site reads).
 */
final class Stocks {
    private Stocks() {}

    static final String[] SYMBOLS = {"%5EGSPC", "%5EIXIC"};
    static final String[] NAMES = {"S&P 500", "Nasdaq"};
    private static final TimeZone NEW_YORK = TimeZone.getTimeZone("America/New_York");
    private static final long MINUTE = 60_000L, STEP = 5 * MINUTE;

    /** One index's last trading day (today's, once the market has opened). Times in ms. */
    static final class Day {
        long open, close;    // the session's hours, also while it's still on
        long[] times;        // the line so far, oldest first
        double[] prices;
        double before;       // the close of the trading day before
        double week, month, year;   // the last close before this week, month and year began; NaN when unknown

        double last() { return prices[prices.length - 1]; }

        /** From the close before to point `i` (%): what lets two indexes share one scale. */
        double moved(int i) { return since(before, prices[i]); }

        /** Today, this week, this month, this year (%). */
        double[] changes() {
            return new double[] {since(before, last()), since(week, last()), since(month, last()), since(year, last())};
        }
    }

    private static double since(double from, double to) { return (to - from) / from * 100; }

    static String dayUrl(int s) {
        return "https://query1.finance.yahoo.com/v8/finance/chart/" + SYMBOLS[s] + "?range=1d&interval=5m";
    }

    /** The daily closes before the session, from late December of the year before. */
    static String closesUrl(int s, long open) {
        return "https://query1.finance.yahoo.com/v8/finance/chart/" + SYMBOLS[s] + "?period1="
                + (start(open, Calendar.YEAR) / 1000 - 12 * 24 * 60 * 60) + "&period2=" + open / 1000 + "&interval=1d";
    }

    /** Every 5 minutes around the market's hours (9:30 to 16:00 in New York), every hour otherwise. */
    static long every(long now) {
        Calendar c = Calendar.getInstance(NEW_YORK);
        c.setTimeInMillis(now);
        int day = c.get(Calendar.DAY_OF_WEEK), at = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        boolean on = day != Calendar.SATURDAY && day != Calendar.SUNDAY && at >= 9 * 60 + 30 && at < 16 * 60 + 30;
        return on ? STEP : 60 * MINUTE;
    }

    /** Whether the session is today's in New York: at the weekend and before the market opens it's an earlier one. */
    static boolean today(long open, long now) {
        return start(open, Calendar.DAY_OF_MONTH) == start(now, Calendar.DAY_OF_MONTH);
    }

    /** Midnight in New York at the start of the day (DAY_OF_MONTH), week (WEEK_OF_YEAR, from Monday), month or year. */
    static long start(long at, int unit) {
        Calendar c = Calendar.getInstance(NEW_YORK);
        c.setTimeInMillis(at);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (unit == Calendar.WEEK_OF_YEAR) c.add(Calendar.DAY_OF_MONTH, -((c.get(Calendar.DAY_OF_WEEK) + 5) % 7));
        else if (unit == Calendar.MONTH) c.set(Calendar.DAY_OF_MONTH, 1);
        else if (unit == Calendar.YEAR) c.set(Calendar.DAY_OF_YEAR, 1);
        return c.getTimeInMillis();
    }

    /** The last close before `start`, NaN without one; a missing close is NaN and skipped. */
    static double closeBefore(long[] times, double[] closes, long start) {
        double found = Double.NaN;
        for (int i = 0; i < times.length && times[i] < start; i++) if (closes[i] > 0) found = closes[i];
        return found;
    }

    static void since(Day d, long[] times, double[] closes) {
        d.week = closeBefore(times, closes, start(d.open, Calendar.WEEK_OF_YEAR));
        d.month = closeBefore(times, closes, start(d.open, Calendar.MONTH));
        d.year = closeBefore(times, closes, start(d.open, Calendar.YEAR));
    }

    /**
     * The indexes that are on as one: the average of their percentages, on a scale where the close before is 100.
     * Null when there are none. One whose day is older than the other's is left out.
     */
    static Day market(Day[] days, boolean... on) {
        Day first = null;
        for (int s = 0; s < days.length; s++) if (on[s] && days[s] != null && (first == null || days[s].open > first.open)) first = days[s];
        if (first == null) return null;
        Day out = new Day();
        out.open = first.open;
        out.close = first.close;
        out.before = 100;
        out.times = first.times.clone();
        out.prices = new double[out.times.length];
        double[] changes = new double[4];
        int n = 0, end = out.times.length - 1;
        for (int s = 0; s < days.length; s++) {
            Day d = days[s];
            if (!on[s] || d == null || d.open != first.open) continue;
            n++;
            // The two may miss different steps, and end some seconds apart: each point takes the latest price by then.
            out.times[end] = Math.max(out.times[end], d.times[d.times.length - 1]);
            for (int i = 0, j = 0; i <= end; i++) {
                while (j + 1 < d.times.length && d.times[j + 1] <= out.times[i]) j++;
                out.prices[i] += d.moved(i == end ? d.times.length - 1 : j);
            }
            double[] its = d.changes();
            for (int i = 0; i < changes.length; i++) changes[i] += its[i];
        }
        for (int i = 0; i <= end; i++) out.prices[i] = 100 + out.prices[i] / n;
        out.week = out.last() / (1 + changes[1] / n / 100);
        out.month = out.last() / (1 + changes[2] / n / 100);
        out.year = out.last() / (1 + changes[3] / n / 100);
        return out;
    }

    /** The line, from Yahoo's 5-minute steps: each step's close at its end, the last one at the price of now. */
    static Day line(long open, long close, double before, double now, long nowAt, long[] times, double[] closes) {
        Day d = new Day();
        d.open = open;
        d.close = close;
        d.before = before;
        d.week = d.month = d.year = Double.NaN;
        d.times = new long[times.length];
        d.prices = new double[times.length];
        int n = 0;
        for (int i = 0; i < times.length; i++) {
            if (!(closes[i] > 0) || times[i] < open || times[i] > close) continue;
            d.times[n] = Math.min(times[i] + STEP, Math.min(close, Math.max(nowAt, times[i])));
            d.prices[n++] = closes[i];
        }
        if (n == 0 || !(before > 0) || close <= open) throw new IllegalArgumentException("no prices for the day");
        d.times = Arrays.copyOf(d.times, n);
        d.prices = Arrays.copyOf(d.prices, n);
        if (now > 0) d.prices[n - 1] = now;
        return d;
    }

    // MARK: - The S&P 500's best and worst company of the day

    /** The index's companies, kept up to date by the Datasets project; asked for once a week. */
    static final String COMPANIES = "https://raw.githubusercontent.com/datasets/s-and-p-500-companies/main/data/constituents.csv";
    /** Yahoo's most in one question. */
    static final int TOGETHER = 20;

    static final class Movers {
        long open;   // the session they are of, as Day's
        String best = "", worst = "";
        double up = Double.NaN, down = Double.NaN;   // since the close before (%)
        int seen;

        void add(String symbol, double change) {
            if (Double.isNaN(change) || Double.isInfinite(change)) return;
            seen++;
            if (!(change <= up)) {
                up = change;
                best = symbol;
            }
            if (!(change >= down)) {
                down = change;
                worst = symbol;
            }
        }
    }

    /** The CSV's symbols as Yahoo writes them (BRK.B is BRK-B). */
    static List<String> companies(String csv) {
        List<String> out = new ArrayList<>();
        for (String line : csv.split("\r?\n")) {
            String symbol = line.split(",", 2)[0].replace('.', '-');
            if (symbol.matches("[A-Z]{1,5}(-[A-Z])?")) out.add(symbol);
        }
        if (out.size() < 400) throw new IllegalArgumentException("not the S&P 500's companies");
        return out;
    }

    static String moversUrl(List<String> symbols) {
        return "https://query1.finance.yahoo.com/v8/finance/spark?symbols=" + String.join(",", symbols) + "&range=1d&interval=1d";
    }

    /** Adds one answer's companies: only those with a price from the session. */
    static void parseMovers(Movers m, String body) throws JSONException {
        JSONObject all = new JSONObject(body);
        for (Iterator<String> it = all.keys(); it.hasNext();) {
            String symbol = it.next();
            JSONObject o = all.optJSONObject(symbol);
            JSONArray times = o == null ? null : o.optJSONArray("timestamp"), closes = o == null ? null : o.optJSONArray("close");
            if (times == null || closes == null || times.length() == 0 || closes.length() == 0) continue;
            if (start(times.optLong(0) * 1000, Calendar.DAY_OF_MONTH) != start(m.open, Calendar.DAY_OF_MONTH)) continue;
            double now = closes.optDouble(closes.length() - 1);
            if (now > 0) m.add(symbol, since(o.optDouble("chartPreviousClose"), now));
        }
    }

    /** Every 15 minutes while the session is on; once it's over and they were asked for after its end, not again. */
    static boolean moversDue(Day day, long at, long now) {
        if (day == null || now < at) return day != null;
        return at < day.close + 20 * MINUTE && now - at > 15 * MINUTE;
    }

    /** A company's logo, a square of 100 px. */
    static String logoUrl(String symbol) { return "https://assets.parqet.com/logos/symbol/" + symbol + "?format=png&size=100"; }

    static Day parseDay(String body) throws JSONException {
        JSONObject r = result(body), meta = r.getJSONObject("meta");
        JSONObject hours = meta.getJSONArray("tradingPeriods").getJSONArray(0).getJSONObject(0);
        return line(hours.getLong("start") * 1000, hours.getLong("end") * 1000, meta.getDouble("chartPreviousClose"),
                meta.optDouble("regularMarketPrice"), meta.getLong("regularMarketTime") * 1000, times(r), closes(r));
    }

    static void parseCloses(Day d, String body) throws JSONException {
        JSONObject r = result(body);
        since(d, times(r), closes(r));
    }

    private static JSONObject result(String body) throws JSONException {
        return new JSONObject(body).getJSONObject("chart").getJSONArray("result").getJSONObject(0);
    }

    private static long[] times(JSONObject r) throws JSONException {
        JSONArray a = r.getJSONArray("timestamp");
        long[] out = new long[a.length()];
        for (int i = 0; i < out.length; i++) out[i] = a.getLong(i) * 1000;
        return out;
    }

    private static double[] closes(JSONObject r) throws JSONException {
        return doubles(r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close"),
                r.getJSONArray("timestamp").length());
    }

    /** NaN for a null (a step without a price). */
    private static double[] doubles(JSONArray a, int n) {
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = a.optDouble(i);
        return out;
    }

    /** What's kept for the next start: far less than Yahoo's answers. */
    static String save(Day[] days) throws JSONException {
        JSONArray all = new JSONArray();
        for (Day d : days) {
            JSONArray times = new JSONArray(), prices = new JSONArray();
            for (int i = 0; i < d.times.length; i++) {
                times.put(d.times[i]);
                prices.put(d.prices[i]);
            }
            JSONObject o = new JSONObject().put("open", d.open).put("close", d.close).put("before", d.before)
                    .put("times", times).put("prices", prices);
            if (!Double.isNaN(d.week)) o.put("week", d.week);   // JSON has no NaN
            if (!Double.isNaN(d.month)) o.put("month", d.month);
            if (!Double.isNaN(d.year)) o.put("year", d.year);
            all.put(o);
        }
        return all.toString();
    }

    static Day[] restore(String saved) throws JSONException {
        JSONArray all = new JSONArray(saved);
        Day[] out = new Day[SYMBOLS.length];
        for (int s = 0; s < out.length; s++) {
            JSONObject o = all.getJSONObject(s);
            Day d = out[s] = new Day();
            d.open = o.getLong("open");
            d.close = o.getLong("close");
            d.before = o.getDouble("before");
            d.week = o.optDouble("week");
            d.month = o.optDouble("month");
            d.year = o.optDouble("year");
            JSONArray times = o.getJSONArray("times");
            d.times = new long[times.length()];
            for (int i = 0; i < d.times.length; i++) d.times[i] = times.getLong(i);
            d.prices = doubles(o.getJSONArray("prices"), d.times.length);
        }
        return out;
    }
}
