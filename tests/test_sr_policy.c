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
    PortSrWake w = {0};
    assert(!port_sr_hint(&w));
    port_sr_observe(&w, 13000);
    port_sr_observe(&w, 12345);
    assert(!port_sr_hint(&w));
    port_sr_observe(&w, 12500);
    assert(port_sr_hint(&w) == 12000);
    assert(port_sr_sleep_us(12000, 0, 0) == 1000);
    assert(port_sr_sleep_us(12000, 1000, 1) == 3000);
    assert(port_sr_sleep_us(12000, 8400, 2) == 2100);
    assert(port_sr_sleep_us(12000, 8900, 5) == 1600);
    assert(port_sr_sleep_us(12000, 12400, 0) == 175);
    assert(port_sr_sleep_us(12000, 16600, 20) == 250);
    unsigned polls = 0, age = 0;
    while (age < 12500) {
        unsigned nap = port_sr_sleep_us(port_sr_hint(&w), age, polls++);
        assert(nap >= 175 && nap <= 3000);
        age += nap;
    }
    assert(age < 12675 && polls < 20);
    assert(port_sr_sleep_us(10999,1000,1)==1500);
    assert(port_sr_sleep_us(11000,1000,1)==3000);
    assert(port_sr_sleep_us(12000,10250,5)==250);
    // Match the 0.61 cadence at the end of a steady 12-14ms wait.
    // This models requested delays only, without OS wake-up jitter.
    for (unsigned ready=11000; ready<=14900; ready+=10) {
        unsigned old_age=0, new_age=0, old_n=0, new_n=0;
        while (old_age<ready) {
            ++old_n;
            if (!old_age) old_age=1000;
            else if (old_age<8500) old_age += old_age<7500 ? 1500 : 9000-old_age;
            else old_age += old_age>=12000 ? 175 : 250;
        }
        while (new_age<ready) new_age+=port_sr_sleep_us(12000,new_age,new_n++);
        assert(new_age==old_age && old_n==new_n+9);
        if (ready==13180)
            printf("PASS: modeled 13.18ms input, %u -> %u checks incl. first, detection at %uus\n",
                   old_n+1,new_n+1,new_age);
    }
    port_sr_observe(&w, 2400);
    assert(port_sr_hint(&w) == 2400 && port_sr_sleep_us(port_sr_hint(&w), 1000, 1) == 250);
    port_sr_observe(&w, 100000);
    assert(!port_sr_hint(&w));
    assert(!port_sr_slow(1, 0, 5000));
    assert(!port_sr_slow(100, 99, 4200));
    assert(!port_sr_slow(100, 500, 499));
    assert(!port_sr_slow(100, 11101, 15500));
    assert(!port_sr_slow(100, 11100, 14099));
    assert(port_sr_slow(100, 11100, 14100));
    assert(port_sr_slow(UINT64_C(4294967296), UINT64_C(4294967896), UINT64_C(4294970896)));
    PortSrPressure p = {0};
    for (unsigned i = 0; i < 500; i++) assert(!port_sr_mid(&p, 100+i, 0));
    assert(!port_sr_mid(&p, 1000, 1));
    assert(!port_sr_mid(&p, 151001, 1));
    assert(port_sr_mid(&p, 160000, 1));
    assert(p.mid_until == 660000 && p.retry_after == 10160000);
    for (unsigned i = 0; i < 300; i++) assert(!port_sr_mid(&p, 160001+i*16000u, 1));
    assert(p.windows == 1);
    port_sr_clear_pressure(&p);
    assert(!p.mid_until && p.retry_after == 10160000);
    assert(!port_sr_mid(&p, 10160000, 1));
    port_sr_clear_pressure(&p);
    assert(!port_sr_mid(&p, 10170000, 1));
    assert(port_sr_mid(&p, 10180000, 1));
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
