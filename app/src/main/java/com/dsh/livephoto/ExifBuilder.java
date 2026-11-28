package com.dsh.livephoto;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 手写 EXIF APP1 段。三种风味：
 *  MINIMAL —— 只写 UserComment=Oplus_8388608（OPPO 相册实测可用的最小结构）
 *  RICH    —— 小端、带 Make/Model/时间/尺寸（给 Google / 小米 等规范化解析器）
 *  NATIVE  —— 大端 MM、标签集与 OPPO 原生实况照片一致（用于"复刻原生"模式）
 */
final class ExifBuilder {

    static final int FLAVOR_MINIMAL = 0;
    static final int FLAVOR_RICH = 1;
    static final int FLAVOR_NATIVE = 2;
    static final int FLAVOR_VIVO = 3;

    private static final Charset ASCII = Charset.forName("US-ASCII");

    private static final int TYPE_ASCII = 2;
    private static final int TYPE_SHORT = 3;
    private static final int TYPE_LONG = 4;
    private static final int TYPE_RATIONAL = 5;
    private static final int TYPE_UNDEFINED = 7;

    private static final class Entry {
        final int tag;
        final int type;
        final int count;
        final byte[] value;

        Entry(int tag, int type, int count, byte[] value) {
            this.tag = tag;
            this.type = type;
            this.count = count;
            this.value = value;
        }
    }

    private ExifBuilder() {
    }

    private static final Comparator<Entry> BY_TAG = new Comparator<Entry>() {
        @Override
        public int compare(Entry a, Entry b) {
            return (a.tag & 0xFFFF) - (b.tag & 0xFFFF);
        }
    };

