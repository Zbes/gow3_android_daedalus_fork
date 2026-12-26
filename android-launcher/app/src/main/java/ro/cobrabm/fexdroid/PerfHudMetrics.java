package ro.cobrabm.fexdroid;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.LinkedHashSet;
import java.util.Locale;

/**
 * 性能 HUD 的纯计算与系统计数读取工具：全部静态方法、零 Android 依赖，
 * 让差分语义、GPU 节点发现与位置校验可以在宿主 JVM 上被 JUnit 直接覆盖
 * （PerfHudOverlay 持有 View 状态，本类只提供无状态计算）。
 *
 * 计数来源策略对齐参考实现 winlator_ludashi_plus 的 WinlatorHUD：
 * - GPU：静态路径 + devfreq/platform 目录扫描发现；kgsl gpubusy 按 busy/total
 *   即时比值解析（内核在每次读取后重置计数，不是跨 tick 累计差分）。
 * - CPU：/proc/stat 差分为主，受限设备（SELinux 拒绝 /proc/stat）回退
 *   cpufreq 频率比值 sum(scaling_cur_freq)/sum(cpuinfo_max_freq)。
 */
final class PerfHudMetrics {
    private PerfHudMetrics() {}

    /**
     * GPU busy 静态候选节点（优先级从高到低）；动态扫描根目录见 {@link #SCAN_ROOTS}。
     * 静态清单在前保证优先级，扫描发现的节点追加在后兜底。
     */
    static final String[] DEFAULT_GPU_PATHS = {
        "/sys/class/kgsl/kgsl-3d0/gpubusy",
        "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
        "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load",
        "/sys/class/kgsl/kgsl-3d0/devfreq/load",
        "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_busy_percent",
        "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_busy_percentage",
        "/sys/class/kgsl/kgsl-3d0/gpu_busy_percent",
        "/sys/class/kgsl/kgsl-3d0/gpu_load",
        "/sys/class/devfreq/3d00000.qcom,kgsl-3d0/load",
        "/sys/class/devfreq/3d00000.qcom,kgsl-3d0/gpu_load",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/devfreq/3d00000.qcom,kgsl-3d0/load",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/devfreq/3d00000.qcom,kgsl-3d0/gpu_load",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/devfreq/3d00000.qcom,kgsl-3d0/gpu_busy_percentage",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/kgsl/kgsl-3d0/gpubusy",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/kgsl/kgsl-3d0/gpu_busy_percentage",
        "/sys/class/kgsl/kgsl-3d0/gpu_busy",
        "/sys/class/kgsl/kgsl-3d0/device/gpu_busy",
        "/sys/class/kgsl/kgsl-3d0/device/gpu_busy_percentage",
        "/sys/class/kgsl/kgsl-3d0/device/gpubusy",
        "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_busy",
        "/sys/class/kgsl/kgsl-3d0/devfreq/utilization",
        "/sys/class/devfreq/3d00000.qcom,kgsl-3d0/gpu_busy",
        "/sys/class/devfreq/3d00000.qcom,kgsl-3d0/gpu_busy_percentage",
        "/sys/class/devfreq/3d00000.qcom,kgsl-3d0/device/gpu_busy_percentage",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/gpubusy",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/gpu_busy",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/gpu_busy_percentage",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/devfreq/3d00000.qcom,kgsl-3d0/gpu_busy",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/kgsl/kgsl-3d0/gpu_busy",
        "/sys/class/gpu/gpu_busy",
        "/sys/class/gpu/gpu_busy_percentage",
        "/sys/class/misc/mali0/device/utilisation",
        "/sys/class/drm/card0/device/gpu_busy_percent",
        // MTK/Exynos 的常见 GPU 计数节点：部分固件对应用可读（严格 SELinux 设备仍会全部拒绝）
        "/sys/kernel/ged/hal/gpu_utilization",
        "/sys/module/ged/parameters/gpu_loading",
        "/proc/mtk_mali/utilization",
        "/sys/kernel/gpu/gpu_busy",
        "/sys/kernel/gpu/gpu_busy_percentage",
        "/sys/kernel/gpu/gpu_busy_percent",
        "/sys/class/kgsl/kgsl-3d0/device/devfreq/load",
        "/sys/class/kgsl/kgsl-3d0/device/gpu_busy_percent",
        "/sys/class/kgsl/kgsl-3d0/devfreq/gpubusy",
        "/sys/class/kgsl/kgsl-3d0/device/devfreq/gpubusy",
    };

    /** 动态扫描 GPU 计数节点的目录（对齐 WinlatorHUD detectGpuPathsOnce 的扫描面）。 */
    static final String[] SCAN_ROOTS = {
        "/sys/class/devfreq",
        "/sys/class/kgsl",
        "/sys/class/kgsl/kgsl-3d0/devfreq",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/devfreq",
        "/sys/devices/virtual/devfreq",
        "/sys/devices/platform",
    };

