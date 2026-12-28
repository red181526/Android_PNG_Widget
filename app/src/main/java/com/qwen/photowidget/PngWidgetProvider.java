package com.qwen.photowidget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/**
 * Renders the picked PNG into every widget instance.
 *
 * The widget is intentionally NOT clickable: no PendingIntent is attached, so tapping
 * it on the home screen does nothing. Long-press still gives the launcher's resize handles.
 */
public class PngWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            WidgetRenderer.render(context, manager, id);
        }
    }

    /** Called while/after the user resizes the widget: re-fit the bitmap to the new box. */
    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager,
                                          int appWidgetId, Bundle newOptions) {
        WidgetRenderer.render(context, manager, appWidgetId);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            WidgetStore.delete(context, id);
        }
    }
}
