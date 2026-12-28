package com.qwen.photowidget;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;

/** Decodes a picked image, keeping its alpha channel, downsampling huge files safely. */
final class ImageLoader {

    /** Longest side kept in the private copy. Plenty for any home-screen widget. */
    static final int MAX_STORE_SIDE = 2048;

    private ImageLoader() {
    }

    static Bitmap load(ContentResolver resolver, Uri uri, int maxSide) throws IOException {
        int width = -1;
        int height = -1;

        InputStream boundsStream = resolver.openInputStream(uri);
        if (boundsStream == null) {
            throw new IOException("Cannot open " + uri);
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(boundsStream, null, bounds);
            width = bounds.outWidth;
            height = bounds.outHeight;
        } catch (OutOfMemoryError ignored) {
            // fall through to the sampled decode below
        } finally {
            close(boundsStream);
        }

        int sampleSize = 1;
        if (width > 0 && height > 0) {
            int longest = Math.max(width, height);
            while (longest / (sampleSize * 2) >= maxSide) {
                sampleSize *= 2;
            }
        }

        Bitmap decoded = null;
        for (int attempt = 0; attempt < 5 && decoded == null; attempt++) {
            InputStream in = resolver.openInputStream(uri);
            if (in == null) {
                throw new IOException("Cannot open " + uri);
            }
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inPreferredConfig = Bitmap.Config.ARGB_8888; // never drop alpha
                options.inSampleSize = sampleSize;
                decoded = BitmapFactory.decodeStream(in, null, options);
            } catch (OutOfMemoryError error) {
                decoded = null;
            } finally {
                close(in);
            }
            if (decoded == null) {
                sampleSize *= 2;
            }
        }
        if (decoded == null) {
            throw new IOException("Cannot decode " + uri);
        }

        int longest = Math.max(decoded.getWidth(), decoded.getHeight());
        if (longest > maxSide) {
            float scale = maxSide / (float) longest;
            int w = Math.max(1, Math.round(decoded.getWidth() * scale));
            int h = Math.max(1, Math.round(decoded.getHeight() * scale));
            Bitmap smaller = Bitmap.createScaledBitmap(decoded, w, h, true);
            if (smaller != decoded) {
                decoded.recycle();
                decoded = smaller;
            }
        }
        // Keep the alpha channel authoritative: a transparent PNG must stay transparent.
        decoded.setHasAlpha(true);
        return decoded;
    }

    private static void close(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) {
        }
    }
}