    /** 扫描节点目录时，其下这些文件名被视为 GPU 占用计数（对齐 WinlatorHUD GPU_USAGE_FILES）。 */
    static final String[] GPU_USAGE_FILES = {
        "gpubusy", "gpu_busy_percentage", "gpu_busy_percent", "gpu_load", "utilisation",
        "utilization", "load", "gpu_busy",
    };

    /** 节点路径/目录名含这些 token 才认为是 GPU devfreq 节点（对齐 WinlatorHUD GPU_NODE_TOKENS）。 */
    private static final String[] GPU_NODE_TOKENS = {
        "gpu", "mali", "g3d", "kgsl", "panfrost", "pvr", "powervr", "xclipse", "sgpu",
    };

    /** 占用率解析失败/不可读时约定的无效值（调用方显示 N/A）。 */
    static final int INVALID = -1;
    static String rendererName(String raw) {
        if (raw==null) return "";
        String name=raw.replaceAll("(?i)\\s*\\(tm\\)|[™®]", "").trim().replaceAll("\\s+"," ");
        java.util.regex.Matcher gpu=java.util.regex.Pattern.compile(
            "(?i)\\b(Adreno|Mali|Immortalis|Xclipse)[ -]+([A-Za-z]?\\d{3,4}[A-Za-z]?)(?:\\s+MP\\d+)?\\b").matcher(name);
        if (gpu.find()) return gpu.group().replaceFirst("(?i)^Adreno[ -]+","Adreno ");
        if (name.toLowerCase(Locale.ROOT).contains("swiftshader")) return "SwiftShader";
        if (name.isEmpty() || "unknown".equalsIgnoreCase(name)) return "";
        return name.codePointCount(0,name.length())<=24 ? name : name.substring(0,name.offsetByCodePoints(0,23))+"…";
    }

    /** One sampler per game process. Vulkan publishes a five-second average.
     *  The sum excludes time waiting between submissions. It is not a load percentage. */
    static final class GpuTime {
        volatile String video="";
        private volatile String lite="";
        private volatile long liteAt;
        // Session state is owned by the game's log reader. Only PORT_VIDEO can
        // assert the displayed scaler. Diagnoses explain a confirmed GSR pass.
        private boolean rpcMissing;
        private volatile String fallbackNote = "";
        private volatile boolean spatialRequested;

        void scalerLine(String line) {
            if (line.startsWith("PORT_SCALER requested=")) {
                spatialRequested = line.startsWith("PORT_SCALER requested=npu15 ");
                fallbackNote = "";
                rpcMissing = false;
            } else if (spatialRequested) {
                if (line.startsWith("PORT_QNN public_cdsprpc=")) {
                    rpcMissing = line.startsWith("PORT_QNN public_cdsprpc=unavailable");
                } else if (line.startsWith("PORT_SR failed ")) {
                    fallbackNote = rpcMissing ? "FastRPC unavailable" : "NPU setup failed";
                } else if (line.startsWith("PORT_LITE_FALLBACK sgsr1 ")) {
                    fallbackNote = line.contains("no_timely_htp_results") ?
                        "NPU results late" : "NPU processing failed";
                }
            }
        }

        String drawerScaler() {
            if (!spatialRequested) return "";
            String actual = video;
            if (actual.endsWith("NPU 1.5×")) return "NPU 1.5×";
            if (!actual.endsWith("SGSR1")) return "NPU 1.5× · Requested";
            String note = fallbackNote;
            return "NPU 1.5× → GSR 1" + (note.isEmpty() ? "" : " · " + note);
        }

