/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.music.patches;

import static app.morphe.extension.shared.StringRef.str;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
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
import app.morphe.extension.music.shared.PlayerPage;
import app.morphe.extension.music.shared.VideoInformation;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.innertube.MusicVideoActionBarElementOuterClass.ActionBarButtonState;
import app.morphe.extension.shared.innertube.MusicVideoActionBarElementOuterClass.VideoActionBarElement;
import app.morphe.extension.shared.patches.components.ByteArrayFilterGroup;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.ViewTree;

@SuppressWarnings("unused")
public final class CompactPlayerLayoutView extends View {

    private static final String PREFIX = "morphe_music_compact_player_";
    private static final int BUTTON_HEIGHT_DP = 48;
    private static final int LYRICS_HEIGHT_DP = 112;
    private static final long REFRESH_MS = 350;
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
    @Nullable private LinearLayout.LayoutParams originalTitleParams;
    @Nullable private LinearLayout lyricsCard;
    @Nullable private TextView lyricsText;

    public CompactPlayerLayoutView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    private static boolean enabled() {
        return Settings.COMPACT_PLAYER_SHARE.get() || Settings.COMPACT_PLAYER_QUEUE.get()
                || Settings.COMPACT_PLAYER_DEVICES.get() || Settings.COMPACT_PLAYER_PLAYLIST.get()
                || Settings.COMPACT_PLAYER_LYRICS.get();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!enabled()) return;
        getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        scheduleRefresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (getViewTreeObserver().isAlive()) {
            getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
        }
        removeCallbacks(refresh);
        clearLayout();
        super.onDetachedFromWindow();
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
    private static View childWithin(View child, ViewGroup parent) {
        for (View view = child; view.getParent() instanceof ViewGroup group; view = group) {
            if (group == parent) return view;
        }
        return null;
    }

