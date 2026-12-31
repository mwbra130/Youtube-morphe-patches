/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import static app.morphe.extension.shared.StringRef.str;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.os.Build;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.music.patches.lyrics.LyricsManager;
import app.morphe.extension.music.patches.lyrics.ui.LyricsPanelInstaller;

import app.morphe.extension.music.settings.Settings;
import app.morphe.extension.music.shared.CommandResolvers;
import app.morphe.extension.music.shared.PlayerActionBar;
import app.morphe.extension.music.shared.PlayerPage;
import app.morphe.extension.music.shared.VideoInformation;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.innertube.MusicVideoActionBarElementOuterClass.ActionBarButtonState;
import app.morphe.extension.shared.innertube.MusicVideoActionBarElementOuterClass.VideoActionBarElement;
import app.morphe.extension.shared.patches.components.ByteArrayFilterGroup;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.ViewTree;

@SuppressWarnings("unused")
public final class CompactPlayerLayoutView extends LinearLayout {

    private static final String PREFIX = "morphe_music_compact_player_";
    private static final int BUTTON_HEIGHT_DP = 48;
    private static final int BOTTOM_ROW_HEIGHT_DP = 36;
    private static final int BOTTOM_ROW_SWIPE_DP = 24;
    private static final long REFRESH_MS = 350;
    private static final int QUEUE_EXPANDED_STATE = 3;
    private static final int QUEUE_COLLAPSED_STATE = 4;
    private static final int QUEUE_HIDDEN_STATE = 5;
    private static final int QUEUE_HALF_EXPANDED_STATE = 6;
    private static final int PLAYER_ACCENT = 0xFFFF3355;

    private static final int PLAYER_BASE = 0xFF101010;
    private static final int PLAYER_FALLBACK = 0xFF252525;

    public interface QueueBehavior {
        void patch_setState(int state);
    }

    @Nullable
    public static Object behaviorOf(View sheet) {
        return null;
    }

    public static int queuePeekHeight(int height) {
        return Settings.COMPACT_PLAYER_QUEUE.get() || immersive() ? 0 : height;
    }
    private static final ByteArrayFilterGroup ACTION_BAR_TEMPLATE = new ByteArrayFilterGroup(
            null, "video_action_bar.e");

    private record ActionTitles(String videoId, String share, String playlist, boolean saved,
                                @Nullable byte[] shareCommand, @Nullable byte[] playlistCommand) {}

    private static volatile ActionTitles actionTitles = new ActionTitles("", "", "", false, null, null);

    @Nullable
    public static byte[] captureActionTitles(@Nullable byte[] bytes) {
        try {
            if ((!Settings.COMPACT_PLAYER_SHARE.get() && !Settings.COMPACT_PLAYER_PLAYLIST.get()
                    && !Settings.SPOTIFY_PLAYER.get())
                    || bytes == null || !ACTION_BAR_TEMPLATE.check(bytes).isFiltered()) {
                return bytes;
            }
            var buttons = VideoActionBarElement.parseFrom(bytes).getType().getComponentType()
                    .getModel().getVideoActionBarModel().getButtonsList();
            if (buttons.isEmpty()) return bytes;

            String share = "";
            String playlist = "";
            boolean saved = false;
            byte[] shareCommand = null;
            byte[] playlistCommand = null;
            for (var button : buttons) {
                var model = button.getButtonViewModel().getButtonViewModel();
                if (model.getState() == ActionBarButtonState.BUTTON_STATE_DISABLED) continue;
                String icon = model.getIconName();
                byte[] command = model.getOnTap().hasInnertubeCommand()
                        ? model.getOnTap().getInnertubeCommand().toByteArray() : null;
                if (icon.contains("_share_")) {
                    share = model.getTitle();
                    shareCommand = command;
                } else if (icon.contains("_playlist_add_") || icon.contains("_playlist_check_")) {
                    playlist = model.getTitle();
                    playlistCommand = command;
                    saved = icon.contains("_playlist_add_check_") || icon.contains("_playlist_check_");
                }
            }
            actionTitles = new ActionTitles(VideoInformation.getVideoId(), share, playlist, saved,
                    shareCommand, playlistCommand);
        } catch (Exception ex) {
            Logger.printException(() -> "captureActionTitles failure", ex);
        }
        return bytes;
    }

    private boolean loggedPlayer;
    private final Map<View, Integer> hidden = new IdentityHashMap<>();
    private final Runnable refresh = this::refreshLayout;
    private final ViewTreeObserver.OnGlobalLayoutListener layoutListener = this::scheduleRefresh;

    @Nullable private LinearLayout panel;
    @Nullable private LinearLayout toolbar;
    @Nullable private TextView share;
    @Nullable private TextView queue;
    @Nullable private TextView devices;
    @Nullable private TextView playlist;
    @Nullable private View playlistTitle;
    @Nullable private LinearLayout titleRow;
    @Nullable private LinearLayout titleColumn;
    @Nullable private LinearLayout.LayoutParams originalTitleParams;
    @Nullable private LinearLayout bottomRow;
    @Nullable private TextView bottomRowLabel;
    @Nullable private View collapsedActionBar;
    @Nullable private TextView expandIcon;
    @Nullable private LinearLayout contextLayout;
    @Nullable private TextView contextName;
    @Nullable private LinearLayout lyricPreview;

    @Nullable private TextView switchPill;
    @Nullable private View nativePill;
    @Nullable private TextView lyricsShare;
    @Nullable private TextView contextLabel;

    private boolean queueOpenedByIcon;
    private boolean loggedQueueLock;
    @Nullable private Object lockedBehavior;
    @Nullable private Field draggableField;
    @Nullable private Method setDraggableMethod;
    @Nullable private Method isDraggableMethod;
    @Nullable private Method getStateMethod;
    private boolean behaviorReflectionSearched;
    private boolean statusBarStored;
    private int originalStatusColor;
    private int originalSystemUiFlags;
    @Nullable private TextView lyricCurrent;
    @Nullable private TextView lyricNext;
    @Nullable private LinearLayout titleInner;
    @Nullable private View playlistArtist;
    @Nullable private LinearLayout.LayoutParams originalArtistParams;
    private int extractedColor = PLAYER_FALLBACK;
    @Nullable private Bitmap extractedFor;
    private final Map<View, Original> originals = new IdentityHashMap<>();

    private record Original(int width, int height, int[] margins, int[] padding, float alpha,
                            int visibility, @Nullable Drawable background,
                            @Nullable Drawable foreground, boolean clipToOutline,
                            @Nullable ViewOutlineProvider outlineProvider, float textSizePx,
                            int textColor, @Nullable Typeface typeface, int gravity,
                            float translationX, float translationY, boolean clipChildren) {}
    private int actionBarVisibility;
    private int actionBarHeight;

