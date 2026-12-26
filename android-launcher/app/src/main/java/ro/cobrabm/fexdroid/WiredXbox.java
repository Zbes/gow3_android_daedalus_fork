package ro.cobrabm.fexdroid;

import java.util.function.Consumer;

/** Wired Xbox USB packet formats. No Android dependency. Buttons normalized to the
 * 360 layout. Raw right/up are positive, the pad file uses right/down positive. */
final class WiredXbox {
    static final int OTHER=0, X360=1, GIP=2;
    static int protocol(int cls,int sub,int protocol) {
        if (cls!=255) return OTHER;
        if (sub==93 && protocol==1) return X360;
        if (sub==71 && protocol==208) return GIP;
        return OTHER;
    }

    private static int word(byte[] b, int p) { return (b[p]&255) | ((b[p+1]&255)<<8); }
    private static int stick(byte[] b, int p, boolean invert) {
        int n=(short)word(b,p);
        if (Math.abs(n)<1966) return 128;
        return ((invert ? ~n : n)+32768)>>>8;
    }
    private static int trigger(byte[] b,int p) { return Math.min(255, (word(b,p)*255+511)/1023); }

    // Return true only for complete state reports. Ignore link notifications,
    // LED responses, vendor packets and malformed or truncated input.
    static boolean decode(int protocol,byte[] b,int n,int[] state) {
        if (n<0 || n>b.length) return false;
        int p,buttons,lt,rt;
        if (protocol==X360) {
            if (n<20 || b[0]!=0 || b[1]!=20) return false;
            buttons=word(b,2);
            lt=b[4]&255; rt=b[5]&255; p=6;
        } else if (protocol==GIP) {
            if (n<18 || b[0]!=32 || (b[3]&255)<14 || (b[3]&255)>n-4) return false;
            int a=b[4]&255, d=b[5]&255;
            buttons=(d&15) | ((a&12)<<2) | ((d&48)<<4) | (d&192) | ((a&240)<<8);
            lt=trigger(b,6); rt=trigger(b,8); p=10;
        } else return false;
        state[0]=buttons;
        state[1]=stick(b,p,false); state[2]=stick(b,p+2,true);
        state[3]=stick(b,p+4,false); state[4]=stick(b,p+6,true);
        state[5]=lt; state[6]=rt;
        return true;
    }

    // Xbox 360 latches amplitudes up to an explicit stop. GIP also receives
    // a short duration in 10 ms units. The sender enforces a 300 ms deadline.
    static byte[] motors(int protocol,int seq,int strong,int weak) {
        if (protocol==X360) return new byte[]{0,8,0,(byte)strong,(byte)weak,0,0,0};
        if (protocol==GIP) return new byte[]{9,0,(byte)seq,9,0,3,0,0,
                (byte)((strong*100+127)/255),(byte)((weak*100+127)/255),30,0,0};
        throw new IllegalArgumentException("Not a wired Xbox interface");
    }

    interface TimedInput {
        void accept(int[] state, long reportUptime);
    }

    /**
     * One posted runnable per USB reader, even if Android is busy. Adjacent
     * analog changes can share a slot. Keep transitions used for gamepad
     * selection, triggers and save-list navigation, plus ordered guide taps.
     * Only the reader enqueues. Only the UI thread runs the consumer.
     */
    static final class InputQueue implements Runnable {
        static final int CAPACITY=32, BATCH=8;
        private final int[][] ring=new int[CAPACITY][];
        private final long[] received=new long[CAPACITY];
        private final Consumer<Runnable> post;
        private final TimedInput sink;
        private boolean scheduled, stopped;
        private int head,size;

        InputQueue(Consumer<Runnable> post,Consumer<int[]> sink) {
            this((state, time) -> sink.accept(state),post);
        }

        InputQueue(TimedInput sink,Consumer<Runnable> post) {
            this.post=post;
            this.sink=sink;
        }

        private static int triggerBand(int v) { return v==0?0:v<=8?1:v<=30?2:3; }
        private static int direction(int y) { return y<52?-1:y>204?1:0; }
        private static boolean centered(int[] s) {
            return s[1]==128 && s[2]==128 && s[3]==128 && s[4]==128;
        }

        private static boolean sameControls(int[] a,int[] b) {
            return a!=null && b!=null && a[0]==b[0] && direction(a[2])==direction(b[2])
                    && centered(a)==centered(b)
                    && triggerBand(a[5])==triggerBand(b[5])
                    && triggerBand(a[6])==triggerBand(b[6]);
        }

        // null is a guide tap. A full ring drops the oldest event, so a
        // delayed Android UI always receives the latest release/neutral state.
        void offer(int[] state) { offer(state,0); }

        void offer(int[] state,long reportUptime) {
            synchronized (this) {
                if (stopped) return;
                if (size!=0) {
                    int index=(head+size-1)%CAPACITY;
                    int[] tail=ring[index];
                    if (sameControls(tail,state)) {
                        System.arraycopy(state,0,tail,0,7);
                        received[index]=reportUptime;
                        return;
                    }
                }
                if (size==CAPACITY) {
                    head=(head+1)%CAPACITY;
                    size--;
                }
                int slot=(head+size)%CAPACITY;
                ring[slot]=state==null?null:state.clone();
                received[slot]=reportUptime;
                size++;
                if (scheduled) return;
                scheduled=true;
            }
            post.accept(this);
        }

        @Override public void run() {
            for (int i=0;i<BATCH;i++) {
                final int[] event;
                final long reportUptime;
                synchronized (this) {
                    if (size==0) { scheduled=false; return; }
                    event=ring[head];
                    reportUptime=received[head];
                    ring[head]=null;
                    head=(head+1)%CAPACITY;
                    size--;
                }
                // Never invoke app code under the lock or wait for Android.
                sink.accept(event,reportUptime);
            }
            synchronized (this) {
                if (size==0) { scheduled=false; return; }
            }
            post.accept(this);
        }

        synchronized void stop() {
            stopped=true;
            size=0;
            java.util.Arrays.fill(ring,null);
        }
    }
}
