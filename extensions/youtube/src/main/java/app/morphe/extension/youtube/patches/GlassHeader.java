package app.morphe.extension.youtube.patches;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.settings.preference.SeekBarPreference;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.glass.GlassCapsuleDrawable;
import app.morphe.extension.youtube.settings.Settings;
import app.morphe.extension.youtube.shared.NavigationBar;
import app.morphe.extension.youtube.shared.ShortsPlayerState;

@SuppressWarnings("unused")
public final class GlassHeader {

    private static final Set<View> applied = Collections.newSetFromMap(new WeakHashMap<>());
    private static boolean lifecycleRegistered;

    private static void registerLifecycle(View view) {
        if (lifecycleRegistered) return;
        lifecycleRegistered = true;
        try {
            android.app.Application app = (android.app.Application)
                    view.getContext().getApplicationContext();
            app.registerActivityLifecycleCallbacks(
                    new android.app.Application.ActivityLifecycleCallbacks() {
                        @Override public void onActivityCreated(android.app.Activity a,
                                android.os.Bundle b) { }
                        @Override public void onActivityStarted(android.app.Activity a) { }
                        @Override public void onActivityResumed(android.app.Activity a) {
                            View decor = a.getWindow().getDecorView();
                            decor.post(() -> scanRootToolbars(decor, 0));
                            decor.postDelayed(() -> scanRootToolbars(decor, 0), 500);
                        }
                        @Override public void onActivityPaused(android.app.Activity a) { }
                        @Override public void onActivityStopped(android.app.Activity a) { }
                        @Override public void onActivitySaveInstanceState(
                                android.app.Activity a, android.os.Bundle b) { }
                        @Override public void onActivityDestroyed(android.app.Activity a) { }
                    });
        } catch (Exception ex) {
            Logger.printDebug(() -> "Glass header lifecycle failure: " + ex);
        }
    }

    private static void scanRootToolbars(View view, int depth) {
        if (depth > 24 || !view.isShown()) return;
        View root = view.getRootView();
        for (View existing : applied) {
            if (existing != view && existing.isShown() && existing.getAlpha() > 0.01f
                    && existing.getWidth() > root.getWidth() * 0.7f
                    && existing.getRootView() == root) {
                int[] existingLocation = new int[2];
                existing.getLocationOnScreen(existingLocation);
                if (existingLocation[1] <= Dim.dp(160)
                        && existingLocation[1] + existing.getHeight() > 0) {
                    return;
                }
            }
        }
        if (isToolbarClass(view)
                && view.getWidth() > root.getWidth() * 0.7f
                && view.getHeight() >= Dim.dp(40) && view.getHeight() <= Dim.dp(96)) {
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            if (location[1] <= Dim.dp(160)) {
                apply(view);
                return;
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                scanRootToolbars(group.getChildAt(i), depth + 1);
            }
        }
    }

    private static boolean isToolbarClass(View view) {
        String name = view.getClass().getSimpleName();
        return name.equals("Toolbar") || name.equals("MaterialToolbar");
    }

    public static void apply(View toolbar) {
        apply(toolbar, false);
    }

    public static void applyComments(View header) {
        apply(header, true);
    }

