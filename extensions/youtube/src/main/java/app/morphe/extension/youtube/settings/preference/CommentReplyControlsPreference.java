/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.settings.preference;

import static app.morphe.extension.shared.StringRef.str;

import android.content.Context;
import android.preference.Preference;
import android.text.InputType;
import android.util.AttributeSet;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;

import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.IntegerSetting;
import app.morphe.extension.shared.settings.preference.AbstractPreferenceFragment;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.youtube.settings.Settings;

@SuppressWarnings({"unused", "deprecation"})
public final class CommentReplyControlsPreference extends Preference {
    public CommentReplyControlsPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onClick() {
        Context context = getContext();
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);

        RadioGroup tabs = new RadioGroup(context);
        tabs.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton videosTab = tab(context, str("morphe_comment_reply_controls_videos"));
        RadioButton shortsTab = tab(context, str("morphe_shorts_title"));
        tabs.addView(videosTab);
        tabs.addView(shortsTab);
        content.addView(tabs);

        Controls videos = new Controls(context, Settings.COMMENT_REPLIES_VIDEOS_ENABLED,
                Settings.COMMENT_REPLIES_VIDEOS_HIDE_COUNT, Settings.COMMENT_REPLIES_VIDEOS_COUNT_LIMIT,
                Settings.COMMENT_REPLIES_VIDEOS_HIDE_MORE, Settings.COMMENT_REPLIES_VIDEOS_HIDE_NESTED);
        Controls shorts = new Controls(context, Settings.COMMENT_REPLIES_SHORTS_ENABLED,
                Settings.COMMENT_REPLIES_SHORTS_HIDE_COUNT, Settings.COMMENT_REPLIES_SHORTS_COUNT_LIMIT,
                Settings.COMMENT_REPLIES_SHORTS_HIDE_MORE, Settings.COMMENT_REPLIES_SHORTS_HIDE_NESTED);
        content.addView(videos.layout);
        content.addView(shorts.layout);
        shorts.layout.setVisibility(View.GONE);
        tabs.check(videosTab.getId());
        tabs.setOnCheckedChangeListener((group, id) -> {
            final boolean showVideos = id == videosTab.getId();
            videos.layout.setVisibility(showVideos ? View.VISIBLE : View.GONE);
            shorts.layout.setVisibility(showVideos ? View.GONE : View.VISIBLE);
        });

        CustomDialog dialog = new CustomDialog.Builder(context)
                .setTitle(getTitle())
                .setOkButton()
                .setCancelButton()
                .build();
        dialog.addScrollableContent(content);
        dialog.show();
        dialog.getOkButton().setOnClickListener(v -> {
            final int videosLimit = videos.readLimit();
            final int shortsLimit = shorts.readLimit();
            if (videosLimit < 0 || shortsLimit < 0) {
                tabs.check(videosLimit < 0 ? videosTab.getId() : shortsTab.getId());
                Controls invalid = videosLimit < 0 ? videos : shorts;
                invalid.limit.setError(str("morphe_comment_reply_controls_invalid_count"));
                invalid.limit.requestFocus();
                return;
            }
            final boolean changed = videos.save(videosLimit) | shorts.save(shortsLimit);
            if (changed) {
                AbstractPreferenceFragment.setRestartNeeded();
            }
            dialog.dismiss();
        });
    }

    private static int parseLimit(String text) {
        if (text.isEmpty()) {
            return -1;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            final int digit = Character.digit(text.charAt(i), 10);
            if (digit < 0 || count > (Integer.MAX_VALUE - digit) / 10) {
                return -1;
            }
            count = count * 10 + digit;
        }
        return count;
    }

    private static RadioButton tab(Context context, String title) {
        RadioButton button = new RadioButton(context);
        button.setId(View.generateViewId());
        button.setText(title);
        button.setTextColor(ThemeUtils.getDialogTextColor());
        return button;
    }

    private static final class Controls {
        private final LinearLayout layout;
        private final Switch enabled;
        private final Switch hideCount;
        private final EditText limit;
        private final TextView limitLabel;
        private final Switch hideMore;
        private final Switch hideNested;
        private final BooleanSetting enabledSetting;
        private final BooleanSetting countSetting;
        private final IntegerSetting limitSetting;
        private final BooleanSetting moreSetting;
        private final BooleanSetting nestedSetting;

        Controls(Context context, BooleanSetting enabledSetting, BooleanSetting countSetting,
                 IntegerSetting limitSetting, BooleanSetting moreSetting, BooleanSetting nestedSetting) {
            this.enabledSetting = enabledSetting;
            this.countSetting = countSetting;
            this.limitSetting = limitSetting;
            this.moreSetting = moreSetting;
            this.nestedSetting = nestedSetting;
            layout = new LinearLayout(context);
            layout.setOrientation(LinearLayout.VERTICAL);
            enabled = CustomDialog.createSwitch(context, str("morphe_comment_reply_controls_enabled"), enabledSetting.get());
            hideCount = CustomDialog.createSwitch(context, str("morphe_comment_reply_controls_hide_count"), countSetting.get());
            limitLabel = CustomDialog.createText(context, str("morphe_comment_reply_controls_count_limit"), 14);
            limit = CustomDialog.createEditText(context);
            limit.setId(View.generateViewId());
            limitLabel.setLabelFor(limit.getId());
            limit.setInputType(InputType.TYPE_CLASS_NUMBER);
            limit.setSingleLine(true);
            limit.setText(String.valueOf(Math.max(0, limitSetting.get())));
            hideMore = CustomDialog.createSwitch(context, str("morphe_comment_reply_controls_hide_more"), moreSetting.get());
            hideNested = CustomDialog.createSwitch(context, str("morphe_comment_reply_controls_hide_nested"), nestedSetting.get());
            layout.addView(enabled);
            layout.addView(hideCount);
            layout.addView(limitLabel);
            layout.addView(limit);
            layout.addView(hideMore);
            layout.addView(hideNested);
            enabled.setOnCheckedChangeListener((button, checked) -> refresh());
            hideCount.setOnCheckedChangeListener((button, checked) -> refresh());
            refresh();
        }

        private void refresh() {
            final boolean active = enabled.isChecked();
            hideCount.setEnabled(active);
            hideMore.setEnabled(active);
            hideNested.setEnabled(active);
            final boolean countEnabled = active && hideCount.isChecked();
            limitLabel.setEnabled(countEnabled);
            limit.setEnabled(countEnabled);
        }

        private int readLimit() {
            if (!limit.isEnabled()) {
                return Math.max(0, limitSetting.get());
            }
            return parseLimit(limit.getText().toString().trim());
        }

        private boolean save(int count) {
            final boolean changed = enabledSetting.get() != enabled.isChecked()
                    || countSetting.get() != hideCount.isChecked()
                    || limitSetting.get() != count
                    || moreSetting.get() != hideMore.isChecked()
                    || nestedSetting.get() != hideNested.isChecked();
            if (changed) {
                enabledSetting.save(enabled.isChecked());
                countSetting.save(hideCount.isChecked());
                limitSetting.save(count);
                moreSetting.save(hideMore.isChecked());
                nestedSetting.save(hideNested.isChecked());
            }
            return changed;
        }
    }
}