    @Nullable
    private View findClickable(View root, String title) {
        if (title.isEmpty()) return null;
        return ViewTree.find(root, view -> {
            if (!view.isClickable() || !view.isEnabled()
                    || !view.isShown() && !hidden.containsKey(view)) return false;
            if (LyricsPanelInstaller.isSameTitle(title, view.getContentDescription())
                    || view instanceof TextView text
                    && LyricsPanelInstaller.isSameTitle(title, text.getText())) return true;
            var node = view.createAccessibilityNodeInfo();
            return node != null && (LyricsPanelInstaller.isSameTitle(title, node.getText())
                    || LyricsPanelInstaller.isSameTitle(title, node.getContentDescription()));
        });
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

    @Nullable
    private View findPlayback(View page) {
        View controls = findId(page, "player_controls", "player_control_buttons",
                "playback_controls", "transport_controls");
        if (controls != null) return controls;
        View button = findId(page, "play_pause_replay_button", "player_play_pause_replay_button",
                "play_pause_button", "player_play_pause_button");
        if (button != null) return button;
        return ViewTree.find(page, view -> {
            if (!view.isShown() || !view.isClickable() || view.getId() == NO_ID
                    || view.getId() == 0) return false;
            String name;
            try {
                name = getResources().getResourceEntryName(view.getId());
            } catch (android.content.res.Resources.NotFoundException ex) {
                return false;
            }
            return name.contains("play_pause") && !name.contains("mini_player");
        });
    }

    @Nullable
    private View findQueue(View page, @Nullable View tabs) {
        View button = findId(page, "queue_button", "up_next_button");
        if (button != null && button.isClickable() && button.isEnabled() && (button.isShown() || hidden.containsKey(button))) {
            return button;
        }
        if (tabs instanceof ViewGroup group && group.getChildCount() != 0) {
            return findLocalizedAction(group.getChildAt(0), "", "up_next_tab_title",
                    "queue_tab_title", "playlist_tab_title", "up_next_title", "up_next");
        }
        return null;
    }

    @Nullable
    private View findCast(View page) {
        return ViewTree.find(page, view -> view.isEnabled() && view.isClickable()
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

            View actionBar = findId(page, "video_action_bar");
            View tabs = findId(page.getRootView(), "bottom_sheet_tabbed_view");
            View title = findId(page, "title_and_artist_container", "current_song_view");
            View playback = findPlayback(page);
            ActionTitles titles = actionTitles;

            View nativeShare = null;
            View nativePlaylist = null;
            View nativeCast = null;
            View nativeQueue = null;
            if (actionBar != null && !Settings.HIDE_ACTION_BAR.get()) {
                if (Settings.COMPACT_PLAYER_SHARE.get() && !Settings.HIDE_SHARE_BUTTON.get()) {
                    nativeShare = findLocalizedAction(actionBar, titles.share(), "share", "share_button");
                }
                if (Settings.COMPACT_PLAYER_PLAYLIST.get() && !Settings.HIDE_SAVE_BUTTON.get()) {
                    nativePlaylist = findLocalizedAction(actionBar, titles.playlist(),
                            "save_to_playlist", "add_to_playlist");
                }
            }
            if (Settings.COMPACT_PLAYER_DEVICES.get() && !Settings.HIDE_CAST_BUTTON.get()) {
                nativeCast = findCast(page);
            }
            if (Settings.COMPACT_PLAYER_QUEUE.get()) nativeQueue = findQueue(page, tabs);

            final boolean currentTrack = !titles.videoId().isEmpty()
                    && titles.videoId().equals(VideoInformation.getVideoId());
            final boolean canResolve = currentTrack && (titles.shareCommand() != null
                    || titles.playlistCommand() != null) && CommandResolvers.getCommandResolvers().size() == 1;
            byte[] shareCommand = canResolve && Settings.COMPACT_PLAYER_SHARE.get()
                    && !Settings.HIDE_ACTION_BAR.get() && !Settings.HIDE_SHARE_BUTTON.get()
                    ? titles.shareCommand() : null;
            byte[] playlistCommand = canResolve && Settings.COMPACT_PLAYER_PLAYLIST.get()
                    && !Settings.HIDE_ACTION_BAR.get() && !Settings.HIDE_SAVE_BUTTON.get()
                    ? titles.playlistCommand() : null;
            final boolean wantsToolbar = nativeShare != null || shareCommand != null
                    || nativeCast != null || nativeQueue != null;
            final boolean wantsLyrics = Settings.COMPACT_PLAYER_LYRICS.get();
            boolean panelPlaced = false;
            if ((wantsToolbar || wantsLyrics) && playback != null) {
                ensurePanel();
                panelPlaced = placePanel(page, playback, actionBar, title, tabs, wantsToolbar, wantsLyrics);
            }
            if (!panelPlaced) removePanel();

            View shareSource = panelPlaced ? nativeShare : null;
            View castSource = panelPlaced ? nativeCast : null;
            View queueSource = panelPlaced ? nativeQueue : null;
            if (panelPlaced) {
                bind(share, shareSource, titles.videoId(), shareCommand);
                bind(devices, castSource, "", null);
                bind(queue, queueSource, "", null);
                setShown(toolbar, wantsToolbar);
                setShown(lyricsCard, wantsLyrics);
                if (wantsLyrics) updateLyrics();
            }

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
            View finalQueue = queueSource != null && (tabs == null
                    || !(tabs instanceof ViewGroup tabGroup) || childWithin(queueSource, tabGroup) == null)
                    ? queueSource : null;
            hidden.entrySet().removeIf(entry -> {
                View view = entry.getKey();
                if (view == finalShare || view == finalPlaylist || view == finalCast || view == finalQueue) return false;
                restore(view, entry.getValue());
                return true;
            });
            conceal(shareSource);
            conceal(playlistSource);
            conceal(castSource);
            conceal(finalQueue);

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
        toolbar.addView(devices, new LinearLayout.LayoutParams(-2, Dim.dp(BUTTON_HEIGHT_DP)));
        toolbar.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        queue = action("queue_action");
        share = action("share_action");
        toolbar.addView(queue, new LinearLayout.LayoutParams(-2, Dim.dp(BUTTON_HEIGHT_DP)));
        toolbar.addView(share, new LinearLayout.LayoutParams(-2, Dim.dp(BUTTON_HEIGHT_DP)));
        panel.addView(toolbar, new LinearLayout.LayoutParams(-1, Dim.dp(BUTTON_HEIGHT_DP)));

        lyricsCard = new LinearLayout(context);
        lyricsCard.setOrientation(LinearLayout.VERTICAL);
        lyricsCard.setPadding(Dim.dp(12), 0, Dim.dp(12), Dim.dp(8));
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(Dim.dp(12));
        background.setColor((ThemeUtils.getAppForegroundColor() & 0x00ffffff) | 0x16000000);
        lyricsCard.setBackground(background);
        TextView header = action("lyrics_action");
        header.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.setContentDescription(str(PREFIX + "lyrics_open"));
        header.setOnClickListener(view -> LyricsPanelInstaller.openLyricsTab());
        lyricsCard.addView(header, new LinearLayout.LayoutParams(-1, Dim.dp(BUTTON_HEIGHT_DP)));
        lyricsText = new TextView(context);
        lyricsText.setTextColor(ThemeUtils.getAppForegroundColor());
        lyricsText.setTextSize(15);
        lyricsText.setMaxLines(3);
        lyricsText.setEllipsize(TextUtils.TruncateAt.END);
        lyricsText.setOnClickListener(view -> LyricsPanelInstaller.openLyricsTab());
        lyricsCard.addView(lyricsText, new LinearLayout.LayoutParams(-1, -1));
        panel.addView(lyricsCard, new LinearLayout.LayoutParams(-1, Dim.dp(LYRICS_HEIGHT_DP)));
    }

    private boolean placePanel(ViewGroup page, View playback, @Nullable View actionBar,
                               @Nullable View title, @Nullable View tabs,
                               boolean showToolbar, boolean showLyrics) {
        final int height = Dim.dp((showToolbar ? BUTTON_HEIGHT_DP : 0)
                + (showLyrics ? LYRICS_HEIGHT_DP : 0));
        for (ViewParent p = playback.getParent(); p instanceof ViewGroup group; p = group.getParent()) {
            if (group instanceof LinearLayout column && column.getOrientation() == LinearLayout.VERTICAL) {
                View playbackChild = childWithin(playback, column);
                if (playbackChild == null || (title == null || childWithin(title, column) == null)
                        && (actionBar == null || childWithin(actionBar, column) == null)) continue;
                View tabChild = tabs == null ? null : childWithin(tabs, column);
                int index = column.indexOfChild(playbackChild) + 1;
                if (tabChild != null && column.indexOfChild(tabChild) < index) continue;
                if (column.getHeight() < height * 2) continue;
                if (panel.getParent() != column) {
                    detach(panel);
                    column.addView(panel, index, new LinearLayout.LayoutParams(-1, -2));
                }
                return true;
            }
            if (group == page) break;
        }

        // Fixed-size player layouts can use the free space above the native tab strip.
        Rect controls = new Rect();
        Rect bounds = new Rect();
        if (!playback.getGlobalVisibleRect(controls) || !page.getGlobalVisibleRect(bounds)) return false;
        Rect tabBounds = new Rect();
        final int bottom = tabs != null && tabs.getGlobalVisibleRect(tabBounds)
                && tabBounds.top > controls.bottom && tabBounds.top < bounds.bottom
                ? tabBounds.top : bounds.bottom;
        final int top = bottom - height;
        if (top < controls.bottom) return false;
        Rect occupied = new Rect();
        if (actionBar != null && actionBar.getGlobalVisibleRect(occupied)
                && occupied.top < bottom && occupied.bottom > top) return false;
        if (title != null && title.getGlobalVisibleRect(occupied)
                && occupied.top < bottom && occupied.bottom > top) return false;
        if (!(page instanceof FrameLayout host)) return false;
        final int y = bottom - bounds.top - height;
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, height, Gravity.TOP);
        params.topMargin = y;
        if (panel.getParent() != host) {
            detach(panel);
            host.addView(panel, params);
        } else if (panel.getLayoutParams() instanceof FrameLayout.LayoutParams current
                && (current.topMargin != y || current.height != height)) {
            panel.setLayoutParams(params);
        }
        return true;
    }

    private boolean placePlaylist(View title) {
        ViewGroup parent = title.getParent() instanceof ViewGroup group ? group : null;
        while (parent != null && !(parent instanceof LinearLayout row
                && row.getOrientation() == LinearLayout.HORIZONTAL)) {
            if (parent.getId() == id("current_song_view")) return false;
            title = parent;
            parent = parent.getParent() instanceof ViewGroup group ? group : null;
            if (parent != null && parent.getId() == id("player_page")) return false;
        }
        if (!(parent instanceof LinearLayout row)
                || row.getWidth() < Dim.dp(BUTTON_HEIGHT_DP * 3)
                || !(title.getLayoutParams() instanceof LinearLayout.LayoutParams titleParams)) return false;
        if (playlistTitle != title || playlist == null || playlist.getParent() != row) {
            removePlaylist();
            if (playlist == null) playlist = action("playlist_plus");
            playlistTitle = title;
            if (titleParams.weight == 0) {
                originalTitleParams = new LinearLayout.LayoutParams(titleParams);
                LinearLayout.LayoutParams resized = new LinearLayout.LayoutParams(titleParams);
                resized.width = 0;
                resized.weight = 1;
                title.setLayoutParams(resized);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    Dim.dp(BUTTON_HEIGHT_DP), Dim.dp(BUTTON_HEIGHT_DP));
            params.gravity = Gravity.CENTER_VERTICAL;
            row.addView(playlist, row.indexOfChild(title) + 1, params);
        }
        return true;
    }

    private TextView action(String key) {
        TextView button = new TextView(getContext());
        button.setText(str(PREFIX + key));
        button.setTextColor(ThemeUtils.getAppForegroundColor());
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

    private void updateLyrics() {
        if (!Settings.LYRICS_ENABLED.get()) {
            setText(lyricsText, str(PREFIX + "lyrics_open"));
            return;
        }
        LyricsManager manager = LyricsManager.getInstance();
        Lyrics lyrics = manager.getCurrentLyrics();
        if (!manager.hasLyrics() || lyrics == null || lyrics.isEmpty()) {
            setText(lyricsText, str(PREFIX + "lyrics_open"));
            return;
        }
        final int start = Math.max(0, lyrics.indexForPosition(manager.getPositionMs(), -1));
        StringBuilder preview = new StringBuilder();
        for (int i = start; i < lyrics.lines().size() && i < start + 3; i++) {
            LyricsLine line = lyrics.lines().get(i);
            if (line.isBG() || line.text().isBlank()) continue;
            if (preview.length() != 0) preview.append('\n');
            preview.append(line.text());
        }
        setText(lyricsText, preview.length() == 0 ? str(PREFIX + "lyrics_open") : preview.toString());
    }

    private static void setText(TextView view, CharSequence text) {
        if (!TextUtils.equals(view.getText(), text)) view.setText(text);
    }

    private static void setShown(View view, boolean shown) {
        final int visibility = shown ? VISIBLE : GONE;
        if (view.getVisibility() != visibility) view.setVisibility(visibility);
    }

    private static void bind(TextView proxy, @Nullable View source, String videoId,
                             @Nullable byte[] command) {
        final boolean available = source != null || command != null;
        setShown(proxy, available);
        proxy.setOnClickListener(!available ? null : view -> {
            try {
                if (source != null && source.isAttachedToWindow() && source.isEnabled()
                        && source.performClick()) return;
                if (command != null && !videoId.isEmpty() && videoId.equals(VideoInformation.getVideoId())) {
                    var resolvers = CommandResolvers.getCommandResolvers();
                    if (resolvers.size() == 1) resolvers.get(0).patch_resolveCommand(command);
                }
            } catch (Exception ex) {
                Logger.printException(() -> "player action failure", ex);
            }
        });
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
        detach(panel);
    }

    private void removePlaylist() {
        detach(playlist);
        if (playlistTitle != null && originalTitleParams != null
                && playlistTitle.getParent() instanceof LinearLayout) {
            playlistTitle.setLayoutParams(originalTitleParams);
        }
        playlistTitle = null;
        originalTitleParams = null;
    }

    private void clearLayout() {
        removePanel();
        removePlaylist();
        hidden.forEach(CompactPlayerLayoutView::restore);
        hidden.clear();
    }
}
