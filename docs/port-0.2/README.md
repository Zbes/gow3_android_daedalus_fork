# Android 0.2 verification

![Android 14 emulator running the Korean launcher](launcher-ko.jpg)

The screenshot shows the Korean launcher on a clean Android 14 emulator. SwiftShader is the emulator renderer. It does not identify the GPU of a connected tablet.

| Check | Result | Scope |
| --- | --- | --- |
| [ARM64 build](https://github.com/Zbes/gow3_android_daedalus_fork/actions/runs/51791097286) | Passed | Base source dbf6afb. Verifies the native-only CPU, CUSA01741 compatibility, shared input page, gamepad reports, ring buffer and APK contents. |
| [Android 14 emulator](https://github.com/Zbes/gow3_android_daedalus_fork/actions/runs/51792619896) | Passed | English and Korean, portrait and landscape, settings and input. The instrumentation opens the actual Android save picker with synthetic entries. |
| [LSFG 4 build](https://github.com/Zbes/gow3_android_daedalus_fork/actions/runs/51793064435) | Passed | Optional source c0855ab. The original LSFG 3.1 provider stays the default. Both Bionic payloads contain the new ARM64 library with its eight required entry points. |

The Android save picker accepted a screen tap on New save and Back, a second tap on a selected Korean entry, A and B events, a synthetic wired controller report followed by a HID key, and a button held before opening the picker. The test checks the returned row and token. It never reads or writes a player's saved data.

These tests cover the controller bridge and Android UI. Actual gameplay on a Y700, a physical Kishi or X5s, in-game Korean textures, the cause of exit 23, generated frames from a player's DLL and any change in game FPS remain unverified.

## Release status

[0.2](https://github.com/Zbes/gow3_android_daedalus_fork/releases/tag/0.2) starts a new signing identity. The public 0.1 APK was withdrawn. Export any saves you want to keep before uninstalling 0.1. From 0.2 onwards, use the same certificate for every update.

[Final APK and Android 14 upgrade checks](https://github.com/Zbes/gow3_android_daedalus_fork/actions/runs/51795780070) passed. The emulator installed a code-free lower-version package with the **new** key and upgraded it in place to the final release. The app retained its package UID. That does not establish compatibility with the previous 0.1 certificate.

APK SHA-256  `1edb35ec21cd1f9e37daded4dd3df251b620fd04031a455279394f8484114721`

Certificate SHA-256  `3c80d0e7c1c1d15de4f80899faef4728e03bb21b470bc43fcf26c3abc92bd574`
