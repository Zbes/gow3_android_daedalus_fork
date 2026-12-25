#define _GNU_SOURCE
#include <assert.h>
#include <unistd.h>
#include "android_save_list.h"
static void reply(uint32_t id, int32_t row) {
    FILE *f=fopen(save_ui.answer,"wb"); assert(f);
    uint32_t data[2]={htonl(id),htonl((uint32_t)row)};
    assert(fwrite(data,sizeof(data),1,f)==1);
    assert(fclose(f)==0);
}
static uint32_t read_num(FILE *in) {
    uint32_t word;
    assert(fread(&word,sizeof(word),1,in)==1);
    return ntohl(word);
}
int main(void) {
    char dir[]="/tmp/gow3-picker-XXXXXX", path[256];
    assert(mkdtemp(dir));
    snprintf(path,sizeof(path),"%s/save-list.ui",dir);
    const char *names[33]={"New save","크레토스\n2026-12-25\n저장"}, *icons[33]={0};
    assert(save_utf8_length(names[1],5)==3);
    assert(save_utf8_length("x저장",7)==7);
    assert(save_utf8_length("저장",2)==0);
    unsetenv("GOW3_ANDROID_SAVE_LIST");
    assert(!picker_begin(1,1,names,icons,2));
    assert(!setenv("GOW3_ANDROID_SAVE_LIST",path,1));
    assert(!picker_begin(1,1,names,icons,34));
    assert(!picker_begin(1,1,names,icons,0));
    assert(picker_begin(1,1,names,icons,2));
    FILE *f=fopen(path,"rb"); assert(f);
    assert(read_num(f)==0x534c3031);
    uint32_t id=read_num(f);
    assert(read_num(f)==1 && read_num(f)==2 && read_num(f)==1);
    for(int i=0;i<2;i++) {
        char text[96]={0}; uint32_t n=read_num(f);
        assert(n==strlen(names[i]) && fread(text,1,n,f)==n && !strcmp(names[i],text));
        assert(!read_num(f));
    }
    assert(fgetc(f)==EOF); fclose(f);
    assert(picker_poll()==-1);
    reply(id+1,0); assert(picker_poll()==-1);
    reply(id,0); assert(picker_poll()==0);
    assert(access(save_ui.answer,F_OK)!=0);
    assert(picker_begin(2,0,names,icons,2));
    reply(id,0); assert(picker_poll()==-1);
    reply(save_ui.token,1); assert(picker_poll()==1);
    reply(save_ui.token,2); assert(picker_poll()==-2);
    reply(save_ui.token,-2); assert(picker_poll()==-2);
    assert(picker_begin(1,1,names,icons,33));
    reply(save_ui.token,32); assert(picker_poll()==32);
    reply(save_ui.token,0); picker_close();
    assert(!save_ui.active && access(path,F_OK)!=0 && access(save_ui.answer,F_OK)!=0);
    assert(!rmdir(dir));
    assert(!picker_begin(1,1,names,icons,2));
    puts("PASS: save list UTF-8, new/load/cancel, token isolation, bounds and cleanup");
    return 0;
}
