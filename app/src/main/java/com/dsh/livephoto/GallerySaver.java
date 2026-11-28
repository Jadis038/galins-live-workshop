package com.dsh.livephoto;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** 把生成的实况照片写进相册（DCIM/LivePhoto）。 */
final class GallerySaver {

    static final String ALBUM = "LivePhoto";
    static final String MIME = "image/jpeg";

    static final class Target {
        OutputStream out;
        Uri uri;
        File file;
        String displayPath;
        boolean pending;
    }

    private GallerySaver() {
    }

    static String newFileName() {
        return newFileName("IMG_", "");
    }

    static String newFileName(String prefix, String extra) {
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US);
        String suffix = "";
        try {
            suffix = "_" + (System.currentTimeMillis() % 1000);
        } catch (Throwable ignored) {
        }
        String p = (prefix == null || prefix.length() == 0) ? "IMG_" : prefix;
        return p + fmt.format(new java.util.Date()) + suffix
                + (extra == null ? "" : extra) + ".jpg";
    }

    static Target open(Context ctx, String fileName) throws IOException {
        Throwable mediaStoreError = null;
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return openMediaStore(ctx, fileName);
            } catch (Throwable t) {
                mediaStoreError = t;
            }
        }
        // 直接写文件：Android 10 以下靠 WRITE_EXTERNAL_STORAGE；
        // Android 11+ 需要“所有文件访问”权限，否则会失败。
        try {
            return openDirect(fileName);
        } catch (IOException e) {
            if (mediaStoreError != null) {
                throw new IOException("相册写入失败：" + mediaStoreError.getMessage()
                        + " / " + e.getMessage());
            }
            throw e;
        }
    }

    private static Target openMediaStore(Context ctx, String fileName) throws IOException {
        Target t = new Target();
        ContentResolver cr = ctx.getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
        cv.put(MediaStore.Images.Media.MIME_TYPE, MIME);
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/" + ALBUM);
        cv.put(MediaStore.Images.Media.IS_PENDING, 1);
        long now = System.currentTimeMillis();
        cv.put(MediaStore.Images.Media.DATE_ADDED, now / 1000L);
        cv.put(MediaStore.Images.Media.DATE_MODIFIED, now / 1000L);
        cv.put(MediaStore.Images.Media.DATE_TAKEN, now);
        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = cr.insert(collection, cv);
        if (uri == null) {
            throw new IOException("无法在相册中创建文件");
        }
        t.uri = uri;
        t.pending = true;
        t.displayPath = "DCIM/" + ALBUM + "/" + fileName;
        OutputStream os = cr.openOutputStream(uri, "w");
        if (os == null) {
            try {
                cr.delete(uri, null, null);
            } catch (Throwable ignored) {
            }
            throw new IOException("无法写入相册");
        }
        t.out = new BufferedOutputStream(os, 512 * 1024);
        return t;
    }

    private static Target openDirect(String fileName) throws IOException {
        Target t = new Target();
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), ALBUM);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("无法创建目录 " + dir.getAbsolutePath());
        }
        File f = new File(dir, fileName);
        t.file = f;
        t.displayPath = f.getAbsolutePath();
        t.out = new BufferedOutputStream(new FileOutputStream(f), 512 * 1024);
        return t;
    }

    /** 关闭输出流并把文件登记进相册，返回可在其它应用打开的 Uri（可能为 null）。 */
    static Uri finish(Context ctx, Target t) throws IOException {
        if (t.out != null) {
            t.out.flush();
            t.out.close();
            t.out = null;
        }
        if (Build.VERSION.SDK_INT >= 29 && t.pending && t.uri != null) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.IS_PENDING, 0);
            try {
                ctx.getContentResolver().update(t.uri, cv, null, null);
            } catch (Throwable ignored) {
            }
            return t.uri;
        }
        if (t.file != null && t.file.exists()) {
            final AtomicReference<Uri> result = new AtomicReference<Uri>();
            final CountDownLatch latch = new CountDownLatch(1);
            try {
                MediaScannerConnection.scanFile(ctx,
                        new String[]{t.file.getAbsolutePath()},
                        new String[]{MIME},
                        new MediaScannerConnection.OnScanCompletedListener() {
                            @Override
                            public void onScanCompleted(String path, Uri uri) {
                                result.set(uri);
                                latch.countDown();
                            }
                        });
                latch.await(4, TimeUnit.SECONDS);
            } catch (Throwable ignored) {
                latch.countDown();
            }
            return result.get();
        }
        return null;
    }
}
