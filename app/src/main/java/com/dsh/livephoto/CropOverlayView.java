package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Interactive crop overlay with rule-of-thirds grid, rounded L-brackets,
 * and live dark-glass pixel dimension badge while dragging.
 */
public class CropOverlayView extends View {

    public interface OnCropListener {
        void onCropSelected(int left, int top, int width, int height);
    }

    private final Paint dimPaint = new Paint();
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF imageRect = new RectF();
    private final RectF selection = new RectF();
    private final RectF badgeRect = new RectF();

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
        dimPaint.setColor(0xA80A0E17);
        borderPaint.setColor(0xE8FFFFFF);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1.3f));

        handlePaint.setColor(Color.WHITE);
        handlePaint.setStyle(Paint.Style.STROKE);
        handlePaint.setStrokeWidth(dp(3.2f));
        handlePaint.setStrokeCap(Paint.Cap.ROUND);
        handlePaint.setStrokeJoin(Paint.Join.ROUND);

        gridPaint.setColor(0x55FFFFFF);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(0.8f));

        guidePaint.setColor(0x70FFFFFF);
        guidePaint.setStyle(Paint.Style.STROKE);
        guidePaint.setStrokeWidth(dp(1.2f));

        badgeBgPaint.setColor(0xD6121720);
        badgeRimPaint.setColor(0x55FFFFFF);
        badgeRimPaint.setStyle(Paint.Style.STROKE);
        badgeRimPaint.setStrokeWidth(dp(0.8f));

        badgeTextPaint.setColor(Color.WHITE);
        badgeTextPaint.setTextSize(sp(11f));
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);
        badgeTextPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        setWillNotDraw(false);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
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
        // Darkened outer mask
        canvas.drawRect(0, 0, getWidth(), selection.top, dimPaint);
        canvas.drawRect(0, selection.bottom, getWidth(), getHeight(), dimPaint);
        canvas.drawRect(0, selection.top, selection.left, selection.bottom, dimPaint);
        canvas.drawRect(selection.right, selection.top, getWidth(), selection.bottom, dimPaint);

        // Rule-of-thirds guides
        float thirdW = selection.width() / 3f;
        float thirdH = selection.height() / 3f;
        canvas.drawLine(selection.left + thirdW, selection.top, selection.left + thirdW, selection.bottom, gridPaint);
        canvas.drawLine(selection.left + thirdW * 2f, selection.top, selection.left + thirdW * 2f, selection.bottom, gridPaint);
        canvas.drawLine(selection.left, selection.top + thirdH, selection.right, selection.top + thirdH, gridPaint);
        canvas.drawLine(selection.left, selection.top + thirdH * 2f, selection.right, selection.top + thirdH * 2f, gridPaint);

        // Selection border
        canvas.drawRect(selection, borderPaint);

        // Rounded L-shaped corner brackets
        float arm = Math.min(dp(18f), Math.min(selection.width(), selection.height()) * 0.42f);
        float l = selection.left;
        float t = selection.top;
        float r = selection.right;
        float b = selection.bottom;
        canvas.drawLine(l, t + arm, l, t, handlePaint);
        canvas.drawLine(l, t, l + arm, t, handlePaint);
        canvas.drawLine(r - arm, t, r, t, handlePaint);
        canvas.drawLine(r, t, r, t + arm, handlePaint);
        canvas.drawLine(l, b - arm, l, b, handlePaint);
        canvas.drawLine(l, b, l + arm, b, handlePaint);
        canvas.drawLine(r - arm, b, r, b, handlePaint);
        canvas.drawLine(r, b, r, b - arm, handlePaint);

        // Live dark-glass pixel dimension badge
        float scale = imageRect.width() / (float) bitmapWidth;
        if (scale > 0f) {
            int cw = Math.max(1, Math.round(selection.width() / scale));
            int ch = Math.max(1, Math.round(selection.height() / scale));
            String text = cw + " × " + ch;
            float tw = badgeTextPaint.measureText(text);
            float padX = dp(9f);
            float bh = dp(22f);
            float bw = tw + padX * 2f;
            float cx = selection.centerX();
            float top = selection.top - bh - dp(8f);
            if (top < dp(8f)) {
                top = selection.top + dp(8f);
            }
            float left = Math.max(dp(8f), Math.min(getWidth() - bw - dp(8f), cx - bw * 0.5f));
            badgeRect.set(left, top, left + bw, top + bh);
            float br = bh * 0.5f;
            canvas.drawRoundRect(badgeRect, br, br, badgeBgPaint);
            canvas.drawRoundRect(badgeRect, br, br, badgeRimPaint);
            Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
            float ty = badgeRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(text, badgeRect.centerX(), ty, badgeTextPaint);
        }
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
