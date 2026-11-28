package com.dsh.livephoto;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.Locale;

/**
 * 实况照片拆解器：从单文件实况照片里定位「主图」与「内嵌视频」，并原样取出。
 *
 * 兼容的封装（全部按真实样本逆向，并做过逐字节验证）：
 *   - OPPO ColorOS：XMP Container 的 MotionPhoto 项长度（前面可能还有 HDR GainMap 项）
 *   - vivo OriginOS：MicroVideoOffset（新版），或 Container 视频项（旧版，含 460B uuid 盒）
 *   - 小米旧版：XMP MicroVideoOffset
 *   - 小米新版 / Google / 索尼 / 魅族：Container 的 MotionPhoto 项
 *   - 三星：JPEG 版走 Container（含 92B SEF 尾块）；HEIC 版走顶层 mpvd 盒
 *   - 荣耀 / 华为：文件尾 60 字节 LIVE_ 标记
 *   - 微信「实况 + 原图」转封装：OPPO/generic Container 都能命中
 *   - 兜底：主图 EOI 之后扫描 ftyp
 *
 * 纯 java.io 实现，不依赖 Android API，便于桌面端验证。
 */
final class LivePhotoSplitter {

    static final int KIND_JPEG = 0;
    static final int KIND_HEIC = 1;
    static final int KIND_NO_VIDEO = 2;

    static final class Result {
        int kind = KIND_NO_VIDEO;
        long imageLength = 0L;        // JPEG：主图字节数；HEIC：整个文件
        long videoOffset = -1L;
        long videoLength = 0L;
        long fileLength = 0L;
        int imageWidth = 0;
        int imageHeight = 0;
        String brand = "未知";
        String note = "";

        boolean hasVideo() {
            return kind != KIND_NO_VIDEO && videoOffset >= 0 && videoLength > 0;
        }
    }

    private LivePhotoSplitter() {
    }

    // ---------------------------------------------------------------- 分析

