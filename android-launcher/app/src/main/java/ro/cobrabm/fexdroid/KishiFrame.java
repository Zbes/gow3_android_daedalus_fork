// HID wire format and tuning reference: Mokomis/rumblebridge, ee612c47.
// The accompanying MIT notice is in res/raw/rumblebridge_license.txt.
package ro.cobrabm.fexdroid;

/** One short HD Haptics stream report. No device configuration commands. */
final class KishiFrame {
    static final int MS=30;
    private final byte[] report=new byte[20];
    private int cursor;

    private void write(int value,int bits) {
        for (int i=bits-1;i>=0;i--,cursor++)
            report[cursor>>3] |= ((value>>i)&1) << (7-(cursor&7));
    }

    private void channel(int magnitude,int frequency) {
        // Gently lift small impulses. Limit the maximum drive to 60%.
        int amplitude=(int)(Math.round(153*Math.pow(magnitude/255.0,0.75))*63/255);
        write(1,1);
        for (int band=0;band<4;band++) {
            write(amplitude,6);
            write(frequency,7);
        }
        write(0,2);
    }

    byte[] encode(int strong,int weak) {
        java.util.Arrays.fill(report,(byte)0);
        report[0]=2;
        report[1]=19;
        report[3]=1;
        report[4]=14;
        cursor=40;
        write(MS,7);
        channel(strong==0 ? weak : strong,strong==0 ? 35 : 10);
        channel(weak==0 ? strong : weak,weak==0 ? 10 : 35);
        return report;
    }
}
