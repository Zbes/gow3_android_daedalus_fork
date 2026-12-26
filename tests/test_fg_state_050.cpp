// SPDX-License-Identifier: GPL-2.0-or-later
#include <cassert>
#include <cstdlib>
#include <fstream>
#include <string>
#include "gow3_lsfg_state.h"
int main(int argc,char** argv) {
    assert(argc==2);
    using namespace Gow3LsfgState;
    const char* path=argv[1];
    setenv("GOW3_LSFG_STATE_FILE",path,1);
    std::ofstream(path)<<"multiplier=2\nflow=0.5\nperformance=0\nfp16=0\n";
    auto old=Initial();
    assert(old.On() && !old.zero_fg && old.zero_pacer && !old.fp16 && !old.performance);
    for (unsigned m : {2,3,4}) {
        std::ofstream(path)<<"multiplier="<<m<<"\nzero_fg=1\nzero_pacer=0\n";
        auto next=Initial();
        assert(next.On() && next.zero_fg && !next.zero_pacer && next.multiplier==m);
        assert(!(next==old));
        auto copy=next;
        copy.zero_pacer=true;
        assert(!(next==copy));
        std::ofstream(path)<<"multiplier=2\nzero_fg=bogus\n";
        assert(!Read(path,next) && next.multiplier==m && next.zero_fg);
        std::ofstream(path)<<"multiplier=0\nzero_fg=0\nzero_pacer=1\n";
        assert(Read(path,next) && !next.On() && !next.zero_fg && next.zero_pacer);
    }
    puts("PASS: legacy LSFG, ZeroFG x2/x3/x4, pacer toggle, invalid state and live disable");
}
