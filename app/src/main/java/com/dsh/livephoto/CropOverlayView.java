package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * 覆盖在预览图上的裁切选择框：拖动框选要保留的区域，松手回调。
 * 只在“框选裁切”模式下拦截触摸。
 */
public class CropOverlayView extends View {

    public interface OnCropListener {
        void onCropSelected(int left, int top, int width, int height);
    }

    private final Paint dimPaint = new Paint();
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF imageRect = new RectF();
    private final RectF selection = new RectF();

    private int bitmapWidth = 0;
    private int bitmapHeight = 0;
    private boolean cropMode = false;
    private boolean hasSelection = false;
    private float downX = 0f;
    private float downY = 0f;
    private OnCropListener listener;

    public CropOverlayView(Context context) {
        super(context);
        init();
    }

    public CropOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public CropOverlayView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        dimPaint.setColor(0xAA000000);
        borderPaint.setColor(Color.WHITE);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1.5f));
        handlePaint.setColor(Color.WHITE);
        handlePaint.setStyle(Paint.Style.FILL);
        guidePaint.setColor(0x66FFFFFF);
        guidePaint.setStyle(Paint.Style.STROKE);
        guidePaint.setStrokeWidth(dp(1f));
        setWillNotDraw(false);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void setListener(OnCropListener l) {
        this.listener = l;
    }

    public void setBitmapSize(int w, int h) {
        this.bitmapWidth = w;
        this.bitmapHeight = h;
        this.hasSelection = false;
        updateImageRect();
        invalidate();
    }

    public void setCropMode(boolean on) {
        this.cropMode = on;
        this.hasSelection = false;
        invalidate();
    }

    public boolean isCropMode() {
        return cropMode;
    }

    public void clearSelection() {
        hasSelection = false;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateImageRect();
    }

    private void updateImageRect() {
        int vw = getWidth();
        int vh = getHeight();
        if (vw <= 0 || vh <= 0 || bitmapWidth <= 0 || bitmapHeight <= 0) {
            imageRect.set(0, 0, vw, vh);
            return;
        }
        float scale = Math.min(vw / (float) bitmapWidth, vh / (float) bitmapHeight);
        float dw = bitmapWidth * scale;
        float dh = bitmapHeight * scale;
        float dx = (vw - dw) / 2f;
        float dy = (vh - dh) / 2f;
        imageRect.set(dx, dy, dx + dw, dy + dh);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmapWidth <= 0 || bitmapHeight <= 0) {
            return;
        }
        if (!hasSelection || selection.width() < 1f || selection.height() < 1f) {
            if (cropMode) {
                canvas.drawRect(imageRect, guidePaint);
            }
            return;
        }
        // 四周压暗
        canvas.drawRect(0, 0, getWidth(), selection.top, dimPaint);
        canvas.drawRect(0, selection.bottom, getWidth(), getHeight(), dimPaint);
        canvas.drawRect(0, selection.top, selection.left, selection.bottom, dimPaint);
        canvas.drawRect(selection.right, selection.top, getWidth(), selection.bottom, dimPaint);
        // 边框
        canvas.drawRect(selection, borderPaint);
        // 四角把手
        float h = dp(14f);
        float t = dp(3f);
        canvas.drawRect(selection.left - t / 2, selection.top - t / 2, selection.left + h, selection.top + t / 2, handlePaint);
        canvas.drawRect(selection.left - t / 2, selection.top - t / 2, selection.left + t / 2, selection.top + h, handlePaint);
        canvas.drawRect(selection.right - h, selection.top - t / 2, selection.right + t / 2, selection.top + t / 2, handlePaint);
        canvas.drawRect(selection.right - t / 2, selection.top - t / 2, selection.right + t / 2, selection.top + h, handlePaint);
        canvas.drawRect(selection.left - t / 2, selection.bottom - t / 2, selection.left + h, selection.bottom + t / 2, handlePaint);
        canvas.drawRect(selection.left - t / 2, selection.bottom - h, selection.left + t / 2, selection.bottom + t / 2, handlePaint);
        canvas.drawRect(selection.right - h, selection.bottom - t / 2, selection.right + t / 2, selection.bottom + t / 2, handlePaint);
        canvas.drawRect(selection.right - t / 2, selection.bottom - h, selection.right + t / 2, selection.bottom + t / 2, handlePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!cropMode || bitmapWidth <= 0) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = clampX(event.getX());
                downY = clampY(event.getY());
                selection.set(downX, downY, downX, downY);
                hasSelection = true;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                float x = clampX(event.getX());
                float y = clampY(event.getY());
                selection.set(Math.min(downX, x), Math.min(downY, y),
                        Math.max(downX, x), Math.max(downY, y));
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float x = clampX(event.getX());
                float y = clampY(event.getY());
                selection.set(Math.min(downX, x), Math.min(downY, y),
                        Math.max(downX, x), Math.max(downY, y));
                float min = dp(24f);
                if (selection.width() < min || selection.height() < min) {
                    hasSelection = false;
                    invalidate();
                    return true;
                }
                invalidate();
                dispatchSelection();
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private float clampX(float x) {
        return Math.max(imageRect.left, Math.min(imageRect.right, x));
    }

    private float clampY(float y) {
        return Math.max(imageRect.top, Math.min(imageRect.bottom, y));
    }

    private void dispatchSelection() {
        if (listener == null) {
            return;
        }
        float scale = imageRect.width() / (float) bitmapWidth;
        if (scale <= 0f) {
            return;
        }
        int left = Math.round((selection.left - imageRect.left) / scale);
        int top = Math.round((selection.top - imageRect.top) / scale);
        int right = Math.round((selection.right - imageRect.left) / scale);
        int bottom = Math.round((selection.bottom - imageRect.top) / scale);
        left = Math.max(0, Math.min(bitmapWidth - 1, left));
        top = Math.max(0, Math.min(bitmapHeight - 1, top));
        right = Math.max(left + 1, Math.min(bitmapWidth, right));
        bottom = Math.max(top + 1, Math.min(bitmapHeight, bottom));
        listener.onCropSelected(left, top, right - left, bottom - top);
    }
}
