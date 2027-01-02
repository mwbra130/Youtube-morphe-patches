package app.morphe.extension.shared.discordrpc;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.requests.Requester;

/**
 * Resolves the exact album page of a track. The watch-next response carries the
 * album browse id (MPREb_) or album playlist id (OLAK5uy_); a playlist id is
 * resolved to its browse id through the browse endpoint, as in ytmusicapi's
 * get_album_browse_id(). No search URL is ever produced.
 */
final class AlbumLink {

    private static final String NEXT_URL = "https://music.youtube.com/youtubei/v1/next?prettyPrint=false";
    private static final String BROWSE_URL = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false";
    private static final Map<String, String> cache = new ConcurrentHashMap<>();

    private AlbumLink() {
    }

    @Nullable
    static String cachedAlbumUrl(String videoId) {
        String browseId = cache.get(videoId);
        return browseId == null ? null : "https://music.youtube.com/browse/" + browseId;
    }

    static void lookUp(String videoId, Runnable onFound) {
        if (cache.containsKey(videoId)) return;
        new Thread(() -> {
            String browseId = resolve(videoId);
            if (browseId != null) {
                cache.put(videoId, browseId);
                onFound.run();
            }
        }).start();
    }

    @Nullable
    private static String resolve(String videoId) {
        Utils.verifyOffMainThread();
        try {
            JSONObject next = request(NEXT_URL, new JSONObject()
                    .put("videoId", videoId)
                    .put("playlistId", "RDAMVM" + videoId));
            String found = findId(next, "MPREb_");
            if (found != null) return found;
            String playlistId = findId(next, "OLAK5uy_");
            if (playlistId == null) return null;
            JSONObject browse = request(BROWSE_URL, new JSONObject()
                    .put("browseId", "VL" + playlistId));
            return findId(browse, "MPREb_");
        } catch (Exception ex) {
            Logger.printDebug(() -> "Album lookup failed", ex);
            return null;
        }
    }

    @Nullable
    private static String findId(@Nullable Object node, String prefix) {
        if (node instanceof JSONObject object) {
            for (java.util.Iterator<String> keys = object.keys(); keys.hasNext(); ) {
                String key = keys.next();
                Object value = object.opt(key);
                if (value instanceof String text && text.startsWith(prefix)) return text;
                String found = findId(value, prefix);
                if (found != null) return found;
            }
        } else if (node instanceof JSONArray array) {
            for (int i = 0; i < array.length(); i++) {
                String found = findId(array.opt(i), prefix);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Nullable
    private static JSONObject request(String url, JSONObject body) throws Exception {
        HttpURLConnection connection = Requester.openConnection(url);
        connection.setConnectTimeout(8_000);
        connection.setReadTimeout(8_000);
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json");
        body.put("context", new JSONObject().put("client", new JSONObject()
                .put("clientName", "WEB_REMIX")
                .put("clientVersion", "1.20260914.01.00")));
        Requester.writeBody(connection, body.toString().getBytes(StandardCharsets.UTF_8));
        if (connection.getResponseCode() != Requester.HTTP_STATUS_CODE_SUCCESS) {
            connection.disconnect();
            return null;
        }
        return Requester.parseJSONObjectAndDisconnect(connection);
    }
}
