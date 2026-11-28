package com.dsh.livephoto;

/**
 * 时间轴裁剪区间的纯数学逻辑（不含 Android 依赖，便于桌面端测试）。
 *
 * 规则：
 *   - 区间长度下限 {@link #MIN_LEN_MS}
 *   - 预设上限 maxLenMs（<=0 表示不限）
 *   - 整条拖动时长度不变，只平移，且不能超出 [0, duration]
 *   - 拖把手时可以变短，但不能超过预设上限
 */
final class TrimMath {

    static final long MIN_LEN_MS = 500L;

    private TrimMath() {
    }

    static long clamp(long v, long min, long max) {
        if (v < min) {
            return min;
        }
        if (v > max) {
            return max;
        }
        return v;
    }

    /** 按预设上限收紧区间（超长时以起点为准截断；起点放不下就往前挪） */
    static long[] clampToMax(long start, long end, long duration, long maxLenMs) {
        if (duration <= 0) {
            return new long[]{0, 0};
        }
        long s = clamp(start, 0, Math.max(0, duration - MIN_LEN_MS));
        long e = clamp(end, s + MIN_LEN_MS, duration);
        if (e - s < MIN_LEN_MS) {
            s = Math.max(0, e - MIN_LEN_MS);
        }
        if (maxLenMs > 0 && e - s > maxLenMs) {
            long len = Math.min(maxLenMs, duration);
            if (s + len > duration) {
                s = duration - len;
            }
            s = Math.max(0, s);
            e = s + len;
        }
        return new long[]{s, e};
    }

    /** 把区间设成指定长度（从当前起点开始，放不下就往前贴边） */
    static long[] setLength(long start, long end, long lengthMs, long duration, long maxLenMs) {
        if (duration <= 0) {
            return new long[]{0, 0};
        }
        long len = Math.max(MIN_LEN_MS, Math.min(lengthMs, duration));
        if (maxLenMs > 0) {
            len = Math.min(len, maxLenMs);
        }
        long s = clamp(start, 0, Math.max(0, duration - len));
        return new long[]{s, s + len};
    }

    /** 整条拖动：长度不变，平移 delta，越界则贴边 */
    static long[] moveSegment(long start, long end, long deltaMs, long duration, long maxLenMs) {
        if (duration <= 0) {
            return new long[]{0, 0};
        }
        long len = Math.max(MIN_LEN_MS, end - start);
        if (maxLenMs > 0) {
            len = Math.min(len, maxLenMs);
        }
        len = Math.min(len, duration);
        long s = start + deltaMs;
        if (s < 0) {
            s = 0;
        }
        if (s + len > duration) {
            s = duration - len;
        }
        if (s < 0) {
            s = 0;
        }
        return new long[]{s, s + len};
    }

    /** 拖左把手 */
    static long[] resizeStart(long start, long end, long newStart, long duration, long maxLenMs) {
        long s;
        if (maxLenMs > 0) {
            s = clamp(newStart, Math.max(0, end - maxLenMs), end - MIN_LEN_MS);
        } else {
            s = clamp(newStart, 0, end - MIN_LEN_MS);
        }
        return new long[]{s, end};
    }

    /** 拖右把手 */
    static long[] resizeEnd(long start, long end, long newEnd, long duration, long maxLenMs) {
        long maxEnd = duration;
        if (maxLenMs > 0) {
            maxEnd = Math.min(duration, start + maxLenMs);
        }
        long e = clamp(newEnd, start + MIN_LEN_MS, Math.max(start + MIN_LEN_MS, maxEnd));
        return new long[]{start, e};
    }
}
