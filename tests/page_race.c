#define main existing_checks
#include "test_pad_bionic.c"
#undef main

static int verify_snapshot(void) {
    assert(read_android_page()==1);
    int x=injected.stick[0];
    if (x<0) return -1; // both first attempts can legitimately lose a race
    assert(injected.stick[1]==(255-x));
    assert(injected.stick[2]==(x^85));
    assert(injected.stick[3]==(x^170));
    assert(injected.trigger[0]==(x^73));
    assert(injected.trigger[1]==(x^129));
    assert(injected.buttons==((x&1)?BTN_CROSS:BTN_CIRCLE));
    return x;
}
int main(int argc,char** argv) {
    assert(argc==2);
    assert(setenv("GOW3_PAD_PAGE",argv[1],1)==0);
    int count=0,changes=0,prev=-1;
    uint64_t start=now_us();
    do {
        int x=verify_snapshot();
        if (x>=0 && x!=prev) { prev=x; ++changes; }
        ++count;
        if ((count&0x3fff)==0) {
            if (__atomic_load_n(pad_page+2,__ATOMIC_ACQUIRE)>=3000002u) break;
            assert(now_us()-start<18000000);
            sched_yield();
        }
    } while(1);
    assert(verify_snapshot()==(3000000 & 255));
    assert(changes>30);
    // No writer running. Repeat reads of the last slot, then check file size.
    for(int i=0;i<250000;i++) assert(verify_snapshot()==(3000000 & 255));
    struct stat st;
    assert(stat(argv[1],&st)==0 && st.st_size==64);
    printf("PASS: %d reads during 3000000 Java updates, %d changes observed, 250000 stable reads, file %ld bytes\n",count,changes,(long)st.st_size);
}
