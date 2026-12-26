#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# After prepare_lite_sources.py, pass the verified asset root containing fsr412_lite/.
set -euo pipefail
assets=$(realpath "${1:?usage: bash tests/lite_gpu/run.sh /path/to/fsr4}")
cd "$(dirname "$0")/../.."
src=gpu/third_party/port_lite
tmp=$(mktemp -d)
trap 'rm -f "$tmp/lite-test"; rmdir "$tmp"' EXIT
python3 -B - "$assets" <<'PY'
import sys
from pathlib import Path
sys.path.insert(0, "tools/android/bionic")
from stage_lite import verify_tier, FULL, FULL_SHA
verify_tier(Path(sys.argv[1]) / "fsr412_lite", FULL, FULL_SHA)
PY
gcc -std=gnu11 -D_GNU_SOURCE -O2 -Itests/lite_gpu -I"$src" \
    tests/lite_gpu/main.c tests/lite_gpu/probe.c -o "$tmp/lite-test" -lvulkan -lm -pthread
unset DM_VK_FSR4_PASSES DM_VK_FSR4_ONLY DM_VK_FSR4_NODISP
for icd in /usr/share/vulkan/icd.d/lvp_icd*.json; do
    [[ -f "$icd" ]] || continue
    export VK_DRIVER_FILES="$icd" VK_ICD_FILENAMES="$icd"
    timeout 300 "$tmp/lite-test" "$assets"
    exit 0
done
echo "Install mesa-vulkan-drivers for lavapipe" >&2
exit 1
