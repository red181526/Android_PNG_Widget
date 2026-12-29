package com.qwen.photowidget;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.Locale;

/**
 * The PNG editor opened by long-press -> Edit on the widget (and by the app's Edit button).
 *
 * - Live preview on a checkerboard so transparency is visible.
 * - Alpha channel: turn luminance / inverted luminance / red / green / blue into the
 *   alpha channel, so opaque JPGs (and other formats) become transparent pictures.
 * - Hue / saturation / invert previewed with a ColorFilter, baked in on Apply.
 * - Replace one color with another (red -> green, black -> white, ...) with a tolerance.
 * - Fill with one color or a linear gradient, keeping the alpha channel untouched.
 * - Open a new file, save back to the widget's private store, export to Downloads.
 *
 * Every edit produces a new bitmap; the previous one goes on a small undo stack.
 */
public class EditorActivity extends Activity {

    private static final String TAG = "PngWidget";
    private static final int MAX_UNDO = 6;
    /** "Royal green" preset offered as a visible color when building an alpha channel. */
    private static final int ROYAL_GREEN = 0xFF136207;
    private static final String STATE_PICKER_LAUNCHED = "editor_picker_launched";
    static final int REQUEST_OPEN = 4301;
    static final int REQUEST_EXPORT = 4302;

    private int appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

    /** The picture as loaded/opened; Reset returns to it. Never mutated. */
    private Bitmap original;
    /** The currently committed picture; the preview shows it plus the pending ColorFilter. */
    private Bitmap base;
    private final ArrayDeque<Bitmap> undo = new ArrayDeque<>();
    private boolean busy = false;
    private boolean pickerLaunched = false;
    private Bitmap pendingExport;
    private Bitmap.CompressFormat pendingExportFormat = Bitmap.CompressFormat.PNG;

    private int fromColor = Color.RED;
    private int toColor = Color.GREEN;
    private int fillA = 0xFF4F46E5;
    private int fillB = 0xFF22D3EE;
    /** Flat color used when a swatch (black/white/royal green/custom) is the visible color. */
    private int visibleColor = Color.BLACK;
    private int customColor = 0xFF4F46E5;

