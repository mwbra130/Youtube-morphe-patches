/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/4374
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to Morphe contributions.
 */

package app.morphe.extension.youtube.settings.preference;

import static app.morphe.extension.shared.StringRef.str;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.preference.Preference;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.StringSetting;
import app.morphe.extension.shared.settings.preference.AbstractPreferenceFragment;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.glass.GlassCapsuleDrawable;
import app.morphe.extension.shared.ui.glass.GlassNavigationBarLayout;
import app.morphe.extension.youtube.patches.NavigationBarPatch;
import app.morphe.extension.youtube.patches.YouTubeGlassNavigationBar;
import app.morphe.extension.youtube.series.HistoryNavigation;
import app.morphe.extension.youtube.settings.Settings;

@SuppressWarnings({"unused", "deprecation"})
public class NavigationButtonsOrderPreference extends Preference {

    public NavigationButtonsOrderPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    private List<String> dialogOrder;
    private Map<String, String> dialogDiscovered;
    private List<String> dialogShownButtons;
    private Map<String, Picture> dialogIconsByLabel;
    private Map<String, Picture> dialogIconsById;
    private String dialogSelectedLabel;
    private boolean dialogShowLabels;
    private int dialogMaxIcons;
    private boolean dialogToolbar;
    private int dialogDragging = -1;
    private PreviewView dialogPreview;
    private LinearLayout dialogStrip;
    private TextView dialogShownText;
    private int dialogForegroundColor;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onClick() {
        Context context = getContext();
        dialogToolbar = Settings.TOOLBAR_BUTTONS_ORDER.key.equals(getKey());
        final StringSetting setting = dialogToolbar ? Settings.TOOLBAR_BUTTONS_ORDER : Settings.NAVIGATION_BUTTONS_ORDER;
        Map<String, String> discoveredButtons = dialogToolbar
                ? NavigationBarPatch.discoveredToolbarButtons
                : NavigationBarPatch.discoveredNavigationButtons;
        //noinspection SynchronizationOnLocalVariableOrMethodParameter
        synchronized (discoveredButtons) {
            discoveredButtons = new LinkedHashMap<>(discoveredButtons);
        }
        dialogDiscovered = discoveredButtons;
        dialogShownButtons = dialogToolbar
                ? NavigationBarPatch.toolbarButtons
                : NavigationBarPatch.navigationButtons;

        dialogOrder = new ArrayList<>();
        for (String id : setting.get().isEmpty() ? dialogShownButtons : Arrays.asList(setting.get().split(","))) {
            if (dialogDiscovered.containsKey(id) && !dialogOrder.contains(id)) {
                dialogOrder.add(id);
            }
        }
        for (String id : dialogDiscovered.keySet()) {
            if (!dialogOrder.contains(id)) {
                dialogOrder.add(id);
            }
        }

        dialogForegroundColor = ThemeUtils.getAppForegroundColor();
        final int total = dialogOrder.size();
        dialogMaxIcons = dialogToolbar ? total : NavigationBarPatch.maxNavigationBarIcons(total);

        dialogIconsByLabel = new LinkedHashMap<>();
        dialogIconsById = new LinkedHashMap<>();
        dialogSelectedLabel = "";
        dialogShowLabels = false;
        List<String> lastBarIds = NavigationBarPatch.navigationButtons;
        int buttonIndex = 0;
        for (WeakReference<View> reference : GlassNavigationBarLayout.lastButtons) {
            if (!(reference.get() instanceof ViewGroup button)) continue;
            View icon = null;
            for (int iconId : YouTubeGlassNavigationBar.BUTTON_ICONS) {
                if (icon == null && iconId != 0) icon = button.findViewById(iconId);
            }
            Picture picture = null;
            if (icon instanceof ImageView imageView && imageView.getDrawable() != null
                    && imageView.getDrawable().getConstantState() != null) {
                Drawable copy = imageView.getDrawable().getConstantState().newDrawable();
                int width = copy.getIntrinsicWidth() > 0 ? copy.getIntrinsicWidth() : Dim.dp24;
                int height = copy.getIntrinsicHeight() > 0 ? copy.getIntrinsicHeight() : Dim.dp24;
                picture = new Picture();
                Canvas canvas = picture.beginRecording(width, height);
                copy.setBounds(0, 0, width, height);
                copy.draw(canvas);
                picture.endRecording();
            } else if (icon != null && icon.getWidth() > 0 && icon.getHeight() > 0) {
                picture = new Picture();
                icon.draw(picture.beginRecording(icon.getWidth(), icon.getHeight()));
                picture.endRecording();
            }
            View label = button.findViewById(YouTubeGlassNavigationBar.BUTTON_LABEL);
            String labelText = label instanceof TextView text ? text.getText().toString() : "";
            if (picture != null && !labelText.isEmpty()) dialogIconsByLabel.put(labelText, picture);
            if (picture != null && buttonIndex < lastBarIds.size()) dialogIconsById.put(lastBarIds.get(buttonIndex), picture);
            if (button.isSelected()) dialogSelectedLabel = labelText;
            if (label instanceof TextView text && text.getVisibility() == View.VISIBLE) dialogShowLabels = true;
            buttonIndex++;
        }

        int[] values = new int[]{
                Settings.NAVIGATION_BAR_GLASS_HEIGHT.get(),
                Settings.NAVIGATION_BAR_GLASS_WIDTH.get(),
                Settings.NAVIGATION_BAR_GLASS_BUTTON_SPACING.get()
        };
        dialogPreview = new PreviewView(context, values, YouTubeGlassNavigationBar.MARGIN_HORIZONTAL, 0.5f);

        dialogStrip = new LinearLayout(context);
        dialogStrip.setOrientation(LinearLayout.HORIZONTAL);
        dialogStrip.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    dialogStrip.getParent().requestDisallowInterceptTouchEvent(true);
                    int index = (int) (event.getX() / Dim.dp48);
                    if (index < 0 || index >= dialogOrder.size()) return false;
                    dialogDragging = index;
                    refreshDialog();
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (dialogDragging < 0) return false;
                    int target = (int) (event.getX() / Dim.dp48);
                    target = Math.max(0, Math.min(target, dialogOrder.size() - 1));
                    if (target != dialogDragging) {
                        String id = dialogOrder.remove(dialogDragging);
                        dialogOrder.add(target, id);
                        dialogDragging = target;
                        refreshDialog();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dialogDragging = -1;
                    refreshDialog();
                    return true;
                }
                default -> {
                    return false;
                }
            }
        });

        CustomDialog dialog = new CustomDialog.Builder(context)
                .setTitle(getTitle())
                .setOkButton(() -> {
                    String newOrder = String.join(",", dialogOrder);
                    if (!newOrder.equals(setting.get())) {
                        setting.save(newOrder);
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
        header.setText(str("morphe_navigation_buttons_order_max_icons", dialogMaxIcons));
        header.setTextColor(dialogForegroundColor);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.setGravity(Gravity.CENTER);
        content.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView widthHint = new TextView(context);
        widthHint.setText(str("morphe_navigation_buttons_order_change_width"));
        widthHint.setTextColor(dialogForegroundColor);
        widthHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        widthHint.setGravity(Gravity.CENTER);
        content.addView(widthHint, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dialogShownText = new TextView(context);
        dialogShownText.setTextColor(dialogForegroundColor);
        dialogShownText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        dialogShownText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams shownParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        shownParams.bottomMargin = Dim.dp12;
        content.addView(dialogShownText, shownParams);

        content.addView(dialogPreview, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dim.dp(120)));

        TextView hint = new TextView(context);
        hint.setText(str("morphe_navigation_buttons_order_preview_hint"));
        hint.setTextColor(dialogForegroundColor);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = Dim.dp12;
        hintParams.bottomMargin = Dim.dp12;
        content.addView(hint, hintParams);

        HorizontalScrollView stripScroll = new HorizontalScrollView(context);
        stripScroll.addView(dialogStrip);
        LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stripParams.bottomMargin = Dim.dp12;
        content.addView(stripScroll, stripParams);

        dialog.addContent(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        refreshDialog();
        dialog.show();
    }

    private int dialogShownCount() {
        int shownCount = 0;
        for (String id : dialogOrder) {
            if (isShown(id, labelFor(id, dialogDiscovered), dialogShownButtons) && shownCount < dialogMaxIcons) shownCount++;
        }
        return shownCount;
    }

    private Picture dialogIconFor(String id, String labelText) {
        Picture picture = dialogIconsById.get(id);
        return picture != null ? picture : dialogIconsByLabel.get(labelText);
    }

    private void refreshDialog() {
        dialogShownText.setText(str("morphe_navigation_buttons_order_buttons_shown",
                dialogShownCount(), dialogOrder.size()));

        List<String> previewLabels = new ArrayList<>();
        List<Picture> previewIcons = new ArrayList<>();
        int selected = 0;
        int shownSlot = 0;
        for (String id : dialogOrder) {
            String labelText = labelFor(id, dialogDiscovered);
            if (!isShown(id, labelText, dialogShownButtons)) continue;
            if (labelText.equals(dialogSelectedLabel)) selected = previewLabels.size();
            previewLabels.add(labelText);
            previewIcons.add(dialogIconFor(id, labelText));
            shownSlot++;
            if (shownSlot >= dialogMaxIcons) break;
        }
        dialogPreview.setButtons(previewLabels, previewIcons, selected, dialogShowLabels);

        dialogStrip.removeAllViews();
        Context context = getContext();
        int onSlot = 0;
        for (int i = 0; i < dialogOrder.size(); i++) {
            String id = dialogOrder.get(i);
            String labelText = labelFor(id, dialogDiscovered);
            boolean shown = isShown(id, labelText, dialogShownButtons);
            int slot = shown ? onSlot++ : -1;

            LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            if (i == dialogDragging) {
                item.setAlpha(0.7f);
            } else if (!shown || slot >= dialogMaxIcons) {
                item.setAlpha(0.4f);
            }
            Picture picture = dialogIconFor(id, labelText);
            if (picture != null) {
                Bitmap bitmap = Bitmap.createBitmap(picture.getWidth(), picture.getHeight(), Bitmap.Config.ARGB_8888);
                new Canvas(bitmap).drawPicture(picture);
                ImageView iconView = new ImageView(context);
                iconView.setImageBitmap(bitmap);
                item.addView(iconView, new LinearLayout.LayoutParams(Dim.dp24, Dim.dp24));
            } else {
                View placeholder = new View(context);
                GradientDrawable outline = new GradientDrawable();
                outline.setStroke(Dim.dp2, dialogForegroundColor);
                outline.setCornerRadius(Dim.dp4);
                placeholder.setBackground(outline);
                item.addView(placeholder, new LinearLayout.LayoutParams(Dim.dp24, Dim.dp24));
            }
            dialogStrip.addView(item, new LinearLayout.LayoutParams(Dim.dp48, Dim.dp48));
        }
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

    private static boolean isShown(String id, String label, List<String> shownButtons) {
        if (!shownButtons.isEmpty()) return shownButtons.contains(id);
        BooleanSetting setting = settingFor(id, label);
        return setting == null || setting.get();
    }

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
                case "Notifications" -> Settings.SHOW_NOTIFICATIONS_BUTTON;
                case "You", "Library" -> Settings.SHOW_YOU_BUTTON;
                default -> null;
            };
        };
    }

    private static final class PreviewView extends View implements GlassCapsuleDrawable.Host {
        private static final int ICON_SIZE = Dim.dp24;
        private static final float LABEL_SIZE_SP = 12;

        private final List<String> labels = new ArrayList<>();
        private final List<Picture> icons = new ArrayList<>();
        private int selected;
        private boolean showLabels;
        private final int[] values;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        private final int margin;
        private final float cornerRadiusFraction;

        private final GlassCapsuleDrawable glass;
        private final Rect capsule = new Rect();
        private boolean indicatorShown = true;

        PreviewView(Context context, int[] values, int margin, float cornerRadiusFraction) {
            super(context);
            this.values = values;
            this.margin = margin;
            this.cornerRadiusFraction = cornerRadiusFraction;
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTypeface(Typeface.DEFAULT);
            labelPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LABEL_SIZE_SP,
                    context.getResources().getDisplayMetrics()));
            glass = new GlassCapsuleDrawable(this, this, 1);
        }

        void setButtons(List<String> labels, List<Picture> icons, int selected, boolean showLabels) {
            this.labels.clear();
            this.labels.addAll(labels);
            this.icons.clear();
            this.icons.addAll(icons);
            this.selected = selected;
            this.showLabels = showLabels;
            invalidate();
        }

        void setStyle(float opacityScale, boolean lightTint, float rimScale, @ColorInt int tintColor,
                      boolean indicatorShown) {
            glass.setStyle(opacityScale, lightTint, rimScale);
            glass.setTintColor(tintColor);
            this.indicatorShown = indicatorShown;
            invalidate();
        }

        @Override
        public void getCapsule(Rect bounds, RectF out) {
            out.set(bounds);
        }

        @Nullable
        @Override
        public View getSelectedTabView() {
            return null;
        }

        @Override
        public float getCornerRadius(RectF capsule) {
            return capsule.height() * cornerRadiusFraction;
        }

        int getContentWidth() {
            int width = GlassNavigationBarLayout.lastContentWidth;
            if (width > 0) return width;

            width = ICON_SIZE;
            if (showLabels) {
                for (String label : labels) {
                    width = Math.max(width, (int) Math.ceil(labelPaint.measureText(label)));
                }
            }
            return width;
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            final boolean dark = Utils.isDarkModeEnabled();
            final int foreground = ThemeUtils.getAppForegroundColor();
            final float width = getWidth();
            final float height = getHeight();
            final float corner = Dim.dp12;

            final int screenWidth = getResources().getDisplayMetrics().widthPixels;
            final float scale = width / screenWidth;
            rect.set(0, 0, width, height);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dark ? Color.rgb(24, 24, 24) : Color.rgb(236, 236, 236));
            canvas.drawRoundRect(rect, corner, corner, paint);

            paint.setColor(dark ? Color.rgb(70, 90, 130) : Color.rgb(150, 180, 230));
            rect.set(width * 0.06f, height * 0.12f, width * 0.55f, height * 0.95f);
            canvas.drawRoundRect(rect, corner, corner, paint);
            paint.setColor(dark ? Color.rgb(130, 70, 70) : Color.rgb(240, 170, 160));
            rect.set(width * 0.6f, height * 0.12f, width * 0.94f, height * 0.95f);
            canvas.drawRoundRect(rect, corner, corner, paint);

            final int buttons = Math.max(1, labels.size());
            final int contentWidth = getContentWidth();
            final int contentHeight = GlassNavigationBarLayout.lastContentHeight > 0
                    ? GlassNavigationBarLayout.lastContentHeight
                    : ICON_SIZE + (showLabels ? Dim.dp4 + Math.round(labelPaint.getTextSize() * 1.25f) : 0);
            final int baseHeight = GlassNavigationBarLayout.lastBaseHeight > 0 ? GlassNavigationBarLayout.lastBaseHeight : Dim.dp48;
            final int[] layout = GlassNavigationBarLayout.getButtonsLayout(screenWidth, buttons, contentWidth,
                    GlassNavigationBarLayout.lastMinButtonWidth, values[1], Dim.dp(values[2]), margin);
            final int shownButtons = layout[0];
            final float buttonWidth = layout[1] * scale;
            final float capsuleHeight = GlassNavigationBarLayout.getCapsuleHeight(baseHeight, contentHeight, values[0]) * scale;
            final float capsuleWidth = shownButtons * buttonWidth;
            final float left = (width - capsuleWidth) / 2;
            final float bottom = height - Dim.dp10 * scale;
            final float top = bottom - capsuleHeight;
            capsule.set(Math.round(left), Math.round(top), Math.round(left + capsuleWidth), Math.round(bottom));
            glass.setBounds(capsule);
            glass.draw(canvas);

            final int selectedButton = Math.min(selected, buttons - 1);
            final int selectedSlot = Math.min(selectedButton, shownButtons - 1);
            final float inset = Dim.dp4 * scale;
            if (indicatorShown) {
                final float selectedLeft = left + buttonWidth * selectedSlot;
                paint.setColor(dark ? 0x26FFFFFF : 0x14000000);
                rect.set(selectedLeft + inset, top + inset, selectedLeft + buttonWidth - inset, bottom - inset);
                final float indicatorRadius = GlassCapsuleDrawable.getIndicatorRadius(
                        capsuleHeight * cornerRadiusFraction, capsuleHeight - 2 * inset);
                canvas.drawRoundRect(rect, indicatorRadius, indicatorRadius, paint);
            }

            final float iconSize = ICON_SIZE * scale;
            final float contentTop = top + (capsuleHeight - contentHeight * scale) / 2;
            labelPaint.setColor(foreground);
            final float labelSize = labelPaint.getTextSize();
            labelPaint.setTextSize(labelSize * scale);
            paint.setColor(foreground);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1, Dim.dp2 * scale));
            for (int i = 0; i < shownButtons; i++) {
                final int button = i == selectedSlot ? selectedButton : i;
                final float center = left + buttonWidth * (i + 0.5f);
                Picture icon = button < icons.size() ? icons.get(button) : null;
                if (icon != null) {
                    final float iconWidth = icon.getWidth() * scale;
                    rect.set(center - iconWidth / 2, contentTop, center + iconWidth / 2,
                            contentTop + icon.getHeight() * scale);
                    canvas.drawPicture(icon, rect);
                } else {
                    rect.set(center - iconSize / 2, contentTop, center + iconSize / 2, contentTop + iconSize);
                    rect.inset(iconSize / 8, iconSize / 8);
                    canvas.drawRoundRect(rect, iconSize / 6, iconSize / 6, paint);
                }
                if (showLabels && button < labels.size()) {
                    canvas.drawText(TextUtils.ellipsize(labels.get(button), labelPaint, buttonWidth - 2 * inset,
                                    TextUtils.TruncateAt.END).toString(),
                            center, contentTop + contentHeight * scale - labelPaint.descent(), labelPaint);
                }
            }
            paint.setStyle(Paint.Style.FILL);
            labelPaint.setTextSize(labelSize);
        }
    }
}
