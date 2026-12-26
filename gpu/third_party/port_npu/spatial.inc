
// SPDX-License-Identifier: GPL-3.0-or-later
// Appended to the pinned Lite translation unit for access to its private
// Vulkan/HTP transport. No Lite shaders, constants or tensors are used.
// Called on the preparation thread. Compilation and buffer import must finish
// before publishing the context to the presenter.
WlFsr412Lite *port_sr_create(const WlVkDispatch *vk, const char *dir) {
    WlFsr412Lite *c = calloc(1, sizeof(*c));
    if (!c) return NULL;
    c->vk = *vk;
    c->sr.enabled = 1;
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

// Reserve the writable slot. Only the draw thread changes the sequence or
// pairing. No HTP wait, stale result or slot overwrite is permitted.
int port_sr_begin(WlFsr412Lite *c, VkCommandBuffer cb, int reset, VkBuffer *write_slot) {
    const uint32_t seq = c->npu_frame_idx;
    const int cur = (int)(seq & 1u), prev = cur ^ 1;
    *write_slot = VK_NULL_HANDLE;
    PortSrTiming *t = &c->sr;
    if (reset) {
        wl_fsr412_lite_reset(c);
        port_sr_clear_pressure(&t->pressure);
        ++t->reset;
    }
    t->probe = SR_PRIME;
    if (c->npu_slot_submitted[prev]) {
        pthread_mutex_lock(&c->npu_mu);
        F4Slot previous = c->results[prev], reuse = c->results[cur];
        pthread_mutex_unlock(&c->npu_mu);
        t->probe = port_sr_probe(previous, seq, reuse, c->npu_slot_submitted[cur],
                                 c->npu_slot_meta_valid[prev]);
        if (t->probe == SR_BUSY || t->probe == SR_ERROR) {
            c->npu_slot_meta_valid[prev] = 0;
            if (t->probe == SR_BUSY) ++t->busy;
            return t->probe == SR_BUSY ? 0 : -1;
        }
    }
    l4_ownership(c, cb, cur, 0);
    *write_slot = c->npu_scratch_buf[cur];
    return 1;
}

// Record the current input release before checking the previous result.
// Return 1 for a fresh pair, 0 for a missed deadline, 2 while priming.
int port_sr_record(WlFsr412Lite *c, VkCommandBuffer cb, VkBuffer *read_slot, uint32_t *htp_us) {
    const uint32_t expected = c->npu_frame_idx, seq = expected + 1u;
    const int cur = (int)(expected & 1u), prev = cur ^ 1;
    *read_slot = VK_NULL_HANDLE;
    *htp_us = 0;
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
    PortSrTiming *t = &c->sr;
    const int paired = c->npu_slot_meta_valid[prev];
    c->npu_slot_meta_valid[prev] = 0;
    c->npu_slot_meta_valid[cur] = 1;
    c->npu_slot_submitted[cur] = 1;
    c->npu_frame_idx = seq;
    if (!paired || t->probe == SR_PRIME) { ++t->prime; return 2; }

    // No worker may write the previous slot again until a later frame.
    pthread_mutex_lock(&c->npu_mu);
    F4Slot result = c->results[prev];
    const uint64_t started = __atomic_load_n(&t->started[prev], __ATOMIC_ACQUIRE);
    pthread_mutex_unlock(&c->npu_mu);
    PortSrStatus status = port_sr_final(result, expected, started != 0);
    if (status == SR_ERROR) return -1;
    if (status == SR_RECOVERED) {
        if (t->probe == SR_RECHECK) ++t->recovered; else ++t->immediate;
        l4_ownership(c, cb, prev, 0);
        // The staged route has host writes, the imported route also has the
        // FOREIGN acquire above. Both the fragment and compute paths can read.
        l4_mem_bar(vk, cb, VK_PIPELINE_STAGE_HOST_BIT,
                   VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                   VK_ACCESS_HOST_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT);
        *read_slot = c->npu_scratch_buf[prev];
        *htp_us = result.us;
        return 1;
    }
    if (status == SR_HTP_PENDING) {
        ++t->htp_late;
        const uint64_t now = l4_us();
        const int slow = port_sr_slow(t->published[prev], started, now);
        if (slow) ++t->slow;
        if (!c->npu_ahb_staging) port_sr_mid(&t->pressure, now, slow);
    } else ++t->gpu_late;
    return 0;
}

// Called once after the GPU submit, including a frame rendered with SGSR1.
// Holding the mutex only covers metadata. No QNN, I/O or GPU calls inside.
void port_sr_kick(WlFsr412Lite *c) {
    uint32_t seq = c->npu_frame_idx;
    int cur = (int)((seq - 1u) & 1u);
    PortSrTiming *t = &c->sr;
    uint64_t now = l4_us();
    if (!t->report_at) t->report_at = now;
    const int report = now - t->report_at >= 5000000;
    uint64_t us=0, wait=0, polls=0, jobs=0, boosts=0, errors=0;
    pthread_mutex_lock(&c->npu_mu);
    c->results[cur] = (F4Slot){.seq = seq};
    __atomic_store_n(&t->started[cur], 0, __ATOMIC_RELEASE);
    t->published[cur] = now;
    t->requested_until = t->pressure.mid_until;
    uint32_t qi = c->npu_q_tail++ & 3u;
    c->npu_q_slot[qi] = cur;
    c->npu_q_seq[qi] = seq;
    if (report) {
        jobs = t->jobs; us = t->htp_us; wait = t->gpu_wait_us; polls = t->polls;
        boosts = t->boosts; errors = t->power_errors;
        t->jobs = t->htp_us = t->gpu_wait_us = t->polls = t->boosts = t->power_errors = 0;
    }
    pthread_cond_signal(&c->npu_cv);
    pthread_mutex_unlock(&c->npu_mu);
    if (report) {
        const double n = jobs ? (double)jobs : 1.0;
        fprintf(stderr, "PORT_SR_TIMING seq=%u immediate=%u recovered=%u prime=%u reset=%u "
                "gpu_pending=%u htp_pending=%u busy=%u jobs=%llu release_us=%.0f htp_us=%.0f "
                "polls=%.1f mid=%llu power_errors=%llu slow=%u\n",
                seq, t->immediate, t->recovered, t->prime, t->reset, t->gpu_late, t->htp_late,
                t->busy, (unsigned long long)jobs, wait/n, us/n, polls/n,
                (unsigned long long)boosts, (unsigned long long)errors, t->slow);
        t->slow = t->prime = t->reset = t->immediate = t->recovered = t->gpu_late = t->htp_late = t->busy = 0;
        t->report_at = now;
    }
}

// Draw thread only. Include completed-but-discarded inference times. The
// worker counters are protected by npu_mu, and logging never holds it.
void port_lite_timing(WlFsr412Lite *c, int force) {
    PortSrTiming *t = &c->sr;
    if (t->enabled) return;
    uint64_t now = l4_us();
    if (!t->report_at) t->report_at = now;
    if (!force && now - t->report_at < 5000000) return;
    t->report_at = now;
    pthread_mutex_lock(&c->npu_mu);
    uint64_t jobs = t->jobs, wait = t->gpu_wait_us, infer = t->htp_us;
    t->jobs = t->gpu_wait_us = t->htp_us = t->polls = 0;
    pthread_mutex_unlock(&c->npu_mu);
    double n = jobs ? (double)jobs : 1.0;
    fprintf(stderr, "PORT_LITE_TIMING submitted=%u consumed=%u missed=%u skipped=%u "
            "jobs=%llu release_us=%.0f htp_us=%.0f gpu_pending=%u htp_pending=%u\n",
            c->submitted, c->consumed, c->missed, c->skipped, (unsigned long long)jobs,
            wait/n, infer/n, t->gpu_late, t->htp_late);
    t->gpu_late = t->htp_late = 0;
}