        // Only display HTP after the renderer consumes a result. A requested mode,
        // compiled graph or a prior successful frame is insufficient.
        void liteLine(String line,long now) {
            String[] words=line.split(" ",7);
            String status="";
            if (words.length>=6 && "PORT_LITE".equals(words[0])) {
                switch (words[1]) {
                    case "loading": status="Lite …"; break;
                    case "gpu":
                        status="Lite GPU";
                        try {
                            long us=Long.parseLong(words[3]);
                            if (us>0 && us<=1000000)
                                status=String.format(java.util.Locale.ROOT,"Lite GPU %.1f ms",us/1000.0);
                        } catch (NumberFormatException ignored) {}
                        break;
                    case "error":
                        if (spatialRequested && fallbackNote.isEmpty()) fallbackNote = "NPU setup failed";
                        status="Lite off";
                        break;
                    case "off": status="Lite off"; break;
                    case "spatial":
                        try {
                            long us=Long.parseLong(words[2]),used=Long.parseLong(words[4]);
                            if (used>0 && used<=Long.parseLong(words[5]) && us>=0 && us<=1000000)
                                status=String.format(java.util.Locale.ROOT,"NPU 1.5× %.1f ms",us/1000.0);
                        } catch (NumberFormatException ignored) {}
                        break;
                    case "npu":
                        try {
                            long us=Long.parseLong(words[2]);
                            long used=Long.parseLong(words[4]);
                            if (used>0 && us>=0 && us<=1000000)
                                status=us==0 ? "Lite HTP" :
                                    String.format(java.util.Locale.ROOT,"HTP %.1f ms",us/1000.0);
                        } catch (NumberFormatException ignored) {}
                        break;
                }
            }
            lite=status;
            liteAt=now;
        }
        String videoText(long now) {
            long age=now-liteAt;
            String label=lite;
            String actual=video;
            if (actual.endsWith("NPU 1.5×"))
                return age>=0 && age<=4500 && label.startsWith("NPU 1.5× ") ?
                    actual+label.substring("NPU 1.5×".length()) : actual;
            if (label.startsWith("NPU 1.5× ")) return actual;
            // PORT_VIDEO knows which pass drew the frame. Ignore stale Lite samples on a fallback.
            if (actual.endsWith("SGSR1") || actual.endsWith("GSR2") || actual.endsWith("FSR1")) return actual;
            return age<0 || age>4500 || label.isEmpty() ? actual : actual+" "+label;
        }
        // Keep both measured rates and the active engine visible on a narrow strip.
        // Only live Lite status can advertise an accelerator. A resolution alone
        // does not establish that the upscaler produced a frame.
        String rateLabel(String fps, long now, boolean compact) {
            String detail=videoText(now).trim();
            if (detail.isEmpty()) return fps;
            if (!compact) {
                String note = fallbackNote;
                if (spatialRequested && detail.endsWith("SGSR1") && !note.isEmpty()) {
                    detail += "FastRPC unavailable".equals(note) ? " · RPC!" : " · NPU!";
                }
                return fps+" · "+detail;
            }
            if (detail.endsWith("SGSR1")) return fps+" G1";
            if (detail.endsWith("FSR1")) return fps+" F1";
            if (detail.endsWith("GSR2")) return fps+" G2";
            if (detail.contains("NPU 1.5×")) return fps+" N15";
            if (detail.contains("Lite GPU")) return fps+" F4G";
            if (detail.endsWith("Lite …")) return fps+" F4…";
            if (detail.endsWith("Lite off")) return fps+" F4–";
            if (detail.contains("HTP")) return fps+" F4H";
            return fps;
        }
        private static final java.util.regex.Pattern VIDEO = java.util.regex.Pattern.compile(
            "PORT_VIDEO ([1-9][0-9]{1,3})x([1-9][0-9]{1,3}) ([1-9][0-9]{1,3})x([1-9][0-9]{1,3}) (off|fsr1|sgsr1|fsr41|gsr2|npu15)");
        void videoLine(String line) {
            java.util.regex.Matcher m=VIDEO.matcher(line);
            if (!m.matches()) { video=""; return; }
            String source=m.group(2)+"p";
            if ("gsr2".equals(m.group(5))) {
                video=source+" GSR2";
                return;
            }
            if ("npu15".equals(m.group(5))) {
                fallbackNote = "";
                video=source+"→"+m.group(4)+"p NPU 1.5×";
                return;
            }
            if ("fsr41".equals(m.group(5))) {
                video=source+"→"+m.group(4)+"p";
                return;
            }
            video="off".equals(m.group(5)) ? source :
                source+"→"+m.group(4)+"p "+("fsr1".equals(m.group(5)) ? "FSR1" : "SGSR1");
        }
        private static final long MAX_AGE_MS = 12000;
        private static final String[] FIELDS = {"color1_ms", "color2_ms", "depth1_ms",
                "depth2_ms", "gap_ms", "other_ms", "skipped", "failed", "saturated"};
        private String text;
        private long stamp;

        // Only defer a *repeat* failed hardware counter probe, never a live counter
        // or the first scan for a different game process.
        String duringProbeBackoff(long now, boolean noCounters, int probedPid, int currentPid,
                                  int failedTicks, int retryTicks) {
            return noCounters && probedPid > 0 && currentPid == probedPid &&
                    failedTicks > 0 && failedTicks < retryTicks ? reading(now) : null;
        }

        synchronized String reading(long now) {
            return now >= stamp && now - stamp <= MAX_AGE_MS ? text : null;
        }

