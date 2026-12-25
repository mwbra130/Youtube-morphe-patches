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
import java.util.Iterator;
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
    private static long lastGlobalHeavyScan;
    private static boolean dumpViewChannelDone;
    private static boolean dumpSettingsDone;
    private static boolean dumpOverlayDone;
    private static long viewChannelStationarySince;
    private static int viewChannelLastTop = Integer.MIN_VALUE;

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
                || !enabled || !applied.add(toolbar)) return;
        registerLifecycle(toolbar);

        HeaderHost host = new HeaderHost(toolbar);
        GlassCapsuleDrawable glass = new GlassCapsuleDrawable(toolbar, host,
                SeekBarPreference.clampToRange(Settings.FROSTED_HEADER_OPACITY) / 50f, false, 1f);
        glass.setSheenScale(SeekBarPreference.clampToRange(Settings.FROSTED_HEADER_OPACITY) / 100f);
        glass.setAppBackground(null);

        toolbar.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                if (toolbar.getBackground() != glass) {
                    toolbar.setBackground(glass);
                    glass.setAppBackground(null);
                }
                glass.updateStyle();
                host.clipPinnedHeader();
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
                host.clipPinnedHeader();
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

        private final Set<View> clippedHeaders = Collections.newSetFromMap(new WeakHashMap<>());
        private final Set<String> loggedHeaders = new HashSet<>();
        private long lastSearch;
        private boolean loggedBarClear;
        private boolean loggedNoMatch;
        private final java.util.Map<View, long[]> stationary = new WeakHashMap<>();
        private final java.util.Map<View, Float> clipProgress = new WeakHashMap<>();
        private long lastClipFrame;
        private final Set<View> commentsApplied = Collections.newSetFromMap(new WeakHashMap<>());
        private final float[] extraContent = {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
        private long lastExtraSearch;
        private long lastSearchContent;
        private long lastDumpCheck;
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

        private final Set<View> unpinnedCollapsing = Collections.newSetFromMap(new WeakHashMap<>());
        private void unpinCollapsingHeaders(View view, int depth) {
            if (depth > 24 || !view.isShown()) return;
            if (view.getClass().getName().contains("CollapsingToolbarLayout")
                    && view instanceof ViewGroup group) {
                boolean changed = false;
                try {
                    Object params = view.getLayoutParams();
                    if (params != null) {
                        int flags = (int) params.getClass().getMethod("getScrollFlags").invoke(params);
                        int wanted = flags | 1 | 2;
                        if (wanted != flags) {
                            params.getClass().getMethod("setScrollFlags", int.class)
                                    .invoke(params, wanted);
                            changed = true;
                        }
                    }
                } catch (Exception ignored) {
                }
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child == toolbar || isToolbarClass(child)) continue;
                    try {
                        Object params = child.getLayoutParams();
                        if (params == null) continue;
                        int mode = (int) params.getClass().getMethod("getCollapseMode")
                                .invoke(params);
                        if (mode != 0) {
                            params.getClass().getMethod("setCollapseMode", int.class)
                                    .invoke(params, 0);
                            changed = true;
                        }
                        try {
                            params.getClass().getMethod("setParallaxMultiplier", float.class)
                                    .invoke(params, 0f);
                        } catch (Exception ignored) {
                        }
                    } catch (Exception ignored) {
                    }
                }
                if (view.getMinimumHeight() != 0) {
                    view.setMinimumHeight(0);
                    changed = true;
                }
                for (View ancestor = view; ancestor != null;
                        ancestor = ancestor.getParent() instanceof View v ? v : null) {
                    if (ancestor instanceof ViewGroup ancestorGroup
                            && ancestorGroup.getClipChildren()) {
                        ancestorGroup.setClipChildren(false);
                        ancestorGroup.setClipToPadding(false);
                    }
                    String ancestorName = ancestor.getClass().getName();
                    if (ancestorName.contains("CoordinatorLayout")) break;
                }
                if (changed) {
                    Logger.printDebug(() -> "Glass header unpinned collapsing header");
                    if (view.getParent() instanceof View parent) parent.requestLayout();
                }
                return;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    unpinCollapsingHeaders(group.getChildAt(i), depth + 1);
                }
            }
        }

        private final Set<View> overlayPadded = Collections.newSetFromMap(new WeakHashMap<>());
        private int overlayTopApplied = -1;
        private String overlayState = "none";
        private boolean diagnosticDone;

        private void applyFloatingOverlay() {
            View root = toolbar.getRootView();
            if (root == null) return;
            int[] toolbarLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            int toolbarBottom = toolbarLocation[1] + toolbar.getHeight();
            int contentsId = ResourceUtils.getIdentifier(ResourceType.ID,
                    "pane_fragment_contents");
            View contents = contentsId == 0 ? null : root.findViewById(contentsId);
            if (contents != null && contents.isShown()
                    && contents.getParent() instanceof View coordinator) {
                int[] coordinatorLocation = new int[2];
                coordinator.getLocationOnScreen(coordinatorLocation);
                int overlayTop = Math.max(0, toolbarBottom - coordinatorLocation[1]);
                if (!diagnosticDone) {
                    diagnosticDone = true;
                    runOverlayDiagnostic(root, contents, coordinator, overlayTop);
                }
                overlayTopApplied = overlayTop;
                padScrollingContent(contents, overlayTopApplied, 0);
            }
            int fragmentsId = ResourceUtils.getIdentifier(ResourceType.ID,
                    "morphe_settings_fragments");
            View fragments = fragmentsId == 0 ? null : root.findViewById(fragmentsId);
            if (fragments != null && fragments.isShown()
                    && fragments.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margin) {
                int wanted = -toolbar.getHeight();
                if (margin.topMargin != wanted) {
                    margin.topMargin = wanted;
                    fragments.setLayoutParams(margin);
                }
                if (fragments.getBackground() == null) {
                    fragments.setBackground(new ColorDrawable(themeBackgroundColor()));
                }
                padScrollingContent(fragments, toolbar.getHeight(), 0);
                int parentId = ResourceUtils.getIdentifier(ResourceType.ID,
                        "morphe_toolbar_parent");
                View barParent = parentId == 0 ? null : root.findViewById(parentId);
                if (barParent != null) {
                    barParent.bringToFront();
                    barParent.setElevation(8f);
                }
                overlayState = "settings topMargin=" + margin.topMargin
                        + " fragmentsTop=" + fragments.getTop()
                        + " fragmentsElev=" + fragments.getElevation()
                        + " barElev=" + (barParent == null ? -1
                        : barParent.getElevation())
                        + " barFront=" + (barParent != null);
            }
            if (!dumpOverlayDone && !"none".equals(overlayState)) {
                dumpOverlayDone = true;
                root.postDelayed(() -> writeDump("overlay"), 1500);
            }
        }


        private void runOverlayDiagnostic(View root, View contents,
                View coordinator, int overlayTop) {
            StringBuilder info = new StringBuilder("DIAG children:");
            if (coordinator instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    info.append(" [").append(i).append("] ")
                            .append(child.getClass().getSimpleName())
                            .append(" top=").append(child.getTop())
                            .append(" h=").append(child.getHeight())
                            .append(" elev=").append(child.getElevation());
                    try {
                        Object behavior = behaviorOf(child.getLayoutParams());
                        info.append(" behavior=").append(behavior == null ? "null"
                                : behavior.getClass().getName());
                        if (behavior != null) {
                            for (Class<?> type = behavior.getClass(); type != null;
                                    type = type.getSuperclass()) {
                                for (java.lang.reflect.Field field
                                        : type.getDeclaredFields()) {
                                    if (field.getType() == int.class
                                            && !java.lang.reflect.Modifier.isStatic(
                                            field.getModifiers())) {
                                        field.setAccessible(true);
                                        info.append(" ").append(type.getSimpleName())
                                                .append(".").append(field.getName())
                                                .append("=").append(field.getInt(behavior));
                                    }
                                }
                            }
                        }
                    } catch (Exception ex) {
                        info.append(" behaviorErr=").append(ex);
                    }
                }
            }
            overlayState = info.toString();
            root.postDelayed(() -> writeDump("overlay-diag0-before"), 300);
            root.postDelayed(() -> {
                try {
                    Object behavior = behaviorOf(contents.getLayoutParams());
                    java.lang.reflect.Field field = overlayTopField(behavior);
                    field.setInt(behavior, overlayTop * 2);
                    coordinator.requestLayout();
                    overlayState = "DIAG stage1 overlayTop=" + (overlayTop * 2)
                            + " contentsTopBeforeLayout=" + contents.getTop();
                } catch (Exception ex) {
                    overlayState = "DIAG stage1 failure " + ex;
                }
                root.postDelayed(() -> {
                    overlayState += " contentsTopAfter=" + contents.getTop();
                    writeDump("overlay-diag1-double");
                }, 600);
            }, 1200);
            root.postDelayed(() -> {
                try {
                    java.lang.reflect.Field behaviorField =
                            behaviorFieldOf(contents.getLayoutParams());
                    if (behaviorField != null) {
                        behaviorField.set(contents.getLayoutParams(), null);
                    }
                    if (contents.getLayoutParams()
                            instanceof ViewGroup.MarginLayoutParams margin) {
                        margin.topMargin = 0;
                    }
                    int appbarId = ResourceUtils.getIdentifier(ResourceType.ID,
                            "appbar_layout");
                    View appbar = appbarId == 0 ? null : root.findViewById(appbarId);
                    if (appbar != null && appbar.getParent() == coordinator) {
                        appbar.bringToFront();
                        appbar.setElevation(8f);
                    }
                    coordinator.requestLayout();
                    overlayState = "DIAG stage2 behavior=null topMargin=0";
                } catch (Exception ex) {
                    overlayState = "DIAG stage2 failure " + ex;
                }
                root.postDelayed(() -> {
                    overlayState += " contentsTopAfter=" + contents.getTop();
                    writeDump("overlay-diag2-nobehavior");
                }, 600);
            }, 3000);
        }

        private static java.lang.reflect.Field behaviorFieldOf(Object params)
                throws Exception {
            if (params == null) return null;
            for (Class<?> type = params.getClass(); type != null;
                    type = type.getSuperclass()) {
                for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                    Class<?> fieldType = field.getType();
                    if (fieldType.isPrimitive() || fieldType == String.class
                            || View.class.isAssignableFrom(fieldType)
                            || android.graphics.Rect.class.isAssignableFrom(fieldType)
                            || java.util.Collection.class.isAssignableFrom(fieldType)) {
                        continue;
                    }
                    field.setAccessible(true);
                    if (field.get(params) != null) return field;
                }
            }
            return null;
        }

        private static Object behaviorOf(Object params) throws Exception {
            if (params == null) return null;
            try {
                return params.getClass().getMethod("getBehavior").invoke(params);
            } catch (NoSuchMethodException ignored) {
            }
            for (Class<?> type = params.getClass(); type != null; type = type.getSuperclass()) {
                for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                    Class<?> fieldType = field.getType();
                    if (fieldType.isPrimitive() || fieldType == String.class
                            || View.class.isAssignableFrom(fieldType)
                            || android.graphics.Rect.class.isAssignableFrom(fieldType)
                            || java.util.Collection.class.isAssignableFrom(fieldType)) {
                        continue;
                    }
                    field.setAccessible(true);
                    Object value = field.get(params);
                    if (value != null) return value;
                }
            }
            return null;
        }

        private static java.lang.reflect.Field overlayTopField(Object behavior) throws Exception {
            try {
                java.lang.reflect.Field named = findField(behavior.getClass(), "mOverlayTop");
                if (named != null) return named;
            } catch (Exception ignored) {
            }
            for (Class<?> type = behavior.getClass(); type != null; type = type.getSuperclass()) {
                java.util.List<java.lang.reflect.Field> ints = new java.util.ArrayList<>();
                int rects = 0;
                for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                    if (field.getType() == int.class) ints.add(field);
                    if (field.getType() == android.graphics.Rect.class) rects++;
                }
                if (rects == 2 && ints.size() == 2) {
                    java.lang.reflect.Field field = ints.get(1);
                    field.setAccessible(true);
                    return field;
                }
            }
            throw new NoSuchFieldException("overlayTop on " + behavior.getClass().getName());
        }

        private static java.lang.reflect.Field findField(Class<?> type, String name)
                throws Exception {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                try {
                    java.lang.reflect.Field field = current.getDeclaredField(name);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException ignored) {
                }
            }
            return null;
        }

        private int themeBackgroundColor() {
            android.util.TypedValue value = new android.util.TypedValue();
            if (toolbar.getContext().getTheme().resolveAttribute(
                    android.R.attr.colorBackground, value, true)
                    && value.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                    && value.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                return value.data | 0xFF000000;
            }
            return Color.BLACK;
        }

        private void padScrollingContent(View view, int paddingTop, int depth) {
            if (depth > 10 || paddingTop <= 0) return;
            String name = view.getClass().getName();
            if (name.contains("RecyclerView") || view instanceof android.widget.ListView) {
                if (view.getBackground() == null) {
                    view.setBackground(new ColorDrawable(themeBackgroundColor()));
                }
                if (view instanceof ViewGroup group) group.setClipToPadding(false);
                if (overlayPadded.add(view)) {
                    view.setPadding(view.getPaddingLeft(),
                            view.getPaddingTop() + paddingTop,
                            view.getPaddingRight(), view.getPaddingBottom());
                }
                return;
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    padScrollingContent(group.getChildAt(i), paddingTop, depth + 1);
                }
            }
        }

        private void maybeDumpEvidence() {
            View root = toolbar.getRootView();
            if (root == null) return;
            if (!dumpSettingsDone) {
                int id = ResourceUtils.getIdentifier(ResourceType.ID, "morphe_toolbar_parent");
                View bar = id == 0 ? null : root.findViewById(id);
                if (bar != null && bar.isShown()) {
                    dumpSettingsDone = true;
                    root.postDelayed(() -> writeDump("settings"), 1000);
                }
            }
            if (dumpViewChannelDone) return;
            long dumpNow = android.os.SystemClock.uptimeMillis();
            if (dumpNow - lastDumpCheck < 1000) return;
            lastDumpCheck = dumpNow;
            View target = findTextView(root, "View channel", 0);
            if (target == null) {
                viewChannelStationarySince = 0;
                return;
            }
            int[] location = new int[2];
            target.getLocationOnScreen(location);
            int[] toolbarLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            long now = android.os.SystemClock.uptimeMillis();
            if (location[1] > toolbarLocation[1] + toolbar.getHeight()) {
                viewChannelStationarySince = 0;
                viewChannelLastTop = location[1];
                return;
            }
            if (Math.abs(location[1] - viewChannelLastTop) > 2) {
                viewChannelLastTop = location[1];
                viewChannelStationarySince = now;
                return;
            }
            if (viewChannelStationarySince == 0) {
                viewChannelStationarySince = now;
                return;
            }
            if (now - viewChannelStationarySince >= 800) {
                dumpViewChannelDone = true;
                writeDump("viewchannel");
            }
        }

        private View findTextView(View view, String text, int depth) {
            if (depth > 24 || !view.isShown()) return null;
            CharSequence description = view.getContentDescription();
            if (description != null && description.toString().trim().equals(text)) return view;
            if (view instanceof TextView textView && textView.getText() != null
                    && textView.getText().toString().trim().equals(text)) return view;
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View found = findTextView(group.getChildAt(i), text, depth + 1);
                    if (found != null) return found;
                }
            }
            return null;
        }

        private void writeDump(String reason) {
            try {
                View root = toolbar.getRootView();
                if (root == null) return;
                StringBuilder out = new StringBuilder();
                out.append("glass dump ").append(reason).append('\n');
                out.append("OVERLAY ").append(overlayState).append('\n');
                View target = findTextView(root, "View channel", 0);
                if (target != null) {
                    out.append("VIEW CHANNEL PARENT CHAIN\n");
                    for (View view = target; view != null;
                            view = view.getParent() instanceof View v ? v : null) {
                        out.append(describe(view)).append('\n');
                    }
                }
                out.append("TOOLBAR ANCESTORS\n");
                for (View view = toolbar; view != null;
                        view = view.getParent() instanceof View v ? v : null) {
                    out.append(describe(view)).append('\n');
                }
                out.append("HIERARCHY\n");
                dumpTree(root, 0, out);
                String name = "glass-header-dump-" + reason + "-"
                        + System.currentTimeMillis() + ".txt";
                android.content.ContentValues values = new android.content.ContentValues();
                values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS);
                android.net.Uri uri = toolbar.getContext().getContentResolver().insert(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri != null) {
                    try (java.io.OutputStream stream = toolbar.getContext()
                            .getContentResolver().openOutputStream(uri)) {
                        stream.write(out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    android.widget.Toast.makeText(toolbar.getContext(),
                            "Glass dump saved: " + name, android.widget.Toast.LENGTH_LONG).show();
                }
            } catch (Exception ex) {
                Logger.printDebug(() -> "Glass header dump failure: " + ex);
            }
        }

        private String describe(View view) {
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            String idName = "";
            try {
                if (view.getId() != View.NO_ID) {
                    idName = view.getResources().getResourceEntryName(view.getId());
                }
            } catch (Exception ignored) {
            }
            Drawable background = view.getBackground();
            String bg = background == null ? "null" : background.getClass().getName()
                    + " alpha=" + background.getAlpha()
                    + (background instanceof ColorDrawable color
                    ? " color=" + Integer.toHexString(color.getColor()) : "");
            String behavior = "";
            try {
                Object params = view.getLayoutParams();
                if (params != null) {
                    behavior = " params=" + params.getClass().getName();
                    try {
                        Object value = behaviorOf(params);
                        if (value != null) {
                            behavior += " behavior=" + value.getClass().getName();
                            java.lang.reflect.Field field = overlayTopField(value);
                            behavior += " overlayTop=" + field.getInt(value)
                                    + " overlayField=" + field.getDeclaringClass().getName()
                                    + "." + field.getName();
                        }
                    } catch (Exception ignored) {
                    }
                    try {
                        behavior += " collapseMode=" + params.getClass()
                                .getMethod("getCollapseMode").invoke(params);
                    } catch (Exception ignored) {
                    }
                    try {
                        behavior += " scrollFlags=" + params.getClass()
                                .getMethod("getScrollFlags").invoke(params);
                    } catch (Exception ignored) {
                    }
                    if (params instanceof ViewGroup.MarginLayoutParams margin) {
                        behavior += " topMargin=" + margin.topMargin;
                    }
                }
            } catch (Exception ignored) {
            }
            CharSequence text = view instanceof TextView textView ? textView.getText() : null;
            return view.getClass().getName() + " id=" + idName
                    + " bounds=" + location[0] + "," + location[1] + " "
                    + view.getWidth() + "x" + view.getHeight()
                    + " vis=" + view.getVisibility() + " alpha=" + view.getAlpha()
                    + " elev=" + view.getElevation() + " bg=" + bg
                    + " text=" + text + " desc=" + view.getContentDescription() + behavior;
        }

        private void dumpTree(View view, int depth, StringBuilder out) {
            if (depth > 14) return;
            out.append("  ".repeat(depth)).append(describe(view)).append('\n');
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    dumpTree(group.getChildAt(i), depth + 1, out);
                }
            }
        }


        void resetState() {
            for (View header : clippedHeaders) {
                if (header.getClipBounds() != null) header.setClipBounds(null);
            }
            clippedHeaders.clear();
            clipProgress.clear();
            stationary.clear();
            extraContent[0] = Float.POSITIVE_INFINITY;
            extraContent[1] = Float.NEGATIVE_INFINITY;
            searchContent[0] = Float.POSITIVE_INFINITY;
            searchContent[1] = Float.NEGATIVE_INFINITY;
            lastCapsule.setEmpty();
        }

        private long lastHeavyScan;

        void clipPinnedHeader() {
            long heavyNow = android.os.SystemClock.uptimeMillis();
            int[] heavyLocation = new int[2];
            toolbar.getLocationOnScreen(heavyLocation);
            if (heavyNow - lastHeavyScan >= 500 && heavyNow - lastGlobalHeavyScan >= 500
                    && toolbar.isShown() && heavyLocation[1] <= Dim.dp(160)) {
                lastHeavyScan = heavyNow;
                lastGlobalHeavyScan = heavyNow;
                clearBarBackgrounds();
                applyFloatingOverlay();
                maybeDumpEvidence();
                scanExtraTopBarContent();
            }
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
            if (now - lastSearch < 500) {
                return;
            }
            lastSearch = now;
            Set<View> matches = Collections.newSetFromMap(new WeakHashMap<>());
            View root = toolbar.getRootView();
            if (root != null) {
                unpinCollapsingHeaders(root, 0);
                applyCommentsHeader(root);
                scanToolbars(root, 0);
                updateCollapsingTitle(root, capsuleTop, capsuleBottom);
            }
            for (Iterator<View> iterator = clippedHeaders.iterator(); iterator.hasNext(); ) {
                View clipped = iterator.next();
                if (!matches.contains(clipped)) {
                    if (clipped.getClipBounds() != null) clipped.setClipBounds(null);
                    clipProgress.remove(clipped);
                    iterator.remove();
                }
            }
            clippedHeaders.addAll(matches);
            if (matches.isEmpty()) {
                if (!loggedNoMatch) {
                    loggedNoMatch = true;
                    Logger.printDebug(() -> "Glass header no pinned header match: capsuleTop="
                            + capsuleTop + " capsuleBottom=" + capsuleBottom);
                }
            } else {
                loggedNoMatch = false;
            }
        }

        private void updateClips(int capsuleBottom) {
            long now = android.os.SystemClock.uptimeMillis();
            float step = lastClipFrame == 0 ? 1f
                    : Math.min(1f, (now - lastClipFrame) / 300f);
            lastClipFrame = now;
            for (View header : clippedHeaders) {
                if (!header.isAttachedToWindow() || containsToolbar(header) || isInsideToolbar(header)
                        || isProtectedOverlay(header)
                        || header.getRootView() != toolbar.getRootView()) {
                    if (header.getClipBounds() != null) header.setClipBounds(null);
                    continue;
                }
                int[] location = new int[2];
                header.getLocationOnScreen(location);
                int clipTop = capsuleBottom - location[1];
                if (clipTop <= 0) {
                    if (header.getClipBounds() != null) header.setClipBounds(null);
                    continue;
                }
                float progress = clipProgress.getOrDefault(header, 0f);
                progress = Math.min(1f, progress + step);
                clipProgress.put(header, progress);
                float eased = progress * progress * (3f - 2f * progress);
                int smoothClipTop = Math.round(clipTop * eased);
                Rect clip = new Rect(0, smoothClipTop, header.getWidth(), header.getHeight());
                if (!clip.equals(header.getClipBounds())) {
                    header.setClipBounds(clip);
                }
                if (progress < 1f) toolbar.invalidate();
            }
        }

        private void updateSearchContent() {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastSearchContent < 250) return;
            lastSearchContent = now;
            searchContent[0] = Float.POSITIVE_INFINITY;
            searchContent[1] = Float.NEGATIVE_INFINITY;
            View root = toolbar.getRootView();
            if (root == null) return;
            int id = ResourceUtils.getIdentifier(ResourceType.ID, "morphe_search_view_container");
            View container = id == 0 ? null : root.findViewById(id);
            if (container == null || !container.isShown()) return;
            blendSearchPill(container, 0);
            int[] toolbarLocation = new int[2];
            toolbar.getLocationOnScreen(toolbarLocation);
            collectSearchField(container, toolbarLocation, 0);
        }

        private void blendSearchPill(View view, int depth) {
            if (depth > 8) return;
            if (view.getClass().getSimpleName().equals("SearchView")) {
                if (view.getBackground() != null) view.setBackground(null);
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
                String parentName = parent.getClass().getName();
                if (parent.getHeight() <= toolbar.getHeight() + Dim.dp(160)
                        || parentName.contains("AppBarLayout")
                        || parentName.contains("CollapsingToolbarLayout")) {
                    clearSolidBackground(parent);
                }
                if (parent instanceof ViewGroup group) {
                    for (int i = 0; i < group.getChildCount(); i++) {
                        View child = group.getChildAt(i);
                        if (child != toolbar && !containsToolbar(child) && !isInsideToolbar(child)
                                && !child.getClass().getName().contains("RecyclerView")) {
                            int[] childLocation = new int[2];
                            child.getLocationOnScreen(childLocation);
                            if (childLocation[1] <= toolbarLocation[1] + Dim.dp(4)
                                    && child.getHeight() <= toolbar.getHeight() + Dim.dp(160)
                                    && child.getWidth() >= toolbar.getWidth() * 0.5f) {
                                clearSolidBackground(child);
                            }
                        }
                    }
                }
            }
            View root = toolbar.getRootView();
            if (root != null) {
                for (String name : new String[]{"appbar_layout", "toolbar_container",
                        "collapsing_header_container", "morphe_toolbar_parent"}) {
                    int id = ResourceUtils.getIdentifier(ResourceType.ID, name);
                    View bar = id == 0 ? null : root.findViewById(id);
                    if (bar != null && bar != toolbar && !isInsideToolbar(bar)) {
                        clearSolidBackground(bar);
                    }
                }
                int backdropId = ResourceUtils.getIdentifier(ResourceType.ID,
                        "frosted_top_bar_backdrop");
                View backdrop = backdropId == 0 ? null : root.findViewById(backdropId);
                if (backdrop != null && backdrop.getVisibility() != View.GONE) {
                    backdrop.setVisibility(View.GONE);
                }
            }
            clearAncestorScrims();
        }

        private final Set<View> scrimsCleared = Collections.newSetFromMap(new WeakHashMap<>());
        private void clearAncestorScrims() {
            for (View parent = toolbar.getParent() instanceof View v ? v : null; parent != null;
                    parent = parent.getParent() instanceof View v ? v : null) {
                boolean candidate = false;
                for (Class<?> type = parent.getClass(); type != null && type != ViewGroup.class;
                        type = type.getSuperclass()) {
                    String name = type.getSimpleName();
                    if (name.contains("CoordinatorLayout") || name.contains("CollapsingToolbarLayout")
                            || name.contains("AppBarLayout") || name.contains("DrawerLayout")) {
                        candidate = true;
                        break;
                    }
                }
                if (!candidate) continue;
                try {
                    for (Class<?> type = parent.getClass(); type != null && type != ViewGroup.class;
                            type = type.getSuperclass()) {
                        for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                                    || !Drawable.class.isAssignableFrom(field.getType())) {
                                continue;
                            }
                            field.setAccessible(true);
                            Object value = field.get(parent);
                            if (value instanceof ColorDrawable color
                                    && color != parent.getBackground()) {
                                if (Color.alpha(color.getColor()) != 0) {
                                    ((ColorDrawable) color.mutate())
                                            .setColor(Color.TRANSPARENT);
                                }
                            } else if (value instanceof Drawable drawable
                                    && drawable != parent.getBackground()
                                    && drawable.getAlpha() != 0) {
                                drawable.mutate().setAlpha(0);
                            }
                        }
                    }
                    parent.invalidate();
                } catch (Exception ignored) {
                }
            }
        }

        private void clearInnerPills(ViewGroup parent, int depth) {
            if (depth > 8) return;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (child.getHeight() > 0 && child.getHeight() <= toolbar.getHeight()
                        && !(child instanceof android.widget.ImageView)
                        && child.getBackground() != null) {
                    child.setBackground(null);
                    child.setForeground(null);
                }
                if (child instanceof ViewGroup group) clearInnerPills(group, depth + 1);
            }
        }

        private void clearSolidBackground(View view) {
            if (view instanceof android.widget.EditText
                    || view.getClass().getSimpleName().equals("SearchView")) return;
            Drawable background = view.getBackground();
            if (background != null && !(background instanceof GlassCapsuleDrawable)) {
                view.setBackground(null);
                view.setElevation(0f);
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
            if (now - lastExtraSearch < 250) return;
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
        private void findPinnedHeaders(View view, int capsuleTop, int capsuleBottom,
                                       int rootWidth, Set<View> matches, int depth) {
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
                View target = clipTarget(view, rootWidth);
                matches.add(target);
                String key = target.getClass().getName() + ":" + target.getId()
                        + ":" + target.getWidth() + "x" + target.getHeight();
                if (loggedHeaders.add(key)) {
                    Logger.printDebug(() -> "Glass header pinned channel header: " + key
                            + " desc=" + target.getContentDescription()
                            + " top=" + location[1] + " capsuleBottom=" + capsuleBottom);
                }
            }
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    findPinnedHeaders(group.getChildAt(i), capsuleTop, capsuleBottom,
                            rootWidth, matches, depth + 1);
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

        private View clipTarget(View view, int rootWidth) {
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
