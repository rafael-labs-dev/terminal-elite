#include "../native/elite_screen.h"
#include "emoji_zwj_data.inc"
#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

static void feed(struct elite_screen *s,const char *v) {
    elite_screen_feed(s,(const uint8_t*)v,strlen(v));
}
static struct elite_screen *resized(struct elite_screen *s,unsigned r,unsigned c) {
    struct elite_screen *n=elite_screen_resize_copy(s,r,c);
    assert(n);elite_screen_destroy(s);return n;
}
static size_t encode(uint8_t *b,uint32_t cp) {
    if(cp<0x80){b[0]=(uint8_t)cp;return 1;}
    if(cp<0x800){b[0]=0xc0|(cp>>6);b[1]=0x80|(cp&63);return 2;}
    if(cp<0x10000){b[0]=0xe0|(cp>>12);b[1]=0x80|((cp>>6)&63);b[2]=0x80|(cp&63);return 3;}
    b[0]=0xf0|(cp>>18);b[1]=0x80|((cp>>12)&63);b[2]=0x80|((cp>>6)&63);b[3]=0x80|(cp&63);return 4;
}
static bool valid_row(const struct elite_cell *p,unsigned cols) {
    for(unsigned i=0;i<cols;i++){
        if(p[i].width>2||p[i].mark_count>ELITE_MARK_LIMIT)return false;
        if(p[i].width==2&&(i+1==cols||p[i+1].width!=0))return false;
        if(!p[i].width&&(!i||p[i-1].width!=2||p[i].mark_count||p[i].codepoint))return false;
    }
    return true;
}
static unsigned check(struct elite_screen *s,const uint32_t *seq,unsigned n) {
    unsigned rows,cols,y,x;elite_screen_dimensions(s,&rows,&cols);
    elite_screen_cursor(s,&y,&x);
    size_t h=elite_screen_history_count(s);
    if(rows!=8||cols!=16||y>=rows||x>=cols)return 1;
    for(size_t r=0;r<h+rows;r++){
        const struct elite_cell *p=r<h?elite_screen_history_row(s,r):elite_screen_cells(s)+(r-h)*cols;
        if(!valid_row(p,cols))return 2;
    }
    /* The transcript fits entirely in the expanded viewport. */
    if(h!=0)return 3;
    const struct elite_cell *p=elite_screen_cells(s);
    if(elite_screen_row_info(s,0)!=6||elite_screen_row_info(s,1)!=0||
       elite_screen_row_info(s,2)!=4)return 4;
    if(p[0].codepoint!='a'||p[1].codepoint!='b'||p[2].codepoint!='c'||
       p[3].codepoint!=seq[0]||p[3].width!=2||p[4].width!=0||
       p[3].mark_count+1U!=n||p[5].codepoint!='Z'||p[5].width!=1)return 5;
    for(unsigned k=1;k<n;k++)if(p[3].marks[k-1]!=seq[k])return 6;
    for(unsigned k=0;k<4;k++)if(p[2*cols+k].codepoint!=(uint32_t)"TAIL"[k])return 7;
    if(y!=2||x!=4)return 8;
    return 0;
}
int main(void) {
    unsigned total=0,failed=0,reason[9]={0};
    unsigned cases=sizeof(emoji_zwj_cases)/sizeof(emoji_zwj_cases[0]);
    assert(cases==1468);
    for(unsigned i=0;i<cases;i++){
        const uint32_t *seq=emoji_zwj_cases[i].cp;
        unsigned n=emoji_zwj_cases[i].count;
        uint8_t bytes[4*(ELITE_MARK_LIMIT+1)];size_t len=0;
        assert(n<=ELITE_MARK_LIMIT+1);
        for(unsigned j=0;j<n;j++)len+=encode(bytes+len,seq[j]);
        for(size_t split=0;split<=len;split++){
            struct elite_screen *s=elite_screen_create(2,4);assert(s);
            feed(s,"abc");
            elite_screen_feed(s,bytes,split);
            s=resized(s,2,2);
            elite_screen_feed(s,bytes+split,len-split);
            feed(s,"Z\r\n\r\nTAIL");
            s=resized(s,4,9);
            s=resized(s,3,4);
            s=resized(s,8,16);
            unsigned error=check(s,seq,n);
            total++;
            if(error){
                failed++;reason[error]++;
                if(failed<=12){
                    unsigned y,x;elite_screen_cursor(s,&y,&x);
                    fprintf(stderr,"FAIL case=%u split=%zu len=%zu code=%u cursor=%u,%u history=%zu rowinfo=%u,%u,%u\n",i,split,len,error,y,x,elite_screen_history_count(s),elite_screen_row_info(s,0),elite_screen_row_info(s,1),elite_screen_row_info(s,2));
                }
            }
            elite_screen_destroy(s);
        }
    }
    printf("D2_ZWJ corpus=%u byte_boundaries=%u passed=%u failed=%u\n",cases,total,total-failed,failed);
    for(unsigned i=1;i<=8;i++)if(reason[i])printf("D2_REASON code=%u count=%u\n",i,reason[i]);
    return failed?1:0;
}
