#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Prepare just the Asterwake Lite Vulkan and direct QNN sources for an ARM64 build.

Usage: python3 tools/android/bionic/prepare_lite_sources.py /tmp/lite-src
The Git checkout must contain the pinned commit. Model data and proprietary
runtime libraries are not inputs to this step.
"""

import argparse
from pathlib import Path
import re
import subprocess

PIN = "d9d6cf756fc3d62716ab88863042a1b804214421"  # Link-248/asterwake
VK_DIR = "dm/gfx/vk_android"
DEST = Path(__file__).resolve().parents[3] / "gpu/third_party/port_lite"
FILES = (
    "LICENSE.GPL-3.0", "fsr412_lite.c", "fsr412_lite.h", "fsr4_in.comp",
    "fsr4_pipeline.h", "fsr4_qnn.c", "fsr4_qnn.h", "fsr4_seam_proto.h",
    "fsr4_size.h", "fsr4_slot.h", "fsr_gpu_timer.h",
)


def pinned_file(checkout, path):
    # Use the pinned Git object even if a working file has local changes.
    return subprocess.check_output([
        "git", "--no-replace-objects", "-C", str(checkout), "cat-file", "blob",
        f"{PIN}:{VK_DIR}/{path}",
    ]).decode("utf-8")


def nonblocking_dispatch(source):
    # Preserve the slot mutex and f4_collect. A late HTP job owns its input
    # until it returns, while the render thread can proceed with the GPU path.
    start = "        if (!overlap) {\n            struct timespec dl;"
    end = "        F4Slot result = c->results[previous], reuse = c->results[previous ^ 1];"
    if source.count(start) != 1 or source.count(end) != 1:
        raise ValueError("Unexpected Lite result collection block")
    first, last = source.index(start), source.index(end)
    wait = source[first:last]
    if ("pthread_cond_clockwait(&c->npu_done_cv," not in wait or
            "12000000L" not in wait or wait.count("\n") != 9 or
            "f4_collect(result, c->npu_frame_idx, &c->npu_late)" not in source[last:]):
        raise ValueError("Lite late-result handling changed")
    return (source[:first] + "        // Android port: collect without a render-thread wait.\n"
            + source[last:])


def android_qnn(source):
    """Keep FastRPC optional and report device setup in the exportable child log."""
    def patch(before, after):
        nonlocal source
        if source.count(before) != 1:
            raise ValueError(f"Unrecognized QNN source near {before[:54]}")
        source = source.replace(before, after)

    patch("void *lib_cdsp, *lib_sys, *lib_htp, *lib_prep;", r'''void *lib_cdsp, *lib_sys, *lib_htp, *lib_prep, *lib_stub;''')
    patch("    if (!rt->lib_cdsp) return;", r'''    if (!rt->lib_cdsp) {
        fprintf(stderr, "PORT_QNN public_cdsprpc=unavailable\n");
        return;
    }''')
    patch("    if (!ctl) return;", r'''    if (!ctl) {
        fprintf(stderr, "PORT_QNN public_cdsprpc=loaded control=unavailable\n");
        return;
    }''')
    patch("    if (rc != 0) F4_LOGW(\"remote_handle_control", r'''    fprintf(stderr, "PORT_QNN public_cdsprpc=loaded control=%d\n", rc);
    if (rc != 0) F4_LOGW("remote_handle_control''')
    patch("    F4_LOGE(\"QNN[%u]: %s\", level, msg);", r'''    // Capture a bounded set of SDK warnings. Omit paths and control chars.
    static unsigned reports;
    if (__atomic_fetch_add(&reports, 1u, __ATOMIC_RELAXED) < 16u) {
        for (char *p = msg; *p; ++p) {
            if (*p == '/' || *p == '\\') { *p = 0; break; }
            if ((unsigned char)*p < 32) *p = ' ';
        }
        fprintf(stderr, "PORT_QNN sdk=%u %.240s\n", level, msg);
    }
    F4_LOGE("QNN[%u]: %s", level, msg);''')
    patch("    if (rt->lib_htp) dlclose(rt->lib_htp);", r'''    if (rt->lib_htp) dlclose(rt->lib_htp);
    if (rt->lib_stub) dlclose(rt->lib_stub);''')
    patch("    QnnHtpDevice_CustomConfig_t pd_cfg;", r'''    // Resolve the staged V79 host stub in the same linker namespace as QNN.
    // Allow QNN's own resolver to continue if the optional preload failed.
    g_rt.lib_stub = dlopen_qnn_lib_flags(fsr4_dir, "libQnnHtpV79Stub.so", RTLD_NOW | RTLD_LOCAL);
    char skel[640];
    snprintf(skel, sizeof skel, "%s/adsp/libQnnHtpV79Skel.so", fsr4_dir);
    fprintf(stderr, "PORT_QNN v79_stub=%d skel_readable=%d\n",
            g_rt.lib_stub != NULL, access(skel, R_OK) == 0);
    QnnHtpDevice_CustomConfig_t pd_cfg;''')
    patch("    Qnn_ErrorHandle_t de = g_rt.Q->deviceCreate(g_rt.logger, dev_cfgs, &g_rt.device);", r'''    Qnn_ErrorHandle_t de = g_rt.Q->deviceCreate(g_rt.logger, dev_cfgs, &g_rt.device);
    fprintf(stderr, "PORT_QNN device_profile=v79 rc=0x%llx handle=%d\n",
            (unsigned long long)de, g_rt.device != NULL);''')
    patch("        de = g_rt.Q->deviceCreate(g_rt.logger, NULL, &g_rt.device);", r'''        de = g_rt.Q->deviceCreate(g_rt.logger, NULL, &g_rt.device);
        fprintf(stderr, "PORT_QNN device_profile=default rc=0x%llx handle=%d\n",
                (unsigned long long)de, g_rt.device != NULL);''')
    return source


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("checkout", type=Path)
    checkout = parser.parse_args().checkout.resolve(strict=True)
    files = {name: pinned_file(checkout, "fsr4npu/" + name) for name in FILES}
    files["vka_ndsr_fsr4in.h"] = pinned_file(checkout, "vka_ndsr_fsr4in.h")
    files["fsr412_lite.c"] = nonblocking_dispatch(files["fsr412_lite.c"])
    files["fsr4_qnn.c"] = android_qnn(files["fsr4_qnn.c"])
    shader = files["vka_ndsr_fsr4in.h"]
    if "uint32_t vka_ndsr_fsr4in[]" not in shader or "0x07230203" not in shader:
        raise ValueError("Missing conversion shader")
    for name, source in files.items():
        for dependency in re.findall(r'^\s*#include\s+"([^"]+)"', source, re.M):
            if dependency not in files:
                raise ValueError(f"{name} references unstaged header {dependency}")
    DEST.mkdir(parents=True, exist_ok=True)
    for name, source in files.items():
        (DEST / name).write_bytes(source.encode("utf-8"))
    print(f"Staged {len(files)} Lite source and license files from Link-248/asterwake@{PIN}")


if __name__ == "__main__":
    main()
