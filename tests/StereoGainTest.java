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
        for (String value : new String[]{null, "0", "", "1", "-3", "10", "21", "018", " 15", "+12", "9dB", "9999999999999"}) {
            check(StereoGain.parseDb(value) == 0, "unknown gain must bypass");
        }
        for (int db : new int[]{-3, 1, 10, 19, 21, Integer.MAX_VALUE}) {
            check(StereoGain.levelIndex(db) == 0, "unknown preference must select bypass");
        }
        gain.process(pair(-32768, 32767), 4, 9);
        gain.process(pcm, pcm.length, 0);
        check(Arrays.equals(pcm, original), "0 dB must leave every sample unchanged");
        gain.process(pcm, pcm.length, 21);
        check(Arrays.equals(pcm, original), "unexpected gain must bypass");
        byte[] quiet = pair(1000, 0);
        gain.process(quiet, 4, 9);
        check(channel(quiet, 0) == 2818, "bypass must reset limiter state");
    }

    private static void stereo() {
        int[] values = {0, 3, 6, 9, 12, 15, 18};
        check(StereoGain.levelCount() == values.length, "menu count");
        for (int i = 0; i < values.length; ++i) {
            int db = values[i];
            check(StereoGain.levelDb(i) == db && StereoGain.levelIndex(db) == i, "menu round trip");
            if (db == 0) continue;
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

    private static void highGain() {
        for (int db : new int[]{12, 15, 18}) {
            double ratio = Math.pow(10, db / 20.0);
            // Exercise every signed PCM value with a fresh limiter. At high
            // gains this catches wraparound and one-sided clipping at the knee.
            for (int n = -32768; n <= 32767; ++n) {
                byte[] pcm = pair(n, -n / 2);
                new StereoGain().process(pcm, 4, db);
                double scaled = n * ratio;
                int expected = (int)Math.round(Math.max(-32767.0, Math.min(32767.0, scaled)));
                check(channel(pcm, 0) == expected, "gain or peak overflow");
                double linked = n == 0 ? ratio : Math.min(ratio, 32767.0 / Math.abs(n));
                check(channel(pcm, 1) == Math.round((-n / 2) * linked), "stereo balance");
            }
        }
        StereoGain gain = new StereoGain();
        gain.process(pair(-32768, 100), 4, 18);
        int last = 1000;
        for (int i = 0; i < 48000; ++i) {
            byte[] pcm = pair(1000, 0);
            gain.process(pcm, 4, 18);
            int level = channel(pcm, 0);
            if (i < 480) check(level == 1000, "high gain hold");
            check(level >= last && level <= last + 2, "high gain recovery");
            last = level;
        }
        check(last >= 7940 && last <= 7944, "recover to +18 dB");
        byte[] quiet = pair(1000, -1000);
        gain.process(quiet, 4, 3);
        check(channel(quiet, 0) == 1413 && channel(quiet, 1) == -1413, "lower setting immediately");
    }

    private static void splitFifo(int db) {
        byte[] pcm = new byte[4096];
        new java.util.Random(85).nextBytes(pcm);
        byte[] expected = pcm.clone();
        new StereoGain().process(expected, expected.length, db);
        StereoGain gain = new StereoGain();
        byte[] actual = new byte[pcm.length];
        int done = 0;
        for (int at = 0; at < pcm.length;) {
            at = Math.min(pcm.length, at + 13);
            byte[] chunk = Arrays.copyOfRange(pcm, done, at);
            gain.process(chunk, chunk.length, db);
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
        highGain();
        splitFifo(6);
        splitFifo(18);
        System.out.println("Stereo gain and linked limiter passed");
    }
}
