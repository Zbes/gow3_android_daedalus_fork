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

    patch('#include "fsr4_qnn.h"', r'''#include "fsr4_qnn.h"
#include "port_qnn.h"
#include "../port_npu/port_spatial.h"''')
    patch("void *lib_cdsp, *lib_sys, *lib_htp, *lib_prep;",
          "void *lib_cdsp, *lib_sys, *lib_htp, *lib_prep, *lib_stub;")
    patch("    (void)dir;\n    return dlopen(soname, flags);", r'''    char path[640];
    if (!port_qnn_path(path, sizeof path, dir, soname)) {
        fprintf(stderr, "PORT_QNN invalid_pack_layout\n");
        return NULL;
    }
    void *lib = dlopen(path, flags);
    if (!lib) fprintf(stderr, "PORT_QNN load_failed=%s\n", soname);
    return lib;''')

    # Resolve only the optional RPC library. Adding the full vendor directory
    # to LD_LIBRARY_PATH can replace the system C++ runtime used by liblog.
    patch('    return dlopen("libcdsprpc.so", RTLD_NOW | RTLD_GLOBAL);',
          r'''    void *rpc = dlopen("libcdsprpc.so", RTLD_NOW | RTLD_GLOBAL);
    if (!rpc) rpc = dlopen("/vendor/lib64/libcdsprpc.so", RTLD_NOW | RTLD_GLOBAL);
    return rpc;''')

    # FastRPC request IDs are scoped to the API. Ask the optional public
    # session API before any buffer allocation can open a cDSP session.
    patch("typedef int (*pfn_remote_handle_control)(uint32_t req, void *data, uint32_t len);", "")
    patch(r'''    if (!rt->lib_cdsp) return;
    pfn_remote_handle_control ctl = (pfn_remote_handle_control)dlsym(rt->lib_cdsp, "remote_handle_control");
    if (!ctl) return;
    struct { uint32_t domain; uint32_t enable; } req = {3u, 1u};
    int rc = ctl(4u, &req, (uint32_t)sizeof req);
    if (rc != 0) F4_LOGW("remote_handle_control unsigned PD returned %d (continuing)", rc);''',
          r'''    if (!rt->lib_cdsp) {
        fprintf(stderr, "PORT_QNN public_cdsprpc=unavailable\n");
        return;
    }
    PortSessionControl ctl = (PortSessionControl)dlsym(rt->lib_cdsp, "remote_session_control");
    if (!ctl) {
        fprintf(stderr, "PORT_QNN public_cdsprpc=loaded session_control=unavailable\n");
        return;
    }
    int rc = port_qnn_session(ctl);
    fprintf(stderr, "PORT_QNN public_cdsprpc=loaded session_control=%d\n", rc);''')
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
    patch(r'''    if (rt->lib_prep) dlclose(rt->lib_prep);
    if (rt->lib_htp) dlclose(rt->lib_htp);''', r'''    if (rt->lib_htp) dlclose(rt->lib_htp);
    if (rt->lib_prep) dlclose(rt->lib_prep);
    if (rt->lib_stub) dlclose(rt->lib_stub);''')
    patch("static int rt_acquire_locked(const char *fsr4_dir, const char *power_mode)",
          "static int rt_acquire_locked(const char *fsr4_dir, const char *power_mode, int cold)")
    patch('    g_rt.lib_htp = dlopen_qnn_lib(fsr4_dir, "libQnnHtp.so");', r'''    // Have the V79 stub in the same namespace before initializing the HTP
    // backend. A warm cache can skip mapping the large graph compiler. The
    // compile path still loads it on demand if a cached graph was rejected.
    g_rt.lib_stub = dlopen_qnn_lib(fsr4_dir, "libQnnHtpV79Stub.so");
    if (cold)
        g_rt.lib_prep = dlopen_qnn_lib_flags(fsr4_dir, "libQnnHtpPrepare.so", RTLD_NOW | RTLD_GLOBAL);
    char skel[640];
    snprintf(skel, sizeof skel, "%s/adsp/libQnnHtpV79Skel.so", fsr4_dir);
    fprintf(stderr, "PORT_QNN v79_stub=%d skel_readable=%d cold=%d prepare=%d\n",
            g_rt.lib_stub != NULL, access(skel, R_OK) == 0, cold, g_rt.lib_prep != NULL);
    g_rt.lib_htp = dlopen_qnn_lib(fsr4_dir, "libQnnHtp.so");''')
    patch("{ g_rt.Q = &qlist[i]->v2_36; break; }", r'''{
            Qnn_ApiVersion_t v = qlist[i]->apiVersion;
            fprintf(stderr, "PORT_QNN provider=%u core=%u.%u backend=%u.%u\n",
                    qlist[i]->backendId, v.coreApiVersion.major, v.coreApiVersion.minor,
                    v.backendApiVersion.major, v.backendApiVersion.minor);
            g_rt.Q = &qlist[i]->v2_36;
            break;
        }''')
    patch("    Qnn_ErrorHandle_t de = g_rt.Q->deviceCreate(g_rt.logger, dev_cfgs, &g_rt.device);", r'''    Qnn_ErrorHandle_t de = g_rt.Q->deviceCreate(g_rt.logger, dev_cfgs, &g_rt.device);
    fprintf(stderr, "PORT_QNN device_profile=v79 rc=0x%llx handle=%d\n",
            (unsigned long long)de, g_rt.device != NULL);''')
    patch("        de = g_rt.Q->deviceCreate(g_rt.logger, NULL, &g_rt.device);", r'''        de = g_rt.Q->deviceCreate(g_rt.logger, NULL, &g_rt.device);
        fprintf(stderr, "PORT_QNN device_profile=default rc=0x%llx handle=%d\n",
                (unsigned long long)de, g_rt.device != NULL);''')
    patch('    uint8_t *wpk = read_bin_file(wpk_path, &wpk_sz);', r'''    uint8_t *wpk = NULL;
    if (!strcmp(wpack_rel, "@port_spatial")) {
        const uint8_t *built_in = port_spatial_wpack(&wpk_sz);
        if (built_in && wpk_sz) {
            wpk = (uint8_t *)malloc(wpk_sz);
            if (wpk) memcpy(wpk, built_in, wpk_sz);
        }
    } else {
        wpk = read_bin_file(wpk_path, &wpk_sz);
    }''')
    patch("wl_fsr4_qnn *wl_fsr4_qnn_init_wpack_layout(",
          '#include "port_qnn_graph.inc"\n\nwl_fsr4_qnn *wl_fsr4_qnn_init_wpack_layout(')
    patch(r'''    if (!qnn_ahb_alloc(&q->buf, total_ahb_bytes, q->dline)) {
        free(wpk);
        wl_fsr4_qnn_free(q);
        return NULL;
    }

    pthread_mutex_lock(&g_rt_mu);
    int acq_ok = rt_acquire_locked(fsr4_dir, power_mode);
    if (!acq_ok) {''', r'''    char cache_path[640];
    snprintf(cache_path, sizeof cache_path, "%s/%s", fsr4_dir, cache_rel);
    int cold = access(cache_path, R_OK) != 0;
    pthread_mutex_lock(&g_rt_mu);
    q->has_rt = rt_acquire_locked(fsr4_dir, power_mode, cold);
    if (!q->has_rt || !qnn_ahb_alloc(&q->buf, total_ahb_bytes, q->dline)) {''')
    patch("    q->has_rt = 1;\n\n", "")
    patch("    wl_fsr4_qnn *q = (wl_fsr4_qnn *)calloc(1, sizeof *q);", r'''    if (!port_qnn_layout(total_ahb_bytes, in_offs, out_offs,
                         hdr.in_h, hdr.in_w, hdr.in_c, hdr.out_h, hdr.out_w, hdr.out_c)) {
        set_qnn_err("qnn_layout");
        free(wpk);
        return NULL;
    }
    wl_fsr4_qnn *q = (wl_fsr4_qnn *)calloc(1, sizeof *q);''')
    patch(r'''    if (!ok) {
        if (compile_wpack_to_cache_locked(q->dir, wpk, wpk_sz, cache_rel, graph_name)) {
            ok = graph_load_locked(&q->graph, q->dir, cache_rel, &q->buf, 2, in_offs, out_offs, &hdr);
        }
    }
    pthread_mutex_unlock(&g_rt_mu);''', r'''    int compiled = !ok;
    if (!ok && compile_wpack_to_cache_locked(q->dir, wpk, wpk_sz, cache_rel, graph_name)) {
        ok = graph_load_locked(&q->graph, q->dir, cache_rel, &q->buf, 2, in_offs, out_offs, &hdr);
    }
    if (ok)
        ok = port_test_graph_locked(q, cache_rel, graph_name, in_offs, out_offs, &hdr);
    fprintf(stderr, "PORT_QNN graph=%s source=%s result=%s\n",
            graph_name ? graph_name : "lite", compiled ? "compile" : "cache",
            ok ? "ready" : g_qnn_last_err);
    pthread_mutex_unlock(&g_rt_mu);''')
    patch("    int has_rt;", "    int has_rt, reported;")
    patch("    double dt = t1 - t0;", r'''    double dt = t1 - t0;
    if (qe != QNN_SUCCESS_CODE || !q->reported) {
        fprintf(stderr, "PORT_QNN live_slot=%d shared=%d rc=0x%llx ms=%.2f\n",
                slot, zero_copy, (unsigned long long)qe, dt);
        q->reported = 1;
    }''')
    return source


