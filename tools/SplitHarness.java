package com.dsh.livephoto;

import java.io.File;
import java.io.FileOutputStream;

/** 桌面端验证拆解器：直接跑 App 里同一份 LivePhotoSplitter 代码。 */
public class SplitHarness {
    public static void main(String[] args) throws Exception {
        for (String path : args) {
            File f = new File(path);
            System.out.println("=".repeat(70));
            System.out.println(f.getName() + "  大小 " + f.length());
            try {
                LivePhotoSplitter.Result r = LivePhotoSplitter.analyze(path);
                System.out.println("  kind=" + r.kind
                        + "  brand=" + r.brand
                        + "  note=" + r.note);
                System.out.println("  imageLength=" + r.imageLength
                        + "  " + r.imageWidth + "x" + r.imageHeight);
                System.out.println("  videoOffset=" + r.videoOffset
                        + "  videoLength=" + r.videoLength);
                if (r.videoOffset > 0) {
                    java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r");
                    try {
                        long t = LivePhotoSplitter.trimToLastBox(raf, r.videoOffset, r.videoLength);
                        System.out.println("  trimToLastBox -> " + t);
                    } finally { raf.close(); }
                }
                if (r.hasVideo()) {
                    String base = f.getParentFile().getAbsolutePath() + File.separator
                            + f.getName().replaceAll("\\.[^.]+$", "");
                    if (r.kind == LivePhotoSplitter.KIND_JPEG) {
                        File img = new File(base + "_out.jpg");
                        FileOutputStream io = new FileOutputStream(img);
                        try {
                            LivePhotoSplitter.copyImage(path, r, io);
                        } finally {
                            io.close();
                        }
                        System.out.println("  图片导出 " + img.length());
                    }
                    File vid = new File(base + "_out.mp4");
                    FileOutputStream vo = new FileOutputStream(vid);
                    try {
                        LivePhotoSplitter.copyVideo(path, r, vo);
                    } finally {
                        vo.close();
                    }
                    System.out.println("  视频导出 " + vid.length());
                }
            } catch (Throwable t) {
                System.out.println("  失败: " + t);
            }
        }
    }
}
