// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import java.util.Arrays;

public final class StereoGainTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static byte[] pair(int l, int r) {
        return new byte[]{(byte)l, (byte)(l >> 8), (byte)r, (byte)(r >> 8)};
    }

    private static int channel(byte[] b, int c) {
        return (short)((b[2*c] & 255) + 256 * (b[2*c + 1] & 255));
    }

    private static void bypass() {
        byte[] pcm = new byte[65536 * 4];
        for (int i = 0; i < 65536; ++i) {
            System.arraycopy(pair(i - 32768, 32767 - i), 0, pcm, i*4, 4);
        }
        byte[] original = pcm.clone();
        StereoGain gain = new StereoGain();
        for (String value : new String[]{null, "0", "", "1", "-3", "12", "9dB", "9999999999999"}) {
            check(StereoGain.parseDb(value) == 0, "unknown gain must bypass");
        }
        gain.process(pair(-32768, 32767), 4, 9);
        gain.process(pcm, pcm.length, 0);
        check(Arrays.equals(pcm, original), "0 dB must leave every sample unchanged");
        gain.process(pcm, pcm.length, 15);
        check(Arrays.equals(pcm, original), "unexpected gain must bypass");
        byte[] quiet = pair(1000, 0);
        gain.process(quiet, 4, 9);
        check(channel(quiet, 0) == 2818, "bypass must reset limiter state");
    }

    private static void stereo() {
        for (int db : new int[]{3, 6, 9}) {
            check(StereoGain.parseDb(Integer.toString(db)) == db, "setting " + db);
            StereoGain gain = new StereoGain();
            double ratio = Math.pow(10, db / 20.0);
            for (int[] samples : new int[][]{{1000, 0}, {0, -2000}, {-1234, 2345}}) {
                byte[] pcm = pair(samples[0], samples[1]);
                gain.process(pcm, 4, db);
                for (int c = 0; c < 2; ++c) {
                    check(channel(pcm, c) == Math.round(samples[c] * ratio), "channel or gain");
                }
            }
            byte[] peak = pair(8192, -32768);
            gain.process(peak, 4, db);
            check(channel(peak, 1) == -32767 && channel(peak, 0) == 8192, "linked negative peak");
            peak = pair(24000, -12000);
            new StereoGain().process(peak, 4, db);
            check(channel(peak, 0) == 32767 && Math.abs(channel(peak, 1) + 16384) <= 1,
                  "linked positive peak");
        }
    }

    private static void release() {
        StereoGain gain = new StereoGain();
        gain.process(pair(32767, 1), 4, 9);
        int last = 1000;
        for (int i = 0; i < 48000; ++i) {
            byte[] pcm = pair(1000, -500);
            gain.process(pcm, 4, 9);
            int level = channel(pcm, 0);
            check(level >= last && level <= last + 1, "smooth recovery across writes");
            if (i < 480) check(level == 1000, "hold across writes");
            if (i == 6240) check(level > 2100 && level < 2200, "release time");
            last = level;
        }
        check(last >= 2817 && last <= 2818, "return to requested gain");
    }

    private static void splitFifo() {
        byte[] pcm = new byte[4096];
        new java.util.Random(85).nextBytes(pcm);
        byte[] expected = pcm.clone();
        new StereoGain().process(expected, expected.length, 6);
        StereoGain gain = new StereoGain();
        byte[] actual = new byte[pcm.length];
        int done = 0;
        for (int at = 0; at < pcm.length;) {
            at = Math.min(pcm.length, at + 13);
            byte[] chunk = Arrays.copyOfRange(pcm, done, at);
            gain.process(chunk, chunk.length, 6);
            int whole = chunk.length / 4 * 4;
            for (int i = whole; i < chunk.length; ++i) {
                check(chunk[i] == pcm[done+i], "partial stereo frame altered");
            }
            System.arraycopy(chunk, 0, actual, done, whole);
            done += whole;
        }
        check(Arrays.equals(actual, expected), "FIFO chunking changed samples");
    }

    public static void main(String[] args) {
        bypass();
        stereo();
        release();
        splitFifo();
        System.out.println("Stereo gain and linked limiter passed");
    }
}
