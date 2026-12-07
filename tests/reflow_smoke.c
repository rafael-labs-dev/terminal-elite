#include "../native/elite_screen.h"
#include <assert.h>
#include <stdbool.h>
#include <stdio.h>
#include <string.h>
static void feed(struct elite_screen *s,const char *v) {
    elite_screen_feed(s,(const uint8_t *)v,strlen(v));
}
static void row(struct elite_screen *s,unsigned r,const char *v) {
    unsigned cols;elite_screen_dimensions(s,NULL,&cols);assert(strlen(v)==cols);
    const struct elite_cell *p=elite_screen_cells(s)+(size_t)r*cols;
    for(unsigned c=0;c<cols;c++) assert(p[c].codepoint==(unsigned char)v[c]);
}
static void pos(struct elite_screen *s,unsigned r,unsigned c) {
    unsigned ar,ac;elite_screen_cursor(s,&ar,&ac);assert(ar==r&&ac==c);
}
static struct elite_screen *resize(struct elite_screen *s,unsigned r,unsigned c) {
    struct elite_screen *n=elite_screen_resize_copy(s,r,c);assert(n);elite_screen_destroy(s);return n;
}
/* Match a complete logical line across both history and the live viewport,
 * retaining the exact Unicode scalar sequence and validating cell widths. */
static bool contains_logical(struct elite_screen *s,const uint32_t *expected,size_t count) {
    unsigned rows,cols;elite_screen_dimensions(s,&rows,&cols);
    size_t history=elite_screen_history_count(s),matched=0;
    bool valid=true;
    for(size_t i=0;i<history+rows;++i) {
        const struct elite_cell *line=i<history?elite_screen_history_row(s,i):
            elite_screen_cells(s)+(i-history)*cols;
        unsigned info=i<history?elite_screen_history_row_info(s,i):
            elite_screen_row_info(s,(unsigned)(i-history));
        unsigned used=info&1023U;
        assert(used<=cols);
        for(unsigned c=0;c<used;) {
            const struct elite_cell *cell=&line[c];
            unsigned width=cell->width;
            assert(width>=1&&width<=2&&c+width<=cols);
            if(width==2)assert(c+1<used&&line[c+1].width==0);
            if(matched>=count||expected[matched]!=cell->codepoint)valid=false;
            ++matched;
            for(unsigned k=0;k<cell->mark_count;++k) {
                if(matched>=count||expected[matched]!=cell->marks[k])valid=false;
                ++matched;
            }
            c+=width;
        }
        if(!(info&1024U)) {
            if(valid&&matched==count)return true;
            matched=0;valid=true;
        }
    }
    return false;
}
static bool contains_ascii(struct elite_screen *s,const char *value) {
    uint32_t expected[256];size_t n=strlen(value);assert(n<=256);
    for(size_t i=0;i<n;++i)expected[i]=(unsigned char)value[i];
    return contains_logical(s,expected,n);
}
static void readline_command_repaint(void) {
    struct elite_screen *s=elite_screen_create(8,44);assert(s);
    const char *install="sudo apt install --reinstall -y tree";
    const uint32_t expected[]={'$',' ','p','r','i','n','t','f',' ','e',0x301,' ',
        'T','E','R','M','_','A','B','C','D','E','F','G','H','I','J','K','L','M',
        'N','O','P','Q','R','S','T','U','V','W','X','Y','Z'};
    feed(s,"\033[?2004h$ \033[7mprintf e\xcc\x81 TERM_ABCDEFGHIJKLMNOPQRSTUVWXYZ\033[m\r\n\r\033[7m");
    feed(s,install);feed(s,"\033[m\033[A\r\033[C\033[C");
    feed(s,"printf e\xcc\x81 TERM_ABCDEFGHIJKLMNOPQRSTUVWXYZ\r\n\r");feed(s,install);
    feed(s,"\r\n\033[?2004lSetting up tree\r\n");
    for(unsigned i=0;i<1000;++i) {
        s=resize(s,i%2?8:2,i%2?44:10);
        assert(contains_logical(s,expected,sizeof(expected)/sizeof(expected[0])));
        assert(contains_ascii(s,install));
        assert(contains_ascii(s,"Setting up tree"));
    }
    elite_screen_destroy(s);
}

static void oversized_footer_paint(void) {
    struct elite_screen *s=elite_screen_create(4,14);assert(s);
    feed(s,"sudo apt install figlet\r\n\n\0337\033[0;3r\0338\033[1A");
    for(unsigned i=0;i<3;++i) {
        feed(s,"\0337\033[4;0f\033[42mProgress: [ 20%]\033[m [========] \0338");
        assert(elite_screen_resize_barrier(s));
        feed(s,"Unpacking figlet\r\n");
    }
    feed(s,"Setting up figlet\r\n\r\n\0337\033[0;4r\0338\033[1A\033[J");
    assert(!elite_screen_resize_barrier(s));
    s=resize(s,17,88);
    assert(contains_ascii(s,"sudo apt install figlet"));
    assert(contains_ascii(s,"Setting up figlet"));
    elite_screen_destroy(s);
}

