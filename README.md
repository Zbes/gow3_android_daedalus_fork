# God of War III - Android

[Download 0.2 for ARM64](https://github.com/Zbes/gow3_android_daedalus_fork/releases/download/0.2/gow3-android-port-0.2.apk) · [Release notes](https://github.com/Zbes/gow3_android_daedalus_fork/releases/tag/0.2)

Android 11 or later on ARM64. This app uses the Bionic 3.0.0 runtime and requires your own game files. Credits and open-source notices are under **About**. English is the default. Choose **Settings → Language → 한국어** for Korean.

## LSFG 4.0 (experimental)

Select **Home → Graphics → LSFG 4.0** and restart the game. LSFG 3.1 remains the default. Import your own Steam Lossless Scaling 3.3 or newer DLL in Settings. Enable frame generation separately and start at 2×. Multipliers and model versions are separate settings. The first launch prepares a local shader cache. For problems, switch back to LSFG 3.1 and restart. Use one frame generator at a time.

**홈 → 그래픽 → LSFG 4.0**에서 선택하고 게임을 다시 시작하세요. 기본 모델은 3.1입니다. 설정에서 본인이 보유한 Steam Lossless Scaling 3.3 이상의 DLL을 가져오고 프레임 생성을 켜세요. 먼저 2배로 시험해 보세요. 첫 실행은 셰이더 준비 때문에 오래 걸릴 수 있습니다. 문제가 생기면 3.1로 바꾸고 게임을 다시 시작하세요.

This version compiles the [LSFG 4 engine](https://github.com/snoozeGG/LSFG4-Android/tree/ac113a07b09aa1e0e4563c6b886ca52319b7a6ce) and [adapter](tools/android/lsfg4) as a separate Vulkan library. Its source, notices and changes are pinned in the build script. The app calls it directly with Android hardware buffers. It uses host synchronization and fixed multipliers. The capture service, overlays, adaptive mode and touch injection from the standalone application are out of scope. Hardware validation is pending. No DLL or game assets are included.

## Android 0.2

**Upgrading from 0.1 requires a fresh install.** Export any saves you need before uninstalling 0.1. Install the 0.2 APK and import the backup. Version 0.2 establishes the signing identity for future in-place updates.

- The new blue launcher uses Home, Patches, Settings and About. Intro and video skip controls were removed.
- Android draws the save list with system fonts. Use the D-pad or left stick to select, A / Cross to confirm and B / Circle to cancel. Tap the highlighted slot to confirm, or tap Back to cancel. The runtime keeps all save file operations.
- If Korean characters in game textures break up, try the optional **Text and texture compatibility** patch and restart. This changes readback and texture settings and can reduce performance. Disable it to restore your previous values.
- The performance overlay shows the detected GPU model when available. It omits counters that the driver does not expose. The native audio buffer now copies contiguous blocks. Neither change guarantees a frame rate increase.
- The current GSR2 option applies a spatial filter at the selected resolution. Temporal reconstruction and FSR are unavailable in this build.

## 0.2 주요 변경 사항

- 저장 목록은 Android 글꼴을 사용합니다. 방향키나 왼쪽 스틱으로 고른 뒤 A(×)로 확인하고 B(○)로 취소합니다. 목록에서 선택된 칸을 터치하면 확인하고 뒤로 가기를 누르면 취소합니다.
- 게임 안에서 글자 일부가 흩어져 보이면 **패치 → 글자 및 텍스처 호환 모드**를 켜고 게임을 다시 시작해 보세요. 성능이 떨어질 수 있습니다. 옵션을 끄면 기존 설정으로 복원됩니다.
- **0.1에서 0.2로 이동할 때는 새로 설치해야 합니다.** 0.1에 저장 데이터가 있다면 먼저 내보내세요. 0.2부터는 동일한 서명키를 사용해 업데이트합니다.

## 설치 및 실행

- GitHub Releases에서 **gow3-android-port-0.2.apk**를 받으세요. 패키지 ID는 `com.gow3.android.port`입니다. 백업이 있으면 **설정 → 세이브 가져오기**로 복구하세요.
- 한국판은 `eboot.bin`이 있는 `CUSA01741` 폴더를 선택하세요. 업데이트 폴더는 별도로 선택합니다. 게임 자체의 언어 파일은 바뀌지 않습니다.
- 첫 컴파일을 마친 후 **설정 → 게임 바로 실행**을 켜면 앱 아이콘에서 런처 화면을 건너뜁니다. 게임 중에는 왼쪽 가장자리 메뉴에서 **런처로 돌아가기**를 선택하세요.

## 앱 업데이트

**정보 → 업데이트 확인**을 누르면 이 저장소의 최신 정식 릴리즈를 확인합니다. **다운로드 및 설치**를 선택한 뒤 Android에서 설치를 확인하세요. 설치 권한을 허용하는 화면이 열리면 이 앱에 대한 권한을 설정하고 앱으로 돌아와 **업데이트 설치**를 누르세요. APK 크기와 SHA-256, 패키지 이름, 버전, 서명이 일치해야 설치 화면이 열립니다. 게임과 세이브는 업데이트 대상에 포함되지 않습니다.

For future releases increase both versionCode and versionName, use a numeric tag such as 0.3, and publish a signed `gow3-android-port-0.3.apk` asset with the same signing certificate. A fresh CI test signature cannot update the installed release.

## 외장 패드 진동

| 모드 | 사용 방법 |
| --- | --- |
| GameSir X5s | PS 호환 모드로 연결하고 패드 버튼을 누릅니다. Android에서 제공하는 게임패드 진동을 사용합니다. |
| 키시 V3 Pro HID | Nexus 버튼을 누른 채 A를 누릅니다. USB XInput 옵션은 꺼도 됩니다. |
| 유선 USB XInput (실험 기능) | Nexus 버튼을 누른 채 X를 누르고 앱의 **설정 → USB XInput**을 켭니다. 표준 Xbox 360 또는 GIP USB 인터페이스를 한 대만 연결합니다. |
| Android 표준 게임패드 | Android가 입력 기기에 제공하는 진동 모터를 사용합니다. 태블릿 본체는 진동하지 않습니다. |

패드 두 대를 연결했다면 사용할 패드의 버튼을 누른 뒤 **게임패드 진동 테스트**를 선택하세요. 게임 중에는 마지막으로 조작한 패드로 진동을 보냅니다. USB 권한을 허용한 뒤에는 한 번 더 눌러주세요. USB XInput은 게임과 테스트 중에만 해당 USB 인터페이스로 버튼, 스틱, 트리거, 진동을 함께 처리합니다. 다른 앱이 패드를 사용 중이면 종료하고 패드를 다시 연결하세요. 전송 성공 메시지만으로 실제 진동을 확인할 수는 없습니다.

## 성능과 진단

- Android 13 이상에서 앱과 런타임이 공유 메모리를 사용할 수 있으면 버튼과 스틱 상태를 파일로 쓰고 읽는 과정을 생략합니다. 런타임이 연결을 확인하기 전에는 기존 입력 파일을 유지합니다.

- HUD에서 GPU 뒤의 %는 드라이버 사용률입니다. **여유**는 Android가 제공하는 가용 용량 추정치이고 **MHz**는 읽은 클럭입니다. 측정할 수 없으면 그 상태를 표시합니다.
- 게임 중 23 오류가 나면 **설정 → 로그 내보내기**에서 ZIP을 저장하세요. `logs/last-exit-23.log`에 종료 기록과 직전 로그를 보관합니다. 원인을 확인할 때는 게임 파일 대신 해당 로그의 `STOP:` 줄과 당시 상황을 공유하세요.
- Kishi HID 참고 자료는 [rumblebridge](https://github.com/Mokomis/rumblebridge), 모드 단축키는 [Razer 한국어 안내서](https://dl.razerzone.com/master-guides/KishiV3Pro/RazerKishiV3Pro-kr.pdf)에 있습니다.

## Build

The Android workflow checks the pinned [upstream runtime](https://github.com/erickmendes22/gow3_android_daedalus_fork/releases/tag/v3.0.0-daedalus-bionic) and the native ABI, runs the AOT and controller tests, verifies the APK and signs a temporary CI build for testing. Release signing is separate. Never put signing keys or player data in the repository.

Release certificate SHA-256 from 0.2 onwards is `3c80d0e7c1c1d15de4f80899faef4728e03bb21b470bc43fcf26c3abc92bd574`. [Signing and update checks](tools/android/release/README.md).

See [the original project documentation](https://github.com/Zbes/gow3_android_daedalus_fork/blob/deb84d38785bc0860b25ae1548841a847a370841/README.md#원본-프로젝트-문서) for the upstream project history. The [license](LICENSE) and bundled third-party notices apply.
