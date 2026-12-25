#define __ANDROID__ 1
#define _GNU_SOURCE
#include <assert.h>
#include <unistd.h>
#include "../src/runtime_pad.c"

static int capture;
static uint32_t published;
int gow3gpu_overlay_captures_input(void) { return capture; }
void gow3gpu_pad_publish(uint32_t buttons) { published=buttons; }
uintptr_t runtime_lookup(const RuntimeExport *table, size_t count, const char *name) {
    (void)table; (void)count; (void)name;
    return 0;
}

static void inject(const char *path, const char *tokens) {
    FILE *f=fopen(path,"w");
    assert(f);
    fputs(tokens,f);
    fclose(f);
    usleep(25000);
}

static void test_rumble(void) {
    const uint8_t left[]={184,0}, right[]={0,210}, both[]={12,90}, off[]={0,0};
    uint8_t actual[8];
    assert(pad_vibration(-1,both)==ERR_INVALID_HANDLE);
    assert(pad_vibration(PAD_HANDLE,NULL)==ERR_INVALID_ARG);
    unsetenv("GOW3_PAD_RUMBLE_SOCKET");
    assert(pad_vibration(PAD_HANDLE,both)==0);
    char directory[]="/tmp/gow3-rumble-XXXXXX";
    assert(mkdtemp(directory));
    struct sockaddr_un addr={.sun_family=AF_UNIX};
    snprintf(addr.sun_path,sizeof addr.sun_path,"%s/pad.sock",directory);
    setenv("GOW3_PAD_RUMBLE_SOCKET",addr.sun_path,1);
    assert(pad_vibration(PAD_HANDLE,both)==0); // listener not running
    for (int round=0;round<2;round++) {
        int receiver=socket(AF_UNIX,SOCK_DGRAM|SOCK_NONBLOCK,0);
        assert(receiver>=0 && bind(receiver,(struct sockaddr *)&addr,sizeof addr)==0);
#define EXPECT_MOTORS(value) do { \
    assert(pad_vibration(PAD_HANDLE,value)==0); \
    assert(recv(receiver,actual,sizeof actual,0)==2 && !memcmp(actual,value,2)); \
} while (0)
        EXPECT_MOTORS(both);
        assert(pad_vibration(PAD_HANDLE,both)==0 && recv(receiver,actual,sizeof actual,0)<0);
        usleep(110000);
        EXPECT_MOTORS(both);
        EXPECT_MOTORS(left);
        EXPECT_MOTORS(right);
        EXPECT_MOTORS(off);
        assert(pad_vibration(PAD_HANDLE,off)==0 && recv(receiver,actual,sizeof actual,0)<0);
        EXPECT_MOTORS(left);
        assert(pad_close(PAD_HANDLE)==0);
        assert(recv(receiver,actual,sizeof actual,0)==2 && !memcmp(actual,off,2));
        assert(pad_open(1,0,0,NULL)==PAD_HANDLE);
        close(receiver);
        assert(unlink(addr.sun_path)==0);
#undef EXPECT_MOTORS
    }
    assert(rmdir(directory)==0);
    unsetenv("GOW3_PAD_RUMBLE_SOCKET");
    puts("PASS: nonblocking Android feedback, dedup, refresh, stop, disconnect and rebind");
}

static void test_java_page(const char *path) {
    setenv("GOW3_PAD_PAGE",path,1);
    assert(pad_init()==0 && pad_open(1,0,0,NULL)==PAD_HANDLE);
    PadData d;
    assert(pad_read_state(PAD_HANDLE,&d)==0);
    assert(pad_page && pad_page[1]==PAD_PAGE_MAGIC);
    assert(d.buttons==(BTN_L2|BTN_R2|BTN_SQUARE|BTN_TOUCHPAD));
    assert(d.touch_count==1 && d.touches[0].x==1440 && d.touches[0].y==471);
    assert(d.left_x==254 && d.left_y==4 && d.right_x==8 && d.right_y==16);
    assert(d.l2==45 && d.r2==250);
    // Change slots without a 20ms sleep. Transitions must reach the very next sample.
    for(int i=0;i<10000;i++) {
        uint32_t seq=pad_page[2]+1;
        uint32_t *slot=pad_page+4+4*(seq&1);
        slot[0]=(i&1)?BTN_CROSS:BTN_TOUCHPAD;
        slot[1]=0x80808080u; slot[2]=(30u<<8)|31;
        __atomic_store_n(pad_page+2,seq,__ATOMIC_RELEASE);
        assert(pad_read_state(PAD_HANDLE,&d)==0);
        assert(d.l2==31 && d.r2==30);
        assert(d.buttons==(BTN_L2|((i&1)?BTN_CROSS:BTN_TOUCHPAD)));
        if(!(i&1)) assert(d.touches[0].x==480);
    }
    capture=1;
    assert(pad_read_state(PAD_HANDLE,&d)==0 && !d.buttons && published==BTN_CROSS);
    capture=0;
    assert(pad_read_state(PAD_HANDLE,&d)==0 && !d.buttons);
    assert(munmap(pad_page,64)==0);
    puts("PASS: Java to native shared input, 10000 transitions, triggers, both touch sides and capture");
}

