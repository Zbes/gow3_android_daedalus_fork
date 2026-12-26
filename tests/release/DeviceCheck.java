package ro.cobrabm.fexdroid;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.lang.reflect.*;

public class DeviceCheck {
    static void require(boolean b) { if (!b) throw new AssertionError("Android release check failed"); }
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
    private static void positions(String folder, java.io.PrintWriter out) throws Exception {
        // Run the actual installed bridge on the Android main looper, no real controller needed.
        if (android.os.Looper.getMainLooper()==null) android.os.Looper.prepareMainLooper();
        File state=new File(folder,"synthetic-pad.txt");
        Class<?> cls=Class.forName("ro.cobrabm.fexdroid.PadBridge");
        Constructor<?> make=cls.getDeclaredConstructor(File.class);
        make.setAccessible(true);
        Object bridge=make.newInstance(state);
        Method key=cls.getDeclaredMethod("key",android.view.KeyEvent.class);
        Method usb=cls.getDeclaredMethod("wired",int[].class);
        key.setAccessible(true); usb.setAccessible(true);
        int[] codes={96,97,99,100};
        String[] symbols={"cross ","circle ","square ","triangle "};
        for (int[] raw : new int[][]{{304,305,307,308},{304,305,308,307}}) {
            for (int i=0;i<4;i++) {
                for(int action=0;action<2;action++) {
                    android.view.KeyEvent event=new android.view.KeyEvent(100L,100L,action,
                        codes[i],0,0,23,raw[i],0,android.view.InputDevice.SOURCE_GAMEPAD);
                    require((Boolean)key.invoke(bridge,event));
                    String line=new String(java.nio.file.Files.readAllBytes(state.toPath()),"UTF-8");
                    require(line.startsWith(action==0 ? symbols[i] : "lx="));
                }
            }
        }
        for(int i=0;i<4;i++) {
            usb.invoke(bridge,(Object)new int[]{4096<<i,128,128,128,128,0,0});
            require(new String(java.nio.file.Files.readAllBytes(state.toPath()),"UTF-8").startsWith(symbols[i]));
        }
        Class<?> layouts=Class.forName("ro.cobrabm.fexdroid.PadLayout");
        Field selected=cls.getDeclaredField("layout");
        selected.setAccessible(true);
        Method assign=layouts.getDeclaredMethod("assign",int.class,int.class);
        assign.setAccessible(true);
        selected.set(bridge,assign.invoke(selected.get(bridge),0,10));
        usb.invoke(bridge,(Object)new int[]{4096,128,128,128,128,0,0});
        require(new String(java.nio.file.Files.readAllBytes(state.toPath()),"UTF-8").startsWith("up "));
        usb.invoke(bridge,(Object)new int[]{1,128,128,128,128,0,0});
        require(new String(java.nio.file.Files.readAllBytes(state.toPath()),"UTF-8").startsWith("cross "));
        usb.invoke(bridge,(Object)new int[]{0,128,128,128,128,0,0});
        require(new String(java.nio.file.Files.readAllBytes(state.toPath()),"UTF-8").startsWith("lx="));
        out.println("PASS: installed XInput button remap, D-pad swap and release");
        require(state.delete());
        out.println("PASS: installed SDL3 positions on Android KeyEvent, PS4 and XInput reports");
    }
    private static void check(String[] args, java.io.PrintWriter out) throws Exception {
        String pkg="com.gow3.android.port";
        String url="https://github.com/Zbes/gow3_android_daedalus_fork/releases/download/0.62/gow3-android-port-0.62.apk";
        Class<?> policy=Class.forName("com.gow3.android.data.PortRelease");
        Object release=policy.getConstructor(String.class,String.class,long.class,String.class)
            .newInstance("0.62",url,123L,"sha256:"+"ffeeddccffeeddccffeeddccffeeddccffeeddccffeeddccffeeddccffeeddcc");
        Method accepts=policy.getMethod("accepts",String.class,String.class,long.class,String.class,long.class,boolean.class);
        require((Boolean)accepts.invoke(release,pkg,"0.62",62L,"0.61",61L,true));
        require((Boolean)accepts.invoke(release,pkg,"0.62",62L,"0.55",55L,true));
        require(!(Boolean)accepts.invoke(release,pkg,"0.62",62L,"0.61",61L,false));
        out.println("PASS: installed update policy accepts same signer 0.61 to 0.62, rejects other keys");
        require(args.length==2);
        if (args[1].equals("0.62")) {
            Method powerTag=Class.forName("ro.cobrabm.fexdroid.KishiHaptics").getDeclaredMethod("powerTag",android.content.Context.class);
            powerTag.setAccessible(true);
            require(" kishiUsb=unknown kishiReports=0".equals(powerTag.invoke(null,new android.content.ContextWrapper(null))));
            out.println("PASS: installed 0.62 retains battery metadata when USB is unavailable");
            {
                Class<?> logType=Class.forName("ro.cobrabm.fexdroid.GameExitLog");
                Constructor<?> factory=logType.getDeclaredConstructor();
                factory.setAccessible(true);
                Object log=factory.newInstance();
                Method addLine=logType.getDeclaredMethod("add",String.class);
                Method failed=logType.getDeclaredMethod("aotLinkerFailed");
                Method dumpLines=logType.getDeclaredMethod("dump", java.io.PrintWriter.class);
                for (Method method:new Method[]{addLine,failed,dumpLines}) method.setAccessible(true);
                addLine.invoke(log,"CANNOT LINK EXECUTABLE \"vkprobe\"");
                require(!((Boolean)failed.invoke(log)));
                String reason="CANNOT LINK EXECUTABLE \"python3.13\": cannot locate symbol referenced by liblog.so";
                addLine.invoke(log,reason);
                for (int i=0; i<80; i++) addLine.invoke(log,"trailing-"+i);
                addLine.invoke(log,"PORT_AOT phase=--require-cache rc=127");
                require((Boolean)failed.invoke(log));
                java.io.StringWriter capture=new java.io.StringWriter();
                dumpLines.invoke(log,new java.io.PrintWriter(capture));
                require(capture.toString().contains(reason) && capture.toString().contains("PORT_AOT phase="));
                out.println("PASS: installed 0.62 DEX retained Python linker error across log rotation");
            }
            {
                Class<?> timerType = Class.forName("ro.cobrabm.fexdroid.PerfHudMetrics$GpuTime");
                java.lang.reflect.Constructor<?> createTimer = timerType.getDeclaredConstructor();
                createTimer.setAccessible(true);
                Object timer = createTimer.newInstance();
                java.lang.reflect.Method put = timerType.getDeclaredMethod("accept",String.class,long.class);
                java.lang.reflect.Method getTime = timerType.getDeclaredMethod("reading",long.class);
                put.setAccessible(true);
                getTime.setAccessible(true);
                String sample = "UB2_COST_SUMMARY color1_ms=6.4 color2_ms=5.9 depth1_ms=1.4 depth2_ms=1.3 gap_ms=4.0 other_ms=0.4 skipped=0 failed=0 saturated=0";
                require(getTime.invoke(timer, 100L)==null);
                put.invoke(timer, sample, 5000L);
                require("15.4 ms".equals(getTime.invoke(timer, 6000L)));
                require(getTime.invoke(timer, 18000L)==null);
                put.invoke(timer, sample.replace("failed=0","failed=1"), 19000L);
                require(getTime.invoke(timer, 19000L)==null);
                out.println("PASS: installed 0.62 DEX GPU time excludes gaps and rejects expired or failed samples");
            }
            {
                Class<?> fx=Class.forName("com.gow3.android.feature.mods.EffectSource");
                Constructor<?> cfx=fx.getDeclaredConstructor(String.class,String.class);
                cfx.setAccessible(true);
                String sha="a".repeat(64);
                Object effectSource=cfx.newInstance("CUSA01741",sha);
                Method keys=fx.getDeclaredMethod("keys",String.class);
                keys.setAccessible(true);
                String check="CUSA01741 "+sha+" patch_disable_bloom,patch_msaa_1x";
                require(((java.util.Set<?>)keys.invoke(effectSource,check)).size()==2);
                require(keys.invoke(effectSource,check.replace("CUSA01741","CUSA01715"))==null);
                require(keys.invoke(effectSource,check.replace(sha,"b".repeat(64)))==null);
                require(keys.invoke(effectSource,check+",unknown")==null);
                Method sizes=fx.getDeclaredMethod("sizes",String.class);
                sizes.setAccessible(true);
                String record="CUSA01741 "+sha+" 540p,720p,900p";
                require(((java.util.Set<?>)sizes.invoke(effectSource,record)).size()==3);
                require(sizes.invoke(effectSource,record.replace("720p","540p"))==null);
                require(sizes.invoke(effectSource,record.replace(sha,"b".repeat(64)))==null);
                require(sizes.invoke(effectSource,record.replace("CUSA01741","CUSA01715"))==null);
                var boost=Class.forName("ro.cobrabm.fexdroid.StereoGain");
                Method parse=boost.getDeclaredMethod("parseDb",String.class);
                parse.setAccessible(true);
                require((Integer)parse.invoke(null,"6")==6 && (Integer)parse.invoke(null,"40")==0);
                for (int db : new int[]{12,15,18}) require((Integer)parse.invoke(null,Integer.toString(db))==db);
                require((Integer)parse.invoke(null,"21")==0);
                out.println("PASS: installed 0.62 accepts +12/+15/+18 dB and rejects +21 dB");
                out.println("PASS: installed 0.62 resolution preflight and gain choices");
                out.println("PASS: installed effect menu rejects obsolete or foreign scan results");
            }
            Class<?> pack = Class.forName("ro.cobrabm.fexdroid.PortLitePack");
            Method eligible = pack.getDeclaredMethod("supportsV79",String.class,String.class,String.class,
                                                        String.class,String.class,String.class);
            eligible.setAccessible(true);
            require((Boolean)eligible.invoke(null,"unknown","Lenovo","Lenovo","Lenovo TB322FC","x","x"));
            require((Boolean)eligible.invoke(null,"SM8750P","Lenovo","Lenovo","TB322FC","x","x"));
            out.println("PASS: detected SM8750P / TB322FC supported by installed Lite import gate");
            require((Boolean)eligible.invoke(null,"QTI SM8750P","Lenovo","Lenovo","Lenovo TB322FC","elden","x"));
            require(!(Boolean)eligible.invoke(null,"SM87501","Lenovo","Lenovo","Lenovo TB322FC","elden","x"));
            require((Boolean)eligible.invoke(null,"SM8750-AB","Other","Other","x","x","x"));
            require(!(Boolean)eligible.invoke(null,"SM8650","Lenovo","Lenovo","TB322FC","elden","x"));
            out.println("PASS: installed DEX matches Y700 Gen 4 model and rejects conflicting SoC");
            positions(args[0],out);
            String ns="ro.cobrabm.fexdroid.";
            File stage=new File(args[0],"port-stage");
            File files=new File(args[0],"port-fixture-data");
            File user=new File(files,"gow3port/user");
            require(user.mkdirs() || user.isDirectory());
            try (java.io.PrintWriter settings=new java.io.PrintWriter(new File(files,"gow3port/gow3.ini"))) {
                settings.println("vulkan_renderer=sync2");
                settings.println("render_resolution=720p");
                settings.println("kr_patch_msaa_1x=0");
                settings.println("patch_msaa_1x=0");
                settings.println("port_scaler=sgsr1");
            }
            try (java.io.PrintWriter test=new java.io.PrintWriter(new File(user,"slot-test.txt"))) {
                test.println("save migration test");
            }
            Class<?> installer=Class.forName(ns+"RuntimeInstaller");
            Method validate=installer.getDeclaredMethod("validateRuntime",File.class,boolean.class);
            Method migrate=installer.getDeclaredMethod("preserveUserData",File.class,File.class);
            Method fill=installer.getDeclaredMethod("completeConfig",File.class);
            validate.setAccessible(true); migrate.setAccessible(true); fill.setAccessible(true);
            validate.invoke(null,stage,false);
            migrate.invoke(null,files,stage);
            fill.invoke(null,stage);
            require(new File(stage,"gow3port/arm64/lib/sync2/libgow3gpu.so").length()>1000000);
            require(new File(stage,"gow3port/arm64/lib/libgow3gpu.so").length()>1000000);
            require(java.nio.file.Files.readAllLines(new File(stage,"gow3port/user/slot-test.txt").toPath()).contains("save migration test"));
            java.util.List<String> lines=java.nio.file.Files.readAllLines(new File(stage,"gow3port/gow3.ini").toPath());
            require(lines.contains("vulkan_renderer=sync2") && lines.contains("render_resolution=720p"));
            require(lines.contains("kr_patch_msaa_1x=0") && lines.contains("patch_msaa_1x=0") && lines.contains("port_scaler=sgsr1"));
            out.println("PASS: migration keeps MSAA 1x disabled and GSR1 selected");
            out.println("PASS: Android runtime migration keeps test save, renderer preference, resolution and both GPU libraries");
            Class<?> fps=Class.forName(ns+"FpsSelection");
            Method depth=fps.getDeclaredMethod("queuedFrames",int.class,int.class,float.class,boolean.class);
            Method target=fps.getDeclaredMethod("outputTarget",int.class,int.class);
            depth.setAccessible(true); target.setAccessible(true);
            require((int)depth.invoke(null,60,2,120f,true)==2 && (int)depth.invoke(null,60,2,60f,true)==1);
            require((int)target.invoke(null,60,2)==120);
            Class<?> fields=Class.forName(ns+"HudFields");
            Method parseFields=fields.getMethod("parse", String.class);
            Method visible=fields.getMethod("visible",int.class,int.class);
            int minimal=(Integer)parseFields.invoke(null,"17");
            require(minimal==17 && (Integer)parseFields.invoke(null,"0")==127);
            for (int i=0;i<6;i++) require((Boolean)visible.invoke(null,minimal,i)==(i==0 || i==4));
            require((Integer)parseFields.invoke(null,"145")==17 && (Integer)parseFields.invoke(null,"255")==127);
            require((Integer)parseFields.invoke(null,"128")==127 && !(Boolean)visible.invoke(null,128,6));
            try {
                Class.forName(ns+"InputLatency");
                throw new AssertionError("Retired timing class present");
            } catch (ClassNotFoundException expected) { }
            Method cpuLine=Class.forName(ns+"PerfHudMetrics").getDeclaredMethod("gameCpuLine",
                    long.class,long.class,long.class,long.class,int.class,long.class,double.class);
            cpuLine.setAccessible(true);
            require("25% · Σ33.3 ms".equals(cpuLine.invoke(null,0L,200L,1000000000L,2000000000L,8,100L,60.0)));
            out.println("PASS: installed HUD CPU usage and per-source-frame CPU time, removed INPUT, preserved field choices");
            Class<?> hud=Class.forName(ns+"HudConfig");
            Method recover=hud.getDeclaredMethod("recoverFps",File.class,int.class);
            recover.setAccessible(true);
            File tmpIni=new File(args[0],"port-test-fps.ini");
            try(java.io.PrintWriter config=new java.io.PrintWriter(tmpIni)){
                config.print("# preserve\nengine_fps=120\nfps_limit=120\nfps_limit=120\nshow_fps=1\n");
            }
            require(!(Boolean)recover.invoke(null,tmpIni,240));
            require((Boolean)recover.invoke(null,tmpIni,120));
            require(!(Boolean)recover.invoke(null,tmpIni,120));
            String configText=new String(java.nio.file.Files.readAllBytes(tmpIni.toPath()),"UTF-8");
            require(configText.contains("engine_fps=60") && configText.contains("fps_limit=60") &&
                configText.contains("show_fps=1") && configText.contains("# preserve") && !configText.contains("120"));
            require(tmpIni.delete());
            Class<?> fg=Class.forName(ns+"PerfHudMetrics$FrameRates");
            Method read=fg.getDeclaredMethod("read",File.class,long.class);
            Method hudText=fg.getDeclaredMethod("hud");
            read.setAccessible(true); hudText.setAccessible(true);
            File statsFile=new File(args[0],"port-rates.stats");
            try(java.io.PrintWriter stats=new java.io.PrintWriter(statsFile)) {
                stats.print("source_fps=60.0\npresented_fps=117.0\nmultiplier=2\n");
            }
            Object rates=read.invoke(null,statsFile,statsFile.lastModified()+500);
            require("60→117 L2×".equals(hudText.invoke(rates)));
            require(read.invoke(null,statsFile,statsFile.lastModified()+4000)==null);
            try(java.io.PrintWriter stats=new java.io.PrintWriter(statsFile)) {
                stats.print("source_fps=60.0\npresented_fps=116.0\nmultiplier=2\nengine=zerofg\nzero_pacer=1\n");
            }
            Object zrates=read.invoke(null,statsFile,statsFile.lastModified()+500);
            require("60→116 Z2×".equals(hudText.invoke(zrates)));
            Class<?> gpuTime=Class.forName(ns+"PerfHudMetrics$GpuTime");
            Constructor<?> gpuCtor=gpuTime.getDeclaredConstructor();
            gpuCtor.setAccessible(true);
            Object gpuSample=gpuCtor.newInstance();
            Method video=gpuTime.getDeclaredMethod("videoLine",String.class);
            Method compact=gpuTime.getDeclaredMethod("rateLabel",String.class,long.class,boolean.class);
            video.setAccessible(true); compact.setAccessible(true);
            video.invoke(gpuSample,"PORT_VIDEO 1280x720 1920x1080 sgsr1");
            require("60→116 Z2× G1".equals(compact.invoke(gpuSample,hudText.invoke(zrates),0L,true)));
            out.println("PASS: installed HUD reports measured ZeroFG frame counts with SGSR1");
            Method liteStatus=gpuTime.getDeclaredMethod("liteLine",String.class,long.class);
            liteStatus.setAccessible(true);
            video.invoke(gpuSample,"PORT_VIDEO 1280x720 1920x1080 fsr41");
            liteStatus.invoke(gpuSample,"PORT_LITE gpu 0 6910 0 245 qnn_dev_0x36b1",100L);
            require("60 F4G".equals(compact.invoke(gpuSample,"60",120L,true)));
            require("60 · 720p→1080p Lite GPU 6.9 ms".equals(compact.invoke(gpuSample,"60",120L,false)));
            video.invoke(gpuSample,"PORT_VIDEO 1280x720 1920x1080 sgsr1");
            require("60 G1".equals(compact.invoke(gpuSample,"60",125L,true)));
            video.invoke(gpuSample,"PORT_VIDEO 1280x720 1280x720 gsr2");
            require("60 G2".equals(compact.invoke(gpuSample,"60",130L,true)));
            out.println("PASS: installed HUD follows F4G to G1 to G2 with no stale Lite badge");
            liteStatus.invoke(gpuSample,"PORT_LITE spatial 2577 0 6 8 polyphase_3_2",135L);
            require("60 G2".equals(compact.invoke(gpuSample,"60",137L,true)));
            video.invoke(gpuSample,"PORT_VIDEO 1280x720 1920x1080 npu15");
            require("60 N15".equals(compact.invoke(gpuSample,"60",140L,true)));
            require("60 · 720p→1080p NPU 1.5× 2.6 ms".equals(compact.invoke(gpuSample,"60",140L,false)));
            video.invoke(gpuSample,"PORT_VIDEO 1280x720 1920x1080 sgsr1");
            require("60 G1".equals(compact.invoke(gpuSample,"60",150L,true)));
            out.println("PASS: installed DEX shows N15 only for consumed spatial results and drops N15 on G1");
            Method scalerStatus=gpuTime.getDeclaredMethod("scalerLine",String.class);
            Method drawerMode=gpuTime.getDeclaredMethod("drawerScaler");
            scalerStatus.setAccessible(true); drawerMode.setAccessible(true);
            scalerStatus.invoke(gpuSample,"PORT_SCALER requested=npu15 gsr2=0");
            scalerStatus.invoke(gpuSample,"PORT_QNN public_cdsprpc=unavailable");
            scalerStatus.invoke(gpuSample,"PORT_SR failed qnn_dev_0x36b1");
            liteStatus.invoke(gpuSample,"PORT_LITE error 0 0 0 0 qnn_dev_0x36b1",151L);
            require("NPU 1.5× → GSR 1 · FastRPC unavailable".equals(drawerMode.invoke(gpuSample)));
            require("60 · 720p→1080p SGSR1 · RPC!".equals(compact.invoke(gpuSample,"60",155L,false)));
            require("60 G1".equals(compact.invoke(gpuSample,"60",155L,true)));
            video.invoke(gpuSample,"PORT_VIDEO 1280x720 1920x1080 npu15");
            require("60 N15".equals(compact.invoke(gpuSample,"60",160L,true)));
            require("NPU 1.5×".equals(drawerMode.invoke(gpuSample)));
            out.println("PASS: installed DEX distinguishes actual NPU frames from FastRPC failure and GSR fallback");
            require(statsFile.delete());
            Class<?> meter=Class.forName(ns+"PerfHudMetrics$Discharge");
            Constructor<?> meterCtor=meter.getDeclaredConstructor();
            Method record=meter.getDeclaredMethod("reading",long.class,boolean.class,int.class,int.class,int.class,long.class,long.class);
            meterCtor.setAccessible(true); record.setAccessible(true);
            Object power=meterCtor.newInstance();
            require("≈4.8 W".equals(record.invoke(power,0L,true,4000,1200000,0,0L,0L)));
            require("≈6.0 W".equals(record.invoke(power,1000L,true,4000000,0,-1500000,0L,0L)));
            require("—".equals(record.invoke(power,2000L,true,4000,0,0,0L,0L)));
            out.println("PASS: installed 0.62 DEX FPS recovery, bounded LSFG 4, measured and stale FG data, battery watts");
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
            out.println("PASS: installed 0.62 DEX, 5000 stick changes to 1 task, A/B ordering, 32-event limit and disconnect");
        } else {require(args[1].equals("0.61"));}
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
