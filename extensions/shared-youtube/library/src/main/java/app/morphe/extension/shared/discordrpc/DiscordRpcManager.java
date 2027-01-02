/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/5609
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.shared.discordrpc;

import android.media.session.PlaybackState;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.discordrpc.DiscordRpcPatch.AnimatedArtworkSource;
import app.morphe.extension.shared.settings.SharedYouTubeSettings;

/**
 * Shows the playing track or video as the Discord presence.
 * <p>
 * Playback changes arrive on the main thread. The presence is sent from a single
 * executor thread, which also runs the gateway.
 */
final class DiscordRpcManager {

    /**
     * What the presence shows. Written on the main thread, read on the executor.
     */
    private static final class State {
        @Nullable
        final Track track;
        final boolean playing;
        final long startTimeMs;

        State(@Nullable Track track, boolean playing, long startTimeMs) {
            this.track = track;
            this.playing = playing;
            this.startTimeMs = startTimeMs;
        }
    }

    /**
     * Discord allows 5 presence updates per 20 seconds.
     */
    private static final long MIN_UPDATE_INTERVAL_MS = 5_000;
    /**
     * A playback position that differs more than this from the expected one is a seek.
     */
    private static final long SEEK_TOLERANCE_MS = 2_000;
    private static final int MAX_CACHED_ARTWORK = 64;
    /**
     * Creating the animated artwork takes a few seconds, so it is not done for skipped tracks.
     */
    private static final long ANIMATED_ARTWORK_DELAY_MS = 5_000;

    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
    /**
     * Used when the Discord app is installed and there is no login, since it needs none.
     */
    private final DiscordAppClient appClient = new DiscordAppClient(executor, new DiscordAppClient.Listener() {
        @Override
        public void onReady() {
            onConnectionReady();
        }

        @Override
        public void onRefused() {
            // Shows the presence with the login instead, if there is one.
            requestUpdate();
        }
    });
    /**
     * Used with the Discord login, even if the Discord app is installed.
     */
    private final DiscordGateway gateway = new DiscordGateway(executor, new DiscordGateway.Listener() {
        @Override
        public void onReady() {
            refreshedAfterRefusal = false;
            onConnectionReady();
        }

        @Override
        public void onAuthenticationFailed() {
            onGatewayAuthenticationFailed();
        }

        @Override
        public void onStatusChanged() {
            requestUpdate();
        }
    });

    // Main thread.
    @Nullable
    private Track track;
    private boolean playing;
    private long startTimeMs;
    /**
     * If the presence is shown or about to be. False after {@link #disconnect()}.
     */
    private boolean active;

    private volatile State state = new State(null, false, 0);

    // Executor.
    @Nullable
    private ScheduledFuture<?> pendingUpdate;
    private ScheduledFuture<?> freezeTask;
    private long pausedPositionMs;
    private long lastUpdateAtMs;
    @Nullable
    private String lastPayload;
    /**
     * Artwork URLs of the tracks, for the Discord app.
     */
    private final Map<String, String> artworkUrls
            = Utils.createSizeRestrictedMap(MAX_CACHED_ARTWORK, true);
    /**
     * Artwork asset keys of the tracks, for the gateway.
     */
    private final Map<String, String> artworkAssets
            = Utils.createSizeRestrictedMap(MAX_CACHED_ARTWORK, true);
    @Nullable
    private final java.util.Set<String> artworkLookups = new java.util.HashSet<>();
    private final Map<String, String> assetByArtworkUrl = new java.util.concurrent.ConcurrentHashMap<>();
    @Nullable
    private String failedArtworkVideoId;
    private String lastArtworkTrackKey;
    private String lastArtworkVideoId;
    /**
     * Animated artwork of the tracks for the gateway, shown instead of the still artwork.
     */
    private final Map<String, UploadedImage> animatedArtwork
            = Utils.createSizeRestrictedMap(MAX_CACHED_ARTWORK, true);
    /**
     * Animated previews of the videos for the gateway, shown if there is no animated artwork.
     */
    private final Map<String, UploadedImage> animatedPreviews
            = Utils.createSizeRestrictedMap(MAX_CACHED_ARTWORK, true);
    /**
     * Null if the track has no animated artwork, or it is not found yet.
     */
    @Nullable
    private AnimatedArtworkSource animatedArtworkSource;
    @Nullable
    private String animatedArtworkSourceVideoId;
    /**
     * Creates the animated artwork or preview. Kept after it is done,
     * so an image that failed is not created again with every update.
     */
    @Nullable
    private Future<?> animatedArtworkTask;
    @Nullable
    private String animatedArtworkTaskVideoId;
    /**
     * If the token was already refreshed after Discord refused it,
     * so a refused new token does not refresh again and again.
     */
    private boolean refreshedAfterRefusal;

