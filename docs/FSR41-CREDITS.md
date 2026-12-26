# FSR 4.1 Lite · 감사의 글과 소스 / Credits and sources

Android에서 FSR 4.1 Lite를 사용할 수 있도록 기여해 주신 AMD, Vela, Winlator-NeuralScale, GameNative, BananaNative, Link-248과 Asterwake 기여자, pellaaa93님께 감사드립니다.

Thank you to AMD and the developers who brought FSR 4.1 Lite to Android. The app includes 12 SPIR-V passes, weights and two quantised graph packs. It derives the 720p layout at installation of the optional runtime. No companion app is installed.

- AMD FSR SDK 2.4.0, Vulkan upscaler, MIT. Copyright (C) Advanced Micro Devices, Inc. The full license is included in port_lite_notice.txt. [SDK license](https://github.com/GPUOpen-LibrariesAndSDKs/FidelityFX-SDK/blob/7539ae8b6568ad29ed78a753404351daf3b5cca7/docs/license.md)
- [Vela shader sources, extraction and converted passes](https://github.com/zrprod9-cmyk/vela/tree/d2f8333a87d82501482932da59a5166f86599f33/provider/spirv-sources)
- [Winlator-NeuralScale packer, tier builder and renderer](https://github.com/michaelisomer-cyber/Winlator-NeuralScale/tree/fbd2a01a044bbab3d866f79d72311931bd11d2fd/app/src/main/cpp/fsr4npu) and [model data](https://github.com/michaelisomer-cyber/Winlator-NeuralScale/tree/fbd2a01a044bbab3d866f79d72311931bd11d2fd/app/src/main/assets/fsr4/fsr412_lite)
- [pellaaa93 model release](https://github.com/pellaaa93/asterwake/releases/tag/v1.0.13-odin3-fsr4) and [changes for passes 0000 and 0010](https://github.com/pellaaa93/asterwake/commit/8b78eb9b310182d02f14472dc9854eea38e14840)
- [Asterwake adapter and notices](https://github.com/Link-248/asterwake/tree/d9d6cf756fc3d62716ab88863042a1b804214421/dm/gfx/vk_android/fsr4npu) and [720p generator](https://github.com/Link-248/asterwake/blob/d9d6cf756fc3d62716ab88863042a1b804214421/dm/gfx/tools/fsr4_lite_720.py)
- [Android port source and build scripts](https://github.com/Zbes/gow3_android_daedalus_fork/tree/build-port-0.54/tools/android/bionic) · [Build workflow](https://github.com/Zbes/gow3_android_daedalus_fork/blob/ae17ccdfccf434d5a06ffd62839365c72189a7e7/.github/workflows/lsfg4-arm64.yml)

The upstream contributions retain their GPL terms. See port_lite_license.txt and port_lite_notice.txt under About → Third-party licenses. Qualcomm QNN is an optional separate download from [Maven Central](https://central.sonatype.com/artifact/com.qualcomm.qti/qnn-runtime/2.52.0) under its own terms. The installer preserves its LICENSE.pdf and NOTICE.txt.
