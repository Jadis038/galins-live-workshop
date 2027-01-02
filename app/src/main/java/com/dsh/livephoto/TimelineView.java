package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Video timeline: rounded filmstrip thumbnails, Liquid Glass trim rails & handles,
 * glowing playhead needle, and coral-rose cover pin.
 */
public class TimelineView extends View {

    public interface Listener {
        void onTrimChanged(long startMs, long endMs);

        void onPlayheadChanged(long ms);

        void onCoverChanged(long ms);

        /** Called while dragging trim handles so preview can scrub the exact cut edge. */
        void onTrimPreview(long ms);
    }

    private static final int DRAG_NONE = 0;
    private static final int DRAG_START = 1;
    private static final int DRAG_END = 2;
    private static final int DRAG_PLAYHEAD = 3;
    private static final int DRAG_COVER = 4;
    private static final int DRAG_SEGMENT = 5;

    private final List<Bitmap> thumbs = new ArrayList<Bitmap>();
    private final Paint thumbPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint railPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint playheadShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint playheadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coverPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coverRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();
    private final RectF trackRect = new RectF();
    private final RectF handleRect = new RectF();
    private final Path clipPath = new Path();

    private long durationMs = 0L;
    private long trimStartMs = 0L;
    private long trimEndMs = 0L;
    private long playheadMs = 0L;
    private long coverMs = -1L;
    private long maxTrimMs = 0L;
    private long segmentGrabMs = 0L;
    private boolean segmentMoved = false;

    private int dragMode = DRAG_NONE;
    private Listener listener;

    public TimelineView(Context context) {
        super(context);
        init();
    }

    public TimelineView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TimelineView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        dimPaint.setColor(0x9E0A0E17);
        railPaint.setColor(0xF2FFFFFF);
        railPaint.setStyle(Paint.Style.STROKE);
        railPaint.setStrokeWidth(dp(2.5f));
        handlePaint.setColor(0xF7FFFFFF);
        handleEdgePaint.setColor(0x88007AFF);
        handleEdgePaint.setStyle(Paint.Style.STROKE);
        handleEdgePaint.setStrokeWidth(dp(1.2f));
        gripPaint.setColor(0x66101828);
        gripPaint.setStrokeWidth(dp(1.6f));
        gripPaint.setStrokeCap(Paint.Cap.ROUND);

        playheadShadowPaint.setColor(0x66000000);
        playheadShadowPaint.setStrokeWidth(dp(4.6f));
        playheadShadowPaint.setStrokeCap(Paint.Cap.ROUND);
        playheadPaint.setColor(0xFFFFFFFF);
        playheadPaint.setStrokeWidth(dp(2.2f));
        playheadPaint.setStrokeCap(Paint.Cap.ROUND);

        coverPaint.setColor(0xFFFF375F);
        coverPaint.setStrokeWidth(dp(1.8f));
        coverRingPaint.setColor(0xFFFFFFFF);
        coverRingPaint.setStyle(Paint.Style.STROKE);
        coverRingPaint.setStrokeWidth(dp(1.5f));

        emptyPaint.setColor(0x1F0E1525);
        emptyStrokePaint.setColor(0x220E1525);
        emptyStrokePaint.setStyle(Paint.Style.STROKE);
        emptyStrokePaint.setStrokeWidth(dp(1f));
        tickPaint.setColor(0x280E1525);
        tickPaint.setStrokeWidth(dp(1f));
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        hintPaint.setColor(0xFF5D6B82);
        hintPaint.setTextAlign(Paint.Align.CENTER);
        hintPaint.setTextSize(sp(11.5f));
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setThumbs(List<Bitmap> list) {
        for (Bitmap b : thumbs) {
            if (b != null) {
                try {
                    b.recycle();
                } catch (Throwable ignored) {
                }
            }
        }
        thumbs.clear();
        if (list != null) {
            thumbs.addAll(list);
        }
        invalidate();
    }

    public void setVideoDuration(long ms) {
        durationMs = Math.max(0L, ms);
        trimStartMs = 0L;
        trimEndMs = durationMs;
        playheadMs = 0L;
        coverMs = -1L;
        invalidate();
    }

    public void setTrim(long startMs, long endMs) {
        if (durationMs <= 0) {
            return;
        }
        long[] r = TrimMath.clampToMax(startMs, endMs, durationMs, maxTrimMs);
        trimStartMs = r[0];
        trimEndMs = r[1];
        invalidate();
    }

    public void setMaxTrimLength(long ms) {
        android.util.Log.i("LPS", "setMaxTrimLength ms=" + ms + " dur=" + durationMs);
        maxTrimMs = Math.max(0L, ms);
        if (durationMs > 0) {
            long[] r = TrimMath.clampToMax(trimStartMs, trimEndMs, durationMs, maxTrimMs);
            trimStartMs = r[0];
            trimEndMs = r[1];
        }
        invalidate();
    }

