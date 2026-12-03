#include "../native/elite_screen.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
static void feed(struct elite_screen *s,const char *v) {
    for(size_t i=0;i<strlen(v);++i) elite_screen_feed(s,(const uint8_t*)v+i,1);
}
int main(void) {
    struct elite_screen *s=elite_screen_create(2,8);assert(s);
    feed(s,"\033[38;5;16;48;2;1;2;3;1;3;4;7mA\033[22;23;24;27mB");
    const struct elite_cell *p=elite_screen_cells(s);
    assert(p[0].foreground==17 && p[0].background==(ELITE_RGB|0x010203));
    assert(p[0].attributes==(ELITE_BOLD|ELITE_ITALIC|ELITE_UNDERLINE|ELITE_INVERSE));
    assert(p[1].attributes==0 && p[1].foreground==17);
    feed(s,"\033[38;5;255;48;5;0;2;8;9m\xe4\xb8\xad");
    assert(p[2].foreground==256 && p[2].background==0 && p[2].width==2);
    assert(p[2].attributes==(ELITE_FAINT|ELITE_CONCEAL|ELITE_STRIKE));
    assert(p[3].width==0 && p[3].attributes==p[2].attributes && p[3].foreground==256);
    feed(s,"\033[38;2;256;0;0;48;5;256mC");
    assert(p[4].foreground==256 && p[4].background==0);
    feed(s,"\033[38;2;1;2mD\033[58;2;1;2;3;28;29;22mE");
    assert(p[5].foreground==256 && p[5].attributes==p[2].attributes);
    assert(p[6].attributes==0 && p[6].foreground==256);
    feed(s,"\033[0mF\r\n");
    assert(p[7].foreground==16 && p[7].background==16 && p[7].attributes==0);
    feed(s,"\033[38;2;12;34;56;1mG");
    feed(s,"\0337\033[0m\0338H");
    assert(p[9].foreground==(ELITE_RGB|0x0c2238) && p[9].attributes==ELITE_BOLD);
    feed(s,"\033[?1049h\033[0mX\033[?1049lI");
    assert(p[10].foreground==p[9].foreground && p[10].attributes==ELITE_BOLD);
    feed(s,"\r\n");
    const struct elite_cell *h=elite_screen_history_row(s,0);
    assert(h && h[0].attributes==(ELITE_BOLD|ELITE_ITALIC|ELITE_UNDERLINE|ELITE_INVERSE));
    struct elite_screen *n=elite_screen_resize_copy(s,3,12);assert(n);
    h=elite_screen_history_row(n,0);assert(h && h[2].foreground==256 && h[3].attributes==h[2].attributes);
    elite_screen_destroy(n);elite_screen_destroy(s);
    s=elite_screen_create(3,4);assert(s);
    feed(s,"\033[38;5;200;4mABCDE");
    n=elite_screen_resize_copy(s,3,8);assert(n);
    p=elite_screen_cells(n);
    for(int i=0;i<5;i++) assert(p[i].codepoint==(unsigned)('A'+i) && p[i].foreground==201 && p[i].attributes==ELITE_UNDERLINE);
    elite_screen_destroy(n);elite_screen_destroy(s);
    s=elite_screen_create(1,4);assert(s);
    feed(s,"\033[7;1m\033[2J");
    p=elite_screen_cells(s);assert(p[0].attributes==ELITE_INVERSE && p[0].foreground==16);
    elite_screen_destroy(s);
    puts("SGR: indexed/RGB, reset, malformed groups, wide cells, save/restore, alternate, history, reflow and erase passed.");
}
