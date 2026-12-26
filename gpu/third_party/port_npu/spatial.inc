
// SPDX-License-Identifier: GPL-3.0-or-later
// Appended to the pinned Lite translation unit for access to its private
// Vulkan/HTP transport. No Lite shaders, constants or tensors are used.
// Called on the preparation thread. Compilation and buffer import must finish
// before publishing the context to the presenter.
WlFsr412Lite *port_sr_create(const WlVkDispatch *vk, const char *dir) {
    WlFsr412Lite *c = calloc(1, sizeof(*c));
    if (!c) return NULL;
    c->vk = *vk;
    snprintf(c->power_mode, sizeof(c->power_mode), "balanced");
    pthread_mutex_init(&c->npu_mu, NULL);
    pthread_cond_init(&c->npu_cv, NULL);
    pthread_cond_init(&c->npu_done_cv, NULL);
    // Each worker copy covers the larger of the two planes. Keep offsets
    // page-aligned, including the second job in the AHardwareBuffer.
    c->layout.plane = 640u * 360u * 36u;
    c->layout.output = f4_div_up(c->layout.plane, 4096u) * 4096u;
    c->layout.stride = 2u * c->layout.output;
    const uint64_t in[2] = {0, c->layout.stride};
    const uint64_t out[2] = {c->layout.output, c->layout.stride + c->layout.output};
    c->npu_qnn = wl_fsr4_qnn_init_wpack_layout(dir, "@port_spatial",
        "port_sr_720_1080_v1.bin", "port_sr_720_v1", c->power_mode,
        2u * c->layout.stride, in, out);
    if (!c->npu_qnn || !l4_bind_npu_vk(c)) {
        const char *why = c->npu_qnn ? "buffer_import" : wl_fsr4_qnn_last_error();
        snprintf(c->fail_reason, sizeof c->fail_reason, "%s", why && *why ? why : "sr_init");
        fprintf(stderr, "PORT_SR failed %s\n", c->fail_reason);
        return c;
    }
    fprintf(stderr, "PORT_SR ready input=1280x720 output=1920x1080 memory=%s\n",
            c->npu_ahb_staging ? "staged" : "shared");
    c->gpu_ready = 1;
    return c;
}

// Only return the *immediately* preceding job. If a slot is still owned
// by HTP, never spin or overwrite it. Drop stale work after a discontinuity.
int port_sr_begin(WlFsr412Lite *c, VkCommandBuffer cb, int reset,
                  VkBuffer *write_slot, VkBuffer *read_slot, uint32_t *htp_us) {
    const uint32_t seq = c->npu_frame_idx;
    const int cur = (int)(seq & 1u), prev = cur ^ 1;
    *write_slot = *read_slot = VK_NULL_HANDLE;
    *htp_us = 0;
    if (reset) wl_fsr412_lite_reset(c);
    if (c->npu_slot_submitted[prev]) {
        pthread_mutex_lock(&c->npu_mu);
        F4Slot previous = c->results[prev], reuse = c->results[cur];
        pthread_mutex_unlock(&c->npu_mu);
        F4Result state = f4_overlap(previous, seq, reuse, c->npu_slot_submitted[cur]);
        int paired = c->npu_slot_meta_valid[prev];
        c->npu_slot_meta_valid[prev] = 0;
        if (state == F4_ERROR) return -1;
        if (state == F4_BUSY) return 0;
        if (state == F4_USE && paired) {
            l4_ownership(c, cb, prev, 0);
            *read_slot = c->npu_scratch_buf[prev];
            *htp_us = previous.us;
        }
    }
    l4_ownership(c, cb, cur, 0);
    *write_slot = c->npu_scratch_buf[cur];
    return 1;
}

void port_sr_submit(WlFsr412Lite *c, VkCommandBuffer cb) {
    int cur = (int)(c->npu_frame_idx & 1u);
    uint32_t seq = ++c->npu_frame_idx;
    const WlVkDispatch *vk = &c->vk;
    if (c->released[cur]) {
        l4_ownership(c, cb, cur, 1);
        vk->CmdSetEvent(cb, c->released[cur], VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
    } else {
        l4_mem_bar(vk, cb, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                   VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
        vk->CmdFillBuffer(cb, c->npu_retire_buf.buf, (VkDeviceSize)cur * 4u, 4u, seq);
        l4_mem_bar(vk, cb, VK_PIPELINE_STAGE_TRANSFER_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                   VK_PIPELINE_STAGE_HOST_BIT, VK_ACCESS_TRANSFER_WRITE_BIT | VK_ACCESS_SHADER_WRITE_BIT,
                   VK_ACCESS_HOST_READ_BIT);
    }
    c->npu_slot_meta_valid[cur] = 1;
    c->npu_slot_submitted[cur] = 1;
    pthread_mutex_lock(&c->npu_mu);
    c->results[cur] = (F4Slot){.seq = seq};
    uint32_t qi = c->npu_q_tail++ & 3u;
    c->npu_q_slot[qi] = cur;
    c->npu_q_seq[qi] = seq;
    pthread_cond_signal(&c->npu_cv);
    pthread_mutex_unlock(&c->npu_mu);
}
