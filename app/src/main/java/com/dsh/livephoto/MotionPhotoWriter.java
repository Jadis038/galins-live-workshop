package com.dsh.livephoto;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.Locale;

/**
 * 生成单文件“实况照片 / 动态照片”（Motion Photo）：
 * JPEG（EXIF + XMP + MPF） + 末尾追加 MP4 原始字节。
 *
 * 关键点（参考 OPPO ColorOS 相册的识别要求）：
 *  1. EXIF 的 UserComment 必须为 "Oplus_8388608"（OPPO 相册的识别标记）
 *  2. XMP 需要 OpCamera 命名空间（MotionPhotoOwner=oplus、OLivePhotoVersion=2、VideoLength ...）
 *  3. 需要一段 MPF（Multi-Picture Format, APP2）段，NumberOfImages=1
 *  4. 元数据之外再追加 MP4；开头的 JPEG 必须是完整可解码的图像
 */
final class MotionPhotoWriter {

    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final byte[] XMP_NS_HEADER = "http://ns.adobe.com/xap/1.0/\u0000".getBytes(ASCII);
    private static final int XMP_PADDING = 0;

    /** 适配 OPPO（ColorOS 系）：与 OPPO 原厂样本逐字节一致（不含 MicroVideo，加了反而不被识别） */
    static final int MODE_OPPO = 0;
    /** 适配 vivo：VCamera 字段 + vivo 私有 uuid 盒尾标 */
    static final int MODE_VIVO = 1;
    /** 适配 小米（MIUI/HyperOS）：纯 Google 风格 + Container 三项约定，MP4 直接跟在 JPEG 后面 */
    static final int MODE_XIAOMI = 2;
    /** 适配 三星 Galaxy：Google 风格 XMP + 92 字节 SEF 尾块（SEFH…SEFT） */
    static final int MODE_SAMSUNG = 3;
    /**
     * 适配 荣耀 / 华为（MagicOS / EMUI）：不用 XMP，改用 60 字节 LIVE_ 二进制尾标。
     * 布局 = [JPEG] + [MP4] + [60B 尾标]；尾标 +0..+5 "v6_f{n}" 封面帧号、
     * +20..+27 "{封面ms}:{总时长ms}"、+40..+59 "LIVE_{MP4大小+20}"。
     */
    static final int MODE_HONOR = 4;
    /**
     * 适配 谷歌 Pixel / 索尼 Xperia / 魅族 / 努比亚·红魔：Google Motion Photo 1.0 标准。
     * 索尼官方文档明确「Motion Photos 遵循 Motion Photo format 1.0」。
     */
    static final int MODE_GOOGLE = 5;

    /** OPPO 相册识别实况照片所需的 EXIF UserComment 标记 */
    private static final String OPPO_USER_COMMENT = "Oplus_8388608";
    private static final String SOFTWARE_NAME = "GalinaLivePhoto";

    /**
     * OPPO 原生实况照片的 190 字节 "OLive 私有尾标"（追加在 MP4 之后）。
     * 原厂文件里：Container 视频 Item:Length = MP4 + 该尾标长度，而 OpCamera:VideoLength 只算 MP4。
     */
    private static final byte[] OLIVE_TRAILER = hexToBytes(
            "007b226d6f64656c223a22504d58313130222c22737654797065223a312c22766572223a31373032343036327d"
            + "005b7b226c656e677468223a34352c226e616d65223a2267616c6c6572792e61727469666163742e696e666f22"
            + "2c226f6666736574223a34352c2276657273696f6e223a317d2c7b226c656e677468223a312c226e616d65223a"
            + "22707269766174652e656d7074797370616365222c226f6666736574223a34362c2276657273696f6e223a317d"
            + "5d0077746d6b90000000");