    private ImageView preview;
    private TextView emptyLabel;
    private ProgressBar progress;
    private SeekBar hueBar, satBar, toleranceBar, angleBar;
    private TextView hueValue, satValue, toleranceValue, angleValue;
    private CompoundButton invertCheck, pickCheck;
    private TextView dimsLabel;
    private RadioGroup fillMode;
    private RadioGroup editorTabs;
    private View pageAlpha, pageAdjust, pageReplace, pageFill, pageCrop;
    private CropOverlayView cropOverlay;
    private RadioGroup cropAspect;
    private TextView cropValue;
    private Button applyCropBtn, resetCropBtn;
    private RadioGroup alphaPrimary, alphaChannels, visibleModeGroup;
    private Button alphaBlackSwatch, alphaWhiteSwatch, alphaRoyalSwatch, alphaCustomSwatch;
    private Button fromSwatch, toSwatch, fillASwatch, fillBSwatch;
    private Button undoBtn, resetBtn, applyAdjustBtn, resetAdjustBtn,
            applyReplaceBtn, applyFillBtn, applyAlphaBtn, openBtn, saveBtn, exportBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        appWidgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        ((TextView) findViewById(R.id.editor_title)).setText(R.string.editor_title);
        ((TextView) findViewById(R.id.editor_subtitle)).setText(
                getString(R.string.widget_instance, appWidgetId));
        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        dimsLabel = findViewById(R.id.editor_dims);
        preview = findViewById(R.id.editor_preview);
        emptyLabel = findViewById(R.id.editor_empty);
        progress = findViewById(R.id.editor_progress);
        hueBar = findViewById(R.id.seek_hue);
        satBar = findViewById(R.id.seek_sat);
        toleranceBar = findViewById(R.id.seek_tolerance);
        angleBar = findViewById(R.id.seek_angle);
        hueValue = findViewById(R.id.val_hue);
        satValue = findViewById(R.id.val_sat);
        toleranceValue = findViewById(R.id.val_tolerance);
        angleValue = findViewById(R.id.val_angle);
        invertCheck = findViewById(R.id.chk_invert);
        pickCheck = findViewById(R.id.chk_pick_from_image);
        fillMode = findViewById(R.id.fill_mode);
        editorTabs = findViewById(R.id.editor_tabs);
        pageAlpha = findViewById(R.id.page_alpha);
        pageAdjust = findViewById(R.id.page_adjust);
        pageReplace = findViewById(R.id.page_replace);
        pageFill = findViewById(R.id.page_fill);
        pageCrop = findViewById(R.id.page_crop);
        alphaPrimary = findViewById(R.id.alpha_source_primary);
        alphaChannels = findViewById(R.id.alpha_source_channels);
        visibleModeGroup = findViewById(R.id.visible_mode);
        alphaBlackSwatch = findViewById(R.id.btn_alpha_black);
        alphaWhiteSwatch = findViewById(R.id.btn_alpha_white);
        alphaRoyalSwatch = findViewById(R.id.btn_alpha_royal);
        alphaCustomSwatch = findViewById(R.id.btn_alpha_custom);
        applyAlphaBtn = findViewById(R.id.btn_apply_alpha);
        fromSwatch = findViewById(R.id.btn_from_color);
        toSwatch = findViewById(R.id.btn_to_color);
        fillASwatch = findViewById(R.id.btn_fill_a);
        fillBSwatch = findViewById(R.id.btn_fill_b);
        undoBtn = findViewById(R.id.btn_undo);
        resetBtn = findViewById(R.id.btn_reset);
        applyAdjustBtn = findViewById(R.id.btn_apply_adjust);
        resetAdjustBtn = findViewById(R.id.btn_reset_adjust);
        applyReplaceBtn = findViewById(R.id.btn_apply_replace);
        applyFillBtn = findViewById(R.id.btn_apply_fill);
        openBtn = findViewById(R.id.btn_open);
        saveBtn = findViewById(R.id.btn_save);
        exportBtn = findViewById(R.id.btn_export);
        cropOverlay = findViewById(R.id.crop_overlay);
        cropAspect = findViewById(R.id.crop_aspect);
        cropValue = findViewById(R.id.val_crop);
        applyCropBtn = findViewById(R.id.btn_apply_crop);
        resetCropBtn = findViewById(R.id.btn_reset_crop);
        cropOverlay.bind(preview, cropChanged);

        findViewById(R.id.preview_frame).setBackground(checkerboard());
        wireControls();
        showTabPage(editorTabs.getCheckedRadioButtonId());

        original = base = WidgetStore.load(this, appWidgetId);
        resetAdjustControls();
        updatePreview();

