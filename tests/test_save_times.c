/* Build with cc -std=c11 -O2 -pthread -Isrc tests/test_save_times.c. */
#include "runtime_savedata.c"
#include <assert.h>
#include <utime.h>

static char user_dir[]="/tmp/gow3-stamp-XXXXXX";
const char *runtime_file_user_dir(void) { return user_dir; }
int runtime_file_mount(const char *g, const char *h) { (void)g; (void)h; return 0; }
void runtime_file_unmount(const char *g) { (void)g; }
uintptr_t runtime_lookup(const RuntimeExport *t, size_t n, const char *s) {
    (void)t; (void)n; (void)s; return 0;
}

static void slot(const char *id, int64_t stamp) {
    char dir[256], path[300];
    snprintf(dir,sizeof(dir),"%s/savedata/1/CUSA01741/%s",user_dir,id);
    assert(!make_dirs(dir));
    strcat(dir,".sce_sys");
    assert(!make_dirs(dir));
    snprintf(path,sizeof(path),"%s/param.bin",dir);
    Param p={.mtime=stamp};
    FILE *f=fopen(path,"wb"); assert(f);
    assert(fwrite(&p,sizeof(p),1,f)==1);
    assert(!fclose(f));
    struct utimbuf restored={1735689600,1735689600};
    assert(!utime(path,&restored));
    Param result;
    assert(!runtime_savedata_param(1,id,&result));
    assert(result.mtime==(stamp>0 && stamp<INT64_MAX ? stamp : restored.modtime));
    struct stat st;
    assert(!stat(path,&st) && st.st_mtime==restored.modtime);
}

int main(void) {
    assert(mkdtemp(user_dir));
    runtime_savedata_configure("CUSA01741");
    assert(!save_initialize(NULL));
    slot("A",1704067202);
    slot("B",1704067201);
    slot("C",0);
    slot("D",INT64_MAX);
    Param results[4];
    DirName names[4];
    SearchCond filter={.user=1,.key=3};
    SearchResult out={.names=names,.names_capacity=4,.params=results};
    assert(!save_search(&filter,&out) && out.set_count==4);
    assert(!strcmp(names[0].data,"B") && !strcmp(names[1].data,"A"));
    assert(results[0].mtime==1704067201 && results[1].mtime==1704067202);
    remove_tree(user_dir);
    puts("PASS: save epochs, restored mtimes, invalid metadata fallback and search order");
    return 0;
}
