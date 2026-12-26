// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

/** Stateful, in-place gain for 48 kHz stereo PCM16LE. Owned by the audio thread. */
final class StereoGain {
    private static final double PLUS_3 = Math.pow(10.0, 3.0 / 20.0);
    private static final double PLUS_6 = Math.pow(10.0, 6.0 / 20.0);
    private static final double PLUS_9 = Math.pow(10.0, 9.0 / 20.0);
    private static final int HOLD_FRAMES = 480; // 10 ms
    private static final double RELEASE = 1.0 - Math.exp(-1.0 / (48000.0 * 0.120));

    private double gain;
    private int hold;

    static int parseDb(String value) {
        if ("3".equals(value)) return 3;
        if ("6".equals(value)) return 6;
        if ("9".equals(value)) return 9;
        return 0;
    }

    void process(byte[] pcm, int bytes, int db) {
        final double target;
        switch (db) {
            case 3: target = PLUS_3; break;
            case 6: target = PLUS_6; break;
            case 9: target = PLUS_9; break;
            default:
                gain = 0.0;
                hold = 0;
                return; // Exact bypass, including -32768 and any pending partial frame.
        }
        if (gain == 0.0 || gain > target) gain = target;
        for (int i = 0; i + 3 < bytes; i += 4) {
            int left = (pcm[i] & 255) | (pcm[i + 1] << 8);
            int right = (pcm[i + 2] & 255) | (pcm[i + 3] << 8);
            int peak = Math.max(Math.abs(left), Math.abs(right));
            // Link both channels to the larger peak to keep the stereo image stable.
            // Immediate attack, short hold, then a 120 ms exponential recovery.
            if (hold > 0) --hold;
            else gain += (target - gain) * RELEASE;
            if (peak * gain > 32767.0) {
                gain = 32767.0 / peak;
                hold = HOLD_FRAMES;
            }
            int l = (int)Math.round(left * gain);
            int r = (int)Math.round(right * gain);
            pcm[i] = (byte)l;
            pcm[i + 1] = (byte)(l >> 8);
            pcm[i + 2] = (byte)r;
            pcm[i + 3] = (byte)(r >> 8);
        }
    }
}
