package com.tyzb.player;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class Models {
    private Models() {}

    static final class Line {
        long id;
        String name = "";
        String url = "";
        String roomId = "";
        String categoryLabel = "";
        int category;
        long heat;

        String displayName() {
            if (categoryLabel.isEmpty() || name.startsWith(categoryLabel)) {
                return name;
            }
            return categoryLabel + " · " + name;
        }
    }

    static final class MatchGroup {
        long matchId;
        String league = "";
        String home = "";
        String away = "";
        int homeScore;
        int awayScore;
        String status = "";
        String period = "";
        String startText = "";
        long startEpoch;
        long heat;
        String homeLogo = "";
        String awayLogo = "";
        final List<Line> lines = new ArrayList<>();
        int lineCount;
        boolean channel;

        boolean isLive() {
            return "live".equals(status);
        }

        String title() {
            if (channel) {
                return home;
            }
            return league + "  " + home + " vs " + away;
        }
    }

    static List<MatchGroup> parseM3u(String text) {
        List<MatchGroup> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String name = null;
        String group = "";
        String logo = "";
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF")) {
                int comma = line.lastIndexOf(',');
                name = comma >= 0 ? line.substring(comma + 1).trim() : "";
                group = attr(line, "group-title");
                logo = attr(line, "tvg-logo");
            } else if (line.startsWith("#EXTGRP:")) {
                group = line.substring(8).trim();
            } else if (!line.startsWith("#") && name != null
                    && (line.startsWith("http://") || line.startsWith("https://"))) {
                if (!name.isEmpty() && seen.add(line)) {
                    MatchGroup g = new MatchGroup();
                    g.channel = true;
                    g.league = group.isEmpty() ? "电视" : group;
                    g.home = name;
                    g.status = "live";
                    g.startText = "";
                    g.homeLogo = logo;
                    Line l = new Line();
                    l.name = "直播源";
                    l.url = line;
                    g.lines.add(l);
                    out.add(g);
                }
                name = null;
            }
        }
        return out;
    }

    private static String attr(String line, String key) {
        String needle = key + "=\"";
        int start = line.indexOf(needle);
        if (start < 0) return "";
        start += needle.length();
        int end = line.indexOf('"', start);
        return end > start ? line.substring(start, end) : "";
    }

    static final class Recording {
        long matchId;
        String league = "";
        String home = "";
        String away = "";
        int homeScore;
        int awayScore;
        String startTime = "";
        int count;
        String cover = "";

        String title() {
            return league + "  " + home + " vs " + away;
        }
    }

    static final class Home {
        final List<MatchGroup> groups = new ArrayList<>();
        boolean cached;
        boolean stale;
    }

    static final class Replays {
        String league = "";
        String home = "";
        String away = "";
        int homeScore;
        int awayScore;
        final List<Line> lines = new ArrayList<>();

        String title() {
            return league + "  " + home + " vs " + away;
        }
    }

    static JSONObject unwrap(String raw) throws JSONException {
        JSONObject root = new JSONObject(raw);
        if (!root.optBoolean("ok", false)) {
            throw new JSONException(root.optString("error", "请求失败"));
        }
        return root;
    }

    static Home parseHome(String raw) throws JSONException {
        JSONObject root = unwrap(raw);
        JSONObject data = root.optJSONObject("data");
        Home home = new Home();
        home.cached = root.optBoolean("cached", false);
        home.stale = root.optBoolean("stale", false);
        if (data == null) {
            return home;
        }
        JSONArray groups = data.optJSONArray("groups");
        if (groups == null) {
            return home;
        }
        for (int i = 0; i < groups.length(); i++) {
            JSONObject o = groups.optJSONObject(i);
            if (o == null) continue;
            MatchGroup g = new MatchGroup();
            g.matchId = o.optLong("match_id");
            g.league = o.optString("league");
            g.home = o.optString("home");
            g.away = o.optString("away");
            g.homeScore = o.optInt("home_score");
            g.awayScore = o.optInt("away_score");
            g.status = o.optString("status");
            g.period = o.optString("period");
            g.startText = o.optString("start_text");
            g.startEpoch = o.optLong("start_epoch");
            g.heat = o.optLong("heat");
            g.homeLogo = o.optString("home_logo");
            g.awayLogo = o.optString("away_logo");
            g.lineCount = o.optInt("line_count");
            parseLines(o.optJSONArray("lines"), g.lines);
            // 未开赛场次通常还没有线路，但必须保留在列表中展示开赛时间。
            home.groups.add(g);
        }
        return home;
    }

    static List<Recording> parseRecordings(String raw) throws JSONException {
        JSONObject root = unwrap(raw);
        JSONObject data = root.optJSONObject("data");
        List<Recording> out = new ArrayList<>();
        if (data == null) {
            return out;
        }
        JSONArray items = data.optJSONArray("items");
        if (items == null) {
            return out;
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            Recording r = new Recording();
            r.matchId = o.optLong("match_id");
            r.league = o.optString("league_name");
            r.home = o.optString("home_team");
            r.away = o.optString("away_team");
            r.homeScore = o.optInt("home_score");
            r.awayScore = o.optInt("away_score");
            r.startTime = o.optString("start_time");
            r.count = o.optInt("recording_count");
            r.cover = o.optString("cover_image");
            if (!r.home.isEmpty() && !r.away.isEmpty()) {
                out.add(r);
            }
        }
        return out;
    }

    static Replays parseReplays(String raw) throws JSONException {
        JSONObject root = unwrap(raw);
        JSONObject data = root.optJSONObject("data");
        Replays replays = new Replays();
        if (data == null) {
            return replays;
        }
        replays.league = data.optString("league");
        replays.home = data.optString("home");
        replays.away = data.optString("away");
        replays.homeScore = data.optInt("home_score");
        replays.awayScore = data.optInt("away_score");
        parseLines(data.optJSONArray("lines"), replays.lines);
        return replays;
    }

    private static void parseLines(JSONArray lines, List<Line> out) {
        if (lines == null) {
            return;
        }
        for (int i = 0; i < lines.length(); i++) {
            JSONObject o = lines.optJSONObject(i);
            if (o == null) continue;
            String url = o.optString("url");
            if (url.isEmpty()) continue;
            Line line = new Line();
            line.id = o.optLong("id");
            line.name = o.optString("name");
            line.url = url;
            line.roomId = o.optString("room_id");
            line.categoryLabel = o.optString("category_label");
            line.category = o.optInt("category");
            line.heat = o.optLong("heat");
            out.add(line);
        }
    }
}
