package app.morphe.extension.shared.settings.preference;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.morphe.extension.shared.settings.SharedYouTubeSettings;
import app.morphe.extension.shared.ui.CustomDialog;

@SuppressWarnings("deprecation")
public class DiscordTemplatePreference extends ResettableEditTextPreference {

    public DiscordTemplatePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public DiscordTemplatePreference(Context context) {
        super(context);
    }

    private String preview(String template) {
        String activityName = SharedYouTubeSettings.DISCORD_RPC_CUSTOM_ACTIVITY_NAME.get();
        return template
                .replace("{song.name}", "FE!N")
                .replace("{video.name}", "FE!N")
                .replace("{artist.name}", "Travis Scott")
                .replace("{channel.name}", "Travis Scott")
                .replace("{album.name}", "UTOPIA")
                .replace("{activity.name}", activityName);
    }

    @Override
    protected void showDialog(Bundle state) {
        Context context = getContext();
        EditText editText = getEditText();
        String initial = getText() != null ? getText() : "";
        editText.setText(initial);
        editText.setSelection(initial.length());

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);

        TextView label = new TextView(context);
        label.setText("Insert placeholder");
        layout.addView(label);

        String[][] chips = {
                {"+ Song", "{song.name}"},
                {"+ Artist", "{artist.name}"},
                {"+ Album", "{album.name}"},
                {"+ Activity name", "{activity.name}"},
        };
        for (int i = 0; i < chips.length; i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 2, chips.length); j++) {
                Button button = new Button(context);
                button.setText(chips[j][0]);
                String placeholder = chips[j][1];
                button.setOnClickListener(v -> {
                    int start = Math.max(editText.getSelectionStart(), 0);
                    editText.getText().insert(start, placeholder);
                });
                row.addView(button, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            }
            layout.addView(row);
        }

        TextView previewLabel = new TextView(context);
        previewLabel.setText("Preview");
        layout.addView(previewLabel);
        TextView preview = new TextView(context);
        preview.setText(preview(initial));
        layout.addView(preview);
        editText.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                preview.setText(preview(s.toString()));
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        new CustomDialog.Builder(context)
                .setTitle(getTitle() != null ? getTitle().toString() : "")
                .setEditText(editText)
                .addContent(layout)
                .setOkButton("Save", () -> {
                    String value = editText.getText().toString();
                    if (callChangeListener(value)) setText(value);
                })
                .setCancelButton()
                .setNeutralButton("Clear", () -> editText.setText(""))
                .keepOpenOnNeutralClick()
                .build()
                .show();
    }
}
