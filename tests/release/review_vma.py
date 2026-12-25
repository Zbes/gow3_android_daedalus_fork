#!/usr/bin/env python3
"""Host-only differential review of split_at and fixed replacement in the Android source.
No guest files or device access. Source excerpts are compiled in a temporary directory.
"""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

source = Path("src/runtime_memory.c").read_text()

def excerpt(start, stop):
    pos = source.index(start)
    return source[pos:source.index(stop, pos)]

test = """
#include <assert.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
""" + excerpt("enum { KIND_RESERVED", "} Vma;") + """} Vma;
static Vma *vmas;
static size_t vma_count, vma_capacity;
static uint64_t flexible_bytes, freed;
static void flex_free(uint64_t phys, uint64_t size) {
    assert(size == 0x4000);
    freed = phys;
}
""" + excerpt("static size_t vma_index(", "static int covered(") + excerpt("static void drop_range(", "/* Places a host mapping") + """
#define MAP_FIXED_FLAG 16
#define MAP_NO_OVERWRITE 128
#define PAGE 0x4000
#define INVALID -1
#define NO_MEMORY -2
enum { HOOK_MAP, HOOK_UNMAP, HOOK_INVALIDATE };
static int events[8], count;
static void queue_hook(int kind, uintptr_t address, uint64_t size) {
    assert(count < 8 && address == 0x10000 && size == PAGE);
    events[count++] = kind;
}
static int host_map(uintptr_t a, uint64_t n, int prot, int reserve, uint64_t phys) {
    return 0;
}
static int host_prot(int p) { return p; }
static uintptr_t find_free(uintptr_t a, uint64_t n, uint64_t align) { abort(); }
""" + excerpt("static int overlaps(", "/* First-fit search") + excerpt("static int32_t place(", "static int block_type(") + """
int main(void) {
    const uintptr_t va=0x10000, base=0x80000;
    for (int k=KIND_RESERVED;k<=KIND_FLEXIBLE;k++) {
        vma_count=0;
        assert(!vma_insert(0,(Vma){va,va+3*PAGE,k,0,0,base}));
        flexible_bytes=3*PAGE;
        drop_range(va+PAGE,va+2*PAGE);
        assert(vma_count==2 && vmas[0].phys==base && vmas[1].start==va+2*PAGE);
        if (k==KIND_DIRECT) assert(vmas[1].phys==base+2*PAGE);
        if (k==KIND_RESERVED) assert(vmas[1].phys==base);
        if (k==KIND_FLEXIBLE) {
            assert(flexible_bytes==2*PAGE);
            printf("flexible released offset=%llu right offset=%llu\\n",
                (unsigned long long)(freed-base),(unsigned long long)(vmas[1].phys-base));
            assert(freed==base+(REVIEW_FIXED ? PAGE:0));
            assert(vmas[1].phys==base+(REVIEW_FIXED ? 2*PAGE:0));
        }
    }
    vma_count=0;
    assert(!vma_insert(0,(Vma){va,va+PAGE,KIND_DIRECT,0,0,base}));
    void *out=(void *)va;
    assert(place(&out,PAGE,0,MAP_FIXED_FLAG|MAP_NO_OVERWRITE,PAGE,KIND_DIRECT,0,base+PAGE)==NO_MEMORY);
    assert(count==0 && vmas[0].phys==base);
    assert(!place(&out,PAGE,0,MAP_FIXED_FLAG,PAGE,KIND_DIRECT,0,base+PAGE));
    assert(vma_count==1 && vmas[0].phys==base+PAGE);
    assert(count==1 && events[0]==HOOK_MAP);
    puts("Observed place(): replacement queues MAP only. No previous GPU range retirement here.");
    free(vmas);
}
"""

old = 'right.kind==KIND_DIRECT'
assert test.count(old)==1
with TemporaryDirectory() as t:
    for fixed in (0,1):
        file = Path(t)/'review.c'
        file.write_text(test.replace(old,'right.kind!=KIND_RESERVED') if fixed else test)
        exe = Path(t)/'review'
        subprocess.run(['cc','-std=c11','-O1','-DREVIEW_FIXED='+str(fixed),str(file),'-o',str(exe)],check=True)
        subprocess.run([str(exe)],check=True)
print("PASS: reproduced baseline flexible offset loss and tested upstream correction in isolation")
