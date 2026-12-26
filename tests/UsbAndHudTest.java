package ro.cobrabm.fexdroid;
import java.util.Arrays;
import java.io.StringWriter;
import java.io.PrintWriter;

final class UsbAndHudTest {
    public static void main(String[] args) throws Exception {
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
        assert PerfHudMetrics.gpuDevice("/dev/kgsl-3d0") && PerfHudMetrics.gpuDevice("/dev/dri/renderD128");
        assert !PerfHudMetrics.gpuDevice("/dev/input/event1");
        assert PerfHudMetrics.EngineTime.read(new java.io.BufferedReader(
            new java.io.StringReader("pos: 0\nkgsl-memory: 1024\n")))==null;
        var timing = new PerfHudMetrics.GpuTime();
        timing.videoLine("PORT_VIDEO 1280x720 1920x1080 fsr41");
        assert !timing.videoText(500).contains("HTP");
        timing.liteLine("PORT_LITE loading 0 0 0 0",500);
        assert !timing.videoText(501).contains("HTP");
        timing.liteLine("PORT_LITE npu 1234 0 0 25",510);
        assert !timing.videoText(511).contains("HTP");
        timing.liteLine("PORT_LITE npu 2540 0 2 25",550);
        assert timing.videoText(551).equals("720p→1080p HTP 2.5 ms");
        assert !timing.videoText(9000).contains("HTP");
        timing.liteLine("PORT_LITE gpu 0 3200 2 26",9100);
        assert timing.videoText(9101).endsWith("Lite GPU");
        timing.liteLine("PORT_LITE npu -1 0 not_a_number 27",9200);
        assert !timing.videoText(9201).contains("HTP");
        timing.videoLine("PORT_VIDEO 1280x720 1920x1080 fsr1");
        assert "720p→1080p FSR1".equals(timing.video);
        timing.videoLine("PORT_VIDEO 960x540 1280x720 sgsr1");
        assert "540p→720p SGSR1".equals(timing.video);
        timing.videoLine("PORT_VIDEO 1600x900 1920x1080 off");
        assert "900p".equals(timing.video);
        timing.videoLine("PORT_VIDEO 0x0 0x0 ???");
        assert timing.video.isEmpty();
        String sample = "UB2_COST_SUMMARY color1_ms=6.0 color2_ms=6.0 depth1_ms=1.0 depth2_ms=1.0 gap_ms=4.0 other_ms=1.4 skipped=0 failed=0 saturated=0";
        assert timing.reading(5)==null;
        timing.accept(sample,1000);
        assert "15.4 ms".equals(timing.reading(1001));
        assert timing.reading(999)==null && timing.reading(13001)==null;
        timing.accept(sample.replace("1.4","5.6"),20000);
        assert "19.6 ms".equals(timing.reading(21000));
        for (String invalid : new String[]{"NaN","Infinity","-5","1001","xyz",""}) {
            timing.accept(sample.replace("1.4",invalid),23000);
            assert timing.reading(23000)==null;
        }
        for (String invalid : new String[]{sample.replace("failed=0","failed=1"),
                sample.replace("depth1_ms=","missing="),sample+" color1_ms=6.0",
                sample.replace("saturated=0","saturated=1")}) {
            timing.accept(sample,24000);
            timing.accept(invalid,25000);
            assert timing.reading(25000)==null;
        }
        assert PerfHudMetrics.clockIsMhz("/sys/kernel/gpu/gpu_clock");
        assert !PerfHudMetrics.clockIsMhz("/sys/class/kgsl/kgsl-3d0/gpuclk");
        System.out.println("PASS: sampled GPU milliseconds exclude queue gaps, reject stale or invalid samples");
        assert PerfHudMetrics.rendererName("Adreno (TM) 830").equals("Adreno 830");
        assert PerfHudMetrics.rendererName("ANGLE (Qualcomm, Adreno(TM) 840, GLES)").equals("Adreno 840");
        assert PerfHudMetrics.rendererName("Mali-G720 MP12").equals("Mali-G720 MP12");
        assert PerfHudMetrics.rendererName(null).isEmpty();
        assert PerfHudMetrics.gpuLine("Adreno 830",null,"-").equals("Adreno 830");
        assert PerfHudMetrics.gpuLine("",null,"-").equals("-");
        assert PerfHudMetrics.gpuLine("Adreno 830","42%","-").equals("Adreno 830   42%");
        assert PerfHudMetrics.gpuLine("","800 MHz","-").equals("800 MHz");
        System.out.println("PASS: renderer identity with missing, denied and working GPU counters");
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
        long gib=1L<<30;
        assert PerfHudMetrics.memory(16*gib,6*gib,false).equals("63%  10.0/16.0 GiB");
        assert PerfHudMetrics.memory(8*gib,2*gib,true).equals("75%");
        assert PerfHudMetrics.memory(0,0,true).equals("—");
        assert PerfHudMetrics.memory(8,9,false).equals("—");
        assert PerfHudMetrics.memory(8,-1,true).equals("—");
        assert PerfHudMetrics.batteryTemperature(376).equals("37.6°C");
        assert PerfHudMetrics.batteryTemperature(-25).equals("-2.5°C");
        assert PerfHudMetrics.batteryTemperature(Integer.MIN_VALUE).equals("—");
        assert PerfHudMetrics.power(-1200000,4000,false,false,"USB","CHG").equals("≈4.8 W");
        assert PerfHudMetrics.power(-2500000,3980,false,false,"USB","CHG").equals("≈10.0 W");
        assert PerfHudMetrics.power(-1000000,4111,true,false,"USB","CHG").equals("USB");
        assert PerfHudMetrics.power(1400000,4100,true,true,"USB","CHG").equals("CHG");
        for (int bad : new int[]{Integer.MIN_VALUE,0,1270000,-2000,Integer.MIN_VALUE+1})
            assert PerfHudMetrics.power(bad,3800,false,false,"USB","CHG").equals("—");
        assert PerfHudMetrics.power(-1000000,0,false,false,"USB","CHG").equals("—");
        assert PerfHudMetrics.processCpuUsage(100,300,1_000_000_000L,2_000_000_000L,8)==25;
        System.out.println("PASS: RAM, CPU time, battery temperature, watts, charging, external and missing data");
        PerfHudMetrics.Discharge meter=new PerfHudMetrics.Discharge();
        assert meter.reading(0,true,4000,1200000,0,0,0).equals("≈4.8 W");
        assert meter.reading(1000,false,4000,1200000,0,0,0).equals("—");
        assert meter.reading(2000,true,4000000,Integer.MIN_VALUE,-1500000,0,0).equals("≈6.0 W");
        assert meter.reading(3000,true,4000,0,0,60000000,0).equals("…");
        assert meter.reading(4000,true,4000,0,0,59000000,0).equals("…");
        assert meter.reading(14000,true,4000,0,0,39000000,0).equals("≈7.2 W");
        assert meter.source.equals("energy_delta");
        assert meter.reading(15000,true,4000,0,0,60000000,0).equals("…");
        meter.reset();
        assert meter.reading(0,true,4000,0,0,0,8000000).equals("…");
        assert meter.reading(1000,true,4000,0,0,0,7999000).equals("…");
        assert meter.reading(11000,true,4000,0,0,0,7994000).equals("≈7.2 W");
        assert meter.source.equals("charge_delta");
        assert meter.reading(30000,true,4000,0,0,0,7994000).equals("…");
        assert PerfHudMetrics.gpuBusyRatio("130 100")==-1;
        assert PerfHudMetrics.gpuBusyRatio("-10 100")==-1;
        assert PerfHudMetrics.gpuPercent("39@900000000Hz")==39;
        String fd="drm-driver: msm\ndrm-client-id: 7\ndrm-engine-gpu: ";
        PerfHudMetrics.EngineTime first=PerfHudMetrics.EngineTime.read(
            new java.io.BufferedReader(new java.io.StringReader(fd+"100 ns\n")));
        PerfHudMetrics.EngineTime last=PerfHudMetrics.EngineTime.read(
            new java.io.BufferedReader(new java.io.StringReader(fd+"40000100 ns\n")));
        assert last.usage(first,100000000)==40;
        assert first.usage(last,100000000)==-1;
        assert last.usage(new PerfHudMetrics.EngineTime("other",0,1),100000000)==-1;
        System.out.println("PASS: Android discharge current, energy and charge windows, KGSL and per-client DRM");
        assert FpsSelection.queuedFrames(60,2,119.88f,true)==2;
        assert FpsSelection.queuedFrames(60,0,165,true)==2;
        assert FpsSelection.queuedFrames(60,2,90,true)==1;
        assert FpsSelection.queuedFrames(30,2,120,true)==1;
        assert FpsSelection.queuedFrames(60,2,120,false)==1;
        assert FpsSelection.queuedFrames(60,4,165,true)==1;
        assert FpsSelection.outputTarget(30,2)==60 && FpsSelection.outputTarget(60,2)==120;
        assert FpsSelection.outputTarget(30,4)==120 && FpsSelection.outputTarget(60,0)==60;
        assert FpsSelection.rejected("ValueError: FPS: requested 120 FPS but the regional 120 FPS patch was not validated; select 60 FPS or a compatible game revision")==120;
        assert FpsSelection.rejected("FPS: requested 240 FPS but the regional 240 FPS patch was not validated")==240;
        assert FpsSelection.rejected("ValueError: FPS: requested 60 FPS but the regional 120 FPS patch was not validated")==0;
        assert FpsSelection.rejected("FPS policy: selected=120 engine=120")==0;
        assert FpsSelection.rejected("UB2_GAME_EXIT code=23")==0;
        java.io.File stats=java.io.File.createTempFile("framegen",".stats");
        try {
            java.nio.file.Files.writeString(stats.toPath(),"source_fps=32.9\npresented_fps=65.8\nmultiplier=2\n");
            PerfHudMetrics.FrameRates fg=PerfHudMetrics.FrameRates.read(stats,stats.lastModified()+100);
            assert fg.hud().equals("33+33→66 LSFG 2x") && fg.generated==fg.source;
            assert PerfHudMetrics.FrameRates.read(stats,stats.lastModified()+3501)==null;
            java.nio.file.Files.writeString(stats.toPath(),"source_fps=30\npresented_fps=48\nmultiplier=4\n");
            assert PerfHudMetrics.FrameRates.read(stats,stats.lastModified()).hud().equals("30+18→48 LSFG 4x");
            for (String raw:new String[]{"NaN","Infinity","-1","0","20","131","missing"}) {
                java.nio.file.Files.writeString(stats.toPath(),"source_fps=30\npresented_fps="+raw+"\nmultiplier=4\n");
                assert PerfHudMetrics.FrameRates.read(stats,stats.lastModified())==null;
            }
        } finally { stats.delete(); }
        System.out.println("PASS: regional FPS failure detection, display hints, measured FG, partial output and stale samples");
        FrameWatch watch=new FrameWatch();
        assert watch.sample(0,0)==null;
        assert watch.sample(6000,0)==null;
        watch.reset();
        assert watch.sample(9000,330)==null;
        assert watch.sample(12000,330)==null;
        assert watch.sample(13000,330).startsWith("unchanged-frames");
        assert watch.sample(14500,330)==null;
        assert watch.sample(15000,336).startsWith("frames-resumed");
        assert watch.sample(20000,354).startsWith("poll-gap");
        watch.reset();
        assert watch.sample(35000,354)==null;
        System.out.println("PASS: foreground frame gaps, reporting once and resume");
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