    public long getMaxTrimLength() {
        return maxTrimMs;
    }

    public void setTrimLength(long lengthMs) {
        android.util.Log.i("LPS", "setTrimLength len=" + lengthMs + " dur=" + durationMs);
        if (durationMs <= 0) {
            return;
        }
        long[] r = TrimMath.setLength(trimStartMs, trimEndMs, lengthMs, durationMs, maxTrimMs);
        trimStartMs = r[0];
        trimEndMs = r[1];
        invalidate();
    }

    public void setPlayhead(long ms) {
        playheadMs = clamp(ms, 0, durationMs);
        invalidate();
    }

    public void setCover(long ms) {
        coverMs = ms < 0 ? -1L : clamp(ms, 0, durationMs);
        invalidate();
    }

    public long getTrimStart() {
        return trimStartMs;
    }

    public long getTrimEnd() {
        return trimEndMs;
    }

    public long getPlayhead() {
        return playheadMs;
    }

    private long clamp(long v, long min, long max) {
        if (v < min) {
            return min;
        }
        if (v > max) {
            return max;
        }
        return v;
    }

    private float pad() {
        return dp(12f);
    }

    private float xForTime(long ms) {
        if (durationMs <= 0) {
            return pad();
        }
        float left = pad();
        float right = getWidth() - pad();
        return left + (right - left) * ((float) ms / (float) durationMs);
    }