int main(int argc,char **argv) {
    if (argc==2) { test_java_page(argv[1]); return 0; }

    char path[]="/tmp/gow3-pad-test-XXXXXX";
    int fd=mkstemp(path);
    assert(fd>=0);
    close(fd);
    setenv("GOW3_PAD_FILE",path,1);
/* No SDL in the Bionic input path. */
    assert(pad_init()==0 && pad_open(1,0,0,NULL)==1);
    test_rumble();
    PadData data;
    inject(path,"cross l3 touchpad_left");
    assert(pad_read_state(1,&data)==0);
    assert((data.buttons & (BTN_CROSS|BTN_L3|BTN_TOUCHPAD))==(BTN_CROSS|BTN_L3|BTN_TOUCHPAD));
    assert(data.touch_count==1 && data.touches[0].x==480 && data.touches[0].y==471);
    inject(path,"touchpad_right");
    assert(pad_read_state(1,&data)==0 && data.touch_count==1 && data.touches[0].x==1440);
    assert((data.buttons & BTN_TOUCHPAD));
    /* 裸 touchpad 仍默认左侧点击(x=480),与 touchpad_left 一致。 */
    inject(path,"touchpad");
    assert(pad_read_state(1,&data)==0 && data.touch_count==1 && data.touches[0].x==480);
    assert((data.buttons & BTN_TOUCHPAD));
    inject(path,"");
    assert(pad_read_state(1,&data)==0 && data.buttons==0 && data.touch_count==0);

    /* The pad file carries the triggers as numbers: PadBridge omits the l2/r2 tokens whenever the
     * value is above 0, so a file with only l2=/r2= still has to move the analogue axes. */
    inject(path,"l2=128 r2=200");
    assert(pad_read_state(1,&data)==0 && data.l2==128 && data.r2==200);
    inject(path,"l2=999 r2=-5");
    assert(pad_read_state(1,&data)==0 && data.l2==255 && data.r2==0);
    /* 数值扳机越过 30 阈值时与物理手柄一致:模拟量与数字按键位同时有效。 */
    inject(path,"l2=255 r2=255");
    assert(pad_read_state(1,&data)==0 && data.l2==255 && data.r2==255);
    assert((data.buttons & (BTN_L2|BTN_R2))==(BTN_L2|BTN_R2));
    /* 阈值边界:30 不置位、31 置位,保护与 sample_host() 一致的 >30 判定。 */
    inject(path,"l2=30 r2=30");
    assert(pad_read_state(1,&data)==0 && data.l2==30 && data.r2==30);
    assert((data.buttons & (BTN_L2|BTN_R2))==0);
    inject(path,"l2=31 r2=31");
    assert(pad_read_state(1,&data)==0 && data.l2==31 && data.r2==31);
    assert((data.buttons & (BTN_L2|BTN_R2))==(BTN_L2|BTN_R2));
    /* 释放:注入源自身值归零(空文件或 l2=0),注入贡献的模拟量与按键位都被清除。 */
    inject(path,"l2=255");
    assert(pad_read_state(1,&data)==0 && data.l2==255 && (data.buttons & BTN_L2));
    inject(path,"l2=0");
    assert(pad_read_state(1,&data)==0 && data.l2==0 && !(data.buttons & BTN_L2));
    inject(path,"");
    assert(pad_read_state(1,&data)==0 && data.l2==0 && data.r2==0);
    assert((data.buttons & (BTN_L2|BTN_R2))==0);
    /* 二进制 token 仍置位按键位并拉满模拟量(既有路径不回归)。 */
    inject(path,"cross l2 r2");
    assert(pad_read_state(1,&data)==0 && data.l2==255 && data.r2==255);
    assert((data.buttons & BTN_CROSS) && (data.buttons & (BTN_L2|BTN_R2))==(BTN_L2|BTN_R2));
    inject(path,"l2 r2");
    assert(pad_read_state(1,&data)==0 && data.l2==255 && data.r2==255);
    assert((data.buttons & (BTN_L2|BTN_R2))==(BTN_L2|BTN_R2));
    /* overlay 发布只基于 token 按键位:数值注入不进发布,二进制 token 进发布。 */
    inject(path,"l2=255");
    assert(pad_read_state(1,&data)==0 && (published & (BTN_L2|BTN_R2))==0);
    inject(path,"l2");
    assert(pad_read_state(1,&data)==0 && (published & BTN_L2));
    inject(path,"");
    assert(pad_read_state(1,&data)==0 && published==0);

    /* While the overlay holds the input the game stays neutral, but the file is still read and
     * published: on Android that file is the only thing the save list can hear. */
    capture=1;
    inject(path,"cross circle");
    assert(pad_read_state(1,&data)==0);
    assert(data.buttons==0 && data.left_x==128 && data.left_y==128);
    assert(published==(BTN_CROSS|BTN_CIRCLE));
    inject(path,"");
    assert(pad_read_state(1,&data)==0 && published==0);

    /* Cross accepted the dialog and is still held: the game must not see it until it is released. */
    inject(path,"cross");
    assert(pad_read_state(1,&data)==0 && data.buttons==0);
    capture=0;
    assert(pad_read_state(1,&data)==0 && data.buttons==0);
    inject(path,"");
    assert(pad_read_state(1,&data)==0 && data.buttons==0);
    inject(path,"cross");
    assert(pad_read_state(1,&data)==0 && (data.buttons & BTN_CROSS));

    unlink(path);
    puts("PASS: Bionic PadBridge ABI, triggers, touchpad and overlay capture");
    return 0;
}