        if (savedInstanceState != null) {
            pickerLaunched = savedInstanceState.getBoolean(STATE_PICKER_LAUNCHED, false);
        }
        if (base == null && !pickerLaunched) {
            pickerLaunched = true;
            openPicker();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_PICKER_LAUNCHED, pickerLaunched);
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) {
            clearUndo();
            if (base != null && base != original) {
                base.recycle();
            }
            if (original != null) {
                original.recycle();
            }
            if (pendingExport != null) {
                pendingExport.recycle();
                pendingExport = null;
            }
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ wiring

    private void wireControls() {
        SeekBar.OnSeekBarChangeListener adjustListener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                updateAdjustLabels();
                applyPreviewFilter();
                updateButtons();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        };
        hueBar.setOnSeekBarChangeListener(adjustListener);
        satBar.setOnSeekBarChangeListener(adjustListener);
        invertCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                applyPreviewFilter();
                updateButtons();
            }
        });

        toleranceBar.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                toleranceValue.setText(String.valueOf(progress));
            }
        });
        angleBar.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                angleValue.setText(progress + "°");
            }
        });

        fromSwatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ColorPickerDialog.show(EditorActivity.this, fromColor, new ColorPickerDialog.OnColorPicked() {
                    @Override
                    public void onColorPicked(int color) {
                        fromColor = color;
                        updateSwatches();
                    }
                });
            }
        });
        toSwatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ColorPickerDialog.show(EditorActivity.this, toColor, new ColorPickerDialog.OnColorPicked() {
                    @Override
                    public void onColorPicked(int color) {
                        toColor = color;
                        updateSwatches();
                    }
                });
            }
        });
        fillASwatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ColorPickerDialog.show(EditorActivity.this, fillA, new ColorPickerDialog.OnColorPicked() {
                    @Override
                    public void onColorPicked(int color) {
                        fillA = color;
                        updateSwatches();
                    }
                });
            }
        });
        fillBSwatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ColorPickerDialog.show(EditorActivity.this, fillB, new ColorPickerDialog.OnColorPicked() {
                    @Override
                    public void onColorPicked(int color) {
                        fillB = color;
                        updateSwatches();
                    }
                });
            }
        });

        editorTabs.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                showTabPage(checkedId);
            }
        });

        cropAspect.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                float ratio = 0f;
                if (checkedId == R.id.radio_crop_square) {
                    ratio = 1f;
                } else if (checkedId == R.id.radio_crop_4_3) {
                    ratio = 4f / 3f;
                } else if (checkedId == R.id.radio_crop_16_9) {
                    ratio = 16f / 9f;
                }
                cropOverlay.setAspectRatio(ratio);
            }
        });
        resetCropBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cropAspect.check(R.id.radio_crop_free);
                cropOverlay.resetCrop();
            }
        });
        applyCropBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final Bitmap src = base;
                if (src == null) {
                    return;
                }
                RectF f = cropOverlay.getCropFraction();
                final int left = Math.round(f.left * src.getWidth());
                final int top = Math.round(f.top * src.getHeight());
                final int right = Math.round(f.right * src.getWidth());
                final int bottom = Math.round(f.bottom * src.getHeight());
                runBitmapOp(new BitmapOp() {
                    @Override
                    public Bitmap run() {
                        return PngEditor.crop(src, left, top, right, bottom);
                    }
                }, COMMIT);
            }
        });

        fillMode.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                boolean gradient = isGradientMode();
                fillBSwatch.setEnabled(gradient);
                fillBSwatch.setAlpha(gradient ? 1f : 0.45f);
                angleBar.setEnabled(gradient);
                angleBar.setAlpha(gradient ? 1f : 0.45f);
            }
        });

        // The five alpha sources live in two RadioGroups; keep them mutually exclusive.
        alphaPrimary.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (checkedId != -1) {
                    alphaChannels.clearCheck();
                }
            }
        });
        alphaChannels.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (checkedId != -1) {
                    alphaPrimary.clearCheck();
                }
            }
        });
        visibleModeGroup.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                updateAlphaSwatches();
            }
        });
        alphaBlackSwatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickAlphaColor(Color.BLACK);
            }
        });
        alphaWhiteSwatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickAlphaColor(Color.WHITE);
            }
        });
        alphaRoyalSwatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickAlphaColor(ROYAL_GREEN);
            }
        });
        alphaCustomSwatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ColorPickerDialog.show(EditorActivity.this, customColor, new ColorPickerDialog.OnColorPicked() {
                    @Override
                    public void onColorPicked(int color) {
                        customColor = color;
                        pickAlphaColor(color);
                    }
                });
            }
        });

        preview.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (!pickCheck.isChecked() || base == null
                        || event.getActionMasked() != MotionEvent.ACTION_UP) {
                    return false;
                }
                pickColorAt(event.getX(), event.getY());
                return true;
            }
        });

        applyAdjustBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final float hue = hue();
                final float sat = saturation();
                final boolean inv = invertCheck.isChecked();
                final Bitmap src = base;
                runBitmapOp(new BitmapOp() {
                    @Override
                    public Bitmap run() {
                        return PngEditor.adjust(src, hue, sat, inv);
                    }
                }, new OpDone() {
                    @Override
                    public void accept(Bitmap result) {
                        if (result != null) {
                            commit(result);
                            resetAdjustControls();
                        }
                    }
                });
            }
        });
        resetAdjustBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetAdjustControls();
            }
        });

        applyReplaceBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final Bitmap src = base;
                final int from = fromColor, to = toColor, tol = toleranceBar.getProgress();
                runBitmapOp(new BitmapOp() {
                    @Override
                    public Bitmap run() {
                        return PngEditor.replaceColor(src, from, to, tol);
                    }
                }, COMMIT);
            }
        });

        applyFillBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final Bitmap src = base;
                final boolean gradient = isGradientMode();
                final int a = fillA, b = fillB;
                final float angle = angleBar.getProgress();
                runBitmapOp(new BitmapOp() {
                    @Override
                    public Bitmap run() {
                        return gradient ? PngEditor.fillGradient(src, a, b, angle)
                                : PngEditor.fillColor(src, a);
                    }
                }, COMMIT);
            }
        });

        applyAlphaBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final Bitmap src = base;
                final int source = alphaSource();
                final int mode = visibleMode();
                final int color = visibleColor;
                runBitmapOp(new BitmapOp() {
                    @Override
                    public Bitmap run() {
                        return PngEditor.applyAlpha(src, source, mode, color);
                    }
                }, COMMIT);
            }
        });

        undoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                undo();
            }
        });
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetToOriginal();
            }
        });
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPicker();
            }
        });
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveToWidget();
            }
        });
        exportBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportImage();
            }
        });

        updateSwatches();
        updateAlphaSwatches();
        fillBSwatch.setEnabled(isGradientMode());
        fillBSwatch.setAlpha(isGradientMode() ? 1f : 0.45f);
        angleBar.setEnabled(isGradientMode());
        angleBar.setAlpha(isGradientMode() ? 1f : 0.45f);
        toleranceValue.setText(String.valueOf(toleranceBar.getProgress()));
        angleValue.setText(angleBar.getProgress() + "°");
    }

    private abstract static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }

    // ------------------------------------------------------------------ preview state

    /** Shows only the selected editing section; the preview above the tabs stays visible. */
    private void showTabPage(int checkedId) {
        pageAlpha.setVisibility(checkedId == R.id.radio_tab_alpha ? View.VISIBLE : View.GONE);
        pageAdjust.setVisibility(checkedId == R.id.radio_tab_adjust ? View.VISIBLE : View.GONE);
        pageReplace.setVisibility(checkedId == R.id.radio_tab_replace ? View.VISIBLE : View.GONE);
        pageFill.setVisibility(checkedId == R.id.radio_tab_fill ? View.VISIBLE : View.GONE);
        boolean crop = checkedId == R.id.radio_tab_crop;
        pageCrop.setVisibility(crop ? View.VISIBLE : View.GONE);
        cropOverlay.setVisibility(crop && base != null ? View.VISIBLE : View.GONE);
        if (crop) {
            // Start each crop session from the whole picture, free-form.
            cropAspect.check(R.id.radio_crop_free);
            cropOverlay.resetCrop();
            updateCropInfo();
        }
    }

    private final CropOverlayView.OnCropChanged cropChanged = new CropOverlayView.OnCropChanged() {
        @Override
        public void onCropChanged() {
            updateCropInfo();
            updateButtons();
        }
    };

    /** Live "W × H" of the crop output, in source pixels. */
    private void updateCropInfo() {
        if (base == null) {
            cropValue.setText("—");
            return;
        }
        RectF f = cropOverlay.getCropFraction();
        int w = Math.max(1, Math.round((f.right - f.left) * base.getWidth()));
        int h = Math.max(1, Math.round((f.bottom - f.top) * base.getHeight()));
        cropValue.setText(w + " × " + h);
    }

    private float hue() {
        return hueBar.getProgress() - 180;
    }

    private float saturation() {
        return satBar.getProgress() / 100f;
    }

    private boolean isGradientMode() {
        return fillMode.getCheckedRadioButtonId() == R.id.radio_gradient;
    }

    private int alphaSource() {
        int id = alphaChannels.getCheckedRadioButtonId();
        if (id == R.id.radio_alpha_red) {
            return PngEditor.ALPHA_RED;
        }
        if (id == R.id.radio_alpha_green) {
            return PngEditor.ALPHA_GREEN;
        }
        if (id == R.id.radio_alpha_blue) {
            return PngEditor.ALPHA_BLUE;
        }
        if (alphaPrimary.getCheckedRadioButtonId() == R.id.radio_alpha_inv_lum) {
            return PngEditor.ALPHA_INVERT_LUMINANCE;
        }
        return PngEditor.ALPHA_LUMINANCE;
    }

    private int visibleMode() {
        int id = visibleModeGroup.getCheckedRadioButtonId();
        if (id == R.id.radio_visible_lum) {
            return PngEditor.COLOR_LUMINANCE;
        }
        if (id == R.id.radio_visible_invert) {
            return PngEditor.COLOR_INVERT_LUMINANCE;
        }
        if (id == R.id.radio_visible_image) {
            return PngEditor.COLOR_IMAGE;
        }
        return PngEditor.COLOR_FLAT; // no segment checked: a color swatch was picked
    }

    private void pickAlphaColor(int color) {
        visibleColor = color;
        visibleModeGroup.clearCheck();
        updateAlphaSwatches();
    }

    private boolean hasPendingAdjust() {
        return hue() != 0 || saturation() != 1f || invertCheck.isChecked();
    }

    private void resetAdjustControls() {
        hueBar.setProgress(180);
        satBar.setProgress(100);
        invertCheck.setChecked(false);
        updateAdjustLabels();
        applyPreviewFilter();
        updateButtons();
    }

    private void updateAdjustLabels() {
        hueValue.setText(String.format(Locale.US, "%+d°", (int) hue()));
        satValue.setText(satBar.getProgress() + "%");
    }

    private void applyPreviewFilter() {
        if (hasPendingAdjust()) {
            preview.setColorFilter(new ColorMatrixColorFilter(
                    PngEditor.matrix(hue(), saturation(), invertCheck.isChecked())));
        } else {
            preview.clearColorFilter();
        }
    }

    private void updatePreview() {
        preview.setImageBitmap(base);
        emptyLabel.setVisibility(base == null ? View.VISIBLE : View.GONE);
        if (base != null) {
            dimsLabel.setText(base.getWidth() + " × " + base.getHeight());
            dimsLabel.setVisibility(View.VISIBLE);
        } else {
            dimsLabel.setVisibility(View.GONE);
        }
        if (editorTabs.getCheckedRadioButtonId() == R.id.radio_tab_crop) {
            cropOverlay.setVisibility(base == null ? View.GONE : View.VISIBLE);
            cropOverlay.resetCrop();
        }
        applyPreviewFilter();
        updateButtons();
    }

    private void updateSwatches() {
        styleSwatch(fromSwatch, fromColor, getString(R.string.from_color));
        styleSwatch(toSwatch, toColor, getString(R.string.to_color));
        styleSwatch(fillASwatch, fillA, getString(R.string.color_a));
        styleSwatch(fillBSwatch, fillB, getString(R.string.color_b));
    }

    private void styleSwatch(Button button, int color, String label) {
        styleSwatch(button, color, label, false, true);
    }

    /** Compact swatch (no hex suffix) with an optional selection ring, for the alpha card. */
    private void styleSwatch(Button button, int color, String label, boolean selected) {
        styleSwatch(button, color, label, selected, false);
    }

    private void styleSwatch(Button button, int color, String label,
                             boolean selected, boolean showHex) {
        float density = getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(16f * density);
        bg.setColor(color);
        bg.setStroke(Math.max(1, Math.round(density * (selected ? 3f : 1f))),
                getResources().getColor(selected ? R.color.primary : R.color.swatch_border));
        button.setBackground(bg);
        button.setText(showHex
                ? label + "  #" + String.format(Locale.US, "%06X", 0xFFFFFF & color)
                : label);
        float luminance = (0.299f * Color.red(color) + 0.587f * Color.green(color)
                + 0.114f * Color.blue(color)) / 255f;
        button.setTextColor(luminance > 0.55f ? Color.BLACK : Color.WHITE);
    }

    private void updateAlphaSwatches() {
        boolean flat = visibleMode() == PngEditor.COLOR_FLAT;
        styleSwatch(alphaBlackSwatch, Color.BLACK, getString(R.string.color_black),
                flat && visibleColor == Color.BLACK);
        styleSwatch(alphaWhiteSwatch, Color.WHITE, getString(R.string.color_white),
                flat && visibleColor == Color.WHITE);
        styleSwatch(alphaRoyalSwatch, ROYAL_GREEN, getString(R.string.color_royal_green),
                flat && visibleColor == ROYAL_GREEN);
        boolean customSelected = flat && visibleColor != Color.BLACK
                && visibleColor != Color.WHITE && visibleColor != ROYAL_GREEN;
        styleSwatch(alphaCustomSwatch, customColor, getString(R.string.color_custom),
                customSelected);
    }

    /** Tile shown behind the picture so transparent areas are unmistakable. */
    private BitmapDrawable checkerboard() {
        int cell = Math.round(getResources().getDisplayMetrics().density * 10);
        Bitmap tile = Bitmap.createBitmap(cell * 2, cell * 2, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(tile);
        Paint light = new Paint();
        light.setColor(0xFFFFFFFF);
        Paint dark = new Paint();
        dark.setColor(0xFFD8D8DC);
        canvas.drawRect(0, 0, cell * 2, cell * 2, light);
        canvas.drawRect(0, 0, cell, cell, dark);
        canvas.drawRect(cell, cell, cell * 2, cell * 2, dark);
        BitmapDrawable drawable = new BitmapDrawable(getResources(), tile);
        drawable.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        return drawable;
    }

    private void pickColorAt(float viewX, float viewY) {
        Matrix inverse = new Matrix();
        if (!preview.getImageMatrix().invert(inverse)) {
            return;
        }
        float[] point = {viewX, viewY};
        inverse.mapPoints(point);
        int x = (int) point[0];
        int y = (int) point[1];
        if (x < 0 || y < 0 || x >= base.getWidth() || y >= base.getHeight()) {
            return;
        }
        int pixel = base.getPixel(x, y);
        if ((pixel >>> 24) == 0) {
            Toast.makeText(this, R.string.picked_color_transparent, Toast.LENGTH_SHORT).show();
            return;
        }
        fromColor = pixel | 0xFF000000;
        pickCheck.setChecked(false);
        updateSwatches();
    }

    // ------------------------------------------------------------------ bitmap plumbing

    private interface BitmapOp {
        Bitmap run();
    }

    private interface OpDone {
        void accept(Bitmap result);
    }

    private final OpDone COMMIT = new OpDone() {
        @Override
        public void accept(Bitmap result) {
            if (result != null) {
                commit(result);
            }
        }
    };

    private void runBitmapOp(final BitmapOp op, final OpDone done) {
        if (busy || base == null) {
            return;
        }
        setBusy(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap result = null;
                try {
                    result = op.run();
                } catch (Throwable t) {
                    Log.e(TAG, "Edit operation failed", t);
                }
                final Bitmap out = result;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        if (!isFinishing()) {
                            done.accept(out);
                        } else if (out != null) {
                            out.recycle();
                        }
                    }
                });
            }
        }, "png-editor-op").start();
    }

    private void setBusy(boolean value) {
        busy = value;
        progress.setVisibility(value ? View.VISIBLE : View.GONE);
        updateButtons();
    }

    private void updateButtons() {
        boolean hasImage = base != null;
        undoBtn.setEnabled(!busy && !undo.isEmpty());
        resetBtn.setEnabled(!busy && (base != original || hasPendingAdjust()));
        applyAdjustBtn.setEnabled(!busy && hasImage && hasPendingAdjust());
        resetAdjustBtn.setEnabled(!busy && hasPendingAdjust());
        applyReplaceBtn.setEnabled(!busy && hasImage);
        applyFillBtn.setEnabled(!busy && hasImage);
        applyAlphaBtn.setEnabled(!busy && hasImage);
        boolean cropReady = hasImage && !cropOverlay.isFullImage();
        applyCropBtn.setEnabled(!busy && cropReady);
        resetCropBtn.setEnabled(!busy && cropReady);
        openBtn.setEnabled(!busy);
        saveBtn.setEnabled(!busy && hasImage && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID);
        exportBtn.setEnabled(!busy && hasImage);
    }

    private void commit(Bitmap result) {
        // The straight-alpha ops return a non-premultiplied bitmap, which the preview ImageView
        // cannot draw (Canvas rejects non-premultiplied bitmaps). Convert once here so base is
        // always drawable; alpha is preserved exactly.
        Bitmap drawable = PngEditor.premultipliedCopy(result);
        if (drawable != result) {
            result.recycle();
        }
        if (base != null) {
            undo.addFirst(base);
            while (undo.size() > MAX_UNDO) {
                Bitmap evicted = undo.removeLast();
                if (evicted != original && evicted != drawable) {
                    evicted.recycle();
                }
            }
        }
        base = drawable;
        updatePreview();
    }

    private void undo() {
        if (busy || undo.isEmpty()) {
            return;
        }
        Bitmap previous = undo.removeFirst();
        if (base != previous && base != original) {
            base.recycle();
        }
        base = previous;
        updatePreview();
    }

    private void resetToOriginal() {
        if (busy || original == null) {
            return;
        }
        clearUndo();
        if (base != original) {
            base.recycle();
        }
        base = original;
        resetAdjustControls();
        updatePreview();
    }

    private void clearUndo() {
        for (Bitmap bitmap : undo) {
            if (bitmap != original && bitmap != base) {
                bitmap.recycle();
            }
        }
        undo.clear();
    }

    /** What Save/Export write: the committed picture plus any pending slider adjustment. */
    private Bitmap effectiveBitmap() {
        return hasPendingAdjust()
                ? PngEditor.adjust(base, hue(), saturation(), invertCheck.isChecked())
                : base;
    }

    // ------------------------------------------------------------------ open / save / export

    private void openPicker() {
        // Prefer the device's gallery app as the picker: ACTION_PICK on the images MediaStore
        // is the classic "pick from gallery" intent that opens the gallery's own photo grid,
        // not the SAF file browser. Any image format is allowed; opaque files (JPG, ...) can
        // get an alpha channel in the editor.
        Intent gallery = new Intent(Intent.ACTION_PICK);
        gallery.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*");
        if (startPicker(gallery)) {
            return;
        }
        // No gallery handles ACTION_PICK: fall back to the system chooser, then documents UI.
        Intent get = new Intent(Intent.ACTION_GET_CONTENT);
        get.addCategory(Intent.CATEGORY_OPENABLE);
        get.setType("image/*");
        if (startPicker(Intent.createChooser(get, getString(R.string.pick_image)))) {
            return;
        }
        Intent open = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        open.addCategory(Intent.CATEGORY_OPENABLE);
        open.setType("image/*");
        open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (startPicker(open)) {
            return;
        }
        Toast.makeText(this, R.string.error_no_picker, Toast.LENGTH_LONG).show();
    }

    private boolean startPicker(Intent intent) {
        try {
            startActivityForResult(intent, REQUEST_OPEN);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            if (requestCode == REQUEST_EXPORT && pendingExport != null) {
                pendingExport.recycle();
                pendingExport = null;
            }
            return;
        }
        final Uri uri = data.getData();
        if (requestCode == REQUEST_OPEN) {
            loadPickedFile(uri);
        } else if (requestCode == REQUEST_EXPORT) {
            writePendingExport(uri);
        }
    }

    private void loadPickedFile(final Uri uri) {
        if (busy) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
            // Not persistable (e.g. Photo Picker). We copy the pixels anyway.
        }
        setBusy(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap loaded = null;
                try {
                    loaded = ImageLoader.load(getContentResolver(), uri, ImageLoader.MAX_STORE_SIDE);
                } catch (Throwable t) {
                    Log.e(TAG, "Could not load picked image", t);
                }
                final Bitmap result = loaded;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        if (isFinishing()) {
                            if (result != null) {
                                result.recycle();
                            }
                            return;
                        }
                        if (result == null) {
                            Toast.makeText(EditorActivity.this, R.string.error_no_image,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        clearUndo();
                        if (base != null && base != original) {
                            base.recycle();
                        }
                        if (original != null) {
                            original.recycle();
                        }
                        original = base = result;
                        resetAdjustControls();
                        updatePreview();
                    }
                });
            }
        }, "png-editor-load").start();
    }

    private void saveToWidget() {
        if (busy || base == null || appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            return;
        }
        setBusy(true);
        final Bitmap src = base;
        final Bitmap adjusted = effectiveBitmap();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try {
                    ok = WidgetStore.save(EditorActivity.this, appWidgetId, adjusted);
                    if (ok) {
                        WidgetRenderer.render(getApplicationContext(),
                                AppWidgetManager.getInstance(getApplicationContext()), appWidgetId);
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "Could not save widget image", t);
                }
                if (adjusted != src) {
                    adjusted.recycle();
                }
                final boolean saved = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        Toast.makeText(EditorActivity.this,
                                saved ? R.string.saved_to_widget : R.string.error_save,
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        }, "png-editor-save").start();
    }

    private String exportName(boolean webp) {
        return String.format(Locale.US, "14Widget_%d_%d.%s", appWidgetId,
                System.currentTimeMillis(), webp ? "webp" : "png");
    }

    private static Bitmap.CompressFormat exportFormat(boolean webp) {
        if (!webp) {
            return Bitmap.CompressFormat.PNG;
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? Bitmap.CompressFormat.WEBP_LOSSLESS
                : Bitmap.CompressFormat.WEBP;
    }

    private void exportImage() {
        if (busy || base == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.export_title)
                .setItems(new CharSequence[]{
                                getString(R.string.export_png_option),
                                getString(R.string.export_webp_option)},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                exportAs(which == 1);
                            }
                        })
                .show();
    }

    private void exportAs(final boolean webp) {
        if (busy || base == null) {
            return;
        }
        final Bitmap src = base;
        final Bitmap adjusted = effectiveBitmap();
        final Bitmap.CompressFormat format = exportFormat(webp);
        final String mime = webp ? "image/webp" : "image/png";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            setBusy(true);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final boolean ok = exportViaMediaStore(adjusted, format, mime, webp);
                    if (adjusted != src) {
                        adjusted.recycle();
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            Toast.makeText(EditorActivity.this,
                                    ok ? R.string.exported_to : R.string.error_export,
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }, "png-editor-export").start();
        } else {
            // Before Android 10 the storage permission-free way is the system
            // "create document" UI: the user picks Downloads (or any folder).
            // The export bitmap must be independent: the editor stays usable while
            // the system dialog is up, and base may be replaced or recycled.
            pendingExport = adjusted == src ? src.copy(Bitmap.Config.ARGB_8888, true) : adjusted;
            pendingExport.setHasAlpha(true);
            pendingExportFormat = format;
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType(mime);
            intent.putExtra(Intent.EXTRA_TITLE, exportName(webp));
            try {
                startActivityForResult(intent, REQUEST_EXPORT);
            } catch (ActivityNotFoundException e) {
                pendingExport.recycle();
                pendingExport = null;
                Toast.makeText(this, R.string.error_no_picker, Toast.LENGTH_LONG).show();
            }
        }
    }

    private boolean exportViaMediaStore(Bitmap bitmap, Bitmap.CompressFormat format,
                                        String mime, boolean webp) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, exportName(webp));
        values.put(MediaStore.Downloads.MIME_TYPE, mime);
        values.put(MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/14Widget");
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = null;
        try {
            uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                return false;
            }
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) {
                return false;
            }
            try {
                bitmap.compress(format, 100, out);
                out.flush();
            } finally {
                out.close();
            }
            values.clear();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "MediaStore export failed", t);
            if (uri != null) {
                try {
                    getContentResolver().delete(uri, null, null);
                } catch (Exception ignored) {
                }
            }
            return false;
        }
    }

    private void writePendingExport(final Uri uri) {
        final Bitmap bitmap = pendingExport;
        final Bitmap.CompressFormat format = pendingExportFormat;
        pendingExport = null;
        if (bitmap == null) {
            return;
        }
        setBusy(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try {
                    OutputStream out = getContentResolver().openOutputStream(uri);
                    if (out != null) {
                        try {
                            ok = bitmap.compress(format, 100, out);
                            out.flush();
                        } finally {
                            out.close();
                        }
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "SAF export failed", t);
                }
                bitmap.recycle();
                final boolean saved = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        Toast.makeText(EditorActivity.this,
                                saved ? R.string.exported_to : R.string.error_export,
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        }, "png-editor-export").start();
    }
}
