/* UI transport only. The game retains every slot ID and all save I/O. */
#ifndef GOW3_ANDROID_SAVE_LIST_H
#define GOW3_ANDROID_SAVE_LIST_H
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <arpa/inet.h>

static struct {
    char file[768], answer[784];
    uint32_t token, rows;
    int active;
} save_ui;
static void picker_close(void) {
    if (save_ui.active) {
        save_ui.active=0;
        remove(save_ui.file);
        remove(save_ui.answer);
    }
}
static int picker_text(FILE *out, const char *s) {
    size_t n=s ? strlen(s) : 0;
    uint32_t count=htonl((uint32_t)n);
    return n<=1024 && fwrite(&count,sizeof(count),1,out)==1 && (!n || fwrite(s,1,n,out)==n);
}
static int picker_begin(uint32_t mode,int has_new,const char **labels,const char **icons,int n) {
    picker_close();
    const char *path=getenv("GOW3_ANDROID_SAVE_LIST");
    if (!path || !*path || strlen(path)>=sizeof(save_ui.file) || n<1 || n>33) return 0;
    strcpy(save_ui.file,path);
    snprintf(save_ui.answer,sizeof(save_ui.answer),"%s.reply",path);
    remove(save_ui.answer);
    char tmp[784]; snprintf(tmp,sizeof(tmp),"%s.new",path);
    FILE *out=fopen(tmp,"wb");
    if (!out) return 0;
    ++save_ui.token;
    save_ui.rows=(uint32_t)n;
    uint32_t head[]={htonl(0x534c3031),htonl(save_ui.token),htonl(mode),htonl(save_ui.rows),htonl(has_new)};
    int ok=fwrite(head,sizeof(head),1,out)==1;
    for (int i=0;i<n && ok;++i) ok=picker_text(out,labels[i]) && picker_text(out,icons[i]);
    if (fclose(out)!=0 || !ok || rename(tmp,path)!=0) { remove(tmp); return 0; }
    save_ui.active=1;
    return 1;
}
static int picker_poll(void) {
    FILE *in=fopen(save_ui.answer,"rb");
    if (!in) return -1;
    uint32_t response[2];
    int ok=fread(response,sizeof(response),1,in)==1 && fgetc(in)==EOF && !ferror(in);
    fclose(in);
    remove(save_ui.answer);
    if (!ok || ntohl(response[0])!=save_ui.token) return -1;
    uint32_t index=ntohl(response[1]);
    return index<save_ui.rows ? (int)index : -2;
}
/* Truncate fixed-size param fields only at a complete UTF-8 boundary. */
static int save_utf8_length(const char *s, int limit) {
    int n=0;
    while (n<limit && s[n]) {
        unsigned char lead=(unsigned char)s[n];
        int count=lead<0x80 ? 1 : lead<0xe0 ? 2 : lead<0xf0 ? 3 : 4;
        if (n+count>limit) break;
        for (int j=1;j<count;++j) if (((unsigned char)s[n+j]&0xc0)!=0x80) return n;
        n+=count;
    }
    return n;
}
#endif
