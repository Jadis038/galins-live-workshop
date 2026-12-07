package com.dsh.livephoto;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.view.Surface;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * 视频转码：解码 → H.264 编码（Surface 直通），并把源视频的 AAC 音轨**交错**写入输出。
 *
 * 关键点：MediaMuxer 对写入顺序敏感，音视频必须大致按时间交错写入；
 * 早期版本"先写完全部视频再补音频"会静默失败导致导出无声，这里改成边编码边喂音频。
 *
 * 方向信息不重编码像素，而是把旋转角写进 MP4 的 matrix。
 */
final class VideoTranscoder {

    private VideoTranscoder() {
    }

    static File transcode(Context ctx, Uri uri, long startUs, long maxDurationUs, int rotation,
                          File cacheDir) throws IOException {
        return transcode(ctx, uri, startUs, maxDurationUs, rotation, 0L, 0, null, 0, cacheDir);
    }

    static File transcode(Context ctx, Uri uri, long startUs, long maxDurationUs, int rotation,
                          long targetBitrate, int audioMode, File customAudioFile,
                          File cacheDir) throws IOException {
        return transcode(ctx, uri, startUs, maxDurationUs, rotation, targetBitrate, audioMode,
                customAudioFile, 0, cacheDir);
    }

    /**
     * @param targetBitrate 0 = 用源视频码率；>0 指定码率
     * @param audioMode     0 = 拷贝源音频；1 = 静音；2 = 用 customAudioFile
     * @param maxSide       >0 时把输出长边缩到该值（编码器不支持原分辨率时的兜底）
     */
    static File transcode(Context ctx, Uri uri, long startUs, long maxDurationUs, int rotation,
                          long targetBitrate, int audioMode, File customAudioFile,
                          int maxSide, File cacheDir) throws IOException {
        if (startUs < 0) {
            startUs = 0;
        }
        MediaExtractor extractor = null;
        MediaExtractor audioExtractor = null;
        MediaCodec decoder = null;
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        Surface inputSurface = null;
        ParcelFileDescriptor pfd = null;
        ParcelFileDescriptor apfd = null;
        File outFile = new File(cacheDir, "h264_" + System.currentTimeMillis() + ".mp4");
        File encodedAudio = null;
        boolean success = false;
        try {
            pfd = IoUtil.openReadFd(ctx, uri);
            if (pfd == null) {
                throw new IOException("无法打开视频");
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
            String srcMime = videoFormat.getString(MediaFormat.KEY_MIME);
            if (srcMime == null) {
                throw new IOException("无法识别源视频编码");
            }

            int width = safeInt(videoFormat, MediaFormat.KEY_WIDTH, 0) & ~1;
            int height = safeInt(videoFormat, MediaFormat.KEY_HEIGHT, 0) & ~1;
            if (width < 16 || height < 16) {
                throw new IOException("视频尺寸异常");
            }
            if (maxSide > 0) {
                int longSide = Math.max(width, height);
                if (longSide > maxSide) {
                    double k = (double) maxSide / (double) longSide;
                    width = Math.max(2, ((int) (width * k)) & ~1);
                    height = Math.max(2, ((int) (height * k)) & ~1);
                    android.util.Log.i("LPS", "transcode downscale -> " + width + "x" + height);
                }
            }
            int bitRate = safeInt(videoFormat, MediaFormat.KEY_BIT_RATE, 8_000_000);
            if (targetBitrate > 0) {
                bitRate = (int) Math.min(Integer.MAX_VALUE, targetBitrate);
            }
            if (bitRate < 1_000_000) {
                bitRate = 1_000_000;
            }
            int frameRate = safeInt(videoFormat, MediaFormat.KEY_FRAME_RATE, 30);
            if (frameRate <= 0 || frameRate > 60) {
                frameRate = 30;
            }

            bitRate = clampToEncoderBitrate(width, height, frameRate, bitRate);
            MediaFormat outFormat = MediaFormat.createVideoFormat("video/avc", width, height);
            outFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            outFormat.setInteger(MediaFormat.KEY_BIT_RATE, bitRate);
            outFormat.setInteger(MediaFormat.KEY_FRAME_RATE, frameRate);
            outFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

            muxer = new MediaMuxer(outFile.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            setOrientationHint(muxer, rotation);

            // 音轨：先准备好音频提取器（真正的 addTrack 要等视频轨加完，保证视频轨在前）
            MediaFormat aacFormat = null;
            long audioBaseUs = 0L;
            if (audioMode == 1) {
                // 静音：不加音轨
            } else if (audioMode == 2 && customAudioFile != null) {
                try {
                    audioExtractor = new MediaExtractor();
                    audioExtractor.setDataSource(customAudioFile.getAbsolutePath());
                    for (int i = 0; i < audioExtractor.getTrackCount(); i++) {
                        MediaFormat f = audioExtractor.getTrackFormat(i);
                        String m = f.containsKey(MediaFormat.KEY_MIME)
                                ? f.getString(MediaFormat.KEY_MIME) : null;
                        if (m != null && m.startsWith("audio/")) {
                            audioExtractor.selectTrack(i);
                            aacFormat = f;
                            break;
                        }
                    }
                    audioBaseUs = 0L;
                } catch (Throwable t) {
                    audioExtractor = null;
                    aacFormat = null;
                }
            } else if (audioFormat != null && audioTrack >= 0) {
                String amime = audioFormat.containsKey(MediaFormat.KEY_MIME)
                        ? audioFormat.getString(MediaFormat.KEY_MIME) : null;
                if ("audio/mp4a-latm".equals(amime)) {
                    try {
                        apfd = IoUtil.openReadFd(ctx, uri);
                        if (apfd != null) {
                            audioExtractor = new MediaExtractor();
                            audioExtractor.setDataSource(apfd.getFileDescriptor());
                            audioExtractor.selectTrack(audioTrack);
                            if (startUs > 0) {
                                audioExtractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                            }
                            aacFormat = audioFormat;
                        }
                    } catch (Throwable t) {
                        audioExtractor = null;
                        aacFormat = null;
                    }
                } else {
                    // 源音频不是 AAC（如 Opus/AC3）：先转成 AAC 再用
                    try {
                        encodedAudio = AudioEncoder.encodeToAac(ctx, uri, startUs,
                                maxDurationUs, cacheDir);
                        audioExtractor = new MediaExtractor();
                        audioExtractor.setDataSource(encodedAudio.getAbsolutePath());
                        for (int i = 0; i < audioExtractor.getTrackCount(); i++) {
                            MediaFormat f = audioExtractor.getTrackFormat(i);
                            String m = f.containsKey(MediaFormat.KEY_MIME)
                                    ? f.getString(MediaFormat.KEY_MIME) : null;
                            if (m != null && m.startsWith("audio/")) {
                                audioExtractor.selectTrack(i);
                                aacFormat = f;
                                break;
                            }
                        }
                        audioBaseUs = 0L;
                    } catch (Throwable t) {
                        audioExtractor = null;
                        aacFormat = null;
                    }
                }
            }
            int audioOut = -1;

            encoder = MediaCodec.createEncoderByType("video/avc");
            encoder.configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            inputSurface = encoder.createInputSurface();
            encoder.start();

            decoder = MediaCodec.createDecoderByType(srcMime);
            decoder.configure(videoFormat, inputSurface, null, 0);
            decoder.start();

            extractor.selectTrack(videoTrack);
            if (startUs > 0) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            }

            long limitUs = maxDurationUs > 0 ? maxDurationUs : Long.MAX_VALUE;
            long baseUs = -1L;
            long deadline = System.currentTimeMillis() + 300_000L;
            boolean muxerStarted = false;
            boolean inputDone = false;
            boolean eosSignalled = false;
            boolean encoderDone = false;
            int videoOut = -1;
            long lastVideoUs = 0L;
            int framesRendered = 0;
            int framesEncoded = 0;

            MediaCodec.BufferInfo decInfo = new MediaCodec.BufferInfo();
            MediaCodec.BufferInfo outInfo = new MediaCodec.BufferInfo();
            MediaCodec.BufferInfo audioInfo = new MediaCodec.BufferInfo();
            ByteBuffer audioReadBuffer = ByteBuffer.allocateDirect(512 * 1024);
            byte[] pendingAudio = null;
            int pendingAudioSize = 0;
            long pendingAudioUs = 0L;
            boolean audioEof = audioExtractor == null;

            while (!encoderDone) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IOException("转码超时（视频过长或解码器异常）");
                }
                // 1) 喂解码器
                if (!inputDone) {
                    int inIdx = decoder.dequeueInputBuffer(10_000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = decoder.getInputBuffer(inIdx);
                        int size = inBuf == null ? -1 : extractor.readSampleData(inBuf, 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            long t = extractor.getSampleTime();
                            if (baseUs < 0) {
                                baseUs = t;
                            }
                            long rel = Math.max(0L, t - baseUs);
                            if (rel > limitUs) {
                                decoder.queueInputBuffer(inIdx, 0, 0, rel,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, size, rel, 0);
                                extractor.advance();
                            }
                        }
                    }
                }

                // 2) 解码输出渲染到编码器的输入 Surface
                int decIdx = decoder.dequeueOutputBuffer(decInfo, 0);
                if (decIdx >= 0) {
                    // 关键：Surface 模式下解码输出 buffer 的 size 通常为 0，
                    // 必须对所有非 EOS 的输出都渲染，否则编码器拿不到帧（导出视频为空轨）。
                    boolean eos = (decInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    decoder.releaseOutputBuffer(decIdx, !eos);
                    if (!eos) { framesRendered++; }
                    if (eos && !eosSignalled) {
                        encoder.signalEndOfInputStream();
                        eosSignalled = true;
                    }
                }
                // 3) 排空编码器（写视频轨）
                while (true) {
                    int encIdx = encoder.dequeueOutputBuffer(outInfo, 0);
                    if (encIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (videoOut < 0) {
                            videoOut = muxer.addTrack(encoder.getOutputFormat());
                            // 视频轨加完再加音轨：保证 MP4 里视频轨在前
                            if (aacFormat != null && audioExtractor != null) {
                                try {
                                    audioOut = muxer.addTrack(MotionPhotoWriter.fixAudioFormat(aacFormat));
                                } catch (Throwable t) {
                                    audioOut = -1;
                                    audioEof = true;
                                }
                            }
                        }
                        if (!muxerStarted) {
                            muxer.start();
                            muxerStarted = true;
                        }
                        continue;
                    }
                    if (encIdx < 0) {
                        break;
                    }
                    ByteBuffer outBuf = encoder.getOutputBuffer(encIdx);
                    boolean isConfig = (outInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                    if (outBuf != null && outInfo.size > 0 && !isConfig && muxerStarted && videoOut >= 0) {
                        muxer.writeSampleData(videoOut, outBuf, outInfo);
                        framesEncoded++;
                        if (outInfo.presentationTimeUs > lastVideoUs) {
                            lastVideoUs = outInfo.presentationTimeUs;
                        }
                    }
                    encoder.releaseOutputBuffer(encIdx, false);
                    if ((outInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        encoderDone = true;
                        break;
                    }
                }

                // 4) 交错写入音频（关键：不能等视频写完后才补）
                if (audioOut >= 0 && muxerStarted && baseUs >= 0 && !audioEof) {
                    while (true) {
                        if (pendingAudio == null) {
                            int size = audioExtractor.readSampleData(audioReadBuffer, 0);
                            if (size < 0) {
                                audioEof = true;
                                break;
                            }
                            long t = audioExtractor.getSampleTime();
                            if (t < audioBaseUs) {
                                audioExtractor.advance();
                                continue;
                            }
                            long rel = t - audioBaseUs;
                            if (maxDurationUs > 0 && rel > maxDurationUs) {
                                audioEof = true;
                                break;
                            }
                            if (pendingAudio == null || pendingAudio.length < size) {
                                pendingAudio = new byte[size];
                            }
                            audioReadBuffer.position(0);
                            audioReadBuffer.get(pendingAudio, 0, size);
                            pendingAudioSize = size;
                            pendingAudioUs = rel;
                            audioExtractor.advance();
                        }
                        // 只写到视频进度附近，保证交错
                        if (pendingAudioUs > lastVideoUs + 500_000L) {
                            break;
                        }
                        audioInfo.set(0, pendingAudioSize, pendingAudioUs, 0);
                        try {
                            muxer.writeSampleData(audioOut, ByteBuffer.wrap(pendingAudio, 0, pendingAudioSize),
                                    audioInfo);
                        } catch (Throwable ignored) {
                            audioEof = true;
                            break;
                        }
                        pendingAudio = null;
                    }
                }
            }

            android.util.Log.i("LPS", "transcode frames rendered=" + framesRendered + " encoded=" + framesEncoded + " bitrate=" + bitRate);
            if (!muxerStarted) {
                throw new IOException("编码器没有输出任何数据");
            }

            // 5) 收尾：把剩余音频写完
            if (audioOut >= 0 && baseUs >= 0) {
                while (true) {
                    int size;
                    long rel;
                    if (pendingAudio != null) {
                        size = pendingAudioSize;
                        rel = pendingAudioUs;
                    } else {
                        int read = audioExtractor.readSampleData(audioReadBuffer, 0);
                        if (read < 0) {
                            break;
                        }
                        long t = audioExtractor.getSampleTime();
                        audioExtractor.advance();
                        if (t < audioBaseUs) {
                            continue;
                        }
                        rel = t - audioBaseUs;
                        if (maxDurationUs > 0 && rel > maxDurationUs) {
                            break;
                        }
                        if (pendingAudio == null || pendingAudio.length < read) {
                            pendingAudio = new byte[read];
                        }
                        audioReadBuffer.position(0);
                        audioReadBuffer.get(pendingAudio, 0, read);
                        size = read;
                    }
                    audioInfo.set(0, size, rel, 0);
                    try {
                        muxer.writeSampleData(audioOut, ByteBuffer.wrap(pendingAudio, 0, size), audioInfo);
                    } catch (Throwable ignored) {
                        break;
                    }
                    pendingAudio = null;
                }
            }

            if (framesEncoded <= 0) {
                // 编码器没有输出画面（常见于 10bit HEVC 源喂 8bit AVC 编码器）
                throw new IOException("编码器未输出画面（源可能是 10bit HEVC），已回退");
            }
            muxer.stop();
            success = true;
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("转码失败：" + t);
        } finally {
            if (muxer != null) {
                if (!success) {
                    try {
                        muxer.stop();
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    muxer.release();
                } catch (Throwable ignored) {
                }
            }
            if (decoder != null) {
                try {
                    decoder.stop();
                } catch (Throwable ignored) {
                }
                try {
                    decoder.release();
                } catch (Throwable ignored) {
                }
            }
            if (encoder != null) {
                try {
                    encoder.stop();
                } catch (Throwable ignored) {
                }
                try {
                    encoder.release();
                } catch (Throwable ignored) {
                }
            }
            if (inputSurface != null) {
                try {
                    inputSurface.release();
                } catch (Throwable ignored) {
                }
            }
            if (extractor != null) {
                try {
                    extractor.release();
                } catch (Throwable ignored) {
                }
            }
            if (audioExtractor != null) {
                try {
                    audioExtractor.release();
                } catch (Throwable ignored) {
                }
            }
            if (pfd != null) {
                try {
                    pfd.close();
                } catch (Throwable ignored) {
                }
            }
            if (apfd != null) {
                try {
                    apfd.close();
                } catch (Throwable ignored) {
                }
            }
            if (!success) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            if (encodedAudio != null) {
                //noinspection ResultOfMethodCallIgnored
                encodedAudio.delete();
            }
            }
        }
        if (outFile.length() <= 0) {
            //noinspection ResultOfMethodCallIgnored
            outFile.delete();
            throw new IOException("转码结果为空");
        }
        return outFile;
    }

    /** 把目标码率收敛到编码器实际支持范围内（部分编码器超范围会直接不出帧） */
    private static int clampToEncoderBitrate(int width, int height, int frameRate, int bitRate) {
        try {
            android.media.MediaCodecList list =
                    new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
            for (android.media.MediaCodecInfo ci : list.getCodecInfos()) {
                if (!ci.isEncoder()) {
                    continue;
                }
                for (String type : ci.getSupportedTypes()) {
                    if (!"video/avc".equalsIgnoreCase(type)) {
                        continue;
                    }
                    android.media.MediaCodecInfo.VideoCapabilities vc =
                            ci.getCapabilitiesForType(type).getVideoCapabilities();
                    if (!vc.isSizeSupported(width, height)) {
                        continue;
                    }
                    android.util.Range<Integer> range = vc.getBitrateRange();
                    int max = range.getUpper();
                    int min = range.getLower();
                    int clamped = Math.min(bitRate, max);
                    clamped = Math.max(clamped, min);
                    if (clamped != bitRate) {
                        android.util.Log.i("LPS", "bitrate clamped " + bitRate + " -> " + clamped
                                + " (range " + min + "-" + max + ")");
                    } else {
                        android.util.Log.i("LPS", "bitrate " + clamped + " within " + min + "-" + max);
                    }
                    return clamped;
                }
            }
        } catch (Throwable t) {
        }
        return bitRate;
    }


    private static int safeInt(MediaFormat f, String key, int def) {
        try {
            if (f.containsKey(key)) {
                return f.getInteger(key);
            }
        } catch (Throwable ignored) {
        }
        return def;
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
}