    void onTrackChanged(Track newTrack) {
        Utils.verifyOnMainThread();
        if (!newTrack.equals(track)) {
            track = newTrack;
            publish();
        }
    }

    void setAnimatedArtwork(String videoId, @Nullable AnimatedArtworkSource source) {
        Utils.verifyOnMainThread();
        executor.execute(() -> {
            final boolean sourceChanged = (source == null) != (animatedArtworkSource == null);
            if (!sourceChanged && videoId.equals(animatedArtworkSourceVideoId)) return;

            animatedArtworkSource = source;
            animatedArtworkSourceVideoId = videoId;
            // The update starts it again with the new source, if the track is shown.
            cancelAnimatedArtworkTask();
            requestUpdate();
        });
    }

    void clearPresence() {
        Utils.verifyOnMainThread();
        if (track != null) {
            track = null;
            executor.execute(this::cancelAnimatedArtworkTask);
            publish();
        }
    }

    void onSetPlaybackState(PlaybackState playbackState) {
        Utils.verifyOnMainThread();
        final int stateCode = playbackState.getState();
        // Buffering happens both while playing and while paused, so it keeps the last state.
        final boolean nowPlaying = stateCode == PlaybackState.STATE_BUFFERING
                ? playing
                : stateCode == PlaybackState.STATE_PLAYING;

        long positionMs = playbackState.getPosition();
        final long positionUpdatedAt = playbackState.getLastPositionUpdateTime();
        if (stateCode == PlaybackState.STATE_PLAYING && positionUpdatedAt > 0) {
            positionMs += (long) ((SystemClock.elapsedRealtime() - positionUpdatedAt)
                    * playbackState.getPlaybackSpeed());
        }
        final long newStartTimeMs = System.currentTimeMillis() - Math.max(0, positionMs);

        if (nowPlaying != playing || (nowPlaying
                && Math.abs(newStartTimeMs - startTimeMs) > SEEK_TOLERANCE_MS)) {
            playing = nowPlaying;
            startTimeMs = newStartTimeMs;
            pausedPositionMs = Math.max(0, positionMs);
            publish();
            updateFreezeTask();
        }
    }

    /**
     * Shows the current state again, such as after logging in.
     */
    void refresh() {
        Utils.verifyOnMainThread();
        publish();
    }

    /**
     * Removes the presence and closes the connection.
     * Any later playback change connects again.
     */
    void disconnect() {
        Utils.verifyOnMainThread();
        if (!active) return;
        active = false;
        executor.execute(() -> {
            cancelPendingUpdate();
            cancelAnimatedArtworkTask();
            lastPayload = null;
            appClient.disconnect();
            gateway.disconnect();
        });
    }

