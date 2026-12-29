package com.qwen.photowidget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Small helper screen. The widget itself is not clickable, so this is where you can
 * edit the picture of an existing widget (also available via long-press -> Edit
 * on launchers that support it).
 */
public class MainActivity extends Activity {

    private LinearLayout widgetList;
    private TextView emptyLabel;
    private View emptyCard;
    private TextView countLabel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        widgetList = findViewById(R.id.widget_list);
        emptyLabel = findViewById(R.id.txt_empty);
        emptyCard = findViewById(R.id.empty_card);
        countLabel = findViewById(R.id.txt_count);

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
        boolean empty = ids.length == 0;

        emptyLabel.setVisibility(empty ? View.VISIBLE : View.GONE);
        emptyCard.setVisibility(empty ? View.VISIBLE : View.GONE);
        countLabel.setText(String.valueOf(ids.length));

        LayoutInflater inflater = LayoutInflater.from(this);
        int box = dp(46);
        for (final int id : ids) {
            View row = inflater.inflate(R.layout.item_widget_row, widgetList, false);

            ImageView thumb = row.findViewById(R.id.row_thumb);
            Bitmap stored = WidgetStore.load(this, id);
            if (stored != null) {
                Bitmap small = WidgetRenderer.scaleToFit(stored, box, box);
                thumb.setImageBitmap(small);
                if (small != stored) {
                    stored.recycle();
                }
            } else {
                thumb.setImageResource(R.drawable.widget_placeholder);
            }

            ((TextView) row.findViewById(R.id.row_title))
                    .setText(getString(R.string.widget_instance, id));

            View.OnClickListener open = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(MainActivity.this, EditorActivity.class);
                    intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
                    startActivity(intent);
                }
            };
            row.setOnClickListener(open);
            row.findViewById(R.id.row_edit).setOnClickListener(open);

            widgetList.addView(row);
        }
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }
}