def spatial_worker(unit):
    """Bounded spatial QoS on the existing worker. Fail on an upstream source change."""
    def replace(old, new):
        nonlocal unit
        if unit.count(old) != 1:
            raise ValueError("Unexpected NPU worker anchor: " + old[:50])
        unit = unit.replace(old, new)

    replace('#include "fsr4_slot.h"', '#include "fsr4_slot.h"\n#include "sr_policy.h"')
    replace("    F4Slot results[2];", "    F4Slot results[2];\n    PortSrTiming sr;")
    replace("    int htp_is_idle = 0;", "    int htp_is_idle = 0;\n    PortSrVote sr_vote = {0};\n    PortSrWake sr_wake = {0};")
    replace("""        c->npu_q_head++;
        pthread_mutex_unlock(&c->npu_mu);

        if (first_job || htp_is_idle) {""", """        c->npu_q_head++;
        const uint64_t sr_until = c->sr.requested_until;
        const uint64_t published = c->sr.published[slot];
        pthread_mutex_unlock(&c->npu_mu);

        const int sr_adaptive = c->sr.enabled && c->released[slot] && !c->npu_ahb_staging;
        if (first_job || htp_is_idle) sr_wake = (PortSrWake){0};
        const uint32_t sr_hint = sr_adaptive ? port_sr_hint(&sr_wake) : 0;
        int sr_boost = 0, sr_error = 0;
        unsigned sr_polls = 0;
        if (c->sr.enabled) {
            // Set votes before the GPU release check, outside the mutex. The
            // existing gear controller can always choose a higher level.
            const uint64_t now = l4_us();
            int want_mid = !htp_is_idle && !htp_gear && sr_until > now;
            if (first_job || htp_is_idle || port_sr_vote_due(sr_vote, now, want_mid)) {
                const char *mode = l4_htp_gear_mode(want_mid ? 1 : htp_gear, c->power_mode);
                sr_error = wl_fsr4_qnn_set_power_mode(c->npu_qnn, mode) != 0;
                sr_boost = want_mid && !sr_error;
                sr_vote = port_sr_voted(sr_vote, now, want_mid, sr_error);
                first_job = htp_is_idle = 0;
            }
        } else if (first_job || htp_is_idle) {""")
    replace("        int gpu_ready = 0;", """        int gpu_ready = 0;
        const uint64_t sr_wait_start = sr_adaptive ? l4_us() : 0;""")
    replace("            struct timespec ts = { 0, (iter == 0) ? 1000000L : 250000L };",
            """            struct timespec ts = { 0, (iter == 0) ? 1000000L : 250000L };
            if (sr_adaptive) {
                const uint64_t now = l4_us();
                const uint64_t elapsed = now - sr_wait_start;
                if (elapsed >= 250000) break;
                uint32_t delay = port_sr_sleep_us(sr_hint, now - published, (unsigned)iter);
                if (delay > 250000 - elapsed) delay = (uint32_t)(250000 - elapsed);
                ts.tv_nsec = (long)delay * 1000L;
            }""")
    replace("            if (c->released[slot]) {",
            "            ++sr_polls;\n            if (c->released[slot]) {")
    replace("""        int success = 0;
        uint32_t elapsed = 0;""", """        const uint64_t sr_ready = l4_us();
        if (sr_adaptive && gpu_ready) port_sr_observe(&sr_wake, sr_ready - published);
        int success = 0;
        uint32_t elapsed = 0;""")
    replace("""            if (wl_fsr4_qnn_exec_offsets_zc(c->npu_qnn, slot,""",
            """            __atomic_store_n(&c->sr.started[slot], l4_us(), __ATOMIC_RELEASE);
            if (wl_fsr4_qnn_exec_offsets_zc(c->npu_qnn, slot,""")
    replace("                // Closed-loop adaptive HTP gear shifting in Async mode", """
                // Both paths collect without a condition wait. Publish successful
                // work before gear selection or logging, including on a Lite miss.
                {
                    pthread_mutex_lock(&c->npu_mu);
                    f4_finish(&c->results[slot], seq, success, elapsed);
                    ++c->sr.jobs;
                    c->sr.htp_us += elapsed;
                    c->sr.gpu_wait_us += sr_ready - published;
                    c->sr.polls += sr_polls;
                    c->sr.boosts += sr_boost;
                    c->sr.power_errors += sr_error;
                    pthread_mutex_unlock(&c->npu_mu);
                }
                // Closed-loop adaptive HTP gear shifting in Async mode""")
    replace("                            htp_gear++;", "                            htp_gear++;\n                            sr_vote = (PortSrVote){0};")
    replace("                            htp_gear--;", "                            htp_gear--;\n                            sr_vote = (PortSrVote){0};")
    replace("""        pthread_mutex_lock(&c->npu_mu);
        f4_finish(&c->results[slot], seq, success, elapsed);
        pthread_cond_broadcast""", """        if (success) continue;
        pthread_mutex_lock(&c->npu_mu);
        f4_finish(&c->results[slot], seq, success, elapsed);
        pthread_cond_broadcast""")
    return unit