        synchronized void accept(String line, long now) {
            if (line == null || !line.startsWith("UB2_COST_SUMMARY ")) return;
            text = null;
            if (line.length() > 512) return;
            int seen = 0;
            double ms = 0;
            for (String field : line.split(" +")) {
                int sep = field.indexOf('=');
                if (sep <= 0) continue;
                String name = field.substring(0,sep);
                int key = 0;
                while (key < FIELDS.length && !FIELDS[key].equals(name)) ++key;
                if (key == FIELDS.length) continue;
                if ((seen & (1 << key)) != 0) return;
                seen |= 1 << key;
                double value;
                try { value = Double.parseDouble(field.substring(sep+1)); }
                catch (NumberFormatException bad) { return; }
                if (!Double.isFinite(value) || value < 0) return;
                if (key >= 6) {
                    if (value != 0) return;
                } else if (key != 4) {
                    ms += value;
                }
            }
            if (seen != (1 << FIELDS.length)-1 || ms <= 0 || ms > 1000) return;
            text = ms < 0.05 ? "<0.1 ms" : String.format(Locale.ROOT, "%.1f ms", ms);
            stamp = now;
        }
    }

    static String gpuLine(String name, String reading, String unavailable) {
        boolean hasName=name!=null && !name.isEmpty();
        if (reading==null || reading.isEmpty()) return hasName ? name : unavailable;
        return hasName ? name+"   "+reading : reading;
    }
    static final String[] GPU_CLOCK_HZ = {
        "/sys/class/kgsl/kgsl-3d0/gpuclk",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/kgsl/kgsl-3d0/gpuclk",
        "/sys/devices/platform/soc/3d00000.qcom,kgsl-3d0/devfreq/3d00000.qcom,kgsl-3d0/cur_freq",
        "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
        "/sys/class/devfreq/3d00000.qcom,kgsl-3d0/cur_freq",
        "/sys/class/kgsl/kgsl-3d0/clock_mhz",
        "/sys/kernel/gpu/gpu_clock"
    };

    static boolean clockIsMhz(String path) {
        return path.endsWith("_mhz") || path.equals("/sys/kernel/gpu/gpu_clock");
    }

    static int clockMhz(String text,boolean alreadyMhz) {
        if (text==null) return INVALID;
        try {
            long raw=Long.parseLong(text.trim());
            long mhz=alreadyMhz ? raw : Math.round(raw/1000000.0);
            return (mhz>=1 && mhz<=5000) ? (int)mhz : INVALID;
        } catch (NumberFormatException e) { return INVALID; }
    }
    // Some devfreq nodes contain "<load>%@<frequency>Hz". Only accept an
    // actual percentage or a single 0..100 value, never clamp a clock to 100%.
    static int gpuPercent(String text) {
        if (text==null) return INVALID;
        String t=text.trim();
        int pc=t.indexOf('%');
        if (pc>=0) t=t.substring(0,pc).trim();
        else if (t.indexOf('@')>0 && t.toLowerCase(Locale.ROOT).endsWith("hz"))
            t=t.substring(0,t.indexOf('@')).trim();
        try {
            double value=Double.parseDouble(t);
            return value>=0 && value<=100 ? (int)Math.round(value) : INVALID;
        } catch (NumberFormatException e) { return INVALID; }
    }
    /** RAM used by the whole device. Android counts reclaimable memory as available. */
    static String memory(long total,long available,boolean compact) {
        if (total<=0 || available<0 || available>total) return "—";
        long used=total-available;
        String percent=Math.round(used*100.0/total)+"%";
        if (compact) return percent;
        return percent+String.format(Locale.ROOT,"  %.1f/%.1f GiB",used/1073741824.0,total/1073741824.0);
    }

    static String batteryTemperature(int tenths) {
        if (tenths < -500 || tenths > 1200) return "—";
        return String.format(Locale.ROOT,"%.1f°C",tenths/10.0);
    }

    static int voltageMv(int v) {
        if (v>=2_000_000 && v<=20_000_000) v/=1000;
        return v>=2000 && v<=20000 ? v : INVALID;
    }

    static double measuredWatts(int ua,int mv,boolean discharging) {
        if (ua==Integer.MIN_VALUE || ua==0 || (ua>0 && !discharging) || voltageMv(mv)<0) return Double.NaN;
        return validPower(Math.abs((double)ua)*voltageMv(mv)/1e9);
    }

    private static double validPower(double watts) {
        return watts>=0.05 && watts<=200 ? watts : Double.NaN;
    }

    static String wattsText(double watts) {
        return Double.isNaN(validPower(watts)) ? "—" : String.format(Locale.ROOT,"≈%.1f W",watts);
    }

    static String power(int ua,int mv,boolean plugged,boolean charging,String external,String charge) {
        if (charging) return charge;
        if (plugged) return external;
        return wattsText(measuredWatts(ua,mv,false));
    }

