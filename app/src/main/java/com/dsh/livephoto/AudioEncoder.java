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
        int outTrack = -1;
        boolean muxerStarted = false;
        try {
            pfd = IoUtil.openReadFd(ctx, uri);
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
            outFormat.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536);
            encoder = MediaCodec.createEncoderByType("audio/mp4a-latm");
            encoder.configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            android.util.Log.i("LPS", "aenc: encoder configured");
            encoder.start();

            muxer = new MediaMuxer(outFile.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            extractor.selectTrack(audioTrack);
            if (startUs > 0) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            }
            long baseUs = -1L;
            long limitUs = durationUs > 0 ? durationUs : Long.MAX_VALUE;
            android.util.Log.i("LPS", "aenc: startUs=" + startUs + " limitUs=" + limitUs + " total=" + extractor.getTrackCount());
            MediaCodec.BufferInfo dInfo = new MediaCodec.BufferInfo();
            MediaCodec.BufferInfo eInfo = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean encoderDone = false;
            int decoded = 0;
            int encoded = 0;
            int[] st = new int[]{-1, 0, 0};   // track / started / eos
            long deadline = System.currentTimeMillis() + 180000L;
            byte[] chunk = new byte[64 * 1024];

            while (!encoderDone) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IOException("音频编码超时");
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

                // 2) 解码输出 → 编码器输入
                int decIdx = decoder.dequeueOutputBuffer(dInfo, 10_000);
                if (decIdx >= 0) {
                    boolean eos = (dInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    if (dInfo.size > 0) {
                        ByteBuffer pcm = decoder.getOutputBuffer(decIdx);
                        if (pcm != null) {
                            decoded++;
            decoded++; if (decoded <= 3 || decoded % 100 == 0) { android.util.Log.i("LPS", "aenc: decoded=" + decoded + " size=" + dInfo.size); }
                            pcm.position(dInfo.offset);
                            pcm.limit(dInfo.offset + dInfo.size);
                            long pts = dInfo.presentationTimeUs;
                            while (pcm.hasRemaining()) {
                                int inIdx = encoder.dequeueInputBuffer(10_000);
                                if (inIdx < 0) {
                                    encoded += drain(encoder, muxer, st, eInfo);
                                    continue;
                                }
                                ByteBuffer in = encoder.getInputBuffer(inIdx);
                                if (in == null) {
                                    continue;
                                }
                                in.clear();
                                int n = Math.min(in.remaining(), pcm.remaining());
                                pcm.get(chunk, 0, n);
                                in.put(chunk, 0, n);
                                encoder.queueInputBuffer(inIdx, 0, n, pts, 0);
                            }
                        }
                    }
                    decoder.releaseOutputBuffer(decIdx, false);
                    if (eos) {
                        encoder.signalEndOfInputStream();
                    }
                }

                // 3) 排空编码器
                encoded += drain(encoder, muxer, st, eInfo);
                if (st[2] == 1) {
                    encoderDone = true;
                }
            }
            success = true;
            android.util.Log.i("LPS", "audio encode decoded=" + decoded + " encoded=" + encoded
                    + " muxerStarted=" + muxerStarted);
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

    /**
     * 排空编码器输出。state：{trackIndex, muxerStarted, eos}。
     */
    private static int drain(MediaCodec encoder, MediaMuxer muxer, int[] state,
                             MediaCodec.BufferInfo info) {
        int written = 0;
        while (true) {
            int idx = encoder.dequeueOutputBuffer(info, 0);
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (state[1] == 0) {
                    state[0] = muxer.addTrack(encoder.getOutputFormat());
                    muxer.start();
                    state[1] = 1;
                }
                continue;
            }
            if (idx < 0) {
                break;
            }
            ByteBuffer buf = encoder.getOutputBuffer(idx);
            boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
            if (buf != null && info.size > 0 && !config && state[1] == 1 && state[0] >= 0) {
                muxer.writeSampleData(state[0], buf, info);
                written++;
            }
            encoder.releaseOutputBuffer(idx, false);
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                state[2] = 1;
                break;
            }
        }
        return written;
    }
}