/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import static app.morphe.extension.shared.StringRef.str;

import android.content.Context;
import android.content.Intent;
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
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

import app.morphe.extension.music.patches.lyrics.LyricsManager;
import app.morphe.extension.music.patches.lyrics.model.Lyrics;
import app.morphe.extension.music.patches.lyrics.model.LyricsLine;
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
    private static final int LYRICS_HEIGHT_DP = 44;
    private static final int LYRICS_SWIPE_DP = 24;
    private static final long REFRESH_MS = 350;
    private static final int QUEUE_EXPANDED_STATE = 3;

    public interface QueueBehavior {
        void patch_setState(int state);
    }

    @Nullable
    public static Object behaviorOf(View sheet) {
        return null;
    }

    public static int queuePeekHeight(int height) {
        return Settings.COMPACT_PLAYER_QUEUE.get() ? 0 : height;
    }
    private static final ByteArrayFilterGroup ACTION_BAR_TEMPLATE = new ByteArrayFilterGroup(
            null, "video_action_bar.e");

    private record ActionTitles(String videoId, String share, String playlist, boolean saved,
                                @Nullable byte[] shareCommand, @Nullable byte[] playlistCommand) {}

    private static volatile ActionTitles actionTitles = new ActionTitles("", "", "", false, null, null);

    @Nullable
    public static byte[] captureActionTitles(@Nullable byte[] bytes) {
        try {
            if ((!Settings.COMPACT_PLAYER_SHARE.get() && !Settings.COMPACT_PLAYER_PLAYLIST.get())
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
    @Nullable private LinearLayout lyricsCard;
    @Nullable private TextView lyricsText;
    @Nullable private View collapsedActionBar;
    private int actionBarVisibility;
    private int actionBarHeight;

    public CompactPlayerLayoutView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
    }

    private static boolean enabled() {
        return Settings.COMPACT_PLAYER_SHARE.get() || Settings.COMPACT_PLAYER_QUEUE.get()
                || Settings.COMPACT_PLAYER_DEVICES.get() || Settings.COMPACT_PLAYER_PLAYLIST.get()
                || Settings.COMPACT_PLAYER_LYRICS.get() || Settings.COMPACT_PLAYER_COLLAPSE_EMPTY.get();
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
        removeCallbacks(refresh);
        post(refresh);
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

    private static boolean expandQueue(View sheet) {
        try {
            if (behaviorOf(sheet) instanceof QueueBehavior behavior) {
                behavior.patch_setState(QUEUE_EXPANDED_STATE);
                return true;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "expandQueue failure", ex);
        }
        return false;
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

            if (!loggedPlayer) {
                loggedPlayer = true;
                Logger.printDebug(() -> "Custom player layout: full player found");
            }
            View actionBar = findId(page, "video_action_bar");
            View metadata = findId(page, "current_song_view");
            View title = metadata == null ? null : findId(metadata, "title");
            View sheet = findId(page, "player_bottom_sheet");
            ActionTitles titles = actionTitles;

            View nativeShare = null;
            View nativePlaylist = null;
            View nativeCast = null;
            if (actionBar != null && !Settings.HIDE_ACTION_BAR.get()) {
                if (Settings.COMPACT_PLAYER_SHARE.get()) {
                    nativeShare = findLocalizedAction(actionBar, titles.share(), "share", "accessibility_music_share");
                }
                if (Settings.COMPACT_PLAYER_PLAYLIST.get()) {
                    nativePlaylist = findLocalizedAction(actionBar, titles.playlist(),
                            "save", "save_to_playlist", "add_to_playlist", "menu_save_to_playlist");
                }
            }
            if (Settings.COMPACT_PLAYER_DEVICES.get() && !Settings.HIDE_CAST_BUTTON.get()) {
                nativeCast = findCast(page);
            }

            final boolean currentTrack = !titles.videoId().isEmpty()
                    && titles.videoId().equals(VideoInformation.getVideoId());
            final boolean canResolve = currentTrack && (titles.shareCommand() != null
                    || titles.playlistCommand() != null) && CommandResolvers.getCommandResolvers().size() == 1;
            byte[] shareCommand = canResolve && Settings.COMPACT_PLAYER_SHARE.get()
                    ? titles.shareCommand() : null;
            byte[] playlistCommand = canResolve && Settings.COMPACT_PLAYER_PLAYLIST.get()
                    ? titles.playlistCommand() : null;
            final boolean canShare = Settings.COMPACT_PLAYER_SHARE.get()
                    && (nativeShare != null || shareCommand != null || !VideoInformation.getVideoId().isEmpty());
            final boolean canQueue = Settings.COMPACT_PLAYER_QUEUE.get() && canExpandQueue(sheet);
            final boolean wantsToolbar = canShare || nativeCast != null || canQueue;
            final boolean wantsLyrics = Settings.COMPACT_PLAYER_LYRICS.get();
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
            setShown(lyricsCard, wantsLyrics);
            setShown(this, wantsToolbar || wantsLyrics);
            if (wantsLyrics) updateLyrics();

            View playlistSource = null;
            if ((nativePlaylist != null || playlistCommand != null) && title != null && placePlaylist(title)) {
                playlistSource = nativePlaylist;
                final boolean saved = titles.saved() && currentTrack;
                setText(playlist, str(PREFIX + (saved ? "playlist_check" : "playlist_plus")));
                playlist.setContentDescription(str(PREFIX + (saved ? "playlist_saved" : "playlist_action")));
                bind(playlist, nativePlaylist, titles.videoId(), playlistCommand);
            } else {
                removePlaylist();
            }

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
        queue.setText(str(PREFIX + "queue_action"));
        share = action("share_action");
        share.setText("");
        share.setContentDescription(str(PREFIX + "share_action"));
        addIcon(share, "yt_outline_experimental_share_vd_theme_24");
        share.setCompoundDrawablePadding(0);
        toolbar.addView(queue, new LinearLayout.LayoutParams(-2, Dim.dp(BUTTON_HEIGHT_DP)));
        toolbar.addView(share, new LinearLayout.LayoutParams(-2, Dim.dp(BUTTON_HEIGHT_DP)));
        panel.addView(toolbar, new LinearLayout.LayoutParams(-1, Dim.dp(BUTTON_HEIGHT_DP)));

        lyricsCard = new LinearLayout(context);
        lyricsCard.setGravity(Gravity.CENTER_VERTICAL);
        lyricsCard.setPadding(Dim.dp(12), 0, Dim.dp(12), 0);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(Dim.dp(12));
        background.setColor(0x16ffffff);
        lyricsCard.setBackground(background);
        lyricsText = new TextView(context);
        lyricsText.setTextColor(Color.WHITE);
        lyricsText.setTextSize(14);
        lyricsText.setSingleLine(true);
        lyricsText.setEllipsize(TextUtils.TruncateAt.END);
        lyricsCard.addView(lyricsText, new LinearLayout.LayoutParams(0, -2, 1));
        TextView expand = new TextView(context);
        addIcon(expand, "yt_outline_experimental_chevron_up_vd_theme_24");
        expand.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        lyricsCard.addView(expand, new LinearLayout.LayoutParams(-2, -2));
        lyricsCard.setFocusable(true);
        lyricsCard.setContentDescription(str(PREFIX + "lyrics_gesture"));
        lyricsCard.setOnClickListener(view -> LyricsPanelInstaller.openLyricsTab());
        lyricsCard.setOnTouchListener(new OnTouchListener() {
            private float downX;
            private float downY;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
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
                        final int threshold = Dim.dp(LYRICS_SWIPE_DP);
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
        panel.addView(lyricsCard, new LinearLayout.LayoutParams(-1, Dim.dp(LYRICS_HEIGHT_DP)));
        addView(panel, new LinearLayout.LayoutParams(-1, -2));
    }

    private boolean placePlaylist(View title) {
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
            titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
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
        titleRow.addView(playlist, titleRow.indexOfChild(title) + 1, buttonParams);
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
        final int res = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, name);
        if (res == 0) return;
        Drawable icon = getContext().getDrawable(res);
        if (icon == null) return;
        icon = icon.mutate();
        icon.setTint(Color.WHITE);
        icon.setBounds(0, 0, Dim.dp(24), Dim.dp(24));
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setCompoundDrawablePadding(Dim.dp(4));
    }

    private void updateLyrics() {
        if (!Settings.LYRICS_ENABLED.get()) {
            setText(lyricsText, str(PREFIX + "lyrics_action"));
            return;
        }
        LyricsManager manager = LyricsManager.getInstance();
        Lyrics lyrics = manager.getCurrentLyrics();
        if (!manager.hasLyrics() || lyrics == null || lyrics.isEmpty()) {
            setText(lyricsText, str(PREFIX + "lyrics_action"));
            return;
        }
        final int start = Math.max(0, lyrics.indexForPosition(manager.getPositionMs(), -1));
        for (int i = start; i < lyrics.lines().size(); i++) {
            LyricsLine line = lyrics.lines().get(i);
            if (line.isBG() || line.text().isBlank()) continue;
            setText(lyricsText, line.text());
            return;
        }
        setText(lyricsText, str(PREFIX + "lyrics_action"));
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
            if (source != null && source.isAttachedToWindow() && source.isEnabled()
                    && source.performClick()) return true;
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
                titleColumn.removeView(titleRow);
                titleColumn.addView(playlistTitle, index, originalTitleParams);
            } else if (playlistTitle.getParent() instanceof LinearLayout) {
                playlistTitle.setLayoutParams(originalTitleParams);
            }
        }
        playlistTitle = null;
        originalTitleParams = null;
        titleColumn = null;
        titleRow = null;
    }

    private void clearLayout() {
        removePanel();
        removePlaylist();
        restoreActionBar();
        hidden.forEach(CompactPlayerLayoutView::restore);
        hidden.clear();
    }
}
