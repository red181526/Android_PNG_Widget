package com.qwen.photowidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Exercises the editor's bitmap operations with real Android graphics on the JVM. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PngEditorTest {

    private static Bitmap solid(int width, int height, int color) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        return bitmap;
    }

    @Test
    public void hueRotation_turnsRedIntoGreen() {
        Bitmap red = solid(4, 4, Color.RED);
        Bitmap rotated = PngEditor.adjust(red, 120, 1f, false);
        int pixel = rotated.getPixel(2, 2);
        assertEquals(255, Color.alpha(pixel));
        assertTrue("green channel must dominate after +120°: " + Integer.toHexString(pixel),
                Color.green(pixel) > Color.red(pixel) && Color.green(pixel) > Color.blue(pixel));
        // source untouched
        assertEquals(Color.RED, red.getPixel(2, 2));
    }

    @Test
    public void zeroSaturation_producesGray() {
        Bitmap red = solid(4, 4, Color.rgb(200, 30, 90));
        Bitmap gray = PngEditor.adjust(red, 0, 0f, false);
        int pixel = gray.getPixel(1, 1);
        assertEquals(Color.red(pixel), Color.green(pixel));
        assertEquals(Color.green(pixel), Color.blue(pixel));
        assertEquals(255, Color.alpha(pixel));
    }

    @Test
    public void invert_swapsBlackAndWhite_andKeepsAlpha() {
        Bitmap bitmap = Bitmap.createBitmap(4, 1, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, Color.BLACK);
        bitmap.setPixel(1, 0, Color.WHITE);
        bitmap.setPixel(2, 0, Color.TRANSPARENT);
        bitmap.setPixel(3, 0, 0x80000000); // half-transparent black

        Bitmap inverted = PngEditor.adjust(bitmap, 0, 1f, true);
        assertEquals(Color.WHITE, inverted.getPixel(0, 0));
        assertEquals(Color.BLACK, inverted.getPixel(1, 0));
        assertEquals("transparent stays transparent", 0, Color.alpha(inverted.getPixel(2, 0)));
        int semi = inverted.getPixel(3, 0);
        assertEquals("alpha must survive inversion", 0x80, Color.alpha(semi));
        assertEquals(255, Color.red(semi));
    }

    @Test
    public void replaceColor_redToGreen_withTolerance_keepsAlpha() {
        Bitmap bitmap = Bitmap.createBitmap(5, 1, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, Color.RED);
        bitmap.setPixel(1, 0, Color.rgb(230, 30, 30));   // near red, within tolerance 60
        bitmap.setPixel(2, 0, Color.BLUE);               // far away, must not change
        bitmap.setPixel(3, 0, 0x80FF0000);               // half-transparent red
        bitmap.setPixel(4, 0, Color.TRANSPARENT);

        Bitmap out = PngEditor.replaceColor(bitmap, Color.RED, Color.GREEN, 60);
        assertEquals(Color.GREEN, out.getPixel(0, 0));
        assertEquals(Color.GREEN, out.getPixel(1, 0));
        assertEquals(Color.BLUE, out.getPixel(2, 0));
        int semi = out.getPixel(3, 0);
        assertEquals(0x80, Color.alpha(semi));
        assertEquals(Color.GREEN, semi | 0xFF000000);
        assertEquals(0, Color.alpha(out.getPixel(4, 0)));
    }

    @Test
    public void replaceColor_blackToWhite() {
        Bitmap bitmap = solid(3, 3, Color.BLACK);
        Bitmap out = PngEditor.replaceColor(bitmap, Color.BLACK, Color.WHITE, 10);
        assertEquals(Color.WHITE, out.getPixel(1, 1));
    }

    @Test
    public void fillColor_paintsRgb_butKeepsEveryAlphaValue() {
        Bitmap bitmap = Bitmap.createBitmap(3, 1, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, Color.TRANSPARENT);
        bitmap.setPixel(1, 0, 0x80123456);
        bitmap.setPixel(2, 0, Color.rgb(1, 2, 3));

        Bitmap out = PngEditor.fillColor(bitmap, 0xFFABCDEF);
        assertEquals(0x00ABCDEF, out.getPixel(0, 0));
        assertEquals(0x80ABCDEF, out.getPixel(1, 0));
        assertEquals(0xFFABCDEF, out.getPixel(2, 0));
    }

    @Test
    public void fillGradient_horizontal_spansWholeImage_andKeepsAlpha() {
        Bitmap bitmap = Bitmap.createBitmap(100, 10, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLACK);
        bitmap.setPixel(0, 0, Color.TRANSPARENT);

        Bitmap out = PngEditor.fillGradient(bitmap, Color.BLACK, Color.WHITE, 0);
        assertEquals("left edge is the start color", 0, Color.red(out.getPixel(0, 5)));
        assertTrue("right edge is (near) the end color", Color.red(out.getPixel(99, 5)) >= 250);
        int middle = Color.red(out.getPixel(50, 5));
        assertTrue("middle is a blend, got " + middle, middle > 110 && middle < 145);
        assertEquals("alpha untouched", 0, Color.alpha(out.getPixel(0, 0)));
        assertEquals(255, Color.alpha(out.getPixel(99, 5)));
    }

    @Test
    public void fillGradient_vertical_topToBottom() {
        Bitmap bitmap = solid(10, 100, Color.BLACK);
        Bitmap out = PngEditor.fillGradient(bitmap, Color.RED, Color.BLUE, 90);
        int top = out.getPixel(5, 0);
        int bottom = out.getPixel(5, 99);
        assertEquals(255, Color.red(top), 2);
        assertTrue(Color.blue(bottom) >= 250);
    }

    @Test
    public void applyAlpha_luminance_whiteOpaque_blackTransparent_keepsImageColors() {
        Bitmap bitmap = Bitmap.createBitmap(3, 1, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, Color.BLACK);
        bitmap.setPixel(1, 0, Color.WHITE);
        bitmap.setPixel(2, 0, Color.rgb(128, 128, 128));

        Bitmap out = PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_LUMINANCE,
                PngEditor.COLOR_IMAGE, 0);
        assertEquals("black becomes fully transparent", 0, Color.alpha(out.getPixel(0, 0)));
        assertEquals("white stays fully opaque", 255, Color.alpha(out.getPixel(1, 0)));
        assertTrue("mid gray is half transparent",
                Math.abs(Color.alpha(out.getPixel(2, 0)) - 128) <= 1);
        assertEquals("image colors are kept by default", Color.WHITE, out.getPixel(1, 0));
        assertEquals("source untouched", Color.BLACK, bitmap.getPixel(0, 0));
    }

    @Test
    public void applyAlpha_invertLuminance_blackOpaque_whiteTransparent() {
        Bitmap bitmap = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, Color.BLACK);
        bitmap.setPixel(1, 0, Color.WHITE);

        Bitmap out = PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_INVERT_LUMINANCE,
                PngEditor.COLOR_IMAGE, 0);
        assertEquals(255, Color.alpha(out.getPixel(0, 0)));
        assertEquals(0, Color.alpha(out.getPixel(1, 0)));
    }

    @Test
    public void applyAlpha_redGreenBlueChannels() {
        Bitmap bitmap = solid(1, 1, Color.rgb(200, 100, 50));
        assertEquals(200, Color.alpha(PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_RED,
                PngEditor.COLOR_IMAGE, 0).getPixel(0, 0)));
        assertEquals(100, Color.alpha(PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_GREEN,
                PngEditor.COLOR_IMAGE, 0).getPixel(0, 0)));
        assertEquals(50, Color.alpha(PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_BLUE,
                PngEditor.COLOR_IMAGE, 0).getPixel(0, 0)));
    }

    @Test
    public void applyAlpha_flatRoyalGreen_withLuminanceAlpha() {
        Bitmap bitmap = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, Color.WHITE);
        bitmap.setPixel(1, 0, Color.BLACK);

        Bitmap out = PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_LUMINANCE,
                PngEditor.COLOR_FLAT, 0xFF136207);
        assertEquals(0xFF136207, out.getPixel(0, 0));
        assertEquals("transparent pixel keeps the flat RGB with alpha 0",
                0x00136207, out.getPixel(1, 0));
    }

    /**
     * Regression guard for the editor crash on Apply alpha / Replace color / Apply fill.
     * The straight-alpha ops return a non-premultiplied bitmap that Canvas refuses to draw
     * ("Canvas: trying to use a non-premultiplied bitmap"); premultipliedCopy() must turn it
     * into a drawable premultiplied bitmap while keeping every alpha value exact.
     */
    @Test
    public void premultipliedCopy_makesStraightAlphaBitmapDrawable_keepsAlpha() {
        Bitmap straight = PngEditor.fillColor(solid(2, 2, 0x80FFFFFF), 0xFFABCDEF);
        assertFalse("straight-alpha op output is non-premultiplied", straight.isPremultiplied());

        Bitmap drawable = PngEditor.premultipliedCopy(straight);
        assertTrue("copy must be premultiplied so the preview can draw it", drawable.isPremultiplied());
        assertEquals("alpha must survive the conversion", 0x80, Color.alpha(drawable.getPixel(0, 0)));

        Bitmap opaque = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        assertSame("already-premultiplied bitmaps are returned as-is",
                opaque, PngEditor.premultipliedCopy(opaque));
    }

    @Test
    public void applyAlpha_visibleLuminance_andInvertLuminance() {
        Bitmap bitmap = solid(1, 1, Color.rgb(200, 100, 50));
        int lum = (200 * 299 + 100 * 587 + 50 * 114 + 500) / 1000;

        int gray = PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_LUMINANCE,
                PngEditor.COLOR_LUMINANCE, 0).getPixel(0, 0);
        assertEquals(lum, Color.red(gray));
        assertEquals(lum, Color.green(gray));
        assertEquals(lum, Color.blue(gray));
        assertEquals(lum, Color.alpha(gray));

        int inverted = PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_LUMINANCE,
                PngEditor.COLOR_INVERT_LUMINANCE, 0).getPixel(0, 0);
        assertEquals(255 - lum, Color.red(inverted));
        assertEquals("alpha still comes from the non-inverted luminance",
                lum, Color.alpha(inverted));
    }

    @Test
    public void applyAlpha_multipliesExistingAlpha() {
        Bitmap bitmap = solid(1, 1, 0x80FFFFFF); // half-transparent white
        Bitmap out = PngEditor.applyAlpha(bitmap, PngEditor.ALPHA_LUMINANCE,
                PngEditor.COLOR_IMAGE, 0);
        assertTrue("existing transparency must survive: " + Integer.toHexString(out.getPixel(0, 0)),
                Math.abs(Color.alpha(out.getPixel(0, 0)) - 0x80) <= 1);
    }

    @Test
    public void crop_keepsRegion_andSourceUntouched() {
        Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                bitmap.setPixel(x, y, Color.rgb(x * 60, y * 60, 128));
            }
        }
        Bitmap out = PngEditor.crop(bitmap, 1, 1, 3, 3);
        assertEquals(2, out.getWidth());
        assertEquals(2, out.getHeight());
        assertEquals(bitmap.getPixel(1, 1), out.getPixel(0, 0));
        assertEquals(bitmap.getPixel(2, 2), out.getPixel(1, 1));
        assertEquals("source untouched", 4, bitmap.getWidth());
        assertEquals(Color.rgb(60, 60, 128), bitmap.getPixel(1, 1));
    }

    @Test
    public void crop_preservesAlpha() {
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        bitmap.setPixel(0, 0, 0x80FF0000);
        bitmap.setPixel(1, 0, Color.TRANSPARENT);
        bitmap.setPixel(0, 1, Color.BLUE);
        bitmap.setPixel(1, 1, Color.WHITE);
        Bitmap out = PngEditor.crop(bitmap, 0, 0, 2, 1); // top row only
        assertEquals(2, out.getWidth());
        assertEquals(1, out.getHeight());
        assertEquals(0x80, Color.alpha(out.getPixel(0, 0)));
        assertEquals(0, Color.alpha(out.getPixel(1, 0)));
    }

    @Test
    public void crop_clampsOutOfBounds_andKeepsAtLeastOnePixel() {
        Bitmap bitmap = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.RED);
        Bitmap full = PngEditor.crop(bitmap, -5, -5, 100, 100);
        assertEquals(3, full.getWidth());
        assertEquals(3, full.getHeight());
        Bitmap tiny = PngEditor.crop(bitmap, 2, 2, 2, 2);
        assertEquals(1, tiny.getWidth());
        assertEquals(1, tiny.getHeight());
    }
}
