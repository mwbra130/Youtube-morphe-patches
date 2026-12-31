/*
 * Copyright 2026 Morphe.
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */
package app.morphe.extension.music.patches;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import app.morphe.extension.music.shared.SongDetailsRequest;
import app.morphe.extension.music.shared.WebRequests;
import app.morphe.extension.shared.Utils;

/** Metadata keyed strictly by the playing video. Never borrow badges from the next suggestion. */
final class PlayerDetails {
    private static final String API = "https://music.youtube.com/youtubei/v1/";
    private static final Map<String, PlayerDetails> cache = Utils.createSizeRestrictedMap(32);
    record Suggestion(String id, String title, String artist) {}
    final List<Suggestion> related = new ArrayList<>();
    boolean explicit;
    String artist = "", channel = "", album = "", bio = "", credits = "";

    static boolean videoId(String id) {
        return id != null && id.matches("[a-zA-Z0-9_-]{11}");
    }

    static PlayerDetails cached(String id) {
        synchronized (cache) { return cache.get(id); }
    }

    static void load(String id, BooleanSupplier current) {
        if (!videoId(id)) return;
        SongDetailsRequest.fetch(id, ignored -> {});
        if (cached(id) != null) return;
        Utils.runOnBackgroundThread(() -> {
            if (!current.getAsBoolean()) return;
            PlayerDetails data = new PlayerDetails();
            boolean received = false;
            try {
                JSONObject next = WebRequests.requestWebRemix(API + "next?prettyPrint=false",
                        new JSONObject().put("videoId", id).put("playlistId", "RDAMVM" + id));
                data.readQueue(next, id);
                received = true;
            } catch (Exception ignored) {
                // Offline or unavailable radio. Still allow the independent player lookup.
            }
            if (!current.getAsBoolean()) return;
            try {
                JSONObject result = WebRequests.requestWebRemix(API + "player?prettyPrint=false&fields=videoDetails",
                        new JSONObject().put("videoId", id));
                JSONObject info = result.optJSONObject("videoDetails");
                if (info != null && id.equals(info.optString("videoId"))) {
                    if (data.artist.isEmpty()) data.artist = info.optString("author");
                    if (data.channel.isEmpty()) data.channel = info.optString("channelId");
                    data.credits = credits(info.optString("shortDescription"));
                    received = true;
                }
            } catch (Exception ignored) {
                // Optional credits.
            }
            if (!received) return;
            if (current.getAsBoolean() && data.channel.matches("UC[\\w-]{22}")) {
                try {
                    JSONObject result = WebRequests.requestWebRemix(API + "browse?prettyPrint=false&fields=header",
                            new JSONObject().put("browseId", data.channel));
                    List<JSONObject> headers = new ArrayList<>();
                    WebRequests.collectRenderers(result, "musicImmersiveHeaderRenderer", headers);
                    if (!headers.isEmpty()) data.bio = text(headers.get(0).optJSONObject("description"));
                } catch (Exception ignored) {
                    // Some channels have no artist page.
                }
            }
            synchronized (cache) { cache.put(id, data); }
        });
    }

    static String credits(String description) {
        StringBuilder lines = new StringBuilder();
        for (String line : description.split("\\r?\\n")) {
            if (line.matches("(?i)^(composer|producer|writer|lyricist|songwriter|arranger|vocals|composer lyricist): .+")) {
                if (lines.length() > 0) lines.append('\n');
                lines.append(line);
                if (lines.length() > 450) break;
            }
        }
        return lines.toString();
    }

    private static String text(JSONObject node) {
        if (node == null) return "";
        JSONArray runs = node.optJSONArray("runs");
        if (runs == null) return node.optString("simpleText");
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < runs.length(); i++) {
            JSONObject run = runs.optJSONObject(i);
            if (run != null) value.append(run.optString("text"));
        }
        return value.toString().trim();
    }

    void readQueue(JSONObject next, String id) {
        List<JSONObject> rows = new ArrayList<>();
        WebRequests.collectRenderers(next, "playlistPanelVideoRenderer", rows);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (JSONObject row : rows) {
            String key = row.optString("videoId");
            if (!videoId(key) || !seen.add(key)) continue;
            if (!id.equals(key)) {
                String title = text(row.optJSONObject("title"));
                if (related.size() < 4 && !title.isEmpty())
                    related.add(new Suggestion(key, title, text(row.optJSONObject("shortBylineText"))));
                continue;
            }
            artist = text(row.optJSONObject("shortBylineText"));
            List<JSONObject> icons = new ArrayList<>();
            WebRequests.collectRenderers(row.optJSONArray("badges"), "icon", icons);
            for (JSONObject icon : icons) {
                if ("MUSIC_EXPLICIT_BADGE".equals(icon.optString("iconType"))) explicit = true;
            }
            JSONObject byline = row.optJSONObject("longBylineText");
            JSONArray runs = byline == null ? null : byline.optJSONArray("runs");
            if (runs == null) continue;
            for (int i = 0; i < runs.length(); i++) {
                JSONObject run = runs.optJSONObject(i);
                JSONObject nav = run == null ? null : run.optJSONObject("navigationEndpoint");
                JSONObject browse = nav == null ? null : nav.optJSONObject("browseEndpoint");
                if (browse == null) continue;
                String target = browse.optString("browseId");
                if (target.startsWith("MPRE")) album = run.optString("text");
                if (target.startsWith("UC") && channel.isEmpty()) channel = target;
            }
        }
    }
}
