package io.freemytv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Today's soccer, for the card under the stock chart: the matches of TEAMS in any competition, and every match of CUPS.
 * From TheSportsDB with its public free key (30 requests a minute, no live scores): the day's list is built once and
 * looked over every few hours, then only matches that have kicked off are asked about, until they end.
 */
final class Soccer {
    /** The day and the times are US Pacific, whatever zone the TV is set to. */
    static final TimeZone ZONE = TimeZone.getTimeZone("America/Los_Angeles");
    /** Real Madrid, Barcelona, Paris Saint-Germain, Bayern, Atlético, Arsenal, City, United, Morocco. */
    private static final int[] TEAMS = {133738, 133739, 133714, 133664, 133729, 133604, 133613, 133612, 136139};
    /** The Champions League, the Africa Cup of Nations and the European Championship. */
    private static final int[] CUPS = {4480, 4496, 4502};
    /** The clubs' leagues: England, Spain, Germany, France. Their rounds tell of away results; a team's own list doesn't. */
    private static final int[] LEAGUES = {4328, 4335, 4331, 4334};
    private static final String API = "https://www.thesportsdb.com/api/v1/json/123/";
    private static final long BUILD_EVERY = 6 * 60 * 60_000L, SCORES_EVERY = 5 * 60_000L, RETRY = 10 * 60_000L, APART = 6000;
    /** Sent away for asking too often (HTTP 429): it says to stay away for two minutes. */
    private static final long REFUSED = 130_000L;

    static final class Match {
        String id = "", home = "", away = "", homeId = "", awayId = "", homeBadge = "", awayBadge = "", status = "";
        String league = "", round = "", season = "";
        long at;
        int homeGoals = -1, awayGoals = -1;

        boolean scored() { return homeGoals >= 0 && awayGoals >= 0; }

        boolean over() {
            return status.equals("FT") || status.equals("AET") || status.equals("PEN") || status.equals("Match Finished");
        }

        boolean off() { return status.equals("PST") || status.equals("CANC") || status.equals("ABD"); }
    }

    private final SharedPreferences cache;
    private final File badgeDir;
    private final Runnable changed;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** Today's matches, by kick-off. Replaced whole, never changed. */
    private volatile List<Match> list = new ArrayList<>();
    private volatile String listDay = "";
    /** The first match after today's, for a day without any; null when none is known. */
    private volatile Match next;
    private volatile long builtAt, scoresAt, waitUntil;
    /** The answers of a build that was cut short, by query: the next try goes on from there (io thread). */
    private final Map<String, List<Match>> answers = new HashMap<>();
    private String answersDay = "";
    private volatile boolean busy;
    private final Map<String, Bitmap> badges = new ConcurrentHashMap<>();
    private long asked;   // the last request (io thread)

    Soccer(Context c, Runnable changed) {
        this.changed = changed;
        cache = c.getSharedPreferences("soccer", Context.MODE_PRIVATE);
        badgeDir = new File(c.getCacheDir(), "badges");
        try {
            listDay = cache.getString("day", "");
            List<Match> saved = new ArrayList<>();
            JSONArray a = new JSONArray(cache.getString("events", "[]"));
            for (int i = 0; i < a.length(); i++) saved.add(match(a.getJSONObject(i)));
            list = sorted(saved);
            builtAt = cache.getLong("builtAt", 0);
            String after = cache.getString("next", null);
            if (after != null) next = match(new JSONObject(after));
        } catch (Exception e) {
            listDay = "";
        }
    }

    /** Today's matches; none once the day is over (Pacific time). */
    List<Match> today() {
        return listDay.equals(day(System.currentTimeMillis())) ? list : java.util.Collections.emptyList();
    }

    /** What the card shows: today's matches, or on a day without any the next one. */
    List<Match> shown() {
        List<Match> all = today();
        Match m = next;
        return all.isEmpty() && m != null && m.at > System.currentTimeMillis() ? java.util.Collections.singletonList(m) : all;
    }

    Bitmap badge(String url) { return badges.get(url); }