    static Result analyze(String path) throws IOException {
        File f = new File(path);
        Result r = new Result();
        r.fileLength = f.length();
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            byte[] head = new byte[16];
            int n = raf.read(head);
            if (n >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8) {
                return analyzeJpeg(raf, r);
            }
            if (n >= 8 && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p') {
                return analyzeIsobmff(raf, r);
            }
            r.note = "不是可识别的图片格式";
            return r;
        } finally {
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ---------------------------------------------------------------- JPEG

    private static Result analyzeJpeg(RandomAccessFile raf, Result r) throws IOException {
        r.kind = KIND_JPEG;
        long eoi = findJpegEoi(raf);
        if (eoi < 0) {
            r.note = "JPEG 结构损坏（找不到 EOI）";
            return r;
        }
        r.imageLength = eoi + 2;
        int[] dims = readJpegSize(raf);
        r.imageWidth = dims[0];
        r.imageHeight = dims[1];

        int headLen = (int) Math.min(r.imageLength, 1024 * 1024);
        byte[] head = new byte[headLen];
        raf.seek(0);
        raf.readFully(head);
        String xmp = extractXmp(head);

        // 1) 品牌：优先 EXIF 的 Make/Model
        String brand = detectBrandFromExif(head);
        if (brand == null) {
            brand = detectBrandFromHead(head);
        }
        if (brand == null) {
            brand = detectBrandFromXmp(xmp, head);
        }

        // 2) Container 里的 MotionPhoto 项
        long containerVideoLen = findMotionPhotoItemLength(xmp);

        // 3) 旧版 MicroVideo / vivo 新版也是这个字段
        if (containerVideoLen <= 0) {
            long mv = findLong(xmp, "MicroVideoOffset=");
            if (mv > 0) {
                containerVideoLen = mv;
                if (brand == null) {
                    brand = "MicroVideo 容器";
                }
            }
        }

        // 4) 荣耀 / 华为：尾部 60 字节 LIVE_
        if (containerVideoLen <= 0) {
            long live = findHuaweiLive(raf);
            if (live > 0) {
                containerVideoLen = live;
                if (brand == null) {
                    brand = "荣耀 / 华为（LIVE_ 尾标）";
                }
            }
        }

        long candidate = -1L;
        long candidateLen = -1L;
        if (containerVideoLen > 0) {
            candidateLen = containerVideoLen;
            candidate = r.fileLength - containerVideoLen;
        }
        // 5) 兜底：主图后扫描 ftyp
        if (candidate < 0 || !looksLikeFtyp(raf, candidate)) {
            long scanned = scanForFtyp(raf, r.imageLength);
            if (scanned >= 0) {
                candidate = scanned;
                candidateLen = r.fileLength - scanned;
            }
        }
        if (candidate < 0) {
            r.kind = KIND_NO_VIDEO;
            r.note = "没有找到内嵌视频（iOS 实况是图片 + 单独的 MOV，单文件里没有视频）";
            r.brand = brand == null ? "未知" : brand;
            return r;
        }
        if (candidateLen <= 0 || candidate + candidateLen > r.fileLength) {
            candidateLen = r.fileLength - candidate;
        }
        long trimLen = trimToLastBox(raf, candidate, candidateLen);
        if (trimLen > 0) {
            candidateLen = trimLen;
        }
        r.videoOffset = candidate;
        r.videoLength = candidateLen;
        r.brand = brand == null ? "未知" : brand;
        r.kind = KIND_JPEG;
        r.note = "JPEG 主图 + 内嵌 MP4";
        return r;
    }

    /** 在熵编码数据里找下一个标记，返回 0xFF 所在偏移 */
    private static long scanNextMarker(RandomAccessFile raf, long from, long len) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long p = from;
        int prev = -1;
        while (p < len) {
            raf.seek(p);
            int read = raf.read(buf);
            if (read <= 0) {
                return -1;
            }
            for (int i = 0; i < read; i++) {
                int cur = buf[i] & 0xFF;
                if (prev == 0xFF) {
                    boolean stuffed = cur == 0x00 || (cur >= 0xD0 && cur <= 0xD7);
                    if (!stuffed) {
                        return p + i - 1;
                    }
                }
                prev = cur;
            }
            p += read;
        }
        return -1;
    }

