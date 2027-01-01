package app.morphe.extension.youtube.settings.preference;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import app.morphe.extension.shared.StringRef;
import app.morphe.extension.shared.settings.preference.AbstractPreferenceFragment;
import app.morphe.extension.shared.settings.preference.SeekBarPreference;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.SliderMoved;
import app.morphe.extension.youtube.settings.Settings;

import java.util.Objects;

/** Uses the standard Morphe slider range and dialog, plus exact percentage entry. */
@SuppressWarnings({"unused", "deprecation"})
public final class OverlayButtonScalePreference extends SeekBarPreference {
    public OverlayButtonScalePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onClick() {
        Context context = getContext();
        var config = Objects.requireNonNull(configFor(Settings.PLAYER_OVERLAY_BUTTON_SCALE));
        int[] pending = {clampToRange(config.setting())};
        SeekBar slider = createSlider(context, config, pending[0]);
        TextView value = new TextView(context);
        value.setTextSize(16);
        TypedValue accent = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.colorAccent, accent, true)) {
            value.setTextColor(accent.data);
        }
        value.setGravity(Gravity.CENTER);
        value.setMinWidth(Dim.dp(56));
        value.setMinHeight(Dim.dp(48));
        value.setText(formatLabel(pending[0], config));
        value.setFocusable(true);
        slider.setOnSeekBarChangeListener((SliderMoved) (bar, progress, fromUser) -> {
            pending[0] = progressToValue(config, progress);
            value.setText(formatLabel(pending[0], config));
        });
        value.setOnClickListener(v -> {
            EditText input = CustomDialog.createEditText(context);
            input.setInputType(InputType.TYPE_CLASS_NUMBER);
            input.setSingleLine(true);
            input.setText(Integer.toString(pending[0]));
            input.selectAll();
            CustomDialog dialog = new CustomDialog.Builder(context)
                    .setTitle(getTitle())
                    .setEditText(input)
                    .setOkButton(() -> {
                        Integer exact = exactValue(input.getText().toString(), config.min(), config.max());
                        if (exact != null) slider.setProgress(valueToProgress(config, exact));
                    })
                    .setCancelButton()
                    .build();
            input.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    dialog.getOkButton().setEnabled(exactValue(s.toString(), config.min(), config.max()) != null);
                }
                @Override public void afterTextChanged(Editable s) {}
            });
            dialog.showWithKeyboard(input);
        });

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(slider, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(value);
        content.addView(row);
        TextView range = new TextView(context);
        range.setText(formatLabel(config.min(), config) + " – " + formatLabel(config.max(), config));
        content.addView(range);
        new CustomDialog.Builder(context)
                .setTitle(getTitle())
                .addContent(content)
                .setOkButton(() -> {
                    if (pending[0] != config.setting().get()) {
                        config.setting().save(pending[0]);
                        if (config.setting().rebootApp) AbstractPreferenceFragment.setRestartNeeded();
                    }
                })
                .setCancelButton()
                .setNeutralButton(StringRef.str("morphe_settings_reset"),
                        () -> slider.setProgress(valueToProgress(config, config.setting().defaultValue)))
                .keepOpenOnNeutralClick()
                .show();
    }

    static Integer exactValue(String input, int min, int max) {
        try {
            int value = Integer.parseInt(input.trim());
            return value >= min && value <= max ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