    /** Called every minute while the big clock is on screen. */
    void refresh() {
        long now = System.currentTimeMillis();
        if (busy || (now < waitUntil && waitUntil - now <= RETRY)) return;
        String day = day(now);
        boolean build = !day.equals(listDay) || now - builtAt > BUILD_EVERY || now < builtAt;
        boolean scores = !build && (now - scoresAt > SCORES_EVERY || now < scoresAt) && !following(list, now).isEmpty();
        boolean pictures = false;
        for (Match m : shown()) pictures |= !badges.containsKey(m.homeBadge) || !badges.containsKey(m.awayBadge);
        if (!build && !scores && !pictures) return;
        busy = true;
        io.execute(() -> {
            try {
                loadBadges();   // what the cache already has shows first
                if (build) build(day);
                else if (scores) askScores();
                waitUntil = 0;
            } catch (Exception e) {
                waitUntil = System.currentTimeMillis() + ("HTTP 429".equals(e.getMessage()) ? REFUSED : RETRY);
                AppLog.w("soccer: " + e.getMessage());
            } finally {
                loadBadges();
                busy = false;
            }
        });
    }

    /** The day's list. What an earlier look found stays: a team's next match is another one as soon as today's starts. */
    private void build(String day) throws Exception {
        Map<String, Match> found = new LinkedHashMap<>();
        if (!day.equals(answersDay)) answers.clear();
        answersDay = day;
        if (!day.equals(listDay)) builtAt = 0;
        try {
            find(day, found);
            List<Match> learned = new ArrayList<>();
            for (List<Match> answer : answers.values()) learned.addAll(answer);
            next = after(day, learned);
            answers.clear();
            builtAt = scoresAt = System.currentTimeMillis();
        } finally {
            show(day, found.values());   // cut short, what it has so far
        }
    }

    private void find(String day, Map<String, Match> found) throws Exception {
        if (day.equals(listDay)) for (Match m : list) found.put(m.id, m);
        Map<String, Match> next = new HashMap<>();   // by league: a match of the round to come
        Set<String> teams = new LinkedHashSet<>();
        for (int team : TEAMS) {
            teams.add(String.valueOf(team));
            for (Match m : learn("eventsnext.php?id=" + team)) {
                if (day.equals(day(m.at))) found.put(m.id, m);
                Match other = next.get(m.league);
                if (other == null || m.at < other.at) next.put(m.league, m);
            }
        }
        for (int league : LEAGUES) {
            Match m = next.get(String.valueOf(league));
            int round = m == null ? 0 : number(m.round);
            // The round to come may have begun; if not, today's was the one before.
            for (int r = Math.max(1, round - 1); round > 0 && r <= round; r++) {
                for (Match e : learn(roundQuery(m.league, String.valueOf(r), m.season))) {
                    if (day.equals(day(e.at)) && (teams.contains(e.homeId) || teams.contains(e.awayId))) found.put(e.id, e);
                }
            }
        }
        for (int cup : CUPS) {
            // The free key's list of a day stops at three matches: the round they're in has them all.
            Set<String> rounds = new LinkedHashSet<>();
            for (Match m : learn("eventsday.php?d=" + day + "&l=" + cup)) {
                if (day.equals(day(m.at))) found.put(m.id, m);
                if (number(m.round) > 0) rounds.add(roundQuery(m.league, m.round, m.season));
            }
            for (String query : rounds) for (Match m : learn(query)) if (day.equals(day(m.at))) found.put(m.id, m);
        }
    }

    /** ask() within a build: each question once, however many tries the build takes. */
    private List<Match> learn(String query) throws Exception {
        List<Match> known = answers.get(query);
        if (known == null) answers.put(query, known = ask(query));
        return known;
    }

    private void askScores() throws Exception {
        scoresAt = System.currentTimeMillis();
        Map<String, Match> now = new LinkedHashMap<>();
        for (Match m : list) now.put(m.id, m);
        Map<String, Integer> together = new LinkedHashMap<>();
        List<Match> open = following(list, scoresAt);
        for (Match m : open) together.merge(roundQuery(m.league, m.round, m.season), 1, Integer::sum);
        Set<String> queries = new LinkedHashSet<>();   // a round at once where several are on, else the match alone
        for (Match m : open) {
            String round = roundQuery(m.league, m.round, m.season);
            queries.add(together.get(round) > 1 && number(m.round) > 0 ? round : "lookupevent.php?id=" + m.id);
        }
        for (String query : queries) for (Match m : ask(query)) if (now.containsKey(m.id)) now.put(m.id, m);
        show(listDay, now.values());
    }

