package com.qwen.photowidget;

import static org.junit.Assert.assertEquals;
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
}
