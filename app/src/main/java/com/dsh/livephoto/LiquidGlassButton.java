package com.dsh.livephoto;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

/**
 * Tactile Apple Liquid Glass button/capsule built on TextView.
 * Renders glass optics via a custom background Drawable (rock-solid across API 21–36 HWUI)
 * and keeps optional icons optically centered right beside the label text.
 */
public class LiquidGlassButton extends TextView {

    private LiquidGlassHelper.Style style = LiquidGlassHelper.Style.PILL_SOFT;
    private LiquidGlassHelper.Style inactiveStyle = LiquidGlassHelper.Style.PILL_SOFT;
    private float cornerRadiusDp = 999f;
    private boolean isPill = true;
    private boolean active = false;
    private float pressAmount = 0f;
    private ValueAnimator pressAnim;

    private Drawable iconDrawable;
    private int iconSizePx = 0;
    private int iconGapPx = 0;
    private boolean iconCenteredWithText = true;
    private boolean singleLineMode = true;

    private final Drawable glassBackground = new Drawable() {
        @Override
        public void draw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            float r = isPill
                    ? Math.min(w, h) * 0.5f
                    : LiquidGlassHelper.dp(LiquidGlassButton.this, cornerRadiusDp);
            LiquidGlassHelper.drawGlass(LiquidGlassButton.this, canvas, r, style, pressAmount);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    };

    public LiquidGlassButton(Context context) {
        super(context);
        init();
    }

    public LiquidGlassButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LiquidGlassButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setClickable(true);
        setFocusable(true);
        setGravity(Gravity.CENTER);
        setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setIncludeFontPadding(false);
        setBackground(glassBackground);
        if (Build.VERSION.SDK_INT >= 21) {
            setStateListAnimator(null);
        }
        // Only apply singleLine default if XML didn't request multi-line
        if (getMaxLines() <= 1 || getMaxLines() == Integer.MAX_VALUE) {
            // Keep callers in control via XML/setAllowMultiline
        }
    }

    public void setAllowMultiline(boolean multiline) {
        this.singleLineMode = !multiline;
        this.iconCenteredWithText = !multiline;
        setSingleLine(!multiline);
        if (multiline) {
            setMaxLines(3);
            setEllipsize(TextUtils.TruncateAt.END);
        } else {
            setMaxLines(1);
            setEllipsize(TextUtils.TruncateAt.END);
        }
        invalidate();
    }

    public void setLiquidStyle(LiquidGlassHelper.Style style) {
        this.style = style;
        this.inactiveStyle = style;
        updateOutline();
        invalidate();
    }

    public void setCornerRadiusDp(float dp) {
        this.cornerRadiusDp = dp;
        this.isPill = dp >= 900f;
        updateOutline();
        invalidate();
    }

    public void setActive(boolean active) {
        this.active = active;
        this.style = active ? LiquidGlassHelper.Style.PILL_ACCENT : inactiveStyle;
        invalidate();
    }

    public boolean isLiquidActive() {
        return active;
    }

    public void setIcon(int resId, int sizeDp, int tintColor) {
        try {
            Drawable d = getResources().getDrawable(resId);
            if (d == null) {
                return;
            }
            d = d.mutate();
            d.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
            iconSizePx = Math.round(LiquidGlassHelper.dp(this, sizeDp));
            iconGapPx = Math.round(LiquidGlassHelper.dp(this, 6f));
            d.setBounds(0, 0, iconSizePx, iconSizePx);
            iconDrawable = d;
            if (!iconCenteredWithText) {
                setCompoundDrawables(d, null, null, null);
                setCompoundDrawablePadding(iconGapPx);
            } else {
                setCompoundDrawables(null, null, null, null);
            }
            invalidate();
        } catch (Throwable ignored) {
        }
    }

    public void clearIcon() {
        iconDrawable = null;
        iconSizePx = 0;
        iconGapPx = 0;
        setCompoundDrawables(null, null, null, null);
        invalidate();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1.0f : 0.44f);
        if (!enabled) {
            animatePress(false);
        }
    }

    private void updateOutline() {
        LiquidGlassHelper.applyOutline(this, LiquidGlassHelper.dp(this, cornerRadiusDp), isPill);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateOutline();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (iconDrawable != null && iconCenteredWithText) {
            int extra = iconSizePx + iconGapPx;
            int modeW = MeasureSpec.getMode(widthMeasureSpec);
            if (modeW != MeasureSpec.EXACTLY) {
                int desired = getMeasuredWidth() + extra;
                setMeasuredDimension(resolveSize(desired, widthMeasureSpec), getMeasuredHeight());
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (isEnabled()) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                animatePress(true);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                animatePress(false);
            }
        }
        return super.onTouchEvent(event);
    }

    private void animatePress(boolean pressed) {
        if (pressAnim != null) {
            pressAnim.cancel();
        }
        final float target = pressed ? 1f : 0f;
        final float start = pressAmount;
        if (Math.abs(target - start) < 0.01f) {
            return;
        }
        animate()
                .scaleX(pressed ? 0.962f : 1.0f)
                .scaleY(pressed ? 0.962f : 1.0f)
                .setDuration(pressed ? 90L : 220L)
                .setInterpolator(pressed ? new DecelerateInterpolator(1.5f) : new OvershootInterpolator(1.25f))
                .start();

        pressAnim = ValueAnimator.ofFloat(start, target);
        pressAnim.setDuration(pressed ? 90L : 200L);
        pressAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                pressAmount = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        pressAnim.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (iconDrawable != null && iconCenteredWithText && singleLineMode) {
            CharSequence text = getText();
            String label = (text == null) ? "" : text.toString();
            android.text.TextPaint tp = getPaint();
            tp.setColor(getCurrentTextColor());
            float textW = label.length() == 0 ? 0f : tp.measureText(label);
            float totalW = iconSizePx + (textW > 0f ? iconGapPx + textW : 0f);
            float innerLeft = getPaddingLeft();
            float innerW = Math.max(0f, getWidth() - getPaddingLeft() - getPaddingRight());
            float startX = innerLeft + Math.max(0f, (innerW - totalW) * 0.5f);
            float iconTop = (getHeight() - iconSizePx) * 0.5f;

            // Draw icon flush left of the label
            int saveIcon = canvas.save();
            canvas.translate(startX, iconTop);
            iconDrawable.setBounds(0, 0, iconSizePx, iconSizePx);
            iconDrawable.draw(canvas);
            canvas.restoreToCount(saveIcon);

            // Draw label at exact horizontal position beside icon (immune to BoringLayout width mismatch)
            if (textW > 0f) {
                android.graphics.Paint.FontMetrics fm = tp.getFontMetrics();
                float textY = getHeight() * 0.5f - (fm.ascent + fm.descent) * 0.5f;
                canvas.drawText(label, startX + iconSizePx + iconGapPx, textY, tp);
            }
            return;
        }
        super.onDraw(canvas);
    }
}
