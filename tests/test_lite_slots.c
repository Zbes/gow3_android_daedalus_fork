// SPDX-License-Identifier: GPL-3.0-or-later
// Exercise the exact pinned slot and layout helpers without a game, GPU or NPU.
#include <assert.h>
#include <stdio.h>
#include "fsr4_slot.h"
#include "fsr4_size.h"

int main(void) {
    assert(f4_small_target(960,540,1280,720));
    assert(!f4_small_target(1280,720,1920,1080));
    assert(f4_render_size(1280,720) && f4_render_size(1600,900));
    assert(!f4_render_size(2560,1440));
    assert(f4_layout(1).h == 720 && f4_layout(0).h == 1080);
    assert(f4_can_overlap(1,1,1,0));
    assert(!f4_can_overlap(1,1,1,1));
    assert(!f4_can_overlap(1,0,1,0));

    F4Slot prev = {.seq = 8}, reuse = {.seq = 7};
    int late = 0;
    assert(f4_collect(prev,8,&late) == F4_BUSY && late);
    f4_finish(&prev,6,1,1000);
    assert(!prev.done);
    f4_finish(&prev,8,1,1250);
    assert(f4_collect(prev,8,&late) == F4_DISCARD && !late);
    assert(f4_overlap(prev,8,reuse,1) == F4_BUSY);
    f4_finish(&reuse,7,1,1100);
    assert(f4_overlap(prev,8,reuse,1) == F4_USE);
    assert(f4_overlap(prev,9,reuse,1) == F4_ERROR);
    F4Slot failed = {.seq = 9, .done = 1, .ok = 0};
    assert(f4_collect(failed,9,&late) == F4_ERROR);
    F4Slot ok = {.seq = 9, .done = 1, .ok = 1, .us = 2000};
    assert(f4_collect(ok,9,&late) == F4_USE);

    F4Pairs pairs = {0};
    for (int i = 0; i < F4_PAIRS; ++i) assert(f4_reserve_pair(&pairs,i+1,0) == 2*i);
    assert(f4_reserve_pair(&pairs,F4_PAIRS+1,0) < 0);
    assert(f4_reserve_pair(&pairs,F4_PAIRS+1,1) == 0);
    puts("PASS: Lite tiers, no stale output, in-flight protection and timeline retirement");
    return 0;
}
