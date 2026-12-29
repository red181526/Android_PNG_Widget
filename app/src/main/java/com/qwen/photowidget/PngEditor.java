package com.qwen.photowidget;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.Paint;

/**
 * Pure bitmap operations behind the editor screen. Every method returns a NEW bitmap
 * and never touches the source, so the caller can keep an undo stack.
 *
 * All operations preserve the alpha channel exactly: a transparent PNG stays transparent.
 */
final class PngEditor {

    private PngEditor() {
    }

    /**
     * The exact matrix used for both the live preview (as a ColorFilter on the ImageView)
     * and the baked result, so what you see is what gets saved.
     *
     * @param hueDegrees  rotation around the color wheel, -180..180
     * @param saturation  0 = grayscale, 1 = unchanged, &gt;1 = boosted
     * @param invert      photographic negative of the RGB channels (alpha untouched)
     */
    static ColorMatrix matrix(float hueDegrees, float saturation, boolean invert) {
        ColorMatrix result = new ColorMatrix();

        if (hueDegrees != 0f) {
            double rad = Math.toRadians(hueDegrees);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            // Standard luminance-preserving hue rotation; alpha row stays identity.
            result.set(new float[]{
                    0.213f + cos * 0.787f - sin * 0.213f,
                    0.715f - cos * 0.715f - sin * 0.715f,
                    0.072f - cos * 0.072f + sin * 0.928f, 0, 0,
                    0.213f - cos * 0.213f + sin * 0.143f,
                    0.715f + cos * 0.285f + sin * 0.140f,
                    0.072f - cos * 0.072f - sin * 0.283f, 0, 0,
                    0.213f - cos * 0.213f - sin * 0.787f,
                    0.715f - cos * 0.715f + sin * 0.715f,
                    0.072f + cos * 0.928f + sin * 0.072f, 0, 0,
                    0, 0, 0, 1, 0});
        }

        if (saturation != 1f) {
            ColorMatrix sat = new ColorMatrix();
            sat.setSaturation(saturation);
            result.postConcat(sat);
        }

        if (invert) {
            result.postConcat(new ColorMatrix(new float[]{
                    -1, 0, 0, 0, 255,
                    0, -1, 0, 0, 255,
                    0, 0, -1, 0, 255,
                    0, 0, 0, 1, 0}));
        }
        return result;
    }

