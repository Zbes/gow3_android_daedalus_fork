package ro.cobrabm.fexdroid;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.lang.reflect.*;

public class DeviceCheck {
    static void require(boolean b) { if (!b) throw new AssertionError("Android shared pad failed"); }
    public static void main(String[] args) throws Exception {
        if (args.length==2 && args[1].equals("feed")) {
            java.net.HttpURLConnection c=(java.net.HttpURLConnection)new java.net.URL(
                    "https://api.github.com/repos/Zbes/gow3_android_daedalus_fork/releases/latest").openConnection();
            c.setConnectTimeout(10000); c.setReadTimeout(10000);
            c.setRequestProperty("Accept","application/vnd.github+json");
            c.setRequestProperty("User-Agent","gow3-android-port");
            c.setRequestProperty("Accept-Encoding","identity");
            c.setUseCaches(false);
            System.out.println("Public feed HTTP "+c.getResponseCode()+" remaining "+c.getHeaderField("X-RateLimit-Remaining"));
            c.disconnect();
            return;
        }
        try(java.io.PrintWriter out=new java.io.PrintWriter(new File(args[0],"port-check-result.txt"))) {
            try {
                check(args,out);
                out.println("PASS: Android ART executes the installed release APK shared input page");
            } catch (Throwable e) {
                e.printStackTrace(out);
                e.printStackTrace();
            }
        }
    }
    private static void check(String[] args, java.io.PrintWriter out) throws Exception {
        String pkg="com.gow3.android.port";
        String url="https://github.com/Zbes/gow3_android_daedalus_fork/releases/download/0.23/gow3-android-port-0.23.apk";
        Class<?> policy=Class.forName("com.gow3.android.data.PortRelease");
        Object release=policy.getConstructor(String.class,String.class,long.class,String.class)
            .newInstance("0.23",url,123L,"sha256:"+"ffeeddccffeeddccffeeddccffeeddccffeeddccffeeddccffeeddccffeeddcc");
        Method accepts=policy.getMethod("accepts",String.class,String.class,long.class,String.class,long.class,boolean.class);
        require((Boolean)accepts.invoke(release,pkg,"0.23",23L,"0.2",2L,true));
        require(!(Boolean)accepts.invoke(release,pkg,"0.23",23L,"0.2",2L,false));
        out.println("PASS: installed update policy accepts same signer 0.2 to 0.23, rejects other keys");
        File path=new File(args[0],"pad-test.v1");
        out.println("Resolving installed input DEX"); out.flush();
        Class<?> c=Class.forName("ro.cobrabm.fexdroid.PadPage");
        Constructor<?> constructor=c.getDeclaredConstructor(File.class);
        constructor.setAccessible(true);
        out.println("Opening shared input mapping"); out.flush();
        Object instance=constructor.newInstance(path);
        Method publish=c.getDeclaredMethod("publish",int.class,int.class,int.class,int.class,int.class,int.class,int.class);
        Method ready=c.getDeclaredMethod("ready");
        publish.setAccessible(true);
        ready.setAccessible(true);
        out.println("Testing handshake, sticks and analog triggers"); out.flush();
        try(RandomAccessFile f=new RandomAccessFile(path,"rw")) {
            ByteBuffer page=f.getChannel().map(FileChannel.MapMode.READ_WRITE,0,64).order(ByteOrder.LITTLE_ENDIAN);
            require(page.getInt(0)==0x31444150);
            require(!((Boolean)ready.invoke(instance)));
            page.putInt(4,0x31444150);
            require((Boolean)ready.invoke(instance));
            publish.invoke(instance,0x4080,0,255,128,128,31,200);
            int slot=16+16*(page.getInt(8)&1);
            require(page.getInt(slot)==0x4080);
            require(page.getInt(slot+4)==0x8080ff00);
            require(page.getInt(slot+8)==0xc81f);
            int generation=page.getInt(8);
            for (int i=0;i<10000;++i) {
                int x=i&255, y=255-x;
                publish.invoke(instance,0x4000,x,y,128,128,31,200);
                int next=page.getInt(8);
                require(next==++generation);
                int off=16+16*(next&1);
                require(page.getInt(off)==0x4000 && page.getInt(off+4)==(0x80800000 | x | (y<<8)));
                require(page.getInt(off+8)==0xc81f);
            }
            out.println("Verified 10000 Android input changes");
            out.flush();
        } finally { path.delete(); }
        System.out.println("PASS: Android ART executes the installed release APK shared input page");
    }
}