    private static void apply(View toolbar, boolean comments) {
        boolean enabled = comments ? Settings.FROSTED_COMMENTS_HEADER.get()
                : Settings.FROSTED_HEADER.get();
        if (toolbar == null || toolbar.getClass().getName().contains("Collapsing")
                || (!enabled && !Settings.FROSTED_COMMENTS_HEADER.get())
                || !applied.add(toolbar)) return;
        registerLifecycle(toolbar);

        HeaderHost host = new HeaderHost(toolbar);
        GlassCapsuleDrawable glass = new GlassCapsuleDrawable(toolbar, host,
                SeekBarPreference.clampToRange(Settings.FROSTED_HEADER_OPACITY) / 50f, false, 1f);
        glass.setSheenScale(SeekBarPreference.clampToRange(Settings.FROSTED_HEADER_OPACITY) / 100f);
        glass.setAppBackground(null);

        toolbar.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                if (enabled && toolbar.getBackground() != glass) {
                    toolbar.setBackground(glass);
                    glass.setAppBackground(null);
                }
                glass.updateStyle();
                host.refreshHeader();
            } catch (Exception ex) {
                Logger.printDebug(() -> "Glass header pre draw failure: " + ex);
            }
            return true;
        });
        toolbar.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> toolbar.invalidate());
        toolbar.invalidate();
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (!toolbar.isAttachedToWindow()) return;
            try {
                host.refreshHeader();
                toolbar.invalidate();
            } catch (Exception ex) {
                Logger.printDebug(() -> "Glass header poll failure: " + ex);
            }
            handler.postDelayed(poll[0], 250);
        };
        toolbar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                handler.removeCallbacks(poll[0]);
                handler.post(poll[0]);
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                handler.removeCallbacks(poll[0]);
                host.resetState();
            }
        });
        handler.post(poll[0]);
    }

    private static final class HeaderHost implements GlassCapsuleDrawable.Host {
        private final View toolbar;
        final RectF lastCapsule = new RectF();

        private final Set<View> unpinned = Collections.newSetFromMap(new WeakHashMap<>());
        private final Set<String> loggedHeaders = new HashSet<>();
        private long lastSearch;
        private boolean loggedBarClear;
        private final java.util.Map<View, long[]> stationary = new WeakHashMap<>();
        private final Set<View> commentsApplied = Collections.newSetFromMap(new WeakHashMap<>());
        private final float[] extraContent = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
        private long lastExtraSearch;
        private long lastExtraFound;
        private boolean loggedExtra;
        private final float[] lastContent = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
        private final float[] searchContent = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};

        @Override
        public float getCornerRadius(RectF capsule) {
            return capsule.height() / 2;
        }

        @Override
        public boolean drawCapsule(GlassCapsuleDrawable drawable, Canvas canvas, RectF capsule) {
            lastCapsule.set(capsule);
            return false;
        }

        void resetState() {
            stationary.clear();
            extraContent[0] = Float.POSITIVE_INFINITY;
            extraContent[1] = Float.NEGATIVE_INFINITY;
            searchContent[0] = Float.POSITIVE_INFINITY;
            searchContent[1] = Float.NEGATIVE_INFINITY;
            lastCapsule.setEmpty();
        }

        void refreshHeader() {
            clearBarBackgrounds();
            scanExtraTopBarContent();
            float[] content = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
            if (toolbar instanceof ViewGroup group) {
                collectContent(group, 0f, toolbar.getWidth(), content);
            }
            if (extraContent[1] > extraContent[0]) {
                content[0] = Math.min(content[0], extraContent[0]);
                content[1] = Math.max(content[1], extraContent[1]);
            }
            updateSearchContent();
            if (searchContent[1] > searchContent[0]) {
                content[0] = Math.min(content[0], searchContent[0]);
                content[1] = Math.max(content[1], searchContent[1]);
            }
            if (content[0] != lastContent[0] || content[1] != lastContent[1]) {
                lastContent[0] = content[0];
                lastContent[1] = content[1];
                toolbar.invalidate();
            }
            if (lastCapsule.isEmpty()) return;
            int[] toolbarLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            int capsuleTop = toolbarLocation[1] + Math.round(lastCapsule.top);
            int capsuleBottom = toolbarLocation[1] + Math.round(lastCapsule.bottom);
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastSearch < 100) return;
            lastSearch = now;
            View root = toolbar.getRootView();
            if (root != null) {
                applySettingsSubpageHeader(root);
                unpinCollapsingHeaders(root, 0);
                findStickyElements(root, capsuleTop, capsuleBottom, root.getWidth(), 0);
                applyCommentsHeader(root);
                scanToolbars(root, 0);
                updateCollapsingTitle(root, capsuleTop, capsuleBottom);
            }
        }

        // Sticky elements are never hidden, clipped or faded. Their pinning is
        // removed so they scroll off screen naturally with the content,
        // passing under the transparent oval like everything else.
        private void unpinCollapsingHeaders(View view, int depth) {
            if (depth > 24 || !view.isShown()) return;
            if (view.getClass().getName().contains("CollapsingToolbarLayout")
                    && view instanceof ViewGroup group) {
                setAppBarScrollFlags(view);
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child != toolbar && !isToolbarClass(child)) {
                        setCollapseOff(child);
                    }
                }
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    unpinCollapsingHeaders(group.getChildAt(i), depth + 1);
                }
            }
        }

        private void setCollapseOff(View view) {
            Object params = view.getLayoutParams();
            if (params == null) return;
            try {
                params.getClass().getMethod("setCollapseMode", int.class).invoke(params, 0);
                try {
                    params.getClass().getMethod("setParallaxMultiplier", float.class)
                            .invoke(params, 0f);
                } catch (Exception ignored) {
                }
                if (unpinned.add(view)) {
                    Logger.printDebug(() -> "Glass header unpinned collapsing child: "
                            + view.getClass().getName() + " id=" + view.getId());
                    if (view.getParent() instanceof View parent) parent.requestLayout();
                }
            } catch (Exception ignored) {
            }
        }

        private void setAppBarScrollFlags(View view) {
            Object params = view.getLayoutParams();
            if (params == null) return;
            try {
                int flags = (int) params.getClass().getMethod("getScrollFlags").invoke(params);
                int wanted = flags | 1 | 2;
                if (wanted != flags) {
                    params.getClass().getMethod("setScrollFlags", int.class)
                            .invoke(params, wanted);
                    if (view.getParent() instanceof View parent) parent.requestLayout();
                }
            } catch (Exception ignored) {
            }
        }

        private void unpin(View element) {
            for (View view = element; view != null && view != toolbar;
                    view = view.getParent() instanceof View v ? v : null) {
                setCollapseOff(view);
                clearStickyBehavior(view);
                if (containsToolbar(view)) break;
            }
            if (element.getTranslationY() != 0f) {
                element.setTranslationY(0f);
            }
        }

        private void clearStickyBehavior(View view) {
            Object params = view.getLayoutParams();
            if (params == null) return;
            try {
                Object behavior = params.getClass().getMethod("getBehavior").invoke(params);
                if (behavior == null) return;
                String name = behavior.getClass().getName();
                if (name.contains("Sticky") || name.contains("Pin")) {
                    params.getClass().getMethod("setBehavior",
                            behavior.getClass().getSuperclass()).invoke(params, (Object) null);
                    Logger.printDebug(() -> "Glass header cleared sticky behavior: " + name);
                }
            } catch (Exception ignored) {
            }
        }

        private void applySettingsSubpageHeader(View root) {
            int id = ResourceUtils.getIdentifier(ResourceType.ID, "morphe_search_view_container");
            View container = id == 0 ? null : root.findViewById(id);
            if (container == null || !(toolbar instanceof ViewGroup group)) return;
            TextView titleView = null;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof TextView text && text.getText() != null
                        && text.getText().length() > 0) {
                    titleView = text;
                    break;
                }
            }
            if (titleView == null) return;
            if (container.getVisibility() != View.VISIBLE) {
                container.setVisibility(View.VISIBLE);
            }
            container.bringToFront();
            blendSearchPill(container, 0);
            if (titleView.getTranslationY() != Dim.dp(64)) {
                titleView.setTranslationY(Dim.dp(64));
                titleView.setAlpha(1f);
                View content = root.findViewById(android.R.id.content);
                if (content != null && content.getPaddingTop() < Dim.dp(56)) {
                    content.setPadding(content.getPaddingLeft(), Dim.dp(56),
                            content.getPaddingRight(), content.getPaddingBottom());
                }
                toolbar.invalidate();
            }
        }

        private void updateSearchContent() {
            searchContent[0] = Float.POSITIVE_INFINITY;
            searchContent[1] = Float.NEGATIVE_INFINITY;
            View root = toolbar.getRootView();
            if (root == null) return;
            int id = ResourceUtils.getIdentifier(ResourceType.ID, "morphe_search_view_container");
            int[] toolbarLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            View container = id == 0 ? null : root.findViewById(id);
            if (container != null && container.isShown()) {
                blendSearchPill(container, 0);
                collectSearchField(container, toolbarLocation, 0);
                return;
            }
            collectTopRowSearch(root, toolbarLocation, 0);
            collectTopRowSearch(root, toolbarLocation, 0);
        }

        private void collectTopRowSearch(View view, int[] toolbarLocation, int depth) {
            if (depth > 24 || !view.isShown()) return;
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            int top = location[1] - toolbarLocation[1];
            boolean inRow = top >= -Dim.dp(4)
                    && top + view.getHeight() <= toolbar.getHeight() + Dim.dp(4)
                    && view.getWidth() > 0 && view.getHeight() > 0;
            if (inRow && (view instanceof android.widget.EditText
                    || view.getClass().getSimpleName().equals("SearchView"))) {
                float left = location[0] - toolbarLocation[0];
                searchContent[0] = Math.min(searchContent[0], left);
                searchContent[1] = Math.max(searchContent[1], left + view.getWidth());
                for (View parent = view.getParent() instanceof View v ? v : null;
                        parent != null && parent != toolbar.getRootView();
                        parent = parent.getParent() instanceof View v ? v : null) {
                    if (!(parent instanceof android.widget.EditText)) {
                        if (parent.getBackground() != null) parent.setBackground(null);
                        if (parent.getForeground() != null) parent.setForeground(null);
                    }
                    if (parent.getHeight() > toolbar.getHeight() + Dim.dp(16)) break;
                }
            } else if (inRow && searchContent[1] > searchContent[0]
                    && view.getWidth() < toolbar.getWidth() * 0.6f
                    && (view.isClickable() || isExtraTopBarControl(view))) {
                float left = location[0] - toolbarLocation[0];
                searchContent[0] = Math.min(searchContent[0], left);
                searchContent[1] = Math.max(searchContent[1], left + view.getWidth());
                if (!(view instanceof android.widget.ImageView)
                        && !(view instanceof android.widget.EditText)) {
                    if (view.getBackground() != null) view.setBackground(null);
                    if (view.getForeground() != null) view.setForeground(null);
                }
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    collectTopRowSearch(group.getChildAt(i), toolbarLocation, depth + 1);
                }
            }
        }

        private void blendSearchPill(View view, int depth) {
            if (depth > 8) return;
            if (!(view instanceof android.widget.EditText)) {
                if (view.getBackground() != null) view.setBackground(null);
                if (view.getForeground() != null) view.setForeground(null);
                view.setElevation(0f);
            }
            if (view.getClass().getSimpleName().equals("SearchView")) {
                return;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    blendSearchPill(group.getChildAt(i), depth + 1);
                }
            }
        }

        private void collectSearchField(View view, int[] toolbarLocation, int depth) {
            if (depth > 8 || !view.isShown()) return;
            if (view instanceof android.widget.EditText
                    || view.getClass().getSimpleName().equals("SearchView")) {
                int[] location = new int[2];
                view.getLocationOnScreen(location);
                int top = location[1] - toolbarLocation[1];
                if (top < toolbar.getHeight() && top + view.getHeight() > 0
                        && view.getWidth() > 0) {
                    float left = location[0] - toolbarLocation[0];
                    searchContent[0] = Math.min(searchContent[0], left);
                    searchContent[1] = Math.max(searchContent[1], left + view.getWidth());
                }
                return;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    collectSearchField(group.getChildAt(i), toolbarLocation, depth + 1);
                }
            }
        }

        private void clearBarBackgrounds() {
            if (toolbar instanceof ViewGroup group) {
                clearInnerPills(group, 0);
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child.getWidth() > toolbar.getWidth() * 0.5f
                            && child.getBackground() != null
                            && !containsEditText(child)) {
                        child.setBackground(null);
                    }
                }
            }
            int[] toolbarLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            for (View parent = toolbar.getParent() instanceof View v ? v : null; parent != null;
                    parent = parent.getParent() instanceof View v ? v : null) {
                int[] location = new int[2];
                parent.getLocationOnScreen(location);
                if (location[1] <= toolbarLocation[1] + Dim.dp(4)) {
                    clearSolidBackground(parent);
                    if (parent instanceof ViewGroup group) {
                        for (int i = 0; i < group.getChildCount(); i++) {
                            View child = group.getChildAt(i);
                            if (child != toolbar && !containsToolbar(child) && !isInsideToolbar(child)) {
                                int[] childLocation = new int[2];
                                child.getLocationOnScreen(childLocation);
                                if (childLocation[1] <= toolbarLocation[1] + Dim.dp(4)
                                        && child.getWidth() >= toolbar.getWidth() * 0.5f) {
                                    clearSolidBackground(child);
                                }
                            }
                        }
                    }
                }
            }
            View root = toolbar.getRootView();
            if (root != null) {
                if (root.getBackground() != null) root.setBackground(null);
                for (String name : new String[]{"appbar_layout", "toolbar_container",
                        "collapsing_header_container", "frosted_top_bar_backdrop",
                        "frosted_top_bar_backdrop_stub", "leading_accessories_container"}) {
                    int id = ResourceUtils.getIdentifier(ResourceType.ID, name);
                    View bar = id == 0 ? null : root.findViewById(id);
                    if (bar != null && bar != toolbar && !isInsideToolbar(bar)) {
                        int[] location = new int[2];
                        bar.getLocationOnScreen(location);
                        if (location[1] <= toolbarLocation[1] + Dim.dp(4)) {
                            clearSolidBackground(bar);
                        }
                    }
                }
            }
        }

        private void clearInnerPills(ViewGroup parent, int depth) {
            if (depth > 8) return;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (!(child instanceof android.widget.ImageView)
                        && !(child instanceof android.widget.EditText)) {
                    if (child.getBackground() != null) child.setBackground(null);
                    if (child.getForeground() != null) child.setForeground(null);
                    child.setElevation(0f);
                }
                if (child instanceof ViewGroup group) clearInnerPills(group, depth + 1);
            }
        }

        private void clearSolidBackground(View view) {
            if (view instanceof android.widget.EditText) return;
            Drawable background = view.getBackground();
            boolean solid = background instanceof ColorDrawable color
                    ? Color.alpha(color.getColor()) > 0
                    : background != null && background.getOpacity() != PixelFormat.TRANSPARENT;
            if (solid || view.getForeground() != null) {
                view.setBackground(null);
                view.setForeground(null);
                view.setElevation(0f);
                view.setStateListAnimator(null);
                if (!loggedBarClear) {
                    loggedBarClear = true;
                    Logger.printDebug(() -> "Glass header cleared bar background: "
                            + view.getClass().getName() + " id=" + view.getId()
                            + " bg=" + background.getClass().getName());
                }
            }
        }

        private void scanExtraTopBarContent() {
            if (!ShortsPlayerState.isOpen()) {
                if (extraContent[1] > extraContent[0]) {
                    extraContent[0] = Float.POSITIVE_INFINITY;
                    extraContent[1] = Float.NEGATIVE_INFINITY;
                    toolbar.invalidate();
                }
                return;
            }
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastExtraSearch < 50) return;
            lastExtraSearch = now;
            float[] found = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
            int[] toolbarLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            View root = toolbar.getRootView();
            if (root != null) {
                scanExtraTopBarContent(root, toolbarLocation, found, 0);
            }
            if (found[1] > found[0]) {
                lastExtraFound = now;
            } else if (extraContent[1] > extraContent[0]
                    && now - lastExtraFound < 3000) {
                return;
            }
            boolean changed = found[0] != extraContent[0] || found[1] != extraContent[1];
            extraContent[0] = found[0];
            extraContent[1] = found[1];
            if (changed) {
                if (found[1] > found[0] && !loggedExtra) {
                    loggedExtra = true;
                    Logger.printDebug(() -> "Glass header extra top bar content: "
                            + found[0] + " to " + found[1]);
                }
                toolbar.invalidate();
            }
        }

        private void scanExtraTopBarContent(View view, int[] toolbarLocation, float[] found, int depth) {
            if (depth > 24 || view == toolbar || !view.isShown()) return;
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            int top = location[1] - toolbarLocation[1];
            int bottom = top + view.getHeight();
            if (top >= -Dim.dp(4) && bottom <= toolbar.getHeight() + Dim.dp(4)
                    && view.getWidth() > 0 && view.getWidth() < toolbar.getWidth() * 0.6f
                    && view.getHeight() > 0 && isExtraTopBarControl(view)) {
                float left = location[0] - toolbarLocation[0];
                found[0] = Math.min(found[0], left);
                found[1] = Math.max(found[1], left + view.getWidth());
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    scanExtraTopBarContent(group.getChildAt(i), toolbarLocation, found, depth + 1);
                }
            }
        }

        private boolean isExtraTopBarControl(View view) {
            CharSequence description = view.getContentDescription();
            if (description != null && isExtraTopBarText(description.toString())) return true;
            if (view instanceof TextView text && text.getText() != null
                    && isExtraTopBarText(text.getText().toString())) return true;
            return view.isClickable() && view.getWidth() <= Dim.dp(96)
                    && view.getHeight() <= Dim.dp(96);
        }

        private boolean isExtraTopBarText(String text) {
            String trimmed = text.trim();
            return trimmed.equals("Shorts") || trimmed.equals("Mute") || trimmed.equals("Unmute")
                    || trimmed.equals("Search") || trimmed.equals("More options")
                    || trimmed.equals("Back") || trimmed.equals("Navigate up");
        }

        @Nullable
        private void findStickyElements(View view, int capsuleTop, int capsuleBottom,
                                       int rootWidth, int depth) {
            if (depth > 24 || view == toolbar || !view.isShown()
                    || isInsideToolbar(view)) return;
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            boolean overlaps = location[1] < capsuleBottom
                    && location[1] + view.getHeight() > capsuleTop;
            if (!containsToolbar(view) && overlaps && !isProtectedOverlay(view)
                    && !containsRecycler(view, 0)
                    && view.getWidth() > rootWidth * 0.5f
                    && view.getHeight() > Dim.dp(24) && view.getHeight() < Dim.dp(360)
                    && isStationary(view, location[1])) {
                View target = stickyTarget(view, rootWidth);
                unpin(target);
                String key = target.getClass().getName() + ":" + target.getId()
                        + ":" + target.getWidth() + "x" + target.getHeight();
                if (loggedHeaders.add(key)) {
                    Logger.printDebug(() -> "Glass header unpinning sticky element: " + key
                            + " desc=" + target.getContentDescription()
                            + " top=" + location[1] + " capsuleBottom=" + capsuleBottom);
                }
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    findStickyElements(group.getChildAt(i), capsuleTop, capsuleBottom,
                            rootWidth, depth + 1);
                }
            }
        }

        private boolean isStationary(View view, int top) {
            long now = android.os.SystemClock.uptimeMillis();
            long[] state = stationary.get(view);
            if (state == null || Math.abs(state[0] - top) > 2) {
                stationary.put(view, new long[]{top, now});
                return false;
            }
            return now - state[1] >= 100;
        }

        private void applyCommentsHeader(View view) {
            applyCommentsHeader(view, 0);
        }

        private void applyCommentsHeader(View view, int depth) {
            if (depth > 24 || view == toolbar || !view.isShown()
                    || isInsideToolbar(view) || commentsApplied.contains(view)) return;
            if (view.getWidth() > toolbar.getWidth() * 0.7f
                    && view.getHeight() >= Dim.dp(40) && view.getHeight() <= Dim.dp(96)
                    && !isInsideRecycler(view)
                    && hasCommentsHeaderText(view)) {
                commentsApplied.add(view);
                GlassHeader.applyComments(view);
                Logger.printDebug(() -> "Glass header comments header: "
                        + view.getClass().getName() + " id=" + view.getId());
                return;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    applyCommentsHeader(group.getChildAt(i), depth + 1);
                }
            }
        }

        private boolean hasCommentsHeaderText(View view) {
            if (hasCommentsHeaderText(view, 0)) return true;
            AccessibilityNodeInfo node = null;
            try {
                node = view.createAccessibilityNodeInfo();
                return node != null && hasCommentsHeaderText(node, 0);
            } catch (Exception ex) {
                return false;
            } finally {
            }
        }

        private boolean hasCommentsHeaderText(AccessibilityNodeInfo node, int depth) {
            if (depth > 6) return false;
            CharSequence text = node.getText();
            if (text != null && text.toString().trim().startsWith("Comments")) return true;
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    boolean found = hasCommentsHeaderText(child, depth + 1);
                    if (found) return true;
                }
            }
            return false;
        }

        private boolean hasCommentsHeaderText(View view, int depth) {
            if (depth > 8) return false;
            if (view instanceof TextView text && text.getText() != null
                    && text.getText().toString().trim().matches("Comments\\s+\\d.*")) {
                return true;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (hasCommentsHeaderText(group.getChildAt(i), depth + 1)) return true;
                }
            }
            return false;
        }

        private void scanToolbars(View view, int depth) {
            if (depth > 24 || !view.isShown()) return;
            if (view != toolbar && !isInsideToolbar(view)
                    && isToolbarClass(view)
                    && view.getWidth() > toolbar.getWidth() * 0.7f
                    && view.getHeight() >= Dim.dp(40) && view.getHeight() <= Dim.dp(96)) {
                int[] location = new int[2];
                view.getLocationOnScreen(location);
                int[] toolbarLocation = new int[2];
                toolbar.getLocationOnScreen(toolbarLocation);
                if (location[1] <= Dim.dp(160)
                        && (!toolbar.isShown() || toolbarLocation[1] > Dim.dp(160)
                        || toolbar.getAlpha() <= 0.01f)) {
                    GlassHeader.apply(view);
                }
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    scanToolbars(group.getChildAt(i), depth + 1);
                }
            }
        }

        private void updateCollapsingTitle(View root, int capsuleTop, int capsuleBottom) {
            int searchId = ResourceUtils.getIdentifier(ResourceType.ID, "morphe_search_view_container");
            if (searchId != 0 && root.findViewById(searchId) != null) return;
            String title = toolbarTitle();
            if (title == null || title.isEmpty()) return;
            int[] bigTop = {Integer.MAX_VALUE};
            findBigTitle(root, title, bigTop, 0);
            boolean bigVisibleBelow = bigTop[0] != Integer.MAX_VALUE
                    && bigTop[0] > capsuleBottom - Dim.dp(8);
            if (toolbar instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child instanceof TextView text && text.getText() != null
                            && text.getText().toString().trim().equals(title)) {
                        float target = bigVisibleBelow ? 0f : 1f;
                        if (child.getAlpha() != target) child.setAlpha(target);
                    }
                }
            }
        }

        private void findBigTitle(View view, String title, int[] bigTop, int depth) {
            if (depth > 24 || view == toolbar || !view.isShown()
                    || isInsideToolbar(view) || containsToolbar(view)) return;
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            if (view.getWidth() > toolbar.getWidth() * 0.5f
                    && view.getHeight() > Dim.dp(24) && view.getHeight() < Dim.dp(120)
                    && location[1] < bigTop[0]
                    && hasExactText(view, title)) {
                if (view.getAlpha() == 0f) view.setAlpha(1f);
                bigTop[0] = location[1];
                return;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    findBigTitle(group.getChildAt(i), title, bigTop, depth + 1);
                }
            }
        }

        private String toolbarTitle() {
            if (!(toolbar instanceof ViewGroup group)) return null;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof TextView text && text.getText() != null
                        && text.getVisibility() == View.VISIBLE) {
                    String value = text.getText().toString().trim();
                    if (!value.isEmpty() && !value.equals("YouTube")) return value;
                }
            }
            return null;
        }

        private boolean hasExactText(View view, String title) {
            if (view instanceof TextView text && text.getText() != null
                    && text.getText().toString().trim().equals(title)) return true;
            AccessibilityNodeInfo node = null;
            try {
                node = view.createAccessibilityNodeInfo();
                return node != null && hasExactText(node, title, 0);
            } catch (Exception ex) {
                return false;
            } finally {
            }
        }

        private boolean hasExactText(AccessibilityNodeInfo node, String title, int depth) {
            if (depth > 6) return false;
            CharSequence text = node.getText();
            if (text != null && text.toString().trim().equals(title)) return true;
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    boolean found = hasExactText(child, title, depth + 1);
                    if (found) return true;
                }
            }
            return false;
        }

        private boolean containsRecycler(View view, int depth) {
            if (depth > 6) return false;
            if (view.getClass().getName().contains("RecyclerView")) return true;
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (containsRecycler(group.getChildAt(i), depth + 1)) return true;
                }
            }
            return false;
        }

        private boolean isInsideRecycler(View view) {
            for (View parent = view.getParent() instanceof View v ? v : null; parent != null;
                    parent = parent.getParent() instanceof View v ? v : null) {
                if (parent.getClass().getName().contains("RecyclerView")) return true;
            }
            return false;
        }

        private boolean containsEditText(View view) {
            if (view instanceof android.widget.EditText) return true;
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (containsEditText(group.getChildAt(i))) return true;
                }
            }
            return false;
        }

        private boolean isProtectedOverlay(View view) {
            if (containsEditText(view)) return true;
            return containsTopBarControl(view, 0);
        }

        private boolean containsTopBarControl(View view, int depth) {
            if (depth > 12 || !view.isShown()) return false;
            CharSequence description = view.getContentDescription();
            if (description != null && isExtraTopBarText(description.toString())) return true;
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (containsTopBarControl(group.getChildAt(i), depth + 1)) return true;
                }
            }
            return false;
        }

        private View stickyTarget(View view, int rootWidth) {
            View target = view;
            for (View parent = view.getParent() instanceof View v ? v : null; parent != null;
                    parent = parent.getParent() instanceof View v ? v : null) {
                if (containsToolbar(parent) || isInsideToolbar(parent)
                        || parent.getWidth() <= rootWidth * 0.5f
                        || parent.getHeight() > Dim.dp(96) || parent.getHeight() <= 0) {
                    break;
                }
                target = parent;
            }
            return target;
        }

        private boolean containsToolbar(View view) {
            for (View parent = toolbar.getParent() instanceof View v ? v : null; parent != null;
                    parent = parent.getParent() instanceof View v ? v : null) {
                if (parent == view) return true;
            }
            return false;
        }

        private boolean isInsideToolbar(View view) {
            for (View parent = view.getParent() instanceof View v ? v : null; parent != null;
                    parent = parent.getParent() instanceof View v ? v : null) {
                if (parent == toolbar) return true;
            }
            return false;
        }

        private boolean hasChannelHeaderText(View view) {
            if (hasChannelHeaderText(view, 0)) return true;
            AccessibilityNodeInfo node = null;
            try {
                node = view.createAccessibilityNodeInfo();
                return node != null && hasChannelHeaderText(node, 0);
            } catch (Exception ex) {
                return false;
            } finally {
            }
        }

        private boolean hasChannelHeaderText(AccessibilityNodeInfo node, int depth) {
            if (depth > 6) return false;
            CharSequence text = node.getText();
            if (text != null && isChannelHeaderText(text.toString())) return true;
            CharSequence description = node.getContentDescription();
            if (description != null && isChannelHeaderText(description.toString())) return true;
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    boolean found = hasChannelHeaderText(child, depth + 1);
                    if (found) return true;
                }
            }
            return false;
        }

        private boolean hasChannelHeaderText(View view, int depth) {
            if (depth > 12) return false;
            CharSequence description = view.getContentDescription();
            if (description != null && isChannelHeaderText(description.toString())) return true;
            if (view instanceof TextView text && text.getText() != null
                    && isChannelHeaderText(text.getText().toString())) {
                return true;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (hasChannelHeaderText(group.getChildAt(i), depth + 1)) return true;
                }
            }
            return false;
        }

        private boolean isChannelHeaderText(String text) {
            String trimmed = text.trim();
            return trimmed.startsWith("@") || trimmed.equals("View channel");
        }

        HeaderHost(View toolbar) {
            this.toolbar = toolbar;
        }

        @Override
        public void getCapsule(Rect bounds, RectF capsule) {
            float vertical = Dim.dp(2);
            float[] content = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
            if (toolbar instanceof ViewGroup group) {
                collectContent(group, 0f, bounds.width(), content);
            }
            if (extraContent[1] > extraContent[0]) {
                content[0] = Math.min(content[0], extraContent[0]);
                content[1] = Math.max(content[1], extraContent[1]);
            }
            if (searchContent[1] > searchContent[0]) {
                content[0] = Math.min(content[0], searchContent[0]);
                content[1] = Math.max(content[1], searchContent[1]);
            }
            if (content[1] <= content[0]) {
                capsule.setEmpty();
                return;
            }
            float padding = Dim.dp(10);
            float edge = Dim.dp(4);
            float left = Math.max(bounds.left + edge, bounds.left + content[0] - padding);
            float right = Math.min(bounds.right - edge, bounds.left + content[1] + padding);
            float height = Math.min(bounds.height(), Dim.dp(64)) - 2 * vertical;
            if (right - left < height) {
                float center = (left + right) / 2;
                left = Math.max(bounds.left + edge, center - height / 2);
                right = Math.min(bounds.right - edge, left + height);
                left = Math.max(bounds.left + edge, right - height);
            }
            capsule.set(left, bounds.top + vertical, right, bounds.top + vertical + height);
        }

        private void collectContent(ViewGroup parent, float offset, float toolbarWidth, float[] content) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0.01f
                        || child.getTranslationY() > Dim.dp(16)
                        || child.getWidth() <= 0 || child.getHeight() <= 0) {
                    continue;
                }
                float left = offset + child.getLeft() + child.getTranslationX();
                float right = left + child.getWidth();
                if (right <= 0 || left >= toolbarWidth) continue;
                if (child instanceof ViewGroup group && group.getChildCount() > 0) {
                    float[] inner = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
                    collectContent(group, left, toolbarWidth, inner);
                    if (inner[1] > inner[0]) {
                        content[0] = Math.min(content[0], inner[0]);
                        content[1] = Math.max(content[1], inner[1]);
                        if (child.getWidth() <= toolbarWidth * 0.6f
                                && (child.isClickable() || child.getBackground() != null
                                || child.getContentDescription() != null)) {
                            content[0] = Math.min(content[0], left);
                            content[1] = Math.max(content[1], right);
                        }
                        continue;
                    }
                    if (!isContentLeaf(child)
                            && child.getWidth() > toolbarWidth * 0.6f) continue;
                } else if (!isContentLeaf(child)) {
                    continue;
                }
                if (child.getWidth() >= toolbarWidth * 0.98f) continue;
                content[0] = Math.min(content[0], left);
                content[1] = Math.max(content[1], right);
            }
        }

        private boolean isContentLeaf(View view) {
            if (view.getContentDescription() != null
                    && view.getContentDescription().length() > 0) return true;
            if (view instanceof TextView text) {
                return text.getText() != null && text.getText().length() > 0;
            }
            if (view instanceof android.widget.ImageView image) {
                return image.getDrawable() != null;
            }
            return view.isClickable() || view.getBackground() != null;
        }

        @Nullable
        @Override
        public View getSelectedTabView() {
            return null;
        }

    }

    private GlassHeader() {
    }
}
