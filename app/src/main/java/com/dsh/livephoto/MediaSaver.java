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

/** 通用相册写入器：图片与视频都走这里（DCIM/LivePhoto）。 */
final class MediaSaver {

    static final String ALBUM = "LivePhoto";

    static final class Target {
        OutputStream out;
        Uri uri;
        File file;
        String displayPath;
        boolean pending;
        boolean isVideo;
        String mime;
    }

    private MediaSaver() {
    }

    static String newName(String prefix, String ext) {
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US);
        long ms = System.currentTimeMillis();
        return prefix + fmt.format(new java.util.Date(ms)) + "_" + (ms % 1000) + "." + ext;
    }

    static Target open(Context ctx, String fileName, String mime, boolean video) throws IOException {
        Throwable mediaStoreError = null;
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return openMediaStore(ctx, fileName, mime, video);
            } catch (Throwable t) {
                mediaStoreError = t;
            }
        }
        try {
            return openDirect(fileName, mime, video);
        } catch (IOException e) {
            if (mediaStoreError != null) {
                throw new IOException("相册写入失败：" + mediaStoreError.getMessage()
                        + " / " + e.getMessage());
            }
            throw e;
        }
    }

    private static Target openMediaStore(Context ctx, String fileName, String mime, boolean video)
            throws IOException {
        Target t = new Target();
        t.isVideo = video;
        t.mime = mime;
        ContentResolver cr = ctx.getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/" + ALBUM);
        if (Build.VERSION.SDK_INT >= 29) {
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        }
        long now = System.currentTimeMillis();
        cv.put(MediaStore.MediaColumns.DATE_ADDED, now / 1000L);
        cv.put(MediaStore.MediaColumns.DATE_MODIFIED, now / 1000L);
        if (video) {
            cv.put(MediaStore.Video.Media.DURATION, 0);
        } else {
            cv.put(MediaStore.Images.Media.DATE_TAKEN, now);
        }
        Uri collection = video
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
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

    private static Target openDirect(String fileName, String mime, boolean video) throws IOException {
        Target t = new Target();
        t.isVideo = video;
        t.mime = mime;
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

    static Uri finish(Context ctx, Target t) throws IOException {
        if (t.out != null) {
            t.out.flush();
            t.out.close();
            t.out = null;
        }
        if (Build.VERSION.SDK_INT >= 29 && t.pending && t.uri != null) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.IS_PENDING, 0);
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
                        new String[]{t.mime},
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
