package app.morphe.extension.youtube.patches;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Rect;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;

@SuppressWarnings("unused")
public final class TapDump {

    private static final Set<Activity> installed =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final List<String> taps = new ArrayList<>();
    private static WeakReference<View> rootRef = new WeakReference<>(null);
    private static WeakReference<Activity> activityRef = new WeakReference<>(null);
    private static final java.util.Map<String, Boolean> torchStates = new java.util.HashMap<>();
    private static boolean torchRegistered;

    public static void install(View toolbar) {
        try {
            Activity activity = activityOf(toolbar.getContext());
            if (activity == null) return;
            activityRef = new WeakReference<>(activity);
            rootRef = new WeakReference<>(activity.getWindow().getDecorView());
            if (!installed.add(activity)) {
                registerTorch(activity.getApplicationContext());
                return;
            }
            Window window = activity.getWindow();
            Window.Callback original = window.getCallback();
            window.setCallback(new Window.Callback() {
                @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
                    return original.dispatchKeyEvent(event);
                }
                @Override public boolean dispatchKeyShortcutEvent(android.view.KeyEvent event) {
                    return original.dispatchKeyShortcutEvent(event);
                }
                @Override public boolean dispatchTouchEvent(MotionEvent event) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        recordTap(activity, event.getRawX(), event.getRawY());
                    }
                    return original.dispatchTouchEvent(event);
                }
                @Override public boolean dispatchTrackballEvent(MotionEvent event) {
                    return original.dispatchTrackballEvent(event);
                }
                @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
                    return original.dispatchGenericMotionEvent(event);
                }
                @Override public boolean dispatchPopulateAccessibilityEvent(
                        android.view.accessibility.AccessibilityEvent event) {
                    return original.dispatchPopulateAccessibilityEvent(event);
                }
                @Override public View onCreatePanelView(int featureId) {
                    return original.onCreatePanelView(featureId);
                }
                @Override public boolean onCreatePanelMenu(int featureId, android.view.Menu menu) {
                    return original.onCreatePanelMenu(featureId, menu);
                }
                @Override public boolean onPreparePanel(int featureId, View view,
                        android.view.Menu menu) {
                    return original.onPreparePanel(featureId, view, menu);
                }
                @Override public boolean onMenuOpened(int featureId, android.view.Menu menu) {
                    return original.onMenuOpened(featureId, menu);
                }
                @Override public boolean onMenuItemSelected(int featureId,
                        android.view.MenuItem item) {
                    return original.onMenuItemSelected(featureId, item);
                }
                @Override public void onWindowAttributesChanged(
                        android.view.WindowManager.LayoutParams attrs) {
                    original.onWindowAttributesChanged(attrs);
                }
                @Override public void onContentChanged() {
                    original.onContentChanged();
                }
                @Override public void onWindowFocusChanged(boolean hasFocus) {
                    original.onWindowFocusChanged(hasFocus);
                }
                @Override public void onAttachedToWindow() {
                    original.onAttachedToWindow();
                }
                @Override public void onDetachedFromWindow() {
                    original.onDetachedFromWindow();
                }
                @Override public void onPanelClosed(int featureId, android.view.Menu menu) {
                    original.onPanelClosed(featureId, menu);
                }
                @Override public boolean onSearchRequested() {
                    return original.onSearchRequested();
                }
                @Override public boolean onSearchRequested(android.view.SearchEvent event) {
                    return original.onSearchRequested(event);
                }
                @Override public android.view.ActionMode onWindowStartingActionMode(
                        android.view.ActionMode.Callback callback) {
                    return original.onWindowStartingActionMode(callback);
                }
                @Override public android.view.ActionMode onWindowStartingActionMode(
                        android.view.ActionMode.Callback callback, int type) {
                    return original.onWindowStartingActionMode(callback, type);
                }
                @Override public void onActionModeStarted(android.view.ActionMode mode) {
                    original.onActionModeStarted(mode);
                }
                @Override public void onActionModeFinished(android.view.ActionMode mode) {
                    original.onActionModeFinished(mode);
                }
            });
            registerTorch(activity.getApplicationContext());
            Logger.printDebug(() -> "TapDump installed");
        } catch (Exception ex) {
            Logger.printDebug(() -> "TapDump install failure: " + ex);
        }
    }

    private static Activity activityOf(Context context) {
        while (context instanceof ContextWrapper wrapper) {
            if (context instanceof Activity activity) return activity;
            context = wrapper.getBaseContext();
        }
        return context instanceof Activity activity ? activity : null;
    }

    private static void registerTorch(Context context) {
        if (torchRegistered) return;
        CameraManager manager = context.getSystemService(CameraManager.class);
        if (manager == null) {
            Logger.printDebug(() -> "TapDump no CameraManager");
            return;
        }
        torchRegistered = true;
        manager.registerTorchCallback(new CameraManager.TorchCallback() {
            @Override
            public void onTorchModeChanged(String cameraId, boolean enabled) {
                Boolean previous = torchStates.put(cameraId, enabled);
                Logger.printDebug(() -> "TapDump torch " + cameraId + " " + previous
                        + " -> " + enabled);
                if (previous != null && previous == enabled) return;
                if (previous == null && !enabled) return;
                dump(context, "torch " + cameraId + " enabled=" + enabled);
            }

            @Override
            public void onTorchModeUnavailable(String cameraId) {
                Logger.printDebug(() -> "TapDump torch unavailable " + cameraId);
            }
        }, new android.os.Handler(android.os.Looper.getMainLooper()));
        Logger.printDebug(() -> "TapDump torch callback registered");
    }

    private static void recordTap(Activity activity, float rawX, float rawY) {
        try {
            View root = activity.getWindow().getDecorView();
            rootRef = new WeakReference<>(root);
            StringBuilder entry = new StringBuilder();
            entry.append("TAP ").append(new Date()).append(" x=").append(Math.round(rawX))
                    .append(" y=").append(Math.round(rawY)).append('\n');
            View deepest = deepestAt(root, rawX, rawY, 0);
            if (deepest != null) {
                entry.append(" view chain:\n");
                for (View view = deepest; view != null;
                        view = view.getParent() instanceof View v ? v : null) {
                    entry.append("  ").append(describe(view)).append('\n');
                }
            }
            try {
                AccessibilityNodeInfo node = root.createAccessibilityNodeInfo();
                if (node != null) {
                    List<String> chain = new ArrayList<>();
                    nodeAt(node, Math.round(rawX), Math.round(rawY), chain, 0);
                    entry.append(" accessibility chain:\n");
                    for (String line : chain) entry.append("  ").append(line).append('\n');
                }
            } catch (Exception ex) {
                entry.append(" accessibility chain failed: ").append(ex).append('\n');
            }
            synchronized (taps) {
                taps.add(entry.toString());
                if (taps.size() > 200) taps.remove(0);
            }
        } catch (Exception ex) {
            Logger.printDebug(() -> "TapDump record failure: " + ex);
        }
    }

    private static View deepestAt(View view, float rawX, float rawY, int depth) {
        if (depth > 32 || !view.isShown()) return null;
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        if (rawX < location[0] || rawX > location[0] + view.getWidth()
                || rawY < location[1] || rawY > location[1] + view.getHeight()) {
            return null;
        }
        if (view instanceof ViewGroup group) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View child = deepestAt(group.getChildAt(i), rawX, rawY, depth + 1);
                if (child != null) return child;
            }
        }
        return view;
    }

    private static boolean nodeAt(AccessibilityNodeInfo node, int x, int y,
                                  List<String> chain, int depth) {
        if (depth > 32) return false;
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (!bounds.contains(x, y)) return false;
        chain.add(describe(node, bounds));
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                boolean found = nodeAt(child, x, y, chain, depth + 1);
                if (found) return true;
            }
        }
        return true;
    }

    private static String describe(View view) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        String idName = "";
        if (view.getId() != View.NO_ID) {
            try {
                idName = view.getResources().getResourceEntryName(view.getId());
            } catch (Exception ignored) {
            }
        }
        String text = view instanceof TextView textView && textView.getText() != null
                ? textView.getText().toString() : "";
        return view.getClass().getName() + " id=" + view.getId() + " idName=" + idName
                + " desc=" + view.getContentDescription() + " text=" + text
                + " bounds=[" + location[0] + "," + location[1] + " "
                + view.getWidth() + "x" + view.getHeight() + "]"
                + " vis=" + view.getVisibility() + " clickable=" + view.isClickable()
                + " alpha=" + view.getAlpha() + " clip=" + view.getClipBounds();
    }

    private static String describe(AccessibilityNodeInfo node, Rect bounds) {
        return node.getClassName() + " viewId=" + node.getViewIdResourceName()
                + " text=" + node.getText() + " desc=" + node.getContentDescription()
                + " bounds=" + bounds + " clickable=" + node.isClickable()
                + " visible=" + node.isVisibleToUser() + " children=" + node.getChildCount();
    }

    private static void dump(Context context, String trigger) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            Toast.makeText(context, "TapDump: saving dump", Toast.LENGTH_SHORT).show();
            try {
                StringBuilder out = new StringBuilder();
                out.append("TapDump ").append(new Date()).append(" trigger=").append(trigger)
                        .append('\n');
                synchronized (taps) {
                    out.append("== TAPS (").append(taps.size()).append(") ==\n");
                    for (String tap : taps) out.append(tap).append('\n');
                }
                Activity activity = activityRef.get();
                View root = activity != null ? activity.getWindow().getDecorView() : rootRef.get();
                if (root != null && root.getWidth() > 0) {
                    out.append("== VIEW HIERARCHY ==\n");
                    int[] lines = {0};
                    dumpView(root, 0, out, lines);
                    out.append("== ACCESSIBILITY TREE ==\n");
                    AccessibilityNodeInfo node = root.createAccessibilityNodeInfo();
                    if (node != null) {
                        int[] nodeLines = {0};
                        dumpNode(node, 0, out, nodeLines);
                    }
                } else {
                    out.append("no laid-out decor view captured\n");
                }
                String name = "morphe-dump-" + new SimpleDateFormat("yyyyMMdd-HHmmss",
                        Locale.US).format(new Date()) + ".txt";
                String content = out.toString();
                new Thread(() -> {
                    try {
                        writeDownloads(context, name, content);
                        new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                                Toast.makeText(context, "Saved " + name + " to Downloads",
                                        Toast.LENGTH_LONG).show());
                    } catch (Exception ex) {
                        Logger.printDebug(() -> "TapDump write failure: " + ex);
                        new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                                Toast.makeText(context, "TapDump save failed: " + ex,
                                        Toast.LENGTH_LONG).show());
                    }
                }).start();
            } catch (Exception ex) {
                Logger.printDebug(() -> "TapDump dump failure: " + ex);
                Toast.makeText(context, "TapDump dump failed: " + ex,
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void dumpView(View view, int depth, StringBuilder out, int[] lines) {
        if (depth > 32 || lines[0] > 8000) return;
        lines[0]++;
        out.append("  ".repeat(depth)).append(describe(view)).append('\n');
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                dumpView(group.getChildAt(i), depth + 1, out, lines);
            }
        }
    }

    private static void dumpNode(AccessibilityNodeInfo node, int depth,
                                 StringBuilder out, int[] lines) {
        if (depth > 32 || lines[0] > 8000) return;
        lines[0]++;
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        out.append("  ".repeat(depth)).append(describe(node, bounds)).append('\n');
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                dumpNode(child, depth + 1, out, lines);
            }
        }
    }

    private static void writeDownloads(Context context, String name, String content)
            throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = context.getContentResolver().insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IllegalStateException("MediaStore insert failed");
            try (OutputStream stream = context.getContentResolver().openOutputStream(uri)) {
                if (stream == null) throw new IllegalStateException("No output stream");
                stream.write(content.getBytes(StandardCharsets.UTF_8));
            }
        } else {
            java.io.File file = new java.io.File(
                    Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS), name);
            try (OutputStream stream = new java.io.FileOutputStream(file)) {
                stream.write(content.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private TapDump() {
    }
}
