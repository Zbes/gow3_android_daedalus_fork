package ro.cobrabm.fexdroid;

import android.content.Context;
import com.gow3.android.R;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.view.MotionEvent;
import android.view.View;



import java.io.File;

/** One horizontal strip. All OS reads and sample formatting run on a
 * low-priority worker. Drawing, pointer handling and layout run on the UI thread.
 */
final class PerfHudOverlay extends View {
    /** 采样周期（约 1 秒，spec「按固定周期刷新」）。 */
    private static final long TICK_MS = 1000L;
    /** GPU 全部候选不可读后，每隔这么多 tick 重新发现一次节点（spec「恢复后还原显示」）。 */
    private static final int GPU_REDISCOVER_TICKS = 30;
    /** 游戏进程扫描的节流周期（tick 数）：pid 失效后才重新扫 /proc。 */
    private static final int GAME_PID_RESCAN_TICKS = 10;
    /** HUD 距屏幕边缘的默认留白与默认停靠边距（dp）。 */
    private static final float MARGIN_DP = 8f;

    private final float marginPx;
    private final ActivityManager memory;
    private final ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
    private final BatteryManager battery;
    private final IntentFilter batteryState=new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    private long nextMemory;
    private String memoryLong="—",memoryShort="—",temperature="—",drawPower="—";

    private final Paint pBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint pSep = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final float cornerPx;
    private final String[] captions;
    private final String[] readings={"—","—","—","—","—","—"};
    private final float[] columns=new float[6];
    private volatile int fields=HudFields.ALL;
    private float scale=1f, graphWidth, space;
    private String compactMemory="—",compactGpu="—",compactFps="—";
    /** 最近一次绘制出的 HUD 矩形（视图坐标系）：触摸命中与拖动夹紧都用它。 */
    private final RectF hudRect = new RectF();

    // ---- 采样快照：采样线程写、主线程读，volatile 保证可见性（design D6，不持锁绘制） ----
    private volatile int snapFps = 0;
    // 帧生成双帧率段（null = 未生效，显示单一帧率）。
    private volatile String snapFpsSegment;
    private volatile String snapGpu, snapCpu; // null = N/A（首轮差分或计数不可读）