    // A counter may update in large steps. Discard the first partial interval,
    // then integrate between counter changes, keeping only a recent reading.
    static final class CounterWindow {
        private long base=-1,previous=-1,start,lastValueAt;
        private int startMv;
        private double watts=Double.NaN;
        void reset() {
            base=previous=-1;
            watts=Double.NaN;
        }
        double sample(long ms,long units,int mv,boolean energy) {
            if (units<=0 || (!energy && mv<=0)) { reset(); return watts; }
            if (previous<0 || units>previous || ms<start || ms-start>120_000) {
                reset(); previous=units; start=ms; return watts;
            }
            if (units<previous) {
                if (base<0) { base=units; start=ms; startMv=mv; }
                else if (ms-start>=10_000) {
                    // nWh or microamp-hours times mV. Convert to W with elapsed milliseconds.
                    double nwh=(double)(base-units)*(energy ? 1.0 : (startMv+mv)*0.5);
                    watts=validPower(nwh*0.0036/(ms-start));
                    lastValueAt=ms; base=units; start=ms; startMv=mv;
                }
                previous=units;
            }
            if (ms-lastValueAt>45_000) watts=Double.NaN;
            return watts;
        }
    }

    // Activity poll on the main thread, file I/O on its existing serial worker.
    static final class SensorLog {
        static final int LIMIT=128*1024;
        private long next,session;
        boolean due(long now,long started) {
            if (session==started && now<next) return false;
            session=started;
            next=now+10_000;
            return true;
        }

