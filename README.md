# 갓 오브 워 III - 안드로이드

**한국어** · [English](README.en.md)

한국판 `CUSA01741`을 지원하는 **God of War III Remastered**의 비공식 Android 포트입니다. 기기에서 게임 코드를 ARM64로 미리 컴파일하고, Android의 Bionic과 Vulkan으로 실행합니다.

**[0.24 APK 다운로드](https://github.com/Zbes/gow3_android_daedalus_fork/releases/download/0.24/gow3-android-port-0.24.apk)** · [릴리즈 노트](https://github.com/Zbes/gow3_android_daedalus_fork/releases/tag/0.24) · [0.24 소스 코드](https://github.com/Zbes/gow3_android_daedalus_fork/tree/android-port-0.24)

Android 11 이상 · ARM64(arm64-v8a) · 호환되는 Vulkan 드라이버

게임 파일은 APK에 포함되지 않습니다. 본인이 보유한 게임을 준비하세요. 프레임 생성 기능을 사용할 때만 별도의 `Lossless.dll`이 필요합니다.

## 설치와 첫 실행

1. APK를 설치하고 앱을 엽니다. 파일 접근 권한을 요청하면 허용합니다.
2. **Select folder**에서 게임 폴더를 선택하거나 **Install PKG**로 설치합니다. 한국판은 `eboot.bin`이 들어 있는 `CUSA01741` 폴더를 선택하세요. 게임 업데이트가 별도 폴더에 있다면 **홈 → 게임 파일**에서 지정합니다.
3. **Settings → Language → 한국어**를 선택합니다. 앱의 기본 언어는 영어입니다. 게임의 자막과 음성은 설치한 게임에서 지원하는 언어를 따릅니다.
4. 홈에서 해상도와 목표 FPS를 선택한 뒤 게임을 실행합니다. 처음에는 기기에서 ARM64 컴파일과 검증이 끝날 때까지 기다리세요.

**앱 아이콘으로 바로 실행하려면** 첫 실행을 마친 뒤 **설정 → 게임 바로 실행**을 켜세요. 런처를 다시 열려면 게임 화면 왼쪽 가장자리에서 안으로 밀고 **런처로 돌아가기**를 선택합니다.

## 게임패드와 진동

| 컨트롤러 | 연결 방법 |
| --- | --- |
| Razer Kishi V3 Pro · HID | Razer Nexus에서 HID 모드로 전환합니다. 앱의 USB XInput 옵션은 꺼 둡니다. |
| Razer Kishi V3 Pro · USB XInput | XInput 모드로 연결하고 앱에서 **설정 → USB XInput**을 켭니다. USB 권한 요청을 허용합니다. |
| GameSir X5s | PS 호환 모드로 연결합니다. Android가 제공하는 게임패드 진동을 사용합니다. |

사용할 패드의 버튼을 누르고 **설정 → 게임패드 진동 테스트**를 선택하세요. 진동은 외장 패드로 전달됩니다. USB 권한을 처음 허용한 직후에는 테스트를 한 번 더 누르세요.

0.24에서는 유선 패드의 연속 스틱·트리거 입력을 최신 값으로 합칩니다. 버튼을 누르고 떼는 동작과 방향 전환은 순서대로 처리하며, 패드를 분리하면 대기 입력을 지웁니다.

## 게임 중 조작

| 기능 | 사용 방법 |
| --- | --- |
| 빠른 메뉴 | 화면 왼쪽 가장자리에서 안으로 밉니다. 화면 비율, 그래픽, 프레임 생성과 터치 패드를 조정할 수 있습니다. |
| 선택과 돌아가기 | A / ✕로 선택하고 B / ○로 돌아갑니다. |
| 저장과 불러오기 | 방향키나 왼쪽 스틱으로 슬롯을 고릅니다. 한글 저장 목록에서 원하는 슬롯을 터치할 수도 있습니다. |
| 성능 HUD | **설정 → 성능 HUD**에서 켭니다. 게임 중 **빠른 메뉴 → 성능 HUD**에서 가로 **가운데**, 세로 **위**를 고르면 화면 위쪽에 한 줄로 표시됩니다. |

HUD에는 FPS, CPU, GPU, 메모리, 배터리 온도와 추정 소비전력이 표시됩니다. GPU 정보는 기기에 따라 사용률, 여유 용량 또는 클럭으로 표시됩니다. **여유**는 남은 처리 용량이며 **MHz**는 클럭입니다. 메모리와 방전 전력은 기기 전체 기준입니다.

## LSFG 프레임 생성

기본 모델은 **LSFG 3.1**입니다. 실험 기능인 **LSFG 4.0**에는 Steam판 Lossless Scaling 3.3 이상에서 가져온 `Lossless.dll`이 필요합니다.

1. PC의 Steam 라이브러리에서 Lossless Scaling을 우클릭하고 **관리 → 로컬 파일 보기**를 선택합니다.
2. `Lossless.dll` 한 개를 Android 기기로 복사합니다.
3. 앱의 **설정 → Lossless.dll 가져오기**에서 파일을 선택합니다. 앱은 DLL 버전을 자동으로 확인하지 않습니다. 3.3 미만에서 가져온 파일은 교체하세요.
4. **홈 → 그래픽 → LSFG 4.0**을 선택하고 프레임 생성을 켭니다. 배율을 선택한 뒤 게임을 재시작하세요. 처음에는 **2배**를 권장합니다.

## 업데이트와 백업

- **0.2 이상**에서 **정보 → 업데이트 확인 → 다운로드 및 설치**를 선택하거나 최신 APK를 기존 앱 위에 설치하세요.
- **0.1**은 서명이 다릅니다. 필요한 세이브를 내보낸 후 기존 앱을 삭제하고 최신 버전을 설치하세요.
- **설정**에서 세이브를 내보내거나 가져올 수 있습니다. 실행 기록은 **로그 내보내기**로 따로 저장합니다.

## 프로젝트 정보

[전체 릴리즈](https://github.com/Zbes/gow3_android_daedalus_fork/releases) · [소스와 빌드 절차](https://github.com/Zbes/gow3_android_daedalus_fork/tree/0.24/tools/android) · [기여자와 사용한 프로젝트](docs/ANDROID-CREDITS.md) · [라이선스](LICENSE)

이 프로젝트는 Sony Interactive Entertainment 및 Santa Monica Studio와 관계없는 비공식 포트입니다. 각 외부 구성 요소에는 해당 라이선스가 적용됩니다.