    /** 找到主图 EOI 偏移（正确跳过熵编码数据与 0xFF00 填充） */
    private static long findJpegEoi(RandomAccessFile raf) throws IOException {
        long len = raf.length();
        long pos = 2;
        while (pos + 2 <= len) {
            raf.seek(pos);
            int b0 = raf.read();
            int b1 = raf.read();
            if (b0 < 0 || b1 < 0) {
                return -1;
            }
            if (b0 != 0xFF) {
                pos++;
                continue;
            }
            int marker = b1;
            if (marker == 0xD9) {
                return pos;
            }
            if (marker == 0x00) {
                pos += 2;
                continue;
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                pos += 2;
                continue;
            }
            raf.seek(pos + 2);
            int hi = raf.read();
            int lo = raf.read();
            if (hi < 0 || lo < 0) {
                return -1;
            }
            int segLen = ((hi & 0xFF) << 8) | (lo & 0xFF);
            if (segLen < 2) {
                return -1;
            }
            pos += 2 + segLen;
            if (marker == 0xDA) {
                pos = scanNextMarker(raf, pos, len);
                if (pos < 0) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private static int[] readJpegSize(RandomAccessFile raf) {
        try {
            long len = raf.length();
            long pos = 2;
            raf.seek(pos);
            while (pos + 9 < len) {
                int b0 = raf.read();
                int b1 = raf.read();
                if (b0 < 0 || b1 < 0) {
                    break;
                }
                if (b0 != 0xFF) {
                    pos++;
                    raf.seek(pos);
                    continue;
                }
                int marker = b1;
                if (marker == 0xD9 || marker == 0xDA) {
                    break;
                }
                raf.seek(pos + 2);
                int hi = raf.read();
                int lo = raf.read();
                int segLen = ((hi & 0xFF) << 8) | (lo & 0xFF);
                if (segLen < 2) {
                    break;
                }
                if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    raf.seek(pos + 5);
                    int h = raf.read() << 8 | raf.read();
                    int w = raf.read() << 8 | raf.read();
                    return new int[]{w, h};
                }
                pos += 2 + segLen;
                raf.seek(pos);
            }
        } catch (Throwable ignored) {
        }
        return new int[]{0, 0};
    }

    private static String extractXmp(byte[] head) {
        int idx = indexOf(head, "http://ns.adobe.com/xap/1.0/\u0000".getBytes());
        if (idx < 0) {
            return "";
        }
        int start = idx + 29;
        int end = indexOfFrom(head, "</x:xmpmeta>".getBytes(), start);
        if (end < 0) {
            end = Math.min(head.length, start + 20000);
        } else {
            end += "</x:xmpmeta>".length();
        }
        try {
            return new String(head, start, Math.max(0, end - start), "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    /** 在 XMP 里找 Semantic="MotionPhoto" 那一项的 Item:Length */
    private static long findMotionPhotoItemLength(String xmp) {
        if (xmp == null || xmp.length() == 0) {
            return -1;
        }
        String s = xmp.replace("\r", " ");
        int idx = s.indexOf("Semantic=\"MotionPhoto\"");
        if (idx < 0) {
            return -1;
        }
        int from = Math.max(0, idx - 400);
        int to = Math.min(s.length(), idx + 400);
        return findLong(s.substring(from, to), "Item:Length=\"");
    }

    /** 用 EXIF 里的厂商字符串判断品牌（最准确） */
    // ---------------------------------------------------------------- EXIF 品牌

    /** 解析 APP1 里的 EXIF IFD0，读 Make/Model（比全文件扫字符串可靠） */
    private static String detectBrandFromExif(byte[] head) {
        try {
            int app1 = indexOf(head, new byte[]{(byte) 0xFF, (byte) 0xE1, 0x00, 0x00});
            int exifAt = indexOf(head, "Exif\u0000\u0000".getBytes());
            if (exifAt < 0) {
                return null;
            }
            int tiff = exifAt + 6;
            if (tiff + 8 > head.length) {
                return null;
            }
            boolean little = head[tiff] == 'I' && head[tiff + 1] == 'I';
            int ifd = readInt(head, tiff + 4, little);
            int at = tiff + ifd;
            if (at < 0 || at + 2 > head.length) {
                return null;
            }
            int count = readShort(head, at, little);
            at += 2;
            String make = null;
            String model = null;
            for (int i = 0; i < count && at + 12 <= head.length; i++) {
                int tag = readShort(head, at, little);
                int type = readShort(head, at + 2, little);
                int num = readInt(head, at + 4, little);
                int valOff = readInt(head, at + 8, little);
                if ((tag == 0x010F || tag == 0x0110) && type == 2 && num > 0) {
                    int strAt = (num <= 4) ? (at + 8) : (tiff + valOff);
                    String s = readAscii(head, strAt, Math.min(num, 64));
                    if (tag == 0x010F) {
                        make = s;
                    } else {
                        model = s;
                    }
                }
                at += 12;
            }
            String all = ((make == null ? "" : make) + " " + (model == null ? "" : model))
                    .toLowerCase(Locale.US).trim();
            if (all.length() == 0) {
                return null;
            }
            if (all.contains("xiaomi") || all.contains("redmi") || all.contains("poco")) {
                return "小米 / Redmi / POCO";
            }
            if (all.contains("oneplus")) {
                return "一加（ColorOS）";
            }
            if (all.contains("realme")) {
                return "realme（ColorOS）";
            }
            if (all.contains("oppo") || all.contains("oplus")) {
                return "OPPO（ColorOS）";
            }
            if (all.contains("iqoo")) {
                return "iQOO（OriginOS）";
            }
            if (all.contains("vivo")) {
                return "vivo（OriginOS）";
            }
            if (all.contains("samsung")) {
                return "三星 Galaxy";
            }
            if (all.contains("honor")) {
                return "荣耀（MagicOS）";
            }
            if (all.contains("huawei")) {
                return "华为（EMUI）";
            }
            if (all.contains("google")) {
                return "谷歌 Pixel";
            }
            if (all.contains("sony")) {
                return "索尼 Xperia";
            }
            if (all.contains("meizu")) {
                return "魅族（Flyme）";
            }
            if (all.contains("apple") || all.contains("iphone")) {
                return "iPhone";
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int readShort(byte[] b, int at, boolean little) {
        if (little) {
            return (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8);
        }
        return ((b[at] & 0xFF) << 8) | (b[at + 1] & 0xFF);
    }

    private static int readInt(byte[] b, int at, boolean little) {
        if (little) {
            return (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8)
                    | ((b[at + 2] & 0xFF) << 16) | ((b[at + 3] & 0xFF) << 24);
        }
        return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16)
                | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
    }

    private static String readAscii(byte[] b, int at, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < max && at + i < b.length; i++) {
            int ch = b[at + i] & 0xFF;
            if (ch == 0) {
                break;
            }
            if (ch >= 0x20 && ch < 0x7F) {
                sb.append((char) ch);
            }
        }
        return sb.toString().trim();
    }

    private static String detectBrandFromHead(byte[] head) {
        String ascii = toAscii(head, 0, Math.min(head.length, 300000));
        String low = ascii.toLowerCase(Locale.US);
        if (low.contains("iphone") || low.contains("apple")) {
            return "iPhone";
        }
        if (low.contains("xiaomi") || low.contains("redmi") || low.contains("poco")) {
            return "小米 / Redmi / POCO";
        }
        if (low.contains("oneplus")) {
            return "一加（ColorOS）";
        }
        if (low.contains("realme")) {
            return "realme（ColorOS）";
        }
        if (low.contains("oppo") || low.contains("oplus")) {
            return "OPPO（ColorOS）";
        }
        if (low.contains("iqoo")) {
            return "iQOO（OriginOS）";
        }
        if (low.contains("vivo")) {
            return "vivo（OriginOS）";
        }
        if (low.contains("samsung")) {
            return "三星 Galaxy";
        }
        if (low.contains("honor")) {
            return "荣耀（MagicOS）";
        }
        if (low.contains("huawei")) {
            return "华为（EMUI）";
        }
        if (low.contains("google")) {
            return "谷歌 Pixel";
        }
        if (low.contains("sony")) {
            return "索尼 Xperia";
        }
        if (low.contains("meizu")) {
            return "魅族（Flyme）";
        }
        return null;
    }

    private static String toAscii(byte[] data, int from, int to) {
        StringBuilder sb = new StringBuilder(Math.max(16, to - from));
        for (int i = from; i < to; i++) {
            int ch = data[i] & 0xFF;
            sb.append(ch >= 0x20 && ch < 0x7F ? (char) ch : ' ');
        }
        return sb.toString();
    }

    private static String detectBrandFromXmp(String xmp, byte[] head) {
        if (xmp.contains("OpCamera:MotionPhotoOwner")) {
            return "OPPO（ColorOS）";
        }
        if (xmp.contains("VCamera:VMotionPhotoVersion")) {
            return "vivo（OriginOS）";
        }
        if (indexOf(head, "SEFH".getBytes()) >= 0) {
            return "三星（Galaxy JPEG）";
        }
        if (xmp.contains("MicroVideo")) {
            return "MicroVideo 容器";
        }
        if (xmp.contains("GCamera:MotionPhoto")) {
            return "Google 标准";
        }
        return null;
    }

    /** 荣耀/华为：尾部 60 字节里的 LIVE_<视频大小+20> */
    private static long findHuaweiLive(RandomAccessFile raf) {
        try {
            long len = raf.length();
            if (len < 60) {
                return -1;
            }
            byte[] tail = new byte[60];
            raf.seek(len - 60);
            raf.readFully(tail);
            String s = new String(tail, "US-ASCII");
            int idx = s.indexOf("LIVE_");
            if (idx < 0) {
                return -1;
            }
            StringBuilder digits = new StringBuilder();
            for (int i = idx + 5; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= '0' && c <= '9') {
                    digits.append(c);
                } else if (digits.length() > 0) {
                    break;
                }
            }
            if (digits.length() == 0) {
                return -1;
            }
            return Long.parseLong(digits.toString()) + 20;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static boolean looksLikeFtyp(RandomAccessFile raf, long offset) throws IOException {
        if (offset < 0 || offset + 8 > raf.length()) {
            return false;
        }
        try {
            byte[] b = new byte[8];
            raf.seek(offset);
            raf.readFully(b);
            return b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p';
        } catch (Throwable t) {
            return false;
        }
    }

    /** 主图之后扫描 ftyp（要求前 4 字节为合理的 box 长度） */
    private static long scanForFtyp(RandomAccessFile raf, long from) {
        try {
            long len = raf.length();
            byte[] buf = new byte[256 * 1024];
            long pos = Math.max(from, 2);
            while (pos + 12 < len) {
                raf.seek(pos);
                int read = raf.read(buf);
                if (read < 12) {
                    return -1;
                }
                for (int i = 4; i < read - 8; i++) {
                    if (buf[i] == 'f' && buf[i + 1] == 't' && buf[i + 2] == 'y' && buf[i + 3] == 'p') {
                        if ((buf[i - 4] & 0xFF) == 0) {
                            return pos + i - 4;
                        }
                    }
                }
                pos += Math.max(1, read - 8);
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** 把视频尾部对齐到最后一个完整 box（去掉 OLive / SEF / uuid 等尾标；支持 64 位 largesize） */
    static long trimToLastBox(RandomAccessFile raf, long start, long length) {
        try {
            long end = start + length;
            long pos = start;
            long lastGood = start;
            long lastBefore = start;
            String lastType = "";
            byte[] b = new byte[16];
            while (pos + 8 <= end) {
                raf.seek(pos);
                raf.readFully(b, 0, 8);
                long size = ((long) (b[0] & 0xFF) << 24) | ((long) (b[1] & 0xFF) << 16)
                        | ((long) (b[2] & 0xFF) << 8) | (b[3] & 0xFF);
                boolean typeOk = true;
                for (int i = 4; i < 8; i++) {
                    int ch = b[i] & 0xFF;
                    if (ch < 0x20 || ch > 0x7E) {
                        typeOk = false;
                        break;
                    }
                }
                if (!typeOk) {
                    break;
                }
                String type = new String(b, 4, 4, "US-ASCII");
                int hdr = 8;
                if (size == 1) {
                    raf.readFully(b, 0, 8);
                    size = 0;
                    for (int i = 0; i < 8; i++) {
                        size = (size << 8) | (b[i] & 0xFF);
                    }
                    hdr = 16;
                } else if (size == 0) {
                    size = end - pos;
                }
                if (size < hdr || pos + size > end) {
                    break;
                }
                lastBefore = pos;
                pos += size;
                lastGood = pos;
                lastType = type;
            }
            long trimmed = lastGood - start;
            if (trimmed < 1024) {
                return -1;
            }
            // 结尾若是厂商私有盒（vivo 的 uuid 等），一并裁掉
            if (("uuid".equals(lastType) || "sefd".equals(lastType)) && lastBefore - start > 4096) {
                trimmed = lastBefore - start;
            }
            return trimmed;
        } catch (Throwable t) {
            return -1;
        }
    }

    // ---------------------------------------------------------------- HEIC / ISOBMFF

    private static Result analyzeIsobmff(RandomAccessFile raf, Result r) throws IOException {
        long len = raf.length();
        long pos = 0;
        byte[] b = new byte[16];
        long mpvdOffset = -1;
        long mpvdLength = 0;
        String brand = "";
        while (pos + 8 <= len) {
            raf.seek(pos);
            int read = raf.read(b, 0, 8);
            if (read < 8) {
                break;
            }
            long size = ((long) (b[0] & 0xFF) << 24) | ((long) (b[1] & 0xFF) << 16)
                    | ((long) (b[2] & 0xFF) << 8) | (b[3] & 0xFF);
            String type = new String(b, 4, 4, "US-ASCII");
            int hdr = 8;
            if (size == 1) {
                raf.readFully(b, 0, 8);
                size = 0;
                for (int i = 0; i < 8; i++) {
                    size = (size << 8) | (b[i] & 0xFF);
                }
                hdr = 16;
            } else if (size == 0) {
                size = len - pos;
            }
            if (size < hdr || pos + size > len) {
                break;
            }
            if (pos == 0 && "ftyp".equals(type)) {
                raf.seek(pos + 8);
                byte[] br = new byte[4];
                raf.read(br);
                brand = new String(br, "US-ASCII").trim();
            }
            if ("mpvd".equals(type)) {
                mpvdOffset = pos + hdr;
                mpvdLength = size - hdr;
            }
            pos += size;
        }
        r.brand = brand.length() > 0 ? ("HEIC(" + brand + ")") : "HEIC";
        r.kind = KIND_HEIC;
        r.imageLength = len;
        if (mpvdOffset > 0) {
            r.videoOffset = mpvdOffset;
            r.videoLength = mpvdLength;
            r.note = "HEIC 主图 + mpvd 内嵌视频";
        } else {
            r.videoOffset = -1;
            r.videoLength = 0;
            r.note = "HEIC 里没有内嵌视频（iOS 实况是图片 + 单独的 MOV）";
        }
        return r;
    }

    // ---------------------------------------------------------------- 写出

    /** 把主图（JPEG）原样拷出 */
    static void copyImage(String path, Result r, OutputStream out) throws IOException {
        copyRange(path, 0, r.imageLength, out);
    }

    /** 把视频原样拷出 */
    static void copyVideo(String path, Result r, OutputStream out) throws IOException {
        copyRange(path, r.videoOffset, r.videoLength, out);
    }

    static void copyRange(String path, long offset, long length, OutputStream out) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(new File(path), "r");
        try {
            raf.seek(offset);
            byte[] buf = new byte[256 * 1024];
            long remain = length;
            while (remain > 0) {
                int want = (int) Math.min(buf.length, remain);
                int read = raf.read(buf, 0, want);
                if (read < 0) {
                    break;
                }
                out.write(buf, 0, read);
                remain -= read;
            }
            out.flush();
        } finally {
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ---------------------------------------------------------------- 小工具

    static long findLong(String s, String key) {
        int i = s.indexOf(key);
        if (i < 0) {
            return -1;
        }
        StringBuilder digits = new StringBuilder();
        for (int j = i + key.length(); j < s.length(); j++) {
            char c = s.charAt(j);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else if (digits.length() > 0) {
                break;
            }
        }
        if (digits.length() == 0) {
            return -1;
        }
        try {
            return Long.parseLong(digits.toString());
        } catch (Throwable t) {
            return -1;
        }
    }

    static int indexOf(byte[] data, byte[] needle) {
        return indexOfFrom(data, needle, 0);
    }

    static int indexOfFrom(byte[] data, byte[] needle, int from) {
        if (data == null || needle == null || needle.length == 0) {
            return -1;
        }
        outer:
        for (int i = Math.max(0, from); i <= data.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    static String humanBytes(long n) {
        if (n < 1024) {
            return n + " B";
        }
        double kb = n / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.0f KB", kb);
        }
        return String.format(Locale.US, "%.1f MB", kb / 1024.0);
    }
}