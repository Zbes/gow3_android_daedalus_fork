# FSR 4.1 Lite 실험 · Snapdragon 8 Elite

[한국어](#한국어) · [English](#english)

## 한국어

이 브랜치는 [0.46](https://github.com/Zbes/gow3_android_daedalus_fork/releases/tag/0.46)에서 분리한 개발용 실험입니다. **0.46 정식 APK에는 Lite가 없습니다.** 모델과 Qualcomm 런타임을 포함하는 실험용 APK는 배포하지 않습니다.

[Asterwake](https://github.com/Link-248/asterwake/blob/d9d6cf756fc3d62716ab88863042a1b804214421/android/NPU.md)의 FSR 4.1.2 Lite 코드를 Android Bionic 렌더러에 연결합니다. 게임이 마지막으로 그린 SDR 화면을 사용해 Vulkan에서 입력 변환과 전후 처리를 하고, Qualcomm QNN의 HTP 백엔드로 추론을 요청합니다. 게임의 실제 깊이와 모션 벡터는 전달하지 않습니다. 빠른 이동 중에는 한 프레임의 지연이나 잔상이 생길 수 있습니다.

### 동작 조건

- Android 13 이상, ARM64 Bionic, 운영체제가 SM8750으로 보고하는 기기, V79 런타임과 호환되는 펌웨어가 필요합니다. 목표 기기는 Lenovo Legion Y700 Gen 4입니다. 기종 표기만으로 동작을 보장할 수 없습니다.
- 실험용 빌드에서 프레임 생성을 끄고 자동 렌더러를 선택합니다. **모드 및 치트 → 패치 호환성 확인**에서 지원 해상도를 확인한 다음 **홈 → 화면 → FSR 4.1 Lite**를 선택하고 게임을 다시 시작합니다. 기본값은 꺼짐입니다.
- Sync2, FP16, 정수 내적, 컴퓨트 서브그룹 쿼드 연산과 형식 지정 없는 스토리지 이미지 쓰기가 필요합니다. 클래식 렌더러, HDR, LSFG, GSR 2 중복 적용과 맞지 않는 입력 크기는 제외됩니다.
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

This opt-in experiment connects the Asterwake FSR 4.1.2 Lite backend to the Android Vulkan presenter. The public 0.46 build does not include Lite. The test target is Android 13+ on SM8750/V79 with compatible vendor firmware. No performance or HTP execution claim is made without a device trace.

Disable frame generation, select automatic rendering, verify the game resolution patch, select **FSR 4.1 Lite** in the display menu and restart. Sync2 and a matching SDR input are required. The integration uses the final colour buffer only. It can add a frame of latency. The HUD reports HTP time only after consuming a completed inference result. **Lite GPU** indicates GPU processing. Failed initialization returns to ordinary presentation. Compare the same scene with SGSR 1 after warm-up. Check the `PORT_LITE` counters as well as frame time and battery power.

### Build and provenance

- The [build workflow](../.github/workflows/lsfg4-arm64.yml) documents the complete commands. It runs on the experimental branch with read-only repository access. No release credentials or artifact upload are used. Ordinary builds omit the model and the HTP backend.
- Set `GOW3_BUILD_LITE=1` for both the renderer and packaging stages. Set `GOW3_LITE_SOURCE` to the pinned Asterwake checkout. [prepare_lite_sources.py](../tools/android/bionic/prepare_lite_sources.py) reads Git objects at `d9d6cf756fc3d62716ab88863042a1b804214421` and removes the bounded 12 ms result wait while retaining slot validation. See the [GPL source and license](https://github.com/Link-248/asterwake/tree/d9d6cf756fc3d62716ab88863042a1b804214421/dm/gfx/vk_android/fsr4npu).
- [stage_lite.py](../tools/android/bionic/stage_lite.py) verifies the model archive and Qualcomm QNN 2.52.0 AAR before selecting the allowed files. The pinned generator creates the matching 720p shaders and graphs. Both tiers and the V79 stub and skeleton must pass verification. The project uses direct in-process QNN. It does not install a companion, provision DSP access or change device permissions.
- Use only inputs you are permitted to use. Review the [upstream notices](https://github.com/Link-248/asterwake/blob/d9d6cf756fc3d62716ab88863042a1b804214421/android/NOTICE.md) and Qualcomm terms separately. Keep model data, device caches, proprietary binaries, game content and signing material out of Git. The temporary CI signature cannot update an installed release.
