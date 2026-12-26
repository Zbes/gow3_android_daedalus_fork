# FSR 4.1 Lite 실험 · Snapdragon 8 Elite

[한국어](#한국어) · [English](#english)

## 한국어

0.52에서는 FSR 4.1 Lite를 선택해 사용할 수 있습니다. 기본값은 꺼짐이며 모델과 Qualcomm 런타임은 배포 APK에 포함하지 않습니다. ZeroFG나 LSFG만 사용할 경우 아래 두 파일은 필요 없습니다.

[Asterwake](https://github.com/Link-248/asterwake/blob/d9d6cf756fc3d62716ab88863042a1b804214421/android/NPU.md)의 FSR 4.1.2 Lite 코드를 Android Bionic 렌더러에 연결합니다. 게임이 마지막으로 그린 SDR 화면을 사용해 Vulkan에서 입력 변환과 전후 처리를 하고, Qualcomm QNN의 HTP 백엔드로 추론을 요청합니다. 게임의 실제 깊이와 모션 벡터는 전달하지 않습니다. 빠른 이동 중에는 한 프레임의 지연이나 잔상이 생길 수 있습니다.

### 필요한 파일 · Required files

| 파일 | 출처 | SHA-256 |
| --- | --- | --- |
| [asterwake-1.0.13-odin3-fsr4-debugkey.apk](https://github.com/pellaaa93/asterwake/releases/download/v1.0.13-odin3-fsr4/asterwake-1.0.13-odin3-fsr4-debugkey.apk) | Asterwake V79 | `85d43fd29b74858023ba9391edc9242235b97c7ef220498aaf0577079b17c96d` |
| [qnn-runtime-2.52.0.aar](https://repo.maven.apache.org/maven2/com/qualcomm/qti/qnn-runtime/2.52.0/qnn-runtime-2.52.0.aar) | Qualcomm QNN · Maven Central | `02fb79bc70368e86a27c4d26f54cb030f51575f18ee1cc9bd5f2fdf195b30f6c` |

1. 사용 권한이 있는 위 두 파일을 기기에 저장하세요. APK를 설치하거나 압축을 풀 필요가 없습니다.
2. **홈 → 화면 → FSR 4.1 Lite 파일 가져오기**에서 두 파일을 선택하세요. 하나씩 선택해도 됩니다. 앱은 파일과 구성 요소를 검증한 뒤 앱 전용 저장소에 준비합니다. 다른 버전은 거부합니다.
3. **모드 및 치트 → 패치 호환성 확인**을 실행하고 540p, 720p 또는 900p를 선택하세요. 렌더러를 **자동**으로 설정하고 **화면 → FSR 4.1 Lite**를 선택한 뒤 게임을 다시 시작하세요.
4. 먼저 프레임 생성을 끄고 HUD에서 HTP 출력을 확인하세요. 이후 **ZeroFG 또는 LSFG 2배**와 함께 사용할 수 있습니다. 3배·4배에서는 Lite가 중단됩니다. 3배·4배로 게임을 시작했다면 끄기 또는 2배로 변경하고 게임을 다시 시작하세요.

0.52는 `QTI SM8750P`와 `TB322FC_CN_OPEN_USER_…` 같은 표기도 인식합니다. **홈 → 화면**에 지원 조건이 표시됩니다. 파일 가져오기 버튼이 없으면 감지된 칩셋과 모델명을 확인하세요. 프레임 생성과 함께 쓸 때 간략 표기 `F4H`는 실제 사용한 HTP 결과, `F4G`는 GPU 처리, `F4…`는 준비 중, `F4–`는 비활성 상태를 뜻합니다.

### 동작 조건

- Android 13 이상, ARM64 Bionic, SM8750 기기(일부 Lenovo 펌웨어는 TB322FC 모델명 또는 elden 기기명으로 인식), V79 런타임과 호환되는 펌웨어가 필요합니다. 목표 기기는 Lenovo Legion Y700 Gen 4입니다. 기종 표기만으로 동작을 보장할 수 없습니다.
- Sync2, FP16, 정수 내적, 컴퓨트 서브그룹 쿼드 연산과 형식 지정 없는 스토리지 이미지 쓰기가 필요합니다. 기존 렌더러, HDR, GSR 2 중복 적용과 맞지 않는 입력 크기는 제외됩니다.
- 한국판 CUSA01741과 지원되는 해외판 모두 실제로 확인된 해상도 패치와 렌더러 입력 크기가 맞아야 합니다. Lite 설정은 게임 실행 파일과 ARM64 AOT 패치 내용을 바꾸지 않습니다.

| 게임 입력 | 출력 | 사용 그래프 |
| --- | --- | --- |
| 960×540 | 1280×720 | 720p |
| 1280×720 | 1920×1080 | 1080p |
| 1600×900 | 1920×1080 | 1080p |

### 실기에서 확인할 항목

1. 먼저 540p에서 같은 드라이버, 화면 주사율, 60 FPS 제한을 유지하고 SGSR 1과 Lite를 비교합니다. 첫 실행의 그래프 준비가 끝난 뒤 같은 구간에서 각각 FPS, 프레임 시간, 전력, 움직임과 글자 선명도를 확인합니다.
2. HUD의 **Lite …**는 준비 중, **Lite GPU**는 GPU 처리, **Lite HTP** 또는 **HTP … ms**는 완료된 HTP 출력을 실제로 사용한 표본입니다. 시간은 추론에 걸린 시간입니다. GPU 사용률이나 전체 프레임 시간이 아닙니다. HUD는 최근 표본을 짧게 유지합니다.
3. 내보낸 로그에서 `PORT_RENDERER active=sync2`, `PORT_OUTPUT`, `PORT_VIDEO`, `PORT_LITE`를 확인합니다. `PORT_LITE` 뒤에는 상태, HTP와 GPU 시간(µs), 적용한 HTP 결과 수, 전체 처리 횟수, 사유가 붙습니다. `submitted`만 증가하고 `consumed`가 0이면 화면에 HTP 결과가 반영되지 않은 것입니다.
4. 720p와 900p에서도 같은 비교를 반복합니다. 화면 전환, 백그라운드 복귀, 설정 해제 후 재시작도 확인합니다. 실기에서 처리 시간과 화질을 확인하기 전에는 성능 개선 수치를 제시할 수 없습니다.

초기화 중에는 기본 출력 경로를 유지합니다. 추론이 늦어지면 렌더 스레드가 기다리지 않고 GPU 처리 또는 원래 화면을 사용합니다. 유효한 Lite 출력에서 HTP 결과를 120회 연속 사용하지 못하면 그 세션에서 Lite를 멈춥니다. `no_timely_htp_results`가 기록되면 프레임 대기열을 줄이거나 낮은 입력 해상도로 비교해 보세요. 시작할 때 QNN 초기화가 실패하면 아직 GPU에 제출하지 않은 리소스를 정리합니다.

## English

The 0.52 APK includes the optional Asterwake FSR 4.1.2 Lite integration. Supply the [two exact files listed above](#필요한-파일--required-files) separately if permitted. Do not install the model APK or unpack the archives.

1. On a supported Android 13+ SM8750/V79 device, use **Home → Video → Import FSR 4.1 Lite files**. Select both files together or one at a time. Only verified versions are accepted.
2. Check patch compatibility in **Mods & cheats**. Set the renderer to **Auto**, choose 540p (720p output), 720p or 900p (1080p output) and select **FSR 4.1 Lite** under **Video**. Restart the game.
3. Test first with frame generation off. Both ZeroFG and LSFG can run at 2× with Lite. 3× and 4× suspend Lite. If you started at 3× or 4×, restart at 2× or Off.

Version 0.52 also recognises `QTI SM8750P` and build IDs such as `TB322FC_CN_OPEN_USER_…`. Video shows the detected model on unsupported devices. The Lenovo Y700 Gen 4 can also be identified by TB322FC or elden. In the compact HUD, `F4H` marks a consumed HTP result, `F4G` GPU processing, `F4…` preparation and `F4–` inactivity.

Sync2, a compatible DSP firmware and a matching SDR input are required. The integration uses the final colour buffer only and may add a frame of latency. The HUD reports HTP time after consuming a completed inference result. **Lite GPU** indicates GPU processing. Failed initialization returns to ordinary presentation. Compare the same scene with SGSR 1 after warm-up. Check the `PORT_LITE` counters as well as frame time and battery power.

### Build and provenance

- The [build workflow](../.github/workflows/lsfg4-arm64.yml) documents the complete commands. The APK contains the adapter, a manifest of file hashes and geometry changes, and license notices. The model and QNN runtime remain external.
- Set `GOW3_BUILD_LITE=1` for both the renderer and packaging stages. Set `GOW3_LITE_SOURCE` to the pinned Asterwake checkout. [prepare_lite_sources.py](../tools/android/bionic/prepare_lite_sources.py) reads Git objects at `d9d6cf756fc3d62716ab88863042a1b804214421` and removes the bounded 12 ms result wait while retaining slot validation. See the [GPL source and license](https://github.com/Link-248/asterwake/tree/d9d6cf756fc3d62716ab88863042a1b804214421/dm/gfx/vk_android/fsr4npu).
- [stage_lite.py](../tools/android/bionic/stage_lite.py) verifies the model archive and Qualcomm QNN 2.52.0 AAR before selecting the allowed files. The pinned generator creates the matching 720p shaders and graphs. Both tiers and the V79 stub and skeleton must pass verification. The project uses direct in-process QNN. It does not install a companion, provision DSP access or change device permissions.
- Use only inputs you are permitted to use. Review the [upstream notices](https://github.com/Link-248/asterwake/blob/d9d6cf756fc3d62716ab88863042a1b804214421/android/NOTICE.md) and Qualcomm terms separately. Keep model data, device caches, proprietary binaries, game content and signing material out of Git.
