# Mali·Immortalis 첫 실행 가이드

[한국어 안내](../README.md) · [English](#english) · [0.61 릴리즈](https://github.com/Zbes/gow3_android_daedalus_fork/releases/tag/0.61)

**처음에는 설정 → Vulkan 드라이버 → 자동으로 시작하세요.** 자동 옆에 `PanVK 3.2 (Mali)`가 보이면 이 앱이 Mali 전용 실행 환경을 선택한 것입니다. 시스템 드라이버가 보이면 아래 조건부터 확인하세요.

> 이 안내는 0.61의 기기 판별 코드와 Mali 실행 설정을 기준으로 작성했습니다. 이 포크의 실기 플레이는 Lenovo Legion Y700 4세대에서만 진행했고 엔딩까지 검증하지 않았습니다. Mali 실기 성능과 게임 진행 여부는 아직 확인하지 못했습니다.

## 1. 전용 실행 환경이 선택되는 조건

| 확인할 항목 | Mali R30 선택 조건 |
| --- | --- |
| 운영체제 | Android 15 이상, ARM64 |
| GPU 이름 | Mali 또는 Immortalis 계열의 G610, G615, G620, G710, G715, G720, G725, G730 |
| 드라이버 확인 | 앱이 Mali 장치와 GPU 모델을 감지해야 합니다. Qualcomm·Adreno, Exynos, Samsung SoC 등은 제외합니다. |

Dimensity라는 칩셋 이름만으로 판단할 수 없습니다. 예를 들어 G720도 Android 버전과 펌웨어의 GPU 이름 표시가 맞아야 합니다. G52·G57·G76·G77·G78은 이 버전의 PanVK 대상에서 제외됩니다. 전용 경로 대상이 아니면 **시스템 드라이버**부터 시험하세요. 실행 가능 여부는 기기마다 다릅니다.

드라이버를 시스템으로 바꿔도 R30으로 판별된 기기는 전용 실행 환경을 유지합니다. **Turnip은 Adreno용**입니다. R30에 Qualcomm QNN을 설치하거나 Turnip을 가져올 필요가 없습니다.

## 2. 첫 실행 설정

| 위치 | 시작값 | 확인할 사항 |
| --- | --- | --- |
| 설정 → Vulkan 드라이버 | 자동 | PanVK 3.2를 우선 사용합니다. 준비 단계에서 실패하면 시스템 Vulkan으로 돌아갈 수 있습니다. |
| 홈 → 화면 → 게임 내부 해상도 | 720p | 버벅이면 540p로 한 단계 낮춰 보세요. 해당 게임 버전에서 해상도 패치가 적용돼야 합니다. |
| 홈 → 화면 → 화면 확대 및 필터 | 끄기 | 정상 출력부터 확인한 뒤 GSR2 공간 필터를 시험하세요. |
| 홈 → 프레임 | 60 FPS | 한 장면에서 프레임 간격이 불규칙하면 30 FPS도 비교하세요. |
| 홈 → 그래픽 → 프레임 생성 | 끄기 | 원본 화면과 입력 반응을 먼저 확인하세요. |

1. **홈 → 게임 파일**에서 본인이 보유한 게임 폴더와 해당하는 업데이트 폴더를 선택합니다.
2. **홈 → 화면**에서 선택을 마치면 **적용**을 누릅니다. 게임이 실행 중이라면 먼저 저장한 뒤 종료하고 다시 시작합니다.
3. ARM64 컴파일이 필요하다는 안내가 나오면 컴파일을 마친 뒤 시작합니다. R30은 ARM64 사전 컴파일을 사용합니다.
4. 같은 장소에서 카메라를 돌려 보고, 설정은 한 번에 하나씩 바꿉니다. 첫 실행의 셰이더 준비가 끝난 뒤 프레임과 소리를 비교하세요.

## 3. 선택할 수 있는 기능

- **GSR2 공간 필터**는 원본 해상도에서 현재 프레임을 처리합니다. 540p에 켜도 필터 자체의 출력은 540p입니다. 화면에 맞춰 커지는 것은 별도 표시 과정입니다.
- **LSFG 3.1과 4.0**은 본인 소유의 `Lossless.dll`을 **설정 → Lossless.dll 가져오기**로 준비한 뒤 선택할 수 있습니다. 4.0은 Steam판 Lossless Scaling 3.3 이상에서 가져온 파일이 필요합니다. 2배부터 시험하고, 깜빡임이나 지연이 커지면 끄세요. Mali에서 실제 생성 여부는 게임 중 프레임 생성 메뉴에서 확인하세요.
- **GSR 1, FSR 1 EASU, ZeroFG, NPU 1.5×, FSR 4.1 Lite**는 R30에서 제공되지 않습니다. R30은 기존 렌더러를 사용하므로 Sync2 설정이나 일부 패치 메뉴가 보이지 않아도 정상입니다.
- **게임 음량 증폭**은 게임 중 왼쪽 메뉴에서 조절합니다. 원본에서 시작해 +3 dB씩 올려 보세요. 다른 앱의 볼륨은 바뀌지 않습니다.

## 4. 문제가 생겼을 때

| 증상 | 먼저 해 볼 일 |
| --- | --- |
| PanVK 항목이 없음 | Android 버전과 GPU 모델을 확인하고 시스템 드라이버로 시작합니다. |
| 검은 화면 또는 실행 직후 종료 | 프레임 생성과 필터를 끄고 **시스템 드라이버**로 다시 실행합니다. PanVK 항목이 있다면 **PanVK 26.3.1**도 따로 비교합니다. 수동 지정한 드라이버는 실패해도 자동 교체되지 않습니다. |
| 빨강과 파랑만 뒤바뀜 | **홈 → 그래픽 → 빨강과 파랑 바꾸기 (R/B)**를 한 번 전환합니다. |
| 장면이 복잡할 때 끊김 | 540p와 프레임 생성 끔으로 비교합니다. PanVK의 CPU 표시 경로는 검증된 540p 이하 입력에서 작은 버퍼를 사용할 수 있습니다. |
| 필터나 해상도가 바뀌지 않음 | 적용 후 게임을 재시작하고 로그에서 선택한 드라이버와 실제 입력 해상도를 확인합니다. 해상도 패치가 맞지 않으면 선택한 크기와 실제 출력이 다를 수 있습니다. |

**설정 → 로그 내보내기**에서 ZIP을 저장하세요. `logs/android-game.log`의 `Bionic Vulkan selection`은 선택한 드라이버 경로를, `GSR2: spatial-only`는 공간 필터 요청을 나타냅니다. `Bionic Vulkan driver initialization failed`가 보이면 다른 드라이버로 시험합니다. 문제를 공유할 때 기기명, Android 버전, GPU, 드라이버, 해상도, 증상이 시작된 장면을 함께 알려 주세요. 공개 첨부 전에는 개인 경로를 확인하세요. 게임 파일과 세이브는 필요하지 않습니다.

## English

**Start with Settings → Vulkan driver → Auto.** A PanVK 3.2 label indicates the dedicated Mali R30 route. The port has only been playtested on Lenovo Legion Y700 Gen 4, without reaching the ending. Mali gameplay remains unverified.

1. R30 requires Android 15+, ARM64, a detected Mali device and a reported Mali or Immortalis G610, G615, G620, G710, G715, G720, G725 or G730. Qualcomm, Adreno, Exynos and Samsung SoCs are excluded from this route. Other GPUs can try system Vulkan where available. Bundled Turnip targets Adreno.
2. Start with **720p, 60 FPS, filters off and frame generation off**. Select your game files, apply changes and complete ARM64 compilation when prompted. Restart after changing drivers or filters. If pacing is uneven, test 540p and then a 30 FPS cap separately.
3. Auto prefers PanVK 3.2 on supported devices. For a blank screen, try System and then PanVK 26.3.1 if available. A manually selected driver stays selected. If only red and blue are reversed, toggle the R/B swap in Graphics.
4. GSR 2 processes the current frame at the original resolution. R30 omits GSR 1, FSR 1 EASU, ZeroFG, NPU 1.5× and FSR 4.1 Lite. LSFG 3.1 and 4.0 settings require your own `Lossless.dll`. Test 2× after establishing a stable baseline. Use Lossless Scaling 3.3 or later for LSFG 4.0.
5. Under Settings, export logs. Include your GPU, Android version, driver, resolution and the scene where the issue occurred. Review local paths before sharing. No game data or saves are needed.

## 코드에서 확인하기 · Implementation

- [GPU 및 드라이버 판별](../android-launcher/app/src/main/java/ro/cobrabm/fexdroid/GpuDriverManager.java) · [R30 실행 환경 선택](../android-launcher/app/src/main/java/ro/cobrabm/fexdroid/RuntimeInstaller.java)
- [필터 선택 화면](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.61/android-launcher/app/src/main/java/com/gow3/android/feature/home/HomePopups.kt) · [Mali 실행 설정](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.61/tools/android/bionic/release_mali/run-bionic.sh)
- [배포 APK의 Mali 실행 환경과 드라이버 검증](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.61/.github/workflows/lsfg4-arm64.yml)
