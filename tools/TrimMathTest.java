package com.dsh.livephoto;

/** 桌面端验证裁剪区间逻辑（预设时长 / 只能更短 / 整条拖动）。 */
public class TrimMathTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, long[] got, long wantStart, long wantEnd) {
        boolean ok = got[0] == wantStart && got[1] == wantEnd;
        if (ok) {
            pass++;
            System.out.println("  PASS  " + name + "  -> [" + got[0] + "," + got[1] + "]");
        } else {
            fail++;
            System.out.println("  FAIL  " + name + "  -> 期望 [" + wantStart + "," + wantEnd
                    + "] 实际 [" + got[0] + "," + got[1] + "]");
        }
    }

    private static void checkLen(String name, long[] got, long wantLen) {
        long len = got[1] - got[0];
        if (len == wantLen) {
            pass++;
            System.out.println("  PASS  " + name + "  长度=" + len);
        } else {
            fail++;
            System.out.println("  FAIL  " + name + "  期望长度 " + wantLen + " 实际 " + len);
        }
    }

    public static void main(String[] args) {
        long dur = 20000L;

        System.out.println("== 1. 选预设后自动把区间设为该时长 ==");
        checkLen("20s 视频 + 3 秒预设（起点 0）", TrimMath.setLength(0, 20000, 3000, dur, 3000), 3000);
        checkLen("20s 视频 + 5 秒预设", TrimMath.setLength(0, 20000, 5000, dur, 5000), 5000);
        checkLen("20s 视频 + 10 秒预设", TrimMath.setLength(0, 20000, 10000, dur, 10000), 10000);
        check("20s 视频 + 10 秒预设（从 15s 处）", TrimMath.setLength(15000, 20000, 10000, dur, 10000), 10000, 20000);

        System.out.println("== 2. 视频比预设短时取整段 ==");
        checkLen("2s 视频 + 5 秒预设", TrimMath.setLength(0, 2000, 5000, 2000, 5000), 2000);
        check("2s 视频 + 5 秒预设起点", TrimMath.setLength(0, 2000, 5000, 2000, 5000), 0, 2000);

        System.out.println("== 3. 拖右把手：只能更短，不能超过预设 ==");
        check("3 秒预设下右拉超限（应停在 3s）",
                TrimMath.resizeEnd(1000, 4000, 9000, dur, 3000), 1000, 4000);
        check("3 秒预设下右拉正常（缩短）",
                TrimMath.resizeEnd(1000, 4000, 3000, dur, 3000), 1000, 3000);
        check("3 秒预设下右拉不足最小长度（保持 500ms）",
                TrimMath.resizeEnd(1000, 4000, 1100, dur, 3000), 1000, 1500);

        System.out.println("== 4. 拖左把手：同样不能超过预设 ==");
        check("3 秒预设下左拉超限（应停在 end-3s）",
                TrimMath.resizeStart(5000, 8000, 1000, dur, 3000), 5000, 8000);
        check("3 秒预设下左拉正常（缩短）",
                TrimMath.resizeStart(5000, 8000, 6000, dur, 3000), 6000, 8000);

        System.out.println("== 5. 整条拖动：长度不变、边界贴边 ==");
        check("整条右移 2000ms", TrimMath.moveSegment(1000, 4000, 2000, dur, 3000), 3000, 6000);
        checkLen("整条右移后长度", TrimMath.moveSegment(1000, 4000, 2000, dur, 3000), 3000);
        check("整条左移越界（贴 0）", TrimMath.moveSegment(1000, 4000, -5000, dur, 3000), 0, 3000);
        check("整条右移越界（贴尾）", TrimMath.moveSegment(16000, 19000, 5000, dur, 3000), 17000, 20000);
        check("10 秒预设整条拖动", TrimMath.moveSegment(0, 10000, 5000, dur, 10000), 5000, 15000);

        System.out.println("== 6. 上限收紧 ==");
        check("改成 3 秒预设时，20s 区间被压到 3s",
                TrimMath.clampToMax(0, 20000, dur, 3000), 0, 3000);
        check("clampToMax 对更短的区间不主动变长",
                TrimMath.clampToMax(18000, 20000, dur, 3000), 18000, 20000);
        long[] step1 = TrimMath.clampToMax(18000, 20000, dur, 3000);
        check("预设应用（先限上限再设长度）-> 3 秒且贴尾",
                TrimMath.setLength(step1[0], step1[1], 3000, dur, 3000), 17000, 20000);
        check("改回完整视频（不限）区间保持不变",
                TrimMath.clampToMax(5000, 8000, dur, 0), 5000, 8000);

        System.out.println("== 7. 边界：极短视频 ==");
        check("600ms 视频 + 3 秒预设", TrimMath.clampToMax(0, 600, 600, 3000), 0, 600);

        System.out.println();
        System.out.println("结果：PASS " + pass + " / FAIL " + fail);
        if (fail > 0) {
            System.exit(1);
        }
    }
}
