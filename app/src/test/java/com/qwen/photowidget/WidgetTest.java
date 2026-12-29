package com.qwen.photowidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAppWidgetManager;
import org.robolectric.shadows.ShadowContentResolver;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Runs the real widget code on the JVM: real layout inflation, real RemoteViews,
 * real PNG encode/decode, real picker activity lifecycle.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WidgetTest {

    private Context context;
    private AppWidgetManager manager;
    private ShadowAppWidgetManager shadowManager;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        manager = AppWidgetManager.getInstance(context);
        shadowManager = shadowOf(manager);
    }

    // ---------- helpers ----------

    /** A picture with a fully transparent border and an opaque middle, w x h. */
    private static Bitmap transparentPicture(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int border = Math.max(1, Math.min(width, height) / 10);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean inside = x >= border && x < width - border
                        && y >= border && y < height - border;
                bitmap.setPixel(x, y, inside ? Color.rgb(220, 40, 90) : Color.TRANSPARENT);
            }
        }
        return bitmap;
    }

    private File writePng(Bitmap bitmap, String name) throws Exception {
        File file = new File(context.getFilesDir(), name);
        FileOutputStream out = new FileOutputStream(file);
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.close();
        return file;
    }

    private ImageView widgetImageView(int id) {
        View root = shadowManager.getViewFor(id);
        assertNotNull("widget view was not inflated", root);
        ImageView image = root.findViewById(R.id.widget_image);
        assertNotNull(image);
        return image;
    }

    private static Bitmap renderedBitmap(ImageView view) {
        Drawable drawable = view.getDrawable();
        assertNotNull("no image rendered into the widget", drawable);
        assertTrue("expected a bitmap, got " + drawable,
                drawable instanceof android.graphics.drawable.BitmapDrawable);
        return ((android.graphics.drawable.BitmapDrawable) drawable).getBitmap();
    }

    // ---------- tests ----------

    @Test
    public void widgetLayout_isTransparent_fitsCenter_andNotClickable() {
        int id = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        View root = shadowManager.getViewFor(id);
        ImageView image = widgetImageView(id);

        assertEquals(ImageView.ScaleType.FIT_CENTER, image.getScaleType());
        assertFalse("image must not stretch", image.getAdjustViewBounds());
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, image.getLayoutParams().width);
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, image.getLayoutParams().height);

        // fully transparent widget background
        Drawable background = root.getBackground();
        if (background instanceof ColorDrawable) {
            assertEquals(0, Color.alpha(((ColorDrawable) background).getColor()));
        }
        assertNull("ImageView must have no background", image.getBackground());

        // user asked for a purely decorative widget: tapping does nothing
        assertFalse(root.isClickable());
        assertFalse(image.isClickable());
        assertFalse(root.hasOnClickListeners());
        assertFalse(image.hasOnClickListeners());
    }

    @Test
    public void pickedPng_isRenderedWithAlphaAndOriginalAspectRatio() {
        int id = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        Bitmap picture = transparentPicture(600, 300); // 2:1
        assertTrue(WidgetStore.save(context, id, picture));

        WidgetRenderer.render(context, manager, id);

        Bitmap rendered = renderedBitmap(widgetImageView(id));
        assertTrue("alpha channel must survive", rendered.hasAlpha());
        assertEquals("transparent corner must stay transparent",
                0, Color.alpha(rendered.getPixel(0, 0)));
        assertEquals("opaque centre must stay opaque",
                255, Color.alpha(rendered.getPixel(rendered.getWidth() / 2, rendered.getHeight() / 2)));
        assertEquals(2.0f, rendered.getWidth() / (float) rendered.getHeight(), 0.02f);
    }

    @Test
    public void resizing_keepsAspectRatio_andAlwaysFitsWholeImage() {
        int id = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        WidgetStore.save(context, id, transparentPicture(800, 400));

        int[][] boxes = {{40, 400}, {400, 40}, {120, 120}, {300, 220}, {600, 90}};
        for (int[] box : boxes) {
            Bundle options = new Bundle();
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, box[0]);
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, box[0]);
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, box[1]);
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, box[1]);
            manager.updateAppWidgetOptions(id, options);
            new PngWidgetProvider().onAppWidgetOptionsChanged(context, manager, id, options);

            Bitmap rendered = renderedBitmap(widgetImageView(id));
            assertEquals("aspect ratio changed for box " + box[0] + "x" + box[1],
                    2.0f, rendered.getWidth() / (float) rendered.getHeight(), 0.02f);
        }
    }

    @Test
    public void scaleToFit_fitsInsideBox_withoutCroppingOrUpscaling() {
        Bitmap landscape = Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888);
        Bitmap fitted = WidgetRenderer.scaleToFit(landscape, 200, 200);
        assertEquals(200, fitted.getWidth());
        assertEquals(100, fitted.getHeight());

        Bitmap portrait = Bitmap.createBitmap(500, 1000, Bitmap.Config.ARGB_8888);
        fitted = WidgetRenderer.scaleToFit(portrait, 200, 200);
        assertEquals(100, fitted.getWidth());
        assertEquals(200, fitted.getHeight());

        Bitmap exact = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888);
        fitted = WidgetRenderer.scaleToFit(exact, 400, 300);
        assertEquals(400, fitted.getWidth());
        assertEquals(300, fitted.getHeight());

        Bitmap small = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888);
        assertSame("must never upscale", small, WidgetRenderer.scaleToFit(small, 500, 500));
    }

    @Test
    public void droppingWidget_opensGalleryImmediately_acceptsAnyImageFormat() {
        Intent launch = new Intent(context, WidgetConfigureActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 11);
        ActivityController<WidgetConfigureActivity> controller =
                Robolectric.buildActivity(WidgetConfigureActivity.class, launch).setup();

        Intent picker = shadowOf(controller.get()).getNextStartedActivityForResult().intent;
        assertEquals("must open the gallery, not the file browser",
                Intent.ACTION_PICK, picker.getAction());
        assertEquals("picker must target the images MediaStore (the gallery)",
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, picker.getData());
        assertEquals("picker must accept any image, including JPG", "image/*", picker.getType());
        assertNull("no format restriction: opaque files get an alpha channel in the editor",
                picker.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
    }

    @Test
    public void pickingImage_storesIt_paintsWidget_andReturnsResultOk() throws Exception {
        int widgetId = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        final File png = writePng(transparentPicture(600, 300), "picked.png");
        Uri uri = Uri.parse("content://test/picked.png");
        ShadowContentResolver resolverShadow = shadowOf(context.getContentResolver());
        resolverShadow.registerInputStreamSupplier(uri, () -> {
            try {
                return new FileInputStream(png);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });

        Intent launch = new Intent(context, WidgetConfigureActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        ActivityController<WidgetConfigureActivity> controller =
                Robolectric.buildActivity(WidgetConfigureActivity.class, launch).setup();
        shadowOf(controller.get()).getNextStartedActivityForResult(); // consume picker launch

        controller.get().onActivityResult(WidgetConfigureActivity.REQUEST_PICK, Activity.RESULT_OK,
                new Intent().setData(uri));

        for (int i = 0; i < 400 && !controller.get().isFinishing(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue("activity should finish after a successful pick", controller.get().isFinishing());
        assertEquals(Activity.RESULT_OK, shadowOf(controller.get()).getResultCode());
        assertTrue("image must be stored privately for reboots", WidgetStore.hasImage(context, widgetId));

        Bitmap stored = WidgetStore.load(context, widgetId);
        assertNotNull(stored);
        assertEquals(600, stored.getWidth());
        assertEquals(300, stored.getHeight());
        assertTrue(stored.hasAlpha());
        assertEquals(0, Color.alpha(stored.getPixel(0, 0)));

        // and the widget itself now shows that picture
        WidgetRenderer.render(context, manager, widgetId);
        assertNotNull(renderedBitmap(widgetImageView(widgetId)));
    }

    @Test
    public void cancellingPicker_onFirstPlacement_removesWidget() {
        Intent launch = new Intent(context, WidgetConfigureActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 13);
        ActivityController<WidgetConfigureActivity> controller =
                Robolectric.buildActivity(WidgetConfigureActivity.class, launch).setup();
        shadowOf(controller.get()).getNextStartedActivityForResult();

        controller.get().onActivityResult(WidgetConfigureActivity.REQUEST_PICK,
                Activity.RESULT_CANCELED, null);
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(controller.get().isFinishing());
        assertEquals(Activity.RESULT_CANCELED, shadowOf(controller.get()).getResultCode());
        assertFalse(WidgetStore.hasImage(context, 13));
    }

    @Test
    public void deletingWidget_removesItsStoredImage() {
        int id = 21;
        WidgetStore.save(context, id, transparentPicture(100, 100));
        assertTrue(WidgetStore.hasImage(context, id));
        new PngWidgetProvider().onDeleted(context, new int[]{id});
        assertFalse(WidgetStore.hasImage(context, id));
        assertFalse(WidgetStore.imageFile(context, id).exists());
    }

    @Test
    public void eachWidgetInstance_keepsItsOwnPicture() {
        WidgetStore.save(context, 31, transparentPicture(400, 100));
        WidgetStore.save(context, 32, transparentPicture(100, 400));
        Bitmap a = WidgetStore.load(context, 31);
        Bitmap b = WidgetStore.load(context, 32);
        assertEquals(4.0f, a.getWidth() / (float) a.getHeight(), 0.01f);
        assertEquals(0.25f, b.getWidth() / (float) b.getHeight(), 0.01f);
    }

    @Test
    public void veryLargePicture_isSubsampled_butStillFitsAndKeepsRatio() {
        int id = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        WidgetStore.save(context, id, transparentPicture(2400, 1200));

        Bundle options = new Bundle();
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 90);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 90);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 90);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 90);
        manager.updateAppWidgetOptions(id, options);
        new PngWidgetProvider().onAppWidgetOptionsChanged(context, manager, id, options);

        Bitmap rendered = renderedBitmap(widgetImageView(id));
        assertEquals(2.0f, rendered.getWidth() / (float) rendered.getHeight(), 0.03f);
        assertTrue("rendered bitmap should stay small: " + rendered.getWidth(),
                rendered.getWidth() <= 400 && rendered.getHeight() <= 400);
        assertEquals(0, Color.alpha(rendered.getPixel(0, 0)));
    }

    @Test
    public void appScreen_opensWithoutCrashing() {
        ActivityController<MainActivity> controller =
                Robolectric.buildActivity(MainActivity.class).setup();
        assertNotNull(controller.get().findViewById(R.id.btn_add));
        assertEquals(View.VISIBLE, controller.get().findViewById(R.id.txt_empty).getVisibility());
    }

    // ---------- editor ----------

    @Test
    public void longPressEdit_onStoredWidget_opensEditorInsteadOfPicker() {
        int id = 55;
        WidgetStore.save(context, id, transparentPicture(100, 100));

        Intent launch = new Intent(context, WidgetConfigureActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        ActivityController<WidgetConfigureActivity> controller =
                Robolectric.buildActivity(WidgetConfigureActivity.class, launch).setup();

        Intent editor = shadowOf(controller.get()).getNextStartedActivity();
        assertNotNull("reconfigure must launch the editor", editor);
        assertNotNull(editor.getComponent());
        assertEquals(EditorActivity.class.getName(), editor.getComponent().getClassName());
        assertEquals(id, editor.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1));
        assertTrue(controller.get().isFinishing());
        assertEquals("widget must stay on the home screen",
                Activity.RESULT_OK, shadowOf(controller.get()).getResultCode());
    }

    @Test
    public void editorScreen_showsStoredPicture_andReadyToSave() {
        int id = 56;
        WidgetStore.save(context, id, transparentPicture(120, 80));

        Intent launch = new Intent(context, EditorActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        ActivityController<EditorActivity> controller =
                Robolectric.buildActivity(EditorActivity.class, launch).setup();

        ImageView preview = controller.get().findViewById(R.id.editor_preview);
        assertNotNull("editor must preview the stored PNG", preview.getDrawable());
        assertEquals(View.GONE, controller.get().findViewById(R.id.editor_empty).getVisibility());
        assertTrue(controller.get().findViewById(R.id.btn_save).isEnabled());
        assertTrue(controller.get().findViewById(R.id.btn_export).isEnabled());
        assertFalse("nothing to undo yet", controller.get().findViewById(R.id.btn_undo).isEnabled());
    }

    @Test
    public void editorOpen_launchesGalleryPicker_notFileBrowser() {
        int id = 78;
        WidgetStore.save(context, id, transparentPicture(40, 40));
        Intent launch = new Intent(context, EditorActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        EditorActivity editor = Robolectric.buildActivity(EditorActivity.class, launch).setup().get();

        editor.findViewById(R.id.btn_open).performClick();
        Intent picker = shadowOf(editor).getNextStartedActivityForResult().intent;
        assertEquals("Open must use the gallery pick intent", Intent.ACTION_PICK, picker.getAction());
        assertEquals("picker must target the images MediaStore (the gallery)",
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, picker.getData());
    }

    @Test
    public void editorLayout_tallPhone_previewStaysVisible_noScroll() {
        // A 1080x2400 phone at xxhdpi (3.0): 360x800dp. Leave room for status/nav bars.
        RuntimeEnvironment.setQualifiers("w360dp-h800dp-xxhdpi");
        int id = 91;
        WidgetStore.save(context, id, transparentPicture(120, 80));
        Intent launch = new Intent(context, EditorActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        ActivityController<EditorActivity> controller =
                Robolectric.buildActivity(EditorActivity.class, launch).setup();
        EditorActivity editor = controller.get();

        View content = editor.findViewById(android.R.id.content);
        DisplayMetrics dm = editor.getResources().getDisplayMetrics();
        int usableHeight = dm.heightPixels - 140; // status + navigation bars allowance (~47dp)
        content.measure(
                View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(usableHeight, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, content.getMeasuredWidth(), content.getMeasuredHeight());

        int previewH = editor.findViewById(R.id.editor_preview).getHeight();
        int alphaPageH = editor.findViewById(R.id.page_alpha).getHeight();
        System.out.println("LAYOUTFIT usable=" + usableHeight + "px preview=" + previewH
                + "px alphaPage=" + alphaPageH + "px density=" + dm.density);
        assertTrue("preview must stay visible on a tall phone (got " + previewH + "px)", previewH > 0);
        assertTrue("tallest tab (alpha) must fit without scrolling, preview >= 100dp (preview "
                + previewH + "px, alpha page " + alphaPageH + "px)", previewH >= 100 * dm.density);
    }

    @Test
    public void editorCrop_appliesRegion_andUpdatesWidget() throws Exception {
        int id = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        WidgetStore.save(context, id, transparentPicture(120, 80));
        Intent launch = new Intent(context, EditorActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        ActivityController<EditorActivity> controller =
                Robolectric.buildActivity(EditorActivity.class, launch).setup();
        EditorActivity editor = controller.get();

        editor.findViewById(R.id.radio_tab_crop).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        CropOverlayView overlay = editor.findViewById(R.id.crop_overlay);
        assertEquals("crop overlay must show on the crop tab", View.VISIBLE, overlay.getVisibility());
        assertFalse("nothing to crop yet", editor.findViewById(R.id.btn_apply_crop).isEnabled());

        overlay.setCropFraction(0f, 0f, 0.5f, 1f); // keep the left half
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue("a non-full crop enables Apply", editor.findViewById(R.id.btn_apply_crop).isEnabled());

        editor.findViewById(R.id.btn_apply_crop).performClick();
        View undo = editor.findViewById(R.id.btn_undo);
        for (int i = 0; i < 400 && !undo.isEnabled(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue("crop must commit and enable undo", undo.isEnabled());

        View save = editor.findViewById(R.id.btn_save);
        save.performClick();
        for (int i = 0; i < 400 && !save.isEnabled(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        shadowOf(Looper.getMainLooper()).idle();

        Bitmap stored = WidgetStore.load(context, id);
        assertNotNull(stored);
        assertEquals("crop must halve the width", 60, stored.getWidth());
        assertEquals("crop must keep the height", 80, stored.getHeight());
    }

    @Test
    public void editor_applyFill_thenSave_keepsAlpha_andUpdatesWidget() throws Exception {
        int id = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        WidgetStore.save(context, id, transparentPicture(120, 80));

        Intent launch = new Intent(context, EditorActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        ActivityController<EditorActivity> controller =
                Robolectric.buildActivity(EditorActivity.class, launch).setup();
        EditorActivity editor = controller.get();

        View applyFill = editor.findViewById(R.id.btn_apply_fill);
        applyFill.performClick();
        View undo = editor.findViewById(R.id.btn_undo);
        for (int i = 0; i < 400 && !undo.isEnabled(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue("fill must commit and enable undo", undo.isEnabled());

        View save = editor.findViewById(R.id.btn_save);
        save.performClick();
        for (int i = 0; i < 400 && !save.isEnabled(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        shadowOf(Looper.getMainLooper()).idle();

        Bitmap stored = WidgetStore.load(context, id);
        assertNotNull(stored);
        assertEquals("transparent border must stay transparent",
                0, Color.alpha(stored.getPixel(0, 0)));
        int centre = stored.getPixel(stored.getWidth() / 2, stored.getHeight() / 2);
        assertEquals("visible part must be filled with the chosen color",
                0xFF4F46E5, centre);

        WidgetRenderer.render(context, manager, id);
        assertNotNull(renderedBitmap(widgetImageView(id)));
    }

    @Test
    public void editor_applyAlpha_defaultLuminance_turnsBlackTransparent() throws Exception {
        int id = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        Bitmap opaque = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888);
        opaque.eraseColor(Color.BLACK); // like a JPG: no alpha at all
        WidgetStore.save(context, id, opaque);

        Intent launch = new Intent(context, EditorActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        ActivityController<EditorActivity> controller =
                Robolectric.buildActivity(EditorActivity.class, launch).setup();
        EditorActivity editor = controller.get();

        editor.findViewById(R.id.btn_apply_alpha).performClick();
        View undo = editor.findViewById(R.id.btn_undo);
        for (int i = 0; i < 400 && !undo.isEnabled(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue("alpha op must commit and enable undo", undo.isEnabled());

        // Crash regression: the preview must draw a premultiplied bitmap. A non-premultiplied
        // ARGB_8888 bitmap makes Canvas.throwIfCannotDraw() throw on a real device.
        Drawable shown = ((ImageView) editor.findViewById(R.id.editor_preview)).getDrawable();
        assertTrue("preview shows the edited bitmap", shown instanceof BitmapDrawable);
        assertTrue("preview bitmap must be premultiplied (drawable)",
                ((BitmapDrawable) shown).getBitmap().isPremultiplied());

        View save = editor.findViewById(R.id.btn_save);
        save.performClick();
        for (int i = 0; i < 400 && !save.isEnabled(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        shadowOf(Looper.getMainLooper()).idle();

        Bitmap stored = WidgetStore.load(context, id);
        assertNotNull(stored);
        assertEquals("black must become fully transparent with luminance alpha",
                0, Color.alpha(stored.getPixel(30, 20)));
    }

    @Test
    public void editor_applyAlpha_invertLuminance_whiteSwatch_makesBlackOpaqueWhite() throws Exception {
        int id = shadowManager.createWidget(PngWidgetProvider.class, R.layout.widget_image);
        Bitmap opaque = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888);
        opaque.eraseColor(Color.BLACK);
        WidgetStore.save(context, id, opaque);

        Intent launch = new Intent(context, EditorActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        ActivityController<EditorActivity> controller =
                Robolectric.buildActivity(EditorActivity.class, launch).setup();
        EditorActivity editor = controller.get();

        editor.findViewById(R.id.radio_alpha_inv_lum).performClick();
        editor.findViewById(R.id.btn_alpha_white).performClick();
        editor.findViewById(R.id.btn_apply_alpha).performClick();
        View undo = editor.findViewById(R.id.btn_undo);
        for (int i = 0; i < 400 && !undo.isEnabled(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue("alpha op must commit and enable undo", undo.isEnabled());

        View save = editor.findViewById(R.id.btn_save);
        save.performClick();
        for (int i = 0; i < 400 && !save.isEnabled(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        shadowOf(Looper.getMainLooper()).idle();

        Bitmap stored = WidgetStore.load(context, id);
        assertNotNull(stored);
        assertEquals("black logo becomes opaque white with invert-luminance alpha",
                0xFFFFFFFF, stored.getPixel(30, 20));
    }
}
