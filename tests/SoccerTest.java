package io.freemytv;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Today's soccer: the Pacific day and times, the order, and what each match says. */
public final class SoccerTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    private static Soccer.Match match(String home, String utc, String status, int h, int a) {
        Soccer.Match m = new Soccer.Match();
        m.id = home;
        m.home = home;
        m.at = Instant.parse(utc).toEpochMilli();
        m.status = status;
        m.homeGoals = h;
        m.awayGoals = a;
        return m;
    }

    public static void main(String[] args) {
        Soccer.Match early = match("Fulham", "2026-12-26T15:00:00Z", "FT", 0, 4), late = match("Newcastle United", "2026-12-26T20:00:00Z", "NS", -1, -1),
                same = match("Everton", "2026-12-26T15:00:00Z", "2H", 0, 2);
        List<Soccer.Match> s = Soccer.sorted(Arrays.asList(late, early, same));
        check(s.get(0) == same && s.get(1) == early && s.get(2) == late, "by kick-off, then by name");
        check(Soccer.day(Instant.parse("2026-12-27T07:59:00Z").toEpochMilli()).equals("2026-12-26")
                && Soccer.day(Instant.parse("2026-12-27T08:00:00Z").toEpochMilli()).equals("2026-12-27"), "the day turns at midnight, Pacific time");
        check(Soccer.day(Instant.parse("2027-07-01T06:59:00Z").toEpochMilli()).equals("2027-06-30"), "and in summer time");
        long now = Instant.parse("2026-12-26T16:00:00Z").toEpochMilli();
        check(Soccer.middle(late, false, Locale.US).replace('\u202f', ' ').equals("12:00 PM") && Soccer.middle(late, true, Locale.US).equals("12:00")
                && Soccer.status(late, now, Locale.US).isEmpty(), "a kick-off in Pacific time");
        check(Soccer.status(early, now, Locale.US).equals("FT") && Soccer.middle(early, false, Locale.US).equals("0 – 4"), "a result");
        check(Soccer.status(same, now, Locale.US).equals("2H") && Soccer.middle(same, false, Locale.US).equals("0 – 2"), "a match that is on");
        long before = Instant.parse("2026-12-23T16:00:00Z").toEpochMilli(), long_ = Instant.parse("2026-12-10T16:00:00Z").toEpochMilli();
        check(Soccer.status(late, before, Locale.US).equals("Sat") && Soccer.status(late, long_, Locale.US).equals("Dec 26"), "the next match's day");
        Soccer.Match theirs = match("Leeds United", "2026-12-24T20:00:00Z", "NS", -1, -1);
        early.homeId = late.awayId = "133604";
        check(Soccer.after("2026-12-23", Arrays.asList(late, theirs, early)) == early, "the next match of a team followed");
        check(Soccer.after("2026-12-26", Arrays.asList(late, theirs, early)) == null, "today's isn't the next one");
        check(Soccer.following(s, now).equals(Arrays.asList(same)), "only a match that is on is asked about");
        check(Soccer.following(s, now + 7 * 3_600_000L).contains(same), "still asked about hours later: the TV may have missed its end");
        Soccer.Match off = match("Lens", "2026-12-26T15:00:00Z", "PST", -1, -1);
        check(Soccer.following(Arrays.asList(off), now).isEmpty() && Soccer.status(off, now, Locale.US).equals("PST") && Soccer.middle(off, false, Locale.US).equals("–"), "a postponed match");
        check(Soccer.shortName("Manchester United").equals("Man United") && Soccer.shortName("Newcastle United").equals("Newcastle")
                && Soccer.shortName("Real Madrid").equals("Real Madrid") && Soccer.shortName("Bayern Munich").equals("Bayern"), "short names");
        check(Soccer.number("6") == 6 && Soccer.number("") == 0, "a round's number");
        System.out.println("SoccerTest: " + assertions + " assertions");
    }
}
