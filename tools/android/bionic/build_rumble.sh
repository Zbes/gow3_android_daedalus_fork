#!/usr/bin/env bash
# Run at repository root after the dependency and upstream SHA checks in bionic-rumble.yml.
set -euo pipefail
base=tools/android/bionic
bt="$ANDROID_HOME/build-tools/36.0.0"
if [[ ${GOW3_DUAL_RENDERER:-0} == 1 ]]; then
    python3 "$base/ui_payload.py" prepare
else
llvm="$GOW3_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
export GOW3_UB2_NATIVE_ONLY=1
python3 "$base/rumble_payload.py" prepare
# Upstream ships the Snapdragon sources here and identifies the independent
# Mali R30 source in stage_dual_release.py. Build against the corresponding
# GPU libraries and keep the original native-only linker flags for each.
mali=13e261fbfbab83847292deb3e8af3fbf0aef2676
grep -F "MALI_COMMIT = '$mali'" "$base/stage_dual_release.py"
git fetch --no-tags --depth=1 https://github.com/erickmendes22/gow3_android_daedalus_fork.git "$mali"
test "$(git rev-parse FETCH_HEAD)" = "$mali"
mkdir -p mali-build
git archive "$mali" src gpu | tar -x -C mali-build
echo 'e1e7523b5f49f751e708f5309cbb5c8ccb1c7248  src/runtime_pad.c (base)'
test "$(git hash-object mali-build/src/runtime_pad.c)" = "e1e7523b5f49f751e708f5309cbb5c8ccb1c7248"
test "$(git hash-object mali-build/src/runtime_audio_bionic.c)" = "86eca0fff6d1429deed278afae04c9cfa7c6364d"
test "$(git hash-object mali-build/src/runtime_services.c)" = "fbd1278364aff340e6511d91051625a03b2b767b"
cp src/runtime_pad.c src/runtime_audio_bionic.c src/runtime_services.c src/android_save_list.h mali-build/src/
mkdir -p mali-build/tools/android/bionic
cp "$base/build_runtime.sh" mali-build/tools/android/bionic/
for part in third_party .local-deps out; do
    ln -s "$PWD/$part" "mali-build/$part"
done
for target in runtime runtime.mali; do
    echo "Building $target probe"
    python3 "$base/rumble_payload.py" link "$target"
    tree=.
    if [[ $target == runtime.mali ]]; then tree=mali-build; fi
    bash "$tree/$base/build_runtime.sh" --probe-only
    "$llvm/llvm-strip" --strip-unneeded out/bionic/bin/gow3-probe
    # Check that the dynamic runtime entry points and library dependencies used
    # by the stock probe are all available in the rebuilt one.
    for item in out/reference-probe out/bionic/bin/gow3-probe; do
        "$llvm/llvm-nm" -D --defined-only -j "$item" | sort -u > "$item.exports"
        "$llvm/llvm-readelf" -d "$item" | grep NEEDED | sort > "$item.needed"
    done
    comm -23 out/reference-probe.exports out/bionic/bin/gow3-probe.exports > out/missing-exports
    if [[ -s out/missing-exports ]]; then cat out/missing-exports; exit 1; fi
    diff -u out/reference-probe.needed out/bionic/bin/gow3-probe.needed
    python3 "$base/rumble_payload.py" replace "$target"
done
fi
# Retry a transient Gradle dependency download without rerunning the native build.
gradle_log=$(mktemp)
for attempt in 1 2 3; do
    if bash android-launcher/gradlew -p android-launcher :app:assembleRelease :app:testReleaseUnitTest \
    --tests com.gow3.android.GameSfoTest --tests com.gow3.android.Gow3IniTest --tests com.gow3.android.SaveArchiveTest --tests com.gow3.android.LogArchiveTest \
    -Pgow3Bionic=true -Pgow3BionicUboTest=true -Pgow3Rumble=true \
    -Pandroid.onlyEnableUnitTestForTheTestedBuildType=false --no-daemon --max-workers=2 2>&1 | tee "$gradle_log"; then
        break
    fi
    if [[ $attempt == 3 ]] || ! grep -Eqi 'Could not (GET|HEAD|resolve|download)|was not found in any of the following sources|timed out|connection reset|HTTP (429|50[0234])' "$gradle_log"; then
        exit 1
    fi
    sleep "$((attempt * 15))"
done
rm -f -- "$gradle_log"
mkdir -p out/rumble-delivery
apk=out/rumble-delivery/gow3-android-port-0.62.apk
"$bt/zipalign" -P 16 -f 4 android-launcher/app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk out/aligned.apk
# Disposable test signature. Never retain or publish a keystore or its password.
export KEY_PASS="$(openssl rand -hex 24)"
keytool -genkeypair -keystore "$RUNNER_TEMP/test.p12" -storetype PKCS12 \
    -storepass:env KEY_PASS -alias test -keyalg RSA -keysize 3072 -validity 3650 \
    -dname "CN=God of War III Android CI"
"$bt/apksigner" sign --ks "$RUNNER_TEMP/test.p12" --ks-pass env:KEY_PASS \
    --v4-signing-enabled false --out "$apk" out/aligned.apk
"$bt/apksigner" verify --verbose --print-certs "$apk"
sha256sum "$bt/lib/apksigner.jar"
"$bt/zipalign" -P 16 -c 4 "$apk"
python3 "$base/validate_apk.py" "$apk" --aapt "$bt/aapt" --dual-release --rumble
if [[ ${GOW3_DUAL_RENDERER:-0} == 1 ]]; then
    python3 "$base/ui_payload.py" verify "$apk"
else
    python3 "$base/rumble_payload.py" verify "$apk"
fi
"$bt/aapt" dump badging "$apk" | grep -E 'package:|application:|VIBRATE|native-code'
(cd out/rumble-delivery && sha256sum *.apk | tee SHA256SUMS)
