#!/usr/bin/env bash
# GPL-3.0-or-later. Standalone AHB backend. No screen capture or Android service.
set -euo pipefail
revision=ac113a07b09aa1e0e4563c6b886ca52319b7a6ce
repo="$PWD/out/lsfg4-$revision"
src="$repo/LSFG-Android-Application/app/src/main/cpp"
build="$PWD/out/lsfg4-build"
export CCACHE_DIR="$PWD/.cache/lsfg4"
export CCACHE_BASEDIR="$PWD"
export CCACHE_MAXSIZE=600M
export CCACHE_NOHASHDIR=true
mkdir -p "$CCACHE_DIR" "$build"
if [[ ! -e "$repo" ]]; then
    git init -q "$repo"
    git -C "$repo" fetch -q --depth=1 https://github.com/snoozeGG/LSFG4-Android.git "$revision"
    git -C "$repo" checkout -q --detach FETCH_HEAD
fi
test "$(git -C "$repo" rev-parse HEAD)" = "$revision"
git -C "$repo" submodule update --init --depth=1 --jobs 4
python3 - "$repo" "$src" <<'PY'
from pathlib import Path
from subprocess import check_output
import sys
root,src=map(Path,sys.argv[1:])
def original(file):
    return check_output(['git','-C',root,'show','HEAD:'+file.relative_to(root).as_posix()]).decode()
file=src/'CMakeLists.txt'
cm=original(file).split('add_library(lsfg-android SHARED')[0]
cm+="""
add_library(gow3lsfg4 SHARED
    bridge.cpp android_shader_loader.cpp lossless_dll_report.cpp
    lsfg4/graph.cpp lsfg4/fp16.cpp lsfg4/lsfg_4_0.cpp
    lsfg4/text_finder.cpp lsfg4/text_fix.cpp crash_reporter.cpp)
target_include_directories(gow3lsfg4 PRIVATE .)
target_compile_options(gow3lsfg4 PRIVATE -fvisibility=hidden)
target_link_libraries(gow3lsfg4 PRIVATE lsfg-vk-framegen dxbc SPIRV-Tools-opt pe-parse volk log android)
target_link_options(gow3lsfg4 PRIVATE -Wl,--exclude-libs,ALL -Wl,-Bsymbolic -Wl,-z,max-page-size=16384
     -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/port.map)
"""
file.write_text(cm)
# Use the same system/Turnip dispatcher as the host. Volk stays private to the DSO.
inst=root/'lsfg-vk-android/framegen/src/core/instance.cpp'
code=original(inst)
assert code.count('volkInitialize();')==1
inst.write_text(code.replace('#include <volk.h>', '#include <volk.h>\nextern PFN_vkGetInstanceProcAddr port_dispatch;').replace('volkInitialize();',
 'volkInitializeCustom(::port_dispatch);'))
engine=src/'lsfg4/lsfg_4_0.cpp'
engine.write_text(original(engine)+"""
namespace LSFG_4_0 {
bool port_frame_done(uint64_t ns) noexcept {
    try {
        return session && session->fence && session->fence->wait(session->vk.device,ns);
    } catch (...) { return false; }
}
}
""")
PY
cp tools/android/lsfg/gow3_lsfg_api.h tools/android/lsfg4/bridge.cpp "$src/"
echo '{ global: bb_lsfg_*; local: *; };' > "$src/port.map"
cmake -G Ninja -S "$src" -B "$build" \
    -DCMAKE_TOOLCHAIN_FILE="$GOW3_NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-30 -DANDROID_STL=c++_static \
    -DCMAKE_C_COMPILER_LAUNCHER=ccache -DCMAKE_CXX_COMPILER_LAUNCHER=ccache \
    -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_FLAGS_RELEASE="-O2 -DNDEBUG"
cmake --build "$build" --target gow3lsfg4 -j4 >out/lsfg4-compile.log 2>&1 || {
    grep -m 16 -E 'error:|undefined|FAILED' out/lsfg4-compile.log || tail -n 12 out/lsfg4-compile.log
    exit 1
}
ccache -s
bin="$GOW3_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
lib=out/libgow3lsfg4.so
"$bin/llvm-strip" --strip-unneeded "$build/libgow3lsfg4.so" -o "$lib"
"$bin/llvm-readelf" -d "$lib" | grep NEEDED
"$bin/llvm-nm" --defined-only -D "$lib" > out/lsfg4-symbols
cat out/lsfg4-symbols
for item in init create_context present wait destroy_context shutdown diagnostics shader_set; do
    grep -q " T bb_lsfg_${item}$" out/lsfg4-symbols
done
echo 'PASS: LSFG 4 arm64-v8a, model and C entry points linked without player data'
# Include license files with the provider. No game files, shaders or player DLL.
{
    echo 'LSFG 4 adaptation for the Android Bionic presenter (GPL-3.0-or-later)'
    echo "Engine source https://github.com/snoozeGG/LSFG4-Android/tree/$revision"
    echo "Bridge and patches https://github.com/Zbes/gow3_android_daedalus_fork/tree/$(git rev-parse HEAD)/tools/android/lsfg4"
    (cd "$repo" && git submodule status)
    (cd "$repo" && find . -type f \( -iname 'license' -o -iname 'license.md' -o -iname 'license.txt' -o -iname 'copying' -o -iname 'notice' \) -print0 | sort -z |
        while IFS= read -r -d '' path; do
            printf '\n---- %s ----\n' "$path"; cat "$path"
        done)
} > out/lsfg4-license.txt
