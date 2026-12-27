package app.morphe.extension.youtube.settings.preference;

import android.app.AlertDialog;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.morphe.extension.youtube.settings.Settings;

@SuppressWarnings({"unused", "deprecation"})
public final class ShortsButtonsOrderPreference extends android.preference.Preference {

    private static final String[] TYPES = {"like", "dislike", "comment", "share", "save", "remix", "sound"};
    private static final String[] LABELS = {"Like", "Dislike", "Comment", "Share", "Save", "Remix", "Sound"};

    public ShortsButtonsOrderPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setPersistent(false);
    }

    @Override
    protected void onClick() {
        Context context = getContext();
        List<String> order = new ArrayList<>(Arrays.asList(Settings.SHORTS_BUTTONS_ORDER.get().split(",")));
        for (String type : TYPES) {
            if (!order.contains(type)) order.add(type);
        }

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * context.getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView orderTitle = new TextView(context);
        orderTitle.setText("Button order (drag up/down)");
        orderTitle.setTextSize(16);
        root.addView(orderTitle);

        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        buildRows(context, list, order);

        TextView yTitle = new TextView(context);
        int offset = Settings.SHORTS_BUTTONS_Y_OFFSET.get();
        yTitle.setText("Custom Y position: " + offset + " (negative = higher)");
        yTitle.setTextSize(16);
        yTitle.setPadding(0, pad, 0, 0);
        root.addView(yTitle);

        SeekBar seekBar = new SeekBar(context);
        seekBar.setMax(800);
        seekBar.setProgress(offset + 400);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int value = progress - 400;
                yTitle.setText("Custom Y position: " + value + " (negative = higher)");
                Settings.SHORTS_BUTTONS_Y_OFFSET.save(value);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        root.addView(seekBar);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);
        new AlertDialog.Builder(context)
                .setTitle("Shorts buttons order and Y")
                .setView(scroll)
                .setPositiveButton("Done", null)
                .show();
    }

    private void buildRows(Context context, LinearLayout list, List<String> order) {
        list.removeAllViews();
        int rowPad = (int) (12 * context.getResources().getDisplayMetrics().density);
        for (int i = 0; i < order.size(); i++) {
            String type = order.get(i);
            int labelIndex = Arrays.asList(TYPES).indexOf(type);
            TextView row = new TextView(context);
            row.setText("☰  " + (labelIndex >= 0 ? LABELS[labelIndex] : type));
            row.setTextSize(17);
            row.setPadding(rowPad, rowPad, rowPad, rowPad);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            attachDrag(row, list, order, type);
            list.addView(row);
        }
    }

    private void attachDrag(TextView row, LinearLayout list, List<String> order, String type) {
        final float[] startY = new float[1];
        row.setOnTouchListener((view, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    startY[0] = event.getRawY();
                    view.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dy = event.getRawY() - startY[0];
                    int pitch = Math.max(1, view.getHeight());
                    int index = order.indexOf(type);
                    if (dy > pitch && index < order.size() - 1) {
                        order.remove(index);
                        order.add(index + 1, type);
                        saveOrder(order);
                        startY[0] = event.getRawY();
                        buildRows(view.getContext(), list, order);
                    } else if (dy < -pitch && index > 0) {
                        order.remove(index);
                        order.add(index - 1, type);
                        saveOrder(order);
                        startY[0] = event.getRawY();
                        buildRows(view.getContext(), list, order);
                    }
                    return true;
                }
                default:
                    return true;
            }
        });
    }

    private void saveOrder(List<String> order) {
        Settings.SHORTS_BUTTONS_ORDER.save(String.join(",", order));
    }
}
