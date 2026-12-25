"""Characterize pending callbacks when USB is active but the UI cannot run.
Use the unmodified read loop and packet decoder from this checkout, with a
synthetic link and a deterministic paused looper. This is not a latency test.
"""
import pathlib
import subprocess
import tempfile

src = pathlib.Path("android-launcher/app/src/main/java/ro/cobrabm/fexdroid")
usb = (src / "UsbXbox.java").read_text()
loop = usb[usb.index("    private void read()"):usb.index("    private void postMenu()")]
harness = """
package ro.cobrabm.fexdroid;
import java.util.*;
import java.util.function.Consumer;
import java.io.*;
final class UsbPressure {
    static final class EndOfInput extends Error {}
    static final class SystemClock {
        static long uptimeMillis() { return System.nanoTime()/1_000_000; }
        static void sleep(long ignored) { throw new AssertionError(); }
    }
    static class R { static class string { static int xinput_input_failed; } }
    static final class Endpoint { int getMaxPacketSize() { return 64; } }
    static final class Port { int type; Endpoint input=new Endpoint(); }
    final Port port=new Port();
    boolean closed, changing, paused;
    int produced, consumed, last;
    static final int N=5000;
    final class Link {
        int bulkTransfer(Endpoint ignored, byte[] packet,int length,int ms) {
            if (produced==N) throw new EndOfInput();
            int x=changing && (produced & 1)==0 ? 64 : 32;
            produced++;
            if (port.type==WiredXbox.X360) { packet[1]=20; packet[7]=(byte)x; return 20; }
            packet[0]=32; packet[3]=14; packet[11]=(byte)x; return 18;
        }
    }
    final Link link=new Link();
    final ArrayDeque<Runnable> waiting=new ArrayDeque<>();
    void post(Runnable r) {
        if (!paused) { r.run(); return; }
        waiting.add(r);
    }
    final UsbPressure ui=this,tx=this;
    void postMenu(){throw new AssertionError();}
    void failed(int id){throw new AssertionError();}
    void send(byte[] b){throw new AssertionError();}
    Consumer<int[]> input;
    final WiredXbox.InputQueue pending=new WiredXbox.InputQueue(this::post,s -> input.accept(s));
""" + loop + """
    void probe(int kind,boolean change,boolean stall,File file) throws Exception {
        port.type=kind; changing=change; paused=stall;
        PadPage page=new PadPage(file);
        input=s -> {
            consumed++;
            last=s[1];
            page.publish(0,s[1],s[2],s[3],s[4],s[5],s[6]);
        };
        try { read(); throw new AssertionError(); } catch (EndOfInput done) {}
        int pending=waiting.size(),before=consumed;
        assert produced==N;
        assert !paused || before==0;
        assert file.length()==64;
        while (!waiting.isEmpty()) waiting.remove().run();
        assert last==160 && file.length()==64;
        assert pending==(stall?1:0);
        assert consumed==(changing && !stall?N:1);
        System.out.printf("USB %s reports=%d changing=%s consumerPaused=%s pending=%d deliveredBeforeDrain=%d deliveredTotal=%d page=%d%n",
            kind==1?"X360":"GIP",produced,changing,paused,pending,before,consumed,file.length());
    }
    public static void main(String[] args) throws Exception {
        for (int p:new int[]{WiredXbox.X360,WiredXbox.GIP})
            for (boolean change:new boolean[]{false,true})
                for (boolean stall:new boolean[]{false,true})
                    new UsbPressure().probe(p,change,stall,new File(args[0],p+"-"+change+"-"+stall));
    }
}
"""
with tempfile.TemporaryDirectory() as out:
    probe = pathlib.Path(out) / "UsbPressure.java"
    probe.write_text(harness)
    subprocess.run(["javac","-d",out,src/"PadPage.java",src/"WiredXbox.java",probe],check=True)
    subprocess.run(["java","-ea","-cp",out,"ro.cobrabm.fexdroid.UsbPressure",out],check=True,timeout=20)