    private static byte[] hexToBytes(String s) {
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /**
     * vivo 原生实况照片在 MP4 之后追加的 "uuid" 盒（460 字节，vivoMediaExtInfo + cameralbum! 标记）。
     * 取自 vivo S60 原厂样本，vivo 相册靠它确认"这是运动照片"。
     */
    private static final byte[] VIVO_UUID_TRAILER = hexToBytes(
            "000001cc757569647669766f4d65646961457874496e666f7669766f7b22636f6d2e616e64726f69642e"
            + "63616d6572612e636f6d70656e736174696f6e223a225b5d222c22636f6d2e616e64726f69642e63616d"
            + "6572612e74616b656e6d6f64656c223a227669766f20533630222c22636f6d2e616e64726f69642e63"
            + "616d6572612e63616d657261666163696e67223a2230222c22636f6d2e616e64726f69642e63616d65"
            + "72612e696d61676554696d65223a32362c22636f6d2e616e64726f69642e63616d6572612e6c697665"
            + "50686f746f2e66697273744672616d65223a33343932383537393737312c22636f6d2e616e64726f"
            + "69642e63616d6572612e6d6f64756c656964223a226c6976655f646f75626c655f766973696f6e22"
            + "2c2276657273696f6e223a323230322c22636f6d2e616e64726f69642e63616d6572612e6c69766570"
            + "686f746f223a226d6f74696f6e70686f746f3030303130303030303030303030303030222c22636f"
            + "6d2e616e64726f69642e63616d6572612e66616365496e666f223a7b7d7d0000017263616d6572616c"
            + "62756d210000002f6d6f74696f6e70686f746f3030303130303030303030303030303030ffffffff1b"
            + "2a39485766758493a2b3");

    /** 三星 SEF 尾块（92 字节，原厂样本原样复刻：SEFH 头 + SEFT 结尾） */
    private static final byte[] SEF_TRAILER = hexToBytes(
            "534546486b000000060000000000010a3c2e2500230000000000c10c192e25001b0000000000d20c"
            + "fe2d2500170000000000610ce72d2500210000000000330ac62d2500e2700a000000300ae4bc1a00"
            + "e4bc1a005400000053454654");

    /**
     * 荣耀/华为的 60 字节 LIVE_ 尾标（动态生成，依赖视频大小与封面时间）。
     *
     * @param videoLength MP4 字节数
     * @param coverMs     封面在视频中的时间（毫秒）
     * @param durationMs  视频总时长（毫秒）
     */
    static byte[] buildHonorTail(long videoLength, long coverMs, long durationMs) {
        byte[] tail = new byte[60];
        for (int i = 0; i < tail.length; i++) {
            tail[i] = 0x20;   // 空格填充
        }
        // 封面帧号（按 30fps 估算）
        int coverFrame = (int) Math.max(0, Math.min(9999, coverMs * 30 / 1000));
        byte[] vf = ("v6_f" + coverFrame).getBytes(ASCII);
        System.arraycopy(vf, 0, tail, 0, Math.min(vf.length, 6));
        // 封面帧 : 总帧数（8 字节上限，用帧号避免数字溢出）
        int totalFrames = (int) Math.max(1, Math.min(99999, durationMs * 30 / 1000));
        byte[] pq = (coverFrame + ":" + totalFrames).getBytes(ASCII);
        System.arraycopy(pq, 0, tail, 20, Math.min(pq.length, 8));
        // LIVE_{MP4大小+20}
        byte[] live = ("LIVE_" + (videoLength + 20)).getBytes(ASCII);
        System.arraycopy(live, 0, tail, 40, Math.min(live.length, 14));
        return tail;
    }

    /** 需要追加在视频末尾的厂商尾标（没有则返回 null）。 */
    static byte[] extraTrailerFor(int mode) {
        if (mode == MODE_HONOR) {
            return null;   // 动态尾标由 buildHonorTail 生成
        }
        if (mode == MODE_VIVO) {
            return VIVO_UUID_TRAILER;
        }
        if (mode == MODE_SAMSUNG) {
            return SEF_TRAILER;
        }
        if (mode == MODE_XIAOMI || mode == MODE_GOOGLE) {
            return null;
        }
        return OLIVE_TRAILER;
    }

    /** MPF APP2 段长度固定为 74 字节。 */
    private static final int MPF_SEGMENT_LENGTH = buildMpfSegment(0).length;

    private MotionPhotoWriter() {
    }

    // ---------------------------------------------------------------- 容器判断

    /** 是否为可直接内嵌的 MP4（ISO-BMFF）容器。QuickTime .mov 需要转封装。 */
    static boolean isPlainMp4(Context ctx, Uri uri) {
        InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) {
                return false;
            }
            byte[] head = new byte[12];
            int n = 0;
            while (n < head.length) {
                int r = in.read(head, n, head.length - n);
                if (r < 0) {
                    break;
                }
                n += r;
            }
            if (n < 12) {
                return false;
            }
            if (head[4] != 'f' || head[5] != 't' || head[6] != 'y' || head[7] != 'p') {
                return false;
            }
            String brand = new String(head, 8, 4, ASCII).trim().toLowerCase(Locale.US);
            return !brand.startsWith("qt");
        } catch (Throwable t) {
            return false;
        } finally {
            BitmapUtil.closeQuietly(in);
        }
    }

    /** 读取原始文件长度（尽量不整文件读取）。 */
    static long lengthOf(Context ctx, Uri uri) {
        ParcelFileDescriptor pfd = null;
        try {
            pfd = ctx.getContentResolver().openFileDescriptor(uri, "r");
            if (pfd != null) {
                long s = pfd.getStatSize();
                if (s > 0) {
                    return s;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (Throwable ignored) {
                }
            }
        }
        InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) {
                return -1;
            }
            byte[] buf = new byte[256 * 1024];
            long total = 0;
            int r;
            while ((r = in.read(buf)) > 0) {
                total += r;
            }
            return total;
        } catch (Throwable t) {
            return -1;
        } finally {
            BitmapUtil.closeQuietly(in);
        }
    }

    // ---------------------------------------------------------------- 转封装

    static File remuxToMp4(Context ctx, Uri uri, long startUs, long maxDurationUs, int rotation,
                           File cacheDir) throws IOException {
        if (startUs < 0) {
            startUs = 0;
        }
        MediaExtractor extractor = null;
        MediaMuxer muxer = null;
        ParcelFileDescriptor pfd = null;
        File outFile = new File(cacheDir, "remux_" + System.currentTimeMillis() + ".mp4");
        boolean success = false;
        try {
            pfd = ctx.getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) {
                throw new IOException("无法打开视频文件");
            }
            extractor = new MediaExtractor();
            extractor.setDataSource(pfd.getFileDescriptor());

            int videoTrack = -1;
            int audioTrack = -1;
            MediaFormat videoFormat = null;
            MediaFormat audioFormat = null;
            int count = extractor.getTrackCount();
            for (int i = 0; i < count; i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.containsKey(MediaFormat.KEY_MIME) ? f.getString(MediaFormat.KEY_MIME) : null;
                if (mime == null) {
                    continue;
                }
                if (mime.startsWith("video/") && videoTrack < 0) {
                    videoTrack = i;
                    videoFormat = f;
                } else if (mime.startsWith("audio/") && audioTrack < 0) {
                    audioTrack = i;
                    audioFormat = f;
                }
            }
            if (videoTrack < 0 || videoFormat == null) {
                throw new IOException("视频里没有视频轨");
            }

            muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outVideo;
            try {
                outVideo = muxer.addTrack(videoFormat);
            } catch (Throwable t) {
                throw new IOException("无法写入该视频编码流：" + t);
            }
            int outAudio = -1;
            if (audioFormat != null) {
                try {
                    outAudio = muxer.addTrack(fixAudioFormat(audioFormat));
                } catch (Throwable t) {
                    outAudio = -1;
                }
            }
            setOrientationHint(muxer, rotation);

            extractor.selectTrack(videoTrack);
            if (outAudio >= 0) {
                extractor.selectTrack(audioTrack);
            }
            if (startUs > 0) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            }

            int bufferSize = 8 * 1024 * 1024;
            try {
                if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    int m = videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE);
                    if (m > bufferSize) {
                        bufferSize = m;
                    }
                }
            } catch (Throwable ignored) {
            }
            ByteBuffer buffer = ByteBuffer.allocateDirect(bufferSize);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

            muxer.start();
            long baseUs = -1L;
            boolean wroteAny = false;
            while (true) {
                int size = extractor.readSampleData(buffer, 0);
                if (size < 0) {
                    break;
                }
                long sampleTimeUs = extractor.getSampleTime();
                int trackIndex = extractor.getSampleTrackIndex();
                if (trackIndex == videoTrack) {
                    if (baseUs < 0) {
                        baseUs = sampleTimeUs;
                    }
                } else if (trackIndex == audioTrack && outAudio >= 0) {
                    if (baseUs < 0) {
                        extractor.advance();
                        continue;
                    }
                } else {
                    extractor.advance();
                    continue;
                }
                if (sampleTimeUs < baseUs) {
                    extractor.advance();
                    continue;
                }
                long relative = sampleTimeUs - baseUs;
                if (maxDurationUs > 0 && relative > maxDurationUs) {
                    break;
                }
                int flags = (extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = relative;
                info.flags = flags;
                if (trackIndex == videoTrack) {
                    muxer.writeSampleData(outVideo, buffer, info);
                } else {
                    muxer.writeSampleData(outAudio, buffer, info);
                }
                wroteAny = true;
                extractor.advance();
            }
            if (!wroteAny) {
                throw new IOException("没有读到任何视频数据");
            }
            success = true;
        } finally {
            if (muxer != null) {
                try {
                    muxer.stop();
                } catch (Throwable ignored) {
                }
                try {
                    muxer.release();
                } catch (Throwable ignored) {
                }
            }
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
            if (!success) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
        }
        if (outFile.length() <= 0) {
            //noinspection ResultOfMethodCallIgnored
            outFile.delete();
            throw new IOException("转封装后的视频为空");
        }
        return outFile;
    }

    /**
     * 修正音频 MediaFormat 后再交给 MediaMuxer。
     * 部分厂商视频（如 OPPO 的 HEVC 4K）MediaExtractor 会报告 sample-rate=1、channel-count=3，
     * 直接丢给 MediaMuxer 会导致音轨时间刻度变成 1Hz（声音被拉长成 1 秒一帧 → 无声/错乱）。
     */
    static android.media.MediaFormat fixAudioFormat(android.media.MediaFormat src) {
        try {
            int rate = src.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)
                    ? src.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE) : 0;
            int ch = src.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                    ? src.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT) : 0;
            java.nio.ByteBuffer csd = null;
            if (src.containsKey("csd-0")) {
                csd = src.getByteBuffer("csd-0");
            }
            int[] asc = parseAacConfig(csd);
            if (asc != null) {
                if (rate <= 1000 || rate > 384000) {
                    rate = asc[0];
                }
                if (ch <= 0 || ch > 8) {
                    ch = asc[1];
                }
            }
            if (rate <= 1000 || rate > 384000) {
                rate = 48000;
            }
            if (ch <= 0 || ch > 8) {
                ch = 2;
            }
            android.media.MediaFormat out = android.media.MediaFormat.createAudioFormat(
                    "audio/mp4a-latm", rate, ch);
            if (csd != null) {
                java.nio.ByteBuffer copy = csd.duplicate();
                copy.position(0);
                out.setByteBuffer("csd-0", copy);
            }
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    /** 解析 AAC AudioSpecificConfig（csd-0），返回 {采样率, 声道数} */
    static int[] parseAacConfig(java.nio.ByteBuffer csd) {
        if (csd == null || csd.remaining() < 2) {
            return null;
        }
        try {
            java.nio.ByteBuffer b = csd.duplicate();
            b.position(0);
            int b0 = b.get() & 0xFF;
            int b1 = b.get() & 0xFF;
            int freqIndex = ((b0 & 0x07) << 1) | ((b1 & 0x80) >> 7);
            int channels = (b1 >> 3) & 0x0F;
            int[] rates = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050,
                    16000, 12000, 11025, 8000, 7350};
            if (freqIndex < 0 || freqIndex >= rates.length) {
                return null;
            }
            return new int[]{rates[freqIndex], channels == 0 ? 2 : channels};
        } catch (Throwable t) {
            return null;
        }
    }


    private static void setOrientationHint(MediaMuxer muxer, int rotation) {
        int r = ((rotation % 360) + 360) % 360;
        if (r == 0) {
            return;
        }
        try {
            java.lang.reflect.Method m = MediaMuxer.class.getMethod("setOrientationHint", int.class);
            m.invoke(muxer, r);
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- EXIF

    /**
     * 生成 EXIF APP1。
     * rich=false 时只写 UserComment（OPPO 相册实测只认这种“最小 EXIF”）；
     * rich=true 时写完整相机信息（Make/Model/时间/尺寸），给 Google / 小米 这类规范解析器。
     */
    private static byte[] buildExifSegment(int width, int height, String make, String model,
                                          String dateTime, String software, int flavor) {
        return ExifBuilder.buildApp1(width, height, make, model, dateTime, software,
                OPPO_USER_COMMENT, offsetTimeString(), flavor);
    }

    /** 形如 +08:00 */
    private static String offsetTimeString() {
        try {
            java.util.TimeZone tz = java.util.TimeZone.getDefault();
            int offMin = tz.getOffset(System.currentTimeMillis()) / 60000;
            int sign = offMin < 0 ? -1 : 1;
            int abs = Math.abs(offMin);
            return String.format(Locale.US, "%s%02d:%02d", sign < 0 ? "-" : "+", abs / 60, abs % 60);
        } catch (Throwable t) {
            return "+08:00";
        }
    }

    private static String nowExifDateTime() {
        return new java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
                .format(new java.util.Date());
    }

    private static void putShortLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
    }

    private static void putIntLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
        b[off + 2] = (byte) ((v >> 16) & 0xFF);
        b[off + 3] = (byte) ((v >> 24) & 0xFF);
    }

    // ---------------------------------------------------------------- MPF

    /** Multi-Picture Format (APP2)：NumberOfImages=1，Primary 为 Baseline MP。 */
    private static byte[] buildMpfSegment(long imageSize) {
        ByteArrayOutputStream body = new ByteArrayOutputStream(80);
        // "MPF\0"
        body.write('M');
        body.write('P');
        body.write('F');
        body.write(0);
        // TIFF header, big-endian, IFD at offset 8
        body.write(0x4D);
        body.write(0x4D);
        body.write(0x00);
        body.write(0x2A);
        writeIntBE(body, 8);
        // IFD: 3 entries
        writeShortBE(body, 3);
        // 0xB000 MPFVersion, UNDEFINED, count 4, "0100"
        writeShortBE(body, 0xB000);
        writeShortBE(body, 7);
        writeIntBE(body, 4);
        body.write('0');
        body.write('1');
        body.write('0');
        body.write('0');
        // 0xB001 NumberOfImages, LONG, count 1, value 1
        writeShortBE(body, 0xB001);
        writeShortBE(body, 4);
        writeIntBE(body, 1);
        writeIntBE(body, 1);
        // 0xB002 MPEntry, UNDEFINED, count 16, offset = 8 + 2 + 3*12 + 4 = 50
        int mpEntryOffset = 8 + 2 + 3 * 12 + 4;
        writeShortBE(body, 0xB002);
        writeShortBE(body, 7);
        writeIntBE(body, 16);
        writeIntBE(body, mpEntryOffset);
        // next IFD
        writeIntBE(body, 0);
        // MPEntry: attribute (Baseline MP Primary), size, offset, 2 dependents
        writeIntBE(body, 0x00030000);
        writeIntBE(body, (int) imageSize);
        writeIntBE(body, 0);
        writeShortBE(body, 0);
        writeShortBE(body, 0);

        byte[] payload = body.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xE2);
        int segLen = payload.length + 2;
        out.write((segLen >> 8) & 0xFF);
        out.write(segLen & 0xFF);
        out.write(payload, 0, payload.length);
        return out.toByteArray();
    }

    private static void writeShortBE(ByteArrayOutputStream os, int v) {
        os.write((v >> 8) & 0xFF);
        os.write(v & 0xFF);
    }

    private static void writeIntBE(ByteArrayOutputStream os, int v) {
        os.write((v >> 24) & 0xFF);
        os.write((v >> 16) & 0xFF);
        os.write((v >> 8) & 0xFF);
        os.write(v & 0xFF);
    }

    // ---------------------------------------------------------------- JPEG 合成

    /**
     * 把封面 JPEG 包装成实况照片的静态部分（EXIF + XMP + MPF）。
     *
     * @param jpeg        位图压缩得到的 JPEG
     * @param videoLength 随后追加的 MP4 字节数
     * @param tsUs        封面在视频中的时间戳（微秒）
     * @param mode        MODE_UNIVERSAL（全兼容）或 MODE_GOOGLE（Google / 小米标准）
     * @param make        设备厂商（写入 EXIF Make）
     * @param model       设备机型（写入 EXIF Model）
     */
    static byte[] buildLivePhotoJpeg(byte[] jpeg, long videoLength, long tsUs, int mode,
                                     String make, String model) throws IOException {
        if (jpeg == null || jpeg.length < 4 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) {
            throw new IOException("封面不是有效的 JPEG");
        }

        // 1) 去掉已有的 APP1(EXIF/XMP) 与 APP2(MPF)，避免重复
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        head.write(0xFF);
        head.write(0xD8);
        int p = 2;
        while (p + 4 <= jpeg.length) {
            int marker = ((jpeg[p] & 0xFF) << 8) | (jpeg[p + 1] & 0xFF);
            if (marker < 0xFFE0 || marker > 0xFFEF) {
                break;
            }
            int segLen = ((jpeg[p + 2] & 0xFF) << 8) | (jpeg[p + 3] & 0xFF);
            if (segLen < 2 || p + 2 + segLen > jpeg.length) {
                break;
            }
            if (marker != 0xFFE1 && marker != 0xFFE2) {
                head.write(jpeg, p, 2 + segLen);
            }
            p += 2 + segLen;
        }
        byte[] cleanHead = head.toByteArray();
        int cleanLength = cleanHead.length + (jpeg.length - p);

        // 2) EXIF：两种模式都用大端 MM 结构（与原厂一致）
        int[] dims = readJpegSize(jpeg);
        boolean isVivo = mode == MODE_VIVO;
        boolean isHonor = mode == MODE_HONOR;
        String userComment = (isVivo || isHonor || mode == MODE_XIAOMI
                || mode == MODE_SAMSUNG || mode == MODE_GOOGLE) ? null : OPPO_USER_COMMENT;
        byte[] exif = ExifBuilder.buildApp1(dims[0], dims[1], make, model,
                nowExifDateTime(), SOFTWARE_NAME, userComment, offsetTimeString(),
                isVivo || isHonor || mode == MODE_XIAOMI || mode == MODE_SAMSUNG || mode == MODE_GOOGLE
                        ? ExifBuilder.FLAVOR_VIVO : ExifBuilder.FLAVOR_NATIVE);
        int exifLength = exif.length;
        // vivo 原厂没有 MPF 段
        int mpfLength = (isVivo || isHonor) ? 0 : MPF_SEGMENT_LENGTH;   // vivo/荣耀都没有 MPF

        // 视频项总长 = MP4 + 厂商尾标（OPPO 原生这里的 Length 含 190 字节尾标）
        byte[] trailer = extraTrailerFor(mode);
        long itemLength = videoLength + (trailer == null ? 0 : trailer.length);

        // 3) XMP：荣耀/华为不用 XMP，跳过；其余模式迭代稳定长度字段
        long guess = 0L;
        byte[] xmp = null;
        int xmpSegLength = 0;
        if (!isHonor) {
            for (int i = 0; i < 24; i++) {
                xmp = buildXmpPacket(guess, videoLength, itemLength, tsUs, mode);
                xmpSegLength = 2 + 2 + XMP_NS_HEADER.length + xmp.length;
                long now = cleanLength + exifLength + xmpSegLength + mpfLength;
                if (now == guess) {
                    break;
                }
                guess = now;
            }
            if (xmp == null) {
                throw new IOException("XMP 生成失败");
            }
            xmpSegLength = 2 + 2 + XMP_NS_HEADER.length + xmp.length;
        }
        long totalJpegLength = cleanLength + exifLength + xmpSegLength + mpfLength;


        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(Integer.MAX_VALUE,
                totalJpegLength + 1024));
        // 与原厂一致：EXIF / XMP 紧跟在 SOI 之后（APP0/JFIF 反而在后面）
        out.write(0xFF);
        out.write(0xD8);
        out.write(exif, 0, exif.length);
        // XMP APP1（荣耀/华为没有）
        if (!isHonor) {
            out.write(0xFF);
            out.write(0xE1);
            out.write((xmpSegLength - 2) >> 8 & 0xFF);
            out.write((xmpSegLength - 2) & 0xFF);
            out.write(XMP_NS_HEADER, 0, XMP_NS_HEADER.length);
            out.write(xmp, 0, xmp.length);
        }
        // MPF APP2（vivo 原厂没有这一段）
        if (!isVivo && !isHonor) {
            byte[] mpf = buildMpfSegment(totalJpegLength);
            out.write(mpf, 0, mpf.length);
        }
        // cleanHead 里已经写入了 SOI+APP0，这里补上 SOI 之后的内容
        if (cleanHead.length > 2) {
            out.write(cleanHead, 2, cleanHead.length - 2);
        }
        out.write(jpeg, p, jpeg.length - p);
        out.flush();
        return out.toByteArray();
    }

    /** 从 SOFn 段读出 JPEG 宽高，失败返回 {0,0}。 */
    private static int[] readJpegSize(byte[] jpeg) {
        int i = 2;
        while (i + 9 < jpeg.length) {
            if ((jpeg[i] & 0xFF) != 0xFF) {
                i++;
                continue;
            }
            int marker = jpeg[i + 1] & 0xFF;
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                i += 2;
                continue;
            }
            if (marker == 0xD9 || marker == 0xDA) {
                break;
            }
            int segLen = ((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF);
            if (segLen < 2) {
                break;
            }
            boolean isSof = marker >= 0xC0 && marker <= 0xCF
                    && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
            if (isSof) {
                int h = ((jpeg[i + 5] & 0xFF) << 8) | (jpeg[i + 6] & 0xFF);
                int w = ((jpeg[i + 7] & 0xFF) << 8) | (jpeg[i + 8] & 0xFF);
                return new int[]{w, h};
            }
            i += 2 + segLen;
        }
        return new int[]{0, 0};
    }

    /** 复刻 OPPO 原厂 XMP：无 xpacket 包装、缩进一致，VideoLength 只算 MP4，Item:Length 含 190 字节尾标 */
    private static byte[] buildNativeXmpPacket(long videoLength, long itemLength, long tsUs) {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Adobe XMP Core Test.SNAPSHOT\">\n");
        sb.append("  <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n");
        sb.append("    <rdf:Description rdf:about=\"\"\n");
        sb.append("        xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\"\n");
        sb.append("        xmlns:OpCamera=\"http://ns.oplus.com/photos/1.0/camera/\"\n");
        sb.append("        xmlns:Container=\"http://ns.google.com/photos/1.0/container/\"\n");
        sb.append("        xmlns:Item=\"http://ns.google.com/photos/1.0/container/item/\"\n");
        sb.append("      GCamera:MotionPhoto=\"1\"\n");
        sb.append("      GCamera:MotionPhotoVersion=\"1\"\n");
        sb.append("      GCamera:MotionPhotoPresentationTimestampUs=\"").append(tsUs).append("\"\n");
        sb.append("      OpCamera:MotionPhotoPrimaryPresentationTimestampUs=\"").append(tsUs).append("\"\n");
        sb.append("      OpCamera:MotionPhotoOwner=\"oplus\"\n");
        sb.append("      OpCamera:OLivePhotoVersion=\"2\"\n");
        sb.append("      OpCamera:VideoLength=\"").append(videoLength).append("\"\n");
        sb.append("      OpCamera:MotionPhotoFeatureFlag=\"1\">\n");
        sb.append("      <Container:Directory>\n");
        sb.append("        <rdf:Seq>\n");
        sb.append("          <rdf:li rdf:parseType=\"Resource\">\n");
        sb.append("            <Container:Item\n");
        sb.append("              Item:Mime=\"image/jpeg\"\n");
        sb.append("              Item:Semantic=\"Primary\"\n");
        sb.append("              Item:Length=\"0\"\n");
        sb.append("              Item:Padding=\"0\"/>\n");
        sb.append("          </rdf:li>\n");
        sb.append("          <rdf:li rdf:parseType=\"Resource\">\n");
        sb.append("            <Container:Item\n");
        sb.append("              Item:Mime=\"video/mp4\"\n");
        sb.append("              Item:Semantic=\"MotionPhoto\"\n");
        sb.append("              Item:Length=\"").append(itemLength).append("\"\n");
        sb.append("              Item:Padding=\"0\"/>\n");
        sb.append("          </rdf:li>\n");
        sb.append("        </rdf:Seq>\n");
        sb.append("      </Container:Directory>\n");
        sb.append("    </rdf:Description>\n");
        sb.append("  </rdf:RDF>\n");
        sb.append("</x:xmpmeta>");
        return sb.toString().getBytes(UTF8);
    }
    private static byte[] buildXmpPacket(long imageLength, long videoLength, long itemLength,
                                         long tsUs, int mode) {
        if (mode == MODE_VIVO) {
            return buildVivoXmpPacket(videoLength, itemLength, tsUs);
        }
        if (mode == MODE_XIAOMI || mode == MODE_SAMSUNG || mode == MODE_GOOGLE) { return buildXiaomiXmpPacket(videoLength, itemLength, tsUs);
        }
        return buildNativeXmpPacket(videoLength, itemLength, tsUs);
    }

    /**
     * 小米（MIUI/HyperOS）原厂 XMP：纯 Google 字段 + Container。
     * Primary 不带 Length；视频项 Length = 视频字节数，videoOffset = 文件大小 − 该长度。
     */
    private static byte[] buildXiaomiXmpPacket(long videoLength, long itemLength, long tsUs) {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Adobe XMP Core 5.1.0-jc003\">\n");
        sb.append("  <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n");
        sb.append("    <rdf:Description rdf:about=\"\"\n");
        sb.append("        xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\"\n");
        sb.append("        xmlns:Container=\"http://ns.google.com/photos/1.0/container/\"\n");
        sb.append("        xmlns:Item=\"http://ns.google.com/photos/1.0/container/item/\"\n");
        sb.append("      GCamera:MotionPhoto=\"1\"\n");
        sb.append("      GCamera:MotionPhotoVersion=\"1\"\n");
        sb.append("      GCamera:MotionPhotoPresentationTimestampUs=\"").append(tsUs).append("\">\n");
        sb.append("      <Container:Directory>\n");
        sb.append("        <rdf:Seq>\n");
        sb.append("          <rdf:li rdf:parseType=\"Resource\">\n");
        sb.append("            <Container:Item\n");
        sb.append("              Item:Mime=\"image/jpeg\"\n");
        sb.append("              Item:Semantic=\"Primary\"/>\n");
        sb.append("          </rdf:li>\n");
        sb.append("          <rdf:li rdf:parseType=\"Resource\">\n");
        sb.append("            <Container:Item\n");
        sb.append("              Item:Mime=\"video/mp4\"\n");
        sb.append("              Item:Semantic=\"MotionPhoto\"\n");
        sb.append("              Item:Length=\"").append(itemLength).append("\"\n");
        sb.append("              Item:Padding=\"0\"/>\n");
        sb.append("          </rdf:li>\n");
        sb.append("        </rdf:Seq>\n");
        sb.append("      </Container:Directory>\n");
        sb.append("    </rdf:Description>\n");
        sb.append("  </rdf:RDF>\n");
        sb.append("</x:xmpmeta>");
        return sb.toString().getBytes(UTF8);
    }

    /** vivo 原厂 XMP：GCamera + VCamera，Primary 长度 0，视频项长度含 uuid 尾盒 */
    private static byte[] buildVivoXmpPacket(long videoLength, long itemLength, long tsUs) {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Adobe XMP Core 5.1.0-jc003\">\n");
        sb.append("  <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n");
        sb.append("    <rdf:Description rdf:about=\"\"\n");
        sb.append("        xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\"\n");
        sb.append("        xmlns:VCamera=\"http://ns.vivo.com/photos/1.0/camera/\"\n");
        sb.append("        xmlns:Container=\"http://ns.google.com/photos/1.0/container/\"\n");
        sb.append("        xmlns:Item=\"http://ns.google.com/photos/1.0/container/item/\"\n");
        sb.append("      GCamera:MotionPhoto=\"1\"\n");
        sb.append("      GCamera:MotionPhotoVersion=\"1\"\n");
        sb.append("      GCamera:MotionPhotoPresentationTimestampUs=\"").append(tsUs).append("\"\n");
        sb.append("      VCamera:VMotionPhotoVersion=\"1\"\n");
        sb.append("      VCamera:VMotionPhotoSource=\"1\"\n");
        sb.append("      VCamera:VMediaKitVersion=\"1.0.0.7\">\n");
        sb.append("      <Container:Directory>\n");
        sb.append("        <rdf:Seq>\n");
        sb.append("          <rdf:li rdf:parseType=\"Resource\">\n");
        sb.append("            <Container:Item\n");
        sb.append("              Item:Mime=\"image/jpeg\"\n");
        sb.append("              Item:Semantic=\"Primary\"\n");
        sb.append("              Item:Length=\"0\"\n");
        sb.append("              Item:Padding=\"0\"/>\n");
        sb.append("          </rdf:li>\n");
        sb.append("          <rdf:li rdf:parseType=\"Resource\">\n");
        sb.append("            <Container:Item\n");
        sb.append("              Item:Mime=\"video/mp4\"\n");
        sb.append("              Item:Semantic=\"MotionPhoto\"\n");
        sb.append("              Item:Length=\"").append(itemLength).append("\"\n");
        sb.append("              Item:Padding=\"0\"/>\n");
        sb.append("          </rdf:li>\n");
        sb.append("        </rdf:Seq>\n");
        sb.append("      </Container:Directory>\n");
        sb.append("    </rdf:Description>\n");
        sb.append("  </rdf:RDF>\n");
        sb.append("</x:xmpmeta>");
        return sb.toString().getBytes(UTF8);
    }

    // ---------------------------------------------------------------- 落盘

    static long writeAll(OutputStream out, byte[] jpegWithXmp, InputStream videoIn,
                         long expectedVideoLength, byte[] extraTrailer) throws IOException {
        out.write(jpegWithXmp);
        long written = 0;
        byte[] buf = new byte[512 * 1024];
        int r;
        while ((r = videoIn.read(buf)) > 0) {
            out.write(buf, 0, r);
            written += r;
            if (expectedVideoLength > 0 && written > expectedVideoLength) {
                break;
            }
        }
        if (extraTrailer != null && extraTrailer.length > 0) {
            out.write(extraTrailer);
        }
        out.flush();
        return written;
    }

    static InputStream openVideoStream(Context ctx, Uri uri) throws IOException {
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new IOException("无法读取视频");
        }
        return in;
    }

    static InputStream openFileStream(File f) throws IOException {
        return new FileInputStream(f);
    }
}