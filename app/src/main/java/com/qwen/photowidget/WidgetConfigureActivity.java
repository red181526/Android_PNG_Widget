package com.qwen.photowidget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

/**
 * Invisible activity that the launcher starts as soon as the widget is dropped.
 * On first placement it immediately opens the system picker, stores the chosen PNG
 * and paints the widget. On reconfigure (long-press -> Edit) it hands over to
 * {@link EditorActivity} instead.
 *
 * Cancelling the picker on first placement returns RESULT_CANCELED, which tells the
 * launcher to remove the half-added widget (standard Android widget behaviour).
 */
public class WidgetConfigureActivity extends Activity {

    public static final String EXTRA_FROM_APP = "from_app";

    private static final String TAG = "PngWidget";
    static final int REQUEST_PICK = 4201;
    private static final String STATE_PICKER_LAUNCHED = "picker_launched";

    private int appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private boolean fromApp = false;
    private boolean pickerLaunched = false;
    private boolean finished = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent launchIntent = getIntent();
        if (launchIntent != null) {
            appWidgetId = launchIntent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            fromApp = launchIntent.getBooleanExtra(EXTRA_FROM_APP, false);
        }

        // Default result: cancelled, so an abandoned widget is not left on the home screen.
        setResult(RESULT_CANCELED, new Intent()
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId));

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }

        // Long-press -> Edit (reconfigure) on a widget that already has a picture:
        // open the editor page instead of the bare file picker. The launcher gets
        // RESULT_OK right away so the widget stays on the home screen.
        if (WidgetStore.hasImage(this, appWidgetId)) {
            setResult(RESULT_OK, new Intent()
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId));
            startActivity(new Intent(this, EditorActivity.class)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId));
            finish();
            return;
        }

        if (savedInstanceState != null) {
            pickerLaunched = savedInstanceState.getBoolean(STATE_PICKER_LAUNCHED, false);
        }
        if (!pickerLaunched) {
            pickerLaunched = true;
            openPicker();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_PICKER_LAUNCHED, pickerLaunched);
    }

    private void openPicker() {
        // Prefer the device's gallery app as the picker: ACTION_PICK on the images MediaStore
        // opens the gallery's own photo grid, not the SAF file browser. Any image format is
        // allowed; opaque files (JPG, ...) can get an alpha channel in the editor.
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
        finish();
    }

    private boolean startPicker(Intent intent) {
        try {
            startActivityForResult(intent, REQUEST_PICK);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, final Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK) {
            finish();
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            // Nothing chosen. For a brand-new widget the CANCELED result makes the
            // launcher drop it; when re-picking we simply keep the existing picture.
            finish();
            return;
        }

        final Uri uri = data.getData();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
        } catch (Exception ignored) {
            // Not persistable (e.g. Photo Picker). We copy the bytes anyway.
        }

        // Decode off the main thread; the activity itself is invisible.
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bitmap = null;
                String error = null;
                try {
                    bitmap = ImageLoader.load(getContentResolver(), uri, ImageLoader.MAX_STORE_SIDE);
                } catch (Throwable t) {
                    Log.e(TAG, "Could not load picked image", t);
                }
                final Bitmap result = bitmap;
                if (result != null && !WidgetStore.save(WidgetConfigureActivity.this, appWidgetId, result)) {
                    error = getString(R.string.error_save);
                } else if (result == null) {
                    error = getString(R.string.error_no_image);
                }
                if (error == null) {
                    // Paint the widget from here too: it stays correct even if this
                    // screen was dismissed while the picture was being decoded.
                    WidgetRenderer.render(getApplicationContext(),
                            AppWidgetManager.getInstance(getApplicationContext()), appWidgetId);
                }
                final String message = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        complete(result, message);
                    }
                });
            }
        }, "png-widget-decode").start();
    }

    private void complete(Bitmap bitmap, String error) {
        if (finished || isFinishing()) {
            return;
        }
        finished = true;
        if (bitmap != null) {
            bitmap.recycle();
        }
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        setResult(RESULT_OK, new Intent()
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId));
        finish();
    }
}