    private void updateFreezeTask() {
        executor.execute(() -> {
            if (freezeTask != null) {
                freezeTask.cancel(false);
                freezeTask = null;
            }
            if (!playing && track != null
                    && SharedYouTubeSettings.DISCORD_RPC_FREEZE_WHEN_PAUSED.get()) {
                freezeTask = executor.scheduleWithFixedDelay(() -> {
                    if (playing || track == null) return;
                    state = new State(track, false,
                            System.currentTimeMillis() - pausedPositionMs);
                    requestUpdate();
                }, 4, 4, java.util.concurrent.TimeUnit.SECONDS);
            }
        });
    }

    private void publish() {
        active = true;
        state = new State(track, playing, startTimeMs);
        executor.execute(this::requestUpdate);
    }

    // region Executor

    private void onConnectionReady() {
        // A new connection starts without a presence and with its own rate limit.
        cancelPendingUpdate();
        lastPayload = null;
        lastUpdateAtMs = 0;
        requestUpdate();
    }

    private void onGatewayAuthenticationFailed() {
        if (refreshedAfterRefusal) {
            Logger.printInfo(() -> "Discord refused the refreshed access token");
            return;
        }
        refreshedAfterRefusal = true;
        DiscordAuth.invalidateAccessToken();
        requestUpdate();
    }

    /**
     * Updates the presence once the rate limit allows it. The update uses the state at that time.
     */
    private void requestUpdate() {
        if (pendingUpdate != null) return;
        final long delayMs = Math.max(0,
                lastUpdateAtMs + MIN_UPDATE_INTERVAL_MS - System.currentTimeMillis());
        pendingUpdate = executor.schedule(this::update, delayMs, TimeUnit.MILLISECONDS);
    }

    private void cancelPendingUpdate() {
        if (pendingUpdate != null) {
            pendingUpdate.cancel(false);
            pendingUpdate = null;
        }
    }

    private void cancelAnimatedArtworkTask() {
        if (animatedArtworkTask != null) {
            animatedArtworkTask.cancel(true);
            animatedArtworkTask = null;
        }
    }

