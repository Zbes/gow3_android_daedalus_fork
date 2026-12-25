package ro.cobrabm.fexdroid;
import java.io.*;
import java.nio.file.*;

public class PageRace {
    static void send(PadPage p,int x) { p.publish((x&1)==1?16384:8192,x,255-x,x^85,x^170,x^73,x^129); }
    public static void main(String[] args) throws Exception {
        PadPage p=new PadPage(new File(args[0]));
        send(p,0);
        Files.writeString(Path.of(args[1]),"ready");
        long end=System.nanoTime()+8_000_000_000L;
        while(!p.ready()){
            if(System.nanoTime()>end) throw new AssertionError("ack timeout");
            Thread.sleep(2);
        }
        for(int i=1;i<=3000000;i++){
            send(p,i&255);
            if(i%20000==0) Thread.sleep(1);
        }
    }
}
