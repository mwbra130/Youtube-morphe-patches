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
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Picture;
import android.graphics.drawable.GradientDrawable;
import android.preference.Preference;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.StringSetting;
import app.morphe.extension.shared.settings.preference.AbstractPreferenceFragment;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.glass.GlassNavigationBarLayout;
import app.morphe.extension.youtube.patches.NavigationBarPatch;
import app.morphe.extension.youtube.patches.YouTubeGlassNavigationBar;
import app.morphe.extension.youtube.patches.utils.LocalQueueSheet;
import app.morphe.extension.youtube.series.HistoryNavigation;
import app.morphe.extension.youtube.settings.Settings;

/**
 * Sorts the navigation buttons, or the toolbar buttons, by dragging their handles.
 * The list has the buttons seen in the navigation bar or toolbar, so a button shows up
 * after it was shown once, such as after it was turned on by its setting.
 * <p>
 * The top of the dialog copies the glass navigation bar size setting: a preview of
 * the bar with the real icons of the last bar, and how many icons fit at the current
 * width. Each row below it has a Shown switch, ON means the button is shown.
 */
@SuppressWarnings({"unused", "deprecation"})
public class NavigationButtonsOrderPreference extends Preference {

    public NavigationButtonsOrderPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @SuppressLint({"ClickableViewAccessibility", "UseSwitchCompatOrMaterialCode"})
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
        // The lambda of the OK button can only use a variable that is never reassigned,
        // and discoveredButtons was reassigned above, so use this final copy in it.
        final Map<String, String> finalDiscoveredButtons = discoveredButtons;

        // How many icons fit at the current width, the same maths as the glass
        // navigation bar size setting. Shown buttons that do not fit are hidden.
        final int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        final int total = order.size();
        final int contentWidth = GlassNavigationBarLayout.lastContentWidth > 0
                ? GlassNavigationBarLayout.lastContentWidth : Dim.dp24;
        final int maxIcons;
        // isEnabled() is package-private in YouTubeGlassNavigationBar, so check
        // the same settings here instead: glass on, not Opaque style, bar not hidden.
        boolean glassEnabled = Settings.NAVIGATION_BAR_GLASS.get()
                && Settings.NAVIGATION_BAR_STYLE.get() != NavigationBarPatch.NavigationBarStyle.OPAQUE
                && !Settings.HIDE_NAVIGATION_BAR.get();
        if (toolbar || !glassEnabled) {
            maxIcons = total;
        } else {
            maxIcons = GlassNavigationBarLayout.getButtonsLayout(screenWidth, total, contentWidth,
                    GlassNavigationBarLayout.lastMinButtonWidth,
                    Settings.NAVIGATION_BAR_GLASS_WIDTH.get(),
                    Dim.dp(Settings.NAVIGATION_BAR_GLASS_BUTTON_SPACING.get()),
                    YouTubeGlassNavigationBar.MARGIN_HORIZONTAL)[0];
        }
        int shownCount = 0;
        for (String id : order) {
            if (isShown(id, labelFor(id, discoveredButtons), shownButtons) && shownCount < maxIcons) shownCount++;
        }

        // The real icons of the last bar, copied from the glass size setting:
        // each button view is recorded as a Picture, so the account avatar works too.
        Map<String, Picture> iconsByLabel = new LinkedHashMap<>();
        for (WeakReference<View> reference : GlassNavigationBarLayout.lastButtons) {
            if (!(reference.get() instanceof ViewGroup button)) continue;
            View icon = null;
            for (int iconId : YouTubeGlassNavigationBar.BUTTON_ICONS) {
                if (icon == null && iconId != 0) icon = button.findViewById(iconId);
            }
            if (icon == null || icon.getWidth() <= 0 || icon.getHeight() <= 0) continue;
            View label = button.findViewById(YouTubeGlassNavigationBar.BUTTON_LABEL);
            String labelText = label instanceof TextView text ? text.getText().toString() : "";
            Picture picture = new Picture();
            icon.draw(picture.beginRecording(icon.getWidth(), icon.getHeight()));
            picture.endRecording();
            iconsByLabel.put(labelText, picture);
        }

