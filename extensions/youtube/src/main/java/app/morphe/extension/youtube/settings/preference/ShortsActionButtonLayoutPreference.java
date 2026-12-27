package app.morphe.extension.youtube.settings.preference;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.youtube.settings.Settings;

@SuppressWarnings({"unused", "deprecation"})
public final class ShortsActionButtonLayoutPreference extends android.preference.Preference {

    private static final String[] TYPES = {"like", "dislike", "comment", "share", "save", "remix", "sound"};
    private static final String[] LABELS = {"Like", "Dislike", "Comments", "Share", "Save", "Remix", "Sound"};
    private static final String[] ICONS = {"yt_outline_experimental_thumb_up_black_24",
            "yt_outline_experimental_thumb_down_black_24",
            "yt_outline_experimental_text_bubble_black_24",
            "yt_outline_experimental_share_black_24",
            "yt_outline_experimental_bookmark_black_24", null, null};
    private static final float[] DEFAULT_POS = {0.20f, 0.34f, 0.48f, 0.62f, 0.70f, 0.78f, 0.90f};

    private FrameLayout preview;
    private final Map<String, View> previewButtons = new HashMap<>();
    private final Map<String, Float> positions = new HashMap<>();
    private TextView dragHint;

    public ShortsActionButtonLayoutPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setPersistent(false);
    }

    private static BooleanSetting hideSetting(String type) {
        return switch (type) {
            case "like" -> Settings.HIDE_SHORTS_LIKE_BUTTON;
            case "dislike" -> Settings.HIDE_SHORTS_DISLIKE_BUTTON;
            case "comment" -> Settings.HIDE_SHORTS_COMMENTS_BUTTON;
            case "share" -> Settings.HIDE_SHORTS_SHARE_BUTTON;
            case "save" -> Settings.HIDE_SHORTS_SAVE_BUTTON;
            case "remix" -> Settings.HIDE_SHORTS_REMIX_BUTTON;
            default -> Settings.HIDE_SHORTS_SOUND_BUTTON;
        };
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onClick() {
        Context context = getContext();
        loadPositions();

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout left = new LinearLayout(context);
        left.setOrientation(LinearLayout.VERTICAL);
        preview = new FrameLayout(context);
        preview.setBackgroundColor(Color.rgb(24, 24, 24));
        preview.setLayoutParams(new LinearLayout.LayoutParams(dp(150), dp(420)));
        TextView creator = new TextView(context);
        creator.setText("@Creator\nDescription");
        creator.setTextColor(Color.WHITE);
        FrameLayout.LayoutParams creatorParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        creatorParams.gravity = Gravity.BOTTOM | Gravity.START;
        creatorParams.setMargins(dp(8), 0, 0, dp(12));
        preview.addView(creator, creatorParams);
        left.addView(preview);
        dragHint = new TextView(context);
        dragHint.setText("Drag buttons up or down to reposition them.");
        left.addView(dragHint);
        root.addView(left);

        LinearLayout right = new LinearLayout(context);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(16), 0, 0, 0);
        TextView layoutTitle = new TextView(context);
        layoutTitle.setText("Layout");
        layoutTitle.setTextSize(18);
        right.addView(layoutTitle);

        RadioGroup modes = new RadioGroup(context);
        String[][] modeData = {{"Compact", "Stack without gaps"},
                {"Original", "Keep stock positions"}, {"Custom", "Move buttons freely"}};
        Settings.ShortsButtonsLayoutMode[] modeValues = Settings.ShortsButtonsLayoutMode.values();
        for (int i = 0; i < modeData.length; i++) {
            RadioButton radio = new RadioButton(context);
            radio.setText(modeData[i][0] + "\n" + modeData[i][1]);
            radio.setId(i + 1);
            radio.setChecked(Settings.SHORTS_BUTTONS_LAYOUT_MODE.get() == modeValues[i]);
            modes.addView(radio);
        }
        modes.setOnCheckedChangeListener((group, checkedId) -> {
            Settings.SHORTS_BUTTONS_LAYOUT_MODE.save(modeValues[checkedId - 1]);
            refreshPreview();
        });
        right.addView(modes);

        TextView visibleTitle = new TextView(context);
        visibleTitle.setText("Visible buttons");
        visibleTitle.setTextSize(18);
        visibleTitle.setPadding(0, dp(16), 0, dp(8));
        right.addView(visibleTitle);

        for (int i = 0; i < TYPES.length; i++) {
            String type = TYPES[i];
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = new TextView(context);
            label.setText(LABELS[i]);
            label.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(label);
            Switch toggle = new Switch(context);
            toggle.setChecked(!hideSetting(type).get());
            toggle.setOnCheckedChangeListener((button, checked) -> {
                hideSetting(type).save(!checked);
                if (checked) ensureFreePosition(type);
                refreshPreview();
            });
            row.addView(toggle);
            right.addView(row);
        }

        ScrollView rightScroll = new ScrollView(context);
        rightScroll.addView(right);
        root.addView(rightScroll, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        buildPreviewButtons(context);
        refreshPreview();

        AlertDialog dialog = new AlertDialog.Builder(context,
                android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
                .setTitle("Action button layout")
                .setView(root)
                .setPositiveButton("Done", null)
                .create();
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
    }

    private void loadPositions() {
        positions.clear();
        for (int i = 0; i < TYPES.length; i++) positions.put(TYPES[i], DEFAULT_POS[i]);
        String value = Settings.SHORTS_BUTTONS_POSITIONS.get();
        if (value != null) {
            for (String part : value.split(",")) {
                String[] kv = part.trim().split(":");
                if (kv.length == 2 && positions.containsKey(kv[0].trim())) {
                    try {
                        float v = Float.parseFloat(kv[1]);
                        if (v >= 0f && v <= 1f) positions.put(kv[0].trim(), v);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
    }

    private void savePositions() {
        List<String> parts = new ArrayList<>();
        for (String type : TYPES) {
            parts.add(type + ":" + String.format(java.util.Locale.ROOT, "%.3f", positions.get(type)));
        }
        Settings.SHORTS_BUTTONS_POSITIONS.save(String.join(",", parts));
    }

    private void buildPreviewButtons(Context context) {
        previewButtons.clear();
        for (int i = 0; i < TYPES.length; i++) {
            LinearLayout cell = new LinearLayout(context);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            int iconId = ICONS[i] == null ? 0 : ResourceUtils.getDrawableIdentifier(ICONS[i]);
            if (iconId != 0) {
                ImageView icon = new ImageView(context);
                icon.setImageResource(iconId);
                icon.setColorFilter(Color.WHITE);
                cell.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(28)));
            } else {
                TextView glyph = new TextView(context);
                glyph.setText(LABELS[i].substring(0, 1));
                glyph.setTextColor(Color.WHITE);
                glyph.setTextSize(20);
                glyph.setGravity(Gravity.CENTER);
                cell.addView(glyph, new LinearLayout.LayoutParams(dp(28), dp(28)));
            }
            TextView label = new TextView(context);
            label.setText(LABELS[i]);
            label.setTextColor(Color.WHITE);
            label.setTextSize(10);
            label.setGravity(Gravity.CENTER);
            cell.addView(label);
            cell.setLayoutParams(new FrameLayout.LayoutParams(dp(56), dp(52)));
            attachPreviewDrag(cell, TYPES[i]);
            preview.addView(cell);
            previewButtons.put(TYPES[i], cell);
        }
    }

    private void attachPreviewDrag(View cell, String type) {
        final float[] startY = {0};
        final float[] startPos = {0};
        cell.setOnTouchListener((view, event) -> {
            if (Settings.SHORTS_BUTTONS_LAYOUT_MODE.get()
                    != Settings.ShortsButtonsLayoutMode.CUSTOM) {
                return false;
            }
            int usable = Math.max(1, preview.getHeight() - dp(52));
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN -> {
                    startY[0] = event.getRawY();
                    startPos[0] = positions.get(type);
                    view.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    float desired = startPos[0] + (event.getRawY() - startY[0]) / usable;
                    positions.put(type, resolve(type, desired));
                    refreshPreview();
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    savePositions();
                    return true;
                }
                default -> {
                    return true;
                }
            }
        });
    }

    private float resolve(String moving, float desired) {
        float height = 52f / 420f;
        float gap = 8f / 420f;
        float clamped = Math.max(0f, Math.min(1f - height, desired));
        if (isFree(moving, clamped, height, gap)) return clamped;
        for (float step = 0.01f; step <= 1f; step += 0.01f) {
            if (clamped - step >= 0 && isFree(moving, clamped - step, height, gap)) return clamped - step;
            if (clamped + step <= 1f - height && isFree(moving, clamped + step, height, gap)) {
                return clamped + step;
            }
        }
        return positions.get(moving);
    }

    private boolean isFree(String moving, float pos, float height, float gap) {
        for (String type : TYPES) {
            if (type.equals(moving) || hideSetting(type).get()) continue;
            float minSeparation = height + gap;
            if (Math.abs((pos + height / 2f) - (positions.get(type) + height / 2f)) < minSeparation) {
                return false;
            }
        }
        return true;
    }

    private void ensureFreePosition(String type) {
        positions.put(type, resolve(type, positions.get(type)));
        savePositions();
    }

    private void refreshPreview() {
        if (preview == null) return;
        Settings.ShortsButtonsLayoutMode mode = Settings.SHORTS_BUTTONS_LAYOUT_MODE.get();
        dragHint.setVisibility(mode == Settings.ShortsButtonsLayoutMode.CUSTOM
                ? View.VISIBLE : View.GONE);
        int usable = dp(420) - dp(52);
        List<String> visible = new ArrayList<>();
        for (String type : TYPES) {
            if (!hideSetting(type).get()) visible.add(type);
        }
        for (int i = 0; i < TYPES.length; i++) {
            String type = TYPES[i];
            View cell = previewButtons.get(type);
            if (cell == null) continue;
            boolean shown = visible.contains(type);
            cell.setVisibility(shown ? View.VISIBLE : View.GONE);
            if (!shown) continue;
            float pos = switch (mode) {
                case COMPACT -> 1f - (visible.size() - visible.indexOf(type)) * (60f / 420f);
                case ORIGINAL -> DEFAULT_POS[i];
                case CUSTOM -> positions.get(type);
            };
            cell.setX(dp(150) - dp(64));
            cell.setY(Math.max(0, Math.min(usable, pos * usable)));
            cell.setBackgroundColor(mode == Settings.ShortsButtonsLayoutMode.CUSTOM
                    ? Color.argb(60, 255, 255, 255) : Color.TRANSPARENT);
        }
    }
}
