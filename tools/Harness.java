package com.dsh.livephoto;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/** 桌面对拍工具：用与 App 完全相同的 MotionPhotoWriter 生成实况照片，供外部校验。 */
public class Harness {

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.out.println("usage: Harness cover.jpg video.mp4 out.jpg tsUs [oppo|generic]");
            return;
        }
        byte[] cover = readAll(new File(args[0]));
        byte[] video = readAll(new File(args[1]));
        long tsUs = Long.parseLong(args[3]);
        String modeName = args.length < 5 ? "oppo" : args[4].toLowerCase(java.util.Locale.US);
        boolean isOppo = modeName.startsWith("oppo");

        int mode = modeName.startsWith("vivo") ? MotionPhotoWriter.MODE_VIVO
                : (modeName.startsWith("xiaomi") ? MotionPhotoWriter.MODE_XIAOMI
                : (modeName.startsWith("samsung") ? MotionPhotoWriter.MODE_SAMSUNG
                : (modeName.startsWith("honor") ? MotionPhotoWriter.MODE_HONOR
                : (modeName.startsWith("google") ? MotionPhotoWriter.MODE_GOOGLE
                : MotionPhotoWriter.MODE_OPPO))));
        byte[] jpegPart = MotionPhotoWriter.buildLivePhotoJpeg(
                cover, video.length, tsUs, mode, "OPPO", "PHY110");

        byte[] trailer = (mode == MotionPhotoWriter.MODE_HONOR)
                ? MotionPhotoWriter.buildHonorTail(video.length, tsUs / 1000L, 3000L)
                : MotionPhotoWriter.extraTrailerFor(mode);
        FileOutputStream fos = new FileOutputStream(args[2]);
        try {
            fos.write(jpegPart);
            fos.write(video);
            if (trailer != null) {
                fos.write(trailer);
            }
        } finally {
            fos.close();
        }
        System.out.println("cover=" + cover.length
                + " video=" + video.length
                + " jpegPart=" + jpegPart.length
                + " total=" + (jpegPart.length + video.length)
                + " mode=" + modeName);
    }

    private static byte[] readAll(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) {
                bos.write(buf, 0, r);
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }
}