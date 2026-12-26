#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-2.0-or-later
# Run from the repo root after staging the pinned v1.3.0 engine.
set -euo pipefail
src=gpu/third_party/zerofg
build=$(mktemp -d)
trap 'rm -rf -- "$build"' EXIT
cmake -S "$src" -B "$build" -DCMAKE_BUILD_TYPE=Release -DZEROFG_PREBUILT_SHADERS=ON
cmake --build "$build" --target zerofg --parallel 3
g++ -std=c++20 -O1 -I "$src/include" "$src/tools/inline_pacer_check.cc" -o "$build/pacer"
"$build/pacer"
g++ -std=c++20 -O1 -Wall -Wextra -Wno-missing-field-initializers -I "$src/include" \
    tests/test_zerofg.cpp "$build/libzerofg.a" -lvulkan -o "$build/zerofg-test"
export VK_DRIVER_FILES
VK_DRIVER_FILES=$(find /usr/share/vulkan/icd.d -name 'lvp*.json' -print -quit)
test -f "$VK_DRIVER_FILES"
export XDG_RUNTIME_DIR="$build"
timeout 150 "$build/zerofg-test" 2>&1 | tee "$build/vulkan.log"
if grep -Eq 'VUID-|Validation Error|SYNC-HAZARD|ERROR / SPEC' "$build/vulkan.log"; then
    echo 'ZeroFG Vulkan validation failed' >&2
    exit 1
fi
