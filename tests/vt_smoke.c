#include "../native/elite_screen.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
static void feed(struct elite_screen *s,const char *v) {
    for (size_t i=0;i<strlen(v);i++) elite_screen_feed(s,(const uint8_t *)v+i,1);
}
static void row(struct elite_screen *s,unsigned r,const char *v) {
    unsigned cols;
    elite_screen_dimensions(s,NULL,&cols);
    assert(strlen(v)==cols);
    const struct elite_cell *p=elite_screen_cells(s)+(size_t)r*cols;
    for(unsigned i=0;i<cols;i++) assert(p[i].codepoint==(unsigned char)v[i]);
}
static void cursor(struct elite_screen *s,unsigned r,unsigned c) {
    unsigned ar,ac;elite_screen_cursor(s,&ar,&ac);assert(ar==r&&ac==c);
}
int main(void) {
    struct elite_screen *s=elite_screen_create(5,5); assert(s);
    assert(!elite_screen_application_cursor(s));
    feed(s,"\033[?1h");assert(elite_screen_application_cursor(s));
    struct elite_screen *mode_copy=elite_screen_resize_copy(s,6,6);assert(mode_copy);
    assert(elite_screen_application_cursor(mode_copy));elite_screen_destroy(mode_copy);
    feed(s,"\033[?1l");assert(!elite_screen_application_cursor(s));
    assert(elite_screen_input_modes(s)==0);
    feed(s,"\033[?1;2004h\033=");assert(elite_screen_input_modes(s)==7);
    mode_copy=elite_screen_resize_copy(s,6,6);assert(mode_copy);
    assert(elite_screen_input_modes(mode_copy)==7);elite_screen_destroy(mode_copy);
    feed(s,"\033[?1;2004l\033>");assert(elite_screen_input_modes(s)==0);
    feed(s,"\033[?66h");assert(elite_screen_input_modes(s)==2);
    feed(s,"\033[?66l");assert(elite_screen_input_modes(s)==0);
    feed(s,"11111\033[2;1H22222\033[3;1H33333\033[4;1H44444\033[5;1H55555");
    feed(s,"\033[2;4r\033[4;1H\n");
    row(s,0,"11111");row(s,1,"33333");row(s,2,"44444");row(s,3,"     ");row(s,4,"55555");
    feed(s,"\033[2;1H\033M");row(s,1,"     ");row(s,2,"33333");row(s,3,"44444");row(s,4,"55555");
    feed(s,"\033[?6h");cursor(s,1,0);
    feed(s,"\033[99;99H");cursor(s,3,4);
    feed(s,"\033[99A");cursor(s,1,4);
    feed(s,"\033[?6l\033[r");cursor(s,0,0);
    feed(s,"\033[2JABCDE\033[1;2H\033[2@");row(s,0,"A  BC");
    feed(s,"\033[2P");row(s,0,"ABC  ");
    feed(s,"\033[2X");row(s,0,"A    ");
    feed(s,"\033[4hXY\033[4l");row(s,0,"AXY  ");
    feed(s,"\033[2;1H22222\033[3;1H33333\033[4;1H44444\033[5;1H55555");
    feed(s,"\033[2;4r\033[3;1H\033[L");row(s,2,"     ");row(s,3,"33333");row(s,4,"55555");
    feed(s,"\033[M");row(s,2,"33333");row(s,3,"     ");
    feed(s,"\033[99999S");row(s,0,"AXY  ");row(s,1,"     ");row(s,4,"55555");
    feed(s,"\033[?7l\033[1;5Hxy");row(s,0,"AXY y");cursor(s,0,4);
    feed(s,"\033[?7h\033[31m\033[3;2H\0337\033[32m\033[1;1H\0338Z");cursor(s,2,2);
    assert(elite_screen_cells(s)[11].foreground==1);
    feed(s,"\033[?6h\033[3;2H\0337\033[?1049h\033[1;1H\0337\033[?1049l\0338");cursor(s,3,1);
    feed(s,"\033[?6l\033[r\033[2J\033[H\033(BQ");row(s,0,"Q    ");
    feed(s,"\033[3d\033[4G");cursor(s,2,3);
    feed(s,"\033[99999F");cursor(s,0,0);
    feed(s,"\033[99999E");cursor(s,4,0);
    struct elite_screen *next=elite_screen_resize_copy(s,1,1);assert(next);elite_screen_destroy(s);s=next;
    feed(s,"\033[99999S\033[99999T\033[99999@\033[99999P\033[99999X\033M");
    cursor(s,0,0);elite_screen_destroy(s);
    s=elite_screen_create(3,20);assert(s);
    feed(s,"\033(0lqk\033(BABC\033)0\016x\017x");
    const struct elite_cell *p=elite_screen_cells(s);
    assert(p[0].codepoint==0x250c && p[1].codepoint==0x2500 && p[2].codepoint==0x2510);
    assert(p[3].codepoint=='A' && p[6].codepoint==0x2502 && p[7].codepoint=='x');
    feed(s,"\033(0\0337\033(B\0338q");
    assert(p[8].codepoint==0x2500);
    feed(s,"\033[?1049h\033(B\033[?1049lq");
    assert(p[9].codepoint==0x2500);
    feed(s,"\033( Bq");assert(p[10].codepoint==0x2500);
    feed(s,"\033(B\033[2;1H\t");cursor(s,1,8);
    feed(s,"\033[I");cursor(s,1,16);
    feed(s,"\033[Z");cursor(s,1,8);
    feed(s,"\033[3g\033[2;5H\033H\033[2;1H\t");cursor(s,1,4);
    feed(s,"\033[g\033[2;1H\t");cursor(s,1,19);
    feed(s,"\033[9999Z");cursor(s,1,0);
    feed(s,"\033[2;7H\033H\033[2;1H");
    next=elite_screen_resize_copy(s,3,24);assert(next);elite_screen_destroy(s);s=next;
    feed(s,"\t");cursor(s,1,6);
    elite_screen_destroy(s);
    puts("VT: margins, origin, edit, scroll, save/restore, wrap, alternate isolation, fragmented escapes and resize passed.");
}
