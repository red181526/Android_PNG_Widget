package com.qwen.photowidget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Small helper screen. The widget itself is not clickable, so this is where you can
 * swap the picture of an existing widget (also available via long-press -> reconfigure
 * on launchers that support it).
 */
public class MainActivity extends Activity {

    private LinearLayout widgetList;
    private TextView emptyLabel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        widgetList = findViewById(R.id.widget_list);
        emptyLabel = findViewById(R.id.txt_empty);

        Button add = findViewById(R.id.btn_add);
        final AppWidgetManager manager = AppWidgetManager.getInstance(this);
        boolean canPin = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && manager.isRequestPinAppWidgetSupported();
        add.setEnabled(canPin);
        if (!canPin) {
            add.setText(R.string.add_widget_manual);
        }
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    boolean ok = manager.requestPinAppWidget(
                            new ComponentName(MainActivity.this, PngWidgetProvider.class), null, null);
                    if (!ok) {
                        Toast.makeText(MainActivity.this, R.string.error_pin, Toast.LENGTH_LONG).show();
                    }
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshList();
    }

    private void refreshList() {
        widgetList.removeAllViews();
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        int[] ids = manager.getAppWidgetIds(new ComponentName(this, PngWidgetProvider.class));
        emptyLabel.setVisibility(ids.length == 0 ? View.VISIBLE : View.GONE);

        int pad = dp(12);
        for (final int id : ids) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(pad, pad, pad, pad);

            ImageView thumb = new ImageView(this);
            int size = dp(56);
            LinearLayout.LayoutParams thumbParams = new LinearLayout.LayoutParams(size, size);
            thumbParams.rightMargin = dp(14);
            thumb.setLayoutParams(thumbParams);
            thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Bitmap stored = WidgetStore.load(this, id);
            if (stored != null) {
                Bitmap small = WidgetRenderer.scaleToFit(stored, size, size);
                thumb.setImageBitmap(small);
                if (small != stored) {
                    stored.recycle();
                }
            } else {
                thumb.setImageResource(R.drawable.widget_placeholder);
            }
            row.addView(thumb);

            TextView label = new TextView(this);
            LinearLayout.LayoutParams labelParams =
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            label.setLayoutParams(labelParams);
            label.setText(getString(R.string.widget_instance, id));
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            row.addView(label);

            Button change = new Button(this);
            change.setText(R.string.change_image);
            change.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(MainActivity.this, WidgetConfigureActivity.class);
                    intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
                    intent.putExtra(WidgetConfigureActivity.EXTRA_FROM_APP, true);
                    startActivity(intent);
                }
            });
            row.addView(change);

            widgetList.addView(row);
        }
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }
}
