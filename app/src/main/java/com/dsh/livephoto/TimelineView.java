package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * 视频时间轴：缩略图条 + 可拖拽的裁剪起止把手 + 播放头 + 封面打点器。
 */
public class TimelineView extends View {

    public interface Listener {
        /** 拖动裁剪把手后回调 */
        void onTrimChanged(long startMs, long endMs);

        /** 播放头移动（预览帧变化） */
        void onPlayheadChanged(long ms);

        /** 封面打点位置变化 */
        void onCoverChanged(long ms);
    }

    private static final int DRAG_NONE = 0;
    private static final int DRAG_START = 1;
    private static final int DRAG_END = 2;
    private static final int DRAG_PLAYHEAD = 3;
    private static final int DRAG_COVER = 4;
    private static final int DRAG_SEGMENT = 5;

    private final List<Bitmap> thumbs = new ArrayList<Bitmap>();
    private final Paint thumbPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dimPaint = new Paint();
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint playheadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coverPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();

    private long durationMs = 0L;
    private long trimStartMs = 0L;
    private long trimEndMs = 0L;
    private long playheadMs = 0L;
    private long coverMs = -1L;
    private long maxTrimMs = 0L;     // 0 = 不限
    private long segmentGrabMs = 0L; // 整条拖动时按下的位置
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
        dimPaint.setColor(0x8C000000);
        handlePaint.setColor(0xFFFFFFFF);
        handleEdgePaint.setColor(0xCC2E7DFF);
        handleEdgePaint.setStyle(Paint.Style.STROKE);
        handleEdgePaint.setStrokeWidth(dp(1.5f));
        playheadPaint.setColor(0xFFFFFFFF);
        playheadPaint.setStrokeWidth(dp(2f));
        coverPaint.setColor(0xFFFF3B6B);
        emptyPaint.setColor(0xFF20242A);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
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

    /** 预设时长上限（0 = 不限）：区间只能比它短，不能更长 */
    public void setMaxTrimLength(long ms) {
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

    /** 把裁剪区间设成指定长度（预设选择时调用） */
    public void setTrimLength(long lengthMs) {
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
        return dp(11f);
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
        float radius = dp(10f);
        RectF track = new RectF(pad(), dp(14f), w - pad(), h - dp(14f));
        // 底
        canvas.drawRoundRect(track, radius, radius, emptyPaint);
        // 缩略图
        if (!thumbs.isEmpty() && durationMs > 0) {
            int n = thumbs.size();
            float tw = (w - pad() * 2) / (float) n;
            canvas.save();
            canvas.clipRect(track);
            for (int i = 0; i < n; i++) {
                Bitmap bmp = thumbs.get(i);
                if (bmp == null || bmp.isRecycled()) {
                    continue;
                }
                srcRect.set(0, 0, bmp.getWidth(), bmp.getHeight());
                dstRect.set(pad() + i * tw, track.top, pad() + (i + 1) * tw, track.bottom);
                canvas.drawBitmap(bmp, srcRect, dstRect, thumbPaint);
            }
            canvas.restore();
        }
        // 裁剪区外压暗
        float xs = xForTime(trimStartMs);
        float xe = xForTime(trimEndMs);
        canvas.drawRect(pad(), track.top, xs, track.bottom, dimPaint);
        canvas.drawRect(xe, track.top, w - pad(), track.bottom, dimPaint);
        // 裁剪把手
        drawHandle(canvas, xs, track);
        drawHandle(canvas, xe, track);
        // 播放头
        float xp = xForTime(playheadMs);
        canvas.drawLine(xp, track.top - dp(4f), xp, track.bottom + dp(4f), playheadPaint);
        canvas.drawCircle(xp, track.bottom + dp(4f), dp(3.5f), playheadPaint);
        // 封面打点
        if (coverMs >= 0 && durationMs > 0) {
            float xc = xForTime(coverMs);
            float top = track.top - dp(9f);
            canvas.drawCircle(xc, top, dp(4.5f), coverPaint);
            canvas.drawLine(xc, top, xc, track.top, coverPaint);
        }
    }

    private void drawHandle(Canvas canvas, float x, RectF track) {
        float w = dp(7f);
        RectF r = new RectF(x - w / 2f, track.top, x + w / 2f, track.bottom);
        canvas.drawRoundRect(r, dp(3f), dp(3f), handlePaint);
        canvas.drawRoundRect(r, dp(3f), dp(3f), handleEdgePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (durationMs <= 0 || !isEnabled()) {
            return false;
        }
        float x = event.getX();
        float slop = dp(20f);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float xs = xForTime(trimStartMs);
                float xe = xForTime(trimEndMs);
                float xc = coverMs >= 0 ? xForTime(coverMs) : -9999f;
                if (Math.abs(x - xc) < slop && Math.abs(event.getY() - dp(14f)) < dp(26f)) {
                    dragMode = DRAG_COVER;
                } else if (Math.abs(x - xs) < slop) {
                    dragMode = DRAG_START;
                } else if (Math.abs(x - xe) < slop) {
                    dragMode = DRAG_END;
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
                } else if (dragMode == DRAG_END) {
                    long[] r = TrimMath.resizeEnd(trimStartMs, trimEndMs, t, durationMs, maxTrimMs);
                    trimStartMs = r[0];
                    trimEndMs = r[1];
                    notifyTrim();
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
                // 点按（没拖动）：把播放头移到这里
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
}