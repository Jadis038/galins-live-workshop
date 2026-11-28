package com.dsh.livephoto;

import java.io.RandomAccessFile;

/** 临时调试：复刻 findJpegEoi 并打印每一步。 */
public class EoiDebug {
    public static void main(String[] args) throws Exception {
        for (String p : args) {
            RandomAccessFile raf = new RandomAccessFile(p, "r");
            long len = raf.length();
            long pos = 2;
            int steps = 0;
            long eoi = -1;
            while (pos + 4 <= len && steps < 200) {
                steps++;
                raf.seek(pos);
                int b0 = raf.read();
                int b1 = raf.read();
                if (b0 < 0 || b1 < 0) { System.out.println("EOF at " + pos); break; }
                if (b0 != 0xFF) { pos++; continue; }
                int marker = b1;
                if (marker == 0xD9) { eoi = pos; break; }
                if (marker == 0x00) { pos += 2; continue; }
                if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { pos += 2; continue; }
                raf.seek(pos + 2);
                int hi = raf.read();
                int lo = raf.read();
                if (hi < 0 || lo < 0) { System.out.println("EOF in len at " + pos); break; }
                int segLen = ((hi & 0xFF) << 8) | (lo & 0xFF);
                if (segLen < 2) { System.out.println("bad segLen " + segLen + " at " + pos); break; }
                if (steps < 30) System.out.println("  marker FF" + Integer.toHexString(marker) + " @" + pos + " len=" + segLen);
                pos += 2 + segLen;
                if (marker == 0xDA) {
                    long r = scanNextMarker(raf, pos, len);
                    System.out.println("  SOS 后下一标记 @" + r + " (len=" + len + ")");
                    if (r < 0) break;
                    pos = r;
                }
            }
            System.out.println(p + " => eoi=" + eoi + " steps=" + steps);
            raf.close();
        }
    }

    static long scanNextMarker(RandomAccessFile raf, long from, long len) throws Exception {
        byte[] buf = new byte[64 * 1024];
        long p = from;
        int prev = -1;
        int loops = 0;
        while (p < len) {
            loops++;
            raf.seek(p);
            int read = raf.read(buf);
            if (read <= 0) return -1;
            for (int i = 0; i < read; i++) {
                int cur = buf[i] & 0xFF;
                if (prev == 0xFF) {
                    boolean stuffed = cur == 0x00 || (cur >= 0xD0 && cur <= 0xD7);
                    if (!stuffed) return p + i - 1;
                }
                prev = cur;
            }
            p += read;
        }
        return -1;
    }
}
