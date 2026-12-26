# God of War III - Android

[한국어](README.md) · **English**

An unofficial Android port of **God of War III Remastered** with support for the Korean edition (`CUSA01741`). The app compiles the game code to ARM64 on your device and runs it with Bionic and Vulkan.

**[Download the 0.62 APK](https://github.com/Zbes/gow3_android_daedalus_fork/releases/download/0.62/gow3-android-port-0.62.apk)** · [Release notes](https://github.com/Zbes/gow3_android_daedalus_fork/releases/tag/0.62) · [0.62 source code](https://github.com/Zbes/gow3_android_daedalus_fork/tree/android-port-0.62)

Android 11 or newer · ARM64 (arm64-v8a) · Compatible Vulkan driver

> **Playtesting scope**
>
> Gameplay has only been tested on the Lenovo Legion Y700 Gen 4 (Snapdragon 8 Elite · Adreno 830). We have not played through to the ending, so bugs may remain undiscovered, including issues that block progress later in the game. Compatibility and performance on other devices are unverified.

Provide your own game files. LSFG requires your own `Lossless.dll`. ZeroFG works without it.

## Which features work on my device?

**[Mali and Immortalis setup](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/docs/MALI.md#english)** · [NPU setup and log fields](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/docs/FSR41-LITE.md#english)

Check **Settings → Vulkan driver** and the driver shown next to Auto. In a running game, open the side menu and check the current renderer under graphics settings. The driver and renderer are separate choices.

| Feature | Snapdragon / Adreno with Sync2 | Mali / Immortalis with the dedicated R30 runtime |
| --- | --- | --- |
| Driver | Bundled Turnip or system Vulkan | Auto prefers PanVK 3.2. System Vulkan is selectable |
| GSR 1 and FSR 1 EASU | Scale smaller SDR frames to 720p or 1080p | Unavailable |
| GSR 2 spatial filter | Processes the current frame at 1:1 | Same 1:1 mode |
| NPU 1.5× and FSR 4.1 Lite | Android 13+, Snapdragon 8 Elite SM8750/V79, QNN and compatible firmware | Unavailable |
| ZeroFG 1.3 | Requires Sync2, no separate DLL | Unavailable |
| LSFG 3.1 and 4.0 | Requires your own `Lossless.dll` | Settings available, output untested on hardware |

These are the options exposed by this build. [Snapdragon GSR 1](https://www.qualcomm.com/news/onq/2023/04/introducing-snapdragon-game-super-resolution) can run on a range of GPUs. This port uses it with Sync2, as it does for FSR 1 and ZeroFG. Bundled Turnip targets Adreno. QNN features require a supported Qualcomm chip. Other GPUs, including Mali devices outside the R30 list and Exynos, remain unverified.

## New in 0.62

In 0.61, select **About → Check for updates → Download and install**. Keep the app, saves and QNN installation.

- **FSR 4.1 Lite remains experimental.** For 720p or 900p input with direct 1080p output, keep **Save power if NPU is unavailable** enabled to use GSR 1 while priming or waiting for a late result. This cuts redundant GPU work during retries. The 540p path and the power-saving opt-out retain their existing fallback.
- **NPU 1.5×** checks shared input buffers less often early in the wait after three consistently slow handoffs. Checks near expected completion retain their earlier cadence. The HUD continues to show the filter used on each frame.
- **Power logs** now include Kishi V3 Pro USB detection and acknowledged haptic reports. Compare whole-device battery estimates with the same controller, brightness, driver and game scene. [Measurement and log guide](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/docs/FSR41-LITE.md#english)
- Game audio retains your selection and the +18 dB maximum from 0.61. Power and HTP recovery still need device testing.

### Introduced in 0.57

- **Game session** starts a low-importance foreground notification during play. Tap it to return to the game, then select **Resume** when ready. Ending the game stops the service.
- **NPU 1.5×** is an experimental, separate option for scaling 720p to 1080p. It runs a fixed interpolation filter on Snapdragon HTP and uses Vulkan to pack and display the image. Select it independently of FSR 4.1 Lite.
- **QNN setup** now loads the V79 libraries in dependency order and checks both buffer slots before offering results to the renderer. The HUD requires an actual game frame.

### Trying NPU 1.5×

1. On Android 13 or later with Snapdragon 8 Elite (SM8750), select the Auto renderer. In **Home → Video**, select **Download Qualcomm QNN** once if needed.
2. Choose **NPU 1.5× · 720p → 1080p**. This sets the internal resolution to 720p. Press **Apply**, turn frame generation off and restart the game. Selecting another internal resolution switches to GSR 1.
3. Look for `N15` when the frame uses an HTP result. `G1` means the renderer used GSR 1 while waiting for setup or after a failure or late result. Try 2× ZeroFG or LSFG after checking the baseline.

The foreground service reduces the risk of losing a suspended session. Save in-game before long breaks. Android can still reclaim a process and a force stop ends the session.

[Changes from upstream, resume screenshots and test guide in Korean](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/docs/ANDROID-PORT-CHANGES.md)

### Set up FSR 4.1 Lite

1. Choose **Home → Video → Download Qualcomm QNN** and keep the panel open until installation finishes. For offline setup, choose **Import QNN file (.aar)** and select QNN 2.52.0.
2. Set the renderer to **Auto**, choose 540p, 720p or 900p, select **FSR 4.1 Lite**, press **Apply** and restart the game.
3. Check the HUD with frame generation off. Then switch to 2× and compare frame time and image quality in the same scene.

## Frame generation and video settings

- Select **Home → Graphics → ZeroFG 1.3** to generate frames without a DLL. This requires Auto with Sync2 active. Toggle **ZeroPacer** to adjust frame pacing. Start with 60 FPS and 2×. Actual output depends on the source rate and display.
- **Home → Video → FSR 4.1 Lite** is an experimental upscaler for Snapdragon 8 Elite (SM8750) on Android 13 or later. See the [QNN setup instructions](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.62/docs/FSR41-LITE.md#english). Use Lite with ZeroFG or LSFG at 2×. At 3× and 4×, Lite pauses.
- Under **Settings → Performance HUD** or the in-game HUD menu, select FPS, the graph, CPU, GPU, RAM, battery temperature or power individually. Keep just **FPS and BAT TEMP** for a compact display.
- Identifiable save slots show their embedded local date and time to the second. Ambiguous entries retain the original label. New ZIP backups preserve file modification times.

## Install and play

1. Install the APK and open it. Grant file access when prompted.
2. Choose **Select folder** or **Install PKG**. For the Korean edition, select the `CUSA01741` folder containing `eboot.bin`. If the game update is in a separate folder, select it in **Home → Game files**.
3. The launcher defaults to English. Choose **Settings → Language → 한국어** for Korean. Available game voices and subtitles depend on your game files.
4. Choose the resolution and target FPS, then start the game. The first launch compiles and validates ARM64 code on your device.

For quick access after the first launch, turn on **Settings → Launch directly into the game**. To reopen the launcher, swipe in from the left during play and choose **Return to launcher**.

## Controllers and rumble

| Controller | Setup |
| --- | --- |
| Razer Kishi V3 Pro in HID mode | Select HID mode in Razer Nexus. Leave USB XInput off in the app. |
| Razer Kishi V3 Pro over USB XInput | Connect in XInput mode, enable **Settings → USB XInput** and grant USB access when prompted. |
| GameSir X5s | Connect in PS compatibility mode for the Android gamepad vibration path. |

Press a button on the desired controller, then select **Settings → Test gamepad vibration**. After the first USB permission prompt, run the test again. Rumble goes to the external controller.

Since 0.27, the app uses SDL3 face positions. Bottom, right, left and top correspond to ×, ○, □ and △. The old global swap is ignored. Press a controller button and use **Swap Square/Triangle** in the side menu for a manual override. Android and direct USB input use separate profiles.

Open **Settings → Gamepad button mapping**. Choose a connected pad, then a source button and a new action. The assignments swap. Select **Save**, or **Reset SDL → Save** to restore the default layout. The 14 digital controls include the D-pad. Analog triggers and stick axes stay unchanged. For direct USB input, choose the USB entry. Controllers sharing the same USB protocol, vendor ID and product ID share a profile.

The app combines continuous wired stick and trigger changes, keeps button and direction transitions in order and clears pending input when the controller disconnects.

## In-game controls

Auto-pause holds the current session in memory. Save before a long break because Android may reclaim the process.

| Feature | How to use it |
| --- | --- |
| Quick menu | Swipe in from the left edge to adjust the display, graphics, frame generation and touch controls. |
| Confirm and return | Select with A / Cross and go back with B / Circle. |
| Save and load | Choose a slot using the D-pad or left stick, or tap the slot directly. The save screen supports Korean text. |
| Menu handle | Adjust **Menu handle opacity** from 0 to 100% in the side menu. At 0% you can still swipe in from the left edge. |
| Performance HUD | Enable the HUD in Settings. Open the quick menu and set the horizontal anchor to center and the vertical anchor to top. |

**BAT TEMP** shows battery temperature. **PWR** estimates whole-device power on battery. A counter-based estimate shows `…` while sampling. A dash means the device has no usable reading. **GPU %** indicates usage and **GAME %** is process-specific. **HEADROOM** indicates spare capacity. **MHz** and **CLK** indicate clock speed. Availability depends on the device.

## Check graphics patches

1. Choose your game and update folders, then open **Patches → Check compatibility** on the Snapdragon ARM64 runtime. This checks local game files without starting the game.
2. Choose compatible effects individually. All seven optional effects start off for CUSA01741. Existing settings for other editions remain separate.
3. Restart the game. Use **Home → Game files → Compile ARM64** if prompted. The patch list distinguishes pending changes from effects applied on the last launch.

Each switch can disable SSAO, motion blur, depth of field, bloom, soft particles or dynamic shadows, or request MSAA 1x for supported scene passes. Leaving MSAA 1x off preserves the game's sample count. Turning a disable switch on reduces that effect. The texture corruption fix has its own setting. Compatibility depends on the installed executable. Recheck after changing Korean game revisions. Other editions retain their existing settings and selection behavior.

## Graphics and sound

Run the compatibility check in **Home → Mods & cheats** to unlock compatible presets. On the Korean edition, the patcher checks both frame and half-resolution dimensions. If verification fails, it keeps native resolution and checks the texture fix separately.

| Preset | Game resolution | Effects |
| --- | --- | --- |
| Performance | 960×540 | Disable up to six compatible effects |
| Balanced | 1280×720 | Disable SSAO and motion blur |
| Quality | 1600×900 | Restore scene effects |

Each preset targets 60 FPS and requests video arena expansion. MSAA 1× remains optional. Presets preserve frame generation and scaling settings.

- In **Home → Video**, select FSR 1 EASU or Snapdragon GSR 1 and restart the game. Sync2 scales SDR inputs up to 540p to 720p, and 720p or 900p to 1080p. The filter runs only when enlarging both dimensions.
- With frame generation off and enough space, the **Performance HUD** shows measured input height and any active spatial scaler. For example, `720p→1080p SGSR1` means SGSR 1 scales 720p frames to 1080p.
- Open the **in-game drawer → Game audio boost** for live stereo gain. Original is the default. The +3, +6, +9, +12, +15 and +18 dB settings limit both channels together on loud peaks to preserve stereo balance.
- Existing pipeline caches remain usable. Sync2 can prefetch compatible newly saved shaders on subsequent runs.

## Rendering and performance HUD

- The renderer checks the pipeline warm-up queue at 4 ms intervals. Exact texture address searches inspect the starting page. General range searches are unchanged.
- `CPU 25% · Σ33.3 ms` means the game used 25% of total CPU capacity. All its threads together consumed 33.3 ms per source frame. Threads can run in parallel, so this can exceed 16.7 ms at 60 FPS. With frame generation, the HUD estimates the average using the engine’s measured source rate. Missing samples omit the time. `SYS` labels system usage and `CLK` labels a relative clock speed.

- **Korean edition CUSA01741** checks the installed game for a unique texture patch site when **Expand video arena** is on. The game memory limit increases from 5,056 to 7,104 MiB only after the site and memory checks pass. Otherwise it stays at 5,056 MiB. The original files stay intact.
- If the patch plan changes, run **Compile ARM64** once from Home. Keep your saves and shader cache.
- **Performance HUD** can show a recent Vulkan sample such as `GPU 15.4 ms` when usage counters are unavailable. This is the sampled average GPU work per frame, excluding gaps between submissions. Allow a few seconds for the first valid sample.
- **Sync2** checks the first layer and mip of texture views and avoids applying offsets twice when rebinding a view.

Under **Settings → Export logs**, look for `PORT_ARENA` in `android-game.log`. The line `state=applied sites=1 dmem=7104` confirms that the launch plan includes the texture patch. For skipped patches, see `patch_status.json`. HUD samples using Vulkan time show `gpuSource=vulkan_frame_ms` in `hud-sensors.log`.

## Vulkan renderer

Open **Home → Graphics → Vulkan renderer**. In the game, the left menu under **Graphics settings** also shows the active renderer. Save your progress before selecting **Apply & restart**.

| Option | Behavior |
| --- | --- |
| Auto (recommended) | The default uses Sync2 when the selected Vulkan 1.3 driver exposes the feature and both required commands. It falls back to Classic if preflight or capability checks fail. |
| Classic | Select the original renderer manually. The dedicated Mali runtime keeps this path. |

Check **Active renderer** in the game. Sync2 preserves GPU-written mip levels when images change size or layer count and skips fast clears for mismatched formats.

### Screen effect optimizations

Open these controls under **Auto (recommended)**. VRS defaults to off. The other three default to on. Each control requires Sync2 and the relevant driver feature. Keep the driver and resolution fixed, change one option at a time, restart the game and compare the same scene.

- Turn off **Screen buffer reuse** first to check weapon lighting.
- Turn off **Turnip fragment buffers** to limit the Turnip uniform buffer optimization to vertex shaders.
- Turn off **Variable rate shading (VRS)** for full-rate shading in supported effects.
- Turn off **Deferred GPU readbacks** to stop reusing the previous frame for CPU reads. This may increase stutter.

## LSFG frame generation

**LSFG 3.1** is the default. Experimental **LSFG 4.0** requires `Lossless.dll` from your Steam copy of Lossless Scaling 3.3 or newer.

1. On your PC, right-click Lossless Scaling in the Steam library. Choose **Manage → Browse local files**.
2. Copy `Lossless.dll` to your Android device.
3. Select **Settings → Import Lossless.dll** and pick the file. The app does not check the DLL version. Replace any copy from a release older than 3.3.
4. Select **Home → Graphics → LSFG 4.0**, enable frame generation, choose a multiplier and restart the game. Start with **2×**.

**Using a 120 Hz display**

- Leave the engine at 60 FPS. At 60 source FPS, 2× targets 120 FPS. At 30 source FPS, 2× targets 60. On displays supporting at least 120 Hz, starting LSFG 4.0 at 2× allows two source frames in flight. If the source rate falls below 60 FPS, try lowering motion flow scale.
- Engine settings of **120 or 240 FPS** require a verified patch for your game revision. The app notifies you and returns to 60 FPS when patch validation fails. You can target 120 FPS with LSFG without a 120 FPS engine patch.
- The HUD shows `30→60 L2×` for LSFG at 30 source frames plus 30 generated frames per second. Open **Frame generation** during play to see the measured rates and display refresh. The panel may show fewer frames depending on performance and refresh rate.

## Updates and backups

- From 0.2 onward, choose **About → Check for updates → Download and install**, or install the new APK over the current app.
- Version 0.1 used a different signing key. Export saves before uninstalling it and installing the current release.
- Use **Settings** to export and import saves. **Export logs** creates a separate archive of runtime logs.

## Project

[All releases](https://github.com/Zbes/gow3_android_daedalus_fork/releases) · [Android build tools](https://github.com/Zbes/gow3_android_daedalus_fork/tree/0.62/tools/android) · [Credits](docs/ANDROID-CREDITS.md) · [License](LICENSE)

This independent project is unaffiliated with Sony Interactive Entertainment and Santa Monica Studio. Third-party components retain their respective licenses.
