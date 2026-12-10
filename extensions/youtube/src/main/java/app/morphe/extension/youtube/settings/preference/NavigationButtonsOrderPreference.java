/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/4374
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to Morphe contributions.
 */

package app.morphe.extension.youtube.settings.preference;

import static app.morphe.extension.shared.StringRef.str;
import static app.morphe.extension.shared.settings.preference.ColorPickerPreference.DISABLED_ALPHA;

import android.annotation.SuppressLint;
import android.content.Context;
import android.preference.Preference;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.shared.settings.StringSetting;
import app.morphe.extension.shared.settings.preference.AbstractPreferenceFragment;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.youtube.patches.NavigationBarPatch;
import app.morphe.extension.youtube.series.HistoryNavigation;
import app.morphe.extension.youtube.settings.Settings;

/**
 * Sorts the navigation buttons, or the toolbar buttons, by dragging them left or right
 * in a horizontal preview of the bar. The preview has the buttons seen in the navigation
 * bar or toolbar, so a button shows up after it was shown once, such as after it was
 * turned on by its setting.
 */
@SuppressWarnings({"unused", "deprecation"})
public class NavigationButtonsOrderPreference extends Preference {

    public NavigationButtonsOrderPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onClick() {
        Context context = getContext();
        final boolean toolbar = Settings.TOOLBAR_BUTTONS_ORDER.key.equals(getKey());
        final StringSetting setting = toolbar ? Settings.TOOLBAR_BUTTONS_ORDER : Settings.NAVIGATION_BUTTONS_ORDER;
        Map<String, String> discoveredButtons = toolbar
                ? NavigationBarPatch.discoveredToolbarButtons
                : NavigationBarPatch.discoveredNavigationButtons;
        //noinspection SynchronizationOnLocalVariableOrMethodParameter
        synchronized (discoveredButtons) {
            discoveredButtons = new LinkedHashMap<>(discoveredButtons);
        }
        List<String> shownButtons = toolbar
                ? NavigationBarPatch.toolbarButtons
                : NavigationBarPatch.navigationButtons;

        // The saved order, or the order of the buttons shown if the order of the server is used,
        // then the other buttons in the order they were seen.
        List<String> order = new ArrayList<>();
        for (String id : setting.get().isEmpty() ? shownButtons : Arrays.asList(setting.get().split(","))) {
            if (discoveredButtons.containsKey(id) && !order.contains(id)) {
                order.add(id);
            }
        }
        for (String id : discoveredButtons.keySet()) {
            if (!order.contains(id)) {
                order.add(id);
            }
        }

        final int foregroundColor = ThemeUtils.getAppForegroundColor();
        // Horizontal preview of the bar, like the navigation bar itself.
        // Finger position of the drag, moved by the width of each item the dragged item passes.
        final float[] dragStartX = new float[1];
        LinearLayout previewBar = new LinearLayout(context);
        previewBar.setOrientation(LinearLayout.HORIZONTAL);
        previewBar.setGravity(Gravity.CENTER_VERTICAL);

        for (String id : order) {
            String labelText = switch (id) {
                case NavigationBarPatch.SEARCH_PIVOT_IDENTIFIER -> str("menu_search");
                case NavigationBarPatch.SETTINGS_PIVOT_IDENTIFIER,
                     NavigationBarPatch.SETTING_BUTTON_ENUM_NAME -> str("menu_settings");
                case NavigationBarPatch.WATCH_LATER_PIVOT_IDENTIFIER -> str("morphe_watch_later");
                case NavigationBarPatch.HISTORY_PIVOT_IDENTIFIER -> str("morphe_history");
                case NavigationBarPatch.DOWNLOADS_PIVOT_IDENTIFIER -> str("morphe_downloads");
                case HistoryNavigation.PIVOT_IDENTIFIER -> str("morphe_series_tracker_ui_series");
                default -> discoveredButtons.get(id);
            };
            if (labelText == null) labelText = id;

            LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setTag(id);
            item.setPadding(Dim.dp12, Dim.dp12, Dim.dp12, Dim.dp12);
            // Buttons that are not shown.
            if (!shownButtons.isEmpty() && !shownButtons.contains(id)) {
                item.setAlpha(DISABLED_ALPHA);
            }

            TextView icon = new TextView(context);
            icon.setText(iconSymbol(id));
            icon.setTextColor(foregroundColor);
            icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
            icon.setGravity(Gravity.CENTER);
            item.addView(icon, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            TextView label = new TextView(context);
            // The buttons added by Morphe are labeled in the current language,
            // the buttons of the app with the label of the server.
            label.setText(labelText);
            label.setTextColor(foregroundColor);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            item.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            item.setOnTouchListener((v, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        item.getParent().requestDisallowInterceptTouchEvent(true);
                        dragStartX[0] = event.getRawX();
                        item.setAlpha(0.7f);
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        float offset = event.getRawX() - dragStartX[0];
                        final int index = previewBar.indexOfChild(item);
                        // The other item is moved, because the dragged item would lose the touch
                        // if it's removed from the layout.
                        if (offset > 0 && index < previewBar.getChildCount() - 1) {
                            View next = previewBar.getChildAt(index + 1);
                            if (offset > next.getWidth() / 2f) {
                                previewBar.removeView(next);
                                previewBar.addView(next, index);
                                dragStartX[0] += next.getWidth();
                                offset -= next.getWidth();
                            }
                        } else if (offset < 0 && index > 0) {
                            View previous = previewBar.getChildAt(index - 1);
                            if (-offset > previous.getWidth() / 2f) {
                                previewBar.removeView(previous);
                                previewBar.addView(previous, index);
                                dragStartX[0] -= previous.getWidth();
                                offset += previous.getWidth();
                            }
                        }
                        item.setTranslationX(offset);
                    }
                    case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        item.animate().translationX(0).setDuration(150).start();
                        item.setAlpha(1);
                    }
                    default -> {
                        return false;
                    }
                }
                return true;
            });
            previewBar.addView(item);
        }

        CustomDialog dialog = new CustomDialog.Builder(context)
                .setTitle(getTitle())
                .setOkButton(() -> {
                    List<String> names = new ArrayList<>(previewBar.getChildCount());
                    for (int i = 0, count = previewBar.getChildCount(); i < count; i++) {
                        names.add((String) previewBar.getChildAt(i).getTag());
                    }
                    String newOrder = String.join(",", names);
                    if (!newOrder.equals(setting.get())) {
                        setting.save(newOrder);
                        // The buttons are ordered when the bar is created.
                        AbstractPreferenceFragment.setRestartNeeded();
                    }
                })
                .setCancelButton()
                .setNeutralButton(str("morphe_settings_reset"), () -> {
                    if (!setting.isSetToDefault()) {
                        setting.resetToDefault();
                        AbstractPreferenceFragment.setRestartNeeded();
                    }
                })
                .build();

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        TextView hint = new TextView(context);
        hint.setText(str("morphe_navigation_buttons_order_preview_hint"));
        hint.setTextColor(foregroundColor);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setGravity(Gravity.CENTER);
        content.addView(hint, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView scrollView = new HorizontalScrollView(context);
        scrollView.addView(previewBar);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scrollParams.topMargin = Dim.dp12;
        scrollParams.bottomMargin = Dim.dp12;
        content.addView(scrollView, scrollParams);
        dialog.addContent(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dialog.show();
    }

    // The reorder dialog has no access to the app's own icon drawables,
    // so the preview shows a simple symbol for each button.
    private static String iconSymbol(String id) {
        String lower = id.toLowerCase();
        if (lower.contains("search")) return "\u2315";
        if (lower.contains("setting")) return "\u2699";
        if (lower.contains("watch_later")) return "\u25f7";
        if (lower.contains("history")) return "\u21ba";
        if (lower.contains("download")) return "\u2193";
        if (lower.contains("home")) return "\u2302";
        if (lower.contains("shorts")) return "\u25b6";
        if (lower.contains("subscription")) return "\u25a3";
        if (lower.contains("library") || lower.contains("you")) return "\u25c9";
        if (lower.contains("create")) return "+";
        if (lower.contains("notification")) return "\u266a";
        if (lower.contains("series") || lower.contains("playlist")) return "\u25a4";
        return "\u2022";
    }
}
