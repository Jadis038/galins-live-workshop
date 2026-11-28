package com.dsh.livephoto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class BitmapUtil {

    private BitmapUtil() {
    }

    static Bitmap scaleToMaxSide(Bitmap src, int maxSide) {
        if (src == null) {
            return null;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        int longest = Math.max(w, h);
        if (maxSide <= 0 || longest <= maxSide) {
            return src;
        }
        float scale = (float) maxSide / (float) longest;
        int nw = Math.max(1, Math.round(w * scale));
        int nh = Math.max(1, Math.round(h * scale));
        Bitmap out;
        try {
            out = Bitmap.createScaledBitmap(src, nw, nh, true);
        } catch (Throwable t) {
            return src;
        }
        if (out != src) {
            src.recycle();
        }
        return out;
    }

    /** 不回收原图地缩放，返回可能是同一个对象。 */
    static Bitmap scaleCopy(Bitmap src, int maxSide) {
        if (src == null) {
            return null;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        int longest = Math.max(w, h);
        if (maxSide <= 0 || longest <= maxSide) {
            return src;
        }
        float scale = (float) maxSide / (float) longest;
        int nw = Math.max(1, Math.round(w * scale));
        int nh = Math.max(1, Math.round(h * scale));
        try {
            return Bitmap.createScaledBitmap(src, nw, nh, true);
        } catch (Throwable t) {
            return src;
        }
    }

    /** 不回收原图地旋转。 */
    static Bitmap rotateCopy(Bitmap src, int degrees) {
        if (src == null) {
            return null;
        }
        int d = ((degrees % 360) + 360) % 360;
        if (d == 0) {
            return src;
        }
        Matrix m = new Matrix();
        m.postRotate(d);
        try {
            return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        } catch (Throwable t) {
            return src;
        }
    }

    static Bitmap rotate(Bitmap src, int degrees) {
        if (src == null) {
            return null;
        }
        int d = ((degrees % 360) + 360) % 360;
        if (d == 0) {
            return src;
        }
        Matrix m = new Matrix();
        m.postRotate(d);
        Bitmap out;
        try {
            out = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        } catch (Throwable t) {
            return src;
        }
        if (out != src) {
            src.recycle();
        }
        return out;
    }

    static byte[] compressJpeg(Bitmap bmp, int quality) throws IOException {
        if (bmp == null) {
            throw new IOException("封面图为空");
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream(512 * 1024);
        boolean ok = bmp.compress(Bitmap.CompressFormat.JPEG, Math.max(40, Math.min(100, quality)), bos);
        if (!ok) {
            throw new IOException("JPEG 编码失败");
        }
        return bos.toByteArray();
    }

    /**
     * 从 Uri 解码图片（自动按 EXIF 摆正），长边限制为 maxSide。
     */
    static Bitmap decodeImage(Context ctx, Uri uri, int maxSide) throws IOException {
        File tmp = null;
        try {
            tmp = File.createTempFile("cover_", ".jpg", ctx.getCacheDir());
            copyToFile(ctx, uri, tmp);
            return decodeImageFile(tmp, maxSide);
        } finally {
            if (tmp != null) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private static Bitmap decodeImageFile(File file, int maxSide) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("无法解析这张图片");
        }
        int sample = 1;
        int longest = Math.max(bounds.outWidth, bounds.outHeight);
        if (maxSide > 0) {
            while (longest / (sample * 2) >= maxSide) {
                sample *= 2;
            }
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp;
        try {
            bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (OutOfMemoryError e) {
            opts.inSampleSize = sample * 2;
            bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        }
        if (bmp == null) {
            throw new IOException("无法解析这张图片");
        }

        int exifRotate = 0;
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) {
                exifRotate = 90;
            } else if (o == ExifInterface.ORIENTATION_ROTATE_180) {
                exifRotate = 180;
            } else if (o == ExifInterface.ORIENTATION_ROTATE_270) {
                exifRotate = 270;
            }
        } catch (Throwable ignored) {
        }
        if (exifRotate != 0) {
            bmp = rotate(bmp, exifRotate);
        }
        return scaleToMaxSide(bmp, maxSide);
    }

    static void copyToFile(Context ctx, Uri uri, File dest) throws IOException {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) {
                throw new IOException("无法读取图片");
            }
            out = new FileOutputStream(dest);
            byte[] buf = new byte[128 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
            }
            out.flush();
        } finally {
            closeQuietly(in);
            closeQuietly(out);
        }
    }

    static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Throwable ignored) {
            }
        }
    }

    static String humanSize(long bytes) {
        if (bytes < 0) {
            return "?";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(java.util.Locale.US, "%.0f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(java.util.Locale.US, "%.1f MB", mb);
        }
        return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0);
    }
}
