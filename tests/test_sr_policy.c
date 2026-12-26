// SPDX-License-Identifier: GPL-3.0-or-later
#include <assert.h>
#include <stdio.h>
#include "sr_policy.h"

int main(void) {
    F4Slot good = {42, 1800, 1, 1}, waiting = {42, 0, 0, 0}, old = {41, 1900, 1, 1};
    assert(port_sr_probe(good, 42, old, 1, 1) == SR_IMMEDIATE);
    assert(port_sr_probe(good, 42, old, 1, 0) == SR_PRIME);
    assert(port_sr_probe(waiting, 42, old, 1, 0) == SR_PRIME);
    assert(port_sr_probe(waiting, 42, old, 1, 1) == SR_RECHECK);
    assert(port_sr_final(waiting, 42, 0) == SR_GPU_PENDING);
    assert(port_sr_final(waiting, 42, 1) == SR_HTP_PENDING);
    f4_finish(&waiting, 42, 1, 1888);
    assert(port_sr_final(waiting, 42, 1) == SR_RECOVERED);
    assert(port_sr_final(old, 42, 1) == SR_ERROR);
    old.done = 0;
    assert(port_sr_probe(good, 42, old, 1, 1) == SR_BUSY);
    old.done = 1; old.ok = 0;
    assert(port_sr_probe(good, 42, old, 1, 1) == SR_ERROR);
    good.ok = 0;
    assert(port_sr_final(good, 42, 0) == SR_ERROR);
    good = (F4Slot){0, 15, 1, 1}; old = (F4Slot){UINT32_MAX, 15, 1, 1};
    assert(port_sr_probe(good, 0, old, 1, 1) == SR_IMMEDIATE);
    assert(port_sr_final(good, 0, 1) == SR_RECOVERED);
    PortSrPressure p = {0};
    for (unsigned i = 0; i < 500; i++) assert(!port_sr_mid(&p, 100+i, 0));
    assert(!port_sr_mid(&p, 1000, 1));
    assert(!port_sr_mid(&p, 151001, 1));
    assert(port_sr_mid(&p, 160000, 1));
    assert(p.mid_until == 910000 && p.retry_after == 5160000);
    for (unsigned i = 0; i < 300; i++) assert(!port_sr_mid(&p, 160001+i*16000u, 1));
    assert(p.windows == 1);
    port_sr_clear_pressure(&p);
    assert(!p.mid_until && p.retry_after == 5160000);
    assert(!port_sr_mid(&p, 5160000, 1));
    port_sr_clear_pressure(&p);
    assert(!port_sr_mid(&p, 5170000, 1));
    assert(port_sr_mid(&p, 5180000, 1));
    PortSrVote vote = {0};
    assert(!port_sr_vote_due(vote, 1, 0));
    assert(port_sr_vote_due(vote, 1, 1));
    vote = port_sr_voted(vote, 1, 1, 1);
    assert(!port_sr_vote_due(vote, 2, 1));
    assert(port_sr_vote_due(vote, 750001, 0));
    vote = port_sr_voted(vote, 750001, 0, 0);
    assert(!vote.restore_at && !vote.mid);
    vote = port_sr_voted(vote, 5000000, 1, 0);
    vote = port_sr_voted(vote, 5750000, 0, 1);
    assert(!port_sr_vote_due(vote, 6749999, 0));
    assert(port_sr_vote_due(vote, 6750000, 0));
    vote = port_sr_voted(vote, 6750000, 0, 1);
    assert(!port_sr_vote_due(vote, 7750000-1, 0));
    assert(port_sr_vote_due(vote, 7750000, 0));
    vote = port_sr_voted(vote, 7750000, 0, 0);
    assert(!port_sr_vote_due(vote, 10000000, 0));
    puts("PASS: spatial NPU deadline, ownership, retry, wrap, reset and bounded power windows");
    return 0;
}
