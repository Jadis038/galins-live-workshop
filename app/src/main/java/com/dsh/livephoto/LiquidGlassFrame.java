package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * FrameLayout container rendered as an Apple Liquid Glass surface (used for preview stage & badges).
 */
public class LiquidGlassFrame extends FrameLayout {

    private LiquidGlassHelper.Style style = LiquidGlassHelper.Style.PREVIEW_FRAME;
    private float cornerRadiusDp = 24f;
    private boolean isPill = false;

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
    }

    public void setLiquidStyle(LiquidGlassHelper.Style style, float cornerRadiusDp) {
        this.style = style;
        this.cornerRadiusDp = cornerRadiusDp;
        this.isPill = cornerRadiusDp >= 900f;
        LiquidGlassHelper.applyOutline(this, LiquidGlassHelper.dp(this, cornerRadiusDp), isPill);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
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
        // For dark preview frame, draw a crisp glass rim on top of clipped media children
        if (style == LiquidGlassHelper.Style.PREVIEW_FRAME) {
            float r = isPill
                    ? Math.min(getWidth(), getHeight()) * 0.5f
                    : LiquidGlassHelper.dp(this, cornerRadiusDp);
            float rimW = LiquidGlassHelper.dp(this, 1.25f);
            float inset = rimW * 0.5f;
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(rimW);
            p.setShader(new android.graphics.LinearGradient(
                    0, 0, getWidth(), getHeight(),
                    new int[]{0x66FFFFFF, 0x20D6E9FF, 0x38FFFFFF},
                    new float[]{0f, 0.5f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            android.graphics.RectF rect = new android.graphics.RectF(
                    inset, inset, getWidth() - inset, getHeight() - inset);
            canvas.drawRoundRect(rect, Math.max(0f, r - inset), Math.max(0f, r - inset), p);
        }
    }
}
