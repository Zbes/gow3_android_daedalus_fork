package ro.cobrabm.fexdroid;
import java.util.Arrays;
import java.io.StringWriter;
import java.io.PrintWriter;

final class UsbAndHudTest {
    public static void main(String[] args) {
        int x=WiredXbox.protocol(255,93,1), gip=WiredXbox.protocol(255,71,208);
        assert x==WiredXbox.X360 && gip==WiredXbox.GIP;
        assert WiredXbox.protocol(3,93,1)==0 && WiredXbox.protocol(255,93,129)==0;
        byte[] packet=new byte[20];
        packet[1]=20; packet[2]=0x21; packet[3]=0x31; packet[4]=(byte)254;
        packet[7]=(byte)128; packet[8]=(byte)255; packet[9]=127;
        int[] state=new int[7];
        assert !WiredXbox.decode(x,packet,13,state);
        assert WiredXbox.decode(x,packet,20,state);
        assert Arrays.equals(state,new int[]{0x3121,0,0,128,128,254,0});
        assert Arrays.equals(WiredXbox.motors(x,12,255,43),new byte[]{0,8,0,-1,43,0,0,0});
        assert Arrays.equals(WiredXbox.motors(x,0,0,0),new byte[]{0,8,0,0,0,0,0,0});
        packet=new byte[18]; packet[0]=32; packet[3]=14; packet[4]=0x38; packet[5]=0x11;
        packet[6]=(byte)255; packet[7]=3;
        assert !WiredXbox.decode(gip,packet,17,state);
        assert WiredXbox.decode(gip,packet,18,state);
        assert Arrays.equals(state,new int[]{0x3121,128,128,128,128,255,0});
        byte[] m=WiredXbox.motors(gip,17,255,128);
        assert m[0]==9 && m[2]==17 && m[8]==100 && m[9]==50;
        System.out.println("PASS: wired USB XInput, Xbox GIP, triggers, sticks, malformed packets, dual motors and stop");
        assert PerfHudMetrics.gpuBusyRatio("55 100")==55;
        assert PerfHudMetrics.gpuBusyRatio("0 0")==-1;
        assert PerfHudMetrics.gpuPercent("83% @ 1230000000Hz")==83;
        assert PerfHudMetrics.gpuPercent("1000 MHz")==-1;
        assert PerfHudMetrics.gpuPercent("-1")==-1;
        assert PerfHudMetrics.gpuPercent("0")==0;
        assert PerfHudMetrics.gpuPercent("88.5 %")==89;
        assert PerfHudMetrics.validHeadroom(Float.NaN)==-1;
        assert PerfHudMetrics.validHeadroom(24.5f)==25;
        assert PerfHudMetrics.clockMhz("1100000000",false)==1100;
        assert PerfHudMetrics.clockMhz("1100",true)==1100;
        assert PerfHudMetrics.clockMhz("1100",false)==-1;
        System.out.println("PASS: GPU usage, spare capacity, invalid readings and MHz distinguished");
        GameExitLog d=new GameExitLog();
        d.add("Runtime: guest requested exit(23)");
        assert d.cause()==GameExitLog.UNKNOWN;
        d.add("STOP: guest raised debug exception code=0x1 argument=0x42");
        for(int i=0;i<128;i++) d.add("line-"+i);
        StringWriter w=new StringWriter();
        d.dump(new PrintWriter(w));
        assert d.cause()==GameExitLog.DEBUG;
        assert w.toString().contains("argument=0x42") && !w.toString().contains("line-63");
        assert w.toString().contains("line-127");
        d.add("STOP: guest C++ exception unwinding (sigreturn/__Ux86_64_setcontext) is not supported");
        assert d.cause()==GameExitLog.UNWIND;
        System.out.println("PASS: stop 23 debug/unwind/unknown, bounded log and preserved first failure");
    }
}
