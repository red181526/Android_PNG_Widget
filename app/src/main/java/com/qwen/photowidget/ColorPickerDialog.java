package com.qwen.photowidget;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Minimal HSV color picker built on the framework AlertDialog: no dependencies. */
final class ColorPickerDialog {

    interface OnColorPicked {
        void onColorPicked(int color);
    }

    /** Quick palette shown as evenly spaced tiles above the sliders. */
    private static final int[] PRESETS = {
            0xFF000000, 0xFFFFFFFF, 0xFFE53935, 0xFFFB8C00,
            0xFFFDD835, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA
    };

    private ColorPickerDialog() {
    }

    static void show(Context context, int initialColor, final OnColorPicked listener) {
        View content = LayoutInflater.from(context)
                .inflate(R.layout.dialog_color_picker, null);
        final View preview = content.findViewById(R.id.color_preview);
        final TextView hex = content.findViewById(R.id.color_hex);
        final SeekBar h = content.findViewById(R.id.seek_h);
        final SeekBar s = content.findViewById(R.id.seek_s);
        final SeekBar v = content.findViewById(R.id.seek_v);

        final float density = context.getResources().getDisplayMetrics().density;
        final int border = context.getResources().getColor(R.color.swatch_border);

        final GradientDrawable previewBg = new GradientDrawable();
        previewBg.setShape(GradientDrawable.RECTANGLE);
        previewBg.setCornerRadius(16f * density);
        previewBg.setStroke(Math.max(1, Math.round(density)), border);
        preview.setBackground(previewBg);

        float[] hsv = new float[3];
        Color.colorToHSV(initialColor, hsv);
        h.setProgress(Math.round(hsv[0]));
        s.setProgress(Math.round(hsv[1] * 100));
        v.setProgress(Math.round(hsv[2] * 100));

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                int color = currentColor(h, s, v);
                previewBg.setColor(color);
                hex.setText(String.format("#%06X", 0xFFFFFF & color));
            }
        };
        refresh.run();

        SeekBar.OnSeekBarChangeListener change = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                refresh.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        };
        h.setOnSeekBarChangeListener(change);
        s.setOnSeekBarChangeListener(change);
        v.setOnSeekBarChangeListener(change);

        // Quick palette: tapping a tile jumps the sliders to that color.
        LinearLayout presetRow = content.findViewById(R.id.preset_row);
        for (int i = 0; i < PRESETS.length; i++) {
            final int preset = PRESETS[i];
            View tile = new View(context);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Math.round(30 * density), 1f);
            if (i > 0) {
                lp.setMarginStart(Math.round(6 * density));
            }
            tile.setLayoutParams(lp);
            GradientDrawable tileBg = new GradientDrawable();
            tileBg.setShape(GradientDrawable.RECTANGLE);
            tileBg.setCornerRadius(9f * density);
            tileBg.setColor(preset);
            tileBg.setStroke(Math.max(1, Math.round(density)), border);
            tile.setBackground(tileBg);
            tile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    float[] presetHsv = new float[3];
                    Color.colorToHSV(preset, presetHsv);
                    h.setProgress(Math.round(presetHsv[0]));
                    s.setProgress(Math.round(presetHsv[1] * 100));
                    v.setProgress(Math.round(presetHsv[2] * 100));
                    refresh.run();
                }
            });
            presetRow.addView(tile);
        }

        new AlertDialog.Builder(context)
                .setTitle(R.string.pick_color)
                .setView(content)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        listener.onColorPicked(currentColor(h, s, v));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static int currentColor(SeekBar h, SeekBar s, SeekBar v) {
        return Color.HSVToColor(new float[]{
                h.getProgress(), s.getProgress() / 100f, v.getProgress() / 100f});
    }
}
