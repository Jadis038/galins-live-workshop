package com.dsh.livephoto;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/**
 * Apple Liquid Glass segmented control with a sliding elevated glass lens thumb.
 * Supports tap selection, horizontal drag-scrubbing, and per-item enable/disable feedback.
 */
public class LiquidSegmentedControl extends View {

    public interface OnSegmentSelectedListener {
        void onSegmentSelected(int index);
    }

    public interface OnDisabledTapListener {
        void onDisabledTap(int index);
    }

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF thumbRect = new RectF();

    private String[] items = new String[0];
    private boolean[] itemEnabled = new boolean[0];
    private int selectedIndex = 0;
    private float animatedIndex = 0f;
    private ValueAnimator animator;
    private boolean dragging = false;

    private OnSegmentSelectedListener listener;
    private OnDisabledTapListener disabledTapListener;

    public LiquidSegmentedControl(Context context) {
        super(context);
        init();
    }

    public LiquidSegmentedControl(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LiquidSegmentedControl(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textPaint.setTextSize(sp(12f));
        thumbShadowPaint.setColor(0x1E0E1525);
        setClickable(true);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    public void setItems(String[] newItems) {
        if (newItems == null) {
            this.items = new String[0];
            this.itemEnabled = new boolean[0];
        } else {
            this.items = newItems.clone();
            this.itemEnabled = new boolean[newItems.length];
            for (int i = 0; i < newItems.length; i++) {
                this.itemEnabled[i] = true;
            }
        }
        if (selectedIndex >= items.length) {
            selectedIndex = 0;
            animatedIndex = 0f;
        }
        invalidate();
    }

    public void setSelectedIndex(int index, boolean animate) {
        if (items.length == 0) {
            return;
        }
        int clamped = Math.max(0, Math.min(items.length - 1, index));
        selectedIndex = clamped;
        if (animator != null) {
            animator.cancel();
        }
        if (!animate) {
            animatedIndex = clamped;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(animatedIndex, clamped);
        animator.setDuration(240L);
        animator.setInterpolator(new OvershootInterpolator(0.75f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                animatedIndex = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public void setItemEnabled(int index, boolean enabled) {
        if (index >= 0 && index < itemEnabled.length) {
            itemEnabled[index] = enabled;
            invalidate();
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1.0f : 0.45f);
        invalidate();
    }

    public void setOnSegmentSelectedListener(OnSegmentSelectedListener l) {
        this.listener = l;
    }

    public void setOnDisabledTapListener(OnDisabledTapListener l) {
        this.disabledTapListener = l;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int defaultH = Math.round(dp(36f));
        int h = resolveSize(defaultH, heightMeasureSpec);
        int w = resolveSize(Math.round(dp(200f)), widthMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || items.length == 0) {
            return;
        }
        float pad = dp(3f);
        float trackR = h * 0.5f;

        // 1. Recessed translucent track
        LiquidGlassHelper.drawGlass(this, canvas, trackR, LiquidGlassHelper.Style.SEGMENT_TRACK, 0f);

        // 2. Sliding elevated glass lens thumb
        float innerW = w - pad * 2f;
        float segW = innerW / items.length;
        float tx = pad + animatedIndex * segW;
        float tr = (h - pad * 2f) * 0.5f;

        // Soft drop shadow beneath active lens
        float shadowOffY = dp(1.5f);
        thumbRect.set(tx, pad + shadowOffY, tx + segW, h - pad + shadowOffY);
        canvas.drawRoundRect(thumbRect, tr, tr, thumbShadowPaint);

        // Liquid glass thumb
        LiquidGlassHelper.drawGlassRect(
                this, canvas,
                tx, pad, tx + segW, h - pad,
                tr, LiquidGlassHelper.Style.SEGMENT_THUMB, dragging ? 0.5f : 0f);

        // 3. Labels
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = h * 0.5f - (fm.ascent + fm.descent) * 0.5f;
        for (int i = 0; i < items.length; i++) {
            float cx = pad + segW * (i + 0.5f);
            boolean en = isEnabled() && (i >= itemEnabled.length || itemEnabled[i]);
            if (!en) {
                textPaint.setColor(0xFF9EA8B8);
            } else if (i == selectedIndex) {
                textPaint.setColor(0xFF0E1525);
            } else {
                textPaint.setColor(0xFF4F5D72);
            }
            // Gently shrink font if label is tight inside segment
            String label = items[i];
            float targetSize = sp(11.5f);
            textPaint.setTextSize(targetSize);
            float maxTextW = segW - dp(8f);
            float measured = textPaint.measureText(label);
            if (measured > maxTextW && maxTextW > 0f) {
                textPaint.setTextSize(Math.max(sp(9.5f), targetSize * (maxTextW / measured)));
            }
            canvas.drawText(label, cx, textY, textPaint);
        }
    }

    private int indexForX(float x) {
        if (items.length == 0) {
            return 0;
        }
        float pad = dp(3f);
        float innerW = Math.max(1f, getWidth() - pad * 2f);
        int idx = (int) ((x - pad) / (innerW / items.length));
        return Math.max(0, Math.min(items.length - 1, idx));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || items.length == 0) {
            return false;
        }
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE: {
                int idx = indexForX(event.getX());
                if (idx >= 0 && idx < itemEnabled.length && !itemEnabled[idx]) {
                    return true;
                }
                if (idx != selectedIndex) {
                    selectIndex(idx, true);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                dragging = false;
                if (action == MotionEvent.ACTION_UP) {
                    int idx = indexForX(event.getX());
                    if (idx >= 0 && idx < itemEnabled.length && !itemEnabled[idx]) {
                        if (disabledTapListener != null) {
                            disabledTapListener.onDisabledTap(idx);
                        }
                    } else if (idx != selectedIndex) {
                        selectIndex(idx, true);
                    }
                }
                invalidate();
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private void selectIndex(int idx, boolean animate) {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        setSelectedIndex(idx, animate);
        if (listener != null) {
            listener.onSegmentSelected(idx);
        }
    }
}
