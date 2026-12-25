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

0.1 remains the public release. The build jobs discard their temporary APKs. A public update must use the original signing identity for com.gow3.android.port. Neither a private key nor a player's DLL, game or save files belong in this repository.
