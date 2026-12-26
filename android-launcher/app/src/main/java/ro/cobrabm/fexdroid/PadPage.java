package ro.cobrabm.fexdroid;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.Set;

/**
 * Android 13+ single writer. Native code acknowledges the mapping before the
 * text fallback stops. The game sees a complete snapshot or its previous one.
 * Layout and button bits are shared with read_android_page in runtime_pad.c.
 */
final class PadPage {
    private static final int MAGIC = 0x31444150; // PAD1
    final String path;
    private final ByteBuffer page;
    private int generation, lastButtons, lastAxes, lastTriggers;

    PadPage(File file) throws IOException {
        path=file.getAbsolutePath();
        try (RandomAccessFile f=new RandomAccessFile(file, "rw")) {
            // Never truncate a page which a previous game process may still map.
            if (f.length()<64) f.setLength(64);
            page=f.getChannel().map(FileChannel.MapMode.READ_WRITE,0,64).order(ByteOrder.LITTLE_ENDIAN);
        }
        store(0,0);
        store(4,0);
        store(8,0);
        publish(0,128,128,128,128,0,0);
        store(0,MAGIC);
    }

    String prepareReader() {
        store(4,0);
        return path;
    }
    // Use ordinary aligned 32-bit accesses on the native little-endian mapping.
    // Buffer view VarHandle access can crash ART on Android 14. Static fences
    // keep the publication order without invoking signature-polymorphic methods.
    private void store(int offset, int word) {
        VarHandle.releaseFence();
        page.putInt(offset,word);
    }

    boolean ready() {
        int ack=page.getInt(4);
        VarHandle.acquireFence();
        return ack==MAGIC;
    }

    static int mask(Set<String> keys) {
        int b=0;
        for (String key:keys) {
            switch (key) {
                case "l3": b|=2; break;
                case "r3": b|=4; break;
                case "options": b|=8; break;
                case "up": b|=16; break;
                case "right": b|=32; break;
                case "down": b|=64; break;
                case "left": b|=128; break;
                case "l2": b|=256; break;
                case "r2": b|=512; break;
                case "l1": b|=1024; break;
                case "r1": b|=2048; break;
                case "triangle": b|=4096; break;
                case "circle": b|=8192; break;
                case "cross": b|=16384; break;
                case "square": b|=32768; break;
                case "touchpad": case "touchpad_left": b|=0x100000; break;
                case "touchpad_right": b|=0x300000; break;
            }
        }
        return b;
    }
    boolean publish(int buttons,int lx,int ly,int rx,int ry,int l2,int r2) {
        if (l2>0) buttons&=~256;
        if (r2>0) buttons&=~512;
        int axes=lx | (ly<<8) | (rx<<16) | (ry<<24);
        int triggers=l2 | (r2<<8);
        if (buttons==lastButtons && axes==lastAxes && triggers==lastTriggers && generation!=0) return false;
        lastButtons=buttons; lastAxes=axes; lastTriggers=triggers;
        int seq=++generation;
        int slot=16+((seq&1)<<4);
        // Publish the preceding generation before reusing its alternate slot.
        VarHandle.storeStoreFence();
        page.putInt(slot,buttons);
        page.putInt(slot+4,axes);
        page.putInt(slot+8,triggers);
        store(8,seq);
        return true;
    }
}
