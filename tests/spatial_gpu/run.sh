#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Ubuntu: gcc libvulkan-dev mesa-vulkan-drivers vulkan-validationlayers glslang-tools spirv-tools
set -euo pipefail
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -f "$tmp/spatial.spv" "$tmp/test" "$tmp/log"; rmdir "$tmp"' EXIT
src=gpu/third_party/port_npu
glslangValidator -V --target-env vulkan1.1 "$src/spatial.comp" -o "$tmp/spatial.spv"
spirv-val --target-env vulkan1.1 "$tmp/spatial.spv"
gcc -std=c11 -O2 -Wall -Wextra -Werror -I"$src" tests/spatial_gpu/main.c -o "$tmp/test" -lvulkan -lm
for icd in /usr/share/vulkan/icd.d/lvp_icd*.json; do
    [[ -f "$icd" ]] || continue
    export VK_DRIVER_FILES="$icd" VK_ICD_FILENAMES="$icd"
    export VK_LAYER_ENABLES=VK_VALIDATION_FEATURE_ENABLE_SYNCHRONIZATION_VALIDATION_EXT
    timeout 120 "$tmp/test" "$tmp/spatial.spv" 2>&1 | tee "$tmp/log"
    if grep -Eq 'Validation Error|VUID-|SYNC-HAZARD|UNASSIGNED-.*[Ee]rror' "$tmp/log"; then
        echo "Vulkan validation failed" >&2
        exit 1
    fi
    exit 0
done
echo "Install mesa-vulkan-drivers for lavapipe" >&2
exit 1