    private long timeForX(float x) {
        float left = pad();
        float right = getWidth() - pad();
        if (right <= left) {
            return 0L;
        }
        float r = (x - left) / (right - left);
        if (r < 0f) {
            r = 0f;
        }
        if (r > 1f) {
            r = 1f;
        }
        return (long) (r * durationMs);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float radius = dp(12f);
        float top = dp(15f);
        float bottom = h - dp(13f);
        trackRect.set(pad(), top, w - pad(), bottom);

        if (durationMs <= 0) {
            // Sleek frosted empty filmstrip track
            canvas.drawRoundRect(trackRect, radius, radius, emptyPaint);
            canvas.drawRoundRect(trackRect, radius, radius, emptyStrokePaint);
            int ticks = 18;
            float innerW = trackRect.width() - dp(16f);
            for (int i = 0; i <= ticks; i++) {
                float tx = trackRect.left + dp(8f) + innerW * (i / (float) ticks);
                float tickH = (i % 6 == 0) ? dp(10f) : dp(5f);
                canvas.drawLine(tx, trackRect.top + dp(4f), tx, trackRect.top + dp(4f) + tickH, tickPaint);
                canvas.drawLine(tx, trackRect.bottom - dp(4f) - tickH, tx, trackRect.bottom - dp(4f), tickPaint);
            }
            Paint.FontMetrics fm = hintPaint.getFontMetrics();
            float ty = trackRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText("载入视频后可拖动裁剪与选帧", trackRect.centerX(), ty, hintPaint);
            return;
        }

        // Clip rounded track for thumbnails and outer dim masks
        clipPath.reset();
        clipPath.addRoundRect(trackRect, radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clipPath);

        // Dark track base behind thumbs
        emptyPaint.setColor(0xFF141821);
        canvas.drawRect(trackRect, emptyPaint);
        emptyPaint.setColor(0x1F0E1525);

        if (!thumbs.isEmpty()) {
            int n = thumbs.size();
            float tw = trackRect.width() / (float) n;
            for (int i = 0; i < n; i++) {
                Bitmap bmp = thumbs.get(i);
                if (bmp == null || bmp.isRecycled()) {
                    continue;
                }
                srcRect.set(0, 0, bmp.getWidth(), bmp.getHeight());
                dstRect.set(trackRect.left + i * tw, trackRect.top,
                        trackRect.left + (i + 1) * tw + 0.5f, trackRect.bottom);
                canvas.drawBitmap(bmp, srcRect, dstRect, thumbPaint);
            }
        }

        // Frosted dark veil outside trim range
        float xs = xForTime(trimStartMs);
        float xe = xForTime(trimEndMs);
        if (xs > trackRect.left) {
            canvas.drawRect(trackRect.left, trackRect.top, xs, trackRect.bottom, dimPaint);
        }
        if (xe < trackRect.right) {
            canvas.drawRect(xe, trackRect.top, trackRect.right, trackRect.bottom, dimPaint);
        }
        canvas.restoreToCount(save);

        // Subtle outer track rim
        canvas.drawRoundRect(trackRect, radius, radius, emptyStrokePaint);

        // Luminous Liquid Glass trim rails connecting handles
        railPaint.setShader(new LinearGradient(xs, top, xe, top,
                new int[]{0xFF0A84FF, 0xFFFFFFFF, 0xFF0A84FF},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawLine(xs, top + dp(1.2f), xe, top + dp(1.2f), railPaint);
        canvas.drawLine(xs, bottom - dp(1.2f), xe, bottom - dp(1.2f), railPaint);
        railPaint.setShader(null);

        // Sculpted glass trim handles
        drawHandle(canvas, xs, trackRect);
        drawHandle(canvas, xe, trackRect);

        // Glowing playhead needle + bottom knob
        float xp = xForTime(playheadMs);
        float phTop = trackRect.top - dp(4f);
        float phBot = trackRect.bottom + dp(5f);
        canvas.drawLine(xp, phTop, xp, phBot, playheadShadowPaint);
        canvas.drawLine(xp, phTop, xp, phBot, playheadPaint);
        canvas.drawCircle(xp, phBot, dp(4f), playheadShadowPaint);
        canvas.drawCircle(xp, phBot, dp(3.3f), playheadPaint);

        // Coral-rose cover pin above the track
        if (coverMs >= 0) {
            float xc = xForTime(coverMs);
            float pinY = trackRect.top - dp(8.5f);
            canvas.drawLine(xc, pinY + dp(3.5f), xc, trackRect.top + dp(1f), coverPaint);
            canvas.drawCircle(xc, pinY, dp(5.2f), coverPaint);
            canvas.drawCircle(xc, pinY, dp(5.2f), coverRingPaint);
        }
    }

    private void drawHandle(Canvas canvas, float x, RectF track) {
        float hw = dp(10f);
        float r = dp(4.5f);
        handleRect.set(x - hw * 0.5f, track.top - dp(1f), x + hw * 0.5f, track.bottom + dp(1f));
        canvas.drawRoundRect(handleRect, r, r, handlePaint);
        canvas.drawRoundRect(handleRect, r, r, handleEdgePaint);
        float gripH = track.height() * 0.34f;
        canvas.drawLine(x, track.centerY() - gripH * 0.5f, x, track.centerY() + gripH * 0.5f, gripPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (durationMs <= 0 || !isEnabled()) {
            return false;
        }
        float x = event.getX();
        float slop = dp(22f);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float xs = xForTime(trimStartMs);
                float xe = xForTime(trimEndMs);
                float xc = coverMs >= 0 ? xForTime(coverMs) : -9999f;
                if (Math.abs(x - xc) < slop && Math.abs(event.getY() - dp(14f)) < dp(26f)) {
                    dragMode = DRAG_COVER;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } else if (Math.abs(x - xs) < slop) {
                    dragMode = DRAG_START;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } else if (Math.abs(x - xe) < slop) {
                    dragMode = DRAG_END;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } else {
                    if (x > xs && x < xe) {
                        dragMode = DRAG_SEGMENT;
                        segmentGrabMs = timeForX(x);
                        segmentMoved = false;
                    } else {
                        dragMode = DRAG_PLAYHEAD;
                        playheadMs = timeForX(x);
                        notifyPlayhead();
                    }
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                long t = timeForX(x);
                if (dragMode == DRAG_START) {
                    long[] r = TrimMath.resizeStart(trimStartMs, trimEndMs, t, durationMs, maxTrimMs);
                    trimStartMs = r[0];
                    trimEndMs = r[1];
                    notifyTrim();
                    notifyTrimPreview(trimStartMs);
                } else if (dragMode == DRAG_END) {
                    long[] r = TrimMath.resizeEnd(trimStartMs, trimEndMs, t, durationMs, maxTrimMs);
                    trimStartMs = r[0];
                    trimEndMs = r[1];
                    notifyTrim();
                    notifyTrimPreview(trimEndMs);
                } else if (dragMode == DRAG_SEGMENT) {
                    long delta = t - segmentGrabMs;
                    if (delta == 0) {
                        return true;
                    }
                    segmentMoved = true;
                    long[] r = TrimMath.moveSegment(trimStartMs, trimEndMs, delta, durationMs, maxTrimMs);
                    trimStartMs = r[0];
                    trimEndMs = r[1];
                    segmentGrabMs = t;
                    notifyTrim();
                } else if (dragMode == DRAG_COVER) {
                    coverMs = t;
                    notifyCover();
                } else if (dragMode == DRAG_PLAYHEAD) {
                    playheadMs = t;
                    notifyPlayhead();
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (dragMode == DRAG_SEGMENT && !segmentMoved) {
                    playheadMs = timeForX(event.getX());
                    notifyPlayhead();
                }
                dragMode = DRAG_NONE;
                invalidate();
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private void notifyTrim() {
        if (listener != null) {
            listener.onTrimChanged(trimStartMs, trimEndMs);
        }
    }

    private void notifyPlayhead() {
        if (listener != null) {
            listener.onPlayheadChanged(playheadMs);
        }
    }

    private void notifyCover() {
        if (listener != null) {
            listener.onCoverChanged(coverMs);
        }
    }

    private void notifyTrimPreview(long ms) {
        if (listener != null) {
            listener.onTrimPreview(ms);
        }
    }
}