static void stale_footer_geometry(void) {
    struct elite_screen *s=elite_screen_create(17,88);assert(s);
    feed(s,"BEFORE_ABCDEFGHIJKLMNOPQRSTUVWXYZ\r\n");
    s=resize(s,2,10);
    /* Captured ordering: the guest sampled 17 rows before TIOCSWINSZ
     * committed two rows. Reapply at the new size during the first paint. */
    feed(s,"\n\0337\033[0;16r\0338\033[1A");
    assert(elite_screen_resize_barrier(s));
    feed(s,"\n\0337\033[0;16r\0338\033[1A");
    assert(elite_screen_resize_barrier(s));
    feed(s,"\0337\033[17;0f\033[42mProgress: [ 20%]\033[m\0338");
    assert(elite_screen_cells(s)[10].codepoint=='P');
    feed(s,"\n\0337\033[0;1r\0338\033[1A");
    feed(s,"\0337\033[2;0f\033[42mProgress: [ 20%]\033[m\0338");
    feed(s,"Preparing to unpack tree with complete metadata\r\n");
    feed(s,"\0337\033[2;0f\033[42mProgress: [ 80%]\033[m\0338");
    feed(s,"Setting up tree with complete metadata\r\n");
    feed(s,"\r\n\0337\033[0;2r\0338\033[1A\033[J");
    assert(!elite_screen_resize_barrier(s));
    s=resize(s,17,88);
    assert(contains_ascii(s,"BEFORE_ABCDEFGHIJKLMNOPQRSTUVWXYZ"));
    assert(contains_ascii(s,"Preparing to unpack tree with complete metadata"));
    assert(contains_ascii(s,"Setting up tree with complete metadata"));
    const char *progress="Progress:";
    unsigned rows,cols;elite_screen_dimensions(s,&rows,&cols);
    size_t history=elite_screen_history_count(s);
    for(size_t r=0;r<history+rows;r++) {
        const struct elite_cell *cells=r<history?elite_screen_history_row(s,r):
            elite_screen_cells(s)+(r-history)*cols;
        for(unsigned c=0;c+strlen(progress)<=cols;c++) {
            size_t k=0;
            while(progress[k] && cells[c+k].codepoint==(unsigned char)progress[k])++k;
            assert(progress[k]);
        }
    }
    elite_screen_destroy(s);

    s=elite_screen_create(4,24);assert(s);
    feed(s,"BEFORE_GROW\r\n");
    s=resize(s,8,44);
    feed(s,"\n\0337\033[0;3r\0338\033[1A");
    feed(s,"\0337\033[4;0fProgress: [ 20%]\0338");
    assert(elite_screen_cells(s)[7*44].codepoint=='P');
    feed(s,"Setting up tree after growing\r\n\r\n\0337\033[0;4r\0338\033[1A\033[J");
    assert(!elite_screen_resize_barrier(s));
    assert(contains_ascii(s,"BEFORE_GROW"));
    assert(contains_ascii(s,"Setting up tree after growing"));
    elite_screen_destroy(s);
}

