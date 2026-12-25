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
        String url="https://github.com/Zbes/gow3_android_daedalus_fork/releases/download/0.24/gow3-android-port-0.24.apk";
        Class<?> policy=Class.forName("com.gow3.android.data.PortRelease");
        Object release=policy.getConstructor(String.class,String.class,long.class,String.class)
            .newInstance("0.24",url,123L,"sha256:"+"ffeeddccffeeddccffeeddccffeeddccffeeddccffeeddccffeeddccffeeddcc");
        Method accepts=policy.getMethod("accepts",String.class,String.class,long.class,String.class,long.class,boolean.class);
        require((Boolean)accepts.invoke(release,pkg,"0.24",24L,"0.23",23L,true));
        require(!(Boolean)accepts.invoke(release,pkg,"0.24",24L,"0.23",23L,false));
        out.println("PASS: installed update policy accepts same signer 0.23 to 0.24, rejects other keys");
        require(args.length==2);
        if (args[1].equals("0.24")) {
            Class<?> queue=Class.forName("ro.cobrabm.fexdroid.WiredXbox$InputQueue");
            Class<?> cons=java.util.function.Consumer.class;
            Constructor<?> factory=queue.getDeclaredConstructor(cons,cons);
            factory.setAccessible(true);
            Method offer=queue.getDeclaredMethod("offer",int[].class);
            Method stop=queue.getDeclaredMethod("stop");
            offer.setAccessible(true); stop.setAccessible(true);
            java.util.ArrayDeque<Runnable> jobs=new java.util.ArrayDeque<>();
            java.util.ArrayList<int[]> seen=new java.util.ArrayList<>();
            java.util.function.Consumer<Runnable> post=jobs::add;
            java.util.function.Consumer<int[]> sink=seen::add;
            Object q=factory.newInstance(post,sink);
            int[] raw={0,128,128,128,128,0,0};
            for(int i=0;i<5000;i++) {
                raw[1]=(i&1)==0?192:160;
                offer.invoke(q,(Object)raw);
            }
            require(jobs.size()==1 && seen.isEmpty());
            jobs.remove().run();
            require(seen.size()==1 && seen.get(0)[1]==160 && jobs.isEmpty());
            seen.clear();
            for(int b:new int[]{4096,0,8192,0}) {
                raw[0]=b; offer.invoke(q,(Object)raw);
            }
            require(jobs.size()==1);
            jobs.remove().run();
            require(seen.size()==4 && seen.get(0)[0]==4096 && seen.get(1)[0]==0 &&
                    seen.get(2)[0]==8192 && seen.get(3)[0]==0);
            seen.clear();
            for (int i=0;i<5000;i++) {
                raw[0]=(i&1)==0?4096:0;
                offer.invoke(q,(Object)raw);
            }
            require(jobs.size()==1);
            while (!jobs.isEmpty()) {require(jobs.size()==1); jobs.remove().run();}
            require(seen.size()==32 && seen.get(31)[0]==0);
            raw[0]=4096; offer.invoke(q,(Object)raw);
            stop.invoke(q); jobs.remove().run();
            require(jobs.isEmpty() && seen.size()==32);
            out.println("PASS: installed 0.24 DEX, 5000 stick changes to 1 task, A/B ordering, 32-event limit and disconnect");
        } else {require(args[1].equals("0.23"));}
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
