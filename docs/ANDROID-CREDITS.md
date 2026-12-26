# 기여자와 사용한 프로젝트 · Credits

[한국어 안내](../README.md) · [English guide](../README.en.md)

이 포트는 [Daedalus Bionic 3.0.0](https://github.com/erickmendes22/gow3_android_daedalus_fork/releases/tag/v3.0.0-daedalus-bionic)과 아래 프로젝트의 작업을 바탕으로 합니다. 각 구성 요소의 저작권과 라이선스는 원저작자에게 있습니다.

## Android 기능 · Android features

- [SDL3 Gamepad](https://wiki.libsdl.org/SDL3/SDL_GamepadButton) — 게임패드 버튼 위치 기준 · Face-button position convention

- [zFitness Bionic v3](https://github.com/zFitness/gow3_android/releases/tag/v2.1.7-bionic-v3) — Android gamepad feedback bridge
- [Mokomis/rumblebridge](https://github.com/Mokomis/rumblebridge) — Kishi HID feedback reference
- [snoozeGG/LSFG4-Android](https://github.com/snoozeGG/LSFG4-Android/tree/ac113a07b09aa1e0e4563c6b886ca52319b7a6ce) — LSFG 4.0 engine, [Android adapter](https://github.com/Zbes/gow3_android_daedalus_fork/tree/0.59/tools/android/lsfg4)
- [Bionic notices](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.59/tools/android/bionic/NOTICE.txt) · [Project license](../LICENSE)

## 원본 프로젝트 기여자 · Upstream credits

- **erickmendes22 / Daedalus Emulator** — fork maintenance and Android adaptations.
- **[zFitness/gow3_android](https://github.com/zFitness/gow3_android)** — Android project used as the base.
- **[ducvd89/Bloodborne-Android](https://github.com/ducvd89/Bloodborne-Android)** — Android/Bionic infrastructure adapted for Vulkan driver loading, AHardwareBuffer presentation, native preparation and dependency builds.
- **[FelipePrado0/gow3_pc](https://github.com/FelipePrado0/gow3_pc)** and **[R-V-L/gow3_pc](https://github.com/R-V-L/gow3_pc)** — upstream projects and port improvements.
- **[deadinside28/bloodborne_pc](https://github.com/deadinside28/bloodborne_pc)** — project underlying the chain of ports.
- **[cuesta4/shadPS4](https://github.com/cuesta4/shadPS4)** and **[the shadPS4 team](https://github.com/shadps4-emu/shadPS4)** — renderer and graphics fixes.
- **[FEX-Emu](https://github.com/FEX-Emu/FEX)** — dynamic x86-64 to ARM64 translation used in earlier versions; retained here as historical attribution.
- **[fexdroid](https://github.com/cobrabm12/fexdroid)** — Android infrastructure used by the original project.
- **kvicken, cuesta4 and illusion0001** — patches and work underlying the resolution, texture, video and frame rate adaptations.
- **[Alpish08/gow3_android_daedalus_fork](https://github.com/Alpish08/gow3_android_daedalus_fork)** — reference implementation for read-only shader uniform buffers (UBO), adapted from [commit 8290c9f](https://github.com/Alpish08/gow3_android_daedalus_fork/commit/8290c9faa91e6997439fa6e5592e87570cd0bce6).
- **[contatg/PistonPort-Android](https://github.com/contatg/PistonPort-Android)** — reference port for Mali performance work, especially on-demand shader indexing and lazy loading of compatible shader metadata.
- **[JICA98/Bachata-S4](https://github.com/JICA98/Bachata-S4)** and **[zenithblue-oss/shadps4-arm64](https://github.com/zenithblue-oss/shadps4-arm64)** — Mali/PanVK compatibility references, including descriptor-set fallbacks, image operations and shader resource handling.
- **[ducvd89/Bloodborne-android-rebuild-tool](https://github.com/ducvd89/Bloodborne-android-rebuild-tool)** — original ARM64 AOT recompiler; the local compiler and native CPU backend in this release build on the adaptations used in [The Last of Us Remastered Android](https://github.com/erickmendes22/tlou-remastered-android).
- **[JICA98/panvk-kbase-android](https://github.com/JICA98/panvk-kbase-android)**, **[MineGraph-bilibili/panvk-Android](https://github.com/MineGraph-bilibili/panvk-Android)** and **[JimVulkan/mali-panvk](https://github.com/JimVulkan/mali-panvk)** — PanVK driver development and bundled alternatives.
- **StevenMXZ, WinNative-Emu and Mesa/Turnip contributors** — bundled drivers and their fixes.

### 0.28 그래픽 변경 출처 · Graphics credits

[SpartanPort](https://github.com/FelipePrado0/SpartanPort) contributors and shadPS4 contributors. Selected changes adapted for the Android renderer.

- [#1218](https://github.com/FelipePrado0/SpartanPort/pull/1218) — 이미지 형식 검사와 캐시 세대 확인 · Clear format and descriptor generation guards
- [#1296](https://github.com/FelipePrado0/SpartanPort/pull/1296) — 텍스처 확장과 축소 이미지 보존 · Texture growth and mip preservation
- [#1325](https://github.com/FelipePrado0/SpartanPort/pull/1325) — 같은 바이트 범위의 읽기 대기 · Exact-range readback waits
- [#1374](https://github.com/FelipePrado0/SpartanPort/pull/1374) — 메모리 압박 시 GPU 이미지 보존 · GPU-written image retention under memory pressure

### 0.29 메모리 검토 · Runtime review

[SpartanPort의 메모리 재매핑 변경 검토 및 비교 테스트 · Android memory review and host tests](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.29/docs/ANDROID-MEMORY-REVIEW.md)

SpartanPort 기여자들의 메모리 분할, 고정 주소 교체 및 GPU 동기화 변경을 검토했습니다. 0.29는 기존 ARM64 실행기를 유지합니다.

Thanks to the SpartanPort contributors for their work on flexible mappings, fixed replacements and GPU synchronization. The review covers these changes. The shipped ARM64 runner is unchanged.

### 0.40 성능 개선과 입력 설정 · Performance and controls

- [SpartanPort · Sabarivasan](https://github.com/FelipePrado0/SpartanPort/commit/e4607fa8f1a563ff8423e2f6dbbbc381b61af97d) — 셰이더 준비 대기열 검사 간격 · Pipeline warm-up queue cadence
- [SpartanPort · Lucas Daniel Duarte Cabral](https://github.com/FelipePrado0/SpartanPort/commit/964cfa94d4d0e466f74eb001241a2083b11f6f48) — 정확한 주소 기준의 텍스처 검색 · Exact-address texture lookup
- [zFitness Bionic v4](https://github.com/zFitness/gow3_android/tree/v2.1.7-bionic-v4) — 버튼 매핑 기능 참고 · Controller mapping reference. This port stores digital assignments separately for Android and direct USB input.

### 0.46 모바일 렌더링 · Mobile rendering

- [Asterwake](https://github.com/Link-248/asterwake/tree/main/dm/gfx/vk_android/sgsr) · Qualcomm Snapdragon Game Super Resolution 1
- [AMD FidelityFX Super Resolution 1](https://github.com/GPUOpen-Effects/FidelityFX-FSR) · EASU
- [셰이더 라이선스 · Spatial shader notices](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.59/gpu/shadps4/video_core/host_shaders/SPATIAL-NOTICES.md)
- [SpartanPort](https://github.com/FelipePrado0/SpartanPort/commit/10a7864b9c98) · MSAA 설정과 원본 메모리 구조 분리 참고 · Host sample counts and guest memory layout

### 0.50 프레임 생성과 화면 확대 · Frame generation and upscaling

- [ZeroFGLabs/ZeroFG v1.3.0](https://github.com/ZeroFGLabs/ZeroFG/tree/1e4b887c535d68d94051a9603026d04f60994e0b) · ZeroFG and ZeroPacer · [GPL-2.0-or-later](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.59/docs/ZEROFG-NOTICE.md)
- [Asterwake](https://github.com/Link-248/asterwake/tree/d9d6cf756fc3d62716ab88863042a1b804214421/dm/gfx/vk_android/fsr4npu) · FSR 4.1.2 Lite, Snapdragon HTP · [출처와 별도 파일 안내 · Sources and external files](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.59/docs/FSR41-LITE.md)

### 0.54 · FSR 4.1 Lite

AMD, Vela, Winlator-NeuralScale, GameNative, BananaNative, Link-248과 Asterwake 개발자, pellaaa93님께 감사드립니다.

AMD의 FSR 모델, Vela의 셰이더 변환 작업과 Winlator-NeuralScale의 구현을 바탕으로, 이 포트는 Asterwake의 Android 연동 코드와 pellaaa93의 모델 배포본을 사용합니다.

This port uses the Android integration from Asterwake and the model pack published by pellaaa93. The work builds on AMD FSR, shader conversion in Vela and the Winlator-NeuralScale implementation. [모델·셰이더 출처와 제작 도구 · Data and source credits](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.59/docs/FSR41-CREDITS.md)

### 0.56 · 동작 참고 자료 / Implementation references

[Qualcomm libqcperf](https://github.com/qualcomm/libqcperf) · [NPUForge Android](https://github.com/AbrahamPaulJ/npuforge/blob/main/docs/ANDROID.md) · [Snapdragon GSR 1](https://github.com/SnapdragonGameStudios/snapdragon-gsr/tree/main/sgsr/v1) · [cherry-native frame pacing](https://github.com/skoghostz/cherry-native/blob/main/docs/reference/frame-rate.md)

[변경 내역과 참고 범위 · Integration notes](https://github.com/Zbes/gow3_android_daedalus_fork/blob/0.59/docs/ANDROID-PORT-CHANGES.md)

### 0.57 · 게임 세션과 NPU 1.5× / Game session and NPU 1.5×

- [공간 필터와 Vulkan 셰이더 / Spatial filter and Vulkan shader](https://github.com/Zbes/gow3_android_daedalus_fork/tree/0.59/gpu/third_party/port_npu) · GPL-3.0-or-later. This port generates the 3:2 Catmull–Rom coefficients directly. It uses Asterwake’s HTP and Vulkan buffer transport. No weights or shaders from another game are used in this mode.
- [Qualcomm FastRPC](https://github.com/qualcomm/fastrpc/blob/development/inc/remote.h) · Session API reference. Qualcomm QNN 2.52.0 is installed separately.
- [Android notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission) · [Android process lifecycle](https://developer.android.com/guide/components/activities/process-lifecycle)