    /** Bakes hue/saturation/invert into a new bitmap. */
    static Bitmap adjust(Bitmap source, float hueDegrees, float saturation, boolean invert) {
        Bitmap out = Bitmap.createBitmap(source.getWidth(), source.getHeight(),
                Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setColorFilter(new android.graphics.ColorMatrixColorFilter(
                matrix(hueDegrees, saturation, invert)));
        new Canvas(out).drawBitmap(source, 0, 0, paint);
        out.setHasAlpha(true);
        return out;
    }

    /** Alpha sources for {@link #applyAlpha}: which channel becomes the new alpha. */
    static final int ALPHA_LUMINANCE = 0;
    static final int ALPHA_INVERT_LUMINANCE = 1;
    static final int ALPHA_RED = 2;
    static final int ALPHA_GREEN = 3;
    static final int ALPHA_BLUE = 4;

    /** Visible-color modes for {@link #applyAlpha}: what the remaining pixels look like. */
    static final int COLOR_IMAGE = 0;
    static final int COLOR_LUMINANCE = 1;
    static final int COLOR_INVERT_LUMINANCE = 2;
    static final int COLOR_FLAT = 3;

    /**
     * Turns an opaque picture (JPG, BMP, ...) into a transparent one: the chosen channel
     * becomes the alpha channel, so e.g. with luminance white stays opaque and black
     * becomes fully transparent. Any alpha the source already had is multiplied in, so a
     * transparent PNG keeps its transparent areas.
     *
     * @param alphaSource one of the {@code ALPHA_*} constants
     * @param colorMode   one of the {@code COLOR_*} constants; {@code COLOR_FLAT} paints
     *                    every pixel with {@code flatColor}, the others keep the image
     *                    colors or a (possibly inverted) grayscale of them
     * @param flatColor   the ARGB color used when {@code colorMode == COLOR_FLAT}
     */
    static Bitmap applyAlpha(Bitmap source, int alphaSource, int colorMode, int flatColor) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = new int[width * height];
        source.getPixels(pixels, 0, width, 0, 0, width, height);

        int rgb = flatColor & 0x00FFFFFF;
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
            int lum = (r * 299 + g * 587 + b * 114 + 500) / 1000;

            int channel;
            switch (alphaSource) {
                case ALPHA_INVERT_LUMINANCE: channel = 255 - lum; break;
                case ALPHA_RED: channel = r; break;
                case ALPHA_GREEN: channel = g; break;
                case ALPHA_BLUE: channel = b; break;
                default: channel = lum; break;
            }
            int alpha = ((p >>> 24) * channel + 127) / 255;

            int outRgb;
            switch (colorMode) {
                case COLOR_LUMINANCE: outRgb = (lum << 16) | (lum << 8) | lum; break;
                case COLOR_INVERT_LUMINANCE:
                    int inv = 255 - lum;
                    outRgb = (inv << 16) | (inv << 8) | inv;
                    break;
                case COLOR_FLAT: outRgb = rgb; break;
                default: outRgb = p & 0x00FFFFFF; break;
            }
            pixels[i] = (alpha << 24) | outRgb;
        }
        return bitmapFromPixels(pixels, width, height);
    }

    /**
     * Swaps one color for another (e.g. red to green, black to white). A pixel matches when
     * every RGB channel is within {@code tolerance} of the source color. Alpha is kept as is.
     */
    static Bitmap replaceColor(Bitmap source, int fromColor, int toColor, int tolerance) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = new int[width * height];
        source.getPixels(pixels, 0, width, 0, 0, width, height);

        int fr = Color.red(fromColor), fg = Color.green(fromColor), fb = Color.blue(fromColor);
        int tr = Color.red(toColor), tg = Color.green(toColor), tb = Color.blue(toColor);
        int tol = Math.max(0, Math.min(255, tolerance));

        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int alpha = p >>> 24;
            if (alpha == 0) {
                continue; // nothing visible to recolor
            }
            int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
            if (Math.abs(r - fr) <= tol && Math.abs(g - fg) <= tol && Math.abs(b - fb) <= tol) {
                pixels[i] = (alpha << 24) | (tr << 16) | (tg << 8) | tb;
            }
        }
        return bitmapFromPixels(pixels, width, height);
    }

    /** Keeps every pixel's alpha, paints all visible parts with one flat color. */
    static Bitmap fillColor(Bitmap source, int color) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = new int[width * height];
        source.getPixels(pixels, 0, width, 0, 0, width, height);

        int rgb = color & 0x00FFFFFF;
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (pixels[i] & 0xFF000000) | rgb;
        }
        return bitmapFromPixels(pixels, width, height);
    }

    /**
     * Keeps every pixel's alpha, paints the visible parts with a linear gradient.
     *
     * @param angleDegrees 0 = left to right, 90 = top to bottom. The gradient always spans
     *                     the whole picture, whatever the angle.
     */
    static Bitmap fillGradient(Bitmap source, int startColor, int endColor, float angleDegrees) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = new int[width * height];
        source.getPixels(pixels, 0, width, 0, 0, width, height);

        double rad = Math.toRadians(angleDegrees);
        float dx = (float) Math.cos(rad);
        float dy = (float) Math.sin(rad);
        float px = width * dx;
        float py = height * dy;
        float min = Math.min(0, px) + Math.min(0, py);
        float max = Math.max(0, px) + Math.max(0, py);
        float range = max - min;

        int sr = Color.red(startColor), sg = Color.green(startColor), sb = Color.blue(startColor);
        int er = Color.red(endColor), eg = Color.green(endColor), eb = Color.blue(endColor);

        int i = 0;
        for (int y = 0; y < height; y++) {
            float rowBase = y * dy - min;
            for (int x = 0; x < width; x++, i++) {
                float t = range <= 0 ? 0 : (x * dx + rowBase) / range;
                t = Math.max(0, Math.min(1, t));
                int r = Math.round(sr + (er - sr) * t);
                int g = Math.round(sg + (eg - sg) * t);
                int b = Math.round(sb + (eb - sb) * t);
                pixels[i] = (pixels[i] & 0xFF000000) | (r << 16) | (g << 8) | b;
            }
        }
        return bitmapFromPixels(pixels, width, height);
    }

    /**
     * Crops to the rectangle [left,top)..[right,bottom) in source pixels. The rectangle is
     * clamped to the image and kept at least 1x1. Returns a NEW bitmap; every alpha value is
     * preserved exactly and the source is untouched.
     */
    static Bitmap crop(Bitmap source, int left, int top, int right, int bottom) {
        int width = source.getWidth();
        int height = source.getHeight();
        left = Math.max(0, Math.min(left, width - 1));
        top = Math.max(0, Math.min(top, height - 1));
        right = Math.max(left + 1, Math.min(right, width));
        bottom = Math.max(top + 1, Math.min(bottom, height));
        int cropWidth = right - left;
        int cropHeight = bottom - top;
        int[] pixels = new int[cropWidth * cropHeight];
        source.getPixels(pixels, 0, cropWidth, left, top, cropWidth, cropHeight);
        return bitmapFromPixels(pixels, cropWidth, cropHeight);
    }

    private static Bitmap bitmapFromPixels(int[] pixels, int width, int height) {
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        // Straight (non-premultiplied) alpha: the fill/replace ops write an independent
        // RGB and keep the source alpha, which is exactly the PNG "keep transparency,
        // colorize the rest" semantics. Premultiplying here would zero the RGB of fully
        // transparent pixels and round-trip semi-transparent ones inexactly.
        //
        // Such a bitmap is NOT drawable: Canvas.throwIfCannotDraw() rejects a non-premultiplied
        // ARGB_8888 bitmap with alpha. Callers that display or draw the result must first pass
        // it through {@link #premultipliedCopy(Bitmap)} (the editor does this in commit()).
        out.setPremultiplied(false);
        out.setPixels(pixels, 0, width, 0, 0, width, height);
        out.setHasAlpha(true);
        return out;
    }

    /**
     * Returns a drawable, premultiplied copy of {@code source} (or {@code source} itself when it
     * is already premultiplied). The view system and Canvas only draw premultiplied bitmaps:
     * drawing a non-premultiplied ARGB_8888 bitmap with alpha throws
     * "Canvas: trying to use a non-premultiplied bitmap". The straight-alpha operations above
     * keep RGB and alpha independent, so this converts them for display while preserving every
     * alpha value exactly (premultiplication only rescales RGB, never alpha).
     */
    static Bitmap premultipliedCopy(Bitmap source) {
        if (source.isPremultiplied()) {
            return source;
        }
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = new int[width * height];
        source.getPixels(pixels, 0, width, 0, 0, width, height);
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        // setPixels() takes non-premultiplied ARGB and premultiplies it into the new bitmap.
        out.setPixels(pixels, 0, width, 0, 0, width, height);
        out.setHasAlpha(true);
        return out;
    }
}
