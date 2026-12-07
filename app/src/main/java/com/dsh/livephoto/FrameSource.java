package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.Closeable;
import java.io.IOException;
import java.util.Locale;

/**
 * 打开一个视频 Uri，读取元数据并按时间点抽取帧。
 * 所有方法都在同一个工作线程上调用，内部再用 synchronized 保护 retriever。
 */
final class FrameSource implements Closeable {

    final Uri uri;
    long durationMs = -1L;
    int width = 0;
    int height = 0;
    int rotation = 0;
    long bitrate = 0L;
    long sizeBytes = -1L;
    String codecMime = null;
    String displayName = "video";

    private MediaMetadataRetriever retriever;
    private boolean closed;

    FrameSource(Uri uri) {
        this.uri = uri;
    }

    synchronized void open(Context ctx) throws IOException {
        ParcelFileDescriptor pfd = null;
        MediaExtractor extractor = null;
        try {
            pfd = IoUtil.openReadFd(ctx, uri);
            android.util.Log.i("LPS", "fs.open: fd ok");
            if (pfd == null) {
                throw new IOException("无法打开视频文件（Uri 无效）");
            }
            try {
                sizeBytes = pfd.getStatSize();
            } catch (Throwable ignored) {
                sizeBytes = -1L;
            }
            extractor = new MediaExtractor();
            extractor.setDataSource(pfd.getFileDescriptor());
            android.util.Log.i("LPS", "fs.open: extractor ok");
            int count = extractor.getTrackCount();
            for (int i = 0; i < count; i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.containsKey(MediaFormat.KEY_MIME)
                        ? f.getString(MediaFormat.KEY_MIME) : null;
                if (mime == null || !mime.startsWith("video/")) {
                    continue;
                }
                codecMime = mime;
                if (f.containsKey(MediaFormat.KEY_WIDTH)) {
                    width = f.getInteger(MediaFormat.KEY_WIDTH);
                }
                if (f.containsKey(MediaFormat.KEY_HEIGHT)) {
                    height = f.getInteger(MediaFormat.KEY_HEIGHT);
                }
                if (f.containsKey("rotation-degrees")) {
                    try {
                        rotation = f.getInteger("rotation-degrees");
                    } catch (Throwable ignored) {
                    }
                }
                if (f.containsKey(MediaFormat.KEY_DURATION)) {
                    try {
                        durationMs = f.getLong(MediaFormat.KEY_DURATION) / 1000L;
                    } catch (Throwable ignored) {
                    }
                }
                if (f.containsKey(MediaFormat.KEY_BIT_RATE)) {
                    try {
                        bitrate = f.getInteger(MediaFormat.KEY_BIT_RATE);
                    } catch (Throwable ignored) {
                    }
                }
                break;
            }
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("读取视频信息失败：" + t);
        } finally {
            if (extractor != null) {
                try {
                    extractor.release();
                } catch (Throwable ignored) {
                }
            }
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (Throwable ignored) {
                }
            }
        }

        if (codecMime == null) {
            throw new IOException("该文件里没有视频轨，请换一个视频");
        }

