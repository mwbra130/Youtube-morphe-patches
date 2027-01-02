package app.morphe.extension.shared.discordrpc;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.shared.Logger;

/**
 * Excluded author IDs for Discord Rich Presence.
 * Each entry can be a channel ID, a handle, or a link to the artist/channel page.
 */
final class ExcludedAuthors {

    private static final Pattern CHANNEL_ID = Pattern.compile("UC[0-9A-Za-z_-]{22}");
    private static final Pattern HANDLE = Pattern.compile("@[0-9A-Za-z._-]+");
    private static final ConcurrentHashMap<String, String> AUTHOR_ID_BY_VIDEO = new ConcurrentHashMap<>();

    private ExcludedAuthors() {
    }

    // Catalog tracks are uploaded by the artist Topic channel, so @yeat and
    // @Yeat-Topic must match each other.
    static String normalizeHandle(String handle) {
        String normalized = handle.toLowerCase(Locale.ROOT);
        if (normalized.endsWith("-topic")) {
            normalized = normalized.substring(0, normalized.length() - "-topic".length());
        }
        return normalized;
    }

    static Set<String> parseIds(String setting) {
        Set<String> ids = new HashSet<>();
        for (String line : setting.split("\\R")) {
            String entry = line.strip();
            if (entry.isEmpty()) continue;
            Matcher id = CHANNEL_ID.matcher(entry);
            if (id.find()) {
                ids.add(id.group());
                continue;
            }
            Matcher handle = HANDLE.matcher(entry);
            if (handle.find()) {
                ids.add(normalizeHandle(handle.group()));
            }
        }
        return ids;
    }

    /**
     * @return The author channel ID or handle for a video, from the public oEmbed endpoint.
     * Null if it cannot be found. Cached per video.
     */
    @Nullable
    static String authorIdForVideo(String videoId) {
        String cached = AUTHOR_ID_BY_VIDEO.get(videoId);
        if (cached != null) return cached.isEmpty() ? null : cached;

        String authorId = null;
        try {
            URL url = new URL("https://www.youtube.com/oembed?format=json&url="
                    + "https://www.youtube.com/watch?v=" + videoId);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) body.append(line);
            }
            String authorUrl = new JSONObject(body.toString()).optString("author_url");
            Matcher id = CHANNEL_ID.matcher(authorUrl);
            if (id.find()) {
                authorId = id.group();
            } else {
                Matcher handle = HANDLE.matcher(authorUrl);
                if (handle.find()) authorId = normalizeHandle(handle.group());
            }
        } catch (Exception ex) {
            Logger.printDebug(() -> "Could not look up author ID for " + videoId, ex);
        }
        AUTHOR_ID_BY_VIDEO.put(videoId, authorId == null ? "" : authorId);
        return authorId;
    }
}
