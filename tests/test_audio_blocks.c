#define __ANDROID__ 1
#define _GNU_SOURCE
#include <assert.h>
#include "../src/runtime_audio_bionic.c"

uintptr_t runtime_lookup(const RuntimeExport *table, size_t count, const char *name) {
    (void)table; (void)count; (void)name;
    return 0;
}

static void test(size_t fb) {
    unsigned char ring[1024], expected[1024], tmp[1024], data[1024];
    Port p={.ring=ring,.ring_cap=fb*31,.ring_lock=PTHREAD_MUTEX_INITIALIZER};
    size_t len=0;
    for (int t=0;t<5000;++t) {
        size_t n=rand()%(fb*17+1);
        for (size_t i=0;i<n;i++) data[i]=(unsigned char)rand();
        sink_put(&p,data,(int)n);
        if (len+n<=p.ring_cap) { memcpy(expected+len,data,n); len+=n; }
        size_t limit=rand()%(fb*23+1);
        size_t count=len<limit ? len : limit;
        count-=count%fb;
        assert(ring_take(&p,tmp,limit,fb)==count);
        assert(!memcmp(expected,tmp,count));
        len-=count;
        memmove(expected,expected+count,len);
        assert(p.ring_len==len && p.ring_head<p.ring_cap);
    }
    pthread_mutex_destroy(&p.ring_lock);
}

static volatile unsigned checksum;
static __attribute__((noinline)) double bench(size_t capacity, int batch) {
    unsigned char data[4096], dest[4096];
    memset(data,13,sizeof(data));
    Port p={.ring=calloc(capacity,1),.ring_cap=capacity,.ring_lock=PTHREAD_MUTEX_INITIALIZER};
    assert(p.ring);
    uint64_t begin=now_ns();
    for (int t=0;t<6000;t++) {
        data[t%4096]=(unsigned char)t;
        if (batch) {
            sink_put(&p,data,4096);
            assert(ring_take(&p,dest,4096,8)==4096);
        } else {
            pthread_mutex_lock(&p.ring_lock);
            size_t tail=(p.ring_head+p.ring_len)%p.ring_cap;
            for(size_t i=0;i<4096;i++) p.ring[(tail+i)%p.ring_cap]=data[i];
            p.ring_len+=4096;
            pthread_mutex_unlock(&p.ring_lock);
            pthread_mutex_lock(&p.ring_lock);
            for(size_t f=0;f<512;f++) {
                for (size_t i=0;i<8;i++) dest[f*8+i]=p.ring[(p.ring_head+i)%p.ring_cap];
                p.ring_head=(p.ring_head+8)%p.ring_cap;
                p.ring_len-=8;
            }
            pthread_mutex_unlock(&p.ring_lock);
        }
        checksum+=dest[t%4096];
    }
    double result=(now_ns()-begin)*1e-6;
    pthread_mutex_destroy(&p.ring_lock);
    free(p.ring);
    return result;
}
int main(int argc, char **argv) {
    (void)argv;
    for (size_t fb=2;fb<=32;fb*=2) test(fb);
    puts("PASS: 25000 PCM queue checks including wrap, overflow, partial frames and empty buffers");
    if(argc==1) {
        const double prev=bench(32768,0);
        unsigned before=checksum; checksum=0;
        const double cur=bench(32768,1);
        assert(checksum==before);
        printf("PCM transfer benchmark, 6000 stereo blocks, host only: %.2f -> %.2f ms\n",prev,cur);
    }
    return 0;
}
