// SPDX-License-Identifier: GPL-3.0-or-later
// App-private QNN loader and host-testable parts of the Android HTP handshake.
#pragma once
#include "fsr4_qnn.h"
#include <stdio.h>
#include <string.h>

// qualcomm/fastrpc inc/remote.h, session_control_req_id. The same IDs
// on remote_handle_control select unrelated operations (4 queries a domain).
typedef int (*PortSessionControl)(uint32_t, void *, uint32_t);
struct PortUnsignedModule { int domain, enable; };
static inline int port_qnn_session(PortSessionControl control) {
    enum { cdsp = 3, unsigned_module = 2 };
    struct PortUnsignedModule request = {cdsp, 1};
    return control(unsigned_module, &request, sizeof request);
}

// Both the bundled and imported packs have the same sibling directories.
// Never resolve a QNN backend from another pack, GPU driver or vendor path.
static inline int port_qnn_path(char *dst, size_t cap, const char *dir, const char *name) {
    const char *end = dir ? strrchr(dir, '/') : NULL;
    if (!end || *dir != '/' || end == dir || strcmp(end, "/fsr4") ||
        !name || strncmp(name, "libQnn", 6) || strchr(name, '/') || end - dir > 511)
        return 0;
    int len = snprintf(dst, cap, "%.*s/lib/%s", (int)(end - dir), dir, name);
    return len > 0 && (size_t)len < cap;
}

// Validate both tensor pairs before opening a device. Each element of
// the Lite and spatial app-facing tensors occupies one byte. They may have
// different shapes, and all four regions must fit without overlap.
static inline int port_qnn_layout(size_t total, const uint64_t in[2], const uint64_t out[2],
        uint32_t ih, uint32_t iw, uint32_t ic, uint32_t oh, uint32_t ow, uint32_t oc) {
    if (!ih || !iw || !ic || !oh || !ow || !oc) return 0;
    uint64_t start[] = {in[0], out[0], in[1], out[1]};
    for (int i = 0; i < 4; ++i) {
        uint64_t end = total;
        for (int j = 0; j < 4; ++j) {
            if (i != j && start[i] == start[j]) return 0;
            if (start[j] > start[i] && start[j] < end) end = start[j];
        }
        if (start[i] >= end) return 0;
        uint64_t span = end - start[i];
        if ((i & 1) ? (uint64_t)oh * ow > span / oc : (uint64_t)ih * iw > span / ic)
            return 0;
    }
    return 1;
}

// A successful graphRetrieve or memRegister does not guarantee execution.
// The worker owns both zero-initialized slots until it publishes readiness.
// Do not count these synthetic inferences as presented frames.
static inline Qnn_ErrorHandle_t port_qnn_probe(const QnnInterface_ImplV2_36_t *api,
        Qnn_GraphHandle_t graph, const Qnn_Tensor_t in[2], Qnn_Tensor_t out[2], int *completed) {
    for (*completed = 0; *completed < 2; ++*completed) {
        int s = *completed;
        Qnn_ErrorHandle_t rc = api->graphExecute(graph, &in[s], 1, &out[s], 1, NULL, NULL);
        if (rc != QNN_SUCCESS_CODE) return rc;
    }
    return QNN_SUCCESS_CODE;
}
