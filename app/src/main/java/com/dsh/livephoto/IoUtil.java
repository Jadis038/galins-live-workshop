package com.dsh.livephoto;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Uri 读取工具：统一处理 content:// 与 file://。
 * 部分 ROM 上 ContentResolver.openFileDescriptor(file://) 会直接抛异常（StrictMode/兼容性），
 * 这里对 file scheme 走 FileInputStream / ParcelFileDescriptor.open。
 */
final class IoUtil {

    private IoUtil() {
    }

    static ParcelFileDescriptor openReadFd(Context ctx, Uri uri) throws IOException {
        if (uri == null) {
            throw new IOException("Uri 为空");
        }
        if ("file".equals(uri.getScheme())) {
            String path = uri.getPath();
            if (path == null) {
                throw new IOException("无效的文件路径");
            }
            return ParcelFileDescriptor.open(new File(path), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        ParcelFileDescriptor pfd = ctx.getContentResolver().openFileDescriptor(uri, "r");
        if (pfd == null) {
            throw new IOException("无法打开该文件");
        }
        return pfd;
    }

    static InputStream openRead(Context ctx, Uri uri) throws IOException {
        if (uri == null) {
            throw new IOException("Uri 为空");
        }
        if ("file".equals(uri.getScheme())) {
            String path = uri.getPath();
            if (path == null) {
                throw new IOException("无效的文件路径");
            }
            return new FileInputStream(new File(path));
        }
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new IOException("无法读取该文件");
        }
        return in;
    }
}
