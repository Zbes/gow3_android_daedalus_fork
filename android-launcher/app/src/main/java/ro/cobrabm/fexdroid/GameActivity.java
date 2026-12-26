package ro.cobrabm.fexdroid;

import android.app.Activity;
import com.gow3.android.R;
import com.gow3.android.data.FrameGenStorage;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** God of War III-only Android player. Keeps the game surface alive beneath its sliding drawer. */
public final class GameActivity extends Activity {
    private boolean aotRedirecting;
    /** The app's files (application id com.gow3.android), its Linux rootfs and gow3port runtime.
     *  Rootfs programs are launched through the in-tree loader when their PT_INTERP slot cannot
     *  hold the app-private path. */
    private String FILES, ROOT, BASE;
    private volatile int rendererLabel = R.string.renderer_checking;

    int activeRendererLabel() { return rendererLabel; }

    private void rendererStatus(String line) {
        if (line.startsWith("PORT_RENDERER active=sync2 ")) {
            rendererLabel = R.string.renderer_enhanced;
        } else if (line.startsWith("PORT_RENDERER active=classic-fallback")) {
            if (rendererLabel != R.string.renderer_classic) runOnUiThread(() -> {
                if (!destroyed) android.widget.Toast.makeText(this, R.string.renderer_fallback,
                    android.widget.Toast.LENGTH_LONG).show();
            });
            rendererLabel = R.string.renderer_classic;
        } else if (line.equals("PORT_RENDERER active=classic")) {
            rendererLabel = R.string.renderer_classic;
        }
    }
    /** The game (e.g. CUSA01740, with eboot.bin) in shared storage, chosen by the player. */
    private String gameDir;
    /** An optional update folder (e.g. CUSA01740-patch): laid over the game at start. */
    private String updateDir;
    private static final int REQUEST_FOLDER=1, REQUEST_STORAGE=2, REQUEST_GSR2_CAPTURE_ZIP=3;
    private SurfaceHolder pendingHolder;
    private final Handler main=new Handler(Looper.getMainLooper());
    // The native ImGui menu and Android graphics settings share gow3.ini.
    private long hudStamp=Long.MIN_VALUE;
    private int hudTicks;
    private int targetFps;
    private final Runnable framePoll=this::pollFrames;
    private final Runnable hudConfigPoll = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            if (resumed && !waitingForReturn && BASE!=null) {
                long stamp=new File(BASE,"gow3.ini").lastModified();
                if (stamp!=hudStamp || ++hudTicks>=20) {
                    syncHudConfig();
                    hudStamp=stamp;
                    hudTicks=0;
                }
            }
            main.postDelayed(this, 500);
        }
    };
    private void syncHudConfig() {
        if (waitingForReturn || !bionicRuntime() || perfHud == null) return;
        HudConfig cfg = HudConfig.load(new File(BASE, "gow3.ini"));
        targetFps=cfg.targetFps;
        perfHud.setConfiguration(cfg);
        if ((perfHud.getVisibility() == View.VISIBLE) != cfg.enabled) perfHud.setActive(cfg.enabled);
    }
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private FrameLayout screen;
    private SaveListPanel saveList;
    private SurfaceView surface;
    private View scrim, handle;
    private LinearLayout handleItem, soundItem;
    private static final String HANDLE_OPACITY="drawer_handle_opacity";
    private LinearLayout drawer;
    private LinearLayout drawerItems;
    private TextView status;
    private View resume;
    private LinearLayout gameSettingsItem, cheatsItem, graphicsItem, controllerItem, controllerStyleItem, swapFaceItem;
    private TouchControllerOverlay controllerOverlay;
    private PerfHudOverlay perfHud;
    private LinearLayout perfHudItem, frameGenItem, displayModeItem;
    private PadBridge pad;
    private PadRumble rumble;
    private volatile boolean resumed;
    private void updateRumble() {
        if (rumble==null) return;
        if (resumed && hasWindowFocus() && !destroyed &&
                (waitingForReturn ? returnPrompt!=null : !drawerOpen && !imeOpen)) rumble.start();
        else rumble.stop();
    }
    private AudioBridge audio;
    private volatile Process xvfb, game;
    private final GameSuspension suspension = new GameSuspension();
    private boolean presenterReady;
    private volatile boolean waitingForReturn;
    private Process returnOwner;
    private GameResumePrompt returnPrompt;
    private boolean returnGesture, discardReturnTouch;
    private final android.content.BroadcastReceiver screenOff = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) pauseGameplay();
        }
    };
    volatile boolean koreanPatchMenu;
    private volatile int shmid=-1;
    private volatile boolean destroyed;
    private boolean drawerOpen, displayOnly, startingX, hadError, swipeConsumed;
    private float touchX, touchY;
    private boolean edgeGesture, imeOpen, imePolling;
    private final AtomicBoolean imeAnswered=new AtomicBoolean();
    private EditText imeField;
    private AlertDialog imeDialog;

    @Override protected void attachBaseContext(android.content.Context base) {
        android.content.res.Configuration config=new android.content.res.Configuration(base.getResources().getConfiguration());
        config.setLocale(UiText.locale(base));
        super.attachBaseContext(base.createConfigurationContext(config));
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        // A notification may return to an existing game via onNewIntent only.
        // A tap racing a process death must never start a new game.
        if (GameKeepAlive.isReturn(getIntent())) {
            destroyed=true;
            finish();
            return;
        }
        android.content.IntentFilter off = new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, off, android.content.Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff, off);
        FILES=getFilesDir().getAbsolutePath();
        ROOT=FILES+"/rootfs"; BASE=FILES+"/gow3port";
        if (bionicRuntime()) HudConfig.migrateLegacy(this, new File(BASE,"gow3.ini"));
        gameDir=getSharedPreferences("gow3",MODE_PRIVATE).getString("game_dir",null);
        updateDir=getSharedPreferences("gow3",MODE_PRIVATE).getString("update_dir",null);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT>=28) {
            WindowManager.LayoutParams attrs=getWindow().getAttributes();
            attrs.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(attrs);
        }
        displayOnly="x".equals(getIntent().getStringExtra("action"));
        pad=new PadBridge(new File(BASE,"android-pad.state"),
            android.os.Build.VERSION.SDK_INT>=33 && GpuDriverManager.isUb2(this) && !displayOnly
                ? new File(getFilesDir(),"pad-input.v1") : null);
        if (bionicRuntime() && !displayOnly) rumble=new PadRumble(this,pad,this::openDrawer);
        // 0.26's global scan-code workaround would invert a correctly mapped controller.
        pad.useProfiles(this);
        audio=new AudioBridge(new File(BASE,"audio.fifo"));
        audio.setGainDb(Integer.toString(soundGain()));
        buildScreen();
        immersive();
        if (bionicRuntime()) main.post(hudConfigPoll);
    }

    private boolean zeroFg() {
        return getSharedPreferences("gow3",MODE_PRIVATE).getBoolean("port_zerofg",false);
    }
    private boolean lsfg4() {
        return getSharedPreferences("gow3",MODE_PRIVATE).getBoolean("port_lsfg4",false);
    }
    private boolean bionicRuntime() { return GpuDriverManager.supported(this); }

    private boolean runtimeReady;

    /** Installation must finish before choosing presentation or starting native bridges. */
    private void startRuntime(SurfaceHolder holder) {
        if (destroyed || !holder.getSurface().isValid()) return;
        if (runtimeReady) {
            if (bionicRuntime()) startBionic(holder);
            else if (shmid>=0) attach(holder);
            else if (!startingX) { startingX=true; worker.execute(() -> startX(holder)); }
            return;
        }
        if (startingX) return;
        startingX=true;
        worker.execute(() -> {
            try {
                boolean installed=RuntimeInstaller.ensure(GameActivity.this, new File(FILES),
                    message -> main.post(() -> status.setText(UiText.get(GameActivity.this, message))));
                android.util.Log.i("God of War III","runtime installed="+installed);
                main.post(() -> {
                    startingX=false;
                    if (destroyed) return;
                    runtimeReady=true;
                    startRuntime(surface.getHolder());
                });
            } catch (Exception ex) {
                main.post(() -> startingX=false);
                error(ex.toString());
            }
        });
    }

    private void startBionic(SurfaceHolder holder) {
        if (destroyed || !holder.getSurface().isValid()) return;
        try {
            if (Build.VERSION.SDK_INT < 30) throw new java.io.IOException("Bionic runtime requires Android 11 or newer");
            Gow3Present.initialize(this);
            syncHudConfig();
            updatePresentationRate();
            String result=Gow3Present.start(holder,BASE+"/present.sock","1".equals(setting("android_fullscreen")));
            if (!result.startsWith("bridge running:")) throw new java.io.IOException(result);
            presenterReady=true;
            prepareGameReturn();
            if (!displayOnly && game==null && !startingX) {
                startingX=true;
                worker.execute(() -> {
                    if (audio!=null) audio.start();
                    if (audio==null || !audio.awaitReady(5000)) { error("Android audio bridge could not start"); return; }
                    startGame();
                });
            }
            pollFrames();
            if (!imePolling) { imePolling=true; pollIme(); }
        } catch (Exception ex) { error(ex.toString()); }
    }

    private int dp(float n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private TextView text(String value, int size, int color) {
        TextView t=new TextView(this); t.setText(UiText.get(this, value)); t.setTextSize(size); t.setTextColor(color); return t;
    }
    private FrameLayout.LayoutParams frame(int width,int height,int gravity) {
        return new FrameLayout.LayoutParams(width,height,gravity);
    }
    private void fitSurface(int width,int height) {
        if (width<=0 || height<=0) return;
        int w=width, h=height;
        if (!"1".equals(setting("android_fullscreen"))) {
            if ((long)w*9>(long)h*16) w=h*16/9; else h=w*9/16;
        }
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)surface.getLayoutParams();
        if (p.width==w && p.height==h) return;
        p.width=w; p.height=h;
        // Not during the layout pass that reported the size.
        surface.post(() -> surface.setLayoutParams(p));
    }

    private void buildScreen() {
        screen=new FrameLayout(this); screen.setBackgroundColor(Color.BLACK);
        // The video chooses fit/stretch independently of the immersive touch window.
        // Transient system bars must not move the controls or resize the video.
        if (Build.VERSION.SDK_INT>=30) {
            screen.setOnApplyWindowInsetsListener((v,insets) -> {
                if (v.getPaddingLeft()!=0 || v.getPaddingTop()!=0 ||
                    v.getPaddingRight()!=0 || v.getPaddingBottom()!=0) v.setPadding(0,0,0,0);
                v.post(() -> fitSurface(v.getWidth(),v.getHeight()));
                return insets;
            });
        }
        surface=new SurfaceView(this);
        screen.addView(surface,frame(-1,-1,Gravity.CENTER));
        // The game is 16:9: the largest 16:9 area of the screen, black bars around it (a foldable's
        // near-square inner screen, a tall cover screen). Refitted when folding or rotating.
        screen.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            fitSurface(Math.max(1,r-l-v.getPaddingLeft()-v.getPaddingRight()),
                       Math.max(1,b-t-v.getPaddingTop()-v.getPaddingBottom()));
            if (Build.VERSION.SDK_INT>=30 && (r-l!=or-ol || b-t!=ob-ot))
                v.requestApplyInsets();
        });
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {
                surfaceRequest=-1;
                if (!hasGame()) {
                    pendingHolder=h;
                    error("Game folder is unavailable. Return to the launcher and choose it again.");
                } else startRuntime(h);
            }
            @Override public void surfaceChanged(SurfaceHolder h,int format,int w,int height) {}
            @Override public void surfaceDestroyed(SurfaceHolder h) {
                presenterReady=false;
                if (!bionicRuntime()) DisplayBridge.stop();
            }
        });
        surface.setOnTouchListener((v,e) -> {
            if (shmid<0 || drawerOpen) return true;
            XInput.moveTo(Math.round(e.getX()*1280/Math.max(1,v.getWidth())),
                          Math.round(e.getY()*720/Math.max(1,v.getHeight())));
            if (e.getActionMasked()==MotionEvent.ACTION_DOWN) XInput.button(1,true);
            if (e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL)
                XInput.button(1,false);
            return true;
        });
        status=text("Starting God of War III…",18,ConsoleUi.ICE); status.setGravity(Gravity.CENTER);
        screen.addView(status,frame(-1,-1,Gravity.CENTER));
        status.setClickable(false);

        controllerOverlay=new TouchControllerOverlay(this,pad,!bionicRuntime() && "1".equals(setting("overlay_mouse")));
        controllerOverlay.setVisibility(controllerEnabled() ? View.VISIBLE : View.GONE);
        if(perfHud!=null) perfHud.invalidate();
        screen.addView(controllerOverlay,frame(-1,-1,Gravity.CENTER));
        if(bionicRuntime() && !displayOnly) saveList=new SaveListPanel(this,screen,pad,
            new File(BASE),()->{ if(drawerOpen)closeDrawer(); });
        // Upstream-style draggable HUD stays above the controller and below the drawer.
        perfHud=new PerfHudOverlay(this);
        perfHud.avoidControls(controllerOverlay);
        screen.addView(perfHud,frame(-1,-1,Gravity.CENTER));
        if (bionicRuntime()) {
            HudConfig initialHud=HudConfig.load(new File(BASE,"gow3.ini"));
            perfHud.setConfiguration(initialHud);
            perfHud.setActive(initialHud.enabled);
        } else perfHud.setActive(getSharedPreferences("gow3",MODE_PRIVATE).getBoolean("performance_hud",false));

        handle=new View(this);
        GradientDrawable grip=new GradientDrawable(); grip.setColor(0xff87deff); grip.setCornerRadius(dp(4));
        handle.setAlpha(handleOpacity()/100f);
        handle.setBackground(grip); handle.setContentDescription(UiText.get(this,"Open game menu"));
        screen.addView(handle,frame(dp(4),dp(44),Gravity.LEFT|Gravity.CENTER_VERTICAL));
        handle.setOnClickListener(v -> openDrawer());

        scrim=new View(this); scrim.setBackgroundColor(0x85000920); scrim.setElevation(dp(8));
        scrim.setVisibility(View.GONE); scrim.setOnClickListener(v -> closeDrawer());
        screen.addView(scrim,frame(-1,-1,Gravity.FILL));

        drawer=new LinearLayout(this); drawer.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable panel=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xfd08488f,0xfc052857,0xfe021535});
        drawer.setBackground(panel);
        drawer.setElevation(dp(16)); drawer.setVisibility(View.GONE);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(22),dp(16),dp(22),dp(13));
        TextView title=text("Quick menu",23,ConsoleUi.WHITE);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        title.setAccessibilityHeading(true);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1f));
        android.widget.TextClock clock=new android.widget.TextClock(this);
        clock.setFormat12Hour("h:mm a"); clock.setFormat24Hour("HH:mm");
        clock.setTextColor(ConsoleUi.SECONDARY); clock.setTextSize(14);
        header.addView(clock);
        drawer.addView(header,new LinearLayout.LayoutParams(-1,-2));
        drawer.addView(ConsoleUi.rule(this),new LinearLayout.LayoutParams(-1,dp(1)));
        drawerItems=new LinearLayout(this); drawerItems.setOrientation(LinearLayout.VERTICAL);
        drawerItems.setPadding(dp(12),0,dp(12),dp(12));
        DrawerScrollView drawerScroll=new DrawerScrollView(this);
        drawerScroll.setFillViewport(false);
        drawerScroll.addView(drawerItems);
        // Keep the touch and controller hints visible while the list scrolls.
        LinearLayout body=new LinearLayout(this);
        body.addView(drawerScroll,new LinearLayout.LayoutParams(0,-1,1));
        View edge=new View(this); edge.setBackgroundColor(0x558de6ff);
        body.addView(edge,new LinearLayout.LayoutParams(dp(1),-1));
        drawer.addView(body,new LinearLayout.LayoutParams(-1,0,1));

        section("Game");
        resume=menuItem("ic_play","Resume game",null,() -> closeDrawer());
        /* Game settings 与 Cheats 两个入口已隐藏（对应 SettingsDialog.showGame()/showCheats() 也已
         * 注释掉）：它们写的 ini 键在本仓库的启动链路里没有消费方，作弊更是根本没装 hook——Android
         * 走 FEXCore JIT，probe.c 的 install_cheats() 被 `#if defined(GUEST_CPU_NATIVE)` 编译掉了。
         * 留着入口只会让玩家以为改了有用。接通后把下面两段取消注释即可。
        gameSettingsItem=menuItem("ic_settings","Game settings","",() -> {
            closeDrawer();
            new SettingsDialog(this,new File(BASE,"gow3.ini"),this::restartGame).showGame();
        });
        cheatsItem=menuItem("ic_cheats","Cheats","",() -> {
            closeDrawer();
            new SettingsDialog(this,new File(BASE,"gow3.ini"),this::restartGame).showCheats();
        });
         */
        menuItem("ic_refresh","Restart game","Unsaved progress is lost",() -> ConsoleUi.dialog(this)
            .setTitle(UiText.get(this, "Restart God of War III?")).setMessage(UiText.get(this, "Any unsaved progress will be lost."))
            .setNegativeButton(UiText.get(this, "Cancel"),null).setPositiveButton(UiText.get(this, "Restart"),(dialog,which) -> restartGame()).show());

        section("Graphics");
        displayModeItem=menuItem("ic_fullscreen","Screen mode","",() -> {
            closeDrawer();
            new SettingsDialog(this,new File(BASE,"gow3.ini"),this::restartGame)
                .showDisplayMode(() -> {immersive();refreshDrawer();});
        });
        // Graphics 入口只保留运行时真正消费的那几项：upscaler / preset / sharpen / sharpness /
        // show_fps / fps_limit。原来的 CPU 核心（thor_cpus）、特效（effect_*）、模型细节
        // （model_lod）在本仓库启动链路没有消费方，已在 SettingsDialog.show() 里注释掉。
        // fps_limit 的摘要取值域与 SettingsDialog.FPS_VALUES 和运行时 FPS_LIMITS
        // （30/60/120/240/0）对齐。
        graphicsItem=menuItem("ic_tune","Graphics settings","",() -> {
            closeDrawer();
            new SettingsDialog(this,new File(BASE,"gow3.ini"),() -> {
                immersive();
                restartGame();
            }).show();
        });

        if (bionicRuntime()) {
            frameGenItem=menuItem("ic_frames","Frame generation","Off",this::chooseFrameGeneration);
        }
        perfHudItem=menuItem("dash_speed","Performance HUD","",() -> {
            if (bionicRuntime()) {
                HudControls.show(this,new File(BASE,"gow3.ini"),() -> { syncHudConfig(); refreshDrawer(); });
            } else {
                boolean on=!getSharedPreferences("gow3",MODE_PRIVATE).getBoolean("performance_hud",false);
                getSharedPreferences("gow3",MODE_PRIVATE).edit().putBoolean("performance_hud",on).apply();
                if (perfHud!=null) perfHud.setActive(on);
                setDetail(perfHudItem,on ? "On" : "Off");
            }
        });

        soundItem=menuItem("ic_tune",getString(R.string.port_audio_gain),"",this::chooseSoundGain);
        handleItem=menuItem("ic_tune",getString(R.string.drawer_opacity),"",this::chooseHandleOpacity);

        // GSR2 is currently a spatial-only filter. Hide temporal/stage
        // capture controls: they cannot complete a temporal history capture
        // and must not mislead the user. Their diagnostic code is retained
        // for when native motion/jitter reconstruction resumes.

        section("Controls");
        controllerItem=menuItem("ic_gamepad","On-screen controller","",() -> {
            boolean enabled=!controllerEnabled();
            getSharedPreferences("gow3",MODE_PRIVATE).edit().putBoolean("controller_overlay",enabled).apply();
            controllerOverlay.release();
            closeDrawer();
        });
        controllerStyleItem=menuItem("ic_gamepad","Controller style","",this::chooseControllerStyle);
        swapFaceItem=menuItem("ic_gamepad","Swap Square/Triangle","",() -> {
            String key=swapKey(pad.profileId());
            if (key==null) {
                setDetail(swapFaceItem,"Press a controller button first");
                return;
            }
            boolean enabled=!pad.swapped();
            getSharedPreferences("gow3",MODE_PRIVATE).edit().putBoolean(key,enabled).apply();
            pad.setSwapFaceButtons(enabled);
            setDetail(swapFaceItem,enabled ? "On" : "Off");
        });
        menuItem("ic_edit","Edit controller layout","Drag and resize the buttons",() -> {
            getSharedPreferences("gow3",MODE_PRIVATE).edit().putBoolean("controller_overlay",true).apply();
            closeDrawer();
            controllerOverlay.edit(null);
        });
        menuItem("ic_restore","Reset controller layout",null,() -> {
            controllerOverlay.resetLayout();
            closeDrawer();
        });

        section("Exit");
        menuItem("ic_home","Return to launcher",null,() -> confirmExit(true));
        menuItem("ic_exit","Quit game",null,() -> confirmExit(false));

        drawer.addView(ConsoleUi.rule(this),new LinearLayout.LayoutParams(-1,dp(1)));
        TextView hint=text("A / ✕  Select       B / ○  Back",14,ConsoleUi.WHITE);
        hint.setPadding(dp(22),dp(10),dp(12),0);
        drawer.addView(hint,new LinearLayout.LayoutParams(-1,-2));
        TextView swipe=text("Swipe left to resume",12,ConsoleUi.SECONDARY);
        swipe.setPadding(dp(22),dp(3),dp(12),dp(12));
        drawer.addView(swipe,new LinearLayout.LayoutParams(-1,-2));
        screen.addView(drawer,frame(Math.min(dp(352),getResources().getDisplayMetrics().widthPixels),-1,Gravity.LEFT));
        setContentView(screen);
    }

    private int handleOpacity() {
        int value=getSharedPreferences("gow3",MODE_PRIVATE).getInt(HANDLE_OPACITY,70);
        return Math.max(0,Math.min(value,100));
    }

    private int soundGain() {
        int db=getSharedPreferences("gow3",MODE_PRIVATE).getInt("audio_gain_db",0);
        return StereoGain.levelDb(StereoGain.levelIndex(db));
    }
    private String soundLabel(int db) {
        return db==0 ? getString(R.string.port_audio_default) : "Stereo · +"+db+" dB";
    }
    private void chooseSoundGain() {
        String[] labels=new String[StereoGain.levelCount()];
        for (int i=0;i<labels.length;++i) labels[i]=soundLabel(StereoGain.levelDb(i));
        ConsoleUi.dialog(this).setTitle(getString(R.string.port_audio_gain))
            .setSingleChoiceItems(labels,StereoGain.levelIndex(soundGain()),(dialog,which) -> {
                int db=StereoGain.levelDb(which);
                getSharedPreferences("gow3",MODE_PRIVATE).edit().putInt("audio_gain_db",db).apply();
                if (audio!=null) audio.setGainDb(Integer.toString(db));
                setDetail(soundItem,labels[which]);
                dialog.dismiss();
            }).setNegativeButton(UiText.get(this,"Cancel"),null).show();
    }

    private void chooseHandleOpacity() {
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24),dp(12),dp(24),dp(14));
        LinearLayout preview=new LinearLayout(this);
        preview.setGravity(Gravity.CENTER_VERTICAL);
        View swatch=new View(this);
        GradientDrawable grip=new GradientDrawable();
        grip.setColor(0xff87deff);
        grip.setCornerRadius(dp(4));
        swatch.setBackground(grip);
        preview.addView(swatch,new LinearLayout.LayoutParams(dp(4),dp(44)));
        TextView percent=text("",19,ConsoleUi.ICE);
        percent.setPadding(dp(16),0,0,0);
        preview.addView(percent);
        box.addView(preview);
        android.widget.SeekBar bar=new android.widget.SeekBar(this);
        bar.setMax(100);
        bar.setKeyProgressIncrement(5);
        bar.setContentDescription(getString(R.string.drawer_opacity));
        bar.setMinHeight(dp(48));
        int start=handleOpacity();
        bar.setProgress(start);
        swatch.setAlpha(start/100f);
        percent.setText(start+"%");
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar slider,int value,boolean user) {
                swatch.setAlpha(value/100f);
                percent.setText(value+"%");
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar slider) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar slider) {}
        });
        box.addView(bar,new LinearLayout.LayoutParams(-1,dp(52)));
        box.addView(text(getString(R.string.drawer_opacity_hint),14,ConsoleUi.SECONDARY));
        ConsoleUi.dialog(this).setTitle(getString(R.string.drawer_opacity)).setView(box)
            .setNegativeButton(getString(R.string.popup_cancel),null)
            .setPositiveButton(getString(R.string.popup_apply),(dialog,which) -> {
                int value=bar.getProgress();
                getSharedPreferences("gow3",MODE_PRIVATE).edit().putInt(HANDLE_OPACITY,value).apply();
                handle.setAlpha(value/100f);
                setDetail(handleItem,value+"%");
            }).show();
        bar.requestFocus();
    }

    private void chooseControllerStyle() {
        String[] choices={UiText.get(this,"Actions"),UiText.get(this,"Classic")};
        int selected=ControllerStyle.CLASSIC.equals(ControllerStyle.read(this))?1:0;
        ConsoleUi.dialog(this).setTitle(UiText.get(this,"Controller style"))
            .setSingleChoiceItems(choices,selected,(dialog,which) -> {
                String style=which==1?ControllerStyle.CLASSIC:ControllerStyle.ACTIONS;
                if (controllerOverlay.setStyle(style)) {
                    refreshDrawer();
                    dialog.dismiss();
                } else android.widget.Toast.makeText(this,
                    UiText.get(this,"The settings could not be saved."),android.widget.Toast.LENGTH_SHORT).show();
            }).setNegativeButton(UiText.get(this,"Cancel"),null).show();
    }

    private void confirmExit(boolean toLauncher) {
        ConsoleUi.dialog(this)
            .setTitle(UiText.get(this,toLauncher ? "Return to launcher?" : "Quit God of War III?"))
            .setMessage(UiText.get(this,"Any unsaved progress will be lost."))
            .setNegativeButton(UiText.get(this,"Cancel"),null)
            .setPositiveButton(UiText.get(this,toLauncher ? "Return" : "Quit"),(dialog,which) -> {
                if(toLauncher) {
                    Intent home=new Intent(this,com.gow3.android.MainActivity.class);
                    home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    home.putExtra(com.gow3.android.MainActivity.EXTRA_SHOW_LAUNCHER,true);
                    startActivity(home);
                    finish();
                } else {
                    // Close both activities. onDestroy stops the core, audio and presenter.
                    finishAffinity();
                }
            }).show();
    }

    private void returnToArm64Launcher() {
        if (destroyed || isFinishing()) return;
        Intent home=new Intent(this,com.gow3.android.MainActivity.class);
        home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        home.putExtra(com.gow3.android.MainActivity.EXTRA_SHOW_LAUNCHER,true);
        home.putExtra(com.gow3.android.MainActivity.EXTRA_START_AFTER_AOT,true);
        startActivity(home);
        finish();
    }

    private void restartGame() {
        closeDrawer(); status.setText(UiText.get(this, "Restarting God of War III…")); status.setVisibility(View.VISIBLE);
        if (GpuDriverManager.isUb2(this)) {
            if (aotRedirecting) return;
            aotRedirecting=true;
            worker.execute(() -> { stopGame(); main.post(this::returnToArm64Launcher); });
            return;
        }
        if (!runtimeReady) { startPending(); return; }
        worker.execute(() -> { stopGame(); startGame(); });
    }

    /** An accessible heading above a group of menu rows. */
    private void section(String name) {
        TextView t=text(name.toUpperCase(java.util.Locale.ROOT),12,ConsoleUi.ICE);
        t.setAccessibilityHeading(true); t.setLetterSpacing(0.09f); t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(10),dp(13),0,dp(6));
        drawerItems.addView(t,new LinearLayout.LayoutParams(-1,-2));
    }

    /** A menu row: icon, title and an optional second line (null: none; "" filled by refreshDrawer).
     *  Focusable for the gamepad, with a blue highlight when focused or pressed. */
    private LinearLayout menuItem(String icon,String title,String detail,Runnable action) {
        LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(dp(10),dp(8),dp(10),dp(8));
        row.setFocusable(true); row.setClickable(true); row.setTag(action); row.setOnClickListener(v -> ((Runnable)row.getTag()).run());
        row.setBackground(ConsoleUi.focus(this,false));

        android.widget.ImageView image=new android.widget.ImageView(this);
        int id=getResources().getIdentifier(icon,"drawable",getPackageName());
        if (id!=0) image.setImageResource(id);
        image.setColorFilter(0xffe5f6ff);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(24),dp(24)); ip.rightMargin=dp(14);
        row.addView(image,ip);

        LinearLayout texts=new LinearLayout(this); texts.setOrientation(LinearLayout.VERTICAL);
        TextView name=text(title,16,ConsoleUi.WHITE);
        name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        texts.addView(name);
        if (detail!=null) {
            TextView second=text(detail,12,ConsoleUi.SECONDARY); second.setTag("detail");
            texts.addView(second);
        }
        row.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.bottomMargin=dp(4);
        row.setMinimumHeight(dp(48));
        drawerItems.addView(row,lp); return row;
    }
    private static void setDetail(LinearLayout row,String value) {
        TextView detail=row==null ? null : (TextView)row.findViewWithTag("detail");
        if (detail!=null) detail.setText(UiText.get(detail.getContext(), value));
    }
    /** 抽屉里的一行不可用时：不可点击、不可获焦（手柄/键盘导航会跳过它），并整体变灰。
     *  action 存在 row 的 tag 里，监听器保持挂着——setClickable(false) 会让点击不再分发，
     *  这样重新启用时不必再重挂一次监听器。 */
    private static void setRowEnabled(LinearLayout row,boolean on) {
        if (row==null) return;
        row.setClickable(on);
        row.setFocusable(on);
        row.setAlpha(on ? 1.0f : 0.4f);
    }
    private void chooseFrameGeneration() {
        boolean sync2=rendererLabel==R.string.renderer_enhanced;
        boolean zeroAvailable=sync2 && GpuDriverManager.hasZeroFg(this);
        boolean liteSelected=sync2 && ("fsr41".equals(setting("port_scaler")) || "npu15".equals(setting("port_scaler"))) &&
            GpuDriverManager.hasLitePack(this);
        new FrameGenDialog(this,new File(BASE),zeroAvailable,liteSelected,this::refreshDrawer).show();
    }

    private String swapKey(int id) { return PadProfiles.swapKey(this,id); }

    private void refreshDrawer() {
        setDetail(handleItem,handleOpacity()+"%");
        setDetail(soundItem,soundLabel(soundGain()));
        setDetail(displayModeItem,"1".equals(setting("android_fullscreen")) ? "Stretch to fill" : "Centered 16:9");
        /* gameSettingsItem / cheatsItem 的摘要随上面两个入口一起注释掉了（接回来时一起放开）。
        java.util.List<String> game=new java.util.ArrayList<>();
        if (!"0".equals(setting("skip_network_choice"))) game.add("Offline start");
        if ("1".equals(setting("debug_camera"))) game.add("free camera");
        if ("1".equals(setting("debug_menu"))) game.add("debug menu");
        setDetail(gameSettingsItem,game.isEmpty() ? "Online/offline screen shown" : String.join(" · ",game));
        java.util.List<String> cheats=new java.util.ArrayList<>();
        if ("1".equals(setting("cheat_health"))) cheats.add("infinite health");
        if ("1".equals(setting("cheat_item"))) cheats.add("infinite items");
        setDetail(cheatsItem,cheats.isEmpty() ? "Off" : String.join(" · ",cheats));
         */
        String displayResolution=setting("render_resolution");
        if (displayResolution==null || displayResolution.isEmpty()) displayResolution="720p";
        String limit=FpsSelection.selected(setting("fps_limit"),setting("engine_fps"));
        String scalerSummary = perfHud == null ? "" : perfHud.drawerScaler();
        setDetail(graphicsItem,displayResolution+" · "+limit+" FPS"+
                (scalerSummary.isEmpty() ? "" : " · "+scalerSummary));
        setDetail(controllerItem,controllerEnabled() ? "On" : "Off");
        setDetail(controllerStyleItem,ControllerStyle.CLASSIC.equals(ControllerStyle.read(this))?"Classic":"Actions");
        if (bionicRuntime()) {
            HudConfig cfg = HudConfig.load(new File(BASE,"gow3.ini"));
            String align = cfg.anchor == 0 ? "Left" : cfg.anchor == 4 ? "Center" : "Right";
            String vertical = cfg.vertical == 0 ? "Top" : cfg.vertical == 1 ? "Center" : "Bottom";
            setDetail(perfHudItem,(cfg.enabled ? "On" : "Off") + " · " + align + " / " + vertical);
        } else {
            setDetail(perfHudItem,getSharedPreferences("gow3",MODE_PRIVATE)
                    .getBoolean("performance_hud",false) ? "On" : "Off");
        }
        if (frameGenItem!=null) {
            int multiplier=getSharedPreferences("gow3",MODE_PRIVATE)
                    .getInt("framegen_multiplier",0);
            boolean zero=zeroFg();
            String engine=zero ? "ZeroFG 1.3" : lsfg4() ? "LSFG 4.0" : "LSFG 3.1";
            setDetail(frameGenItem,multiplier<2 ? "Off" :
                zero && rendererLabel==R.string.renderer_classic ? getString(R.string.zero_unavailable) :
                getString(R.string.fg_request,engine,multiplier));
        }
        setDetail(swapFaceItem,pad.swapped() ? "On" : "Off");
    }

    private void openDrawer() {
        if (waitingForReturn || drawerOpen || (saveList!=null && saveList.visible())) return;
        drawerOpen=true; menuAxis=0; updateRumble(); controllerOverlay.release(); pad.reset(); if (!bionicRuntime()) XInput.button(1,false);
        refreshDrawer();
        controllerOverlay.setVisibility(View.GONE);
        handle.setVisibility(View.GONE);
        scrim.animate().cancel(); drawer.animate().cancel();
        scrim.setAlpha(0); scrim.setVisibility(View.VISIBLE); scrim.animate().alpha(1).setDuration(200).start();
        drawer.setTranslationX(-drawer.getLayoutParams().width); drawer.setVisibility(View.VISIBLE);
        drawer.animate().translationX(0).setDuration(220).start(); resume.requestFocusFromTouch();
    }
    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen=false; updateRumble(); pad.reset();
        controllerOverlay.setVisibility(controllerEnabled() ? View.VISIBLE : View.GONE);
        if(perfHud!=null) perfHud.invalidate();
        scrim.animate().cancel(); drawer.animate().cancel();
        scrim.animate().alpha(0).setDuration(180).withEndAction(() -> scrim.setVisibility(View.GONE)).start();
        drawer.animate().translationX(-drawer.getLayoutParams().width).setDuration(200)
            .withEndAction(() -> { drawer.setVisibility(View.GONE); handle.setVisibility(View.VISIBLE); surface.requestFocus(); }).start();
        immersive();
    }

    private void immersive() {
        // Both video modes use an immersive Android window. The single
        // fullscreen setting selects centered 16:9 vs stretch; it never changes
        // the touch coordinate space or reveals system bars.
        boolean fullscreen="1".equals(setting("android_fullscreen"));
        if (bionicRuntime()) Gow3Present.updateFullscreen(fullscreen);
        int flags=
            (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
             View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
             View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        getWindow().getDecorView().setSystemUiVisibility(flags);
        if (Build.VERSION.SDK_INT>=30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c=getWindow().getInsetsController();
            if (c!=null) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            }
        }
        if (screen!=null) screen.post(() -> {
            if (Build.VERSION.SDK_INT>=30) screen.requestApplyInsets();
            fitSurface(Math.max(1,screen.getWidth()-screen.getPaddingLeft()-screen.getPaddingRight()),
                       Math.max(1,screen.getHeight()-screen.getPaddingTop()-screen.getPaddingBottom()));
        });
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) {
            protectGame();
            immersive();
            prepareGameReturn();
            updateRumble();
        } else {
            returnGesture=false;
            if (rumble!=null) rumble.stop();
            if (pad!=null) pad.reset();
        }
    }
    @Override public void onBackPressed() {
        if (waitingForReturn) return;
        if(saveList!=null && saveList.visible()) { saveList.cancel(); return; }
        if (drawerOpen) closeDrawer(); else openDrawer();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action=e.getActionMasked();
        if (waitingForReturn) {
            if (action==MotionEvent.ACTION_DOWN) returnGesture=returnPrompt!=null;
            if (returnGesture) super.dispatchTouchEvent(e);
            if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) returnGesture=false;
            return true;
        }
        if (discardReturnTouch) {
            if (action!=MotionEvent.ACTION_DOWN) return true;
            discardReturnTouch=false;
        }
        if (saveList!=null && saveList.visible()) {
            edgeGesture=false; swipeConsumed=false;
            return super.dispatchTouchEvent(e);
        }
        if (e.getActionMasked()==MotionEvent.ACTION_DOWN) {
            swipeConsumed=false;
            touchX=e.getX(); touchY=e.getY();
            edgeGesture=!drawerOpen && touchX<dp(28);
        }
        if (swipeConsumed) return true;
        if (e.getActionMasked()==MotionEvent.ACTION_MOVE) {
            float dx=e.getX()-touchX, dy=e.getY()-touchY;
            if (edgeGesture && dx>dp(40) && Math.abs(dy)<dp(90)) {
                openDrawer(); edgeGesture=false; swipeConsumed=true; return true;
            }
            if (drawerOpen && dx< -dp(70) && Math.abs(dy)<dp(90)) {
                MotionEvent cancel=MotionEvent.obtain(e); cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel); cancel.recycle();
                closeDrawer(); swipeConsumed=true; return true;
            }
        }
        if (edgeGesture) {
            if (e.getActionMasked()==MotionEvent.ACTION_UP) { edgeGesture=false; openDrawer(); }
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (pad!=null && pad.consumeResumeKey(e)) return true;
        if (waitingForReturn) {
            int key=e.getKeyCode();
            if (key==KeyEvent.KEYCODE_VOLUME_UP || key==KeyEvent.KEYCODE_VOLUME_DOWN ||
                    key==KeyEvent.KEYCODE_VOLUME_MUTE) return super.dispatchKeyEvent(e);
            return true;
        }
        if(saveList!=null && saveList.key(e)) return true;
        int code=PadBridge.buttonCode(e);
        if (code==KeyEvent.KEYCODE_BACK || code==KeyEvent.KEYCODE_BUTTON_MODE) {
            if (e.getAction()==KeyEvent.ACTION_UP) onBackPressed(); return true;
        }
        if (drawerOpen) {
            if (e.getAction()==KeyEvent.ACTION_DOWN && e.isFromSource(android.view.InputDevice.SOURCE_GAMEPAD)) {
                pad.selectProfile(e.getDeviceId());
                setDetail(swapFaceItem,pad.swapped() ? "On" : "Off");
            }
            if (code==KeyEvent.KEYCODE_BUTTON_B) {
                if (e.getAction()==KeyEvent.ACTION_UP && !e.isCanceled()) closeDrawer(); return true;
            }
            if (code==KeyEvent.KEYCODE_BUTTON_A) {
                if (e.getAction()==KeyEvent.ACTION_UP && !e.isCanceled()) {
                    View item=drawerItems.findFocus();
                    if (item!=null && item.isClickable() && item.isEnabled()) item.performClick();
                    else resume.requestFocusFromTouch();
                }
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (imeGamepad(e)) return true;
        if (pad.key(e)) {
            if (rumble!=null && e.getAction()==KeyEvent.ACTION_DOWN) rumble.active(e.getDeviceId());
            return true;
        }
        if (shmid>=0 && e.getScanCode()>0 && e.getScanCode()+8<=255) {
            XInput.key(e.getScanCode()+8,e.getAction()==KeyEvent.ACTION_DOWN); return true;
        }
        return super.dispatchKeyEvent(e);
    }
    private int menuAxis;
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (pad!=null && pad.consumeResumeMotion(e)) return true;
        if (waitingForReturn) return true;
        if (drawerOpen && e.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK)) {
            float y=e.getAxisValue(MotionEvent.AXIS_HAT_Y);
            if (y==0) y=e.getAxisValue(MotionEvent.AXIS_Y);
            int direction=y>0.60f ? 1 : y< -0.60f ? -1 : 0;
            if (direction!=0 && direction!=menuAxis) {
                View current=drawerItems.findFocus();
                View next=current==null ? resume : current.focusSearch(direction>0?View.FOCUS_DOWN:View.FOCUS_UP);
                if (next!=null && next.getParent()==drawerItems) next.requestFocusFromTouch();
            }
            if (direction!=0 || Math.abs(y)<0.35f) menuAxis=direction;
            return true;
        }
        if (pad.motion(e)) {
            if (rumble!=null && pad.source()==e.getDeviceId()) rumble.active(e.getDeviceId());
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }
    private boolean controllerEnabled() {
        return getSharedPreferences("gow3",MODE_PRIVATE).getBoolean("controller_overlay",false);
    }
    private boolean screenInteractive() {
        android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
        return power == null || power.isInteractive();
    }
    private void protectGame() {
        Process owner=game;
        if (owner==null || destroyed || displayOnly || !resumed || !screenInteractive() || !bionicRuntime()) return;
        GameKeepAlive.start(this,owner,"ko".equals(UiText.locale(this).getLanguage()),R.drawable.ic_gamepad);
    }

    private void pauseGameplay() {
        // Only the Bionic shell supplies the validated PID marker. A transient
        // focus loss (permission dialog, notification shade) is not a stop.
        if (destroyed || displayOnly || !bionicRuntime()) return;
        if (!waitingForReturn) {
            waitingForReturn=true;
            if (game!=null) recordEvent("suspend keepAlive="+GameKeepAlive.status(game));
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            pad.setResumeGate(this::confirmReturn);
            controllerOverlay.release();
            frameWatch.reset();
            publishPairRate(0);
            perfHud.setActive(false);
            audio.pause();
        }
        clearReturnPrompt();
        updateRumble();
        suspension.setBackground(true);
    }

    private boolean inForeground() {
        if (!resumed || destroyed || isFinishing() || !hasWindowFocus() || !screenInteractive()) return false;
        android.app.KeyguardManager lock=getSystemService(android.app.KeyguardManager.class);
        return lock==null || !lock.isKeyguardLocked();
    }

    private boolean presenterAvailable() {
        return presenterReady && surface.getHolder().getSurface().isValid();
    }

    private void prepareGameReturn() {
        if (!waitingForReturn || !inForeground()) return;
        Process owner=suspension.pendingConfirmation();
        if (owner==null) {
            // Nothing was stopped (setup, failed start or a child that exited).
            pad.setResumeGate(null);
            finishGameReturn();
            return;
        }
        if (owner!=game || owner==returnOwner || !presenterAvailable()) return;
        clearReturnPrompt();
        returnOwner=owner;
        returnPrompt=buildReturnPrompt();
        screen.addView(returnPrompt,frame(-1,-1,Gravity.FILL));
        if (rumble!=null) rumble.setReturnPrompt(returnPrompt);
        updateRumble(); // USB input must be available even over the drawer.
    }

    private GameResumePrompt buildReturnPrompt() {
        return new GameResumePrompt(this, getString(R.string.resume_game_hint),
                getString(R.string.resume_game_button), v -> {
                    if (returnPrompt==v) confirmReturn();
                });
    }

    private void confirmReturn() {
        if (!waitingForReturn || returnPrompt==null || returnOwner!=game ||
                !inForeground() || !presenterAvailable()) return;
        // Neutralize the pad while the child is still stopped. The input
        // bridge consumes the release of the button used to confirm.
        pad.setResumeGate(null);
        if (!suspension.confirmResume(returnOwner)) {
            pad.setResumeGate(this::confirmReturn);
            return;
        }
        recordEvent(suspension.resumeReport()+" keepAlive="+GameKeepAlive.status(game));
        finishGameReturn();
    }

    private void clearReturnPrompt() {
        if (rumble!=null) rumble.setReturnPrompt(null);
        if (returnPrompt!=null) screen.removeView(returnPrompt);
        returnPrompt=null;
        returnOwner=null;
        returnGesture=false;
        edgeGesture=false;
        swipeConsumed=false;
        discardReturnTouch=true; // Wait for a fresh DOWN before dispatching to the game.
    }

    private void finishGameReturn() {
        clearReturnPrompt();
        waitingForReturn=false;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        restoreGameOutputs();
        updateRumble();
    }

    private void restoreGameOutputs() {
        if (perfHud!=null) {
            if (bionicRuntime()) syncHudConfig();
            else perfHud.setActive(getSharedPreferences("gow3",MODE_PRIVATE).getBoolean("performance_hud",false));
        }
        if (audio!=null) audio.resume();
    }
    @Override protected void onStop() {
        pauseGameplay();
        super.onStop();
    }
    @Override protected void onPause() {
        // Transient focus changes and visible dialogs must not stop gameplay.
        if (!screenInteractive()) pauseGameplay();
        resumed=false; frameWatch.reset(); updateRumble(); publishPairRate(0);
        if (perfHud!=null) perfHud.setActive(false);
        if (controllerOverlay!=null) controllerOverlay.release();
        if (pad!=null) pad.reset();
        if (audio!=null) audio.pause();
        super.onPause();
    }
    @Override protected void onResume() {
        super.onResume(); resumed=true; hudStamp=Long.MIN_VALUE;
        protectGame();
        if (waitingForReturn) prepareGameReturn();
        else restoreGameOutputs();
        updateRumble();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if (destroyed || game==null) return;
        recordEvent("config uiMode="+config.uiMode+" orientation="+config.orientation+
                " keepAlive="+GameKeepAlive.status(game));
        if (resumed && hasWindowFocus()) immersive();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Deterministic UI checks over ADB, using the same handlers as the actual controls.
        String action=intent.getStringExtra("ui_action");
        if ("open-menu".equals(action)) openDrawer();
        if ("close-menu".equals(action)) closeDrawer();
    }

    private Process process(String... args) throws java.io.IOException {
        ProcessBuilder b=new ProcessBuilder(args).redirectErrorStream(true);
        Map<String,String> env=b.environment(); env.clear();
        String target=args.length>1 && args[0].equals(ROOT+"/usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1") ? args[1] : args[0];
        env.put("PATH",ROOT+"/usr/bin:"+ROOT+"/bin:/system/bin");
        env.put("HOME",FILES+"/home/gow3port"); env.put("LANG","C.UTF-8");
        env.put("TMPDIR",ROOT+"/tmp"); env.put("XDG_RUNTIME_DIR",ROOT+"/tmp");
        env.put("FXD_FILES",FILES); env.put("FXD_ROOT",ROOT); env.put("GOW3_ANDROID_INPUT","1");
        env.put("GOW3_LANGUAGE", UiText.gameLanguage(this));
        if (gameDir!=null) env.put("GOW3_GAME_DIR",gameDir);
        if (updateDir!=null) env.put("GOW3_PATCH_DIR",updateDir);
        if (bionicRuntime()) {
            GpuDriverManager.configureEnvironment(this,env);
            if (args.length>=3 && "game".equals(args[args.length-1])) {
                FrameGenStorage storage=new FrameGenStorage(this);
                boolean automatic=!"classic".equals(setting("renderer_policy"));
                boolean canZero=automatic && GpuDriverManager.hasZeroFg(this);
                if (!storage.prepareLaunch(canZero)) {
                    // A stale multiplier must never activate a different engine.
                    File state=new File(BASE,"framegen.state");
                    if (state.exists() && !state.delete()) throw new IOException(getString(R.string.settings_save_failed));
                }
                String chosen="gsr2".equals(setting("upscaler")) ? "gsr2" : setting("port_scaler");
                if (!"npu15".equals(chosen) && !"sgsr1".equals(chosen) && !"fsr1".equals(chosen) && !"fsr41".equals(chosen) &&
                        !"gsr2".equals(chosen)) chosen="off";
                env.put("GOW3_UI_SCALER",chosen);
                boolean spatialNpu="npu15".equals(chosen);
                if (automatic && (spatialNpu || "fsr41".equals(chosen)) && GpuDriverManager.hasLitePack(this)) {
                    env.put("GOW3_PORT_LITE_FALLBACK",!spatialNpu && "gpu".equals(setting("port_lite_fallback")) ? "gpu" : "sgsr1");
                    if (storage.enabledMultiplier()<=2) env.put("GOW3_PORT_LITE_ELIGIBLE","1");
                    else runOnUiThread(() -> {
                        if (!destroyed) android.widget.Toast.makeText(this,R.string.lite_v79_conflict,
                            android.widget.Toast.LENGTH_LONG).show();
                    });
                }
            }
            if (GpuDriverManager.isUb2(this)) {
                env.put("GOW3_CPU_AOT","1");
                // SurfaceControl onCommit is available from Android 12. The
                // framegen process must never take an old rate as permission
                // to queue two frames on a 60 Hz display.
                if (Build.VERSION.SDK_INT>=31) {
                    File signal=new File(BASE,"framegen.pair-hz");
                    if (!signal.exists() || signal.delete()) {
                        pairHzWritten=0;
                        env.put("GOW3_PORT_PAIR_HZ",signal.getAbsolutePath());
                    }
                }
            }
            env.put("GOW3_SCREEN_W","1280"); env.put("GOW3_SCREEN_H","720");
            env.put("PATH","/system/bin"); env.put("TMPDIR",BASE+"/tmp"); env.put("XDG_RUNTIME_DIR",BASE+"/tmp");
            env.put("LD_LIBRARY_PATH",BASE+"/arm64/lib:"+BASE+"/arm64/python/lib");
            env.put("GOW3_PRESENT_SOCKET",BASE+"/present.sock");
            if (rumble!=null) env.put("GOW3_PAD_RUMBLE_SOCKET",rumble.path());
            if (pad!=null && pad.page!=null) env.put("GOW3_PAD_PAGE",pad.page.prepareReader());
            if (saveList!=null) env.put("GOW3_ANDROID_SAVE_LIST",BASE+"/save-list.ui");
            if (lsfg4()) {
                env.put("GOW3_PORT_LSFG4","1");
                int multiplier=getSharedPreferences("gow3",MODE_PRIVATE).getInt("framegen_multiplier",0);
                int source=HudConfig.load(new File(BASE,"gow3.ini")).targetFps;
                int depth=FpsSelection.queuedFrames(source,multiplier,maxDisplayHz(),true);
                env.put("GOW3_LSFG_FRAMES",String.valueOf(depth));
            }
            env.put("GOW3_LSFG_STATS","1");
            env.put("GOW3_DISPLAY_HZ",String.valueOf(Math.round(getWindowManager().getDefaultDisplay().getRefreshRate())));
            return b.start();
        }
        // Keep native port libraries and rootfs libraries visible to the explicit rootfs loader.
        env.put("LD_LIBRARY_PATH",BASE+"/arm64/lib:"+ROOT+"/usr/lib/aarch64-linux-gnu:"+ROOT+"/usr/lib");
        // Its libc emulates SysV shared memory through fxshmd (started below).
        env.put("FXD_SHM_SOCKET",ROOT+"/tmp/.fxshm/sock");
        env.put("GOW3_LANGUAGE", UiText.gameLanguage(this));
        if (gameDir!=null) env.put("GOW3_GAME_DIR",gameDir);
        if (updateDir!=null) env.put("GOW3_PATCH_DIR",updateDir);
        if (target.endsWith("/Xvfb")) env.put("LD_PRELOAD",ROOT+"/usr/lib/fexdroid/libfxpath.so");
        env.put("LIBGL_DRIVERS_PATH",ROOT+"/usr/lib/aarch64-linux-gnu/dri");
        return b.start();
    }
    private void startX(SurfaceHolder holder) {
        try {
            if (audio!=null) audio.start();
            if (audio==null || !audio.awaitReady(5000))
                throw new java.io.IOException("Android audio bridge did not become ready; see logcat for details.");
            if (!new File(ROOT,"usr/bin/Xvfb").canExecute() ||
                    !new File(BASE,"arm64/bin/gow3-probe").canExecute() ||
                    !new File(BASE,"run-gow3.sh").isFile())
                throw new java.io.IOException("The God of War III runtime is missing. Install the runtime bundle.");
            new File(FILES,"home/gow3port").mkdirs();
            try (PrintWriter passwd=new PrintWriter(new File(ROOT,"etc/passwd"));
                 PrintWriter group=new PrintWriter(new File(ROOT,"etc/group"))) {
                int uid=android.os.Process.myUid();
                passwd.println("root:x:0:0:root:/root:/bin/sh");
                passwd.println("user:x:"+uid+":"+uid+":God of War III:"+FILES+"/home/gow3port:"+ROOT+"/bin/sh");
                group.println("root:x:0:"); group.println("user:x:"+uid+":");
            }
            new File(ROOT,"tmp/.X0-lock").delete(); new File(ROOT,"tmp/.X11-unix/X0").delete();
            // The shared memory daemon (Xvfb's frame, the display bridge): forks itself and stays.
            Process shmd=process(ROOT+"/usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
                ROOT+"/usr/libexec/fxshmd","--dir",ROOT+"/tmp/.fxshm");
            shmd.waitFor();
            xvfb=process(ROOT+"/usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
                ROOT+"/usr/bin/Xvfb",":0","-screen","0","1280x720x24",
                "-shmem","-ac","-nolisten","tcp","-pn");
            Pattern ready=Pattern.compile("screen 0 shmid (\\d+)");
            BufferedReader r=new BufferedReader(new InputStreamReader(xvfb.getInputStream()));
            {
                String line;
                while ((line=r.readLine())!=null && !destroyed) {
                    android.util.Log.i("God of War III-X11",line);
                    Matcher m=ready.matcher(line);
                    if (m.find()) {
                        shmid=Integer.parseInt(m.group(1));
                        main.post(() -> attach(holder));
                        break;
                    }
                }
                if (shmid<0) throw new java.io.IOException("The game display could not start.");
                Thread drain=new Thread(() -> { try (BufferedReader reader=r) { while (reader.readLine()!=null) {} }
                    catch (Exception ignored) {} },"X11-log");
                drain.setDaemon(true); drain.start();
            }
        } catch (Exception ex) { error(ex.toString()); }
    }
    private void attach(SurfaceHolder holder) {
        if (destroyed || !holder.getSurface().isValid()) return;
        String result=DisplayBridge.start(holder.getSurface(),ROOT+"/tmp/.fxshm/sock",shmid,60,ROOT+"/tmp/fxpresent.sock");
        android.util.Log.i("God of War III",result);
        if (!result.startsWith("bridge running:")) { error(result); return; }
        XInput.connect(0);
        if (!displayOnly && game==null) worker.execute(() -> startGame());
        pollFrames();
        if (!imePolling) { imePolling=true; pollIme(); }
    }
    // ---- Game folder: the extracted retail game in shared storage ----
    /** Known retail folder names; the selected folder is still validated by eboot.bin. */
    private static final String[] SERIALS={"CUSA01715","CUSA01740","CUSA01741","CUSA00900","CUSA00207","CUSA00208","CUSA00299",
        "CUSA01363","CUSA03179","CUSA03014","CUSA03023", "CUSA01623", "CUSA01720", "CUSA01725"};
    private static boolean isGame(File dir) { return dir!=null && new File(dir,"eboot.bin").isFile(); }
    private boolean hasGame() {
        // Match GameFolderManager: the selected real path is the source of truth.
        // Android 11+ all-files access and app-owned PKG destinations do not need
        // READ_EXTERNAL_STORAGE. Requiring that obsolete permission here rejected
        // folders the launcher had already validated, before starting the runtime.
        return gameDir!=null && isGame(new File(gameDir));
    }
    /** Explains, asks for storage access when needed, then opens the folder picker. */
    private void askGameFolder(boolean change) {
        if (Build.VERSION.SDK_INT>=23 && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                !=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE},REQUEST_STORAGE);
            return;
        }
        status.setText(UiText.get(this, change ? "Choose the God of War III game folder." :
            "Choose your God of War III game folder (e.g. CUSA01740, the folder with eboot.bin)."));
        status.setVisibility(View.VISIBLE);
        ConsoleUi.dialog(this).setTitle(UiText.get(this, "God of War III game folder"))
            .setMessage(UiText.get(this, "Select the extracted game folder (e.g. CUSA01740 or CUSA00900, which contains eboot.bin) or the folder "
                +"that holds it, in your phone's storage."+(gameDir!=null ? "\n\nCurrent: "+gameDir : "")))
            .setPositiveButton(UiText.get(this, "Choose folder"),(d,w) -> {
                Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                try { startActivityForResult(pick,REQUEST_FOLDER); }
                catch (Exception ex) { error("No folder picker: "+ex); }
            })
            .setNegativeButton(UiText.get(this, change ? "Cancel" : "Quit"),(d,w) -> { if (!change) finish(); })
            .setCancelable(change).show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (code!=REQUEST_STORAGE) return;
        if (results.length>0 && results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (hasGame()) startPending(); else askGameFolder(false);
        } else error("God of War III needs storage access to read the game folder.");
    }
    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (code==REQUEST_GSR2_CAPTURE_ZIP) {
            if (result==RESULT_OK && data!=null && data.getData()!=null)
                writeGsr2CaptureZip(data.getData());
            return;
        }
        if (code!=REQUEST_FOLDER) return;
        if (result!=RESULT_OK || data==null || data.getData()==null) { if (!hasGame()) askGameFolder(false); return; }
        File dir=folderOf(data.getData());
        if (dir!=null && !isGame(dir))
            for (String serial : SERIALS) if (isGame(new File(dir,serial))) { dir=new File(dir,serial); break; }
        if (!isGame(dir)) {
            ConsoleUi.dialog(this).setTitle(UiText.get(this, "Not a God of War III folder"))
                .setMessage(UiText.get(this, (dir==null ? "That location" : dir.getPath())+" has no eboot.bin."))
                .setPositiveButton(UiText.get(this, "Choose again"),(d,w) -> askGameFolder(gameDir!=null)).show();
            return;
        }
        boolean changed=gameDir!=null && !gameDir.equals(dir.getPath());
        gameDir=dir.getPath();
        getSharedPreferences("gow3",MODE_PRIVATE).edit().putString("game_dir",gameDir).apply();
        status.setText(UiText.get(this, "Starting God of War III…"));
        if (changed && game!=null) restartGame(); else startPending();
    }
    /** A storage folder of the picker (tree document "primary:Path" or "XXXX-XXXX:Path") as a path. */
    private static File folderOf(android.net.Uri tree) {
        try {
            String id=android.provider.DocumentsContract.getTreeDocumentId(tree);
            int colon=id.indexOf(':');
            String volume=colon<0 ? id : id.substring(0,colon), path=colon<0 ? "" : id.substring(colon+1);
            File base="primary".equalsIgnoreCase(volume) ? android.os.Environment.getExternalStorageDirectory()
                                                         : new File("/storage/"+volume);
            return path.isEmpty() ? base : new File(base,path);
        } catch (Exception ex) { return null; }
    }
    private void startPending() {
        SurfaceHolder h=pendingHolder!=null ? pendingHolder : surface.getHolder();
        pendingHolder=null;
        startRuntime(h);
    }

    private float maxDisplayHz() {
        android.view.Display display=getWindowManager().getDefaultDisplay();
        android.view.Display.Mode active=display.getMode();
        float peak=display.getRefreshRate();
        for (android.view.Display.Mode mode:display.getSupportedModes()) {
            if (mode.getPhysicalWidth()==active.getPhysicalWidth() &&
                mode.getPhysicalHeight()==active.getPhysicalHeight()) peak=Math.max(peak,mode.getRefreshRate());
        }
        return peak;
    }

    private int surfaceRequest=-1, requestDisplay=-1, requestWidth=-1, requestHeight=-1;
    private int fgRequested;
    private long nextFgReport;
    private final AtomicBoolean reportingFg=new AtomicBoolean();

    private volatile int pairHzWritten;
    private void publishPairRate(int hz) {
        Process owner=game;
        if (owner==null || destroyed || Build.VERSION.SDK_INT<31 || pairHzWritten==hz) return;
        worker.execute(() -> {
            if (destroyed || game!=owner || pairHzWritten==hz) return;
            File signal=new File(BASE,"framegen.pair-hz");
            try {
                if (hz==0) {
                    if (signal.exists() && !signal.delete()) return;
                } else {
                    try (java.io.FileOutputStream out=new java.io.FileOutputStream(signal)) {
                        out.write((hz+"\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    }
                }
                pairHzWritten=hz;
            } catch (java.io.IOException | SecurityException ignored) {
                // Retry on the next display poll; a missing signal means newest wins.
                pairHzWritten=-1;
            }
        });
    }

    private void updatePresentationRate() {
        // Engine FPS and interpolation are independent. Only hint the Android surface.
        int source=targetFps>0 ? targetFps : 60;
        fgRequested=getSharedPreferences("gow3",MODE_PRIVATE).getInt("framegen_multiplier",0);
        if (zeroFg() && rendererLabel==R.string.renderer_classic) fgRequested=0;
        int target=FpsSelection.outputTarget(source,fgRequested);
        android.view.Display display=getWindowManager().getDefaultDisplay();
        int refresh=Math.max(1,Math.round(display.getRefreshRate()));
        // Signal only 60 x 2. Never infer the active mode from maxDisplayHz().
        publishPairRate(resumed && !waitingForReturn && source==60 && fgRequested==2 && refresh>=120 &&
                GpuDriverManager.isUb2(this) ? refresh : 0);
        // Never drop interpolated output based on an assumed multiplier.
        Gow3Present.updateFramePacing(Math.max(source,Math.min(target,refresh)),refresh);
        if (Build.VERSION.SDK_INT<30 || surface==null) return;
        android.view.Surface layer=surface.getHolder().getSurface();
        if (!layer.isValid()) return;
        int request=target>60 ? target : 0;
        android.view.Display.Mode current=display.getMode();
        int width=current.getPhysicalWidth(), height=current.getPhysicalHeight();
        if (request==surfaceRequest && requestDisplay==display.getDisplayId() &&
            requestWidth==width && requestHeight==height) return;
        float rate=0;
        if (request>0) {
            for (android.view.Display.Mode m:display.getSupportedModes()) {
                if (m.getPhysicalWidth()!=width || m.getPhysicalHeight()!=height) continue;
                float hz=m.getRefreshRate();
                if (rate==0 || (rate+0.5f<request && hz>rate) ||
                    (hz+0.5f>=request && hz<rate)) rate=hz;
            }
        }
        try {
            layer.setFrameRate(rate,android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
            android.view.WindowManager.LayoutParams attrs=getWindow().getAttributes();
            if (attrs.preferredRefreshRate!=rate) {
                attrs.preferredRefreshRate=rate;
                getWindow().setAttributes(attrs);
            }
            surfaceRequest=request; requestDisplay=display.getDisplayId();
            requestWidth=width; requestHeight=height;
        } catch (IllegalStateException | IllegalArgumentException ignored) {
            // Surface can disappear between isValid() and setFrameRate().
        }
    }

    private volatile long startedMs;
    private final PerfHudMetrics.SensorLog sensors=new PerfHudMetrics.SensorLog();

    private void logSensors() {
        Process owner=game;
        long session=startedMs;
        long now=android.os.SystemClock.elapsedRealtime();
        if (owner==null || perfHud==null || !sensors.due(now,session)) return;
        final String mode=fgRequested<2 ? "off" : zeroFg() ? "zerofg" : lsfg4() ? "lsfg4" : "lsfg";
        final String meta=" sessionMs="+session+" target="+targetFps+" fgRequested="+fgRequested+
                " fgMode="+mode;
        worker.execute(() -> {
            if (destroyed || game!=owner || !resumed || waitingForReturn ||
                    android.os.SystemClock.elapsedRealtime()-now>2000) return;
            try {
                String padStats=KishiHaptics.powerTag(GameActivity.this);
                if (!destroyed && game==owner && resumed && !waitingForReturn)
                    perfHud.logSensors(meta+padStats,session);
            } catch (RuntimeException ignored) {}
        });
    }

    private void logFrameGeneration() {
        long now=android.os.SystemClock.elapsedRealtime();
        if (fgRequested<2 || game==null || now<nextFgReport || !reportingFg.compareAndSet(false,true)) return;
        nextFgReport=now+5000;
        int source=targetFps, requested=fgRequested;
        boolean zero=zeroFg();
        float hz=getWindowManager().getDefaultDisplay().getRefreshRate();
        Process owner=game;
        worker.execute(() -> {
            try {
                if (destroyed || game!=owner) return;
                long time=System.currentTimeMillis();
                PerfHudMetrics.FrameRates rates=PerfHudMetrics.FrameRates.read(new File(BASE,"framegen.stats"),time);
                File log=new File(BASE,"logs/framegen-rates.log");
                try (PrintWriter out=new PrintWriter(new java.io.FileOutputStream(log,log.length()<16384))) {
                    out.println("timeMs="+time+" engineTarget="+source+" displayHz="+hz+" requested="+requested+" "+
                        (rates!=null && rates.matches(requested,zero) ? rates.diagnostic() : "waiting"));
                }
            } catch (java.io.IOException | RuntimeException ignored) {
            } finally { reportingFg.set(false); }
        });
    }

    private final FrameWatch frameWatch=new FrameWatch();
    private final AtomicBoolean writingEvent=new AtomicBoolean();

    // Only unusual events pay for a background snapshot. Limit disk usage
    // and skip duplicate events while a previous snapshot is pending.
    private void recordEvent(String event) {
        if (destroyed || BASE==null || !writingEvent.compareAndSet(false,true)) return;
        final long when=System.currentTimeMillis();
        final int fpsTarget=targetFps;
        final android.content.Context app=getApplicationContext();
        final File log=new File(BASE,"logs/presentation-events.log");
        new Thread(() -> {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                String report="timeMs="+when+" "+event+" target="+fpsTarget;
                try {
                    android.app.ActivityManager.MemoryInfo info=new android.app.ActivityManager.MemoryInfo();
                    app.getSystemService(android.app.ActivityManager.class).getMemoryInfo(info);
                    report+=" availableMiB="+(info.availMem>>20)+" lowMemory="+info.lowMemory;
                    report+=" thermalStatus="+app.getSystemService(android.os.PowerManager.class).getCurrentThermalStatus();
                } catch (RuntimeException ignored) {}
                if (!log.getParentFile().isDirectory()) return;
                try (PrintWriter stream=new PrintWriter(new java.io.FileOutputStream(log,log.length()<32768))) {
                    stream.println(report);
                }
            } catch (java.io.IOException | RuntimeException ignored) {
            } finally { writingEvent.set(false); }
        },"presentation-event").start();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (resumed && game!=null && level!=TRIM_MEMORY_UI_HIDDEN) recordEvent("trim level="+level);
    }

    private void pollFrames() {
        if (destroyed) return;
        if (waitingForReturn) prepareGameReturn();
        if (resumed && !waitingForReturn) {
            boolean nativeGame=bionicRuntime();
            if (nativeGame) { updatePresentationRate(); logFrameGeneration(); }
            long frames=nativeGame ? Gow3Present.framesIfLoaded() : DisplayBridge.directFrames();
            if (!hadError && status.getVisibility()!=View.GONE && frames>0) status.setVisibility(View.GONE);
            if (nativeGame && game!=null && hasWindowFocus() && !hadError && !drawerOpen &&
                !imeOpen && (saveList==null || !saveList.visible())) {
                if (frames>0) logSensors();
                String event=frameWatch.sample(android.os.SystemClock.elapsedRealtime(),frames);
                if (event!=null) recordEvent(event);
            } else frameWatch.reset();
        }
        // Reattaching the Android surface must not create another periodic poll.
        main.removeCallbacks(framePoll);
        main.postDelayed(framePoll,1000);
    }

    /** The game's text dialog (the character name, GOW3_IME_FILE in run-gow3.sh): shown here with the
     *  touch keyboard. The request holds the maximum length, the title and the current text. */
    private void pollIme() {
        if (destroyed) return;
        if (waitingForReturn) {
            main.postDelayed(this::pollIme,250);
            return;
        }
        if (saveList!=null) saveList.poll();
        File request=new File(BASE,"ime.request");
        if (!imeOpen && request.isFile()) {
            try (BufferedReader r=new BufferedReader(new InputStreamReader(new java.io.FileInputStream(request),"UTF-8"))) {
                int max=Integer.parseInt(r.readLine().trim());
                String title=r.readLine(), initial=r.readLine();
                request.delete();
                showIme(Math.max(1,max),title==null ? "" : title,initial==null ? "" : initial);
            } catch (Exception ex) { android.util.Log.e("God of War III","text request: "+ex); request.delete(); }
        }
        main.postDelayed(this::pollIme,250);
    }
    private void showIme(int max,String title,String initial) {
        imeOpen=true; updateRumble(); imeAnswered.set(false); pad.reset(); closeDrawer();
        EditText field=new EditText(this);
        field.setSingleLine(true); field.setText(initial); field.setSelection(field.getText().length());
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        FrameLayout box=new FrameLayout(this); box.setPadding(dp(20),dp(8),dp(20),0); box.addView(field);
        AlertDialog dialog=ConsoleUi.dialog(this).setTitle(UiText.get(this, title.isEmpty() ? "Enter text" : title))
            .setView(box)
            .setPositiveButton(UiText.get(this, "OK"),(d,w) -> answerIme(true,field.getText().toString()))
            .setNegativeButton(UiText.get(this, "Cancel"),(d,w) -> answerIme(false,""))
            .setOnCancelListener(d -> answerIme(false,"")).create();
        field.setOnEditorActionListener((v,action,event) -> {
            if (action!=EditorInfo.IME_ACTION_DONE) return false;
            dialog.dismiss(); answerIme(true,field.getText().toString()); return true;
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.setOnDismissListener(d -> { imeOpen=false; updateRumble(); imeField=null; imeDialog=null; immersive(); surface.requestFocus(); });
        dialog.setOnKeyListener((d,code,event) -> imeGamepad(event));
        imeField=field; imeDialog=dialog;
        dialog.show(); field.requestFocus();
    }
    /** Consume both edges so accepting a name cannot also press Cross in the game. */
    private boolean imeGamepad(KeyEvent e) {
        if (!imeOpen) return false;
        int code=PadBridge.buttonCode(e);
        boolean cross=code==KeyEvent.KEYCODE_BUTTON_A;
        boolean circle=code==KeyEvent.KEYCODE_BUTTON_B;
        if (!cross && !circle) return false;
        if (e.getAction()==KeyEvent.ACTION_UP) {
            EditText field=imeField;
            AlertDialog dialog=imeDialog;
            answerIme(cross, cross && field!=null ? field.getText().toString() : "");
            if (dialog!=null) dialog.dismiss();
        }
        return true;
    }
    private void answerIme(boolean ok,String value) {
        if (!imeAnswered.compareAndSet(false,true)) return;
        File temporary=new File(BASE,"ime.request.result.tmp"), result=new File(BASE,"ime.request.result");
        try (java.io.Writer w=new java.io.OutputStreamWriter(new java.io.FileOutputStream(temporary),"UTF-8")) {
            w.write((ok ? "ok" : "cancel")+"\n"+value.replace('\n',' ')+"\n");
        } catch (Exception ex) { android.util.Log.e("God of War III","text answer: "+ex); return; }
        if (!temporary.renameTo(result)) android.util.Log.e("God of War III","text answer: rename failed");
    }
    private File gsr2CaptureDir() { return new File(BASE,"out/gsr2-capture"); }

    // A capture is always user-initiated. No GPU readbacks run on ordinary
    // sessions and no app-owned game data leaves the device automatically.
    private void startGsr2Capture() {
        if (game==null) {
            ConsoleUi.dialog(this).setMessage("Start the game before capturing GSR2.")
                .setPositiveButton("OK",null).show();
            return;
        }
        // First explain the sampling. Never start GPU readback while this
        // modal dialog still covers the user's view or while the drawer
        // animation is being dismissed.
        ConsoleUi.dialog(this)
            .setTitle("Capture GSR2 temporal scaling")
            .setMessage("Move the camera during gameplay. After pressing Start, " +
                "capture arms in three seconds and waits for six GSR2 temporal frames " +
                "(reset=0, valid camera motion), skipping spatial fallback frames. " +
                "Move the camera while playing, then export the ZIP from this menu.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Start",(d,w) -> {
                closeDrawer();
                main.postDelayed(() -> worker.execute(() -> {
                    try {
                        File dir=gsr2CaptureDir();
                        if (!dir.isDirectory() && !dir.mkdirs())
                            throw new IOException("Cannot create capture directory");
                        File[] previous=dir.listFiles();
                        if (previous!=null) for (File file:previous)
                            if (file.isFile() && !file.delete())
                                throw new IOException("Cannot clear previous capture: "+file.getName());
                        File trigger=new File(BASE,"gsr2-capture.trigger");
                        try (FileOutputStream out=new FileOutputStream(trigger)) {
                            out.write("capture\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        runOnUiThread(() -> android.widget.Toast.makeText(this,
                            "GSR2 temporal capture armed. Play until six history frames are recorded.",
                            android.widget.Toast.LENGTH_LONG).show());
                    } catch (Exception ex) {
                        runOnUiThread(() -> ConsoleUi.dialog(this)
                            .setMessage("GSR2 capture failed: "+ex.getMessage())
                            .setPositiveButton("OK",null).show());
                    }
                }),3000);
            }).show();
    }

    private void startGsr2RenderStages() {
        if (game==null) {
            ConsoleUi.dialog(this).setMessage("Start the game before scanning GPU stages.")
                .setPositiveButton("OK",null).show();
            return;
        }
        ConsoleUi.dialog(this)
            .setTitle("Capture GSR2 render stages")
            .setMessage("Capture the actual VideoOut framebuffer after draws 1, 16, " +
                "every draw 17-48, and sparse later draws (up to 256), from the " +
                "same presented flip. VS/PS shaders and depth state are logged. " +
                "This does not modify the GSR2 algorithm. Capturing may briefly " +
                "pause gameplay. Export the ZIP afterward.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Start",(d,w) -> {
                closeDrawer();
                main.postDelayed(() -> worker.execute(() -> {
                    try {
                        File dir=gsr2CaptureDir();
                        if (!dir.isDirectory() && !dir.mkdirs())
                            throw new IOException("Cannot create capture directory");
                        File[] previous=dir.listFiles();
                        if (previous!=null) for (File file:previous)
                            if (file.isFile() && !file.delete())
                                throw new IOException("Cannot clear old stage capture: "+file.getName());
                        new File(BASE,"gsr2-capture.trigger").delete();
                        File trigger=new File(BASE,"gsr2-stages.trigger");
                        try (FileOutputStream out=new FileOutputStream(trigger)) {
                            out.write("stage-scan\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        runOnUiThread(() -> android.widget.Toast.makeText(this,
                            "GSR2 stage scan armed. Export the ZIP after the next gameplay frame.",
                            android.widget.Toast.LENGTH_LONG).show());
                    } catch (Exception ex) {
                        runOnUiThread(() -> ConsoleUi.dialog(this)
                            .setMessage("GSR2 stage scan failed: "+ex.getMessage())
                            .setPositiveButton("OK",null).show());
                    }
                }),3000);
            }).show();
    }

    private void exportGsr2Capture() {
        File dir=gsr2CaptureDir();
        File[] saved=dir.listFiles((d,name) -> name.endsWith(".raw"));
        if (saved==null || saved.length==0) {
            ConsoleUi.dialog(this).setMessage("No temporal capture yet. Use Capture GSR2 temporal scaling during gameplay first.")
                .setPositiveButton("OK",null).show();
            return;
        }
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE,"GodOfWar3-GSR2-Input-Motion-Depth-Output.zip");
        try { startActivityForResult(intent,REQUEST_GSR2_CAPTURE_ZIP); }
        catch (Exception ex) { error("Cannot open ZIP save dialog: "+ex); }
    }

    private void writeGsr2CaptureZip(android.net.Uri uri) {
        worker.execute(() -> {
            try {
                File dir=gsr2CaptureDir();
                File[] raw=dir.listFiles((d,name) -> name.endsWith(".raw"));
                if (raw==null || raw.length==0) throw new IOException("No GSR2 frames captured");
                java.util.Arrays.sort(raw, java.util.Comparator.comparing(File::getName));
                try (OutputStream stream=getContentResolver().openOutputStream(uri)) {
                    if (stream==null) throw new IOException("Cannot write destination");
                    try (ZipOutputStream zip=new ZipOutputStream(stream)) {
                        String readme="GoW III CUSA01623 01.02 | GSR2 canonical same-flip capture\n"+
                            "eboot SHA256: 6e72330e9092e5164049b865e5568f2d450904001a73fe0a2f4b39194c195b3c\n"+
                            "eboot markers: VelocityPass.fx@0x359ed6, PS3_VelocityConstant@0x36125f, PS3_bIsAntiAliased@0x361158\n"+
                            "Names: fNNN_input_WxH_*.raw (ACTUAL GSR2 color selected: after scene copy, or full VideoOut fallback),\n"+
                            "fNNN_post_scene_WxH_*.raw (finished 3D scene before first depthless UI pass, or early copy fallback),\n"+
                            "fNNN_early_prehud_WxH_*.raw (former incomplete early scene for comparison),\n"+
                            "fNNN_motion_WxH_rg16f.raw (two float16 values, previous-current in render pixels),\n"+
                            "fNNN_depth_WxH_r32f.raw (little-endian float32; MSAA sample zero),\n"+
                            "fNNN_output_WxH_rgba16f.raw (4 float16 channels, linear),\n"+
                            "fNNN_composited_WxH_rgba_unorm.raw (RGBA8 with HUD),\n"+
                            "fNNN_videoout_WxH_*.raw (original PS4 display, before host output).\n"+                            "f000_scan_<index>_guest_<hex>_after_draw_<NNNN>_WxH_*.raw (real guest VideoOut after N draws).\n"+
                            "f000_scan_actual_flip_guest_<hex>_final_WxH_*.raw (same-flip final VideoOut).\n"+
                            "GSR2_STAGE_SCAN_FINISH in log identifies which guest address the flip presented.\n"+
                            "If a frame lacks depth, see GSR2_CAPTURE_FRAME depth_r32=0 in log.\n"+
                            "Capture starts at the canonical VideoOut GSR2 dispatch, NOT a menu/UI-only frame.\n"+
                            "The game log contains frame/flip/camera provenance, full_color and reset status.\n"+
                            "This capture selects ONLY successful temporal history frames (reset=0).\n"+
                            "The old early preHUD color lacked Kratos, enemies and effects while depth included them.\n"+
                            "GSR2_CAPTURE_FRAME finished_3d=1 and after_draw=N proves the actual selected input came from 3D-to-depthless boundary.\n"+
                            "If the post-scene snapshot is unavailable, GSR2 falls back to complete VideoOut, which contains HUD.\n";
                        zip.putNextEntry(new ZipEntry("README.txt"));
                        zip.write(readme.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        zip.closeEntry();
                        byte[] buffer=new byte[65536];
                        for (File file:raw) {
                            zip.putNextEntry(new ZipEntry("frames/"+file.getName()));
                            try (FileInputStream in=new FileInputStream(file)) {
                                for (int n;(n=in.read(buffer))!=-1;) zip.write(buffer,0,n);
                            }
                            zip.closeEntry();
                        }
                        File log=new File(BASE,"logs/android-game.log");
                        if (log.isFile()) {
                            zip.putNextEntry(new ZipEntry("logs/android-game.log"));
                            try (FileInputStream in=new FileInputStream(log)) {
                                for (int n;(n=in.read(buffer))!=-1;) zip.write(buffer,0,n);
                            }
                            zip.closeEntry();
                        }
                    }
                }
                runOnUiThread(() -> ConsoleUi.dialog(this)
                    .setMessage("GSR2 capture ZIP exported ("+raw.length+" raw files).")
                    .setPositiveButton("OK",null).show());
            } catch (Exception ex) {
                runOnUiThread(() -> ConsoleUi.dialog(this)
                    .setMessage("Could not export GSR2 capture: "+ex.getMessage())
                    .setPositiveButton("OK",null).show());
            }
        });
    }

    /** The last value of a gow3.ini setting (as run-gow3.sh reads it), or null. */
    private String setting(String key) {
        String value=null;
        try (BufferedReader r=new BufferedReader(new java.io.FileReader(new File(BASE,"gow3.ini")))) {
            for (String line; (line=r.readLine())!=null;)
                if (line.startsWith(key+"=")) value=line.substring(key.length()+1).trim();
        } catch (Exception ignored) {}
        return value;
    }
    private void startGame() {
        if (destroyed) return;
        hadError=false;
        new File(BASE,"framegen.stats").delete(); // no previous-session FG readings
        new File(BASE,"save-list.ui").delete();
        new File(BASE,"save-list.ui.reply").delete();
        new File(BASE,"ime.request").delete(); new File(BASE,"ime.request.result").delete();
        try {
            final long launchTime=System.currentTimeMillis();
            rendererLabel = R.string.renderer_checking;
            Process launched=bionicRuntime() ? process("/system/bin/sh",BASE+"/run-bionic.sh",
                    "game")
                : process(ROOT+"/usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
                    ROOT+"/bin/sh",BASE+"/run-gow3.sh","game");
            synchronized (suspension) {
                suspension.begin(launched);
                startedMs=launchTime;
                game=launched;
            }
            if (destroyed) { stopGame(); return; }
            main.post(this::protectGame);
            koreanPatchMenu=false;
            final PerfHudMetrics.GpuTime gpuTime = new PerfHudMetrics.GpuTime();
            final PerfHudOverlay hud = perfHud;
            if (hud != null) hud.setGameTiming(gpuTime);
            Thread log=new Thread(() -> {
                try (BufferedReader r=new BufferedReader(new InputStreamReader(launched.getInputStream()));
                     PrintWriter out=new PrintWriter(new File(BASE,"logs/android-game.log"))) {
                    GameExitLog diagnostic=new GameExitLog();
                    int rejected=0;
                    boolean validatedLaunch=false;
                    String effectPlan=null;
                    long nextFlush=0;
                    String line;
                    while ((line=r.readLine())!=null) {
                        if (line.startsWith(GameSuspension.MARKER)) {
                            suspension.attach(launched, line);
                            continue;
                        }
                        if (line.startsWith("PORT_RENDERER ") && game == launched) rendererStatus(line);
                        if (game == launched && line.startsWith("PORT_EFFECTS ")) {
                            effectPlan=line.substring("PORT_EFFECTS ".length());
                            koreanPatchMenu=effectPlan.startsWith("CUSA01741 ");
                        } else if (effectPlan!=null && game == launched && line.startsWith("AOT: local ARM64 code ready")) {
                            getSharedPreferences("gow3",MODE_PRIVATE).edit().putString("effects40_last",effectPlan).apply();
                            effectPlan=null;
                        }
                        if (game==launched && (line.startsWith("PORT_SCALER ") || line.startsWith("PORT_SR ") ||
                                line.startsWith("PORT_QNN public_cdsprpc=") || line.startsWith("PORT_LITE_FALLBACK ")))
                            gpuTime.scalerLine(line);
                        if (game==launched && line.startsWith("PORT_VIDEO ")) gpuTime.videoLine(line);
                        if (game==launched && line.startsWith("PORT_LITE ")) {
                            gpuTime.liteLine(line,android.os.SystemClock.elapsedRealtime());
                        }
                        if (line.startsWith("UB2_COST_SUMMARY ")) {
                            gpuTime.accept(line, android.os.SystemClock.elapsedRealtime());
                        }
                        diagnostic.add(line);
                        if (rejected==0 && !validatedLaunch) rejected=FpsSelection.rejected(line);
                        if (!validatedLaunch && line.startsWith("FPS policy:")) validatedLaunch=true;
                        out.println(line);
                        long now=android.os.SystemClock.uptimeMillis();
                        if (now>=nextFlush || line.contains("STOP:") || line.startsWith("ERROR:")) {
                            out.flush();
                            nextFlush=now+250;
                        }
                    }
                    int code=launched.waitFor();
                    suspension.finish(launched);
                    if (game==launched) {
                        // This status was previously shown only in the UI, not in the exported ZIP.
                        // One line on process exit, no additional instrumentation during gameplay.
                        final String exitRecord="UB2_GAME_EXIT code="+code+
                            " started_ms="+launchTime+" ended_ms="+System.currentTimeMillis()+
                            " mode=game";
                        out.println(exitRecord);
                        out.flush();
                        if (code!=0) {
                            // Preserve the last unexpected nonzero exit across a game restart.
                            // A deliberate stop clears game before destroying the child.
                            try (PrintWriter previous=new PrintWriter(new File(BASE,"logs/last-game-exit.log"))) {
                                previous.println(exitRecord);
                                diagnostic.dump(previous);
                                if (code==23) {
                                    try (PrintWriter saved=new PrintWriter(new File(BASE,"logs/last-exit-23.log"))) {
                                        saved.println(exitRecord);
                                        diagnostic.dump(saved);
                                    }
                                }
                            } catch (java.io.IOException ignored) {
                                // The primary android-game.log already contains the exit status.
                            }
                        }
                        // A restart may have completed while the diagnostics were written.
                        synchronized (suspension) {
                            if (game!=launched) return;
                            game=null;
                        }
                        main.post(() -> { if (game==null && rumble!=null) rumble.cancel(); });
                        // run-gow3.sh exits 4 when Vulkan/Turnip cannot initialize: the driver
                        // failure must not be reported as validated texture integrity.
                        final int failedFps=rejected;
                        if (code!=0 && !validatedLaunch && failedFps!=0 && !destroyed &&
                                HudConfig.recoverFps(new File(BASE,"gow3.ini"),failedFps)) {
                            main.post(() -> {
                                if (destroyed || game!=null) return;
                                android.widget.Toast.makeText(this,getString(R.string.fps_recovered,failedFps),
                                    android.widget.Toast.LENGTH_LONG).show();
                                returnToArm64Launcher();
                            });
                        }
                        else if (code==4) error("Graphics initialization failed (Vulkan/Turnip). See logs/android-game.log.");
                        else if (code==7 && GpuDriverManager.isUb2(this))
                            main.post(this::returnToArm64Launcher);
                        else if (code==6) error("ARM64 AOT requires a compatible ARMv8.2 CPU.");
                        else if (code==5 && diagnostic.aotLinkerFailed())
                            error("The Android linker could not load a required library for ARM64 startup. See logs/last-game-exit.log.");
                        else if (code==5) error("Local ARM64 compilation failed. See logs/android-game.log.");
                        else if (code==23) error(getString(diagnostic.cause()==GameExitLog.DEBUG ?
                            R.string.stopped_debug : diagnostic.cause()==GameExitLog.UNWIND ?
                            R.string.stopped_unwind : R.string.stopped_23));
                        else error(UiText.locale(this).getLanguage().equals("ko")
                            ? "게임이 중지됐습니다("+code+"). 메뉴에서 다시 시작하세요."
                            : "Game stopped ("+code+"). Open the menu to restart.");
                    }
                } catch (Exception ex) {
                    // A restart (settings, cheats) kills this process on purpose: its reader is
                    // interrupted then, after the next game started. Only the current game's errors show.
                    if (!destroyed && game==launched) error(ex.toString());
                    // If log I/O failed while the shell was still running, keep
                    // watching its lifetime without polling or another thread.
                    try {
                        launched.waitFor();
                        synchronized (suspension) {
                            suspension.finish(launched);
                            if (game==launched) game=null;
                        }
                    } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                } finally {
                    main.post(() -> GameKeepAlive.stop(this,launched));
                    if (hud != null) hud.finishGameTiming(gpuTime);
                }
            },"God of War III-log"); log.setDaemon(true); log.start();
        } catch (Exception ex) { error(ex.toString()); }
    }
    private void error(String message) {
        hadError=true;
        android.util.Log.e("God of War III",message);
        main.post(() -> { if (!destroyed) { status.setText(UiText.get(this, message)); status.setVisibility(View.VISIBLE); } });
    }
    private void stopGame() {
        Process p;
        synchronized (suspension) {
            p=game;
            game=null;
            suspension.finish(p);
        }
        if (p!=null) runOnUiThread(() -> GameKeepAlive.stop(this,p));
        if (perfHud != null) perfHud.setGameTiming(null);
        if (p!=null) { p.destroyForcibly(); try { p.waitFor(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
    }
    @Override protected void onDestroy() {
        if (destroyed) { super.onDestroy(); return; } // stale notification tap
        GameKeepAlive.stop(this,null);
        unregisterReceiver(screenOff);
        if(saveList!=null)saveList.release();
        destroyed=true; main.removeCallbacks(framePoll); main.removeCallbacks(hudConfigPoll); updateRumble(); if (perfHud!=null) perfHud.release();
        if (pad!=null) {
            if (waitingForReturn) pad.setResumeGate(null);
            pad.reset();
        }
        if (audio!=null) audio.stop();
        main.removeCallbacksAndMessages(null);
        if (bionicRuntime()) Gow3Present.stop(); else DisplayBridge.stop();
        stopGame(); if (xvfb!=null) xvfb.destroyForcibly();
        worker.shutdownNow(); super.onDestroy();
    }
}