    private void show(String day, Collection<Match> matches) throws Exception {
        list = sorted(matches);
        listDay = day;
        JSONArray a = new JSONArray();
        for (Match m : list) a.put(json(m));
        cache.edit().putString("day", day).putString("events", a.toString()).putLong("builtAt", builtAt)
                .putString("next", next == null ? null : json(next).toString()).apply();
        changed.run();
    }

    // MARK: - Rules (SoccerTest)

    /** The day in Pacific time, as the service writes days. */
    static String day(long at) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        f.setTimeZone(ZONE);
        return f.format(new Date(at));
    }

    /** By kick-off, then by the home team's name. */
    static List<Match> sorted(Collection<Match> matches) {
        List<Match> out = new ArrayList<>(matches);
        out.sort((a, b) -> a.at != b.at ? Long.compare(a.at, b.at) : a.home.compareTo(b.home));
        return out;
    }

    /** The first match after that day of the teams followed, or in a cup. */
    static Match after(String day, Collection<Match> all) {
        Match first = null;
        for (Match m : all) {
            if (m.off() || day(m.at).compareTo(day) <= 0 || (first != null && m.at >= first.at)) continue;
            boolean ours = false;
            for (int team : TEAMS) ours |= m.homeId.equals(String.valueOf(team)) || m.awayId.equals(String.valueOf(team));
            for (int cup : CUPS) ours |= m.league.equals(String.valueOf(cup));
            if (ours) first = m;
        }
        return first;
    }

    /** The matches that have kicked off and have no end yet, however long ago: the TV may have been off or in an app when they ended. */
    static List<Match> following(List<Match> all, long now) {
        List<Match> out = new ArrayList<>();
        for (Match m : all) if (now >= m.at && !m.over() && !m.off()) out.add(m);
        return out;
    }

    /** Has a score to show: it's on or over. */
    static boolean begun(Match m) { return m.scored() && !m.status.isEmpty() && !m.status.equals("NS"); }

    /** The small cell at the left: "FT" once it's over, how far it has got ("HT"), or the day of a match that isn't today's. */
    static String status(Match m, long now, Locale locale) {
        if (m.over()) return m.status.equals("Match Finished") ? "FT" : m.status;
        if (m.off() || begun(m)) return m.status;
        if (day(m.at).equals(day(now))) return "";
        // Six days ahead at most, a weekday says which.
        return format(m.at < now + 6 * 24 * 60 * 60_000L ? "EEE" : locale.getLanguage().equals("en") ? "MMM d" : "d MMM", m.at, locale);
    }

    /** Between the teams: the score, or the kick-off in Pacific time. */
    static String middle(Match m, boolean h24, Locale locale) {
        if (begun(m)) return m.homeGoals + " – " + m.awayGoals;
        return m.off() ? "–" : format(h24 ? "HH:mm" : "h:mm a", m.at, locale);
    }

    private static String format(String pattern, long at, Locale locale) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, locale);
        f.setTimeZone(ZONE);
        return f.format(new Date(at));
    }

    /** Names as short as TV scoreboards write them. */
    static String shortName(String name) {
        switch (name) {
            case "Manchester United": return "Man United";
            case "Manchester City": return "Man City";
            case "Paris Saint-Germain": return "PSG";
            case "Atlético Madrid": return "Atlético";
            case "Bayern Munich": return "Bayern";
            case "Wolverhampton Wanderers": return "Wolves";
            case "Brighton and Hove Albion": return "Brighton";
            case "Nottingham Forest": return "Forest";
            case "Tottenham Hotspur": return "Tottenham";
            case "Borussia Mönchengladbach": return "Gladbach";
            case "Borussia Dortmund": return "Dortmund";
            case "Bayer Leverkusen": return "Leverkusen";
            case "Eintracht Frankfurt": return "Frankfurt";
            default:
                for (String end : new String[] {" United", " City", " Town", " Hotspur"}) {
                    if (name.endsWith(end)) return name.substring(0, name.length() - end.length());
                }
                return name;
        }
    }

    static int number(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String roundQuery(String league, String round, String season) {
        return "eventsround.php?id=" + league + "&r=" + round + "&s=" + season;
    }

    // MARK: - The service

    private List<Match> ask(String query) throws Exception {
        long wait = asked + APART - System.currentTimeMillis();
        if (wait > 0) Thread.sleep(Math.min(wait, APART));
        asked = System.currentTimeMillis();
        JSONArray events = new JSONObject(new String(get(API + query, 1 << 20), java.nio.charset.StandardCharsets.UTF_8)).optJSONArray("events");
        List<Match> out = new ArrayList<>();
        for (int i = 0; events != null && i < events.length(); i++) {
            Match m = match(events.getJSONObject(i));
            if (m.at > 0 && !m.id.isEmpty()) out.add(m);
        }
        return out;
    }

    private static Match match(JSONObject o) {
        Match m = new Match();
        m.id = text(o, "idEvent");
        m.home = text(o, "strHomeTeam");
        m.away = text(o, "strAwayTeam");
        m.homeId = text(o, "idHomeTeam");
        m.awayId = text(o, "idAwayTeam");
        m.homeBadge = text(o, "strHomeTeamBadge");
        m.awayBadge = text(o, "strAwayTeamBadge");
        m.status = text(o, "strStatus");
        if (text(o, "strPostponed").equals("yes")) m.status = "PST";
        m.league = text(o, "idLeague");
        m.round = text(o, "intRound");
        m.season = text(o, "strSeason");
        String home = text(o, "intHomeScore"), away = text(o, "intAwayScore");
        if (!home.isEmpty() && !away.isEmpty()) {
            m.homeGoals = number(home);
            m.awayGoals = number(away);
        }
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            m.at = f.parse(text(o, "strTimestamp")).getTime();
        } catch (java.text.ParseException e) {
            m.at = 0;   // no time set yet
        }
        return m;
    }

    private static JSONObject json(Match m) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        JSONObject o = new JSONObject().put("idEvent", m.id).put("strHomeTeam", m.home).put("strAwayTeam", m.away)
                .put("idHomeTeam", m.homeId).put("idAwayTeam", m.awayId).put("strHomeTeamBadge", m.homeBadge)
                .put("strAwayTeamBadge", m.awayBadge).put("strStatus", m.status).put("idLeague", m.league)
                .put("intRound", m.round).put("strSeason", m.season).put("strTimestamp", f.format(new Date(m.at)));
        if (m.scored()) o.put("intHomeScore", m.homeGoals).put("intAwayScore", m.awayGoals);
        return o;
    }

    private static String text(JSONObject o, String key) { return o.isNull(key) ? "" : o.optString(key, ""); }

    /** Today's badges, 100 px a side: from the cache, else from the service's own picture host. */
    private void loadBadges() {
        Set<String> wanted = new LinkedHashSet<>();
        for (Match m : shown()) {
            wanted.add(m.homeBadge);
            wanted.add(m.awayBadge);
        }
        badges.keySet().retainAll(wanted);
        boolean any = false;
        for (String url : wanted) {
            if (badges.containsKey(url) || !url.matches("https://[a-z0-9]+\\.thesportsdb\\.com/images/media/team/badge/[A-Za-z0-9]+\\.png")) continue;
            File file = new File(badgeDir, url.substring(url.lastIndexOf('/') + 1));
            try {
                byte[] png;
                if (file.length() > 0) {
                    png = Files.readAllBytes(file.toPath());
                } else {
                    png = get(url + "/tiny", 1 << 18);
                    if (badgeDir.isDirectory() || badgeDir.mkdirs()) try (FileOutputStream out = new FileOutputStream(file)) { out.write(png); }
                }
                Bitmap b = BitmapFactory.decodeByteArray(png, 0, png.length);
                if (b == null) {
                    file.delete();
                    continue;
                }
                badges.put(url, b);
                any = true;
            } catch (IOException e) {
                AppLog.w("soccer badge: " + e.getMessage());   // the name shows alone; asked again in a minute
            }
        }
        if (any) changed.run();
    }

    private static byte[] get(String url, int most) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "FreeMyTV/2 (Android TV)");
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                    if (out.size() > most) throw new IOException("too long an answer");
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
