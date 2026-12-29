package com.qwen.photowidget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;

/**
 * Drag-to-crop overlay drawn on top of the editor preview (only while the Crop tab is open).
 *
 * The crop rectangle is stored in normalized image coordinates (0..1), so it survives relayout
 * and image swaps; it is mapped to view pixels through the preview ImageView's fitCenter matrix.
 * Drag inside the rectangle to move it, drag a corner or edge to resize. Everything outside the
 * rectangle is dimmed so the kept area is obvious. An optional aspect ratio locks the shape.
 */
final class CropOverlayView extends View {

    interface OnCropChanged {
        void onCropChanged();
    }

    private static final int NONE = 0, MOVE = 1, LEFT = 2, TOP = 3, RIGHT = 4, BOTTOM = 5,
            TL = 6, TR = 7, BL = 8, BR = 9;

    private ImageView image;
    private OnCropChanged listener;

    private final RectF crop = new RectF(0, 0, 1, 1); // normalized image coordinates
    private float aspect = 0f; // 0 = free, otherwise width / height
    private final RectF imageBounds = new RectF();
    private final RectF cropView = new RectF();

    private final Paint dimPaint = new Paint();
    private final Paint borderPaint = new Paint();
    private final Paint gridPaint = new Paint();
    private final Paint handlePaint = new Paint();
    private final float handleRadius;
    private final float touchSlop;
    private final float minSize;
    private final float density;

    private int dragMode = NONE;
    private float lastX, lastY;