        static synchronized void append(File dir,String line) throws java.io.IOException {
            if (!dir.isDirectory()) return;
            File log=new File(dir,"hud-sensors.log");
            if (log.length()>=LIMIT) {
                java.nio.file.Files.move(log.toPath(),new File(dir,"hud-sensors.previous.log").toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            try (java.io.FileOutputStream out=new java.io.FileOutputStream(log,true)) {
                out.write((line+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }
    }

    static final class Discharge {
        private final CounterWindow energy=new CounterWindow(), charge=new CounterWindow();
        private long last=-1;
        String source="none";
        void reset() { energy.reset(); charge.reset(); last=-1; source="none"; }

        String reading(long ms,boolean discharging,int mv,int instant,int average,long nwh,long uah) {
            if (last>=0 && (ms<last || ms-last>15_000)) reset();
            last=ms;
            mv=voltageMv(mv);
            double now=measuredWatts(instant,mv,discharging);
            if (!Double.isNaN(now)) {
                source=instant>0 ? "current_now_inverted" : "current_now";
                return wattsText(now);
            }
            double avg=measuredWatts(average,mv,discharging);
            if (!Double.isNaN(avg)) {
                source=average>0 ? "current_avg_inverted" : "current_avg";
                return wattsText(avg);
            }
            double e=energy.sample(ms,nwh,mv,true);
            double q=charge.sample(ms,uah,mv,false);
            if (!Double.isNaN(e)) { source="energy_delta"; return wattsText(e); }
            if (!Double.isNaN(q)) { source="charge_delta"; return wattsText(q); }
            source=nwh>0 || (uah>0 && mv>0) ? "sampling" : "unavailable";
            return source.equals("sampling") ? "…" : "—";
        }
    }

    /** Per-client DRM engine time, if the driver exposes it. Never infer GPU load from clock speed. */
    static boolean gpuDevice(String device) {
        return device != null && (device.startsWith("/dev/dri/renderD") ||
            device.startsWith("/dev/dri/card") || device.equals("/dev/kgsl-3d0"));
    }

    static final class EngineTime {
        final String key;
        final long nanos;
        final int capacity;
        EngineTime(String key,long nanos,int capacity) {
            this.key=key; this.nanos=nanos; this.capacity=capacity;
        }
        static EngineTime read(BufferedReader input) throws java.io.IOException {
            String engine=null,driver=null,client=null;
            long busy=-1;
            java.util.Map<String,Integer> capacities=null;
            for (int i=0;i<128;i++) {
                String line=input.readLine();
                if (line==null) break;
                int sep=line.indexOf(':');
                if (sep<0 || !line.startsWith("drm-")) continue;
                String k=line.substring(0,sep),v=line.substring(sep+1).trim();
                try {
                    if (k.equals("drm-driver")) driver=v;
                    else if (k.equals("drm-client-id")) client=v;
                    else if (k.startsWith("drm-engine-capacity-")) {
                        if (capacities==null) capacities=new java.util.HashMap<>();
                        capacities.put(k.substring("drm-engine-capacity-".length()),Integer.parseInt(v));
                    } else if (engine==null && k.startsWith("drm-engine-") && v.endsWith(" ns")) {
                        String kind=k.substring("drm-engine-".length());
                        if (kind.equals("gpu") || kind.equals("render") || kind.equals("3d") || kind.equals("gfx")) {
                            busy=Long.parseLong(v.substring(0,v.length()-3).trim());
                            engine=kind;
                        }
                    }
                } catch (NumberFormatException e) { return null; }
            }
            if (engine==null || busy<0 || driver==null || client==null) return null;
            int count=capacities==null ? 1 : capacities.getOrDefault(engine,1);
            return count>0 ? new EngineTime(driver+"/"+client+"/"+engine,busy,count) : null;
        }
        int usage(EngineTime previous,long elapsed) {
            if (previous==null || !key.equals(previous.key) || capacity!=previous.capacity ||
                elapsed<=0 || nanos<previous.nanos) return INVALID;
            double percent=100.0*(nanos-previous.nanos)/elapsed/capacity;
            return percent<=100.5 ? Math.min(100,(int)Math.round(percent)) : INVALID;
        }
    }

    static int validHeadroom(float value) {
        return value>=0 && value<=100 ? Math.round(value) : INVALID;
    }
    /** 游戏运行时进程名（comm），用于在 /proc 里发现游戏子进程。 */
    static final String GAME_COMM = "gow3-probe";

    /**
     * GPU 计数节点发现（对齐 WinlatorHUD）：静态清单里能读的直接入选，
     * 再扫描 scanRoots 下名字含 GPU token 的 devfreq/platform 节点，其下
     * 已知占用文件可读的追加进候选。宿主单测用临时目录注入 scanRoots。
     */
    static String[] discoverGpuPaths(String[] staticPaths, String[] scanRoots) {
        LinkedHashSet<String> found = new LinkedHashSet<>();
        if (staticPaths != null) {
            for (String path : staticPaths) {
                try { if (new File(path).canRead()) found.add(path); } catch (Exception ignored) {}
            }
        }
        if (scanRoots != null) {
            for (String root : scanRoots) scanGpuDir(new File(root), found);
        }
        return found.toArray(new String[0]);
    }

    private static void scanGpuDir(File root, LinkedHashSet<String> found) {
        try {
            File[] nodes = root.listFiles(File::isDirectory);
            if (nodes == null) return; // 目录不可读（本机 devfreq 被 SELinux 拒绝）就跳过
            for (File node : nodes) {
                if (!looksLikeGpuNode(node.getName()) && !looksLikeGpuNode(node.getPath())) continue;
                for (String fileName : GPU_USAGE_FILES) {
                    File candidate = new File(node, fileName);
                    try { if (candidate.canRead()) found.add(candidate.getPath()); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
    }

    private static boolean looksLikeGpuNode(String path) {
        String lower = path.toLowerCase(Locale.US);
        for (String token : GPU_NODE_TOKENS) if (lower.contains(token)) return true;
        return false;
    }

    /**
     * 帧率差分：呈现帧计数器在 1 秒窗口内的增量。负差分（计数器重置、游戏重启）
     * 与首帧未知（last<0）都按 0 处理；计数器是单调累计值，正常情况下 only 增。
     */
    static int diffFrames(long last, long now) {
        if (last < 0 || now < 0) return 0;
        long d = now - last;
        return d > 0 ? (int)Math.min(d, Integer.MAX_VALUE) : 0;
    }

    /** Both rates are counted by the renderer in the same window. Never multiply by a setting. */
    static final class FrameRates {
        final float source,generated,output;
        final int multiplier;
        final boolean zeroFg,zeroPacer;
        private FrameRates(float src,float out,int mult,boolean zero,boolean pacer) {
            source=src; output=out; generated=out-src; multiplier=mult;
            zeroFg=zero; zeroPacer=zero && pacer;
        }
        boolean matches(int requested,boolean zero) {
            return multiplier==requested && zeroFg==zero;
        }
        static FrameRates read(File file,long now) {
            long age=now-file.lastModified();
            if (age<0 || age>3500 || file.length()>1024) return null;
            try (java.io.FileInputStream in=new java.io.FileInputStream(file)) {
                java.util.Properties p=new java.util.Properties();
                p.load(in);
                float src=Float.parseFloat(p.getProperty("source_fps","0"));
                float out=Float.parseFloat(p.getProperty("presented_fps","0"));
                int mult=Integer.parseInt(p.getProperty("multiplier","0"));
                if (mult<2 || mult>4 || !(src>0 && out>=src && out<=src*mult+0.3f && out<=1200)) return null;
                // Older Bloodframe runtimes never supplied an engine tag.
                String engine=p.getProperty("engine","lsfg");
                if (!"zerofg".equals(engine) && !"lsfg".equals(engine)) return null;
                String pace=p.getProperty("zero_pacer","0");
                if (!"1".equals(pace) && !"0".equals(pace)) return null;
                return new FrameRates(src,out,mult,"zerofg".equals(engine),"1".equals(pace));
            } catch (java.io.IOException | RuntimeException ignored) { return null; }
        }
        String hud() {
            int real=Math.round(source), shown=Math.round(output);
            if (shown<=real) return real+" FG +0";
            return fpsSegment(real,shown,multiplier,zeroFg);
        }
        String diagnostic() {
            return String.format(Locale.ROOT,"source=%.1f generated=%.1f output=%.1f multiplier=%d engine=%s zero_pacer=%d",
                source,generated,output,multiplier,zeroFg?"zerofg":"lsfg",zeroPacer?1:0);
        }
    }

    static String fpsSegment(int sourceFps, int presentedFps, int multiplier) {
        return fpsSegment(sourceFps,presentedFps,multiplier,false);
    }
    private static String fpsSegment(int sourceFps,int presentedFps,int multiplier,boolean zero) {
        if (multiplier < 2 || presentedFps < sourceFps || sourceFps <= 0) return String.valueOf(sourceFps);
        return sourceFps + "→" + presentedFps + (zero ? " Z" : " L") + multiplier + "×";
    }

    /**
     * 解析 `/proc/stat` 首行（"cpu  user nice system idle iowait irq softirq steal …"）
     * 为 {total, idle}，idle = idle + iowait。字段缺失或没有任何数字时返回 null。
     */
    static long[] cpuTotals(String firstLine) {
        if (firstLine == null) return null;
        String[] f = firstLine.trim().split("\\s+");
        // f[0] 是 "cpu" 标签；至少要有 user/nice/system/idle 四个字段才有意义。
        if (f.length < 5 || !f[0].startsWith("cpu")) return null;
        long total = 0, idle;
        try {
            for (int i = 1; i < f.length; i++) total += Long.parseLong(f[i]);
            idle = Long.parseLong(f[4]) + (f.length > 5 ? Long.parseLong(f[5]) : 0L);
        } catch (NumberFormatException ex) { return null; }
        return new long[]{total, idle};
    }

    /**
     * 两次 CPU 采样的占用百分比：100×(Δtotal−Δidle)/Δtotal。Δtotal 无效（时钟回拨、
     * 采样过密）时返回 {@link #INVALID}，调用方当次显示 N/A。
     */
    static int cpuUsage(long[] prev, long[] cur) {
        if (prev == null || cur == null) return INVALID;
        long dt = cur[0] - prev[0], di = cur[1] - prev[1];
        if (dt <= 0) return INVALID;
        long busy = dt - di;
        if (busy < 0) busy = 0;
        return (int)Math.min(100, Math.round(busy * 100.0 / dt));
    }

    /**
     * cpufreq 负载估算（Winlator 的 CPU 回退方案）：逐核 sum(scaling_cur_freq)/
     * sum(cpuinfo_max_freq)。只统计 cur>0 且 max>0 的核（热插拔离线核读不到为 0，
     * 自动跳过）；没有可用核时返回 {@link #INVALID}。
     */
    static int cpuFreqLoad(long[] curFreqs, long[] maxFreqs) {
        if (curFreqs == null || maxFreqs == null || curFreqs.length != maxFreqs.length) return INVALID;
        long cur = 0, max = 0;
        for (int i = 0; i < curFreqs.length; i++) {
            if (curFreqs[i] > 0 && maxFreqs[i] > 0) { cur += curFreqs[i]; max += maxFreqs[i]; }
        }
        return max > 0 ? (int)Math.max(0, Math.min(100, cur * 100 / max)) : INVALID;
    }

    /**
     * 解析进程 `/proc/<pid>/stat` 为 {ppid, utime+stime}（时钟节拍）。comm 字段
     * 可能含空格/括号，因此取最后一个 ')' 之后的字段：state(1) ppid(2) … utime(12) stime(13)。
     */
    static long[] procStatFields(String statLine) {
        if (statLine == null) return null;
        int close = statLine.lastIndexOf(')');
        if (close < 0) return null;
        String[] f = statLine.substring(close + 1).trim().split("\\s+");
        if (f.length < 13) return null;
        try { return new long[]{Long.parseLong(f[1]), Long.parseLong(f[11]) + Long.parseLong(f[12])}; }
        catch (NumberFormatException ex) { return null; }
    }

    /** 进程 stat 的 (comm)（如 "gow3-probe"）；格式不符返回 null。 */
    static String procComm(String statLine) {
        if (statLine == null) return null;
        int open = statLine.indexOf('('), close = statLine.lastIndexOf(')');
        if (open < 0 || close <= open) return null;
        return statLine.substring(open + 1, close);
    }

    // Account for all game threads. Generated frames consume CPU but are never
    // counted as game frames. Without a valid FG sample, only display usage.
    static double sourceFrames(int requested, boolean zero, FrameRates fg, int delta, long nanos) {
        if (nanos <= 0 || nanos > 3_500_000_000L || delta <= 0) return 0;
        if (requested < 2) return delta;
        return fg != null && fg.matches(requested, zero) ? fg.source * (nanos / 1e9) : 0;
    }

    static String gameCpuLine(long prevTicks, long curTicks, long prevNanos, long curNanos,
                              int cores, long hz, double frames) {
        if (prevTicks < 0 || curTicks < prevTicks || prevNanos <= 0 || curNanos <= prevNanos ||
                cores <= 0 || hz <= 0) return null;
        double cpuSeconds = (curTicks - prevTicks) / (double) hz;
        double wallSeconds = (curNanos - prevNanos) / 1e9;
        long pct = Math.min(100L, Math.round(100.0 * cpuSeconds / (wallSeconds * cores)));
        if (!(frames > 0) || !Double.isFinite(frames)) return pct + "%";
        return String.format(Locale.ROOT, "%d%% · Σ%.1f ms", pct, 1000.0 * cpuSeconds / frames);
    }

    /** 读一个文本计数文件的首行；路径不存在、权限拒绝或任何 I/O 问题返回 null（降级 N/A）。 */
    static String readFirstLine(String path) {
        if (path == null) return null;
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            String line = r.readLine();
            return line == null ? null : line.trim();
        } catch (Exception ex) {
            return null; // SELinux 拒绝、节点不存在等都走这里，不允许抛出中断采样循环
        }
    }

    /**
     * 解析即时百分比文本（如 "42 %"、"37"），夹到 0..100；不含数字返回 {@link #INVALID}。
     * 注意：kgsl `gpubusy` 不能走这里（两个数字，语义不同），见 {@link #gpuBusyRatio}。
     */
    static int parsePercent(String text) {
        if (text == null) return INVALID;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(text);
        if (!m.find()) return INVALID;
        long v;
        try { v = Long.parseLong(m.group()); } catch (NumberFormatException ex) { return INVALID; }
        return (int)Math.max(0, Math.min(100, v));
    }

    /**
     * kgsl `gpubusy` 的 "busy total"：读取即重置的窗口计数，busy/total 即上一个
     * 采样窗口的占用比（对齐 WinlatorHUD；不做跨 tick 差分）。total<=0 返回
     * {@link #INVALID}（GPU 完全空闲时 total 也可能是 0）。
     */
    static int gpuBusyRatio(String text) {
        if (text == null) return INVALID;
        String[] f = text.trim().split("\\s+");
        if (f.length < 2) return INVALID;
        long busy, total;
        try { busy = Long.parseLong(f[0]); total = Long.parseLong(f[1]); }
        catch (NumberFormatException ex) { return INVALID; }
        if (total <= 0) return INVALID;
        if (busy<0 || busy>total) return INVALID;
        return (int)(busy*100.0/total);
    }

    /** MTK `mtk_mali/utilization` 的 ACTIVE= token（行内可能还有 CLK 等其他字段）。 */
    static int mtkActive(String text) {
        if (text == null) return INVALID;
        int idx = text.indexOf("ACTIVE=");
        if (idx < 0) return INVALID;
        return parsePercent(text.substring(idx + 7));
    }

    /**
     * 持久化位置校验（design D4 / spec「异常位置数据不致丢失 HUD」）：
     * 缺失（null）、NaN/Infinity 或完全出屏 → 回退默认位置（右上角）；
     * 其余按可视范围夹紧，保证 HUD 永远可见、可拖回。返回 {x, y}。
     */
    static float[] resolvePosition(Float storedX, Float storedY,
                                   float screenW, float screenH,
                                   float hudW, float hudH, float margin) {
        float defX = Math.max(margin, screenW - hudW - margin);
        float defY = margin;
        boolean bad = storedX == null || storedY == null
                || storedX.isNaN() || storedY.isNaN()
                || storedX.isInfinite() || storedY.isInfinite()
                // 完全出屏（右/下越界或左/上越出）按损坏数据处理
                || storedX >= screenW || storedY >= screenH
                || storedX + hudW <= 0 || storedY + hudH <= 0;
        float x = bad ? defX : storedX, y = bad ? defY : storedY;
        float maxX = Math.max(0, screenW - hudW), maxY = Math.max(0, screenH - hudH);
        return new float[]{Math.max(0, Math.min(x, maxX)), Math.max(0, Math.min(y, maxY))};
    }
}