    // ---- 采样状态（仅采样线程访问） ----
    private HandlerThread sampler;
    private Handler samplerHandler, uiHandler;
    private volatile boolean running;
    private long lastFrames = -1;      // -1 = 首帧未知，diffFrames 按 0 处理
    private final int cores = Runtime.getRuntime().availableProcessors();
    private double sourceFrames;
    private final long ticksPerSecond = clockTicks();
    private int sampledPid = -1;
    private static long clockTicks() {
        try { return android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK); }
        catch (RuntimeException unavailable) { return -1; }
    }
    private long[] prevCpuSys;
    private long prevGameTicks = -1, prevGameNanos;
    private int gamePid = -1, gamePidScanCooldown;
    // GPU 节点发现状态：null = 尚未发现
    private volatile String[] gpuPaths;
    private int gpuFailures;
    private String clockPath;
    private volatile boolean noHeadroom;
    private long nextHeadroom;
    private String lastHeadroom;
    private long lastSampleNanos;
    private volatile String renderer="";
    private long nextRendererAttempt;
    private final int[] history=new int[30];
    private int samples, cursor;
    private final android.graphics.Path trace=new android.graphics.Path();
    private final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint number=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint label=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);

    // ---- 拖动状态（仅主线程访问） ----
    private TouchControllerOverlay touchControls;
    void avoidControls(TouchControllerOverlay controls) {
        touchControls=controls; controls.onGeometryChanged(this::invalidate); invalidate();
    }
    private float hudX, hudY;          // Position is derived from the anchor and actual measured HUD size.
    private final float density = getResources().getDisplayMetrics().density;
    private int anchor = 4, vertical = 0;
    private boolean dragging;
    private float grabDx, grabDy;

    /** GPU 候选注入点：生产用默认清单+扫描根，宿主单测注入临时目录。 */
    private String[] gpuStaticPaths = PerfHudMetrics.DEFAULT_GPU_PATHS;
    private String[] gpuScanRoots = PerfHudMetrics.SCAN_ROOTS;

    private final Context context;

    PerfHudOverlay(Context context) {
        super(context);
        this.context = context;
        memory=context.getSystemService(ActivityManager.class);
        battery=context.getSystemService(BatteryManager.class);
        marginPx=MARGIN_DP*density;
        cornerPx=7*density;
        captions=new String[]{"FPS","CPU","GPU","RAM",context.getString(R.string.hud_battery),
            context.getString(R.string.hud_power)};
        Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
        number.setTextSize(17*density);
        number.setTypeface(medium);
        number.setColor(0xff7bffcf);
        label.setTextSize(11*density);
        label.setTypeface(medium);
        label.setColor(0xff8cdeff);
        line.setColor(0xff6ff5d0);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeWidth(1.5f*density);
        pBg.setColor(0xe6071b38);
        pText.setTypeface(medium);
        pText.setTextSize(14*density);
        pText.setColor(0xfff5fbff);
        pSep.setColor(0x5684caff);
        uiHandler = new Handler(Looper.getMainLooper());
        setElevation(density * 2f); // 盖在 SurfaceView 之上，仍低于抽屉（drawer 有 16dp elevation）
    }

    /** 开关 HUD 并同步采样线程的启停；GameActivity 抽屉行与启动恢复都走这里。 */
    void setActive(boolean on) {
        setVisibility(on ? VISIBLE : GONE);
        if (!on) {
            if(touchControls!=null) touchControls.reserveHud(0,0,0,0);
            // Disabling must stop the worker: otherwise the next toggle-on has
            // a non-null sampler with no tick scheduled and the HUD freezes.
            release();
        } else {
            running = true;
            if (sampler == null) startSampling();
        }
    }

    private void startSampling() {
        sampler = new HandlerThread("perf-hud", Process.THREAD_PRIORITY_BACKGROUND);
        sampler.start();
        samplerHandler = new Handler(sampler.getLooper());
        samples=cursor=0;
        samplerHandler.post(() -> {
            lastSampleNanos=0; lastFrames=-1; nextMemory=0;
            discharge.reset(); latestPower=null; resetEngine(); nextEngineScan=0;
            noHeadroom=false; nextHeadroom=0; lastHeadroom=null; gpuPaths=null;
            prevCpuSys=null; prevGameTicks=-1;
            tick();
        });
    }

    /** 停止采样并退出采样线程；Activity 销毁时必须调用（spec「退出游戏停止采样」）。 */
    void release() {
        running = false;
        if (sampler != null) {
            sampler.quitSafely();
            sampler = null;
            samplerHandler = null;
        }
        uiHandler.removeCallbacksAndMessages(null);
    }

    /** 一次采样 tick：读帧计数器做 FPS 差分、读 GPU/CPU 计数，然后回主线程重绘。 */
    private void tick() {
        Handler owner=samplerHandler;
        if (running && owner!=null && owner.getLooper()==Looper.myLooper()) {
            final int mask=fields;
            if (HudFields.selected(mask,HudFields.FPS | HudFields.CPU)) {
                try { sampleFps(); } catch (RuntimeException | LinkageError unavailable) {
                    sourceFrames=0; lastSampleNanos=0; lastFrames=-1; snapFps=0; snapFpsSegment=null;
                }
            } else {
                lastSampleNanos=0; lastFrames=-1; snapFps=0; snapFpsSegment=null;
            }
            if (HudFields.selected(mask,HudFields.CPU)) {
                try { sampleCpu(); } catch (RuntimeException ignored) { prevGameTicks=-1; snapCpu=null; }
            } else {
                prevCpuSys=null; prevGameTicks=-1; snapCpu=null;
            }
            if (HudFields.selected(mask,HudFields.GPU)) {
                try { sampleGpu(); } catch (RuntimeException ignored) { snapGpu=null; }
            } else {
                lastEngine=null; lastEngineTick=0; snapGpu=null; gpuSource="off";
            }
            try { sampleDevice(mask); } catch (RuntimeException unavailable) { drawPower="—"; }
            if (running && owner==samplerHandler) {
                final int sample=snapFps;
                final boolean valid=lastSampleNanos>0 && sample>0;
                boolean showFps=HudFields.selected(mask,HudFields.FPS);
                String base=!showFps ? "—" : snapFpsSegment!=null ? snapFpsSegment : String.valueOf(sample);
                PerfHudMetrics.GpuTime timing=showFps ? gpuTime : null;
                long now=SystemClock.elapsedRealtime();
                String shortRate=timing==null ? base : timing.rateLabel(base,now,true);
                String rate=timing!=null && snapFpsSegment==null ? timing.rateLabel(base,now,false) : shortRate;
                String cpu=cpuText(), gpu=HudFields.selected(mask,HudFields.GPU) ? gpuText() : "—";
                String shortGpu=snapGpu!=null ? snapGpu : gpu;
                String ram=memoryLong,brief=memoryShort,temp=temperature,power=drawPower;
                uiHandler.post(() -> {
                    if (!running || owner!=samplerHandler || mask!=fields) return;
                    readings[0]=rate; readings[1]=cpu; readings[2]=gpu;
                    readings[3]=ram; readings[4]=temp; readings[5]=power;
                    compactMemory=brief; compactGpu=shortGpu; compactFps=shortRate;
                    if (HudFields.graph(mask) && (valid || samples>0)) {
                        history[cursor]=Math.max(0,sample);
                        cursor=(cursor+1)%history.length;
                        samples=Math.min(samples+1,history.length);
                    }
                    invalidate();
                });
                owner.postDelayed(this::tick, TICK_MS);
            }
        }
    }

    private final PerfHudMetrics.Discharge discharge=new PerfHudMetrics.Discharge();
    private int batteryInt(int code) {
        try { return battery==null ? Integer.MIN_VALUE : battery.getIntProperty(code); }
        catch (RuntimeException unavailable) { return Integer.MIN_VALUE; }
    }
    private long batteryEnergy() {
        try { return battery==null ? Long.MIN_VALUE : battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER); }
        catch (RuntimeException unavailable) { return Long.MIN_VALUE; }
    }

    // Linux power_supply reports voltage in microvolts and current in microamps.
    private static int powerSupply(String name,boolean voltage) {
        for (String supply:new String[]{"battery","bms"}) {
            String v=PerfHudMetrics.readFirstLine("/sys/class/power_supply/"+supply+"/"+name);
            if (v==null) continue;
            try {
                int value=Integer.parseInt(v);
                if (voltage) {
                    int mv=PerfHudMetrics.voltageMv(value);
                    if (mv>0) return mv;
                } else if (value!=Integer.MIN_VALUE && Math.abs(value)>10000) return value;
            } catch (NumberFormatException ignored) {}
        }
        return Integer.MIN_VALUE;
    }

    private volatile PowerSample latestPower;
    private volatile String gpuSource="none";
    private volatile PerfHudMetrics.GpuTime gpuTime;

    String drawerScaler() {
        PerfHudMetrics.GpuTime timing = gpuTime;
        return timing == null ? "" : timing.drawerScaler();
    }

    synchronized void setGameTiming(PerfHudMetrics.GpuTime timing) {
        gpuTime = timing;
    }

    synchronized void finishGameTiming(PerfHudMetrics.GpuTime timing) {
        if (gpuTime == timing) gpuTime = null;
    }
    private static final class PowerSample {
        final long at;
        int plugged=-1,status=BatteryManager.BATTERY_STATUS_UNKNOWN,mv=-1;
        int ua=Integer.MIN_VALUE,avg=Integer.MIN_VALUE,uah=Integer.MIN_VALUE;
        long nwh=Long.MIN_VALUE;
        String source="no_battery_data",power="—";
        PowerSample(long now) { at=now; }
    }

    // Called on GameActivity's serial worker. Reuse the HUD reading when
    // available, otherwise read only the battery without starting the HUD.
    private final PerfHudMetrics.Discharge logMeter=new PerfHudMetrics.Discharge();
    private long logSession;
    void logSensors(String meta,long session) {
        File logs=new File(context.getFilesDir(),"gow3port/logs");
        if (!logs.isDirectory()) return;
        long now=SystemClock.elapsedRealtime();
        if (session!=logSession) { logSession=session; logMeter.reset(); }
        boolean shown=running;
        PowerSample p=shown && HudFields.selected(fields,HudFields.POWER) ? latestPower : null;
        if (p==null || now-p.at>1500) {
            p=sampleBattery(now,false,true,logMeter);
        } else logMeter.reset();
        String[] paths=gpuPaths;
        try {
            PerfHudMetrics.SensorLog.append(logs,"timeMs="+System.currentTimeMillis()+" sdk="+android.os.Build.VERSION.SDK_INT+
                " gpuSource="+(shown ? gpuSource : "off")+" gpu="+(shown ? gpuText() : "—")+
                " cpu="+(shown ? cpuText() : "—")+" readableGpuNodes="+(shown && paths!=null ? paths.length : 0)+
                " engineCounters="+(shown && engineInfo!=null)+" gpuHeadroomDisabled="+(shown && noHeadroom)+
                " status="+p.status+" plugged="+p.plugged+" mV="+p.mv+" nowUA="+p.ua+" averageUA="+p.avg+
                " energyCounter="+(p.nwh>0)+" chargeCounter="+(p.uah>0)+
                " powerSource="+p.source+" power="+p.power+meta+" hud="+shown+" ageMs="+Math.max(0,now-p.at));
        } catch (java.io.IOException | SecurityException ignored) {}
    }

    private void sampleDevice(int mask) {
        long now=SystemClock.elapsedRealtime();
        if (!HudFields.selected(mask,HudFields.RAM)) {
            nextMemory=0; memoryLong=memoryShort="—";
        } else if (now>=nextMemory) {
            nextMemory=now+3000;
            try {
                memory.getMemoryInfo(info);
                memoryLong=PerfHudMetrics.memory(info.totalMem,info.availMem,false);
                memoryShort=PerfHudMetrics.memory(info.totalMem,info.availMem,true);
            } catch (RuntimeException ignored) { memoryLong=memoryShort="—"; }
        }
        temperature=drawPower="—";
        boolean readTemp=HudFields.selected(mask,HudFields.TEMP);
        boolean readPower=HudFields.selected(mask,HudFields.POWER);
        if (!readPower) {
            latestPower=null;
            discharge.reset();
            if (!readTemp) return;
        }
        PowerSample sample=sampleBattery(now,readTemp,readPower,discharge);
        if (readPower) {
            drawPower=sample.power;
            latestPower=sample;
        }
    }

    private PowerSample sampleBattery(long now,boolean readTemp,boolean readPower,PerfHudMetrics.Discharge discharge) {
        PowerSample p=new PowerSample(now);
        try {
            Intent state=context.registerReceiver(null,batteryState);
            if (state==null || !state.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)) {
                discharge.reset(); return p;
            }
            if (readTemp) temperature=PerfHudMetrics.batteryTemperature(state.getIntExtra(
                BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE));
            if (!readPower) return p;
            p.plugged=state.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1);
            p.status=state.getIntExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_UNKNOWN);
            if (p.plugged<0) { discharge.reset(); return p; }
            if (p.plugged!=0 || p.status==BatteryManager.BATTERY_STATUS_CHARGING) {
                discharge.reset();
                p.source="external";
                p.power=context.getString(p.status==BatteryManager.BATTERY_STATUS_CHARGING ?
                        R.string.hud_charging:R.string.hud_connected);
                return p;
            }
            boolean draining=p.status==BatteryManager.BATTERY_STATUS_DISCHARGING;
            p.mv=PerfHudMetrics.voltageMv(state.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1));
            if (p.mv<0) p.mv=powerSupply("voltage_now",true);
            p.ua=batteryInt(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            if (Double.isNaN(PerfHudMetrics.measuredWatts(p.ua,p.mv,draining))) {
                p.avg=batteryInt(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
                if (Double.isNaN(PerfHudMetrics.measuredWatts(p.avg,p.mv,draining))) {
                    int raw=powerSupply("current_now",false);
                    if (!Double.isNaN(PerfHudMetrics.measuredWatts(raw,p.mv,draining))) p.ua=raw;
                    else {
                        p.nwh=batteryEnergy();
                        p.uah=batteryInt(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                    }
                }
            }
            p.power=discharge.reading(now,draining,p.mv,p.ua,p.avg,p.nwh,p.uah);
            p.source=discharge.source;
        } catch (RuntimeException ignored) { discharge.reset(); }
        return p;
    }

    private void sampleFps() {
        long timestamp=System.nanoTime(), elapsed=timestamp-lastSampleNanos;
        lastSampleNanos=timestamp;
        long now=Gow3Present.framesIfLoaded();
        int delta=PerfHudMetrics.diffFrames(lastFrames, now);
        snapFps=elapsed>0 && lastFrames>=0 ? (int)Math.round(delta*1e9/elapsed) : 0;
        lastFrames=now;
        android.content.SharedPreferences prefs=context.getSharedPreferences("gow3",android.content.Context.MODE_PRIVATE);
        int requested=prefs.getInt("framegen_multiplier",0);
        PerfHudMetrics.FrameRates fg=PerfHudMetrics.FrameRates.read(
            new File(context.getFilesDir(),"gow3port/framegen.stats"),System.currentTimeMillis());
        boolean zero=prefs.getBoolean("port_zerofg",false);
        sourceFrames=PerfHudMetrics.sourceFrames(requested,zero,fg,delta,elapsed);
        if (fg!=null && fg.matches(requested,zero)) {
            snapFps=Math.round(fg.output);
            snapFpsSegment=fg.hud();
        } else {
            // A requested multiplier by itself says nothing about generation.
            snapFpsSegment=requested>=2 ? snapFps+" FG —" : null;
        }
    }

    private void sampleCpu() {
        int pid = findGamePid();
        long[] f = pid > 0 && ticksPerSecond > 0
                ? PerfHudMetrics.procStatFields(PerfHudMetrics.readFirstLine("/proc/" + pid + "/stat"))
                : null;
        if (f != null) {
            prevCpuSys = null;
            snapCpu = PerfHudMetrics.gameCpuLine(sampledPid == pid ? prevGameTicks : -1, f[1],
                    prevGameNanos, lastSampleNanos, cores, ticksPerSecond, sourceFrames);
            sampledPid = pid;
            prevGameTicks = f[1];
            prevGameNanos = lastSampleNanos;
            return;
        }
        prevGameTicks = -1;
        sampledPid = -1;
        // Never pair system utilization or frequency with per-game CPU time.
        long[] sys = PerfHudMetrics.cpuTotals(PerfHudMetrics.readFirstLine("/proc/stat"));
        int usage = sys != null ? PerfHudMetrics.cpuUsage(prevCpuSys, sys) :
                PerfHudMetrics.cpuFreqLoad(
                        readFreqs("/sys/devices/system/cpu/cpu%d/cpufreq/scaling_cur_freq"),
                        readFreqs("/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq"));
        prevCpuSys = sys;
        snapCpu = usage >= 0 ? (sys != null ? "SYS " : "CLK ") + usage + "%" : null;
    }

    /** 逐核读一个 cpufreq 文件；读不到的核记 0，cpuFreqLoad 会自动跳过。 */
    private long[] readFreqs(String pattern) {
        long[] out = new long[cores];
        for (int i = 0; i < cores; i++) {
            String text = PerfHudMetrics.readFirstLine(String.format(java.util.Locale.US, pattern, i));
            if (text != null) {
                try { out[i] = Long.parseLong(text.trim().split("\\s+")[0]); }
                catch (NumberFormatException ignored) {}
            }
        }
        return out;
    }

    /**
     * 在 /proc 里发现游戏子进程：comm 匹配 {@link PerfHudMetrics#GAME_COMM}
     * （game 是 launcher 的同 uid 子进程，stat 恒可读；exec 前后的 sh 包装也
     * 不影响 comm 匹配）。缓存命中后只在进程消失时重扫，扫描按 tick 节流。
     */
    private int findGamePid() {
        if (gamePid > 0 && PerfHudMetrics.GAME_COMM.equals(
                PerfHudMetrics.procComm(PerfHudMetrics.readFirstLine("/proc/" + gamePid + "/stat")))) {
            return gamePid; // 缓存仍有效
        }
        gamePid = -1;
        if (gamePidScanCooldown > 0) { gamePidScanCooldown--; return -1; }
        gamePidScanCooldown = GAME_PID_RESCAN_TICKS;
        File[] dirs = new File("/proc").listFiles(d -> {
            String n = d.getName();
            return !n.isEmpty() && Character.isDigit(n.charAt(0));
        });
        if (dirs != null) {
            for (File dir : dirs) {
                String line = PerfHudMetrics.readFirstLine(new File(dir, "stat").getPath());
                if (!PerfHudMetrics.GAME_COMM.equals(PerfHudMetrics.procComm(line))) continue;
                long[] f = PerfHudMetrics.procStatFields(line);
                if (f==null) continue;
                // run-bionic.sh can remain the game's parent until the probe exits.
                boolean ours=f[0]==Process.myPid();
                if (!ours && f[0]>1) {
                    long[] shell=PerfHudMetrics.procStatFields(
                        PerfHudMetrics.readFirstLine("/proc/"+f[0]+"/stat"));
                    ours=shell!=null && shell[0]==Process.myPid();
                }
                if (ours) { gamePid = Integer.parseInt(dir.getName()); break; }
            }
        }
        return gamePid;
    }

    /**
     * GPU：节点发现一次固定使用；全部候选连续 GPU_REDISCOVER_TICKS 个 tick 读不到时
     * 重新发现，满足「计数来源恢复后恢复显示」。
     */
    private volatile String engineInfo;
    private int enginePid=-1;
    private long lastEngineTick,nextEngineScan;
    private PerfHudMetrics.EngineTime lastEngine;
    private void resetEngine() {
        engineInfo=null; enginePid=-1; lastEngine=null; lastEngineTick=0;
    }

    private static PerfHudMetrics.EngineTime readEngine(String path) {
        try (java.io.BufferedReader in=new java.io.BufferedReader(new java.io.FileReader(path))) {
            return PerfHudMetrics.EngineTime.read(in);
        } catch (java.io.IOException | RuntimeException unavailable) { return null; }
    }

    private int sampleGameEngine(long now) {
        if (engineInfo==null && now<nextEngineScan) return -1;
        int pid=findGamePid();
        if (pid!=enginePid) resetEngine();
        if (engineInfo==null) {
            nextEngineScan=now+30000;
            if (pid<=0) return -1;
            enginePid=pid; // Remember a negative probe only for this game process.
            String base="/proc/"+pid;
            File[] files=new File(base+"/fd").listFiles();
            if (files==null) return -1;
            int checked=0;
            for (File file:files) {
                if (++checked>256) break;
                String device;
                try { device=android.system.Os.readlink(file.getPath()); }
                catch (android.system.ErrnoException | SecurityException denied) { continue; }
                // Inspect KGSL only if it exports the full, identifiable DRM engine schema.
                if (!PerfHudMetrics.gpuDevice(device)) continue;
                String path=base+"/fdinfo/"+file.getName();
                PerfHudMetrics.EngineTime first=readEngine(path);
                if (first==null) continue;
                engineInfo=path; enginePid=pid; lastEngine=first; lastEngineTick=System.nanoTime();
                break;
            }
            return -1;
        }
        PerfHudMetrics.EngineTime value=readEngine(engineInfo);
        if (value==null) { resetEngine(); return -1; }
        long tick=System.nanoTime();
        int percent=value.usage(lastEngine,tick-lastEngineTick);
        lastEngine=value;
        lastEngineTick=tick;
        return percent;
    }

    private void sampleGpu() {
        gpuSource="unavailable";
        long tick=android.os.SystemClock.elapsedRealtime();
        if (renderer.isEmpty() && tick>=nextRendererAttempt) {
            nextRendererAttempt=tick+60000;
            renderer=GpuDriverManager.displayRenderer();
        }
        PerfHudMetrics.GpuTime cached=gpuTime;
        if (cached!=null && gpuPaths!=null) {
            String ms=cached.duringProbeBackoff(tick, gpuPaths.length==0 && engineInfo==null,
                enginePid,gamePid,gpuFailures,4*GPU_REDISCOVER_TICKS);
            if (ms!=null) {
                ++gpuFailures;
                gpuSource="vulkan_frame_ms";
                snapGpu=ms;
                return;
            }
        }
        if (gpuPaths==null || gpuFailures>=GPU_REDISCOVER_TICKS) {
            gpuFailures=0;
            gpuPaths=PerfHudMetrics.discoverGpuPaths(gpuStaticPaths,gpuScanRoots);
            clockPath=null;
            for (String path:PerfHudMetrics.GPU_CLOCK_HZ) {
                if (PerfHudMetrics.clockMhz(PerfHudMetrics.readFirstLine(path),PerfHudMetrics.clockIsMhz(path))>0) {
                    clockPath=path;
                    break;
                }
            }
            if (gpuPaths.length==0) {
                for (String path:gpuStaticPaths) {
                    int value=readGpuSample(path);
                    if (value>=0) {
                        gpuPaths=new String[]{path};
                        gpuSource=path;
                        snapGpu=value+"%";
                        return;
                    }
                }
            }
        }
        for (String path:gpuPaths) {
            int usage=readGpuSample(path);
            if (usage>=0) {
                gpuSource=path;
                snapGpu=usage+"%";
                gpuFailures=0;
                return;
            }
        }
        gpuFailures++;
        try {
            int gameUsage=sampleGameEngine(tick);
            if (gameUsage>=0) {
                gpuSource="game_drm_engine"; snapGpu="GAME "+gameUsage+"%";
                return;
            }
        } catch (RuntimeException unavailable) { resetEngine(); nextEngineScan=tick+30000; }
        // Prefer measured busy counters, then the game's sampled Vulkan duration.
        PerfHudMetrics.GpuTime timing = gpuTime;
        String duration = timing == null ? null : timing.reading(tick);
        if (duration != null) {
            gpuSource="vulkan_frame_ms";
            snapGpu=duration;
            return;
        }
        // Android headroom estimates spare capacity. It is NOT GPU utilization.
        if (android.os.Build.VERSION.SDK_INT>=36 && !noHeadroom) {
            long now=android.os.SystemClock.elapsedRealtime();
            if (now>=nextHeadroom) {
                try {
                    android.os.health.SystemHealthManager service=context.getSystemService(android.os.health.SystemHealthManager.class);
                    nextHeadroom=now+Math.max(TICK_MS,service.getGpuHeadroomMinIntervalMillis());
                    int spare=PerfHudMetrics.validHeadroom(service.getGpuHeadroom(null));
                    lastHeadroom=spare>=0 ? context.getString(R.string.gpu_spare)+" "+spare+"%" : null;
                } catch (UnsupportedOperationException | SecurityException error) {
                    noHeadroom=true; lastHeadroom=null;
                } catch (RuntimeException temporary) { nextHeadroom=now+30000; lastHeadroom=null; }
            }
            if (lastHeadroom!=null) { gpuSource="headroom"; snapGpu=lastHeadroom; return; }
        }
        if (clockPath!=null) {
            int mhz=PerfHudMetrics.clockMhz(PerfHudMetrics.readFirstLine(clockPath),PerfHudMetrics.clockIsMhz(clockPath));
            if (mhz>=0) { gpuSource=clockPath; snapGpu=mhz+" MHz"; return; }
        }
        snapGpu=null;
    }

    /** 按路径形态选解析器：gpubusy 是 busy/total 即时比值，MTK 是 ACTIVE= token，其余取首个数字。 */
    private int readGpuSample(String path) {
        if (path.endsWith("/gpubusy") || path.endsWith("/gpu_busy")) {
            String raw=PerfHudMetrics.readFirstLine(path);
            int ratio=PerfHudMetrics.gpuBusyRatio(raw);
            return ratio>=0 ? ratio : PerfHudMetrics.gpuPercent(raw);
        }
        if (path.endsWith("/mtk_mali/utilization")) {
            return PerfHudMetrics.mtkActive(PerfHudMetrics.readFirstLine(path));
        }
        return PerfHudMetrics.gpuPercent(PerfHudMetrics.readFirstLine(path));
    }

    /** 宿主单测专用：注入假节点路径清单/扫描根（临时目录），不影响生产路径。 */
    void setGpuSourcesForTest(String[] staticPaths, String[] scanRoots) {
        gpuStaticPaths = staticPaths;
        gpuScanRoots = scanRoots;
        gpuPaths = null;
    }

    private String gpuText() {
        if ("vulkan_frame_ms".equals(gpuSource) && snapGpu != null) return snapGpu;
        return PerfHudMetrics.gpuLine(renderer,snapGpu==null ? "—" : snapGpu,"—");
    }
    private String cpuText() { return snapCpu!=null ? snapCpu : "—"; }

    private boolean compact;
    private String value(int i) {
        if (compact) {
            if (i==0) return compactFps;
            if (i==2) return compactGpu;
            if (i==3) return compactMemory;
        }
        return readings[i];
    }

    private float measureStrip() {
        float width=space*2;
        boolean first=true;
        for (int i=0;i<readings.length;i++) {
            if (!HudFields.visible(fields,i)) continue;
            float valueWidth=(i==0?number:pText).measureText(value(i));
            // Reserve room for small fluctuations to avoid moving the whole strip.
            if (i==0) valueWidth=Math.max(valueWidth,number.measureText("100"));
            if (i==1 || i==2) valueWidth=Math.max(valueWidth,pText.measureText("100%"));
            if (i==5) valueWidth=Math.max(valueWidth,pText.measureText("≈10.0 W"));
            columns[i]=label.measureText(captions[i])+5*density+valueWidth+(i==0?graphWidth:0);
            width+=columns[i]+(first?0:2*space);
            first=false;
        }
        return width;
    }

    private void updateMetrics() {
        float available=Math.max(1,getWidth()-2*marginPx);
        space=11*density;
        graphWidth=HudFields.graph(fields) ? 58*density : 0;
        compact=false;
        float width=measureStrip();
        if (width>available) {
            compact=true;
            space=7*density;
            graphWidth=HudFields.graph(fields) ? 40*density : 0;
            width=measureStrip();
        }
        if (width>available) {
            graphWidth=0;
            space=5*density;
            width=measureStrip();
        }
        scale=Math.min(1f,available/width);
        hudRect.set(0,0,width*scale,34*density*scale);
    }
    private void alignToAnchor() {
        final float w = hudRect.width(), h = hudRect.height();
        final float maxX = Math.max(marginPx, getWidth() - marginPx - w);
        final float maxY = Math.max(marginPx, getHeight() - marginPx - h);
        final float x = anchor == 0 ? marginPx : anchor == 4
                ? (getWidth() - w) * 0.5f : maxX;
        final float y = vertical == 0 ? 0f : vertical == 1
                ? (getHeight() - h) * 0.5f : maxY;
        hudX = Math.max(marginPx, Math.min(x, maxX));
        // TOP_LEFT, TOP_CENTER and TOP_RIGHT all use the actual top edge.
        // Only a physical cutout intersecting the HUD may push it down.
        hudY = Math.max(0f, Math.min(y, maxY));
        if (vertical == 0 && android.os.Build.VERSION.SDK_INT >= 28) {
            android.view.WindowInsets insets=getRootWindowInsets();
            android.view.DisplayCutout cutout=insets==null?null:insets.getDisplayCutout();
            if (cutout!=null) {
                int[] location=new int[2];
                getLocationInWindow(location);
                for (android.graphics.Rect rect:cutout.getBoundingRects()) {
                    float left=rect.left-location[0], right=rect.right-location[0];
                    float top=rect.top-location[1], bottom=rect.bottom-location[1];
                    if (hudX<right && hudX+w>left && hudY<bottom && hudY+h>top)
                        hudY=Math.min(Math.max(0f,getHeight()-h),Math.max(hudY,bottom));
                }
            }
        }
        if(touchControls!=null) {
            // The selected HUD anchor is fixed. Shoulder buttons make room for it.
            touchControls.reserveHud(hudX,hudY,hudX+w,hudY+h);
        }
    }

    /** Both the Android launcher and native in-game menu use the same 3x3 anchors. */
    void setConfiguration(HudConfig cfg) {
        if (anchor == cfg.anchor && vertical == cfg.vertical && fields == cfg.fields) return;
        if (HudFields.graph(fields) != HudFields.graph(cfg.fields)) samples=cursor=0;
        fields = cfg.fields;
        anchor = cfg.anchor;
        vertical = cfg.vertical;
        if (cfg.enabled && !dragging && getWidth() > 0 && getHeight() > 0) {
            updateMetrics();
            alignToAnchor();
        }
        invalidate();
    }


    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        updateMetrics();
        alignToAnchor();
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        updateMetrics();
        if (!dragging) alignToAnchor(); // Recalculate whenever LSFG changes text width.
        c.save();
        c.translate(hudX,hudY);
        c.drawRoundRect(hudRect,cornerPx,cornerPx,pBg);
        c.scale(scale,scale);
        final float d=density;
        float x=space;
        boolean first=true;
        for (int i=0;i<readings.length;i++) {
            if (!HudFields.visible(fields,i)) continue;
            if (!first) {
                c.drawRect(x+space,9*d,x+space+d,25*d,pSep);
                x+=2*space;
            }
            first=false;
            c.drawText(captions[i],x,21*d,label);
            float start=x+label.measureText(captions[i])+5*d;
            c.drawText(value(i),start,i==0?23*d:22*d,i==0?number:pText);
            x+=columns[i];
            if (i==0 && graphWidth>0 && samples>1) {
                int ceiling=30;
                for(int j=0;j<samples;j++) ceiling=Math.max(ceiling,history[j]);
                trace.rewind();
                for(int j=0;j<samples;j++) {
                    int v=history[(cursor+history.length-samples+j)%history.length];
                    float gx=x-(samples-1-j)*(graphWidth-8*d)/(history.length-1);
                    float gy=(24-14f*v/ceiling)*d;
                    if (j==0) trace.moveTo(gx,gy); else trace.lineTo(gx,gy);
                }
                c.drawPath(trace,line);
            }
        }
        c.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        // 触摸穿透（design D1）：只有 DOWN 落在 HUD 边界内才消费整条手势；其余一律
        // 返回 false，由父容器继续分发给下层（controllerOverlay / 游戏）。
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!insideHud(e.getX(), e.getY())) return false;
                dragging = true;
                grabDx = e.getX() - hudX; grabDy = e.getY() - hudY;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                moveTo(e.getX() - grabDx, e.getY() - grabDy);
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) return false;
                dragging = false;
                // Dragging snaps to one of the nine user-requested anchor points.
                float travel=getWidth()-hudRect.width()-2*marginPx;
                float centerX = travel>density ? (hudX-marginPx)/travel : 0.5f;
                float centerY = hudY + hudRect.height() * 0.5f;
                anchor = centerX < 1f/3f ? 0 : centerX > 2f/3f ? 1 : 4;
                vertical = centerY < getHeight() / 3f ? 0
                        : centerY > getHeight() * 2f / 3f ? 2 : 1;
                java.util.Map<String,String> changed = new java.util.LinkedHashMap<>();
                changed.put(HudConfig.ANCHOR, String.valueOf(anchor));
                changed.put(HudConfig.VERTICAL, String.valueOf(vertical));
                changed.put(HudConfig.DX, "0");
                changed.put(HudConfig.DY, "0");
                HudConfig.update(new File(context.getFilesDir(), "gow3port/gow3.ini"), changed);
                alignToAnchor();
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                invalidate();
                return true;
            default:
                return dragging;
        }
    }

    private boolean insideHud(float x, float y) {
        return x >= hudX && x <= hudX + hudRect.width() && y >= hudY && y <= hudY + hudRect.height();
    }

    /** 拖动落点夹紧在可视范围内（spec「不出屏幕可视范围」）。 */
    private void moveTo(float x, float y) {
        hudX = Math.max(0, Math.min(x, Math.max(0, getWidth() - hudRect.width())));
        hudY = Math.max(0, Math.min(y, Math.max(0, getHeight() - hudRect.height())));
        invalidate();
    }
}
