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
struct transcript {
    struct elite_cell *cells;
    size_t count,capacity;
};
static void append_cell(struct transcript *t,struct elite_cell cell) {
    if(t->count==t->capacity) {
        t->capacity=t->capacity?2*t->capacity:4096;
        t->cells=realloc(t->cells,t->capacity*sizeof(*t->cells));
        assert(t->cells);
    }
    t->cells[t->count++]=cell;
}
static struct transcript snapshot(const struct elite_screen *s) {
    struct transcript t={0};
    size_t limit=s->history_count+linear_end_row(s)+1;
    for(size_t r=0;r<limit;r++) {
        const struct elite_cell *line=r<s->history_count?elite_screen_history_row(s,r):
            s->cells+(r-s->history_count)*s->columns;
        unsigned info=r<s->history_count?elite_screen_history_row_info(s,r):
            elite_screen_row_info(s,(unsigned)(r-s->history_count));
        unsigned used=info&1023;
        assert(used<=s->columns);
        for(unsigned c=0;c<used;c++)append_cell(&t,line[c]);
        if(!(info&1024U))append_cell(&t,(struct elite_cell){.codepoint='\n'});
    }
    return t;
}
static bool same_cell(const struct elite_cell *a,const struct elite_cell *b) {
    return a->codepoint==b->codepoint && a->width==b->width &&
        a->mark_count==b->mark_count && a->attributes==b->attributes &&
        a->foreground==b->foreground && a->background==b->background &&
        a->written==b->written && !memcmp(a->marks,b->marks,sizeof(a->marks));
}
static void verify_transcript(const struct transcript *expected,const struct elite_screen *s,
                              unsigned cycle,unsigned cols) {
    struct transcript actual=snapshot(s);
    bool match=expected->count==actual.count;
    size_t common=expected->count<actual.count?expected->count:actual.count;
    for(size_t i=0;i<common;i++)if(!same_cell(&expected->cells[i],&actual.cells[i])) {
        fprintf(stderr,"APT_TRANSCRIPT_DIFF cycle=%u cols=%u cell=%zu expected=%x actual=%x\n",
                cycle,cols,i,expected->cells[i].codepoint,actual.cells[i].codepoint);
        match=false;break;
    }
    if(!match)fprintf(stderr,"APT_TRANSCRIPT_COUNT expected=%zu actual=%zu\n",expected->count,actual.count);
    free(actual.cells);assert(match);
}
int main(int argc,char **argv) {
    assert(argc==5);
    unsigned initial_rows=(unsigned)strtoul(argv[2],NULL,10);
    unsigned initial_cols=(unsigned)strtoul(argv[3],NULL,10);
    const char *package=argv[4];
    FILE *f=fopen(argv[1],"rb");assert(f);
    struct elite_screen *s=elite_screen_create(initial_rows,initial_cols);assert(s);
    unsigned char recent[80]={0};size_t total=0;int b;
    while((b=fgetc(f))!=EOF) {
        unsigned char byte=(unsigned char)b;
        recent[total%sizeof(recent)]=byte;
        bool before=s->linear;
        enum footer_phase old_phase=s->footer;
        unsigned old_row=s->row,old_col=s->column;
        elite_screen_feed(s,&byte,1);total++;
        if(old_phase!=s->footer) fprintf(stderr,"REGION_TRANSITION offset=%zu phase=%d->%d byte=%02x from=%u,%u to=%u,%u margins=%u,%u used=%u\n",total,old_phase,s->footer,byte,old_row,old_col,s->row,s->column,s->top,s->bottom,s->meta[s->row].used);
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
    char unpacking[128],setting[128];
    assert(snprintf(unpacking,sizeof(unpacking),"Unpacking %s",package)>0);
    assert(snprintf(setting,sizeof(setting),"Setting up %s",package)>0);
    assert(contains_marker(s,unpacking));
    assert(contains_marker(s,setting));
    assert(contains_marker(s,"Terminal Elite"));
    assert(s->linear);
    struct transcript expected=snapshot(s);
    fprintf(stderr,"APT_TRANSCRIPT_CELLS %zu\n",expected.count);
    fprintf(stderr,"APT_BEFORE_ZOOM linear=%d rows=%u cols=%u history=%u\n",s->linear,s->rows,s->columns,s->history_count);
    /* Compare every occupied cell, including combining marks, explicit
     * spaces, color and style, and every hard logical break. Ignore only
     * unoccupied viewport padding beyond the end of the transcript. */
    const unsigned widths[]={66,40,24,14,10,14,24,40,66,initial_cols};
    for(unsigned cycle=0;cycle<200;cycle++)for(unsigned i=0;i<sizeof(widths)/sizeof(widths[0]);i++) {
        unsigned cols=widths[i],rows=initial_rows*cols/initial_cols;
        if(rows<2)rows=2;
        struct elite_screen *n=elite_screen_resize_copy(s,rows,cols);assert(n);
        elite_screen_destroy(s);s=n;
        verify_transcript(&expected,s,cycle,cols);
        if(!contains_marker(s,marker)) {
            fprintf(stderr,"APT_REFLOW_LOSS cycle=%u width=%u linear=%d\n",cycle,cols,s->linear);
            elite_screen_destroy(s);return 1;
        }
    }
    free(expected.cells);elite_screen_destroy(s);puts("REAL_DEBIAN_APT_REFLOW_OK");return 0;
}