    static byte[] buildApp1(int width, int height, String make, String model,
                            String dateTime, String software, String userComment,
                            String offsetTime, int flavor) {
        boolean bigEndian = flavor == FLAVOR_NATIVE || flavor == FLAVOR_VIVO;
        List<Entry> ifd0 = new ArrayList<Entry>();
        List<Entry> exifIfd = new ArrayList<Entry>();

        if (flavor == FLAVOR_VIVO) {
            // vivo 原厂：大端，带 Make/Model，UserComment 不是必需
            if (make != null && make.trim().length() > 0) {
                ifd0.add(ascii(0x010F, make.trim()));
            }
            if (model != null && model.trim().length() > 0) {
                ifd0.add(ascii(0x0110, model.trim()));
            }
            ifd0.add(longEntry(0x0100, Math.max(0, width), true));
            ifd0.add(longEntry(0x0101, Math.max(0, height), true));
            ifd0.add(shortEntry(0x0112, 1, true));
            ifd0.add(shortEntry(0x0128, 2, true));
            ifd0.add(rational(0x011A, 72, 1));
            ifd0.add(rational(0x011B, 72, 1));
            ifd0.add(ascii(0x0132, dateTime));
            exifIfd.add(undefined(0x9000, "0220".getBytes(ASCII)));
            exifIfd.add(ascii(0x9003, dateTime));
            exifIfd.add(ascii(0x9004, dateTime));
            if (offsetTime != null) {
                exifIfd.add(ascii(0x9011, offsetTime));
            }
            exifIfd.add(longEntry(0xA002, Math.max(0, width), true));
            exifIfd.add(longEntry(0xA003, Math.max(0, height), true));
            if (userComment != null) {
                exifIfd.add(undefined(0x9286, userCommentBytes(userComment)));
            }
        } else if (flavor == FLAVOR_NATIVE) {
            // 与 OPPO 原生实况照片一致的标签集（大端）
            ifd0.add(longEntry(0x0100, Math.max(0, width), true));      // ImageWidth
            ifd0.add(longEntry(0x0101, Math.max(0, height), true));     // ImageLength
            ifd0.add(shortEntry(0x0112, 1, true));                      // Orientation
            ifd0.add(ascii(0x0132, dateTime));                          // DateTime
            exifIfd.add(ascii(0x9003, dateTime));                       // DateTimeOriginal
            exifIfd.add(ascii(0x9004, dateTime));                       // DateTimeDigitized
            if (offsetTime != null) {
                exifIfd.add(ascii(0x9011, offsetTime));                 // OffsetTimeOriginal
            }
            exifIfd.add(shortEntry(0x9208, 0, true));                   // LightSource
            if (userComment != null) {
                exifIfd.add(undefined(0x9286, userCommentBytes(userComment)));   // UserComment
            }
            exifIfd.add(ascii(0x9291, "0"));                            // SubSecTimeOriginal
        } else if (flavor == FLAVOR_RICH) {
            if (make != null && make.trim().length() > 0) {
                ifd0.add(ascii(0x010F, make.trim()));                   // Make
            }
            if (model != null && model.trim().length() > 0) {
                ifd0.add(ascii(0x0110, model.trim()));                  // Model
            }
            ifd0.add(shortEntry(0x0112, 1, false));                     // Orientation
            ifd0.add(rational(0x011A, 72, 1));                          // XResolution
            ifd0.add(rational(0x011B, 72, 1));                          // YResolution
            ifd0.add(shortEntry(0x0128, 2, false));                     // ResolutionUnit
            ifd0.add(ascii(0x0131, software));                          // Software
            ifd0.add(ascii(0x0132, dateTime));                          // DateTime
            exifIfd.add(undefined(0x9000, "0230".getBytes(ASCII)));     // ExifVersion
            exifIfd.add(ascii(0x9003, dateTime));                       // DateTimeOriginal
            exifIfd.add(ascii(0x9004, dateTime));                       // DateTimeDigitized
            exifIfd.add(longEntry(0xA002, Math.max(0, width), false));  // PixelXDimension
            exifIfd.add(longEntry(0xA003, Math.max(0, height), false)); // PixelYDimension
            if (userComment != null) {
                exifIfd.add(undefined(0x9286, userCommentBytes(userComment)));
            }
        } else {
            // MINIMAL
            if (userComment != null) {
                exifIfd.add(undefined(0x9286, userCommentBytes(userComment)));
            }
        }

        ifd0.add(longEntry(0x8769, 0, bigEndian));      // ExifOffset（占位）

        Collections.sort(ifd0, BY_TAG);
        Collections.sort(exifIfd, BY_TAG);

        int ifd0Offset = 8;
        int ifd0Size = 2 + 12 * ifd0.size() + 4;
        int exifOffset = ifd0Offset + ifd0Size;
        int exifSize = 2 + 12 * exifIfd.size() + 4;
        int dataStart = exifOffset + exifSize;

        int cursor = dataStart;
        int[] off0 = new int[ifd0.size()];
        for (int i = 0; i < ifd0.size(); i++) {
            Entry e = ifd0.get(i);
            if (e.value.length > 4) {
                off0[i] = cursor;
                cursor += align2(e.value.length);
            }
        }
        int[] off1 = new int[exifIfd.size()];
        for (int i = 0; i < exifIfd.size(); i++) {
            Entry e = exifIfd.get(i);
            if (e.value.length > 4) {
                off1[i] = cursor;
                cursor += align2(e.value.length);
            }
        }
        int tiffLength = cursor;

        byte[] tiff = new byte[tiffLength];
        if (bigEndian) {
            tiff[0] = 'M';
            tiff[1] = 'M';
            tiff[2] = 0x00;
            tiff[3] = 0x2A;
        } else {
            tiff[0] = 'I';
            tiff[1] = 'I';
            tiff[2] = 0x2A;
            tiff[3] = 0x00;
        }
        putInt(tiff, 4, ifd0Offset, bigEndian);

        byte[] exifOffsetBytes = new byte[4];
        putInt(exifOffsetBytes, 0, exifOffset, bigEndian);
        Entry realPointer = new Entry(0x8769, TYPE_LONG, 1, exifOffsetBytes);
        for (int i = 0; i < ifd0.size(); i++) {
            if (ifd0.get(i).tag == 0x8769) {
                ifd0.set(i, realPointer);
                break;
            }
        }

        writeIfd(tiff, ifd0Offset, ifd0, off0, bigEndian);
        writeIfd(tiff, exifOffset, exifIfd, off1, bigEndian);

        for (int i = 0; i < ifd0.size(); i++) {
            Entry e = ifd0.get(i);
            if (e.value.length > 4) {
                System.arraycopy(e.value, 0, tiff, off0[i], e.value.length);
            }
        }
        for (int i = 0; i < exifIfd.size(); i++) {
            Entry e = exifIfd.get(i);
            if (e.value.length > 4) {
                System.arraycopy(e.value, 0, tiff, off1[i], e.value.length);
            }
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(tiff.length + 16);
        out.write(0xFF);
        out.write(0xE1);
        int segLen = 2 + 6 + tiff.length;
        out.write((segLen >> 8) & 0xFF);
        out.write(segLen & 0xFF);
        out.write('E');
        out.write('x');
        out.write('i');
        out.write('f');
        out.write(0);
        out.write(0);
        out.write(tiff, 0, tiff.length);
        return out.toByteArray();
    }

    private static byte[] userCommentBytes(String userComment) {
        byte[] prefix = "ASCII\u0000\u0000\u0000".getBytes(ASCII);
        byte[] text = userComment.getBytes(ASCII);
        byte[] uc = new byte[prefix.length + text.length];
        System.arraycopy(prefix, 0, uc, 0, prefix.length);
        System.arraycopy(text, 0, uc, prefix.length, text.length);
        return uc;
    }

    private static void writeIfd(byte[] buf, int offset, List<Entry> entries, int[] dataOffsets,
                                 boolean bigEndian) {
        putShort(buf, offset, entries.size(), bigEndian);
        int p = offset + 2;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            putShort(buf, p, e.tag, bigEndian);
            putShort(buf, p + 2, e.type, bigEndian);
            putInt(buf, p + 4, e.count, bigEndian);
            if (e.value.length <= 4) {
                System.arraycopy(e.value, 0, buf, p + 8, e.value.length);
            } else {
                putInt(buf, p + 8, dataOffsets[i], bigEndian);
            }
            p += 12;
        }
        putInt(buf, p, 0, bigEndian);
    }

