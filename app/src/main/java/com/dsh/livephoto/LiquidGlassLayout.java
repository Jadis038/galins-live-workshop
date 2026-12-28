package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/**
 * LinearLayout container rendered as an Apple Liquid Glass card/panel.
 */
public class LiquidGlassLayout extends LinearLayout {

    private LiquidGlassHelper.Style style = LiquidGlassHelper.Style.CARD;
    private float cornerRadiusDp = 24f;
    private boolean isPill = false;

    public LiquidGlassLayout(Context context) {
        super(context);
        init();
    }

    public LiquidGlassLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LiquidGlassLayout(Context context, AttributeSet attrs, int defStyleAttr) {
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
}
