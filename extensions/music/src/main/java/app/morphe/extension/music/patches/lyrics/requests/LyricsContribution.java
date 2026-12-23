/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches.lyrics.requests;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
import app.morphe.extension.music.patches.lyrics.model.TrackInfo;
import app.morphe.extension.shared.Logger;

public final class LyricsContribution {
    private static final String BASE_URL = "https://lrclib.net/api/";
    private static final long MAX_CHALLENGE_NANOS = TimeUnit.SECONDS.toNanos(25);
    private static final int PREVIEW_LINES = 8;
    private static final int MAX_LYRICS_CHARS = 64_000;
    private static long nextAttemptNanos;

    public enum Result { PUBLISHED, EXISTS, RATE_LIMITED, FAILED }

    public record Payload(TrackInfo track, String plainLyrics, String syncedLyrics, String preview) {}

    private LyricsContribution() {
    }

    @Nullable
    public static Payload prepare(TrackInfo track, Lyrics lyrics) {
        if (track == null || !track.hasTitleAndArtist()
                || track.album() == null || track.album().isBlank()
                || track.durationSeconds() <= 0 || lyrics == null || lyrics.isEmpty()) {
            return null;
        }
        StringBuilder plain = new StringBuilder();
        StringBuilder synced = new StringBuilder();
        StringBuilder preview = new StringBuilder();
        boolean allTimed = lyrics.synced();
        long previousTime = -1;
        final long durationMs = track.durationSeconds() * 1000L;
        int lines = 0;
        for (LyricsLine line : lyrics.lines()) {
            String text = line.text().replace('\r', ' ').replace('\n', ' ').trim();
            if (text.isEmpty()) continue;
            if (plain.length() + text.length() + 1 > MAX_LYRICS_CHARS) return null;
            plain.append(text).append('\n');
            if (++lines <= PREVIEW_LINES && preview.length() < 500) {
                preview.append(text, 0, Math.min(text.length(), 500 - preview.length())).append('\n');
            }
            final long time = line.startTimeMs();
            if (time < 0 || time > durationMs || time < previousTime) {
                allTimed = false;
            } else {
                synced.append(String.format(Locale.ROOT, "[%02d:%02d.%02d]",
                        time / 60_000, time / 1000 % 60, time / 10 % 100))
                        .append(text).append('\n');
                previousTime = time;
            }
        }
        if (plain.length() == 0) return null;
        return new Payload(track, plain.toString().trim(),
                allTimed ? synced.toString().trim() : "", preview.toString().trim());
    }

    public static synchronized Result publish(Payload payload) {
        if (nextAttemptNanos != 0 && System.nanoTime() - nextAttemptNanos < 0) {
            return Result.RATE_LIMITED;
        }
        HttpURLConnection connection = null;
        try {
            TrackInfo track = payload.track();
            String query = "get?track_name=" + LyricsRequests.encode(track.title())
                    + "&artist_name=" + LyricsRequests.encode(track.artist())
                    + "&album_name=" + LyricsRequests.encode(track.album())
                    + "&duration=" + track.durationSeconds();
            connection = LyricsRequests.openConnection(BASE_URL + query);
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_OK) return Result.EXISTS;
            if (isRateLimited(connection, status)) return Result.RATE_LIMITED;
            if (status != HttpURLConnection.HTTP_NOT_FOUND) return Result.FAILED;
            connection.disconnect();

            connection = LyricsRequests.postJson(BASE_URL + "request-challenge", "{}");
            status = connection.getResponseCode();
            if (isRateLimited(connection, status)) return Result.RATE_LIMITED;
            if (status < 200 || status >= 300) return Result.FAILED;
            JSONObject challenge = LyricsRequests.parseGzipJsonObject(connection);
            connection.disconnect();
            String prefix = challenge.getString("prefix");
            String nonce = solveChallenge(prefix, challenge.getString("target"));
            if (nonce == null) return Result.FAILED;

            JSONObject json = new JSONObject()
                    .put("trackName", track.title())
                    .put("artistName", track.artist())
                    .put("albumName", track.album())
                    .put("duration", track.durationSeconds())
                    .put("plainLyrics", payload.plainLyrics())
                    .put("syncedLyrics", payload.syncedLyrics());
            connection = LyricsRequests.postJson(BASE_URL + "publish", json.toString(),
                    Map.of("X-Publish-Token", prefix + ":" + nonce));
            status = connection.getResponseCode();
            if (isRateLimited(connection, status)) return Result.RATE_LIMITED;
            return status == HttpURLConnection.HTTP_CREATED ? Result.PUBLISHED : Result.FAILED;
        } catch (Exception ex) {
            Logger.printException(() -> "Lyrics contribution failure", ex);
            return Result.FAILED;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean isRateLimited(HttpURLConnection connection, int status) {
        if (status != 429 && status != HttpURLConnection.HTTP_UNAVAILABLE) return false;
        long seconds = 60;
        String retryAfter = connection.getHeaderField("Retry-After");
        if (retryAfter != null) {
            try {
                seconds = Math.max(1, Long.parseLong(retryAfter));
            } catch (NumberFormatException ex) {
                Logger.printDebug(() -> "Invalid LRCLIB retry delay", ex);
            }
        }
        nextAttemptNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.min(seconds, TimeUnit.NANOSECONDS.toSeconds(Long.MAX_VALUE / 2)));
        return true;
    }

    @Nullable
    static String solveChallenge(String prefix, String targetHex) throws Exception {
        if (prefix.isEmpty() || prefix.length() > 128 || targetHex.length() != 64) return null;
        byte[] target = new byte[32];
        for (int i = 0; i < target.length; i++) {
            int high = Character.digit(targetHex.charAt(i * 2), 16);
            int low = Character.digit(targetHex.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) return null;
            target[i] = (byte) (high * 16 + low);
        }
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        long start = System.nanoTime();
        byte[] prefixBytes = prefix.getBytes(StandardCharsets.UTF_8);
        for (long nonce = 0; System.nanoTime() - start < MAX_CHALLENGE_NANOS; nonce++) {
            if (Thread.currentThread().isInterrupted()) return null;
            String value = Long.toString(nonce);
            sha.update(prefixBytes);
            byte[] hash = sha.digest(value.getBytes(StandardCharsets.UTF_8));
            if (meetsTarget(hash, target)) return value;
        }
        return null;
    }

    static boolean meetsTarget(byte[] hash, byte[] target) {
        if (hash.length != target.length) return false;
        for (int i = 0; i < hash.length; i++) {
            int comparison = Integer.compare(hash[i] & 0xff, target[i] & 0xff);
            if (comparison != 0) return comparison < 0;
        }
        return true;
    }
}
