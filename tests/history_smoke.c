#include "../native/elite_screen.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static void feed(struct elite_screen *s, const char *v) {
    elite_screen_feed(s,(const uint8_t *)v,strlen(v));
}
static void line(struct elite_screen *s,size_t i,const char *v) {
    unsigned cols;
    elite_screen_dimensions(s,NULL,&cols);
    assert(strlen(v)==cols);
    const struct elite_cell *p=elite_screen_history_row(s,i);
    assert(p);
    for(unsigned c=0;c<cols;c++) assert(p[c].codepoint==(unsigned char)v[c]);
}
int main(void) {
    struct elite_screen *s=elite_screen_create(2,4);assert(s);
    assert(elite_screen_history_count(s)==0 && !elite_screen_history_row(s,0));
    feed(s,"\033[31mABCD\r\n\033[0mEFGH\r\n");
    assert(elite_screen_history_count(s)==1);line(s,0,"ABCD");
    assert(elite_screen_history_row(s,0)[3].foreground==1);
    feed(s,"IJKL\r\n");line(s,1,"EFGH");
    feed(s,"\033[?1049hAAAA\r\nBBBB\r\nCCCC\r\n\033[3J");
    assert(elite_screen_history_count(s)==0 && !elite_screen_history_row(s,0));
    struct elite_screen *n=elite_screen_resize_copy(s,3,6);assert(n);
    elite_screen_destroy(s);s=n;
    feed(s,"\033[?1049l");
    assert(elite_screen_history_count(s)==2);line(s,0,"ABCD  ");line(s,1,"EFGH  ");
    feed(s,"\033[2;3r\033[3;1H\n\033[S\033[M");
    assert(elite_screen_history_count(s)==2);
    feed(s,"\033[r\033[2J");assert(elite_screen_history_count(s)==2);
    feed(s,"\033[3J");assert(elite_screen_history_count(s)==0);
    elite_screen_destroy(s);
    s=elite_screen_create(1,1);assert(s);
    for(unsigned i=0;i<4200;i++){
        char text[3]={(char)('A'+i%26),'\n',0};feed(s,text);
    }
    assert(elite_screen_history_count(s)==ELITE_HISTORY_DEFAULT_LINES);
    char first[2]={(char)('A'+200%26),0},last[2]={(char)('A'+4199%26),0};
    line(s,0,first);line(s,ELITE_HISTORY_DEFAULT_LINES-1,last);assert(!elite_screen_history_row(s,ELITE_HISTORY_DEFAULT_LINES));
    n=elite_screen_resize_copy(s,1,512);assert(n);
    unsigned expected=ELITE_HISTORY_BYTE_LIMIT/(512U*sizeof(struct elite_cell));
    assert(elite_screen_history_count(n)==expected);
    assert(elite_screen_history_row(n,expected-1)[0].codepoint==(uint32_t)last[0]);
    assert(elite_screen_history_row(n,0)[0].codepoint==(uint32_t)('A'+(4200-expected)%26));
    assert(elite_screen_history_count(s)==ELITE_HISTORY_DEFAULT_LINES);
    elite_screen_destroy(n);
    uint32_t epoch=elite_screen_history_epoch(s);
    assert(elite_screen_set_history_lines(s,100));
    assert(elite_screen_history_count(s)==100 && elite_screen_history_epoch(s)!=epoch);
    line(s,0,(char[]){'A'+4100%26,0});
    assert(elite_screen_set_history_lines(s,8000));
    for(unsigned i=4200;i<8500;i++){char t[3]={(char)('A'+i%26),'\n',0};feed(s,t);}
    assert(elite_screen_history_count(s)==4400);
    assert(!elite_screen_set_history_lines(s,99)&&!elite_screen_set_history_lines(s,8001));
    n=elite_screen_resize_copy(s,1,2);assert(n);
    assert(elite_screen_history_count(n)==4400);
    elite_screen_destroy(s);elite_screen_destroy(n);
    assert(elite_screen_history_count(NULL)==0 && !elite_screen_history_row(NULL,0));
    puts("History: lazy bounded ring, eviction, colors, alternate isolation, margins, clear and resize passed.");
}