def lite_fallback(unit):
    """On 1080p colour-only HTP, let the existing spatial pass handle a miss."""
    def patch(before, after):
        nonlocal unit
        if unit.count(before) != 1:
            raise ValueError("Unexpected Lite fallback anchor: " + before[:60])
        unit = unit.replace(before, after)

    # Capture the decision before collection. F4_BUSY temporarily clears active_npu.
    patch("    c->last_overlap = overlap;", """    c->last_overlap = overlap;
    const int eco = use_npu == PORT_LITE_PREFER_SPATIAL && active_npu &&
                    !c->small && direct_out && (frame->flags & WLFSR4_FLAG_COLOR_ONLY);""")
    patch("        if (!wrote_out) {\n            // Warmup",
          "        if (!wrote_out && !eco) {\n            // Warmup")
    patch("    } else {\n        // ---- FSR 4.1.2 Lite INT8 GPU", """    } else if (eco) {
        // The worker still owns its input on BUSY. Never use or overwrite it.
        c->npu_slot_meta_valid[0] = c->npu_slot_meta_valid[1] = 0;
    } else {
        // ---- FSR 4.1.2 Lite INT8 GPU""")
    # Return after restoring all image layouts and closing the timer. rc=1 is
    # a normal fallback, including when the previous job is still outstanding.
    patch("    if (out_reason) {\n        if (prev_ready)", """    if (eco && !wrote_out) {
        if (out_reason) *out_reason = c->npu_late ? "sgsr1_while_late" : "sgsr1_while_pending";
        return 1;
    }
    if (out_reason) {
        if (prev_ready)""")
    patch("        c->submitted++;", """        c->submitted++;
        __atomic_store_n(&c->sr.started[cur], 0, __ATOMIC_RELEASE);
        c->sr.published[cur] = l4_us();""")
    patch("        F4Slot result = c->results[previous], reuse = c->results[previous ^ 1];",
          """        F4Slot result = c->results[previous], reuse = c->results[previous ^ 1];
        const uint64_t started = __atomic_load_n(&c->sr.started[previous], __ATOMIC_ACQUIRE);
        if (!result.done && !c->npu_late) {
            if (started) ++c->sr.htp_late; else ++c->sr.gpu_late;
        }""")
    return unit


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("checkout", type=Path)
    checkout = parser.parse_args().checkout.resolve(strict=True)
    files = {name: pinned_file(checkout, "fsr4npu/" + name) for name in FILES}
    files["vka_ndsr_fsr4in.h"] = pinned_file(checkout, "vka_ndsr_fsr4in.h")
    files["fsr412_lite.c"] = nonblocking_dispatch(files["fsr412_lite.c"])
    files["fsr4_qnn.c"] = android_qnn(files["fsr4_qnn.c"])
    for name in ("port_qnn.h", "port_qnn_graph.inc"):
        files[name] = Path(__file__).with_name(name).read_text(encoding="utf-8")
    # The symmetric slot size is dictated by the output. Copy only the
    # active input tensor when the driver needs the staging path.
    unit = files["fsr412_lite.c"]
    for anchor in ("off_in, c->layout.plane);", "off_in, c->layout.plane,"):
        if unit.count(anchor) != 1:
            raise ValueError("Unexpected HTP transport")
        unit = unit.replace(anchor, anchor.replace("c->layout.plane",
            "c->layout.w == 0 ? 1280u * 720u * 4u : c->layout.plane"))
    files["fsr412_lite.c"] = lite_fallback(spatial_worker(unit))
    files["fsr412_lite.h"] += "\n#define PORT_LITE_PREFER_SPATIAL 2\n"

    # Keep the local spatial filter separate from all external model files.
    sr = DEST.parent / "port_npu"
    files["sr_policy.h"] = (sr / "sr_policy.h").read_text(encoding="utf-8")
    files["fsr412_lite.c"] += "\n" + (sr / "spatial.inc").read_text(encoding="utf-8")
    files["fsr412_lite.h"] += "\n" + (sr / "spatial_api.inc").read_text(encoding="utf-8")
    import tempfile
    with tempfile.TemporaryDirectory() as tmp:
        binary = Path(tmp) / "spatial.spv"
        for symbol, defines in (("port_sr_shader", []), ("port_sr_pack", ["-DPORT_PACK_ONLY=1"])):
            subprocess.run(["glslangValidator", "-V", "--target-env", "vulkan1.1",
                            *defines, str(sr / "spatial.comp"), "-o", str(binary)], check=True)
            subprocess.run(["spirv-val", "--target-env", "vulkan1.1", str(binary)], check=True)
            data = binary.read_bytes()
            assert data[:4] == b"\x03\x02\x23\x07" and len(data) % 4 == 0
            words = [f"0x{int.from_bytes(data[i:i+4], 'little'):08x}" for i in range(0,len(data),4)]
            files[symbol + ".h"] = ("#pragma once\nstatic const uint32_t " + symbol + "[] = {\n" +
                                         ",\n".join(words) + "\n};\n")

    shader = files["vka_ndsr_fsr4in.h"]
    if "uint32_t vka_ndsr_fsr4in[]" not in shader or "0x07230203" not in shader:
        raise ValueError("Missing conversion shader")
    for name, source in files.items():
        for dependency in re.findall(r'^\s*#include\s+"([^"]+)"', source, re.M):
            if name == "fsr4_qnn.c" and dependency == "../port_npu/port_spatial.h":
                continue  # In-tree analytical kernel, not a dependency of the pinned source.
            if dependency not in files:
                raise ValueError(f"{name} references unstaged header {dependency}")
    DEST.mkdir(parents=True, exist_ok=True)
    for name, source in files.items():
        (DEST / name).write_bytes(source.encode("utf-8"))
    print(f"Staged {len(files)} Lite source and license files from Link-248/asterwake@{PIN}")


if __name__ == "__main__":
    main()