    private static int align2(int v) {
        return (v + 1) & ~1;
    }

    private static Entry ascii(int tag, String s) {
        byte[] b = (s == null ? "" : s).getBytes(ASCII);
        byte[] withNul = new byte[b.length + 1];
        System.arraycopy(b, 0, withNul, 0, b.length);
        return new Entry(tag, TYPE_ASCII, withNul.length, withNul);
    }

    private static Entry shortEntry(int tag, int v, boolean bigEndian) {
        byte[] b = new byte[2];
        putShort(b, 0, v, bigEndian);
        return new Entry(tag, TYPE_SHORT, 1, b);
    }

    private static Entry longEntry(int tag, int v, boolean bigEndian) {
        byte[] b = new byte[4];
        putInt(b, 0, v, bigEndian);
        return new Entry(tag, TYPE_LONG, 1, b);
    }

    private static Entry rational(int tag, int num, int den) {
        byte[] b = new byte[8];
        putInt(b, 0, num, false);
        putInt(b, 4, den, false);
        return new Entry(tag, TYPE_RATIONAL, 1, b);
    }

    private static Entry undefined(int tag, byte[] v) {
        return new Entry(tag, TYPE_UNDEFINED, v.length, v);
    }

    private static void putShort(byte[] b, int off, int v, boolean bigEndian) {
        if (bigEndian) {
            b[off] = (byte) ((v >> 8) & 0xFF);
            b[off + 1] = (byte) (v & 0xFF);
        } else {
            b[off] = (byte) (v & 0xFF);
            b[off + 1] = (byte) ((v >> 8) & 0xFF);
        }
    }

    private static void putInt(byte[] b, int off, int v, boolean bigEndian) {
        if (bigEndian) {
            b[off] = (byte) ((v >> 24) & 0xFF);
            b[off + 1] = (byte) ((v >> 16) & 0xFF);
            b[off + 2] = (byte) ((v >> 8) & 0xFF);
            b[off + 3] = (byte) (v & 0xFF);
        } else {
            b[off] = (byte) (v & 0xFF);
            b[off + 1] = (byte) ((v >> 8) & 0xFF);
            b[off + 2] = (byte) ((v >> 16) & 0xFF);
            b[off + 3] = (byte) ((v >> 24) & 0xFF);
        }
    }
}
