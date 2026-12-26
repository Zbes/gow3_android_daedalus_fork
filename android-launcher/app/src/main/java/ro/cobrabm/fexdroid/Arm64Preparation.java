package ro.cobrabm.fexdroid;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.util.Map;
import java.util.function.IntConsumer;

/** Launcher-owned native preparation: no Activity, video/audio or guest execution. */
public final class Arm64Preparation {
    private final Context context;
    private volatile boolean cancelled;
    private Process process;
    public Arm64Preparation(Context context) { this.context=context.getApplicationContext(); }

    public synchronized void cancel() {
        cancelled=true;
        if (process!=null) process.destroyForcibly();
    }

    private String scanResult;
    private String sizeResult;
    public String checkedSizes() { return sizeResult; }

    /** Perform the normal game/update and ARM64 preparation checks, then stop
     * before publishing a patch plan, compiling AOT code or starting a game. */
    public String checkEffectPatches() throws Exception {
        synchronized (Arm64Preparation.class) {
            scanResult=null;
            sizeResult=null;
            if (runOnce(ignored -> {},true)==0) return scanResult;
            sizeResult=null;
            return null;
        }
    }

    public int run(IntConsumer progress) throws Exception {
        synchronized (Arm64Preparation.class) {
            return compile(progress);
        }
    }

    private int compile(IntConsumer progress) throws Exception {
        int code=runOnce(progress,false);
        if (code!=-120 && code!=-240) return code;
        File ini=new File(context.getFilesDir(),"gow3port/gow3.ini");
        if (cancelled || !HudConfig.recoverFps(ini,-code)) return 5;
        recoveredFps=-code;
        if (cancelled) return 5;
        int retry=runOnce(progress,false);
        return retry<0 ? 5 : retry;
    }

    private volatile int recoveredFps;
    public int recoveredFps() { return recoveredFps; }

    private int runOnce(IntConsumer progress, boolean preview) throws Exception {
        File files=context.getFilesDir(), base=new File(files,"gow3port");
        RuntimeInstaller.ensure(context,files,message -> {});
        if (cancelled) return 5;
        SharedPreferences prefs=context.getSharedPreferences("gow3",Context.MODE_PRIVATE);
        String game=prefs.getString("game_dir",null), update=prefs.getString("update_dir",null);
        if (game==null || game.isEmpty()) return 5;
        File logs=new File(base,"logs");
        if (!logs.isDirectory() && !logs.mkdirs()) return 5;
        ProcessBuilder builder=new ProcessBuilder("/system/bin/sh",
            new File(base,"run-bionic.sh").getAbsolutePath(),"aot-compile");
        builder.redirectErrorStream(true);
        Map<String,String> env=builder.environment();
        env.clear();
        if (preview) env.put("GOW3_EFFECT_CHECK","1");
        env.put("PATH","/system/bin");
        env.put("FXD_FILES",files.getAbsolutePath());
        env.put("FXD_ROOT",new File(files,"rootfs").getAbsolutePath());
        env.put("GOW3_GAME_DIR",game);
        if (update!=null && !update.isEmpty()) env.put("GOW3_PATCH_DIR",update);
        env.put("GOW3_LANGUAGE",UiText.gameLanguage(context));
        // R30 regional patch planning depends on the selected Mali ICD. Keep
        // preflight and gameplay identical on Mali, without changing UB2 Snapdragon.
        if (GpuDriverManager.useMaliRuntime(context))
            GpuDriverManager.configureEnvironment(context,env);
        final Process child;
        synchronized(this) {
            if (cancelled) return 5;
            process=child=builder.start();
        }
        Arm64Progress meter=new Arm64Progress();
        boolean validated=false;
        int rejected=0;
        try (BufferedReader reader=new BufferedReader(new InputStreamReader(child.getInputStream()));
             PrintWriter out=new PrintWriter(new FileOutputStream(new File(logs,preview ? "effect-check.log" : "arm64-compile.log")))) {
            String line;
            while ((line=reader.readLine())!=null) {
                out.println(line); out.flush();
                if (preview) {
                    if (line.startsWith("PORT_EFFECT_CHECK ")) scanResult=line.substring("PORT_EFFECT_CHECK ".length());
                    if (line.startsWith("PORT_SIZE_CHECK ")) sizeResult=line.substring("PORT_SIZE_CHECK ".length());
                    continue;
                }
                if (rejected==0) rejected=FpsSelection.rejected(line);
                int value=meter.update(line);
                if (value>=0 && !cancelled) progress.accept(value);
                if (line.startsWith("AOT: validated ARM64 cache ")) validated=true;
            }
            int code=child.waitFor();
            if (preview) return !cancelled && code==0 && scanResult!=null ? 0 : 5;
            out.println("UB2_AOT_EXIT code="+code+" validated="+validated);
            if (cancelled) return 5;
            if (code==0 && validated) {
                progress.accept(100);
                return 0;
            }
            if (code!=0 && rejected!=0 && !validated) {
                try (PrintWriter previous=new PrintWriter(new File(logs,"last-fps-validation.log"))) {
                    previous.println("Regional FPS validation rejected "+rejected+" FPS, exit="+code);
                } catch (java.io.IOException ignored) {}
                return -rejected;
            }
            return code==6 ? 6 : 5;
        } finally {
            synchronized(this) {
                if (child.isAlive()) child.destroyForcibly();
                if (process==child) process=null;
            }
        }
    }
}
