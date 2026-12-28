package com.qwen.photowidget;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

/** Minimal HSV color picker built on the framework AlertDialog: no dependencies. */
final class ColorPickerDialog {

    interface OnColorPicked {
        void onColorPicked(int color);
    }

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

        float[] hsv = new float[3];
        Color.colorToHSV(initialColor, hsv);
        h.setProgress(Math.round(hsv[0]));
        s.setProgress(Math.round(hsv[1] * 100));
        v.setProgress(Math.round(hsv[2] * 100));

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                int color = currentColor(h, s, v);
                preview.setBackgroundColor(color);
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
