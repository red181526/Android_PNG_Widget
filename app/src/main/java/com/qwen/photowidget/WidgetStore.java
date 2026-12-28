package com.qwen.photowidget;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Keeps one private PNG copy per widget instance.
 *
 * We copy the bytes instead of holding a content:// URI so the widget keeps working after
 * reboots, after the source file is deleted/moved, and without any storage permission.
 * PNG re-encoding is lossless and keeps the alpha channel intact.
 */
final class WidgetStore {

    private static final String TAG = "PngWidget";
    private static final String PREFS = "png_widget_store";
    private static final String KEY_PREFIX = "image_";

    private WidgetStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static File imageFile(Context context, int appWidgetId) {
        return new File(context.getApplicationContext().getFilesDir(),
                "widget_" + appWidgetId + ".png");
    }

    static boolean hasImage(Context context, int appWidgetId) {
        return prefs(context).getBoolean(KEY_PREFIX + appWidgetId, false)
                && imageFile(context, appWidgetId).exists();
    }

    static boolean save(Context context, int appWidgetId, Bitmap bitmap) {
        File target = imageFile(context, appWidgetId);
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        OutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                return false;
            }
            out.flush();
            out.close();
            out = null;
            if (target.exists() && !target.delete()) {
                return false;
            }
            if (!tmp.renameTo(target)) {
                return false;
            }
            prefs(context).edit().putBoolean(KEY_PREFIX + appWidgetId, true).apply();
            return true;
        } catch (IOException e) {
            Log.e(TAG, "Could not save widget image", e);
            return false;
        } catch (OutOfMemoryError e) {
            Log.e(TAG, "Out of memory saving widget image", e);
            return false;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    static Bitmap load(Context context, int appWidgetId) {
        return load(context, appWidgetId, 0);
    }

    /**
     * @param maxSideHint when &gt; 0, subsample the decode so the longest side lands near this
     *                    value. Keeps resize callbacks cheap for very large source pictures.
     */
    static Bitmap load(Context context, int appWidgetId, int maxSideHint) {
        if (!hasImage(context, appWidgetId)) {
            return null;
        }
        String path = imageFile(context, appWidgetId).getAbsolutePath();
        try {
            int sampleSize = 1;
            if (maxSideHint > 0) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, bounds);
                int longest = Math.max(bounds.outWidth, bounds.outHeight);
                while (longest / (sampleSize * 2) >= maxSideHint) {
                    sampleSize *= 2;
                }
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.ARGB_8888; // keep alpha
            options.inSampleSize = sampleSize;
            Bitmap bitmap = BitmapFactory.decodeFile(path, options);
            if (bitmap != null) {
                // Guarantee the renderer blends the alpha channel instead of treating
                // the picture as opaque (some decoders clear the flag on RGBA PNGs).
                bitmap.setHasAlpha(true);
            }
            return bitmap;
        } catch (Throwable t) {
            Log.e(TAG, "Could not decode widget image", t);
            return null;
        }
    }

    static void delete(Context context, int appWidgetId) {
        prefs(context).edit().remove(KEY_PREFIX + appWidgetId).apply();
        File file = imageFile(context, appWidgetId);
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        if (tmp.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }
}
