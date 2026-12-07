package com.dsh.livephoto;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * 把任意音频文件的一段转成 AAC 的 .m4a：
 * 解码（MediaCodec）→ PCM → AAC 编码 → 临时 m4a。
 * 用于「自定义音频」导出实况。
 */
final class AudioEncoder {

    private AudioEncoder() {
    }

    static File encodeToAac(Context ctx, Uri uri, long startUs, long durationUs, File cacheDir)
            throws IOException {
        File outFile = new File(cacheDir, "aac_" + System.currentTimeMillis() + ".m4a");
        MediaExtractor extractor = null;
        MediaCodec decoder = null;
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        ParcelFileDescriptor pfd = null;
        boolean success = false;
        try {
            pfd = ctx.getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) {
                throw new IOException("无法打开音频文件");
            }
            extractor = new MediaExtractor();
            extractor.setDataSource(pfd.getFileDescriptor());
            int audioTrack = -1;
            MediaFormat inFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.containsKey(MediaFormat.KEY_MIME) ? f.getString(MediaFormat.KEY_MIME) : null;
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrack = i;
                    inFormat = f;
                    break;
                }
            }
            if (audioTrack < 0 || inFormat == null) {
                throw new IOException("这个文件里没有音频轨");
            }
            String inMime = inFormat.getString(MediaFormat.KEY_MIME);
            int sampleRate = inFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = inFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            if (sampleRate < 8000 || sampleRate > 192000) {
                sampleRate = 44100;
            }
            if (channels < 1 || channels > 8) {
                channels = 2;
            }

            try {
                // 尽量让解码器输出 16bit PCM（编码器默认接受 16bit）
                inFormat.setInteger(MediaFormat.KEY_PCM_ENCODING,
                        android.media.AudioFormat.ENCODING_PCM_16BIT);
            } catch (Throwable ignored) {
            }
            decoder = MediaCodec.createDecoderByType(inMime);
            decoder.configure(inFormat, null, null, 0);
            decoder.start();

            MediaFormat outFormat = MediaFormat.createAudioFormat("audio/mp4a-latm", sampleRate, channels);
            outFormat.setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            outFormat.setInteger(MediaFormat.KEY_BIT_RATE, 192000);
            outFormat.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
            encoder = MediaCodec.createEncoderByType("audio/mp4a-latm");
            encoder.configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();

            muxer = new MediaMuxer(outFile.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outTrack = -1;
            boolean muxerStarted = false;

            extractor.selectTrack(audioTrack);
            if (startUs > 0) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            }
            long baseUs = -1L;
            long limitUs = durationUs > 0 ? durationUs : Long.MAX_VALUE;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean decoderDone = false;
            long deadline = System.currentTimeMillis() + 120000L;

            while (true) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IOException("音频编码超时");
                }
                // 喂解码器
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
                // 解码 → 编码
                int decIdx = decoder.dequeueOutputBuffer(info, 0);
                if (decIdx >= 0) {
                    if (info.size > 0) {
                        ByteBuffer pcm = decoder.getOutputBuffer(decIdx);
                        if (pcm != null) {
                            feedEncoder(encoder, pcm, info, sampleRate * channels * 2);
                        }
                    }
                    decoder.releaseOutputBuffer(decIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        decoderDone = true;
                        encoder.signalEndOfInputStream();
                    }
                }
                // 排空编码器
                while (true) {
                    int encIdx = encoder.dequeueOutputBuffer(info, 0);
                    if (encIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            outTrack = muxer.addTrack(encoder.getOutputFormat());
                            muxer.start();
                            muxerStarted = true;
                        }
                        continue;
                    }
                    if (encIdx < 0) {
                        break;
                    }
                    ByteBuffer buf = encoder.getOutputBuffer(encIdx);
                    boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                    if (buf != null && info.size > 0 && !config && muxerStarted && outTrack >= 0) {
                        muxer.writeSampleData(outTrack, buf, info);
                    }
                    encoder.releaseOutputBuffer(encIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        success = true;
                        break;
                    }
                }
                if (success && decoderDone) {
                    break;
                }
            }
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("音频编码失败：" + t);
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
            throw new IOException("音频编码结果为空");
        }
        return outFile;
    }

    /** 把解码出的 PCM 喂进 AAC 编码器（编码器输入缓冲可能不够大，分块写入） */
    private static void feedEncoder(MediaCodec encoder, ByteBuffer pcm, MediaCodec.BufferInfo info,
                                     int bytesPerSecond)
            throws IOException {
        int offset = 0;
        int size = info.size;
        long pts = info.presentationTimeUs;
        while (offset < size) {
            int inIdx = encoder.dequeueInputBuffer(10_000);
            if (inIdx < 0) {
                continue;
            }
            ByteBuffer inBuf = encoder.getInputBuffer(inIdx);
            if (inBuf == null) {
                continue;
            }
            inBuf.clear();
            int chunk = Math.min(inBuf.remaining(), size - offset);
            ByteBuffer src = pcm.duplicate();
            src.position(info.offset + offset);
            src.limit(info.offset + offset + chunk);
            inBuf.put(src);
            boolean last = (offset + chunk) >= size;
            encoder.queueInputBuffer(inIdx, 0, chunk,
                    pts + (offset * 1000000L / Math.max(1, bytesPerSecond)),
                    last ? 0 : MediaCodec.BUFFER_FLAG_PARTIAL_FRAME);
            offset += chunk;
        }
    }
}