    private void update() {
        pendingUpdate = null;
        try {
            // A login is used even with the Discord app installed, since the user chose to log in.
            final boolean useApp = !DiscordAuth.isLoggedIn() && appClient.isUsable();
            @Nullable String token;
            if (useApp) {
                token = null;
                // The gateway may still be connected from before the Discord app was usable.
                if (gateway.isConnected()) {
                    gateway.disconnect();
                }
                appClient.connect();
                // Once connected, the client calls onConnectionReady which updates again.
                if (!appClient.isReady()) return;
            } else {
                // The Discord app may still be connected from before logging in.
                if (appClient.isConnected()) {
                    appClient.disconnect();
                }
                // Refreshing the token blocks the executor, which happens about once a week.
                token = DiscordAuth.getAccessToken();
                if (token == null) {
                    // Logged out, so the presence of the previous login is removed.
                    if (gateway.isConnected()) {
                        Logger.printDebug(() -> "Discord gateway closed after logging out");
                        gateway.disconnect();
                        lastPayload = null;
                    }
                    // The authorization was removed, so the Discord app shows the presence instead.
                    // Not while still logged in, where only the token refresh failed.
                    if (!DiscordAuth.isLoggedIn() && appClient.isUsable()) {
                        requestUpdate();
                    }
                    return;
                }
                gateway.connect(DiscordApi.authorization(token));
                // Once connected, the gateway calls onConnectionReady which updates again.
                if (!gateway.isReady()) return;
            }

            State current = state;
            Track currentTrack = current.track;
            JSONObject activity = null;
            if (currentTrack != null && (current.playing
                    || SharedYouTubeSettings.DISCORD_RPC_FREEZE_WHEN_PAUSED.get())) {
                String videoId = currentTrack.videoId;
                // The video id can lag the metadata on a track change, pairing the
                // new title with the previous track's artwork. When the title or
                // author changes, drop cached artwork so it is looked up again.
                String trackKey = currentTrack.title + "\n" + currentTrack.author;
                if (!trackKey.equals(lastArtworkTrackKey)) {
                    // Only evict when the video id stayed the same while the
                    // metadata changed (lagging id). A new id has its own
                    // cached artwork, and evicting it forces a slow re-lookup.
                    if (videoId.equals(lastArtworkVideoId)) {
                        artworkUrls.remove(videoId);
                        artworkAssets.remove(videoId);
                        animatedArtwork.remove(videoId);
                        animatedPreviews.remove(videoId);
                        if (videoId.equals(failedArtworkVideoId)) failedArtworkVideoId = null;
                    }
                    lastArtworkTrackKey = trackKey;
                    lastArtworkVideoId = videoId;
                }
                // Only a login can upload the animated artwork.
                String image = token == null ? null : getAnimatedArtwork(videoId, token);
                if (image == null) {
                    // The Discord app takes the artwork URL, the gateway an asset key of it.
                    image = (useApp ? artworkUrls : artworkAssets).get(videoId);
                }
                // A track without a video id has no artwork to look up.
                if (image == null && !videoId.isEmpty() && !videoId.equals(failedArtworkVideoId)) {
                    // Show the new track without artwork right away instead of
                    // leaving the previous track's presence up, then update
                    // again when the artwork is found.
                    lookUpArtwork(currentTrack, token);
                }
                if (SharedYouTubeSettings.DISCORD_RPC_LINK_ARTIST.get() && !videoId.isEmpty()
                        && ExcludedAuthors.cachedAuthorUrl(videoId, true) == null
                        && ExcludedAuthors.cachedAuthorUrl(videoId, false) == null) {
                    Utils.runOnBackgroundThread(() -> {
                        ExcludedAuthors.authorForVideo(videoId);
                        requestUpdate();
                    });
                }
                if (SharedYouTubeSettings.DISCORD_RPC_LINK_ALBUM.get() && !videoId.isEmpty()
                        && AlbumLink.cachedAlbumUrl(videoId) == null) {
                    AlbumLink.lookUp(videoId, this::requestUpdate);
                }
                activity = DiscordPresence.activity(currentTrack, current.playing,
                        current.startTimeMs, image, useApp);
            }

            String payload = useApp
                    ? String.valueOf(activity)
                    : DiscordPresence.gatewayPresenceUpdate(activity, gateway.getStatus());
            if (payload.equals(lastPayload)) return;
            if (useApp ? appClient.send(activity) : gateway.send(payload)) {
                lastPayload = payload;
                lastUpdateAtMs = System.currentTimeMillis();
                Logger.printDebug(() -> "Discord presence updated" + (useApp ? " with the Discord app" : ""));
            }
        } catch (JSONException ex) {
            Logger.printException(() -> "Could not create Discord presence", ex);
        }
    }

    /**
     * @param token Access token to also look up the asset key for the gateway,
     *              or null to only look up the URL for the Discord app.
     */
    private void lookUpArtwork(Track track, @Nullable String token) {
        // Lookups run in parallel so a slow or blocked track does not
        // delay the artwork of the next one.
        String videoId = track.videoId;
        if (!artworkLookups.add(videoId)) return;

        // Fast path: the plain video thumbnail needs no lookup, so its
        // Discord asset can be ready while the square album art is found.
        Utils.runOnBackgroundThread(() -> {
            try {
                String fastUrl = "https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg";
                String fastAsset = token == null ? null : DiscordApi.fetchExternalAsset(token, fastUrl);
                executor.execute(() -> {
                    artworkUrls.putIfAbsent(videoId, fastUrl);
                    if (fastAsset != null) artworkAssets.putIfAbsent(videoId, fastAsset);
                    requestUpdate();
                });
            } catch (Exception ignored) {
            }
        });

        Utils.runOnBackgroundThread(() -> {
            String url = null;
            String asset = null;
            try {
                // The media session has the artwork only as a bitmap.
                long started = System.nanoTime();
                url = track.artworkUrl.isEmpty() ? TrackArtwork.getThumbnailUrl(videoId) : track.artworkUrl;
                Logger.printDebug(() -> "Artwork URL lookup " + (System.nanoTime() - started) / 1_000_000 + "ms");
                if (token != null && url != null) {
                    asset = assetByArtworkUrl.get(url);
                    if (asset == null) {
                        asset = DiscordApi.fetchExternalAsset(token, url);
                        if (asset != null) assetByArtworkUrl.put(url, asset);
                    }
                }
            } catch (Exception ex) {
                Logger.printException(() -> "Could not look up the artwork", ex);
            }

            String foundUrl = url;
            String foundAsset = asset;
            executor.execute(() -> {
                artworkLookups.remove(videoId);
                if (foundUrl != null) {
                    artworkUrls.put(videoId, foundUrl);
                }
                if (foundAsset != null) {
                    artworkAssets.put(videoId, foundAsset);
                }
                if (foundUrl == null || (token != null && foundAsset == null)) {
                    // Shown without an image, instead of looking it up again with every update.
                    failedArtworkVideoId = videoId;
                }
                requestUpdate();
            });
        });
    }

