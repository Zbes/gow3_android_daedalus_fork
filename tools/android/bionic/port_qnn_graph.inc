// SPDX-License-Identifier: GPL-3.0-or-later
// Included in the pinned QNN implementation after graph_load_locked.
// Executed only by the initialization worker while holding g_rt_mu.
static int port_test_graph_locked(wl_fsr4_qnn *q, const char *cache, const char *name,
                                  const uint64_t in[2], const uint64_t out[2],
                                  const WlWpkHeader *hdr) {
    qnn_graph *g = &q->graph;
    for (int attempt = 0; ; ++attempt) {
        int handles = 0;
        for (int i = 0; i < 2; ++i)
            handles += (g->in_mh[i] != NULL) + (g->out_mh[i] != NULL);
        int completed;
        double start = mono_ms();
        Qnn_ErrorHandle_t rc = port_qnn_probe(g_rt.Q, g->graph, g->in_t, g->out_t, &completed);
        fprintf(stderr, "PORT_QNN probe=%s handles=%d slots=%d rc=0x%llx ms=%.2f\n",
                name ? name : "lite", handles, completed, (unsigned long long)rc, mono_ms() - start);
        if (rc == QNN_SUCCESS_CODE) return 1;
        if (!handles || attempt) {
            set_qnn_err("qnn_probe%d_0x%llx", completed, (unsigned long long)rc);
            return 0;
        }
        // Some devices accept a dma-buf registration but fail to execute
        // with that fd/offset. Retry once with all four tensors as client
        // buffers. The original allocation still owns its fd. Without
        // handles wl_fsr4_qnn_ahb() will select the staged Vulkan path.
        graph_unload_locked(g);
        qnn_ahb raw = q->buf;
        raw.dmabuf_fd = -1;
        if (!graph_load_locked(g, q->dir, cache, &raw, 2, in, out, hdr)) {
            set_qnn_err("qnn_reload_raw");
            return 0;
        }
    }
}
