// SPDX-License-Identifier: GPL-3.0-or-later
// Host checks of the Android adapter with a recording provider, no device or model.
#include <assert.h>
#include "port_qnn.h"
#include "fsr4_size.h"

static int control(uint32_t request, void *data, uint32_t length) {
    assert(request == 2 && length == 2 * sizeof(int));
    int words[2];
    memcpy(words, data, sizeof words);
    assert(words[0] == 3 && words[1] == 1);
    return -17;
}

static Qnn_Tensor_t inputs[2], outputs[2];
static int calls, fail;
static Qnn_ErrorHandle_t execute(Qnn_GraphHandle_t graph, const Qnn_Tensor_t *in,
        uint32_t nin, Qnn_Tensor_t *out, uint32_t nout, Qnn_ProfileHandle_t profile,
        Qnn_SignalHandle_t signal) {
    assert(graph == &calls && !profile && !signal);
    assert(calls < 2 && nin == 1 && nout == 1);
    assert(in == &inputs[calls] && out == &outputs[calls]);
    return calls++ == fail ? 0x12345678aULL : QNN_SUCCESS_CODE;
}

int main(void) {
    assert(port_qnn_session(control) == -17);
    char path[192];
    const char *lib = "libQnnHtp.so";
    assert(port_qnn_path(path, sizeof path, "/app/ready/fsr4", lib));
    assert(!strcmp(path, "/app/ready/lib/libQnnHtp.so"));
    assert(port_qnn_path(path, sizeof path, "/app/arm64/fsr4", "libQnnHtpV79Stub.so"));
    assert(!strcmp(path, "/app/arm64/lib/libQnnHtpV79Stub.so"));
    assert(!port_qnn_path(path, 8, "/app/ready/fsr4", lib));
    assert(!port_qnn_path(path, sizeof path, "relative/fsr4", lib));
    assert(!port_qnn_path(path, sizeof path, "/app/ready/other", lib));
    assert(!port_qnn_path(path, sizeof path, "/app/ready/fsr4", "libQnn/other"));

    for (int small = 0; small < 2; ++small) {
        F4Layout l = f4_layout(small);
        uint32_t h = l.h / 2 + 2, w = l.w / 2 + 2;
        uint64_t lin[] = {0, l.stride}, lout[] = {l.output, l.stride + l.output};
        assert(port_qnn_layout(2 * l.stride, lin, lout, h, w, 16, h, w, 16));
    }
    const uint64_t plane = (8294400u + 4095u) & ~4095u;
    const uint64_t in[] = {0, 2 * plane};
    uint64_t out[] = {plane, 3 * plane};
    assert(port_qnn_layout(4 * plane, in, out, 720, 1280, 4, 360, 640, 36));
    assert(!port_qnn_layout(out[1] + 8294399, in, out, 720, 1280, 4, 360, 640, 36));
    assert(!port_qnn_layout(4 * plane, in, out, 720, 1280, 4, 360, 640, 0));
    out[0] = 0;
    assert(!port_qnn_layout(4 * plane, in, out, 720, 1280, 4, 360, 640, 36));

    QnnInterface_ImplV2_36_t api = {.graphExecute = execute};
    for (fail = 0; fail <= 2; ++fail) {
        int completed = -1;
        calls = 0;
        Qnn_ErrorHandle_t rc = port_qnn_probe(&api, &calls, inputs, outputs, &completed);
        assert(completed == fail);
        assert(calls == (fail < 2 ? fail + 1 : 2));
        assert(rc == (fail < 2 ? 0x12345678aULL : QNN_SUCCESS_CODE));
    }
    puts("PASS: private QNN paths, FastRPC session request and two-slot execution probe");
}