    public CropOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        handleRadius = 8f * density;
        touchSlop = 26f * density;
        minSize = 24f * density;
        dimPaint.setColor(0x99000000);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(2f * density);
        borderPaint.setColor(0xFFFFFFFF);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f * density);
        gridPaint.setColor(0x55FFFFFF);
        handlePaint.setStyle(Paint.Style.FILL);
        handlePaint.setColor(0xFFFFFFFF);
    }

    void bind(ImageView image, OnCropChanged listener) {
        this.image = image;
        this.listener = listener;
    }

    void resetCrop() {
        crop.set(0, 0, 1, 1);
        invalidate();
        notifyChanged();
    }

    /** Sets the aspect lock and re-centers a maximal crop of that ratio (0 = free, full image). */
    void setAspectRatio(float ratio) {
        aspect = ratio;
        if (ratio <= 0) {
            crop.set(0, 0, 1, 1);
        } else {
            centeredCropForAspect(ratio);
        }
        invalidate();
        notifyChanged();
    }

    RectF getCropFraction() {
        return new RectF(crop);
    }

    /** Used by tests and reset paths to set the crop directly in normalized coordinates. */
    void setCropFraction(float left, float top, float right, float bottom) {
        crop.set(left, top, right, bottom);
        invalidate();
        notifyChanged();
    }

    boolean isFullImage() {
        return crop.left <= 0.001f && crop.top <= 0.001f
                && crop.right >= 0.999f && crop.bottom >= 0.999f;
    }

    private void centeredCropForAspect(float ratio) {
        Drawable d = image == null ? null : image.getDrawable();
        if (d == null || d.getIntrinsicWidth() <= 0 || d.getIntrinsicHeight() <= 0) {
            crop.set(0, 0, 1, 1);
            return;
        }
        float iw = d.getIntrinsicWidth();
        float ih = d.getIntrinsicHeight();
        float imageAspect = iw / ih;
        float wf, hf;
        if (ratio >= imageAspect) {
            wf = 1f;
            hf = imageAspect / ratio;
        } else {
            hf = 1f;
            wf = ratio / imageAspect;
        }
        float left = (1f - wf) / 2f;
        float top = (1f - hf) / 2f;
        crop.set(left, top, left + wf, top + hf);
    }

    private boolean computeBounds() {
        if (image == null) {
            return false;
        }
        Drawable d = image.getDrawable();
        if (d == null || d.getIntrinsicWidth() <= 0 || d.getIntrinsicHeight() <= 0) {
            return false;
        }
        imageBounds.set(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        image.getImageMatrix().mapRect(imageBounds);
        return imageBounds.width() > 0 && imageBounds.height() > 0;
    }

    private void mapCrop() {
        cropView.set(
                imageBounds.left + crop.left * imageBounds.width(),
                imageBounds.top + crop.top * imageBounds.height(),
                imageBounds.left + crop.right * imageBounds.width(),
                imageBounds.top + crop.bottom * imageBounds.height());
    }

    private void storeCrop() {
        crop.set(
                (cropView.left - imageBounds.left) / imageBounds.width(),
                (cropView.top - imageBounds.top) / imageBounds.height(),
                (cropView.right - imageBounds.left) / imageBounds.width(),
                (cropView.bottom - imageBounds.top) / imageBounds.height());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!computeBounds()) {
            return;
        }
        mapCrop();
        // Dim the four regions outside the crop, within the picture bounds.
        canvas.drawRect(imageBounds.left, imageBounds.top, imageBounds.right, cropView.top, dimPaint);
        canvas.drawRect(imageBounds.left, cropView.bottom, imageBounds.right, imageBounds.bottom, dimPaint);
        canvas.drawRect(imageBounds.left, cropView.top, cropView.left, cropView.bottom, dimPaint);
        canvas.drawRect(cropView.right, cropView.top, imageBounds.right, cropView.bottom, dimPaint);
        // Rule-of-thirds guides.
        float w = cropView.width();
        float h = cropView.height();
        for (int i = 1; i < 3; i++) {
            canvas.drawLine(cropView.left + w * i / 3f, cropView.top,
                    cropView.left + w * i / 3f, cropView.bottom, gridPaint);
            canvas.drawLine(cropView.left, cropView.top + h * i / 3f,
                    cropView.right, cropView.top + h * i / 3f, gridPaint);
        }
        canvas.drawRect(cropView, borderPaint);
        drawHandle(canvas, cropView.left, cropView.top);
        drawHandle(canvas, cropView.right, cropView.top);
        drawHandle(canvas, cropView.left, cropView.bottom);
        drawHandle(canvas, cropView.right, cropView.bottom);
    }

    private void drawHandle(Canvas canvas, float x, float y) {
        canvas.drawCircle(x, y, handleRadius, handlePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!computeBounds()) {
            return false;
        }
        mapCrop();
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragMode = hitTest(x, y);
                if (dragMode == NONE) {
                    return false;
                }
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragMode == NONE) {
                    return false;
                }
                if (dragMode == MOVE) {
                    moveCrop(x - lastX, y - lastY);
                } else {
                    resizeCrop(dragMode, x, y);
                }
                storeCrop();
                lastX = x;
                lastY = y;
                invalidate();
                notifyChanged();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragMode = NONE;
                return true;
            default:
                return false;
        }
    }

    private int hitTest(float x, float y) {
        float s = touchSlop;
        boolean nearL = Math.abs(x - cropView.left) <= s;
        boolean nearR = Math.abs(x - cropView.right) <= s;
        boolean nearT = Math.abs(y - cropView.top) <= s;
        boolean nearB = Math.abs(y - cropView.bottom) <= s;
        boolean inX = x >= cropView.left - s && x <= cropView.right + s;
        boolean inY = y >= cropView.top - s && y <= cropView.bottom + s;
        if (nearL && nearT) return TL;
        if (nearR && nearT) return TR;
        if (nearL && nearB) return BL;
        if (nearR && nearB) return BR;
        if (nearL && inY) return LEFT;
        if (nearR && inY) return RIGHT;
        if (nearT && inX) return TOP;
        if (nearB && inX) return BOTTOM;
        if (x > cropView.left && x < cropView.right && y > cropView.top && y < cropView.bottom) {
            return MOVE;
        }
        return NONE;
    }

    private void moveCrop(float dx, float dy) {
        cropView.offset(dx, dy);
        if (cropView.left < imageBounds.left) {
            cropView.offset(imageBounds.left - cropView.left, 0);
        }
        if (cropView.top < imageBounds.top) {
            cropView.offset(0, imageBounds.top - cropView.top);
        }
        if (cropView.right > imageBounds.right) {
            cropView.offset(imageBounds.right - cropView.right, 0);
        }
        if (cropView.bottom > imageBounds.bottom) {
            cropView.offset(0, imageBounds.bottom - cropView.bottom);
        }
    }

    private void resizeCrop(int mode, float x, float y) {
        float px = clamp(x, imageBounds.left, imageBounds.right);
        float py = clamp(y, imageBounds.top, imageBounds.bottom);
        if (aspect > 0) {
            resizeLocked(mode, px, py);
        } else {
            resizeFree(mode, px, py);
        }
    }

    private void resizeFree(int mode, float px, float py) {
        switch (mode) {
            case LEFT:
                cropView.left = clamp(px, imageBounds.left, cropView.right - minSize);
                break;
            case RIGHT:
                cropView.right = clamp(px, cropView.left + minSize, imageBounds.right);
                break;
            case TOP:
                cropView.top = clamp(py, imageBounds.top, cropView.bottom - minSize);
                break;
            case BOTTOM:
                cropView.bottom = clamp(py, cropView.top + minSize, imageBounds.bottom);
                break;
            case TL:
                cropView.left = clamp(px, imageBounds.left, cropView.right - minSize);
                cropView.top = clamp(py, imageBounds.top, cropView.bottom - minSize);
                break;
            case TR:
                cropView.right = clamp(px, cropView.left + minSize, imageBounds.right);
                cropView.top = clamp(py, imageBounds.top, cropView.bottom - minSize);
                break;
            case BL:
                cropView.left = clamp(px, imageBounds.left, cropView.right - minSize);
                cropView.bottom = clamp(py, cropView.top + minSize, imageBounds.bottom);
                break;
            case BR:
                cropView.right = clamp(px, cropView.left + minSize, imageBounds.right);
                cropView.bottom = clamp(py, cropView.top + minSize, imageBounds.bottom);
                break;
            default:
                break;
        }
    }

    /** Aspect-locked resize: corners grow about the opposite corner; edges about the center. */
    private void resizeLocked(int mode, float px, float py) {
        float anchorX;
        float anchorY;
        switch (mode) {
            case TL: anchorX = cropView.right; anchorY = cropView.bottom; break;
            case TR: anchorX = cropView.left; anchorY = cropView.bottom; break;
            case BL: anchorX = cropView.right; anchorY = cropView.top; break;
            case BR: anchorX = cropView.left; anchorY = cropView.top; break;
            case LEFT: anchorX = cropView.right; anchorY = cropView.centerY(); break;
            case RIGHT: anchorX = cropView.left; anchorY = cropView.centerY(); break;
            case TOP: anchorX = cropView.centerX(); anchorY = cropView.bottom; break;
            case BOTTOM: anchorX = cropView.centerX(); anchorY = cropView.top; break;
            default: return;
        }
        boolean corner = mode == TL || mode == TR || mode == BL || mode == BR;
        float maxW = px >= anchorX ? imageBounds.right - anchorX : anchorX - imageBounds.left;
        float maxH = py >= anchorY ? imageBounds.bottom - anchorY : anchorY - imageBounds.top;
        float w;
        float h;
        if (corner) {
            w = Math.min(Math.abs(px - anchorX), maxW);
            h = w / aspect;
            if (h > maxH) {
                h = maxH;
                w = h * aspect;
            }
        } else if (mode == LEFT || mode == RIGHT) {
            w = Math.min(Math.abs(px - anchorX), maxW);
            h = w / aspect;
            if (h > imageBounds.height()) {
                h = imageBounds.height();
                w = h * aspect;
            }
        } else {
            h = Math.min(Math.abs(py - anchorY), maxH);
            w = h * aspect;
            if (w > imageBounds.width()) {
                w = imageBounds.width();
                h = w / aspect;
            }
        }
        w = Math.max(w, minSize);
        h = Math.max(h, minSize);
        float left;
        float right;
        float top;
        float bottom;
        if (corner || mode == LEFT || mode == RIGHT) {
            left = px >= anchorX ? anchorX : anchorX - w;
            right = left + w;
        } else {
            left = anchorX - w / 2f;
            right = anchorX + w / 2f;
        }
        if (corner || mode == TOP || mode == BOTTOM) {
            top = py >= anchorY ? anchorY : anchorY - h;
            bottom = top + h;
        } else {
            top = anchorY - h / 2f;
            bottom = anchorY + h / 2f;
        }
        cropView.set(left, top, right, bottom);
        clampIntoBounds();
    }

    private void clampIntoBounds() {
        if (cropView.left < imageBounds.left) {
            cropView.offset(imageBounds.left - cropView.left, 0);
        }
        if (cropView.top < imageBounds.top) {
            cropView.offset(0, imageBounds.top - cropView.top);
        }
        if (cropView.right > imageBounds.right) {
            cropView.offset(imageBounds.right - cropView.right, 0);
        }
        if (cropView.bottom > imageBounds.bottom) {
            cropView.offset(0, imageBounds.bottom - cropView.bottom);
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(value, max));
    }

    private void notifyChanged() {
        if (listener != null) {
            listener.onCropChanged();
        }
    }
}