int main(void) {
    stale_footer_geometry();
    oversized_footer_paint();
    readline_command_repaint();
    struct elite_screen *s=elite_screen_create(3,5);assert(s);
    feed(s,"abcdefghijK");
    s=resize(s,4,8);row(s,0,"abcdefgh");row(s,1,"ijK     ");pos(s,1,3);
    s=resize(s,3,4);row(s,0,"abcd");row(s,1,"efgh");row(s,2,"ijK ");pos(s,2,3);
    feed(s,"L");pos(s,2,3);feed(s,"M");
    assert(elite_screen_history_count(s)==1);row(s,2,"M   ");
    s=resize(s,3,8);assert(elite_screen_history_count(s)==0);
    row(s,0,"abcdefgh");row(s,1,"ijKLM   ");pos(s,1,5);
    elite_screen_destroy(s);
    s=elite_screen_create(3,4);assert(s);feed(s,"A  \r\nB\r\nC");
    s=resize(s,4,6);row(s,0,"A     ");row(s,1,"B     ");row(s,2,"C     ");pos(s,2,1);
    s=resize(s,5,2);row(s,0,"A ");row(s,1,"  ");row(s,2,"B ");row(s,3,"C ");pos(s,3,1);
    elite_screen_destroy(s);
    s=elite_screen_create(3,4);assert(s);feed(s,"abc\xe4\xb8\xad" "e\xcc\x81");
    s=resize(s,3,6);const struct elite_cell *p=elite_screen_cells(s);
    assert(p[3].codepoint==0x4e2d && p[3].width==2 && p[4].width==0);
    assert(p[5].codepoint=='e' && p[5].marks[0]==0x301);pos(s,0,5);
    feed(s,"X");row(s,1,"X     ");
    s=resize(s,3,4);p=elite_screen_cells(s);row(s,0,"abc ");
    assert(p[4].codepoint==0x4e2d && p[5].width==0 && p[6].marks[0]==0x301 && p[7].codepoint=='X');
    elite_screen_destroy(s);
    s=elite_screen_create(2,4);assert(s);feed(s,"ABCD\033[1;2HZ");
    s=resize(s,2,2);row(s,0,"AZ");pos(s,0,1);elite_screen_destroy(s);
    s=elite_screen_create(2,4);assert(s);feed(s,"ABCD\033[?1049hXY");
    s=resize(s,3,6);row(s,0,"XY    ");feed(s,"\033[?1049l");row(s,0,"ABCD  ");elite_screen_destroy(s);
    /* The last written glyph remains the combining target across reflow. */
    s=elite_screen_create(2,4);assert(s);feed(s,"ABCDE");
    s=resize(s,2,6);feed(s,"\xcc\x81");
    p=elite_screen_cells(s);assert(p[4].codepoint=='E' && p[4].marks[0]==0x301);
    elite_screen_destroy(s);
    /* Preserve explicit empty logical lines and a split UTF-8 sequence. */
    s=elite_screen_create(4,4);assert(s);feed(s,"A\r\n\r\nB\xc3");
    s=resize(s,4,6);feed(s,"\xa9");
    row(s,0,"A     ");row(s,1,"      ");p=elite_screen_cells(s);
    assert(p[12].codepoint=='B' && p[13].codepoint==0xe9);pos(s,2,2);
    elite_screen_destroy(s);
    /* Eviction is bounded even when resizing to very narrow columns. */
    s=elite_screen_create(2,80);assert(s);
    for(unsigned i=0;i<1000;++i) feed(s,"0123456789\r\n");
    s=resize(s,2,2);
    assert(elite_screen_history_count(s)<=ELITE_HISTORY_LINE_LIMIT);
    row(s,0,"89");row(s,1,"  ");pos(s,1,0);
    s=resize(s,2,80);row(s,0,"0123456789                                                                      ");
    pos(s,1,0);
    elite_screen_destroy(s);
    /* A clear at home after addressed editing recovers sequential reflow
       only when no older history needs preserving. */
    s=elite_screen_create(3,4);assert(s);
    feed(s,"ABCD\033[1;2HZ\033[H\033[2Jabcdefgh");
    s=resize(s,3,8);row(s,0,"abcdefgh");pos(s,0,7);
    feed(s,"i");row(s,1,"i       ");elite_screen_destroy(s);
    s=elite_screen_create(2,4);assert(s);
    feed(s,"AAAA\r\nBBBB\r\nCCCC");
    assert(elite_screen_history_count(s)==1);
    feed(s,"\033[H\033[2Jabcdefgh");
    s=resize(s,2,8);row(s,0,"abcd    ");row(s,1,"efgh    ");
    assert(elite_screen_history_count(s)==1);
    elite_screen_destroy(s);
    /* Height-only primary shrink preserves the cursor's actual content
       after addressed writes; displaced upper rows enter physical history. */
    s=elite_screen_create(5,8);assert(s);
    feed(s,"\033[1;1HAAAA\033[2;1HBBBB\033[3;1HCCCC\033[4;1HDDDD\033[5;1Hprompt");
    s=resize(s,3,8);
    row(s,0,"CCCC    ");row(s,1,"DDDD    ");row(s,2,"prompt  ");pos(s,2,6);
    assert(elite_screen_history_count(s)==2);
    assert(elite_screen_history_row(s,0)[0].codepoint=='A');
    assert(elite_screen_history_row(s,1)[0].codepoint=='B');
    assert(elite_screen_history_row_info(s,0)==8);
    feed(s,"X");row(s,2,"promptX ");
    s=resize(s,5,8);row(s,2,"promptX ");pos(s,2,7);
    assert(elite_screen_history_count(s)==2);
    elite_screen_destroy(s);
    /* Preserve the complete final wide glyph and its combining target. */
    s=elite_screen_create(4,4);assert(s);
    feed(s,"\033[4;1Hab\xe4\xb8\xad");
    s=resize(s,2,4);p=elite_screen_cells(s);
    assert(p[6].codepoint==0x4e2d && p[6].width==2 && p[7].width==0);
    feed(s,"\xcc\x81");assert(p[6].marks[0]==0x301);
    feed(s,"Z");row(s,1,"Z   ");assert(elite_screen_history_count(s)==3);
    elite_screen_destroy(s);
    /* No displacement from an alternate screen or partial margins. */
    s=elite_screen_create(4,4);assert(s);
    feed(s,"\033[?1049hTOP\033[4;1HBOT");
    s=resize(s,2,4);row(s,0,"TOP ");assert(elite_screen_history_count(s)==0);
    feed(s,"\033[?1049l");assert(elite_screen_history_count(s)==0);
    elite_screen_destroy(s);
    s=elite_screen_create(4,4);assert(s);
    feed(s,"TOP\033[2;4r\033[4;1HBOT");
    s=resize(s,2,4);row(s,0,"TOP ");assert(elite_screen_history_count(s)==0);
    elite_screen_destroy(s);
    /* Simultaneous height and width change preserves the addressed
       active row and clips/pads displaced physical rows safely. */
    s=elite_screen_create(5,8);assert(s);
    feed(s,"\033[1;1HAAAA\033[2;1HBBBB\033[3;1HCCCC\033[4;1HDDDD\033[5;1Hprompt");
    s=resize(s,3,6);
    row(s,0,"CCCC  ");row(s,1,"DDDD  ");row(s,2,"prompt");pos(s,2,5);
    assert(elite_screen_history_count(s)==2);
    assert(elite_screen_history_row(s,0)[0].codepoint=='A');
    assert(elite_screen_history_row(s,1)[0].codepoint=='B');
    elite_screen_destroy(s);
    s=elite_screen_create(4,4);assert(s);
    feed(s,"\033[1;1HABC\033[4;1He\xcc\x81");
    s=resize(s,2,9);row(s,1,"e        ");pos(s,1,1);
    p=elite_screen_cells(s);assert(p[9].marks[0]==0x301);
    feed(s,"\xcc\xa7");assert(p[9].marks[1]==0x327);
    assert(elite_screen_history_count(s)==2);
    assert(elite_screen_history_row(s,0)[8].codepoint==' ');
    elite_screen_destroy(s);
    s=elite_screen_create(3,4);assert(s);
    feed(s,"\033[1;1Hab\xe4\xb8\xad\033[3;1HX");
    s=resize(s,1,3);row(s,0,"X  ");pos(s,0,1);
    assert(elite_screen_history_count(s)==2);
    assert(elite_screen_history_row(s,0)[2].width==1 &&
        elite_screen_history_row(s,0)[2].codepoint==' ');
    elite_screen_destroy(s);
    /* Bash/Readline emits an initial identical CR redraw, then EL on
       SIGWINCH. Preserve the first prompt line and earlier logical output
       through repeated narrow/wide cycles, including SGR attributes. */
    s=elite_screen_create(30,48);assert(s);
    feed(s,"previous output retained\r\n"
           "\033[?2004h\033[96m>  \033[1;97mTerminal Elite \033[96m* "
           "\033[94m/root\033[0m\r\r\n"
           "\033[96m> \033[0m \r\033[96m> \033[0m ");
    const char *redraw="\r\033[K\r\033[96m> \033[0m \r\033[96m> \033[0m ";
    for(unsigned cycle=0;cycle<4;++cycle) {
        s=resize(s,12,11);feed(s,redraw);
        s=resize(s,30,48);feed(s,redraw);
        p=elite_screen_cells(s);
        const char *first="previous output retained";
        const char *prompt=">  Terminal Elite * /root";
        for(unsigned i=0;first[i];++i) assert(p[i].codepoint==(unsigned char)first[i]);
        for(unsigned i=0;prompt[i];++i) assert(p[48+i].codepoint==(unsigned char)prompt[i]);
        assert(p[48+3].attributes&ELITE_BOLD);
        assert(p[96].codepoint=='>' && p[97].codepoint==' ');pos(s,2,3);
    }
    elite_screen_destroy(s);
    /* A tail erase must not resurrect old characters on reflow. */
    s=elite_screen_create(4,8);assert(s);feed(s,"keep\r\nabcdef\r\033[Knew");
    s=resize(s,4,12);row(s,0,"keep        ");row(s,1,"new         ");pos(s,1,3);elite_screen_destroy(s);
    /* Actual UTF-8 Bash/Readline output captured from a disposable PTY.
       The worker may resize between any two reads, including after CR. */
    const char *real_prompt="\033[?2004h\033[96m╭─ \033[1;97mTerminal Elite "
        "\033[96m◆ \033[94m/root\033[0m\r\r\n"
        "\033[96m╰─ ⟫\033[0m \r\033[96m╰─ ⟫\033[0m ";
    const char *real_tail="\033[K\r\033[96m╰─ ⟫\033[0m \r\033[96m╰─ ⟫\033[0m ";
    const uint32_t expected[]={0x256d,0x2500,' ','T','e','r','m','i','n','a','l',' ',
        'E','l','i','t','e',' ',0x25c6,' ','/','r','o','o','t'};
    /* Control case: uninterrupted redraw. */
    s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
    s=resize(s,9,14);feed(s,"\r");feed(s,real_tail);
    s=resize(s,32,48);feed(s,"\r");feed(s,real_tail);
    p=elite_screen_cells(s);
    for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i)assert(p[i].codepoint==expected[i]);
    elite_screen_destroy(s);
    /* Split CR / erase across a resize. The cursor is temporarily at
       column zero, not the logical end; no characters may be dropped. */
    s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
    feed(s,"\r");s=resize(s,9,14);feed(s,real_tail);
    feed(s,"\r");s=resize(s,32,48);feed(s,real_tail);
    p=elite_screen_cells(s);
    for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i)assert(p[i].codepoint==expected[i]);
    elite_screen_destroy(s);
    /* ncurses clear emits CUP, ED2 and ED3 in this order. If history
       existed, ED3 completes a full reset of the transcript. */
    s=elite_screen_create(32,48);assert(s);
    for(unsigned i=0;i<40;++i)feed(s,"old output\r\n");
    assert(elite_screen_history_count(s)>0);
    feed(s,"\033[H\033[2J\033[3J");feed(s,real_prompt);
    assert(elite_screen_history_count(s)==0);
    s=resize(s,9,14);feed(s,"\r");feed(s,real_tail);
    s=resize(s,32,48);feed(s,"\r");feed(s,real_tail);
    p=elite_screen_cells(s);
    for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i)assert(p[i].codepoint==expected[i]);
    elite_screen_destroy(s);
    /* ED3 alone must not reinterpret a nonblank addressed viewport. */
    s=elite_screen_create(3,8);assert(s);
    feed(s,"ABCDEFGH\033[1;1H\033[3J");
    s=resize(s,3,4);row(s,0,"ABCD");pos(s,0,0);
    elite_screen_destroy(s);
    /* Cursor inside an intact tail maps to the correct position;
       the older wrapped prompt survives even before EL arrives. */
    s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
    feed(s,"\r");s=resize(s,9,14);pos(s,2,0);
    feed(s,real_tail);feed(s,"\r");s=resize(s,32,48);pos(s,1,0);
    feed(s,real_tail);pos(s,1,5);
    p=elite_screen_cells(s);
    for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i)assert(p[i].codepoint==expected[i]);
    elite_screen_destroy(s);
    /* Pinch can deliver a stream of distinct geometries while Readline
       is refreshing. Exercise every byte boundary, even inside SGR/UTF-8,
       rather than only one CR boundary. Inspect cells AND soft-wrap metadata. */
    const char *refresh="\r\033[K\r\033[96m╰─ ⟫\033[0m \r\033[96m╰─ ⟫\033[0m ";
    const unsigned widths[]={40,32,24,18,14,10,14,18,24,32,40,48};
    for(size_t split=0;split<=strlen(refresh);++split) {
        s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
        for(size_t step=0;step<sizeof(widths)/sizeof(widths[0]);++step) {
            elite_screen_feed(s,(const uint8_t *)refresh,split);
            s=resize(s,9+widths[step]/2,widths[step]);
            feed(s,refresh+split);
        }
        p=elite_screen_cells(s);
        for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i) {
            if(p[i].codepoint!=expected[i]) {
                fprintf(stderr,"pinch reflow split=%zu cell=%u got=%x expected=%x rowinfo=%u\n",
                        split,i,p[i].codepoint,expected[i],elite_screen_row_info(s,0));
                assert(p[i].codepoint==expected[i]);
            }
        }
        pos(s,1,5);
        elite_screen_destroy(s);
    }
    /* Readline horizontal editing of the active hard-break input line
       must not turn the previously wrapped transcript into fixed rows. */
    s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
    s=resize(s,9,14);feed(s,"\r");feed(s,real_tail);
    feed(s,"abc\b\033[K");
    s=resize(s,32,48);p=elite_screen_cells(s);
    for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i) {
        if(p[i].codepoint!=expected[i]) {
            fprintf(stderr,"tail edit reflow cell=%u got=%x expected=%x\n",i,p[i].codepoint,expected[i]);
            assert(p[i].codepoint==expected[i]);
        }
    }
    assert(p[48+5].codepoint=='a'&&p[48+6].codepoint=='b'&&p[48+7].codepoint==' ');
    pos(s,1,7);
    elite_screen_destroy(s);
    /* Horizontal editing, replacing an existing complete glyph and EL
       must preserve the earlier logical line at several zoom widths. */
    for(unsigned narrow=11;narrow<=20;++narrow) {
        s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
        s=resize(s,9,narrow);feed(s,"\r");feed(s,real_tail);
        feed(s,"abc\033[2DX\033[C\b\033[K");
        s=resize(s,32,48);p=elite_screen_cells(s);
        for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i)
            assert(p[i].codepoint==expected[i]);
        assert(p[53].codepoint=='a'&&p[54].codepoint=='X'&&p[55].codepoint==' ');
        pos(s,1,7);
        elite_screen_destroy(s);
    }
    /* Bracketed paste does not make explicit vertical cursor addressing
       a sequential transcript, including when followed by tail edits. */
    s=elite_screen_create(4,8);assert(s);
    feed(s,"\033[?2004hABCDEFGH\033[1;2HZ\b\033[K");
    s=resize(s,4,4);row(s,0,"A   ");pos(s,0,1);
    elite_screen_destroy(s);
    /* A read-only cursor excursion on a live primary screen must not
       destroy completed logical lines when the cursor returns to its
       original position before a narrow/wide resize. */
    s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
    feed(s,"\033[A\033[B");
    s=resize(s,9,14);feed(s,"\r");feed(s,real_tail);
    s=resize(s,32,48);feed(s,"\r");feed(s,real_tail);
    p=elite_screen_cells(s);
    for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i) {
        if(p[i].codepoint!=expected[i]) {
            fprintf(stderr,"cursor excursion reflow cell=%u got=%x expected=%x rowinfo=%u\n",
                    i,p[i].codepoint,expected[i],elite_screen_row_info(s,0));
            assert(p[i].codepoint==expected[i]);
        }
    }
    pos(s,1,5);
    elite_screen_destroy(s);
    /* Fragmentation of control sequences must not change the decision. */
    const char *excursion="\033[A\033[B";
    for(size_t split=0;split<=strlen(excursion);++split) {
        s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
        elite_screen_feed(s,(const uint8_t *)excursion,split);
        feed(s,excursion+split);
        s=resize(s,9,14);feed(s,"\r");feed(s,real_tail);
        s=resize(s,32,48);feed(s,"\r");feed(s,real_tail);
        p=elite_screen_cells(s);
        for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i)
            assert(p[i].codepoint==expected[i]);
        pos(s,1,5);
        elite_screen_destroy(s);
    }
    /* An edit on an older row is NOT a pure excursion. Its fixed-grid
       semantics must remain conservative, including after returning. */
    s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
    feed(s,"\033[AX\033[B");
    assert(elite_screen_row_info(s,0)==48);
    s=resize(s,9,14);s=resize(s,32,48);
    assert(elite_screen_row_info(s,0)==48);
    elite_screen_destroy(s);
    /* A resize in the middle of an excursion remaps the cursor;
       movement alone cannot revoke the logical metadata of intact text. */
    s=elite_screen_create(32,48);assert(s);feed(s,real_prompt);
    feed(s,"\033[A");s=resize(s,9,14);feed(s,"\033[B");
    assert(contains_logical(s,expected,sizeof(expected)/sizeof(expected[0])));
    s=resize(s,32,48);
    assert(contains_logical(s,expected,sizeof(expected)/sizeof(expected[0])));
    elite_screen_destroy(s);
    /* Readline writes a placeholder space after the right margin and
       returns to column zero before echoing the next typed character. */
    s=elite_screen_create(46,90);assert(s);
    const char *long_prompt="\033[?2004h╭─ Terminal Elite ◆ /home/elite14audit\r\r\n╰─ ⟫ ";
    const char *command_prefix="echo E182_ZOOM_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz_98765";
    const char *output="E182_ZOOM_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz_9876543210_FIM";
    feed(s,long_prompt);
    feed(s,command_prefix);
    feed(s," \r43210_FIM\r\n\033[?2004l\r");
    feed(s,output);
    feed(s,"\r\n");
    feed(s,long_prompt);
    const unsigned physical_widths[]={86,72,66,54,44,32,28,23,20,16,14,16,18,23,25,30,37,52,70,90};
    for(size_t i=0;i<sizeof(physical_widths)/sizeof(physical_widths[0]);++i) {
        unsigned cols=physical_widths[i];
        s=resize(s,10+cols/2,cols);
        feed(s,"\r\033[K\r╰─ ⟫ ");
    }
    p=elite_screen_cells(s);
    for(size_t i=0;output[i];++i) assert(p[3*90+i].codepoint==(unsigned char)output[i]);
    for(size_t i=0;command_prefix[i];++i) assert(p[90+5+i].codepoint==(unsigned char)command_prefix[i]);
    const char *continued_command="43210_FIM";
    for(size_t i=0;continued_command[i];++i)
        assert(p[2*90+i].codepoint==(unsigned char)continued_command[i]);
    const char *directory="/home/elite14audit";
    for(size_t i=0;directory[i];++i) assert(p[4*90+20+i].codepoint==(unsigned char)directory[i]);
    pos(s,5,5);
    elite_screen_destroy(s);
    /* A progress indicator may clear its current physical line with EL2
       and return to column one with CHA while bracketed paste is off.
       Neither operation edits the earlier sequential transcript. */
    s=elite_screen_create(32,48);assert(s);
    feed(s,"E194_PREVIOUS_OUTPUT_0123456789_ABCDEFGHIJ\r\n"
           "\033[?2004lold progress\033[2K\033[1G"
           "new progress\033[2K\033[1Gcompleted\r\n");
    feed(s,long_prompt);
    s=resize(s,9,14);feed(s,"\r\033[K\r╰─ ⟫ ");
    s=resize(s,32,48);feed(s,"\r\033[K\r╰─ ⟫ ");
    p=elite_screen_cells(s);
    const char *e194_output="E194_PREVIOUS_OUTPUT_0123456789_ABCDEFGHIJ";
    for(size_t i=0;e194_output[i];++i) {
        if(p[i].codepoint!=(unsigned char)e194_output[i])
            fprintf(stderr,"E194 EL2/CHA cell=%zu got=%x expected=%x\n",i,p[i].codepoint,(unsigned char)e194_output[i]);
        assert(p[i].codepoint==(unsigned char)e194_output[i]);
    }
    assert(p[48].codepoint=='c'&&p[48+8].codepoint=='d');
    for(size_t i=0;directory[i];++i)
        assert(p[2*48+20+i].codepoint==(unsigned char)directory[i]);
    pos(s,3,5);
    elite_screen_destroy(s);
    /* Whole-line erase at the independent input tail must not restore
       old text after widening, including when the cursor was not at zero. */
    s=elite_screen_create(4,16);assert(s);
    feed(s,"123456789012345\r\n\033[?2004hdiscard\033[2K\rnew");
    s=resize(s,4,8);s=resize(s,4,16);
    row(s,0,"123456789012345 ");row(s,1,"new             ");pos(s,1,3);
    elite_screen_destroy(s);
    /* npm 10.9.9 display.js uses cursorTo(0) then clearLine(1).
       Node readline emits CSI 1G followed by CSI 0K, even with
       bracketed paste disabled. A nonempty spinner row must not
       poison the entire session's earlier transcript. */
    struct elite_screen *dc=elite_screen_create(32,88);
    struct elite_screen *shell=elite_screen_create(32,88);
    assert(dc&&shell);
    const char *dc_line="E197_DC_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz_FIM";
    const char *shell_line="E197_SHELL_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM";
    const uint32_t unicode_line[]={'E','1','9','7','_', 'e',0x301,0x754c,
        0x1f469,0x200d,0x1f4bb,0x1f1e7,0x1f1f7,'_','F','I','M'};
    for(unsigned i=0;i<36;++i)feed(dc,"prior output\r\n");
    feed(dc,dc_line);feed(dc,"\r\n");
    feed(dc,"E197_e\xcc\x81\xe7\x95\x8c"
            "\xf0\x9f\x91\xa9\xe2\x80\x8d\xf0\x9f\x92\xbb"
            "\xf0\x9f\x87\xa7\xf0\x9f\x87\xb7_FIM\r\n");
    feed(dc,"\033[?2004l\xe2\xa0\x8b");
    feed(shell,shell_line);feed(shell,"\r\n");feed(shell,long_prompt);
    const unsigned cycle_cols[]={76,56,38,24,14,10,14,24,38,56,76,88};
    for(unsigned cycle=0;cycle<4;++cycle) {
        for(unsigned step=0;step<sizeof(cycle_cols)/sizeof(cycle_cols[0]);++step) {
            unsigned cols=cycle_cols[step],rows=10+cols/4;
            /* Change only the selected session. Resize can arrive between
               the cursor move and erase, as well as between spinner frames. */
            feed(dc,"\033[1G");
            dc=resize(dc,rows,cols);
            feed(dc,"\033[0K\xe2\xa0\x99");
            if(!contains_ascii(dc,dc_line)) {
                fprintf(stderr,"E197 npm session lost line cycle=%u cols=%u\n",cycle,cols);
                assert(contains_ascii(dc,dc_line));
            }
            assert(contains_logical(dc,unicode_line,sizeof(unicode_line)/sizeof(unicode_line[0])));
            assert(contains_ascii(shell,shell_line));
            assert(!contains_ascii(dc,shell_line));
            shell=resize(shell,rows,cols);
            feed(shell,"\r\033[K\r╰─ ⟫ ");
            assert(contains_ascii(shell,shell_line));
            assert(!contains_ascii(shell,dc_line));
            assert(contains_ascii(dc,dc_line));
        }
    }
    elite_screen_destroy(dc);elite_screen_destroy(shell);
    /* A resize may occur after CR but before a redraw of a long input
       line. The cursor can map to an earlier physical row even though
       the whole transcript is sequential and fits in the new viewport.
       The text to its right and all earlier output must remain intact. */
    s=elite_screen_create(32,88);assert(s);
    const char *before_redraw="LONG_OUTPUT_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM";
    const char *pending_input="LONG_INPUT_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM";
    feed(s,before_redraw);feed(s,"\r\n\033[?2004h");
    feed(s,pending_input);feed(s,"\r");
    s=resize(s,18,14);
    if(!contains_ascii(s,before_redraw)||!contains_ascii(s,pending_input))
        fprintf(stderr,"LONG_TAIL_CR_RESIZE_LOSS old=88 new=14 cursor_on_earlier_row\n");
    assert(contains_ascii(s,before_redraw));assert(contains_ascii(s,pending_input));
    const unsigned interrupted_widths[]={24,10,40,14,88,16,32,88};
    for(unsigned cycle=0;cycle<4;++cycle) {
        for(unsigned i=0;i<sizeof(interrupted_widths)/sizeof(interrupted_widths[0]);++i) {
            s=resize(s,32,interrupted_widths[i]);
            assert(contains_ascii(s,before_redraw));
            assert(contains_ascii(s,pending_input));
        }
        pos(s,1,0);
    }
    elite_screen_destroy(s);
    /* The preserved tail can contain wide and composed Unicode, not just
       ASCII. A nonzero cursor within a long row must map back identically. */
    s=elite_screen_create(32,88);assert(s);
    for(unsigned i=0;i<35;++i)feed(s,"older history\r\n");
    feed(s,before_redraw);feed(s,"\r\n");
    feed(s,"\033[?2004hLONG_0123456789_e\xcc\x81\xe7\x95\x8c"
           "\xf0\x9f\x91\xa9\xe2\x80\x8d\xf0\x9f\x92\xbb"
           "\xf0\x9f\x87\xa7\xf0\x9f\x87\xb7_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM");
    const uint32_t input_unicode[]={'L','O','N','G','_', '0','1','2','3','4','5','6','7','8','9','_',
        'e',0x301,0x754c,0x1f469,0x200d,0x1f4bb,0x1f1e7,0x1f1f7,'_',
        'A','B','C','D','E','F','G','H','I','J','K','L','M','N','O','P','Q','R','S','T','U','V','W','X','Y','Z','_','F','I','M'};
    feed(s,"\r\033[7C");
    for(unsigned cycle=0;cycle<3;++cycle) {
        for(unsigned i=0;i<sizeof(interrupted_widths)/sizeof(interrupted_widths[0]);++i) {
            s=resize(s,32,interrupted_widths[i]);
            assert(contains_ascii(s,before_redraw));
            assert(contains_logical(s,input_unicode,sizeof(input_unicode)/sizeof(input_unicode[0])));
            assert(contains_ascii(s,"older history"));
        }
        pos(s,31,7);
    }
    elite_screen_destroy(s);
    /* Reflow belongs to a transcript, not to the current screen mode.
       A full-screen application can use a physical grid while the saved
       primary buffer and its completed history retain logical text. */
    s=elite_screen_create(4,40);assert(s);
    const char *sealed="SEALED_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM";
    const char *active="PRIMARY_ABCDEFGHIJKLMNOPQRSTUVWXYZ_END";
    feed(s,sealed);feed(s,"\r\nolder\r\nmore\r\nlast\r\n");
    feed(s,active);
    assert(elite_screen_history_count(s)>0);
    feed(s,"\033[?1049hFULL_SCREEN\033[2;1HFIXED");
    s=resize(s,8,14);
    row(s,0,"FULL_SCREEN   ");row(s,1,"FIXED         ");
    assert(!elite_screen_history_count(s));
    s=resize(s,8,40);
    row(s,0,"FULL_SCREEN                             ");
    feed(s,"\033[?1049l");
    assert(contains_ascii(s,sealed));
    assert(contains_ascii(s,active));
    elite_screen_destroy(s);

    /* A physical edit in the active viewport must not change the layout
       policy of the sealed logical history. The edited grid still uses
       physical coordinates and its own independent resize policy. */
    s=elite_screen_create(3,40);assert(s);
    feed(s,sealed);feed(s,"\r\none\r\ntwo\r\n");
    assert(elite_screen_history_count(s)==1);
    feed(s,"\033[1;1HX");
    s=resize(s,3,14);
    row(s,0,"Xne           ");
    s=resize(s,3,40);
    assert(contains_ascii(s,sealed));
    elite_screen_destroy(s);

    /* A primary-buffer addressed edit is a local grid operation, not a
       permanent loss of the layout policy of every other logical line. */
    s=elite_screen_create(32,88);assert(s);
    const char *before_grid="BEFORE_GRID_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM";
    const char *after_grid="AFTER_GRID_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM";
    feed(s,before_grid);feed(s,"\r\n");
    feed(s,"\033[2;1HGRID_ROW\033[2;1HX\r\n");
    feed(s,after_grid);feed(s,"\r\n");
    feed(s,"prompt> ");
    for(unsigned cycle=0;cycle<100;++cycle) {
        const unsigned w[]={66,40,24,14,10,14,24,40,66,88};
        for(unsigned i=0;i<sizeof(w)/sizeof(w[0]);++i) {
            s=resize(s,32,w[i]);
            if(!contains_ascii(s,before_grid)||!contains_ascii(s,after_grid))
                fprintf(stderr,"MIXED_PRIMARY_REFLOW_LOSS cycle=%u cols=%u\n",cycle,w[i]);
            assert(contains_ascii(s,before_grid));
            assert(contains_ascii(s,after_grid));
            assert(contains_ascii(s,"prompt> "));
        }
    }
    elite_screen_destroy(s);
    puts("MIXED_PRIMARY_1000_RESIZES_OK");

    /* At maximum zoom there may be only one text row above the APT
     * footer. Its scrollback must still retain complete logical lines. */
    s=elite_screen_create(2,24);assert(s);
    const char *unpacked="Unpacking figlet (2.2.5-3+b2) ...";
    const uint32_t updated[]={'S','e','t','t','i','n','g',' ','u','p',' ',
        'e',0x301,' ',0x754c,' ','A','B','C','D','E','F','G','H','I','J','K'};
    feed(s,"\n\0337\033[0;1r\0338\033[1A\0337\033[2;0fProgress\0338");
    assert(elite_screen_resize_barrier(s));
    feed(s,unpacked);feed(s,"\r\n");
    feed(s,"\n\0337\033[0;1r\0338\033[1A\0337\033[2;0fProgress\0338");
    assert(elite_screen_resize_barrier(s));
    feed(s,"\033[32mSetting up e\xcc\x81 \xe7\x95\x8c ABCDEFGHIJK\033[0m\r\n");
    feed(s,"\r\n\0337\033[0;2r\0338\033[1A\033[J");
    assert(!elite_screen_resize_barrier(s));
    feed(s,"prompt> ");
    const unsigned footer_widths[]={10,44,14,88,24};
    for(unsigned cycle=0;cycle<400;++cycle) {
        for(unsigned i=0;i<sizeof(footer_widths)/sizeof(footer_widths[0]);++i) {
            s=resize(s,2+i,footer_widths[i]);
            assert(contains_ascii(s,unpacked));
            assert(contains_logical(s,updated,sizeof(updated)/sizeof(updated[0])));
            assert(contains_ascii(s,"prompt> "));
        }
    }
    elite_screen_destroy(s);
    puts("APT_TWO_ROW_FOOTER_2000_RESIZES_OK");

    puts("Reflow: shrink/grow, history restoration, cursor, hard breaks, printed spaces, wide and combining glyphs, addressed/alternate fallback passed.");
}