    /**
     * @return Asset key of the animated artwork, or of the animated preview of the video if there is
     *         no artwork. Null if there is neither or it is not created yet, and the presence
     *         updates again when it is.
     */
    @Nullable
    private String getAnimatedArtwork(String videoId, String token) {
        // A track without a video id, such as a local file, is shown without artwork.
        if (videoId.isEmpty() || !SharedYouTubeSettings.DISCORD_RPC_ANIMATED_ARTWORK.get()) return null;

        String artwork = getUsableAsset(animatedArtwork, videoId);
        if (artwork != null) return artwork;

        String preview = getUsableAsset(animatedPreviews, videoId);
        AnimatedArtworkSource source = videoId.equals(animatedArtworkSourceVideoId)
                ? animatedArtworkSource
                : null;
        if (!videoId.equals(animatedArtworkTaskVideoId)) {
            cancelAnimatedArtworkTask();
        }
        if (animatedArtworkTask == null && (source != null || preview == null)) {
            animatedArtworkTaskVideoId = videoId;
            animatedArtworkTask = executor.schedule(() -> createAnimatedArtwork(videoId, source, token),
                    ANIMATED_ARTWORK_DELAY_MS, TimeUnit.MILLISECONDS);
        }
        return preview;
    }

    @Nullable
    private static String getUsableAsset(Map<String, UploadedImage> images, String videoId) {
        UploadedImage image = images.get(videoId);
        return image != null && image.isUsable(System.currentTimeMillis()) ? image.assetKey : null;
    }

    /**
     * @param source Animated artwork, or null to use the animated preview of the video.
     */
    private void createAnimatedArtwork(String videoId, @Nullable AnimatedArtworkSource source, String token) {
        Track current = state.track;
        if (current == null || !videoId.equals(current.videoId)) {
            // Skipped, and the update that shows the new track is still waiting for the rate limit.
            animatedArtworkTask = null;
            return;
        }

        animatedArtworkTask = Utils.submitOnBackgroundThread(() -> {
            try {
                byte[] content = source != null
                        ? source.createImage()
                        : TrackArtwork.fetchAnimatedPreview(videoId);
                UploadedImage image = content == null ? null : DiscordApi.uploadImage(token, content);
                if (image != null) {
                    executor.execute(() -> {
                        (source != null ? animatedArtwork : animatedPreviews).put(videoId, image);
                        requestUpdate();
                    });
                }
            } catch (IOException | JSONException ex) {
                // Also if it was interrupted because the track changed.
                Logger.printDebug(() -> "Did not create the animated artwork of: " + videoId, ex);
            } catch (Exception ex) {
                Logger.printException(() -> "Could not create the animated artwork", ex);
            }
            return null;
        });
    }

    // endregion
}
