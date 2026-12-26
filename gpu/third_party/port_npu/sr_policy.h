// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <stdint.h>
#include "fsr4_slot.h"

// Spatial-only scheduling. Times are monotonic microseconds, never frame IDs.
typedef struct {
    uint64_t previous_late, mid_until, retry_after;
    unsigned windows;
} PortSrPressure;

static inline void port_sr_clear_pressure(PortSrPressure *p) {
    p->previous_late = p->mid_until = 0; // never bypass the power budget via a reset
}

static inline int port_sr_mid(PortSrPressure *p, uint64_t now, int in_qnn) {
    if (!in_qnn || now < p->retry_after) return 0;
    if (p->previous_late && now >= p->previous_late && now - p->previous_late <= 150000) {
        p->previous_late = 0;
        p->mid_until = now + 750000;
        p->retry_after = now + 5000000;
        ++p->windows;
        return 1;
    }
    p->previous_late = now;
    return 0;
}

// Owned by the spatial worker. Power requests are best effort. Do not retry
// an unsupported boost on every frame, but retry a failed return to the
// baseline at most once per second while there is work to process.
typedef struct {
    int mid;
    uint64_t restore_at;
} PortSrVote;

static inline int port_sr_vote_due(PortSrVote v, uint64_t now, int mid) {
    return v.mid != mid || (v.restore_at && now >= v.restore_at);
}

static inline PortSrVote port_sr_voted(PortSrVote v, uint64_t now, int mid, int error) {
    const int restore = error && !mid && (v.mid || v.restore_at);
    return (PortSrVote){mid, restore ? now + 1000000 : 0};
}

typedef enum {
    SR_PRIME, SR_IMMEDIATE, SR_RECHECK, SR_RECOVERED, SR_GPU_PENDING,
    SR_HTP_PENDING, SR_BUSY, SR_ERROR
} PortSrStatus;

// Clear pairing on any skipped publish, including a busy reusable slot.
// Otherwise that exact slot could be displayed again after a skipped frame.
static inline PortSrStatus port_sr_probe(F4Slot prev, uint32_t seq, F4Slot reuse,
                                        int submitted, int paired) {
    F4Result r = f4_overlap(prev, seq, reuse, submitted);
    if (r == F4_ERROR) return SR_ERROR;
    if (r == F4_BUSY) return SR_BUSY;
    if (!paired) return SR_PRIME;
    return r == F4_USE ? SR_IMMEDIATE : SR_RECHECK;
}

static inline PortSrStatus port_sr_final(F4Slot result, uint32_t seq, int started) {
    if (result.seq != seq || (result.done && !result.ok)) return SR_ERROR;
    if (f4_valid(result, seq)) return SR_RECOVERED;
    return started ? SR_HTP_PENDING : SR_GPU_PENDING;
}

// pressure, stats and probe are owned by the draw thread. Job data and
// worker counters are shared exclusively under npu_mu, except started[].
typedef struct {
    int enabled, started[2];
    uint64_t published[2], requested_until;
    uint64_t gpu_wait_us, htp_us, polls, jobs, boosts, power_errors;
    PortSrPressure pressure;
    PortSrStatus probe;
    uint64_t report_at;
    unsigned prime, reset, immediate, recovered, gpu_late, htp_late, busy;
} PortSrTiming;
