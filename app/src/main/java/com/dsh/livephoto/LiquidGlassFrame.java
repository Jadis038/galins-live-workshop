package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * FrameLayout container rendered as an Apple Liquid Glass surface (used for preview stage & badges).
 * Caches rim Paint/Shader/RectF to avoid allocations during dispatchDraw.
 */
public class LiquidGlassFrame extends FrameLayout {

    private LiquidGlassHelper.Style style = LiquidGlassHelper.Style.PREVIEW_FRAME;
    private float cornerRadiusDp = 24f;
    private boolean isPill = false;

    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rimRect = new RectF();
    private float rimRadius = 0f;

    public LiquidGlassFrame(Context context) {
        super(context);
        init();
    }

    public LiquidGlassFrame(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LiquidGlassFrame(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        rimPaint.setStyle(Paint.Style.STROKE);
    }

    public void setLiquidStyle(LiquidGlassHelper.Style style, float cornerRadiusDp) {
        this.style = style;
        this.cornerRadiusDp = cornerRadiusDp;
        this.isPill = cornerRadiusDp >= 900f;
        updateRimCache(getWidth(), getHeight());
        LiquidGlassHelper.applyOutline(this, LiquidGlassHelper.dp(this, cornerRadiusDp), isPill);
        invalidate();
    }

    private void updateRimCache(int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        float r = isPill
                ? Math.min(w, h) * 0.5f
                : LiquidGlassHelper.dp(this, cornerRadiusDp);
        float rimW = LiquidGlassHelper.dp(this, 1.25f);
        float inset = rimW * 0.5f;
        rimPaint.setStrokeWidth(rimW);
        rimPaint.setShader(new LinearGradient(
                0, 0, w, h,
                new int[]{0x66FFFFFF, 0x20D6E9FF, 0x38FFFFFF},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
        rimRect.set(inset, inset, w - inset, h - inset);
        rimRadius = Math.max(0f, r - inset);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateRimCache(w, h);
        LiquidGlassHelper.applyOutline(this, LiquidGlassHelper.dp(this, cornerRadiusDp), isPill);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float r = isPill
                ? Math.min(getWidth(), getHeight()) * 0.5f
                : LiquidGlassHelper.dp(this, cornerRadiusDp);
        LiquidGlassHelper.drawGlass(this, canvas, r, style, 0f);
        super.onDraw(canvas);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (style == LiquidGlassHelper.Style.PREVIEW_FRAME && rimRect.width() > 0f) {
            canvas.drawRoundRect(rimRect, rimRadius, rimRadius, rimPaint);
        }
    }
}
