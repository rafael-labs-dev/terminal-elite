/* Diagnostic replay of a real, synthetic Debian PTY recording.
 * Include the production implementation to observe its internal eligibility
 * flag without adding diagnostics or instrumentation to the shipped APK. */
#include "../native/elite_screen.c"
#include <assert.h>

static bool contains_marker(struct elite_screen *s,const char *line) {
    size_t matched=0,n=strlen(line);
    for(size_t r=0;r<s->history_count+s->rows;r++) {
        const struct elite_cell *cells=r<s->history_count?elite_screen_history_row(s,r):
            s->cells+(r-s->history_count)*s->columns;
        unsigned info=r<s->history_count?elite_screen_history_row_info(s,r):
            elite_screen_row_info(s,(unsigned)(r-s->history_count));
        for(unsigned c=0;c<(info&1023U);c++) {
            if(!cells[c].width)continue;
            if(cells[c].codepoint==(unsigned char)line[matched])matched++;
            else matched=cells[c].codepoint==(unsigned char)line[0]?1:0;
            if(matched==n)return true;
        }
        if(!(info&1024U))matched=0;
    }
    return false;
}
int main(int argc,char **argv) {
    assert(argc==2);
    FILE *f=fopen(argv[1],"rb");assert(f);
    struct elite_screen *s=elite_screen_create(32,88);assert(s);
    unsigned char recent[80]={0};size_t total=0;int b;
    while((b=fgetc(f))!=EOF) {
        unsigned char byte=(unsigned char)b;
        recent[total%sizeof(recent)]=byte;
        bool before=s->linear;
        elite_screen_feed(s,&byte,1);total++;
        if(before!=s->linear) {
            fprintf(stderr,"APT_REFLOW_TRANSITION offset=%zu linear=%d row=%u col=%u bytes=",total,s->linear,s->row,s->column);
            size_t start=total>sizeof(recent)?total-sizeof(recent):0;
            for(size_t i=start;i<total;i++)fprintf(stderr,"%02x",recent[i%sizeof(recent)]);
            fputc('\n',stderr);
        }
    }
    fclose(f);
    const char *marker="SESSION_1_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_abcdefghijklmnopqrstuvwxyz_FIM";
    assert(contains_marker(s,marker));
    fprintf(stderr,"APT_BEFORE_ZOOM linear=%d rows=%u cols=%u history=%u\n",s->linear,s->rows,s->columns,s->history_count);
    const unsigned widths[]={66,40,24,14,10,14,24,40,66,88};
    for(unsigned cycle=0;cycle<3;cycle++)for(unsigned i=0;i<sizeof(widths)/sizeof(widths[0]);i++) {
        unsigned cols=widths[i];struct elite_screen *n=elite_screen_resize_copy(s,32,cols);assert(n);
        elite_screen_destroy(s);s=n;
        if(!contains_marker(s,marker)) {
            fprintf(stderr,"APT_REFLOW_LOSS cycle=%u width=%u linear=%d\n",cycle,cols,s->linear);
            elite_screen_destroy(s);return 1;
        }
    }
    elite_screen_destroy(s);puts("REAL_DEBIAN_APT_REFLOW_OK");return 0;
}