        // Preview of the bar, like the glass size setting: a capsule with the real
        // icons of the first buttons that fit, in the current order.
        LinearLayout previewBar = new LinearLayout(context);
        previewBar.setOrientation(LinearLayout.HORIZONTAL);
        previewBar.setGravity(Gravity.CENTER);
        GradientDrawable capsule = new GradientDrawable();
        capsule.setCornerRadius(Dim.dp24);
        capsule.setColor(0x40000000);
        previewBar.setBackground(capsule);
        previewBar.setPadding(Dim.dp12, Dim.dp8, Dim.dp12, Dim.dp8);
        int previewShown = 0;
        for (String id : order) {
            if (previewShown >= maxIcons) break;
            if (!isShown(id, labelFor(id, discoveredButtons), shownButtons)) continue;
            String labelText = labelFor(id, discoveredButtons);
            Picture picture = iconsByLabel.get(labelText);
            if (picture != null) {
                Bitmap bitmap = Bitmap.createBitmap(picture.getWidth(), picture.getHeight(), Bitmap.Config.ARGB_8888);
                new Canvas(bitmap).drawPicture(picture);
                ImageView iconView = new ImageView(context);
                iconView.setImageBitmap(bitmap);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Dim.dp24, Dim.dp24);
                params.leftMargin = Dim.dp8;
                params.rightMargin = Dim.dp8;
                previewBar.addView(iconView, params);
            } else {
                TextView icon = new TextView(context);
                icon.setText(iconSymbol(id));
                icon.setTextColor(foregroundColor);
                icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
                icon.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                params.leftMargin = Dim.dp8;
                params.rightMargin = Dim.dp8;
                previewBar.addView(icon, params);
            }
            previewShown++;
        }

        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        // Finger position of the drag, moved by the height of each row the dragged row passes.
        final float[] dragStartY = new float[1];
        // The Shown switch of each row, read on OK.
        Map<String, Switch> shownSwitches = new LinkedHashMap<>();

        for (String id : order) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setTag(id);

            TextView label = new TextView(context);
            label.setText(labelFor(id, discoveredButtons));
            label.setTextColor(foregroundColor);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            boolean shown = isShown(id, labelFor(id, discoveredButtons), shownButtons);
            if (!shown) {
                label.setAlpha(DISABLED_ALPHA);
            }
            row.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

            TextView shownLabel = new TextView(context);
            shownLabel.setText(str("morphe_navigation_buttons_order_shown"));
            shownLabel.setTextColor(foregroundColor);
            shownLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            row.addView(shownLabel, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            Switch shownSwitch = new Switch(context);
            shownSwitch.setChecked(shown);
            shownSwitch.setOnCheckedChangeListener((button, checked) -> label.setAlpha(checked ? 1 : DISABLED_ALPHA));
            shownSwitches.put(id, shownSwitch);
            row.addView(shownSwitch, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            View handle = new LocalQueueSheet.DragHandleView(context, foregroundColor);
            handle.setOnTouchListener((v, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        row.getParent().requestDisallowInterceptTouchEvent(true);
                        dragStartY[0] = event.getRawY();
                        row.setAlpha(0.7f);
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        float offset = event.getRawY() - dragStartY[0];
                        final int index = rows.indexOfChild(row);
                        // The other row is moved, because the dragged row would lose the touch
                        // if it's removed from the layout.
                        if (offset > 0 && index < rows.getChildCount() - 1) {
                            View next = rows.getChildAt(index + 1);
                            if (offset > next.getHeight() / 2f) {
                                rows.removeView(next);
                                rows.addView(next, index);
                                dragStartY[0] += next.getHeight();
                                offset -= next.getHeight();
                            }
                        } else if (offset < 0 && index > 0) {
                            View previous = rows.getChildAt(index - 1);
                            if (-offset > previous.getHeight() / 2f) {
                                rows.removeView(previous);
                                rows.addView(previous, index);
                                dragStartY[0] -= previous.getHeight();
                                offset += previous.getHeight();
                            }
                        }
                        row.setTranslationY(offset);
                    }
                    case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        row.animate().translationY(0).setDuration(150).start();
                        row.setAlpha(1);
                    }
                    default -> {
                        return false;
                    }
                }
                return true;
            });
            row.addView(handle, new LinearLayout.LayoutParams(Dim.dp48, Dim.dp48));

            rows.addView(row);
        }

        CustomDialog dialog = new CustomDialog.Builder(context)
                .setTitle(getTitle())
                .setOkButton(() -> {
                    List<String> names = new ArrayList<>(rows.getChildCount());
                    for (int i = 0, count = rows.getChildCount(); i < count; i++) {
                        names.add((String) rows.getChildAt(i).getTag());
                    }
                    String newOrder = String.join(",", names);
                    boolean changed = false;
                    if (!newOrder.equals(setting.get())) {
                        setting.save(newOrder);
                        changed = true;
                    }
                    // The Shown switch of each row writes its button's setting:
                    // ON means shown, for both the Show buttons and the flipped Hide buttons.
                    for (String id : names) {
                        Switch shownSwitch = shownSwitches.get(id);
                        if (shownSwitch == null) continue;
                        if (saveShown(id, labelFor(id, finalDiscoveredButtons), shownSwitch.isChecked())) changed = true;
                    }
                    if (changed) {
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

        TextView header = new TextView(context);
        header.setText(str("morphe_navigation_buttons_order_max_icons", maxIcons));
        header.setTextColor(foregroundColor);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.setGravity(Gravity.CENTER);
        content.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView widthHint = new TextView(context);
        widthHint.setText(str("morphe_navigation_buttons_order_change_width"));
        widthHint.setTextColor(foregroundColor);
        widthHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        widthHint.setGravity(Gravity.CENTER);
        content.addView(widthHint, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView shownText = new TextView(context);
        shownText.setText(str("morphe_navigation_buttons_order_buttons_shown", shownCount, total));
        shownText.setTextColor(foregroundColor);
        shownText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        shownText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams shownParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        shownParams.bottomMargin = Dim.dp12;
        content.addView(shownText, shownParams);

        content.addView(previewBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(context);
        hint.setText(str("morphe_navigation_buttons_order_preview_hint"));
        hint.setTextColor(foregroundColor);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = Dim.dp12;
        hintParams.bottomMargin = Dim.dp12;
        content.addView(hint, hintParams);

        ScrollView scrollView = new ScrollView(context);
        scrollView.addView(rows);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f);
        scrollParams.bottomMargin = Dim.dp12;
        content.addView(scrollView, scrollParams);

        dialog.addContent(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dialog.show();
    }

    private static String labelFor(String id, Map<String, String> discoveredButtons) {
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
        return labelText == null ? id : labelText;
    }

    // If the button is in the list of the buttons shown in the last bar, it is shown.
    // A button that was never shown yet is shown unless its setting says otherwise.
    private static boolean isShown(String id, String label, List<String> shownButtons) {
        if (!shownButtons.isEmpty()) return shownButtons.contains(id);
        BooleanSetting setting = settingFor(id, label);
        return setting == null || setting.get();
    }

    // The setting behind a button. Morphe buttons are matched by pivot id,
    // native buttons by their label, because their pivot ids are the app's own.
    // Every nav button is a Show setting now: ON means shown.
    private static BooleanSetting settingFor(String id, String label) {
        return switch (id) {
            case NavigationBarPatch.SEARCH_PIVOT_IDENTIFIER -> Settings.SHOW_SEARCH_BUTTON;
            case NavigationBarPatch.SETTINGS_PIVOT_IDENTIFIER,
                 NavigationBarPatch.SETTING_BUTTON_ENUM_NAME -> Settings.SHOW_SETTINGS_BUTTON;
            case NavigationBarPatch.WATCH_LATER_PIVOT_IDENTIFIER -> Settings.SHOW_WATCH_LATER_BUTTON;
            case NavigationBarPatch.HISTORY_PIVOT_IDENTIFIER -> Settings.SHOW_HISTORY_BUTTON;
            case NavigationBarPatch.DOWNLOADS_PIVOT_IDENTIFIER -> Settings.SHOW_DOWNLOADS_BUTTON;
            case HistoryNavigation.PIVOT_IDENTIFIER -> Settings.SERIES_TRACKER_NAVIGATION_BUTTON;
            default -> switch (label) {
                case "Home" -> Settings.SHOW_HOME_BUTTON;
                case "Shorts" -> Settings.SHOW_SHORTS_BUTTON;
                case "Create" -> Settings.SHOW_CREATE_BUTTON;
                case "Subscriptions" -> Settings.SHOW_SUBSCRIPTIONS_BUTTON;
                case "You", "Library" -> Settings.SHOW_YOU_BUTTON;
                default -> null;
            };
        };
    }

    // Saves the Shown switch of a button. Returns true if the setting changed.
    private static boolean saveShown(String id, String label, boolean shown) {
        BooleanSetting setting = settingFor(id, label);
        if (setting == null || setting.get() == shown) return false;
        setting.save(shown);
        return true;
    }

    // Fallback symbol for a button with no recorded icon yet.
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
