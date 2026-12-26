// SPDX-License-Identifier: GPL-3.0-or-later
// Test translation unit only. Use the real staged dispatcher and real Vulkan
// buffers. No DSP thread or QNN runtime. Mark completions after queue idle.
#include "fsr412_lite.c"
#include <assert.h>

static L4Buf slots[2];

void test_attach_slots(WlFsr412Lite *c) {
    assert(!c->npu_init_started && !c->npu_thr_started && !c->npu_vk_bound);
    const VkBufferUsageFlags usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT |
                                     VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
    for (int i=0; i<2; ++i) {
        assert(l4_make_buf(&c->vk, &slots[i], c->layout.stride, usage, 0));
        c->npu_scratch_buf[i] = slots[i].buf;
    }
    assert(l4_make_buf(&c->vk, &c->npu_retire_buf, 64, usage, 1));
    c->npu_init_state = 2;
    c->npu_vk_bound = c->npu_ahb_staging = 1;
}
void test_complete_slot(WlFsr412Lite *c, unsigned seq) {
    int slot = (seq-1u)&1u;
    assert(c->npu_frame_idx == seq && !c->results[slot].done);
    assert(((uint32_t *)c->npu_retire_buf.mapped)[slot] == seq);
    f4_finish(&c->results[slot], seq, 1, 5600);
    ++c->npu_q_head;
}
void test_detach_slots(WlFsr412Lite *c) {
    assert(c->submitted == 3 && c->consumed == 1 && c->missed == 1 && c->skipped == 1);
    for (int i=0; i<2; ++i) {
        c->npu_scratch_buf[i] = VK_NULL_HANDLE;
        l4_free_buf(&c->vk, &slots[i]);
    }
}