        retriever = new MediaMetadataRetriever();
        android.util.Log.i("LPS", "fs.open: creating retriever");
        try {
            if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                retriever.setDataSource(uri.getPath());
            } else {
                retriever.setDataSource(ctx, uri);
            }
        } catch (Throwable t) {
            throw new IOException("系统解码器无法打开该视频：" + t);
        }

        if (durationMs <= 0) {
            durationMs = parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), -1L);
        }
        if (rotation == 0) {
            int r = (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), 0L);
            if (r == 90 || r == 180 || r == 270) {
                rotation = r;
            }
        }
        if (width <= 0 || height <= 0) {
            int w = (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), 0L);
            int h = (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), 0L);
            if (w > 0) {
                width = w;
            }
            if (h > 0) {
                height = h;
            }
        }
        if (durationMs <= 0) {
            throw new IOException("无法读取视频时长，文件可能已损坏");
        }
    }

    private static long parseLong(String s, long def) {
        if (s == null || s.length() == 0) {
            return def;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    /**
     * 抽帧。exact=true 用 OPTION_CLOSEST（准确但慢），否则用关键帧（快）。
     * API 27+ 直接要求解码器输出目标尺寸，避免先解出 4K 再缩放（4K 帧约 32MB，极慢且易 GC）。
     */
    synchronized Bitmap frameAt(long timeUs, boolean exact, int maxSide) {
        if (retriever == null || closed) {
            return null;
        }
        if (timeUs < 0) {
            timeUs = 0;
        }
        long limitUs = durationMs > 0 ? durationMs * 1000L : Long.MAX_VALUE;
        if (timeUs > limitUs) {
            timeUs = limitUs;
        }

        int option = exact
                ? MediaMetadataRetriever.OPTION_CLOSEST
                : MediaMetadataRetriever.OPTION_CLOSEST_SYNC;
        int[] size = scaledSize(maxSide);
        Bitmap raw = null;
        long t0 = System.currentTimeMillis();
        if (android.os.Build.VERSION.SDK_INT >= 27 && size != null) {
            try {
                raw = retriever.getScaledFrameAtTime(timeUs, option, size[0], size[1]);
            } catch (Throwable ignored) {
            }
        }
        if (raw == null) {
            try {
                raw = retriever.getFrameAtTime(timeUs, option);
            } catch (Throwable ignored) {
            }
        }
        long cost = System.currentTimeMillis() - t0;
        if (cost > 250) {
            android.util.Log.i("LPS", "frameAt slow " + cost + "ms exact=" + exact
                    + " t=" + timeUs / 1000 + "ms scaled=" + (size != null));
        }
        if (raw == null) {
            try {
                raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            } catch (Throwable ignored) {
            }
        }
        if (raw == null) {
            try {
                raw = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            } catch (Throwable ignored) {
            }
        }
        if (raw == null) {
            return null;
        }
        return BitmapUtil.scaleToMaxSide(raw, maxSide);
    }

    /**
     * 按最大边算解码目标尺寸（保持比例，且为偶数）。
     * 注意：getScaledFrameAtTime 会把旋转应用到输出，所以竖屏视频要按「旋转后」的宽高算框，
     * 否则会得到一个很小的竖图（例如 3840x2160 旋转 90° 后只给出 456x810）。
     */
    private int[] scaledSize(int maxSide) {
        if (maxSide <= 0 || width <= 0 || height <= 0) {
            return null;
        }
        int w = width;
        int h = height;
        if (rotation == 90 || rotation == 270) {
            int t = w;
            w = h;
            h = t;
        }
        int longSide = Math.max(w, h);
        if (longSide <= maxSide) {
            return new int[]{w, h};
        }
        double k = (double) maxSide / (double) longSide;
        int tw = Math.max(2, ((int) ((double) w * k)) & ~1);
        int th = Math.max(2, ((int) ((double) h * k)) & ~1);
        return new int[]{tw, th};
    }

    /** 时间轴上用的小缩略图（关键帧即可，快） */
    synchronized Bitmap thumbAt(long timeUs, int maxSide) {
        return frameAt(timeUs, false, maxSide);
    }

    /** 旋转角度（0/90/180/270），用于转封装时写入 MP4 的方向信息。 */
    int rotationDegrees() {
        return rotation;
    }

    String codecLabel() {
        String mime = codecMime == null ? "" : codecMime.toLowerCase(Locale.US);
        if (mime.equals("video/avc")) {
            return "H.264 (AVC)";
        }
        if (mime.equals("video/hevc")) {
            return "H.265 (HEVC)";
        }
        if (mime.equals("video/av01")) {
            return "AV1";
        }
        if (mime.equals("video/x-vnd.on2.vp9")) {
            return "VP9";
        }
        if (mime.equals("video/x-vnd.on2.vp8")) {
            return "VP8";
        }
        if (mime.equals("video/mp4v-es")) {
            return "MPEG-4";
        }
        if (mime.equals("video/3gpp")) {
            return "H.263";
        }
        if (mime.equals("video/x-msvideo")) {
            return "AVI/MPEG";
        }
        return mime.length() > 0 ? mime : "未知编码";
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (retriever != null) {
            try {
                retriever.release();
            } catch (Throwable ignored) {
            }
            retriever = null;
        }
    }
}