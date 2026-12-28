package com.qwen.photowidget;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.Log;
import android.widget.RemoteViews;

/**
 * Builds the RemoteViews for one widget instance.
 *
 * Visual fitting is done by ImageView scaleType="fitCenter" in widget_image.xml, which
 * preserves the aspect ratio and guarantees the whole picture is shown at any widget size.
 * Here we only downscale the bitmap to roughly the widget's pixel box, so the RemoteViews
 * transaction stays small (there is a hard system limit on widget bitmap memory) while
 * staying sharp on high-density screens.
 */
public final class WidgetRenderer {

    private static final String TAG = "PngWidget";
    private static final int FALLBACK_DP = 180;
    private static final int MAX_SIDE_PX = 1600;
    private static final float OVERSAMPLE = 1.25f; // a little extra resolution for crisp edges

    private WidgetRenderer() {
    }

    public static void render(Context context, AppWidgetManager manager, int appWidgetId) {
        Context app = context.getApplicationContext();
        RemoteViews views = new RemoteViews(app.getPackageName(), R.layout.widget_image);

        if (!WidgetStore.hasImage(app, appWidgetId)) {
            views.setImageViewResource(R.id.widget_image, R.drawable.widget_placeholder);
        } else {
            int[] box = targetBoxPx(app, manager, appWidgetId);
            // Decode near the size we actually need, then fit it exactly.
            Bitmap source = WidgetStore.load(app, appWidgetId, Math.max(box[0], box[1]));
            if (source == null) {
                views.setImageViewResource(R.id.widget_image, R.drawable.widget_placeholder);
            } else {
                Bitmap fitted = scaleToFit(source, box[0], box[1]);
                views.setImageViewBitmap(R.id.widget_image, fitted);
                if (fitted != source) {
                    source.recycle();
                }
            }
        }

        try {
            manager.updateAppWidget(appWidgetId, views);
        } catch (Exception e) {
            Log.e(TAG, "updateAppWidget failed for " + appWidgetId, e);
        }
    }

    /** Largest reported widget box (either orientation), in pixels. */
    private static int[] targetBoxPx(Context app, AppWidgetManager manager, int appWidgetId) {
        int widthDp = 0;
        int heightDp = 0;
        Bundle options = manager.getAppWidgetOptions(appWidgetId);
        if (options != null) {
            widthDp = Math.max(
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0),
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0));
            heightDp = Math.max(
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0),
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0));
        }
        if (widthDp <= 0) widthDp = FALLBACK_DP;
        if (heightDp <= 0) heightDp = FALLBACK_DP;

        DisplayMetrics metrics = app.getResources().getDisplayMetrics();
        int width = Math.max(1, Math.round(widthDp * metrics.density * OVERSAMPLE));
        int height = Math.max(1, Math.round(heightDp * metrics.density * OVERSAMPLE));
        return new int[]{Math.min(width, MAX_SIDE_PX), Math.min(height, MAX_SIDE_PX)};
    }

    /** Uniform downscale so the bitmap fits inside the box. Never upscales, never crops. */
    static Bitmap scaleToFit(Bitmap source, int boxWidth, int boxHeight) {
        int sourceWidth = source.getWidth();
        int sourceHeight = source.getHeight();
        if (sourceWidth <= 0 || sourceHeight <= 0 || boxWidth <= 0 || boxHeight <= 0) {
            return source;
        }
        float scale = Math.min(boxWidth / (float) sourceWidth, boxHeight / (float) sourceHeight);
        if (scale >= 1f) {
            return source;
        }
        int width = Math.max(1, Math.round(sourceWidth * scale));
        int height = Math.max(1, Math.round(sourceHeight * scale));
        if (width == sourceWidth && height == sourceHeight) {
            return source;
        }
        try {
            Bitmap scaled = Bitmap.createScaledBitmap(source, width, height, true);
            // Scaling must not turn a transparent picture into an opaque one.
            scaled.setHasAlpha(true);
            return scaled;
        } catch (OutOfMemoryError e) {
            Log.e(TAG, "Out of memory scaling bitmap", e);
            return source;
        }
    }
}