    public CompactPlayerLayoutView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
    }

    private static boolean immersive() {
        return Settings.SPOTIFY_PLAYER.get();
    }

    private static boolean enabled() {
        return Settings.COMPACT_PLAYER_SHARE.get() || Settings.COMPACT_PLAYER_QUEUE.get()
                || Settings.COMPACT_PLAYER_DEVICES.get() || Settings.COMPACT_PLAYER_PLAYLIST.get()
                || Settings.COMPACT_PLAYER_LYRICS.get() || Settings.COMPACT_PLAYER_COLLAPSE_EMPTY.get()
                || Settings.HIDE_UP_NEXT_PANEL.get() || immersive();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!enabled()) return;
        getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        Logger.printDebug(() -> "Custom player layout attached");
        scheduleRefresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopScroll();
        if (getViewTreeObserver().isAlive()) {
            getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
        }
        removeCallbacks(refresh);
        super.onDetachedFromWindow();
        new Handler(Looper.getMainLooper()).post(() -> {
            if (!isAttachedToWindow()) clearLayout();
        });
    }

    private void scheduleRefresh() {
        // Styling itself requests layout. Do not feed it back into every frame.
        if (!loggedPlayer) {
            removeCallbacks(refresh);
            post(refresh);
        }
    }

    private static int id(String name) {
        return ResourceUtils.getIdentifier(ResourceType.ID, name);
    }

    @Nullable
    private static View findId(View root, String... names) {
        for (String name : names) {
            final int id = id(name);
            if (id != 0) {
                View view = root.findViewById(id);
                if (view != null) return view;
            }
        }
        return null;
    }

    @Nullable
    private View findClickable(View root, String title) {
        if (title.isEmpty()) return null;
        View match = ViewTree.find(root, view -> {
            if (!view.isClickable() || !view.isEnabled()
                    || !view.isShown() && !hidden.containsKey(view)) return false;
            if (LyricsPanelInstaller.isSameTitle(title, view.getContentDescription())
                    || view instanceof TextView text
                    && LyricsPanelInstaller.isSameTitle(title, text.getText())) return true;
            var node = view.createAccessibilityNodeInfo();
            return node != null && (LyricsPanelInstaller.isSameTitle(title, node.getText())
                    || LyricsPanelInstaller.isSameTitle(title, node.getContentDescription()));
        });
        if (match != null) return match;
        ViewGroup host = PlayerActionBar.findItemsHost(root);
        if (host == null) return null;
        for (int i = 0; i < host.getChildCount(); i++) {
            View cell = host.getChildAt(i);
            if (ViewTree.find(cell, view -> view instanceof TextView text
                    && LyricsPanelInstaller.isSameTitle(title, text.getText())) != null) {
                View click = ViewTree.find(cell, view -> view.isClickable() && view.isEnabled()
                        && (view.isShown() || hidden.containsKey(view)));
                if (click != null) return click;
            }
        }
        return null;
    }

    @Nullable
    private View findLocalizedAction(View root, String capturedTitle, String... resourceNames) {
        View view = findClickable(root, capturedTitle);
        if (view != null) return view;
        for (String name : resourceNames) {
            final int resource = ResourceUtils.getStringIdentifier(name);
            if (resource == 0) continue;
            view = findClickable(root, getResources().getString(resource));
            if (view != null) return view;
        }
        return null;
    }

    private static boolean canExpandQueue(@Nullable View sheet) {
        try {
            return sheet != null && behaviorOf(sheet) instanceof QueueBehavior;
        } catch (Exception ex) {
            Logger.printException(() -> "canExpandQueue failure", ex);
            return false;
        }
    }

    private boolean expandQueue(View sheet) {
        try {
            if (behaviorOf(sheet) instanceof QueueBehavior behavior) {
                if (scroll != null) scroll.reset();
                if (scroll == null) {
                    queueOpenedByIcon = true;
                    setQueueDraggable(behavior, true);
                }
                behavior.patch_setState(QUEUE_EXPANDED_STATE);
                return true;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "expandQueue failure", ex);
        }
        return false;
    }

    private static boolean queueLockWanted() {
        return immersive() || Settings.HIDE_UP_NEXT_PANEL.get()
                || Settings.COMPACT_PLAYER_QUEUE.get();
    }

    // BottomSheetBehavior.setDraggable is stripped from the app (never called by
    // native code), so the draggable flag is reached reflectively: the field is
    // identified once by flipping boolean fields and watching isDraggable().
    private void findBehaviorReflection(Object behavior) {
        if (behaviorReflectionSearched) return;
        behaviorReflectionSearched = true;
        try {
            setDraggableMethod = behavior.getClass().getMethod("setDraggable", boolean.class);
        } catch (Exception ignored) {
        }
        try {
            isDraggableMethod = behavior.getClass().getMethod("isDraggable");
        } catch (Exception ignored) {
        }
        try {
            getStateMethod = behavior.getClass().getMethod("getState");
        } catch (Exception ignored) {
        }
        if (setDraggableMethod != null || isDraggableMethod == null) return;
        try {
            boolean before = (Boolean) isDraggableMethod.invoke(behavior);
            for (Class<?> type = behavior.getClass(); type != null && draggableField == null;
                    type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (field.getType() != boolean.class
                            || Modifier.isStatic(field.getModifiers())
                            || Modifier.isFinal(field.getModifiers())) continue;
                    field.setAccessible(true);
                    boolean original = field.getBoolean(behavior);
                    boolean flipped;
                    try {
                        field.setBoolean(behavior, !original);
                        flipped = (Boolean) isDraggableMethod.invoke(behavior);
                    } finally {
                        field.setBoolean(behavior, original);
                    }
                    if (flipped != before) {
                        draggableField = field;
                        break;
                    }
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "draggable field search failure", ex);
        }
    }

    private boolean setQueueDraggable(Object behavior, boolean draggable) {
        findBehaviorReflection(behavior);
        try {
            if (setDraggableMethod != null) {
                setDraggableMethod.invoke(behavior, draggable);
                return true;
            }
            if (draggableField != null) {
                draggableField.setBoolean(behavior, draggable);
                return true;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "setQueueDraggable failure", ex);
        }
        return false;
    }

    @Nullable
    private Boolean queueDraggable(Object behavior) {
        findBehaviorReflection(behavior);
        try {
            if (isDraggableMethod != null) {
                return (Boolean) isDraggableMethod.invoke(behavior);
            }
            if (draggableField != null) return draggableField.getBoolean(behavior);
        } catch (Exception ignored) {
        }
        return null;
    }

    private int queueState(Object behavior) {
        findBehaviorReflection(behavior);
        try {
            if (getStateMethod != null) return (Integer) getStateMethod.invoke(behavior);
        } catch (Exception ignored) {
        }
        return -1;
    }

    private void lockQueueSheet(@Nullable View sheet) {
        if (!queueLockWanted()) {
            restoreQueueDraggable();
            return;
        }
        if (sheet == null) return;
        try {
            Object behavior = behaviorOf(sheet);
            if (!(behavior instanceof QueueBehavior queueBehavior)) return;
            lockedBehavior = behavior;
            int state = queueState(behavior);
            if ((state == QUEUE_EXPANDED_STATE || state == QUEUE_HALF_EXPANDED_STATE)
                    && !queueOpenedByIcon) {
                queueBehavior.patch_setState(QUEUE_COLLAPSED_STATE);
                state = QUEUE_COLLAPSED_STATE;
            }
            if (state == QUEUE_COLLAPSED_STATE || state == QUEUE_HIDDEN_STATE || state == -1) {
                queueOpenedByIcon = false;
                boolean locked = setQueueDraggable(behavior, false);
                if (!loggedQueueLock) {
                    loggedQueueLock = true;
                    Boolean draggable = queueDraggable(behavior);
                    int lockedState = state;
                    Logger.printDebug(() -> "Player queueLock state=" + lockedState
                            + " locked=" + locked + " draggable=" + draggable
                            + " field=" + (draggableField == null ? "none" : draggableField.getName())
                            + " setter=" + (setDraggableMethod != null));
                }
            } else if (queueOpenedByIcon) {
                setQueueDraggable(behavior, true);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "lockQueueSheet failure", ex);
        }
    }

    private void restoreQueueDraggable() {
        if (lockedBehavior != null) setQueueDraggable(lockedBehavior, true);
        lockedBehavior = null;
        queueOpenedByIcon = false;
    }

    private static boolean hasVisibleAction(View view) {
        if (view.getVisibility() != VISIBLE || view.getAlpha() == 0) return false;
        if (view instanceof TextView text && !TextUtils.isEmpty(text.getText())) return true;
        if (view.isClickable() && !(view instanceof ViewGroup)) return true;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasVisibleAction(group.getChildAt(i))) return true;
            }
            return view.isClickable() && !TextUtils.isEmpty(view.getContentDescription());
        }
        return false;
    }

    private void updateEmptyActionBar(@Nullable View actionBar) {
        if (collapsedActionBar != null && collapsedActionBar != actionBar) restoreActionBar();
        if (actionBar == null || !Settings.COMPACT_PLAYER_COLLAPSE_EMPTY.get()) {
            restoreActionBar();
            return;
        }
        boolean hasActions = false;
        if (actionBar instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasVisibleAction(group.getChildAt(i))) {
                    hasActions = true;
                    break;
                }
            }
        }
        if (hasActions && !Settings.HIDE_ACTION_BAR.get()) {
            restoreActionBar();
        } else if (actionBar.getVisibility() == VISIBLE
                && (Settings.HIDE_ACTION_BAR.get()
                    || actionBar instanceof ViewGroup group && group.getChildCount() > 0)) {
            collapsedActionBar = actionBar;
            actionBarVisibility = actionBar.getVisibility();
            ViewGroup.LayoutParams params = actionBar.getLayoutParams();
            actionBarHeight = params.height;
            params.height = 0;
            actionBar.setLayoutParams(params);
            actionBar.setVisibility(GONE);
        }
    }

    private void restoreActionBar() {
        if (collapsedActionBar != null) {
            ViewGroup.LayoutParams params = collapsedActionBar.getLayoutParams();
            if (params.height == 0) {
                params.height = actionBarHeight;
                collapsedActionBar.setLayoutParams(params);
            }
            if (collapsedActionBar.getVisibility() == GONE) {
                collapsedActionBar.setVisibility(actionBarVisibility);
            }
            collapsedActionBar = null;
        }
    }

    @Nullable
    private View findCast(View page) {
        View container = findId(page, "cast_button_container");
        if (container == null) return null;
        return ViewTree.find(container, view -> view.isEnabled() && view.isClickable()
                && (view.getVisibility() == VISIBLE || hidden.containsKey(view))
                && (view.getClass().getName().endsWith(".MdxMediaRouteButton")
                    || view.getId() != NO_ID && (view.getId() == id("cast_button")
                    || view.getId() == id("media_route_button")
                    || view.getId() == id("mdx_media_route_button"))));
    }

    private void refreshLayout() {
        try {
            ViewGroup page = PlayerPage.find(this);
            if (page == null || !PlayerPage.isFullPlayerShown(page, PlayerPage.findMiniplayer(page))) {
                clearLayout();
                return;
            }

            if (scroll != null && scroll.page == page
                    && (scroll.dragging || !scroll.fling.isFinished())) {
                postDelayed(refresh, REFRESH_MS);
                return;
            }
            if (!loggedPlayer) {
                loggedPlayer = true;
                Logger.printDebug(() -> "Custom player layout: full player found");
            }
            View actionBar = findId(page, "video_action_bar");
            View metadata = findId(page, "current_song_view");
            View title = metadata == null ? null : findId(metadata, "title");
            View artist = metadata == null ? null
                    : findId(metadata, "artist", "subtitle", "artist_name");
            final boolean wantShare = Settings.COMPACT_PLAYER_SHARE.get() || immersive();
            final boolean wantQueue = Settings.COMPACT_PLAYER_QUEUE.get() || immersive();
            final boolean wantDevices = Settings.COMPACT_PLAYER_DEVICES.get() || immersive();
            final boolean wantPlaylist = Settings.COMPACT_PLAYER_PLAYLIST.get() || immersive();
            View sheet = findId(page, "player_bottom_sheet");
            if (!immersive() || page.getWidth() > page.getHeight()) lockQueueSheet(sheet);
            ActionTitles titles = actionTitles;

            View nativeShare = null;
            View nativePlaylist = null;
            View nativeCast = null;
            if (actionBar != null && !Settings.HIDE_ACTION_BAR.get()) {
                if (wantShare) {
                    nativeShare = findLocalizedAction(actionBar, titles.share(), "share", "accessibility_music_share");
                }
                if (wantPlaylist) {
                    nativePlaylist = findLocalizedAction(actionBar, titles.playlist(),
                            "save", "save_to_playlist", "add_to_playlist", "menu_save_to_playlist");
                }
            }
            if (wantDevices && !Settings.HIDE_CAST_BUTTON.get()) {
                nativeCast = findCast(page);
            }

            final boolean currentTrack = !titles.videoId().isEmpty()
                    && titles.videoId().equals(VideoInformation.getVideoId());
            final boolean canResolve = currentTrack && (titles.shareCommand() != null
                    || titles.playlistCommand() != null) && CommandResolvers.getCommandResolvers().size() == 1;
            byte[] shareCommand = canResolve && wantShare ? titles.shareCommand() : null;
            byte[] playlistCommand = canResolve && wantPlaylist ? titles.playlistCommand() : null;
            final boolean canShare = wantShare
                    && (nativeShare != null || shareCommand != null || !VideoInformation.getVideoId().isEmpty());
            final boolean canQueue = wantQueue && canExpandQueue(sheet);
            final boolean wantsToolbar = canShare || nativeCast != null || canQueue;
            final boolean wantsLyrics = Settings.COMPACT_PLAYER_LYRICS.get() || immersive();
            ensurePanel();
            View shareSource = canShare ? nativeShare : null;
            View castSource = nativeCast;

            bind(share, shareSource, titles.videoId(), shareCommand);
            if (canShare) {
                setShown(share, true);
                View nativeShareSource = shareSource;
                share.setOnClickListener(view -> {
                    if (!runAction(nativeShareSource, titles.videoId(), shareCommand)) shareCurrentTrack();
                });
            }
            bind(devices, castSource, "", null);
            setShown(queue, canQueue);
            if (canQueue) {
                queue.setOnClickListener(view -> {
                    if (!expandQueue(sheet)) {
                        Logger.printDebug(() -> "Custom player layout: queue expansion unavailable");
                    }
                });
            }
            setShown(toolbar, wantsToolbar);
            setShown(bottomRow, wantsLyrics);
            setShown(this, wantsToolbar || wantsLyrics);

            View playlistSource = null;
            if ((nativePlaylist != null || playlistCommand != null) && title != null
                    && placePlaylist(title, artist)) {
                playlistSource = nativePlaylist;
                final boolean saved = titles.saved() && currentTrack;
                setText(playlist, str(PREFIX + (saved ? "playlist_check" : "playlist_plus")));
                playlist.setContentDescription(str(PREFIX + (saved ? "playlist_saved" : "playlist_action")));
                stylePlaylist(saved);
                bind(playlist, nativePlaylist, titles.videoId(), playlistCommand);
            } else {
                removePlaylist();
            }
            if (immersive()) {
                stylePlayer(page, metadata, title, artist, sheet);
            } else {
                restoreStyled();
            }
            stylePanel();
            if (immersive()) updateScroll(page, sheet, title, artist);

            View finalShare = shareSource;
            View finalPlaylist = playlistSource;
            View finalCast = castSource;
            hidden.entrySet().removeIf(entry -> {
                View view = entry.getKey();
                if (view == finalShare || view == finalPlaylist || view == finalCast) return false;
                restore(view, entry.getValue());
                return true;
            });
            conceal(shareSource);
            conceal(playlistSource);
            conceal(castSource);
            updateEmptyActionBar(actionBar);

            removeCallbacks(refresh);
            postDelayed(refresh, REFRESH_MS);
        } catch (Exception ex) {
            Logger.printException(() -> "refreshLayout failure", ex);
            clearLayout();
        }
    }

    private void ensurePanel() {
        if (panel != null) return;
        Context context = getContext();
        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Dim.dp(12), 0, Dim.dp(12), 0);

        toolbar = new LinearLayout(context);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        devices = action("devices_action");
        devices.setText("");
        devices.setContentDescription(str(PREFIX + "devices_action"));
        addIcon(devices, "yt_outline_experimental_chromecast_vd_theme_24");
        devices.setCompoundDrawablePadding(0);
        toolbar.addView(devices, new LinearLayout.LayoutParams(-2, Dim.dp(BUTTON_HEIGHT_DP)));
        toolbar.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        queue = action("queue_action");
        queue.setText("");
        queue.setContentDescription(str(PREFIX + "queue_action"));
        addIcon(queue, "yt_outline_experimental_queue_vd_theme_24");
        queue.setCompoundDrawablePadding(0);
        share = action("share_action");
        share.setText("");
        share.setContentDescription(str(PREFIX + "share_action"));
        addIcon(share, "yt_outline_experimental_share_vd_theme_24");
        share.setCompoundDrawablePadding(0);
        toolbar.addView(share, new LinearLayout.LayoutParams(-2, Dim.dp(BUTTON_HEIGHT_DP)));
        toolbar.addView(queue, new LinearLayout.LayoutParams(-2, Dim.dp(BUTTON_HEIGHT_DP)));
        panel.addView(toolbar, new LinearLayout.LayoutParams(-1, Dim.dp(BUTTON_HEIGHT_DP)));

        bottomRow = new LinearLayout(context);
        bottomRow.setGravity(Gravity.CENTER_VERTICAL);
        bottomRow.setPadding(Dim.dp(12), 0, Dim.dp(12), 0);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(Dim.dp(12));
        background.setColor(0x16ffffff);
        bottomRow.setBackground(background);
        bottomRowLabel = new TextView(context);
        bottomRowLabel.setText(str(PREFIX + "lyrics_action"));
        bottomRowLabel.setTextColor(Color.WHITE);
        bottomRowLabel.setTextSize(14);
        bottomRowLabel.setSingleLine(true);
        bottomRowLabel.setEllipsize(TextUtils.TruncateAt.END);
        bottomRow.addView(bottomRowLabel, new LinearLayout.LayoutParams(0, -2, 1));
        lyricsShare = new TextView(context);
        lyricsShare.setVisibility(GONE);
        lyricsShare.setContentDescription(str(PREFIX + "share_action"));
        bottomRow.addView(lyricsShare, new LinearLayout.LayoutParams(-2, -2));
        TextView expand = new TextView(context);
        expandIcon = expand;
        addIcon(expand, "yt_outline_experimental_chevron_up_vd_theme_24");
        expand.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        bottomRow.addView(expand, new LinearLayout.LayoutParams(-2, -2));
        bottomRow.setFocusable(true);
        bottomRow.setContentDescription(str(PREFIX + "lyrics_gesture"));
        bottomRow.setOnClickListener(view -> openLyrics());
        bottomRow.setOnTouchListener(new OnTouchListener() {
            private float downX;
            private float downY;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (scroll != null) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        downX = event.getRawX();
                        downY = event.getRawY();
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                        view.setPressed(true);
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        return true;
                    }
                    case MotionEvent.ACTION_UP -> {
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        view.setPressed(false);
                        final float dx = Math.abs(event.getRawX() - downX);
                        final float dy = downY - event.getRawY();
                        final int threshold = Dim.dp(BOTTOM_ROW_SWIPE_DP);
                        if (dy >= threshold && dy > dx
                                || Math.abs(dy) < threshold && dx < threshold) {
                            view.performClick();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL -> {
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        view.setPressed(false);
                        return true;
                    }
                    default -> {
                        return false;
                    }
                }
            }
        });
        panel.addView(bottomRow, new LinearLayout.LayoutParams(-1, Dim.dp(BOTTOM_ROW_HEIGHT_DP)));
        addView(panel, new LinearLayout.LayoutParams(-1, -2));
    }

    private boolean placePlaylist(View title, @Nullable View artist) {
        if (playlistTitle == title && playlist != null && playlist.getParent() != null) return true;
        removePlaylist();
        if (!(title.getParent() instanceof LinearLayout column)
                || !(title.getLayoutParams() instanceof LinearLayout.LayoutParams params)) return false;
        if (playlist == null) {
            playlist = action("playlist_plus");
            playlist.setTextSize(24);
            playlist.setPadding(0, 0, 0, 0);
        }

        if (column.getOrientation() == VERTICAL) {
            titleColumn = column;
            originalTitleParams = new LinearLayout.LayoutParams(params);
            final int index = column.indexOfChild(title);
            titleRow = new LinearLayout(getContext());
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            column.removeView(title);
            column.addView(titleRow, index, new LinearLayout.LayoutParams(-1, -2));
            if (immersive() && artist != null && artist.getParent() == column
                    && artist.getLayoutParams() instanceof LinearLayout.LayoutParams artistParams) {
                playlistArtist = artist;
                originalArtistParams = new LinearLayout.LayoutParams(artistParams);
                column.removeView(artist);
                titleInner = new LinearLayout(getContext());
                titleInner.setOrientation(VERTICAL);
                titleInner.addView(title, new LinearLayout.LayoutParams(-1, -2));
                titleInner.addView(artist, new LinearLayout.LayoutParams(-1, -2));
                titleRow.addView(titleInner, new LinearLayout.LayoutParams(0, -2, 1));
            } else {
                titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            }
        } else {
            titleRow = column;
            originalTitleParams = new LinearLayout.LayoutParams(params);
            LinearLayout.LayoutParams resized = new LinearLayout.LayoutParams(params);
            resized.width = 0;
            resized.weight = 1;
            title.setLayoutParams(resized);
        }
        playlistTitle = title;
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                Dim.dp(BUTTON_HEIGHT_DP), Dim.dp(BUTTON_HEIGHT_DP));
        buttonParams.gravity = Gravity.CENTER_VERTICAL;
        buttonParams.leftMargin = Dim.dp(12);
        titleRow.addView(playlist, buttonParams);
        return true;
    }

    private TextView action(String key) {
        TextView button = new TextView(getContext());
        button.setText(str(PREFIX + key));
        button.setTextColor(Color.WHITE);
        button.setTextSize(14);
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(Dim.dp(BUTTON_HEIGHT_DP));
        button.setPadding(Dim.dp(12), 0, Dim.dp(12), 0);
        TypedValue ripple = new TypedValue();
        if (getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            button.setBackgroundResource(ripple.resourceId);
        }
        button.setFocusable(true);
        button.setClickable(true);
        return button;
    }

    private void addIcon(TextView button, String name) {
        addIcon(button, name, 24);
    }

    private void addIcon(TextView button, String name, int sizeDp) {
        final int res = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, name);
        if (res == 0) {
            if (button.getCompoundDrawablesRelative()[0] == null) button.setText(button.getContentDescription());
            return;
        }
        Drawable icon = getContext().getDrawable(res);
        if (icon == null) return;
        icon = icon.mutate();
        icon.setTint(Color.WHITE);
        icon.setBounds(0, 0, Dim.dp(sizeDp), Dim.dp(sizeDp));
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setCompoundDrawablePadding(Dim.dp(4));
    }

    private void styleCircleButton(TextView button, String icon) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(immersive() ? darken(cardColor(extractedColor), 0.55f) : 0x33FFFFFF);
        button.setBackground(circle);
        button.setGravity(Gravity.CENTER);
        button.setPadding(Dim.dp(13), 0, Dim.dp(13), 0);
        addIcon(button, icon, 18);
        button.setCompoundDrawablePadding(0);
        ViewGroup.LayoutParams params = button.getLayoutParams();
        if (params != null) {
            params.width = Dim.dp(immersive() ? 44 : 36);
            params.height = Dim.dp(immersive() ? 44 : 36);
            if (params instanceof ViewGroup.MarginLayoutParams margin) {
                margin.leftMargin = Dim.dp(8);
            }
            button.setLayoutParams(params);
        }
    }

    private static void setText(TextView view, CharSequence text) {
        if (!TextUtils.equals(view.getText(), text)) view.setText(text);
    }

    private static void setShown(View view, boolean shown) {
        final int visibility = shown ? VISIBLE : GONE;
        if (view.getVisibility() != visibility) view.setVisibility(visibility);
    }

    private static boolean runAction(@Nullable View source, String videoId,
                                     @Nullable byte[] command) {
        try {
            if (source != null && source.isAttachedToWindow() && source.isEnabled()) {
                int visibility = source.getVisibility();
                source.setVisibility(VISIBLE);
                boolean clicked = source.performClick();
                if (!clicked && source instanceof ViewGroup group) {
                    for (int i = 0; i < group.getChildCount() && !clicked; i++) {
                        View child = group.getChildAt(i);
                        if (child.isClickable() && child.isEnabled()) {
                            clicked = child.performClick();
                        }
                    }
                }
                for (View parent = source.getParent() instanceof View view ? view : null;
                        !clicked && parent != null;
                        parent = parent.getParent() instanceof View view ? view : null) {
                    if (parent.isClickable() && parent.isEnabled()
                            && parent.getContentDescription() != null
                            && String.valueOf(parent.getContentDescription())
                                    .equals(String.valueOf(source.getContentDescription()))) {
                        clicked = parent.performClick();
                    }
                }
                source.setVisibility(visibility);
                if (clicked) return true;
            }
            if (command != null && !videoId.isEmpty() && videoId.equals(VideoInformation.getVideoId())) {
                var resolvers = CommandResolvers.getCommandResolvers();
                if (resolvers.size() == 1) {
                    resolvers.get(0).patch_resolveCommand(command);
                    return true;
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "player action failure", ex);
        }
        return false;
    }

    private static void bind(TextView proxy, @Nullable View source, String videoId,
                             @Nullable byte[] command) {
        final boolean available = source != null || command != null;
        setShown(proxy, available);
        proxy.setOnClickListener(available ? view -> runAction(source, videoId, command) : null);
    }

    private void shareCurrentTrack() {
        final String videoId = VideoInformation.getVideoId();
        if (videoId.isEmpty()) return;
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TEXT, "https://music.youtube.com/watch?v=" + videoId);
            Intent chooser = Intent.createChooser(intent, str(PREFIX + "share_action"));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(chooser);
        } catch (Exception ex) {
            Logger.printException(() -> "shareCurrentTrack failure", ex);
        }
    }

    private void conceal(@Nullable View source) {
        if (source == null || hidden.containsKey(source) || source.getVisibility() != VISIBLE) return;
        hidden.put(source, source.getImportantForAccessibility());
        source.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        source.setVisibility(INVISIBLE);
    }

    private static void restore(View source, int accessibility) {
        if (source.getVisibility() == INVISIBLE) source.setVisibility(VISIBLE);
        source.setImportantForAccessibility(accessibility);
    }

    private static void detach(@Nullable View view) {
        if (view != null && view.getParent() instanceof ViewGroup parent) parent.removeView(view);
    }

    private void removePanel() {
        setShown(this, false);
    }

    private void removePlaylist() {
        detach(playlist);
        if (playlistTitle != null && originalTitleParams != null) {
            if (titleColumn != null && titleRow != null && titleRow.getParent() == titleColumn) {
                final int index = titleColumn.indexOfChild(titleRow);
                detach(playlistTitle);
                if (playlistArtist != null && originalArtistParams != null) {
                    detach(playlistArtist);
                    titleColumn.removeView(titleRow);
                    titleColumn.addView(playlistTitle, index, originalTitleParams);
                    titleColumn.addView(playlistArtist, index + 1, originalArtistParams);
                } else {
                    titleColumn.removeView(titleRow);
                    titleColumn.addView(playlistTitle, index, originalTitleParams);
                }
            } else if (playlistTitle.getParent() instanceof LinearLayout) {
                playlistTitle.setLayoutParams(originalTitleParams);
            }
        }
        playlistTitle = null;
        originalTitleParams = null;
        originalArtistParams = null;
        playlistArtist = null;
        titleInner = null;
        titleColumn = null;
        titleRow = null;
    }

    private void snapshot(View view) {
        if (originals.containsKey(view)) return;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        int[] margins = new int[4];
        if (params instanceof ViewGroup.MarginLayoutParams margin) {
            margins = new int[]{margin.leftMargin, margin.topMargin,
                    margin.rightMargin, margin.bottomMargin};
        }
        float textSize = 0;
        int textColor = 0;
        Typeface typeface = null;
        int gravity = 0;
        if (view instanceof TextView text) {
            textSize = text.getTextSize();
            textColor = text.getCurrentTextColor();
            typeface = text.getTypeface();
            gravity = text.getGravity();
        }
        originals.put(view, new Original(params == null ? -2 : params.width,
                params == null ? -2 : params.height, margins,
                new int[]{view.getPaddingLeft(), view.getPaddingTop(),
                        view.getPaddingRight(), view.getPaddingBottom()},
                view.getAlpha(), view.getVisibility(), view.getBackground(),
                view.getForeground(), view.getClipToOutline(), view.getOutlineProvider(),
                textSize, textColor, typeface, gravity, view.getTranslationX(),
                view.getTranslationY(),
                !(view instanceof ViewGroup group) || group.getClipChildren()));
    }

    private void restoreStyled() {
        stopScroll();
        detach(contextLayout);
        detach(lyricPreview);
        detach(switchPill);
        restoreStatusBar();
        originals.forEach((view, original) -> {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params != null) {
                params.width = original.width();
                params.height = original.height();
                if (params instanceof ViewGroup.MarginLayoutParams margin) {
                    margin.setMargins(original.margins()[0], original.margins()[1],
                            original.margins()[2], original.margins()[3]);
                }
                view.setLayoutParams(params);
            }
            view.setPadding(original.padding()[0], original.padding()[1],
                    original.padding()[2], original.padding()[3]);
            view.setAlpha(original.alpha());
            view.setTranslationX(original.translationX());
            view.setTranslationY(original.translationY());
            if (view instanceof ViewGroup group) group.setClipChildren(original.clipChildren());
            view.setVisibility(original.visibility());
            view.setBackground(original.background());
            view.setForeground(original.foreground());
            view.setClipToOutline(original.clipToOutline());
            view.setOutlineProvider(original.outlineProvider());
            if (view instanceof TextView text && original.textSizePx() > 0) {
                text.setTextSize(TypedValue.COMPLEX_UNIT_PX, original.textSizePx());
                text.setTextColor(original.textColor());
                text.setTypeface(original.typeface());
                text.setGravity(original.gravity());
            }
            if (view instanceof ImageView image) image.setColorFilter(null);
        });
        originals.clear();
    }

    private static void collectById(View root, int id, List<View> out) {
        if (root.getId() == id) out.add(root);
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                collectById(group.getChildAt(i), id, out);
            }
        }
    }

    private List<View> shownById(View page, String name) {
        List<View> out = new ArrayList<>();
        final int viewId = id(name);
        if (viewId != 0) collectById(page, viewId, out);
        final int miniId = id("mini_player");
        out.removeIf(view -> !view.isShown() || isInside(view, miniId));
        return out;
    }

    private static boolean isInside(View view, int ancestorId) {
        for (View current = view; current != null; ) {
            if (current.getId() == ancestorId) return true;
            current = current.getParent() instanceof View parent ? parent : null;
        }
        return false;
    }

    private void stylePanel() {
        if (panel == null) return;
        final boolean immersive = immersive();
        final int side = Dim.dp(immersive ? 16 : 12);
        panel.setPadding(side, 0, side, 0);
        if (toolbar != null) {
            ViewGroup.LayoutParams toolbarParams = toolbar.getLayoutParams();
            toolbarParams.height = Dim.dp(immersive ? 48 : BUTTON_HEIGHT_DP);
            toolbar.setLayoutParams(toolbarParams);
        }
        float alpha = immersive ? 0.9f : 1f;
        if (devices != null) devices.setAlpha(alpha);
        if (queue != null) queue.setAlpha(alpha);
        if (share != null) share.setAlpha(alpha);
        if (bottomRow == null || bottomRowLabel == null) return;
        GradientDrawable background = new GradientDrawable();
        if (immersive) {
            float r = Dim.dp(18);
            background.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        } else {
            background.setCornerRadius(Dim.dp(12));
        }
        background.setColor(immersive ? cardColor(extractedColor) : 0x16FFFFFF);
        bottomRow.setBackground(background);
        bottomRow.setPadding(Dim.dp(immersive ? 16 : 12), 0, Dim.dp(immersive ? 16 : 12), 0);
        ViewGroup.LayoutParams params = bottomRow.getLayoutParams();
        params.height = Dim.dp(immersive ? 56 : BOTTOM_ROW_HEIGHT_DP);
        bottomRow.setLayoutParams(params);
        bottomRowLabel.setTextSize(immersive ? 16 : 14);
        bottomRowLabel.setTypeface(immersive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (lyricsShare != null) {
            lyricsShare.setVisibility(immersive ? VISIBLE : GONE);
            if (immersive) {
                styleCircleButton(lyricsShare, "yt_outline_experimental_share_vd_theme_24");
                lyricsShare.setOnClickListener(view -> shareCurrentTrack());
            }
        }
        if (expandIcon != null) {
            expandIcon.setVisibility(VISIBLE);
            if (immersive) {
                expandIcon.setContentDescription(str(PREFIX + "lyrics_open"));
                expandIcon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
                styleCircleButton(expandIcon, "yt_outline_experimental_chevron_up_vd_theme_24");
                expandIcon.setOnClickListener(view -> openLyrics());
            } else {
                expandIcon.setBackground(null);
                addIcon(expandIcon, "yt_outline_experimental_chevron_up_vd_theme_24");
            }
        }
    }

    private void stylePlaylist(boolean saved) {
        if (playlist == null) return;
        if (!immersive()) {
            playlist.setTextSize(24);
            playlist.setTextColor(Color.WHITE);
            playlist.setTypeface(Typeface.DEFAULT);
            return;
        }
        ViewGroup.LayoutParams params = playlist.getLayoutParams();
        if (saved) {
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(PLAYER_ACCENT);
            playlist.setBackground(circle);
            playlist.setTextColor(Color.BLACK);
            playlist.setTextSize(16);
            playlist.setTypeface(Typeface.DEFAULT_BOLD);
            params.width = Dim.dp(32);
            params.height = Dim.dp(32);
        } else {
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(Color.TRANSPARENT);
            ring.setStroke(Dim.dp(3), Color.WHITE);
            playlist.setBackground(ring);
            playlist.setTextColor(Color.WHITE);
            playlist.setTextSize(20);
            playlist.setTypeface(Typeface.DEFAULT_BOLD);
            params.width = Dim.dp(32);
            params.height = Dim.dp(32);
        }
        playlist.setMinWidth(0);
        playlist.setMinimumWidth(0);
        playlist.setPadding(0, 0, 0, 0);
        playlist.setIncludeFontPadding(false);
        playlist.setGravity(Gravity.CENTER);
        playlist.setClickable(true);
        playlist.setFocusable(true);
        playlist.setElevation(Dim.dp(4));
        playlist.bringToFront();
        playlist.setLayoutParams(params);
    }

    // Artist must share the title column right of the thumbnail. On device
    // the artist stayed in the outer column (under the thumbnail) because
    // placePlaylist ran before the artist was in that column / early-returned.
    // Reparent every refresh until title+artist are one column, thumbnail
    // first and playlist button last, so all three x positions are structural.
    private void alignTitleArtist(@Nullable View title, @Nullable View artist) {
        if (titleRow == null || title == null || artist == null) return;
        if (titleInner == null) {
            if (title.getParent() != titleRow) return;
            int index = titleRow.indexOfChild(title);
            detach(title);
            titleInner = new LinearLayout(getContext());
            titleInner.setOrientation(VERTICAL);
            titleInner.setMinimumWidth(0);
            titleRow.addView(titleInner, index, new LinearLayout.LayoutParams(0, -2, 1));
            titleInner.addView(title, new LinearLayout.LayoutParams(-1, -2));
        }
        if (artist.getParent() != titleInner) {
            if (playlistArtist == null) {
                playlistArtist = artist;
                if (artist.getLayoutParams() instanceof LinearLayout.LayoutParams ap) {
                    originalArtistParams = new LinearLayout.LayoutParams(ap);
                }
            }
            detach(artist);
            titleInner.addView(artist, new LinearLayout.LayoutParams(-1, -2));
        }
        title.setPadding(0, title.getPaddingTop(), Dim.dp(4), title.getPaddingBottom());
        title.setTranslationX(0);
        if (scroll == null || scroll.marked != artist)
            artist.setPadding(0, artist.getPaddingTop(), Dim.dp(4), artist.getPaddingBottom());
        artist.setTranslationX(0);
        if (playlist != null && playlist.getParent() == titleRow
                && titleRow.indexOfChild(playlist) != titleRow.getChildCount() - 1) {
            detach(playlist);
            LinearLayout.LayoutParams bp =
                    new LinearLayout.LayoutParams(Dim.dp(32), Dim.dp(32));
            bp.gravity = Gravity.CENTER_VERTICAL;
            bp.leftMargin = Dim.dp(12);
            titleRow.addView(playlist, bp);
        }
    }

    private void stylePlayer(ViewGroup page, @Nullable View metadata, @Nullable View title,
                             @Nullable View artist, @Nullable View sheet) {
        styleArtwork(page);
        alignTitleArtist(title, artist);
        styleStatusBar();
        styleContext(page, title, artist, sheet);
        styleHeader(page);
        if (title instanceof TextView text) {
            snapshot(text);
            text.setTextSize(23);
            text.setLetterSpacing(-0.01f);
            text.setPadding(0, text.getPaddingTop(), Dim.dp(4), text.getPaddingBottom());
            text.setMinimumWidth(0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                text.setAutoSizeTextTypeUniformWithConfiguration(
                        16, 23, 1, TypedValue.COMPLEX_UNIT_SP);
            }
            text.setHorizontalFadingEdgeEnabled(false);
            text.setTextColor(Color.WHITE);
            text.setTypeface(Typeface.DEFAULT_BOLD);
            text.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            text.setSingleLine(true);
            text.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            text.setMarqueeRepeatLimit(-1);
            text.setSelected(true);
        }
        if (artist instanceof TextView text) {
            snapshot(text);
            text.setTextSize(16);
            text.setSingleLine(true);
            text.setEllipsize(TextUtils.TruncateAt.END);
            text.setIncludeFontPadding(false);
            text.setTextColor(0xFFC7C7C7);
            text.setTypeface(Typeface.DEFAULT);
            text.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        }
        styleProgress(page);
        for (View view : shownById(page, "player_control_play_pause_replay_button")) {
            styleButton(view, 64, 16, 1f);
        }
        for (View view : shownById(page, "player_control_previous_button")) {
            styleButton(view, 40, 7, 1f);
        }
        for (View view : shownById(page, "player_control_next_button")) {
            styleButton(view, 40, 7, 1f);
        }
        for (String name : new String[]{"playback_queue_shuffle_button_view",
                "playback_queue_loop_button_view"}) {
            for (View view : shownById(page, name)) styleToggle(view);
        }
        positionControls(page);
        styleLyricPreview(metadata, title);
        styleSwitchPill(page, metadata, title);
        closeDeadGap(page, metadata, title);
        tightenArtistProgress(page, artist);
    }

    private static int[] locationIn(View view, View ancestor) {
        int[] viewLocation = new int[2];
        int[] ancestorLocation = new int[2];
        view.getLocationInWindow(viewLocation);
        ancestor.getLocationInWindow(ancestorLocation);
        return new int[]{viewLocation[0] - ancestorLocation[0],
                viewLocation[1] - ancestorLocation[1] + ancestor.getScrollY()};
    }

    private static void unclipAncestors(View view, View stop) {
        for (View current = view.getParent() instanceof View parent ? parent : null;
             current != null && current != stop;
             current = current.getParent() instanceof View parent ? parent : null) {
            if (current instanceof ViewGroup group) group.setClipChildren(false);
        }
        if (stop instanceof ViewGroup group) group.setClipChildren(false);
    }

    private void translateCenterTo(View page, View view, int targetCenterX, int targetCenterY) {
        snapshot(view);
        int[] location = locationIn(view, page);
        int centerX = location[0] + view.getWidth() / 2;
        int centerY = location[1] + view.getHeight() / 2;
        if (targetCenterX >= 0) view.setTranslationX(view.getTranslationX() + targetCenterX - centerX);
        if (targetCenterY >= 0) view.setTranslationY(view.getTranslationY() + targetCenterY - centerY);
        unclipAncestors(view, page);
    }

    private void positionControls(ViewGroup page) {
        View shuffle = firstShown(page, "playback_queue_shuffle_button_view");
        View previous = firstShown(page, "player_control_previous_button");
        View play = firstShown(page, "player_control_play_pause_replay_button");
        View next = firstShown(page, "player_control_next_button");
        View repeat = firstShown(page, "playback_queue_loop_button_view");
        if (play == null || page.getWidth() == 0) return;
        int[] playLocation = locationIn(play, page);
        int centerY = playLocation[1] + play.getHeight() / 2;
        final int width = page.getWidth();
        if (shuffle != null) translateCenterTo(page, shuffle, Dim.dp(36), centerY);
        if (previous != null) translateCenterTo(page, previous, width * 27 / 100, centerY);
        translateCenterTo(page, play, width / 2, -1);
        if (next != null) translateCenterTo(page, next, width * 73 / 100, centerY);
        if (repeat != null) translateCenterTo(page, repeat, width - Dim.dp(36), centerY);
    }

    @Nullable
    private View firstShown(View page, String name) {
        List<View> views = shownById(page, name);
        return views.isEmpty() ? null : views.get(0);
    }

    private void styleHeader(ViewGroup page) {
        View castContainer = findId(page, "cast_button_container");
        if (castContainer != null) {
            snapshot(castContainer);
            castContainer.setVisibility(GONE);
        }
        List<View> candidates = new ArrayList<>();
        collectHeaderCandidates(page, page, candidates);
        candidates.removeIf(view -> contextLayout != null && isDescendant(view, contextLayout)
                || nativePill != null && isDescendant(view, nativePill)
                || castContainer != null && isDescendant(view, castContainer)
                || isDescendant(view, this));
        View chevron = null;
        View menu = null;
        for (View view : candidates) {
            int[] location = locationIn(view, page);
            int centerX = location[0] + view.getWidth() / 2;
            if (centerX < page.getWidth() * 45 / 100
                    && (chevron == null || centerX < centerXOf(chevron, page))) chevron = view;
            if (centerX > page.getWidth() * 55 / 100
                    && (menu == null || centerX > centerXOf(menu, page))) menu = view;
        }
        for (View view : candidates) {
            if (view == chevron || view == menu) continue;
            int[] loc = locationIn(view, page);
            if (loc[1] < Dim.dp(48) && loc[0] > page.getWidth() * 85 / 100) {
                snapshot(view);
                view.setVisibility(GONE);
            }
        }
        final int headerCenterY = Dim.dp(64);
        if (chevron != null) translateCenterTo(page, chevron, Dim.dp(32), headerCenterY);
        if (menu != null) translateCenterTo(page, menu, page.getWidth() - Dim.dp(32), headerCenterY);
        if (contextLayout != null && contextLayout.getParent() != null
                && contextLayout.getWidth() > 0) {
            translateCenterTo(page, contextLayout, page.getWidth() / 2, headerCenterY);
        }
    }

    private int centerXOf(View view, View page) {
        return locationIn(view, page)[0] + view.getWidth() / 2;
    }

    private static boolean isDescendant(View view, View ancestor) {
        for (View current = view; current != null;
             current = current.getParent() instanceof View parent ? parent : null) {
            if (current == ancestor) return true;
        }
        return false;
    }

    private void collectHeaderCandidates(ViewGroup page, View root, List<View> out) {
        if (root != page && root.isShown() && root.isClickable()
                && root.getWidth() >= Dim.dp(20) && root.getWidth() <= Dim.dp(76)
                && root.getHeight() >= Dim.dp(20) && root.getHeight() <= Dim.dp(76)) {
            int[] location = locationIn(root, page);
            if (location[1] >= 0 && location[1] < Dim.dp(130)) out.add(root);
        }
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                collectHeaderCandidates(page, group.getChildAt(i), out);
            }
        }
    }

    private void closeDeadGap(ViewGroup page, @Nullable View metadata, @Nullable View title) {
        View pager = findId(page, "player_view_pager");
        View anchor = switchPill != null && switchPill.getVisibility() == VISIBLE ? switchPill
                : lyricPreview != null && lyricPreview.getVisibility() == VISIBLE ? lyricPreview
                : titleRow != null ? titleRow : title;
        if (pager == null || anchor == null || title == null) return;
        int artBottom = locationIn(pager, page)[1] + pager.getHeight();
        int anchorTop = locationIn(anchor, page)[1];
        int shift = anchorTop - artBottom - Dim.dp(20);
        if (Math.abs(shift) <= Dim.dp(2)) return;
        View play = firstShown(page, "player_control_play_pause_replay_button");
        View target = play == null ? metadata : commonAncestor(title, play);
        if (target == null || target == page || isDescendant(pager, target)
                || target.getHeight() > page.getHeight() * 3 / 4) {
            target = metadata;
        }
        if (target == null || target == page) return;
        snapshot(target);
        float next = target.getTranslationY() - shift;
        next = Math.max(-Dim.dp(240), Math.min(0, next));
        target.setTranslationY(next);
        unclipAncestors(target, page);
    }

    @Nullable
    private static View commonAncestor(View first, View second) {
        for (View current = first; current != null;
             current = current.getParent() instanceof View parent ? parent : null) {
            if (isDescendant(second, current)) return current;
        }
        return null;
    }

    private void styleStatusBar() {
        Activity activity = activityOf(getContext());
        if (activity == null) return;
        if (!statusBarStored) {
            statusBarStored = true;
            originalStatusColor = activity.getWindow().getStatusBarColor();
            originalSystemUiFlags = activity.getWindow().getDecorView().getSystemUiVisibility();
        }
        activity.getWindow().setStatusBarColor(Color.TRANSPARENT);
        View decor = activity.getWindow().getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private void restoreStatusBar() {
        if (!statusBarStored) return;
        Activity activity = activityOf(getContext());
        if (activity != null) {
            activity.getWindow().setStatusBarColor(originalStatusColor);
            activity.getWindow().getDecorView().setSystemUiVisibility(originalSystemUiFlags);
        }
        statusBarStored = false;
    }

    @Nullable
    private static Activity activityOf(Context context) {
        for (Context current = context; current instanceof ContextWrapper wrapper;
             current = wrapper.getBaseContext()) {
            if (current instanceof Activity activity) return activity;
        }
        return context instanceof Activity activity ? activity : null;
    }

    private void styleButton(View view, int sizeDp, int paddingDp, float alpha) {
        snapshot(view);
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null) {
            params.width = Dim.dp(sizeDp);
            params.height = Dim.dp(sizeDp);
            if (params instanceof ViewGroup.MarginLayoutParams margin) {
                margin.leftMargin = 0;
                margin.rightMargin = 0;
            }
            view.setLayoutParams(params);
        }
        final int pad = Dim.dp(paddingDp);
        view.setPadding(pad, pad, pad, pad);
        view.setAlpha(alpha);
        if (view instanceof ImageView image) image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    }

    private void styleToggle(View view) {
        styleButton(view, 48, 12, 1f);
    }

    @Nullable
    private Bitmap styleArtwork(ViewGroup page) {
        Bitmap bitmap = null;
        for (View view : shownById(page, "player_thumbnail")) {
            if (!(view instanceof ImageView image)) continue;
            snapshot(image);
            final int target = Math.min(page.getWidth() * 77 / 100, page.getHeight() * 39 / 100);
            ViewGroup.LayoutParams params = image.getLayoutParams();
            if (params != null && target > 0 && image.getParent() instanceof View parent
                    && parent.getWidth() >= target) {
                params.width = target;
                params.height = target;
                if (params instanceof ViewGroup.MarginLayoutParams margin) {
                    margin.leftMargin = margin.rightMargin = (parent.getWidth() - target) / 2;
                }
                image.setLayoutParams(params);
            }
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Dim.dp(8));
                }
            });
            image.setClipToOutline(true);
            if (bitmap == null) bitmap = bitmapOf(image.getDrawable());
        }
        View pager = findId(page, "player_view_pager");
        if (pager != null) {
            snapshot(pager);
            ViewGroup.LayoutParams pagerParams = pager.getLayoutParams();
            final int target = Math.min(page.getWidth() * 77 / 100, page.getHeight() * 39 / 100);
            if (pagerParams != null && target > 0) {
                pagerParams.height = target;
                if (pagerParams instanceof ViewGroup.MarginLayoutParams margin) {
                    margin.topMargin = Math.max(margin.topMargin, Dim.dp(8));
                }
                pager.setLayoutParams(pagerParams);
            }
            if (pager.getParent() instanceof ViewGroup pagerParent
                    && pagerParent.getChildCount() <= 2) {
                snapshot(pagerParent);
                ViewGroup.LayoutParams parentParams = pagerParent.getLayoutParams();
                if (parentParams != null && parentParams.height > target && target > 0) {
                    parentParams.height = target + Dim.dp(8);
                    pagerParent.setLayoutParams(parentParams);
                }
            }
        }
        if (pager != null && pager.getHeight() > 0) {
            int pagerTop = locationIn(pager, page)[1];
            int targetTop = Dim.dp(108);
            if (pagerTop < targetTop) {
                pager.setTranslationY(pager.getTranslationY()
                        + Math.min(Dim.dp(72), targetTop - pagerTop));
                unclipAncestors(pager, page);
            }
        }
        extractedColor = extractColor(bitmap);
        snapshot(page);
        final int top = darken(extractedColor, 0.5f);
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{top, darken(extractedColor, 0.28f), PLAYER_BASE, PLAYER_BASE});
        page.setBackground(gradient);
        return bitmap;
    }

    @Nullable
    private static Bitmap bitmapOf(@Nullable Drawable drawable) {
        if (drawable instanceof LayerDrawable layers && layers.getNumberOfLayers() > 0) {
            return bitmapOf(layers.getDrawable(layers.getNumberOfLayers() - 1));
        }
        return drawable instanceof BitmapDrawable bitmap ? bitmap.getBitmap() : null;
    }

    private int extractColor(@Nullable Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) return PLAYER_FALLBACK;
        if (bitmap == extractedFor) return extractedColor;
        try {
            Bitmap small = Bitmap.createScaledBitmap(bitmap, 24, 24, true);
            float[] bins = new float[36];
            int[] binColors = new int[36];
            long red = 0;
            long green = 0;
            long blue = 0;
            int count = 0;
            for (int x = 0; x < 24; x++) {
                for (int y = 0; y < 24; y++) {
                    int color = small.getPixel(x, y);
                    if (Color.alpha(color) < 200) continue;
                    red += Color.red(color);
                    green += Color.green(color);
                    blue += Color.blue(color);
                    count++;
                    float[] hsv = new float[3];
                    Color.colorToHSV(color, hsv);
                    if (hsv[1] < 0.25f || hsv[2] < 0.15f) continue;
                    int bin = Math.min(35, (int) (hsv[0] / 10f));
                    float weight = hsv[1] * hsv[1] * hsv[2];
                    if (weight > bins[bin]) {
                        bins[bin] = weight;
                        binColors[bin] = color;
                    }
                }
            }
            if (small != bitmap) small.recycle();
            if (count == 0) return PLAYER_FALLBACK;
            int best = -1;
            for (int i = 0; i < 36; i++) {
                if (bins[i] > 0 && (best < 0 || bins[i] > bins[best])) best = i;
            }
            extractedFor = bitmap;
            return best >= 0 ? binColors[best]
                    : Color.rgb((int) (red / count), (int) (green / count), (int) (blue / count));
        } catch (Exception ex) {
            return PLAYER_FALLBACK;
        }
    }

    private static int cardColor(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[1] < 0.15f) return 0xFF282828;
        hsv[1] = Math.max(hsv[1], 0.75f);
        hsv[2] = Math.min(Math.max(hsv[2], 0.5f), 0.62f);
        return Color.HSVToColor(hsv);
    }

    private static int darken(int color, float factor) {
        return Color.rgb((int) (Color.red(color) * factor),
                (int) (Color.green(color) * factor), (int) (Color.blue(color) * factor));
    }

    private void styleContext(ViewGroup page, @Nullable View title, @Nullable View artist,
                              @Nullable View sheet) {
        View pill = findId(page, "audio_video_switch_pill_container");
        nativePill = pill;
        String name = contextNameText(sheet, title, artist);
        if (pill == null || !(pill.getParent() instanceof ViewGroup parent)) return;
        snapshot(pill);
        pill.setVisibility(GONE);
        if (contextLayout == null) {
            Context context = getContext();
            contextLayout = new LinearLayout(context);
            contextLayout.setOrientation(VERTICAL);
            contextLayout.setGravity(Gravity.CENTER);
            TextView label = new TextView(context);
            contextLabel = label;
            label.setText(str(PREFIX + "playing_from"));
            label.setTextSize(12);
            label.setTextColor(0xFFE0E0E0);
            label.setGravity(Gravity.CENTER);
            label.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            label.setSingleLine(true);
            label.setLetterSpacing(0f);
            contextLayout.addView(label, new LinearLayout.LayoutParams(-1, -2));
            contextName = new TextView(context);
            contextName.setTextSize(14);
            contextName.setTextColor(Color.WHITE);
            contextName.setTypeface(Typeface.DEFAULT_BOLD);
            contextName.setGravity(Gravity.CENTER);
            contextName.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            contextName.setSingleLine(true);
            contextLayout.addView(contextName, new LinearLayout.LayoutParams(-1, -2));
        }
        if (contextLayout.getParent() != parent) {
            detach(contextLayout);
            ViewGroup.LayoutParams params = pill.getLayoutParams();
            ViewGroup.LayoutParams copy;
            try {
                copy = params.getClass().getConstructor(ViewGroup.LayoutParams.class)
                        .newInstance(params);
            } catch (Exception ex) {
                copy = params instanceof ViewGroup.MarginLayoutParams margin
                        ? new ViewGroup.MarginLayoutParams(margin)
                        : new ViewGroup.LayoutParams(params);
            }
            if (parent instanceof LinearLayout && copy instanceof LinearLayout.LayoutParams linear) {
                linear.width = 0;
                linear.weight = 1;
            } else {
                copy.width = ViewGroup.LayoutParams.MATCH_PARENT;
                copy.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                if (copy instanceof ViewGroup.MarginLayoutParams margin) {
                    margin.leftMargin = Dim.dp(56);
                    margin.rightMargin = Dim.dp(56);
                }
                if (copy instanceof FrameLayout.LayoutParams frame) {
                    frame.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                }
                if (copy instanceof RelativeLayout.LayoutParams relative) {
                    relative.addRule(RelativeLayout.CENTER_HORIZONTAL);
                    relative.addRule(RelativeLayout.ALIGN_PARENT_TOP);
                }
            }
            parent.addView(contextLayout, parent.indexOfChild(pill), copy);
        }
        contextLayout.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (contextLabel != null) {
                contextLabel.setSingleLine(true);
                contextLabel.setAutoSizeTextTypeUniformWithConfiguration(
                        10, 12, 1, TypedValue.COMPLEX_UNIT_SP);
            }
            contextName.setSingleLine(true);
            contextName.setAutoSizeTextTypeUniformWithConfiguration(
                    11, 14, 1, TypedValue.COMPLEX_UNIT_SP);
        }
        setText(contextName, name);
        if (contextLabel != null) {
            setText(contextLabel, name.toLowerCase().endsWith(" mix")
                    ? "Playing from Mix" : "Playing from Playlist");
        }
        contextLayout.setVisibility(name.isEmpty() ? INVISIBLE : VISIBLE);
    }

    private String contextNameText(@Nullable View sheet, @Nullable View title,
                                   @Nullable View artist) {
        if (sheet == null) return "";
        String titleText = title instanceof TextView text ? String.valueOf(text.getText()) : "";
        String artistText = artist instanceof TextView text ? String.valueOf(text.getText()) : "";
        List<TextView> texts = new ArrayList<>();
        collectTexts(sheet, texts);
        for (TextView text : texts) {
            String value = String.valueOf(text.getText()).trim();
            if (value.isEmpty() || value.length() > 60 || value.equals(titleText)
                    || value.equals(artistText) || value.equalsIgnoreCase("lyrics")
                    || value.equalsIgnoreCase("queue")
                    || value.toLowerCase().contains("up next")) continue;
            return value;
        }
        return "";
    }

    private static void collectTexts(View root, List<TextView> out) {
        if (root instanceof TextView text && text.getVisibility() == VISIBLE) out.add(text);
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectTexts(group.getChildAt(i), out);
        }
    }

    private void styleProgress(ViewGroup page) {
        List<SeekBar> bars = new ArrayList<>();
        collectSeekBars(page, bars);
        final int miniId = id("mini_player");
        for (SeekBar bar : bars) {
            if (!bar.isShown() || bar.getWidth() < page.getWidth() / 4
                    || isInside(bar, miniId)) continue;
            snapshot(bar);
            bar.setPadding(Dim.dp(10), bar.getPaddingTop(), Dim.dp(10), bar.getPaddingBottom());
            unclipAncestors(bar, page);
            ViewGroup.LayoutParams barParams = bar.getLayoutParams();
            if (barParams instanceof ViewGroup.MarginLayoutParams margin && bar.getWidth() > 0) {
                int barLeft = locationIn(bar, page)[0];
                int barRight = barLeft + bar.getWidth();
                margin.leftMargin += Dim.dp(20) - barLeft;
                margin.rightMargin += barRight - (page.getWidth() - Dim.dp(20));
                bar.setLayoutParams(barParams);
            }
            bar.setSplitTrack(false);
            bar.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x4DFFFFFF));
            bar.setSecondaryProgressTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            bar.setMinHeight(Dim.dp(4));
            bar.setMaxHeight(Dim.dp(4));
        }
        List<TextView> times = new ArrayList<>();
        collectTexts(page, times);
        times.removeIf(text -> isInside(text, miniId));
        times.removeIf(text -> !String.valueOf(text.getText()).trim()
                .matches("-?\\d+:\\d{2}(:\\d{2})?"));
        SeekBar chosenBar = chosenSeekBar(page, bars);
        if (chosenBar != null) {
            int barY = locationIn(chosenBar, page)[1];
            times.removeIf(text -> Math.abs(locationIn(text, page)[1] - barY) > Dim.dp(64));
        }
        if (times.size() < 2) return;
        int[] location = new int[2];
        times.sort((a, b) -> {
            a.getLocationInWindow(location);
            int ax = location[0];
            b.getLocationInWindow(location);
            return Integer.compare(ax, location[0]);
        });
        for (TextView time : times) {
            snapshot(time);
            time.setTextSize(12);
            time.setTextColor(0xFFD9D9D9);
        }
        // Display track duration on the right.
        TextView rightTime = times.get(times.size() - 1);
        if (VideoInformation.getVideoLength() > 0) {
            setText(rightTime, formatTime(VideoInformation.getVideoLength()));
        } else {
            setText(rightTime, String.valueOf(rightTime.getText()).trim().replace("-", ""));
        }
    }

    private static void collectSeekBars(View root, List<SeekBar> out) {
        if (root instanceof SeekBar bar) out.add(bar);
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectSeekBars(group.getChildAt(i), out);
        }
    }

    private static long parseTime(String value) {
        String[] parts = value.trim().replace("-", "").split(":");
        try {
            long total = 0;
            for (String part : parts) total = total * 60 + Long.parseLong(part);
            return total * 1000;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private static String formatTime(long ms) {
        long seconds = ms / 1000;
        long hours = seconds / 3600;
        long minutes = seconds % 3600 / 60;
        long rest = seconds % 60;
        return hours > 0
                ? hours + ":" + String.format("%02d:%02d", minutes, rest)
                : minutes + ":" + String.format("%02d", rest);
    }

    private void styleLyricPreview(@Nullable View metadata, @Nullable View title) {
        if (!Settings.PLAYER_SHOW_LYRIC_PREVIEW.get()) {
            if (lyricPreview != null) lyricPreview.setVisibility(GONE);
            return;
        }
        LinearLayout column = metadata instanceof LinearLayout layout
                && layout.getOrientation() == VERTICAL ? layout : null;
        if (column == null && titleRow != null
                && titleRow.getParent() instanceof LinearLayout layout
                && layout.getOrientation() == VERTICAL) {
            column = layout;
        }
        if (column == null || title == null) return;
        if (lyricPreview == null) {
            Context context = getContext();
            lyricPreview = new LinearLayout(context);
            lyricPreview.setOrientation(VERTICAL);
            lyricPreview.setPadding(0, 0, 0, Dim.dp(10));
            lyricCurrent = new TextView(context);
            lyricCurrent.setTextSize(20);
            lyricCurrent.setTextColor(Color.WHITE);
            lyricCurrent.setTypeface(Typeface.DEFAULT_BOLD);
            lyricPreview.addView(lyricCurrent, new LinearLayout.LayoutParams(-1, -2));
            lyricNext = new TextView(context);
            lyricNext.setTextSize(16);
            lyricNext.setTextColor(0x80FFFFFF);
            lyricNext.setSingleLine(true);
            lyricNext.setEllipsize(TextUtils.TruncateAt.END);
            lyricPreview.addView(lyricNext, new LinearLayout.LayoutParams(-1, -2));
            lyricPreview.setOnClickListener(view -> openLyrics());
        }
        if (lyricPreview.getParent() != column) {
            detach(lyricPreview);
            View anchor = titleRow != null && titleRow.getParent() == column ? titleRow : title;
            while (anchor.getParent() != null && anchor.getParent() != column
                    && anchor.getParent() instanceof View parent) {
                anchor = parent;
            }
            int index = anchor.getParent() == column ? column.indexOfChild(anchor) : 0;
            column.addView(lyricPreview, index, new LinearLayout.LayoutParams(-1, -2));
        }
        String current = "";
        String next = "";
        try {
            var manager = LyricsManager.getInstance();
            var lyrics = manager.getCurrentLyrics();
            if (lyrics != null && VideoInformation.getVideoId().equals(manager.getActiveVideoId())
                    && lyrics.synced() && !lyrics.lines().isEmpty()) {
                int index = Math.max(0, Math.min(lyrics.lines().size() - 1,
                        lyrics.indexForPosition(manager.getPositionMs(), 0)));
                current = lyrics.lines().get(index).text();
                if (index + 1 < lyrics.lines().size()) {
                    next = lyrics.lines().get(index + 1).text();
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "lyric preview failure", ex);
        }
        lyricCurrent.setSingleLine(true);
        lyricCurrent.setMaxLines(1);
        lyricCurrent.setEllipsize(TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            lyricCurrent.setAutoSizeTextTypeUniformWithConfiguration(
                    14, 20, 1, TypedValue.COMPLEX_UNIT_SP);
        }
        setText(lyricCurrent, current);
        setText(lyricNext, next);
        lyricNext.setVisibility(GONE);
        lyricPreview.setVisibility(current.isEmpty() ? GONE : VISIBLE);
    }

    private void styleSwitchPill(ViewGroup page, @Nullable View metadata, @Nullable View title) {
        if (nativePill == null) return;
        List<View> clickables = new ArrayList<>();
        collectClickables(nativePill, clickables);
        if (clickables.isEmpty()) clickables.add(nativePill);
        LinearLayout column = metadata instanceof LinearLayout layout
                && layout.getOrientation() == VERTICAL ? layout : null;
        if (column == null && titleRow != null
                && titleRow.getParent() instanceof LinearLayout layout
                && layout.getOrientation() == VERTICAL) {
            column = layout;
        }
        if (title == null) return;
        boolean videoMode = clickables.size() > 1 && (clickables.get(1).isSelected()
                || clickables.get(1).isActivated()
                || clickables.get(0).getAlpha() < 0.6f);
        View videoTarget = null;
        View audioTarget = null;
        for (View clickable : clickables) {
            String description = String.valueOf(clickable.getContentDescription())
                    .toLowerCase();
            if (description.contains("video")) videoTarget = clickable;
            if (description.contains("audio") || description.contains("song")) {
                audioTarget = clickable;
            }
            if ((description.contains("video") && (clickable.isSelected()
                    || clickable.isActivated()))) videoMode = true;
            if ((description.contains("audio") || description.contains("song"))
                    && (clickable.isSelected() || clickable.isActivated())) videoMode = false;
        }
        if (switchPill == null) {
            switchPill = new TextView(getContext());
            switchPill.setTextColor(Color.WHITE);
            switchPill.setTextSize(14);
            switchPill.setTypeface(Typeface.DEFAULT_BOLD);
            switchPill.setPadding(Dim.dp(14), Dim.dp(8), Dim.dp(14), Dim.dp(8));
            switchPill.setClickable(true);
            switchPill.setFocusable(true);
        }
        GradientDrawable pillBackground = new GradientDrawable();
        pillBackground.setCornerRadius(Dim.dp(20));
        pillBackground.setColor(0x99000000);
        switchPill.setBackground(pillBackground);
        setText(switchPill, str(PREFIX + (videoMode ? "switch_to_song" : "switch_to_video")));
        View target = videoMode
                ? audioTarget != null ? audioTarget : clickables.get(0)
                : videoTarget != null ? videoTarget
                : clickables.get(clickables.size() < 2 ? 0 : 1);
        switchPill.setOnClickListener(view -> target.performClick());
        if (column == null) {
            if (switchPill.getParent() != page
                    && (page instanceof FrameLayout || page instanceof RelativeLayout)) {
                detach(switchPill);
                ViewGroup.LayoutParams params = page instanceof FrameLayout
                        ? new FrameLayout.LayoutParams(-2, -2)
                        : new RelativeLayout.LayoutParams(-2, -2);
                page.addView(switchPill, params);
            }
            int[] titleLoc = locationIn(title, page);
            switchPill.setTranslationX(Dim.dp(20));
            switchPill.setTranslationY(Math.max(Dim.dp(120), titleLoc[1] - Dim.dp(110)));
            switchPill.bringToFront();
        } else if (switchPill.getParent() != column) {
            detach(switchPill);
            View anchor = lyricPreview != null && lyricPreview.getParent() == column
                    ? lyricPreview
                    : titleRow != null && titleRow.getParent() == column ? titleRow : title;
            while (anchor.getParent() != null && anchor.getParent() != column
                    && anchor.getParent() instanceof View parent) {
                anchor = parent;
            }
            int index = anchor.getParent() == column ? column.indexOfChild(anchor) : 0;
            // Leave the current lyric directly above the title.
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.bottomMargin = Dim.dp(12);
            column.addView(switchPill, index, params);
        }
        if (column != null && lyricPreview != null
                && lyricPreview.getParent() == column
                && switchPill.getParent() == column
                && column.indexOfChild(switchPill) > column.indexOfChild(lyricPreview)) {
            detach(switchPill);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.bottomMargin = Dim.dp(12);
            column.addView(switchPill, column.indexOfChild(lyricPreview), params);
        }
        switchPill.setVisibility(VISIBLE);
    }

    private static void collectClickables(View root, List<View> out) {
        if (root.isClickable() && root.isEnabled()) out.add(root);
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                collectClickables(group.getChildAt(i), out);
            }
        }
    }

    private static int[] windowLocation(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return location;
    }

    @Nullable
    private SeekBar chosenSeekBar(ViewGroup page, List<SeekBar> bars) {
        final int miniId = id("mini_player");
        SeekBar best = null;
        for (SeekBar candidate : bars) {
            if (candidate.isShown() && candidate.getWidth() >= page.getWidth() / 4
                    && !isInside(candidate, miniId)
                    && (best == null || candidate.getWidth() > best.getWidth())) {
                best = candidate;
            }
        }
        return best;
    }

    private void tightenArtistProgress(ViewGroup page, @Nullable View artist) {
        if (artist == null) return;
        List<SeekBar> bars = new ArrayList<>();
        collectSeekBars(page, bars);
        SeekBar bar = chosenSeekBar(page, bars);
        View play = firstShown(page, "player_control_play_pause_replay_button");
        if (bar == null || play == null) return;
        int artistBottom = windowLocation(artist)[1] + artist.getHeight();
        int barTop = windowLocation(bar)[1];
        int excess = barTop - artistBottom - Dim.dp(6);
        if (excess <= Dim.dp(4)) return;
        View target = commonAncestor(bar, play);
        if (target == null || target == page || isDescendant(artist, target)) target = bar;
        snapshot(target);
        target.setTranslationY(target.getTranslationY() - excess);
        unclipAncestors(target, page);
    }

    // Keep the actual player hierarchy intact. The sheet's coordinator is above
    // this view, so a listener on just the lyrics header cannot arbitrate drags.
    @Nullable private PlayerScroll scroll;

    private void stopScroll() {
        PlayerScroll previous = scroll;
        scroll = null;
        if (previous != null) previous.dispose();
    }

    private void openLyrics() {
        if (scroll != null) scroll.reset();
        LyricsPanelInstaller.openLyricsTab();
    }

    private void updateScroll(ViewGroup page, @Nullable View sheet, View title, View artist) {
        if (scroll != null && scroll.page != page) stopScroll();
        Activity activity = activityOf(getContext());
        if (activity == null || bottomRow == null || !bottomRow.isShown()
                || page.getWidth() > page.getHeight()) {
            stopScroll();
            return;
        }
        if (scroll == null) {
            restoreQueueDraggable();
            if (page.getScrollY() != 0 || activity.getWindow().getCallback() == null) return;
            scroll = new PlayerScroll(page, activity.getWindow());
        }
        scroll.update(sheet, title, artist);
    }

    private static int dragDirection(float dx, float dy, int slop, int offset) {
        if (Math.max(Math.abs(dx), Math.abs(dy)) <= slop) return 0;
        if (Math.abs(dx) >= Math.abs(dy) || (dy > 0 && offset == 0)) return -1;
        return 1;
    }

    private static int bounded(int value, int limit) {
        return Math.max(0, Math.min(value, limit));
    }

    private final class PlayerScroll implements Runnable {
        final ViewGroup page;
        final android.view.Window window;
        final android.view.Window.Callback original;
        final android.view.Window.Callback callback;
        final android.widget.OverScroller fling = new android.widget.OverScroller(getContext());
        final android.view.ViewConfiguration config = android.view.ViewConfiguration.get(getContext());
        final android.graphics.Rect bounds = new android.graphics.Rect();
        final LinearLayout body = new LinearLayout(getContext());
        final TextView lyricBody = new TextView(getContext());
        final TextView about = card();
        final TextView dna = card();
        final TextView artistCard = card();
        final TextView relatedLabel = card();
        final List<TextView> suggestions = new ArrayList<>();
        final TextView badge = new TextView(getContext());
        @Nullable private Drawable badgeDrawable;
        private int badgeSize;
        TextView marked;
        int artistStart;
        boolean creditsExpanded;
        Object analyzed;
        Bitmap displayedArtwork;
        String lyricStats = "";
        int lyricCount;
        long retryAt;

        private TextView card() {
            TextView view = new TextView(getContext());
            view.setTextSize(16);
            view.setTextColor(0xffdddddd);
            view.setLineSpacing(Dim.dp(3), 1);
            view.setPadding(Dim.dp(16), Dim.dp(16), Dim.dp(16), Dim.dp(16));
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(Dim.dp(16));
            shape.setColor(0xff242424);
            view.setBackground(shape);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Dim.dp(12);
            body.addView(view, lp);
            view.setVisibility(GONE);
            return view;
        }

        private void showCard(TextView view, String name, String content) {
            if (content.isEmpty()) {
                setShown(view, false);
                return;
            }
            String heading = str(PREFIX + name);
            String value = heading + "\n\n" + content;
            if (!TextUtils.equals(value, view.getText())) {
                android.text.SpannableString sp = new android.text.SpannableString(value);
                sp.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, heading.length(), 33);
                sp.setSpan(new android.text.style.RelativeSizeSpan(1.22f), 0, heading.length(), 33);
                sp.setSpan(new android.text.style.ForegroundColorSpan(Color.WHITE), 0, heading.length(), 33);
                view.setText(sp);
            }
            setShown(view, true);
        }

        private void clearBadge() {
            if (marked == null) return;
            if (badgeDrawable != null) marked.getOverlay().remove(badgeDrawable);
            badgeDrawable = null;
            badgeSize = 0;
            marked.setPaddingRelative(artistStart, marked.getPaddingTop(), marked.getPaddingEnd(),
                    marked.getPaddingBottom());
            marked = null;
        }

        private void explicitBadge(View artist, boolean explicit) {
            if (marked != artist || !explicit) clearBadge();
            if (!explicit || !(artist instanceof TextView text) || text.getHeight() <= 0) return;
            if (marked == null) {
                // Respect a badge already supplied as a leading drawable.
                if (text.getCompoundDrawablesRelative()[0] != null) return;
                marked = text;
                artistStart = text.getPaddingStart();

            }
            int side = Math.min(text.getHeight(), Dim.dp(16));
            int left = text.getLayoutDirection() == LAYOUT_DIRECTION_RTL
                    ? text.getWidth() - side - artistStart : artistStart;
            int top = (text.getHeight() - side) / 2;
            int size = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY);
            if (badgeDrawable == null || badgeSize != side) {
                if (badgeDrawable != null) text.getOverlay().remove(badgeDrawable);
                badge.measure(size, size);
                badge.layout(0, 0, side, side);
                Bitmap image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
                badge.draw(new android.graphics.Canvas(image));
                badgeDrawable = new BitmapDrawable(getResources(), image);
                badgeSize = side;
                text.getOverlay().add(badgeDrawable);
            }
            badgeDrawable.setBounds(left, top, left + side, top + side);
            if (text.getPaddingStart() != artistStart + side + Dim.dp(6)) {
                text.setPaddingRelative(artistStart + side + Dim.dp(6), text.getPaddingTop(),
                        text.getPaddingEnd(), text.getPaddingBottom());
            }
        }

        private String label(View source) {
            return source instanceof TextView tv ? tv.getText().toString().trim() : "";
        }

        private void updateCards(View title, View artist) {
            final boolean needsMetadata = Settings.PLAYER_SHOW_SONG_DETAILS.get()
                    || Settings.PLAYER_SHOW_ARTIST_DETAILS.get()
                    || Settings.PLAYER_SHOW_RELATED_TRACKS.get()
                    || Settings.PLAYER_SHOW_EXPLICIT_BADGE.get();
            PlayerDetails data = needsMetadata ? PlayerDetails.cached(track) : null;
            if (needsMetadata && data == null && PlayerDetails.videoId(track) && !VideoInformation.isLocalFile()
                    && android.os.SystemClock.elapsedRealtime() >= retryAt) {
                retryAt = android.os.SystemClock.elapsedRealtime() + 60000;
                String requested = track;
                PlayerDetails.load(requested, () -> requested.equals(VideoInformation.getVideoId()));
            }
            explicitBadge(artist, Settings.PLAYER_SHOW_EXPLICIT_BADGE.get() && data != null && data.explicit);
            String name = label(artist);
            if (name.isEmpty() && data != null) name = data.artist;
            StringBuilder details = new StringBuilder(label(title));
            if (!name.isEmpty()) details.append("\n").append(name);
            long duration = VideoInformation.getVideoLength();
            if (duration > 0) details.append("\n").append(formatTime(duration));
            if (data != null && !data.album.isEmpty()) details.append("\n").append(data.album);
            var info = app.morphe.extension.music.shared.SongDetailsRequest.getCached(track);
            if (info != null && info.uploadDate() != null)
                details.append("\n").append(str(PREFIX + "uploaded")).append("  ").append(info.uploadDate());
            if (info != null && info.viewCount() != null)
                details.append("\n").append(java.text.NumberFormat.getIntegerInstance().format(info.viewCount()))
                        .append(" ").append(str(PREFIX + "views"));
            if (data != null && !data.credits.isEmpty()) {
                details.append("\n\n").append(str(PREFIX + (creditsExpanded ? "hide_credits" : "credits")));
                if (creditsExpanded) details.append("\n").append(data.credits);
            }
            showCard(about, "about", Settings.PLAYER_SHOW_SONG_DETAILS.get() ? details.toString().trim() : "");

            var manager = LyricsManager.getInstance();
            boolean sameTrack = !TextUtils.isEmpty(track) && track.equals(manager.getActiveVideoId());
            Bitmap artwork = sameTrack ? manager.getCurrentArtworkBitmap() : null;
            if (artwork != null && artwork.isRecycled()) artwork = null;
            if (displayedArtwork != artwork) {
                displayedArtwork = artwork;
                Drawable cover = null;
                if (artwork != null) {
                    cover = new BitmapDrawable(getResources(), artwork);
                    cover.setBounds(0, 0, Dim.dp(56), Dim.dp(56));
                }
                about.setCompoundDrawablePadding(Dim.dp(12));
                about.setCompoundDrawablesRelative(null, null, cover, null);
            }
            var song = sameTrack ? manager.getCurrentLyrics() : null;
            if (analyzed != song) {
                analyzed = song;
                lyricStats = "";
                lyricCount = 0;
                if (song != null) {
                    java.util.Set<String> unique = new java.util.HashSet<>();
                    long first = -1;
                    for (var line : song.lines()) {
                        if (TextUtils.isEmpty(line.text())) continue;
                        String value = line.text().trim().toLowerCase(java.util.Locale.ROOT);
                        if (value.isEmpty()) continue;
                        if (first < 0) first = line.startTimeMs();
                        unique.add(value);
                        lyricCount++;
                    }
                    if (lyricCount > 0) {
                        lyricStats = str(PREFIX + "line_count") + "  " + lyricCount
                                + "\n" + str(PREFIX + "repeated") + "  " + (lyricCount - unique.size());
                        lyricStats += "  (" + Math.round(100f * (lyricCount - unique.size()) / lyricCount) + "%)";
                        if (song.synced() && first >= 0)
                            lyricStats += "\n" + str(PREFIX + "first_line") + "  " + formatTime(first);
                    }
                }
            }
            String stats = lyricStats;
            if (lyricCount > 0 && duration > 0)
                stats += "\n" + str(PREFIX + "density") + "  " + Math.round(60000d * lyricCount / duration);
            showCard(dna, "dna", Settings.PLAYER_SHOW_LYRIC_STATS.get() ? stats : "");

            String profile = name;
            if (data != null && !data.bio.isEmpty()) {
                String bio = data.bio;
                profile += "\n\n" + (bio.length() > 300 ? bio.substring(0, 300) + "…" : bio);
            }
            if (hasChannel(data)) profile += "\n\n" + str(PREFIX + "channel");
            showCard(artistCard, "artist", Settings.PLAYER_SHOW_ARTIST_DETAILS.get() ? profile.trim() : "");
            int count = !Settings.PLAYER_SHOW_RELATED_TRACKS.get() || data == null ? 0 : data.related.size();
            setShown(relatedLabel, count > 0);
            for (int i = 0; i < suggestions.size(); i++) {
                TextView row = suggestions.get(i);
                setShown(row, i < count);
                if (i < count) {
                    var item = data.related.get(i);
                    setText(row, item.title() + (item.artist().isEmpty() ? "" : "\n" + item.artist()));
                }
            }
        }

        private boolean hasChannel(PlayerDetails data) {
            return data != null && data.channel.matches("UC[\\w-]{22}");
        }

        private void navigate(String path) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://music.youtube.com/" + path));
                intent.setPackage(getContext().getPackageName());
                getContext().startActivity(intent);
                reset();
            } catch (android.content.ActivityNotFoundException ex) {
                Logger.printDebug(() -> "Music link unavailable");
            }
        }

        private void tapCard(float y) {
            if (!TextUtils.equals(track, VideoInformation.getVideoId())) return;
            PlayerDetails data = PlayerDetails.cached(track);
            for (int i = 0; i < body.getChildCount(); i++) {
                View child = body.getChildAt(i);
                if (child.getVisibility() != VISIBLE || y < child.getTop() || y >= child.getBottom()) continue;
                if (child == lyricBody) openLyrics();
                else if (child == about && data != null && !data.credits.isEmpty()) {
                    creditsExpanded = !creditsExpanded;
                    removeCallbacks(refresh);
                    post(refresh);
                } else if (child == artistCard && hasChannel(data)) {
                    navigate("channel/" + data.channel);
                } else if (data != null) {
                    int index = suggestions.indexOf(child);
                    if (index >= 0 && index < data.related.size())
                        navigate("watch?v=" + data.related.get(index).id());
                }
                return;
            }
        }

        final GradientDrawable fill = new GradientDrawable();
        final int[] position = new int[2];
        View sheet;
        View fixedSheet;
        float sheetTranslation;
        String track;
        int limit, offset, bodyTop, bodyLeft;
        float startX, startY;
        int startOffset;
        boolean dragging;
        android.view.VelocityTracker velocity;

        PlayerScroll(ViewGroup page, android.view.Window window) {
            this.page = page;
            this.window = window;
            original = window.getCallback();
            body.setOrientation(VERTICAL);
            body.addView(lyricBody, 0, new LinearLayout.LayoutParams(-1, -2));
            relatedLabel.setText(str(PREFIX + "related"));
            relatedLabel.setTypeface(Typeface.DEFAULT_BOLD);
            relatedLabel.setTextSize(19);
            for (int i = 0; i < 4; i++) suggestions.add(card());
            badge.setText("E");
            badge.setGravity(Gravity.CENTER);
            badge.setIncludeFontPadding(false);
            badge.setTextSize(11);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setTextColor(Color.BLACK);
            GradientDrawable badgeFill = new GradientDrawable();
            badgeFill.setColor(0xffbbbbbb);
            badgeFill.setCornerRadius(Dim.dp(3));
            badge.setBackground(badgeFill);
            lyricBody.setTextSize(21);
            lyricBody.setTextColor(Color.WHITE);
            lyricBody.setTypeface(Typeface.DEFAULT_BOLD);
            lyricBody.setLineSpacing(Dim.dp(3), 1f);
            lyricBody.setMaxLines(9);
            lyricBody.setEllipsize(TextUtils.TruncateAt.END);
            lyricBody.setPadding(Dim.dp(16), Dim.dp(8), Dim.dp(16), Dim.dp(22));
            float r = Dim.dp(18);
            fill.setCornerRadii(new float[]{0,0,0,0,r,r,r,r});
            lyricBody.setBackground(fill);
            callback = wrap(original, new java.lang.ref.WeakReference<>(this));
            window.setCallback(callback);
            page.getOverlay().add(body);
        }

        // A later window wrapper may retain this callback. Never hold a detached
        // player through that chain or replace a newer callback during teardown.
        private static android.view.Window.Callback wrap(android.view.Window.Callback delegate,
                java.lang.ref.WeakReference<PlayerScroll> owner) {
            Class<android.view.Window.Callback> type = android.view.Window.Callback.class;
            return (android.view.Window.Callback) java.lang.reflect.Proxy.newProxyInstance(
                    CompactPlayerLayoutView.class.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> {
                        PlayerScroll active = owner.get();
                        if (active != null && active == active.current()
                                && method.getName().equals("dispatchTouchEvent")
                                && active.touch((MotionEvent) args[0])) return true;
                        try {
                            return method.invoke(delegate, args);
                        } catch (java.lang.reflect.InvocationTargetException ex) {
                            throw ex.getCause();
                        }
                    });
        }

        private PlayerScroll current() { return scroll; }

        private CharSequence lines() {
            var manager = LyricsManager.getInstance();
            var lyrics = manager.getCurrentLyrics();
            if (lyrics == null || TextUtils.isEmpty(track) || !track.equals(manager.getActiveVideoId())
                    || lyrics.lines().isEmpty()) return str(PREFIX + "lyrics_open");
            int first = lyrics.synced() ? bounded(lyrics.indexForPosition(manager.getPositionMs(), 0),
                    lyrics.lines().size() - 1) : 0;
            android.text.SpannableStringBuilder result = new android.text.SpannableStringBuilder();
            int count = 0;
            for (int i = first; i < lyrics.lines().size() && count < 5; i++) {
                String line = lyrics.lines().get(i).text();
                if (TextUtils.isEmpty(line)) continue;
                if (count++ > 0) result.append('\n');
                int start = result.length();
                result.append(line);
                if (i > first && lyrics.synced()) result.setSpan(
                        new android.text.style.ForegroundColorSpan(0xAAFFFFFF), start,
                        result.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return count == 0 ? str(PREFIX + "lyrics_open") : result;
        }

        void update(@Nullable View sheet, View title, View artist) {
            if (this.sheet != sheet) {
                reset();
                this.sheet = sheet;
                fixedSheet = sheet != null && isDescendant(sheet, page)
                        && !isDescendant(bottomRow, sheet) ? sheet : null;
                if (fixedSheet != null) sheetTranslation = fixedSheet.getTranslationY();
            }
            String id = VideoInformation.getVideoId();
            if (!TextUtils.equals(track, id)) {
                reset();
                track = id;
                retryAt = 0;
                creditsExpanded = false;
                clearBadge();
            }
            if (sheetOpen()) {
                reset();
                body.setVisibility(GONE);
                return;
            }
            int width = bottomRow.getWidth();
            if (width <= 0 || bottomRow.getHeight() <= 0) return;
            body.setVisibility(VISIBLE);
            int[] row = locationIn(bottomRow, page);
            bodyLeft = row[0];
            bodyTop = row[1] + bottomRow.getHeight() - 1;
            fill.setColor(cardColor(extractedColor));
            final boolean inlineLyrics = Settings.PLAYER_SHOW_INLINE_LYRICS.get();
            setShown(lyricBody, inlineLyrics);
            if (inlineLyrics) {
                CharSequence text = lines();
                if (!TextUtils.equals(lyricBody.getText(), text)) lyricBody.setText(text);
            }
            updateCards(title, artist);
            body.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            body.layout(0, 0, width, body.getMeasuredHeight());
            int inset = page.getRootWindowInsets() == null ? 0
                    : page.getRootWindowInsets().getSystemWindowInsetBottom();
            limit = Math.max(0, bodyTop + body.getHeight() + inset + Dim.dp(20) - page.getHeight());
            move(offset);
        }

        boolean sheetOpen() {
            if (sheet == null || !sheet.isShown() || sheet.getHeight() == 0) return false;
            sheet.getLocationInWindow(position);
            int top = position[1];
            page.getLocationInWindow(position);
            return top - position[1] < page.getHeight() - Dim.dp(80);
        }

        void move(int y) {
            if (fixedSheet != null && offset == 0) sheetTranslation = fixedSheet.getTranslationY();
            offset = bounded(y, limit);
            if (fixedSheet != null) fixedSheet.setTranslationY(sheetTranslation + offset);
            page.scrollTo(page.getScrollX(), offset);
            // Overlay implementations can inherit a different scroll origin.
            // Anchor the first pixel to the measured header, including translations.
            bottomRow.getLocationInWindow(position);
            int left = position[0], top = position[1] + bottomRow.getHeight() - 1;
            body.getLocationInWindow(position);
            body.setTranslationX(body.getTranslationX() + left - position[0]);
            body.setTranslationY(body.getTranslationY() + top - position[1]);
        }

        boolean touch(MotionEvent event) {
            int action = event.getActionMasked();
            float x = event.getRawX(), y = event.getRawY();
            if (action == MotionEvent.ACTION_DOWN) {
                finish();
                if (limit <= 0 || !page.hasWindowFocus() || !page.isShown() || !bottomRow.isShown()
                        || !page.getGlobalVisibleRect(bounds) || !bounds.contains((int)x, (int)y)
                        || sheetOpen() || !PlayerPage.isFullPlayerShown(page, PlayerPage.findMiniplayer(page)))
                    return false;
                fling.forceFinished(true);
                page.removeCallbacks(this);
                startX = x;
                startY = y;
                startOffset = offset;
                velocity = android.view.VelocityTracker.obtain();
                velocity.addMovement(event);
                return false;
            }
            if (velocity == null) return false;
            if (event.getPointerCount() > 1) {
                if (!dragging) finish();
                else if (action == MotionEvent.ACTION_CANCEL) finish();
                else if (action == MotionEvent.ACTION_POINTER_UP) {
                    int remaining = event.getActionIndex() == 0 ? 1 : 0;
                    startY = event.getY(remaining) + event.getRawY() - event.getY();
                    startOffset = offset;
                    velocity.clear();
                }
                return dragging;
            }
            velocity.addMovement(event);
            if (action == MotionEvent.ACTION_MOVE && !dragging) {
                int direction = dragDirection(x - startX, y - startY, config.getScaledTouchSlop(), offset);
                if (direction < 0) finish();
                if (direction <= 0) return false;
                dragging = true;
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                try { original.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
            }
            boolean consumed = dragging;
            if (dragging && action == MotionEvent.ACTION_MOVE) {
                move(startOffset + Math.round(startY - y));
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean tapBody = !dragging && action == MotionEvent.ACTION_UP
                        && Math.abs(startX - x) <= config.getScaledTouchSlop()
                        && Math.abs(startY - y) <= config.getScaledTouchSlop();
                if (dragging && action == MotionEvent.ACTION_UP) {
                    velocity.computeCurrentVelocity(1000, config.getScaledMaximumFlingVelocity());
                    int speed = Math.round(-velocity.getYVelocity());
                    if (Math.abs(speed) >= config.getScaledMinimumFlingVelocity()) {
                        fling.fling(0, offset, 0, speed, 0, 0, 0, limit);
                        page.postOnAnimation(this);
                    }
                }
                finish();
                if (tapBody) {
                    page.getLocationOnScreen(position);
                    float top = position[1] + bodyTop - offset;
                    if (x >= position[0] + bodyLeft && x < position[0] + bodyLeft + body.getWidth()
                            && y >= top && y < top + body.getHeight()) {
                        MotionEvent cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        try { original.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
                        tapCard(y - top);
                        return true;
                    }
                }
            }
            return consumed;
        }

        public void run() {
            if (scroll == this && fling.computeScrollOffset()) {
                move(fling.getCurrY());
                page.postOnAnimation(this);
            }
        }

        void finish() {
            if (velocity != null) velocity.recycle();
            velocity = null;
            dragging = false;
        }

        void reset() {
            finish();
            page.removeCallbacks(this);
            fling.forceFinished(true);
            move(0);
        }

        void dispose() {
            reset();
            clearBadge();
            page.getOverlay().remove(body);
            if (window.getCallback() == callback) window.setCallback(original);
        }
    }

    private void clearLayout() {
        loggedPlayer = false;
        restoreQueueDraggable();
        restoreStyled();
        removePanel();
        removePlaylist();
        restoreActionBar();
        hidden.forEach(CompactPlayerLayoutView::restore);
        hidden.clear();
    }
}
