#include "../native/elite_screen.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "emoji_zwj_data.inc"
static void feed(struct elite_screen *s,const char *v) {
    for(size_t i=0;i<strlen(v);++i) elite_screen_feed(s,(const uint8_t *)v+i,1);
}
static void check(struct elite_screen *s,unsigned r,unsigned c,uint32_t cp,unsigned width) {
    unsigned cols;
    elite_screen_dimensions(s,NULL,&cols);
    const struct elite_cell *p=elite_screen_cells(s)+r*cols+c;
    if(p->codepoint!=cp || p->width!=width) fprintf(stderr,"cell (%u,%u): U+%04x width %u; expected U+%04x width %u\n",r,c,p->codepoint,p->width,cp,width);
    assert(p->codepoint==cp && p->width==width);
}
static void cursor(struct elite_screen *s,unsigned r,unsigned c) {
    unsigned ar,ac; elite_screen_cursor(s,&ar,&ac);assert(ar==r&&ac==c);
}
static void scalar(struct elite_screen *s,uint32_t cp) {
    uint8_t b[4];unsigned n;
    if(cp<0x80) {b[0]=(uint8_t)cp;n=1;}
    else if(cp<0x800) {b[0]=0xc0|(cp>>6);b[1]=0x80|(cp&63);n=2;}
    else if(cp<0x10000) {b[0]=0xe0|(cp>>12);b[1]=0x80|((cp>>6)&63);b[2]=0x80|(cp&63);n=3;}
    else {b[0]=0xf0|(cp>>18);b[1]=0x80|((cp>>12)&63);b[2]=0x80|((cp>>6)&63);b[3]=0x80|(cp&63);n=4;}
    for(unsigned i=0;i<n;++i) elite_screen_feed(s,b+i,1);
}
static void rgi_zwj_corpus(void) {
    unsigned count=sizeof(emoji_zwj_cases)/sizeof(emoji_zwj_cases[0]);
    assert(count==1468);
    for(unsigned i=0;i<count;++i) {
        struct elite_screen *s=elite_screen_create(2,8);assert(s);
        for(unsigned j=0;j<emoji_zwj_cases[i].count;++j)
            scalar(s,emoji_zwj_cases[i].cp[j]);
        const struct elite_cell *p=elite_screen_cells(s);
        if(p[0].width!=2 || p[0].mark_count+1U!=emoji_zwj_cases[i].count)
            fprintf(stderr,"RGI case %u U+%x: got width %u, %u trailing scalars; expected %u\n",i,p[0].codepoint,p[0].width,p[0].mark_count,emoji_zwj_cases[i].count-1);
        assert(p[0].width==2 && p[1].width==0 && p[0].mark_count+1U==emoji_zwj_cases[i].count);
        assert(p[0].codepoint==emoji_zwj_cases[i].cp[0]);
        for(unsigned j=1;j<emoji_zwj_cases[i].count;++j)
            assert(p[0].marks[j-1]==emoji_zwj_cases[i].cp[j]);
        cursor(s,0,2);
        feed(s,"X");
        check(s,0,2,'X',1);
        elite_screen_destroy(s);
    }
    printf("RGI emoji ZWJ: %u/%u exact scalar sequences passed.\n",count,count);
}
int main(void) {
    struct elite_screen *s=elite_screen_create(3,5);assert(s);
    feed(s,"e\xcc\x81\xcc\xa7\xe4\xb8\xad" "X");
    check(s,0,0,'e',1);check(s,0,1,0x4e2d,2);check(s,0,2,0,0);check(s,0,3,'X',1);cursor(s,0,4);
    const struct elite_cell *p=elite_screen_cells(s);
    assert(p[0].mark_count==2 && p[0].marks[0]==0x301 && p[0].marks[1]==0x327);
    feed(s,"\xf0\x9f\x9a\x80\xcc\x81");
    check(s,1,0,0x1f680,2);check(s,1,1,0,0);cursor(s,1,2);
    assert(p[5].mark_count==1 && p[5].marks[0]==0x301);
    feed(s,"\033[1;3Hq");check(s,0,1,' ',1);check(s,0,2,'q',1);
    feed(s,"\033[2;2H\033[X");check(s,1,0,' ',1);check(s,1,1,' ',1);
    feed(s,"\033[2;1H\xe4\xb8\xad" "abc\033[2;2H\033[@");
    check(s,1,0,' ',1);check(s,1,1,' ',1);check(s,1,2,' ',1);check(s,1,3,'a',1);
    feed(s,"\033[3;1H\xe4\xb8\xad\033[3;1H\033[P");check(s,2,0,' ',1);
    feed(s,"\033[1;1H\xcc\x81\xcc\x82\xcc\x83\xcc\x84");
    check(s,0,0,0x25cc,1);assert(p[0].mark_count==4);
    for(unsigned k=0;k<12;++k) feed(s,"\xcc\x81");
    assert(p[0].mark_count==ELITE_MARK_LIMIT);
    feed(s,"\033[2;4H\xe4\xb8\xad");check(s,1,3,0x4e2d,2);
    struct elite_screen *n=elite_screen_resize_copy(s,3,4);assert(n);check(n,1,3,' ',1);
    elite_screen_destroy(n);
    feed(s,"\033[?1049h\xe4\xb8\xad\033[?1049l");check(s,1,3,0x4e2d,2);
    feed(s,"\033[?7l\033[3;5H\xe4\xb8\xad");check(s,2,4,0xfffd,1);
    elite_screen_destroy(s);
    s=elite_screen_create(1,1);assert(s);feed(s,"\xe4\xb8\xad");check(s,0,0,0xfffd,1);elite_screen_destroy(s);
    s=elite_screen_create(1,4);assert(s);
    feed(s,"\xe4\xb8\xad" "e\xcc\x81\r\n");
    const struct elite_cell *h=elite_screen_history_row(s,0);
    assert(h && h[0].width==2 && h[1].width==0 && h[2].marks[0]==0x301);
    n=elite_screen_resize_copy(s,1,1);assert(n);
    h=elite_screen_history_row(n,0);assert(h && h[0].codepoint==' ' && h[0].width==1);
    elite_screen_destroy(n);elite_screen_destroy(s);
    /* Invalid first continuation must not consume an otherwise invalid byte
       as if it were part of a well-formed scalar. */
    s=elite_screen_create(3,16);assert(s);
    feed(s,"\xe0\x80\x80" "A" "\xed\xa0\x80" "B" "\xf4\x90\x80\x80" "C");
    for(unsigned i=0;i<3;++i) check(s,0,i,0xfffd,1);
    check(s,0,3,'A',1);
    for(unsigned i=4;i<7;++i) check(s,0,i,0xfffd,1);
    check(s,0,7,'B',1);
    for(unsigned i=8;i<12;++i) check(s,0,i,0xfffd,1);
    check(s,0,12,'C',1);
    feed(s,"\xe2\x82");
    cursor(s,0,13);
    elite_screen_finish(s);check(s,0,13,0xfffd,1);cursor(s,0,14);
    elite_screen_finish(s);cursor(s,0,14);
    feed(s,"\033[31");elite_screen_finish(s);
    feed(s,"Z");check(s,0,14,'Z',1);
    elite_screen_destroy(s);
    s=elite_screen_create(3,8);assert(s);
    feed(s,"\033[2;2He");
    n=elite_screen_resize_copy(s,4,9);assert(n);
    feed(n,"\xcc\x81");p=elite_screen_cells(n);
    assert(p[10].codepoint=='e' && p[10].marks[0]==0x301);
    elite_screen_destroy(n);elite_screen_destroy(s);
    /* Bounded wide emoji clusters: modifier and ZWJ are stored as
       bounded trailing scalars. */
    s=elite_screen_create(3,8);assert(s);
    feed(s,"\xf0\x9f\x91\x8d\xf0\x9f\x8f\xbd" "X"); /* thumbs up + modifier */
    p=elite_screen_cells(s);
    check(s,0,0,0x1f44d,2);check(s,0,1,0,0);check(s,0,2,'X',1);
    assert(p[0].mark_count==1 && p[0].marks[0]==0x1f3fd);
    feed(s,"\xf0\x9f\x91\xa9\xe2\x80\x8d"); /* woman + ZWJ */
    n=elite_screen_resize_copy(s,3,6);assert(n);elite_screen_destroy(s);s=n;
    feed(s,"\xf0\x9f\x92\xbb" "Y"); /* laptop */
    p=elite_screen_cells(s);
    check(s,0,3,0x1f469,2);check(s,0,4,0,0);check(s,0,5,'Y',1);
    assert(p[3].mark_count==2 && p[3].marks[0]==0x200d && p[3].marks[1]==0x1f4bb);
    n=elite_screen_resize_copy(s,3,4);assert(n);elite_screen_destroy(s);s=n;
    p=elite_screen_cells(s);
    check(s,1,0,0x1f469,2);check(s,1,2,'Y',1);
    assert(p[4].marks[0]==0x200d && p[4].marks[1]==0x1f4bb);
    feed(s,"\033[2;2H\033[X");
    check(s,1,0,' ',1);check(s,1,1,' ',1);
    elite_screen_destroy(s);
    /* Do not merge a non-base modifier or join arbitrary text. */
    s=elite_screen_create(3,12);assert(s);
    feed(s,"\xf0\x9f\x9a\x80\xf0\x9f\x8f\xbd" "A" "\xe2\x80\x8d" "B");
    p=elite_screen_cells(s);
    check(s,0,0,0x1f680,2);check(s,0,2,0x1f3fd,2);
    check(s,0,4,'A',1);check(s,0,5,'B',1);
    assert(p[0].mark_count==0);
    /* Control boundary invalidates a deferred joiner. */
    feed(s,"\xf0\x9f\x91\xa9\xe2\x80\x8d\033[0m\xf0\x9f\x92\xbb");
    check(s,0,6,0x1f469,2);check(s,0,8,0x1f4bb,2);
    assert(p[6].mark_count==0);
    elite_screen_destroy(s);
    /* Regional indicators pair into a stable two-column glyph. */
    s=elite_screen_create(3,5);assert(s);
    feed(s,"abc\xf0\x9f\x87\xa7"); /* B */
    n=elite_screen_resize_copy(s,3,6);assert(n);elite_screen_destroy(s);s=n;
    feed(s,"\xf0\x9f\x87\xb7" "X"); /* R */
    p=elite_screen_cells(s);
    check(s,0,3,0x1f1e7,2);check(s,0,4,0,0);check(s,0,5,'X',1);
    assert(p[3].mark_count==1 && p[3].marks[0]==0x1f1f7);
    n=elite_screen_resize_copy(s,3,4);assert(n);elite_screen_destroy(s);s=n;
    p=elite_screen_cells(s);
    check(s,1,0,0x1f1e7,2);check(s,1,1,0,0);check(s,1,2,'X',1);
    assert(p[4].marks[0]==0x1f1f7);
    feed(s,"\033[2;2H\033[X");check(s,1,0,' ',1);check(s,1,1,' ',1);
    elite_screen_destroy(s);
    s=elite_screen_create(3,10);assert(s);
    feed(s,"\xf0\x9f\x87\xa7\xf0\x9f\x87\xb7\xf0\x9f\x87\xba\xf0\x9f\x87\xb8");
    p=elite_screen_cells(s);
    check(s,0,0,0x1f1e7,2);check(s,0,2,0x1f1fa,2);
    assert(p[0].marks[0]==0x1f1f7 && p[2].marks[0]==0x1f1f8);
    feed(s,"\xf0\x9f\x87\xa7\xe2\x80\x8d\xf0\x9f\x87\xb7");
    check(s,0,4,0x1f1e7,2);check(s,0,6,0x1f1f7,2);
    assert(p[4].mark_count==0);
    feed(s,"\033[1;9H\xf0\x9f\x87\xa7\033[0m\xf0\x9f\x87\xb7");
    check(s,0,8,0x1f1e7,2);check(s,1,0,0x1f1f7,2);
    assert(p[8].mark_count==0);
    elite_screen_destroy(s);
    s=elite_screen_create(2,1);assert(s);feed(s,"\xf0\x9f\x87\xa7\xf0\x9f\x87\xb7");
    check(s,0,0,0xfffd,1);check(s,1,0,0xfffd,1);elite_screen_destroy(s);
    /* Keycap completion promotes a narrow base without losing scalars. */
    s=elite_screen_create(3,8);assert(s);
    feed(s,"1\xef\xb8\x8f");cursor(s,0,1);
    feed(s,"\xe2\x83");feed(s,"\xa3X");
    p=elite_screen_cells(s);
    check(s,0,0,'1',2);check(s,0,1,0,0);check(s,0,2,'X',1);
    assert(p[0].mark_count==2 && p[0].marks[0]==0xfe0f && p[0].marks[1]==0x20e3);
    feed(s,"#\xe2\x83\xa3");check(s,0,3,'#',2);cursor(s,0,5);
    feed(s,"\033[1;2H\033[X");check(s,0,0,' ',1);check(s,0,1,' ',1);
    elite_screen_destroy(s);
    s=elite_screen_create(2,4);assert(s);
    feed(s,"abc9\xef\xb8\x8f\xe2\x83\xa3");
    check(s,0,3,' ',1);check(s,1,0,'9',2);check(s,1,1,0,0);
    assert(elite_screen_row_info(s,0)==(1024|3));cursor(s,1,2);
    n=elite_screen_resize_copy(s,2,6);assert(n);elite_screen_destroy(s);s=n;
    p=elite_screen_cells(s);check(s,0,3,'9',2);check(s,0,4,0,0);
    assert(p[3].marks[1]==0x20e3);cursor(s,0,5);
    elite_screen_destroy(s);
    /* One-column, addressed edge and nowrap are intentionally narrow. */
    s=elite_screen_create(2,1);assert(s);feed(s,"*\xe2\x83\xa3");
    p=elite_screen_cells(s);check(s,0,0,'*',1);assert(p[0].marks[0]==0x20e3);
    elite_screen_destroy(s);
    s=elite_screen_create(2,4);assert(s);feed(s,"\033[1;4H1\xe2\x83\xa3");
    p=elite_screen_cells(s);check(s,0,3,'1',1);assert(p[3].marks[0]==0x20e3);
    elite_screen_destroy(s);
    s=elite_screen_create(2,4);assert(s);feed(s,"\033[?7labc1\xe2\x83\xa3");
    check(s,0,3,'1',1);elite_screen_destroy(s);
    /* Overwrite the next wide glyph atomically; no dangling continuation. */
    s=elite_screen_create(2,8);assert(s);feed(s,"A\xe4\xb8\xad" "Z\033[H2\xe2\x83\xa3");
    check(s,0,0,'2',2);check(s,0,1,0,0);check(s,0,2,' ',1);check(s,0,3,'Z',1);
    elite_screen_destroy(s);
    /* Standardized emoji presentation is promoted only on eligible bases. */
    s=elite_screen_create(3,12);assert(s);
    feed(s,"\xe2\x9d\xa4");check(s,0,0,0x2764,1);cursor(s,0,1);
    feed(s,"\xef\xb8");feed(s,"\x8fX");
    p=elite_screen_cells(s);check(s,0,0,0x2764,2);check(s,0,1,0,0);
    assert(p[0].marks[0]==0xfe0f);check(s,0,2,'X',1);
    feed(s,"A\xef\xb8\x8f" "\xe2\x9d\xa4\xef\xb8\x8e");
    check(s,0,3,'A',1);assert(p[3].marks[0]==0xfe0f);
    check(s,0,4,0x2764,1);assert(p[4].marks[0]==0xfe0e);
    feed(s,"\xe2\x8c\x9a\xef\xb8\x8e");
    check(s,0,5,0x231a,2);assert(p[5].marks[0]==0xfe0e);
    cursor(s,0,7);elite_screen_destroy(s);
    s=elite_screen_create(2,4);assert(s);feed(s,"abc\xe2\x9d\xa4\xef\xb8\x8f");
    check(s,0,3,' ',1);check(s,1,0,0x2764,2);check(s,1,1,0,0);
    assert(elite_screen_row_info(s,0)==(1024|3));
    n=elite_screen_resize_copy(s,2,6);assert(n);elite_screen_destroy(s);s=n;
    p=elite_screen_cells(s);check(s,0,3,0x2764,2);assert(p[3].marks[0]==0xfe0f);
    cursor(s,0,5);elite_screen_destroy(s);
    s=elite_screen_create(2,1);assert(s);feed(s,"\xe2\x9d\xa4\xef\xb8\x8f");
    p=elite_screen_cells(s);check(s,0,0,0x2764,1);assert(p[0].marks[0]==0xfe0f);
    elite_screen_destroy(s);
    s=elite_screen_create(2,4);assert(s);feed(s,"\033[1;4H\xe2\x9d\xa4\xef\xb8\x8f");
    p=elite_screen_cells(s);check(s,0,3,0x2764,1);assert(p[3].marks[0]==0xfe0f);
    elite_screen_destroy(s);
    s=elite_screen_create(2,8);assert(s);feed(s,"\xe2\x9d\xa4\033[0m\xef\xb8\x8f");
    check(s,0,0,0x2764,1);elite_screen_destroy(s);
    rgi_zwj_corpus();
    puts("Unicode: width, combining, edges, overwrite, erase, insert/delete, alternate, history and clipped resize passed.");
}
