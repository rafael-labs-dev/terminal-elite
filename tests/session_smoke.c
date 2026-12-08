#define _POSIX_C_SOURCE 200809L
#include "../native/elite_session.h"

#include <assert.h>
#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <sys/wait.h>
#include <time.h>

/* Real Bash/Readline on an owned PTY. No user startup files or history.
 * Check the whole prompt and soft wrap across actual SIGWINCH events. */
static void drain(struct elite_session *s) {
    unsigned idle=0;
    for(unsigned i=0;i<100 && idle<3;++i) {
        enum elite_session_event e=elite_session_poll(s,20);
        assert(e==ELITE_SESSION_IDLE||e==ELITE_SESSION_OUTPUT);
        idle=e==ELITE_SESSION_IDLE?idle+1:0;
    }
    assert(idle==3);
}
#define PROMPT_HEADER "\033[96m╭─ \033[1;97mTerminal Elite \033[96m◆ \033[94m/root\033[0m"
#define PROMPT_INPUT "\033[96m╰─ ⟫\033[0m "
#define READLINE_ERASE "\r\033[K\r"

enum { PROMPT_TEST_COLUMNS = 48 };
static const unsigned zoom_widths[] = {40,32,24,18,14,10,14,18,24,32,40,48};

static void check_prompt_row(const struct elite_screen *screen, unsigned row,
                             const uint32_t *text, size_t length) {
    const struct elite_cell *cells = elite_screen_cells(screen) + row * PROMPT_TEST_COLUMNS;
    for (size_t col = 0; col < PROMPT_TEST_COLUMNS; ++col) {
        uint32_t expected = col < length ? text[col] : ' ';
        if (cells[col].codepoint != expected || cells[col].written != (col < length)) {
            fprintf(stderr, "prompt row=%u col=%zu codepoint=%x expected=%x written=%u\n",
                    row, col, cells[col].codepoint, expected, cells[col].written);
            assert(cells[col].codepoint == expected && cells[col].written == (col < length));
        }
    }
}

static void check_prompt(const struct elite_screen *screen, unsigned rows, unsigned input_row) {
    static const uint32_t header[] = {0x256d,0x2500,' ','T','e','r','m','i','n','a','l',' ',
        'E','l','i','t','e',' ',0x25c6,' ','/','r','o','o','t'};
    static const uint32_t input[] = {0x2570,0x2500,' ',0x27eb,' '};
    unsigned actual_rows, cols, row, col;
    elite_screen_dimensions(screen, &actual_rows, &cols);
    assert(actual_rows == rows && cols == PROMPT_TEST_COLUMNS);
    assert(elite_screen_history_count(screen) == 0);
    for (unsigned i = 0; i < input_row; ++i)
        check_prompt_row(screen, i, header, sizeof(header) / sizeof(header[0]));
    check_prompt_row(screen, input_row, input, sizeof(input) / sizeof(input[0]));
    for (unsigned i = input_row + 1; i < rows; ++i)
        check_prompt_row(screen, i, NULL, 0);
    elite_screen_cursor(screen, &row, &col);
    if (row != input_row || col != 5)
        fprintf(stderr, "prompt cursor=%u,%u expected=%u,5\n", row, col, input_row);
    assert(row == input_row && col == 5);
}

static void wait_for_redraw(struct elite_session *session, uint64_t previous_bytes) {
    for (unsigned i = 0; i < 20; ++i) {
        enum elite_session_event event = elite_session_poll(session, 20);
        assert(event == ELITE_SESSION_IDLE || event == ELITE_SESSION_OUTPUT);
        if (elite_session_geometry(session).output_bytes > previous_bytes) {
            drain(session);
            return;
        }
    }
    fprintf(stderr, "Bash did not redraw after SIGWINCH\n");
    assert(elite_session_geometry(session).output_bytes > previous_bytes);
}

static void bash_zoom(void) {
    char *const args[] = {"bash","--noprofile","--norc","-i",NULL};
    /* The header is stable output. Readline owns the colored input line and
     * redraws it on real SIGWINCHs. The multiline redraw is replayed below. */
    char *const env[] = {"PATH=/usr/bin:/bin","HOME=/","HISTFILE=/dev/null","INPUTRC=/dev/null",
        "LANG=C.UTF-8","TERM=xterm-256color","COLORTERM=truecolor",
        "PROMPT_COMMAND=unset PROMPT_COMMAND; printf '%s\\n' '" PROMPT_HEADER "'",
        "PS1=\\[\\e[96m\\]╰─ ⟫\\[\\e[0m\\] ",NULL};
    struct elite_session *s = elite_session_start("/bin/bash",args,env,"/",24,80);
    assert(s);
    drain(s);
    uint64_t bytes = elite_session_geometry(s).output_bytes;
    assert(elite_session_resize(s,32,48) == 0);
    wait_for_redraw(s, bytes);
    check_prompt(elite_session_screen(s), 32, 1);
    for (unsigned cycle = 0; cycle < 2; ++cycle) {
        for (unsigned i = 0; i < sizeof(zoom_widths) / sizeof(zoom_widths[0]); ++i) {
            unsigned cols = zoom_widths[i];
            bytes = elite_session_geometry(s).output_bytes;
            assert(elite_session_resize(s,9 + cols / 2,cols) == 0);
            if (cycle == 0) {
                wait_for_redraw(s, bytes);
            } else {
                enum elite_session_event event = elite_session_poll(s,0);
                assert(event == ELITE_SESSION_IDLE || event == ELITE_SESSION_OUTPUT);
            }
        }
        drain(s);
        check_prompt(elite_session_screen(s), 33, 1);
    }
    elite_session_destroy(s);
    puts("Bash PTY zoom: complete transcript and exact cursor verified.");
}

static void feed_prompt(struct elite_screen *screen, const char *bytes) {
    elite_screen_feed(screen, (const uint8_t *)bytes, strlen(bytes));
}

static struct elite_screen *resize_prompt(struct elite_screen *screen, unsigned rows,
                                         unsigned cols) {
    struct elite_screen *next = elite_screen_resize_copy(screen, rows, cols);
    assert(next);
    elite_screen_destroy(screen);
    return next;
}

static struct elite_screen *replay_bash_zoom(bool full_redraw) {
    struct elite_screen *screen = elite_screen_create(24, 80);
    assert(screen);
    feed_prompt(screen, "\033[?2004h" PROMPT_HEADER "\r\r\n" PROMPT_INPUT);
    screen = resize_prompt(screen, 32, 48);
    feed_prompt(screen, READLINE_ERASE PROMPT_INPUT);
    for (unsigned cycle = 0; cycle < 2; ++cycle) {
        for (unsigned i = 0; i < sizeof(zoom_widths) / sizeof(zoom_widths[0]); ++i) {
            unsigned cols = zoom_widths[i];
            screen = resize_prompt(screen, 9 + cols / 2, cols);
            if (cycle == 0 || i == 2 || cols == 48)
                feed_prompt(screen, READLINE_ERASE PROMPT_INPUT);
            if (cycle == 1 && cols == 10)
                feed_prompt(screen, full_redraw ? READLINE_ERASE PROMPT_HEADER "\r\r\n" PROMPT_INPUT
                                                : READLINE_ERASE PROMPT_INPUT);
        }
    }
    return screen;
}

static void compare_prompt_rows(const struct elite_screen *a, unsigned row_a,
                                const struct elite_screen *b, unsigned row_b) {
    const struct elite_cell *left = elite_screen_cells(a) + row_a * PROMPT_TEST_COLUMNS;
    const struct elite_cell *right = elite_screen_cells(b) + row_b * PROMPT_TEST_COLUMNS;
    assert(elite_screen_row_info(a, row_a) == elite_screen_row_info(b, row_b));
    for (unsigned col = 0; col < PROMPT_TEST_COLUMNS; ++col) {
        const struct elite_cell *x = left + col, *y = right + col;
        assert(x->codepoint == y->codepoint && x->width == y->width && x->written == y->written);
        assert(x->foreground == y->foreground && x->background == y->background &&
               x->attributes == y->attributes);
        assert(x->mark_count == y->mark_count &&
               memcmp(x->marks, y->marks, x->mark_count * sizeof(x->marks[0])) == 0);
    }
}

/* At 10 columns Readline can send either the input line or the full prompt.
 * Replay the observed bytes and verify both exact layouts independently. */
static void readline_prompt_replay(void) {
    struct elite_screen *line = replay_bash_zoom(false);
    struct elite_screen *full = replay_bash_zoom(true);
    check_prompt(line, 33, 1);
    check_prompt(full, 33, 2);
    compare_prompt_rows(line, 0, full, 0);
    compare_prompt_rows(line, 0, full, 1);
    compare_prompt_rows(line, 1, full, 2);
    elite_screen_destroy(full);
    elite_screen_destroy(line);
    puts("Readline replay: tail-only cursor 1,5; full redraw cursor 2,5; cells and row metadata verified.");
}

/* Two independent real PTYs: one redraws progress like npm, the
 * other holds a different transcript. Selection changes must never
 * resize or overwrite the inactive session. */
static void assert_dimensions(struct elite_session *s,unsigned rows,unsigned cols) {
    unsigned r,c;elite_screen_dimensions(elite_session_screen(s),&r,&c);
    assert(r==rows&&c==cols);
}
static void assert_first_line(struct elite_session *s,const char *expected) {
    const struct elite_screen *screen=elite_session_screen(s);
    unsigned cols;elite_screen_dimensions(screen,NULL,&cols);
    const struct elite_cell *cells=elite_screen_cells(screen);
    assert(strlen(expected)<=cols);
    for(size_t i=0;expected[i];++i)assert(cells[i].codepoint==(unsigned char)expected[i]);
}
/* Keep the guest and its screen on one geometry while an application
 * owns a temporary bottom progress row. Requests during that transaction
 * coalesce; only the last requested size is committed on release. */
static void progress_resize_transaction(void) {
    char *const env[]={"PATH=/usr/bin:/bin","TERM=xterm-256color",NULL};
    char *const args[]={"sh","-c",
        "stty -echo; printf 'BEFORE_PROGRESS_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM\\n\\n\\n'; "
        "printf '\\0337'; IFS= read -r v; "
        "printf '\\033[0;15r\\0338\\033[1A'; "
        "printf '\\0337\\033[16;1fPROGRESS\\0338'; "
        "IFS= read -r v; "
        "printf '\\n\\0337\\033[0;15r\\0338\\033[1A'; "
        "printf '\\0337\\033[16;1fPROGRESS\\0338'; "
        "printf 'Unpacking figlet with a full package description\\n'; "
        "IFS= read -r v; "
        "printf '\\n'; "
        "printf '\\0337\\033[0;16r\\0338\\033[1A\\033[J'; "
        "printf 'AFTER_PROGRESS_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM\\n'; "
        "IFS= read -r v; printf 'KERNEL_SIZE='; stty size; "
        "IFS= read -r v",NULL};
    struct elite_session *s=elite_session_start("/bin/sh",args,env,"/",16,88);
    assert(s);drain(s);
    assert(elite_session_resize(s,0,14)==-1&&errno==EINVAL);
    /* The save and margin commands can arrive in different PTY reads. */
    assert(elite_session_resize(s,8,14)==0);
    assert_dimensions(s,16,88);
    assert(elite_session_write(s,"\n",1)==1);drain(s);

    assert(elite_session_resize(s,8,14)==0);
    assert_dimensions(s,16,88);
    assert(elite_session_write(s,"\n",1)==1);drain(s);
    assert(elite_session_resize(s,12,48)==0);
    assert_dimensions(s,16,88);
    assert(elite_session_resize(s,32,88)==0);
    assert_dimensions(s,16,88);
    assert(elite_session_write(s,"\n",1)==1);
    drain(s);assert_dimensions(s,32,88);
    assert(elite_session_write(s,"\n",1)==1);drain(s);
    const struct elite_screen *screen=elite_session_screen(s);
    unsigned rows,cols;elite_screen_dimensions(screen,&rows,&cols);
    const struct elite_cell *cells=elite_screen_cells(screen);
    const char *want="KERNEL_SIZE=32 88";
    bool found=false;
    for(unsigned r=0;r<rows;++r) {
        bool equal=true;
        for(unsigned c=0;want[c];++c)
            if(cells[(size_t)r*cols+c].codepoint!=(unsigned char)want[c])equal=false;
        if(equal)found=true;
    }
    assert(found);
    elite_session_destroy(s);
    puts("PROGRESS_PTY_RESIZE_TRANSACTION_OK");
}

/* A save followed by an unrelated query must release the tentative
 * reservation, even if the application produces no further output. */
static void unrelated_cursor_save(void) {
    char *const env[]={"PATH=/usr/bin:/bin",NULL};
    char *const args[]={"sh","-c","stty -echo; printf 'prompt line\n\n\0337'; "
        "read answer; printf '\033[5n'; read answer",NULL};
    struct elite_session *s=elite_session_start("/bin/sh",args,env,"/",16,88);
    assert(s);drain(s);
    assert(elite_session_resize(s,8,44)==0);
    assert_dimensions(s,16,88);
    assert(elite_session_write(s,"\n",1)==1);drain(s);
    assert_dimensions(s,8,44);
    assert_first_line(s,"prompt line");
    elite_session_destroy(s);
}

/* A standalone DECSC is complete even when the guest never writes
 * another byte. A quiet PTY must still wake the client with a new frame. */
static void idle_cursor_save(void) {
    char *const env[]={"PATH=/usr/bin:/bin",NULL};
    char *const args[]={"sh","-c","stty -echo; printf 'prefix_ABCDEFGHIJKLMNOPQRSTUVWXYZ\n\n\0337'; "
        "read answer; printf '\0338RESTORED\n'; read answer",NULL};
    struct elite_session *s=elite_session_start("/bin/sh",args,env,"/",16,88);
    assert(s);drain(s);
    struct timespec start,end;
    assert(clock_gettime(CLOCK_MONOTONIC,&start)==0);
    assert(elite_session_resize(s,5,12)==0);
    assert_dimensions(s,16,88);
    assert(elite_session_resize(s,6,10)==0);
    assert(elite_session_poll(s,1000)==ELITE_SESSION_OUTPUT);
    assert(clock_gettime(CLOCK_MONOTONIC,&end)==0);
    long elapsed_ms=(end.tv_sec-start.tv_sec)*1000+(end.tv_nsec-start.tv_nsec)/1000000;
    assert(elapsed_ms>=0 && elapsed_ms<750);
    assert_dimensions(s,6,10);
    unsigned row,col;
    elite_screen_cursor(elite_session_screen(s),&row,&col);
    assert(row==5 && col==0);
    assert(elite_session_resize(s,16,88)==0);
    assert(elite_session_write(s,"\n",1)==1);drain(s);
    assert(elite_session_resize(s,16,88)==0);
    assert_first_line(s,"prefix_ABCDEFGHIJKLMNOPQRSTUVWXYZ");
    const struct elite_cell *cells=elite_screen_cells(elite_session_screen(s));
    assert(cells[2*88].codepoint=='R' && cells[2*88+7].codepoint=='D');
    elite_session_destroy(s);
    printf("IDLE_CURSOR_SAVE_RESIZE_OK elapsed_ms=%ld\n",elapsed_ms);
}

/* At CR the cursor precedes all 29 cells. Shrinking to two ten-cell
 * rows would put it above the viewport. Keep the original geometry until
 * the child commits the line and then apply the latest height request. */
static void pending_overwrite_zoom(void) {
    char *const env[]={"PATH=/usr/bin:/bin",NULL};
    char *const args[]={"sh","-c","stty -echo; printf 'Reading package lists... 100%%\\r'; "
        "read answer; printf 'Reading package lists... Done\\n'; read answer",NULL};
    struct elite_session *s=elite_session_start("/bin/sh",args,env,"/",8,44);
    assert(s);drain(s);
    assert(elite_session_resize(s,2,10)==0);assert_dimensions(s,8,44);
    assert(elite_session_write(s,"\n",1)==1);drain(s);assert_dimensions(s,2,10);
    assert(elite_session_resize(s,8,44)==0);
    assert_first_line(s,"Reading package lists... Done");
    elite_session_destroy(s);
}

/* A cursor excursion can disable linear-tail editing without invalidating
 * the logical rows. Keep the committed PTY geometry until the cursor can
 * fit in the requested viewport; never crop completed text as a fallback. */
static bool transcript_contains(struct elite_session *s,const char *marker) {
    const struct elite_screen *screen=elite_session_screen(s);
    unsigned rows,cols;elite_screen_dimensions(screen,&rows,&cols);
    size_t history=elite_screen_history_count(screen),matched=0,n=strlen(marker);
    for(size_t r=0;r<history+rows;++r) {
        const struct elite_cell *cells=r<history?elite_screen_history_row(screen,r):
            elite_screen_cells(screen)+(r-history)*cols;
        unsigned info=r<history?elite_screen_history_row_info(screen,r):
            elite_screen_row_info(screen,(unsigned)(r-history));
        for(unsigned c=0;c<(info&1023U);++c) {
            if(!cells[c].width)continue;
            if(cells[c].codepoint==(unsigned char)marker[matched])++matched;
            else matched=cells[c].codepoint==(unsigned char)marker[0]?1:0;
            if(matched==n)return true;
        }
        if(!(info&1024U))matched=0;
    }
    return false;
}
static void cursor_excursion_preserves_text(void) {
    const char *before="BEFORE_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM";
    const char *tail="TAIL_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM";
    const char *after="AFTER_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM";
    const unsigned widths[]={10,14,24};
    char *const env[]={"PATH=/usr/bin:/bin","TERM=xterm-256color",NULL};
    char *const args[]={"sh","-c",
        "stty -echo; printf 'BEFORE_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM\\r\\nTAIL_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM\\033[1A\\r'; "
        "read answer; printf '\\033[1B\\r\\nAFTER_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM\\r\\n'; read answer",NULL};
    for(size_t i=0;i<sizeof(widths)/sizeof(widths[0]);++i) {
        struct elite_session *s=elite_session_start("/bin/sh",args,env,"/",17,88);
        assert(s);drain(s);
        unsigned row,col;elite_screen_cursor(elite_session_screen(s),&row,&col);
        assert(row==0&&col==0);
        assert(transcript_contains(s,before)&&transcript_contains(s,tail));
        assert(elite_session_resize(s,2,widths[i])==0);
        assert_dimensions(s,17,88);
        /* Cancelling an unsafe request must leave the transcript untouched. */
        assert(elite_session_resize(s,17,88)==0);drain(s);
        assert_dimensions(s,17,88);
        assert(transcript_contains(s,before)&&transcript_contains(s,tail));
        assert(elite_session_resize(s,2,widths[i])==0);drain(s);
        assert_dimensions(s,17,88);
        assert(elite_session_write(s,"\n",1)==1);drain(s);
        assert_dimensions(s,2,widths[i]);
        assert(elite_session_resize(s,17,88)==0);drain(s);
        assert_dimensions(s,17,88);
        assert(transcript_contains(s,before)&&transcript_contains(s,tail)&&transcript_contains(s,after));
        elite_session_destroy(s);
    }
    puts("CURSOR_EXCURSION_TRANSCRIPT_PRESERVED");
}

static void two_session_zoom(void) {
    char *const env[]={"PATH=/usr/bin:/bin","LANG=C.UTF-8","TERM=xterm-256color",NULL};
    char *const a[]={"sh","-c","stty -echo; printf 'E197_PTY_A_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM\\n\\342\\240\\213'; "
        "while IFS= read -r value; do printf '\\033[1G\\033[0K\\342\\240\\231'; done",NULL};
    char *const b[]={"sh","-c","stty -echo; printf 'E197_PTY_B_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM\\nready'; "
        "while IFS= read -r value; do :; done",NULL};
    struct elite_session *x=elite_session_start("/bin/sh",a,env,"/",32,88);
    struct elite_session *y=elite_session_start("/bin/sh",b,env,"/",32,88);
    assert(x&&y);drain(x);drain(y);
    const unsigned widths[]={76,40,20,10,20,40,76,88};
    unsigned prev_rows=32,prev_cols=88;
    for(unsigned cycle=0;cycle<2;++cycle) {
        for(unsigned i=0;i<sizeof(widths)/sizeof(widths[0]);++i) {
            unsigned cols=widths[i],rows=10+cols/4;
            assert(elite_session_write(x,"\n",1)==1);drain(x);
            assert(elite_session_resize(x,rows,cols)==0);
            assert_dimensions(x,rows,cols);
            assert_dimensions(y,prev_rows,prev_cols);
            assert(elite_session_resize(y,rows,cols)==0);
            assert_dimensions(y,rows,cols);
            assert_dimensions(x,rows,cols);
            prev_rows=rows;prev_cols=cols;
        }
        assert_first_line(x,"E197_PTY_A_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM");
        assert_first_line(y,"E197_PTY_B_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM");
    }
    elite_session_destroy(x);elite_session_destroy(y);
    puts("E197_TWO_REAL_PTY_ZOOM_ISOLATION_OK");
}

/* E199: start new shells while the viewport is at different zoom
 * levels, with older PTYs still active. Model binding at the current
 * geometry before the first poll, then rapid layout/zoom changes. */
static void check_e199_prompt(struct elite_session *s,unsigned slot,unsigned step) {
    const struct elite_screen *screen=elite_session_screen(s);
    unsigned cols;elite_screen_dimensions(screen,NULL,&cols);
    const struct elite_cell *cells=elite_screen_cells(screen);
    const uint32_t expected[]={0x256d,0x2500,' ','T','e','r','m','i','n','a','l',' ',
        'E','l','i','t','e',' ',0x25c6,' ','/','h','o','m','e','/','e','l','i','t','e','1','4','a','u','d','i','t'};
    for(unsigned i=0;i<sizeof(expected)/sizeof(expected[0]);++i) {
        if(cells[i].codepoint!=expected[i]) {
            fprintf(stderr,"E199 slot=%u step=%u cols=%u cell=%u got=%x expected=%x rowinfo=%u\n",
                slot,step,cols,i,cells[i].codepoint,expected[i],elite_screen_row_info(screen,0));
            assert(cells[i].codepoint==expected[i]);
        }
    }
}
static void four_shell_lifecycle_zoom(void) {
    char *const args[]={"bash","--noprofile","--norc","-i",NULL};
    char *const env[]={"PATH=/usr/bin:/bin","HOME=/","HISTFILE=/dev/null",
        "LANG=C.UTF-8","TERM=xterm-256color","COLORTERM=truecolor",
        "PS1=\\[\\e[96m\\]╭─ \\[\\e[1;97m\\]Terminal Elite \\[\\e[96m\\]◆ \\[\\e[94m\\]/home/elite14audit\\[\\e[0m\\]\\n\\[\\e[96m\\]╰─ ⟫\\[\\e[0m\\] ",NULL};
    struct elite_session *s[4]={0};
    const unsigned start_cols[]={88,66,14,10};
    for(unsigned i=0;i<4;++i) {
        s[i]=elite_session_start("/bin/bash",args,env,"/",24,80);
        assert(s[i]);
        /* The original Android factory starts at 24x80. A just-bound view
         * can request a new width before Bash has emitted its first prompt. */
        assert(elite_session_resize(s[i],(start_cols[i]*3)/10,start_cols[i])==0);
        drain(s[i]);
        assert(elite_session_resize(s[i],32,88)==0);drain(s[i]);
        check_e199_prompt(s[i],i+1,0);
    }
    const unsigned widths[]={66,40,20,14,10,14,20,40,66,88};
    for(unsigned step=0;step<sizeof(widths)/sizeof(widths[0]);++step) {
        unsigned cols=widths[step],rows=(cols*3)/10;
        for(unsigned i=0;i<4;++i) {
            assert(elite_session_resize(s[i],rows,cols)==0);
            enum elite_session_event e=elite_session_poll(s[i],0);
            assert(e==ELITE_SESSION_IDLE||e==ELITE_SESSION_OUTPUT);
        }
    }
    for(unsigned i=0;i<4;++i) {drain(s[i]);check_e199_prompt(s[i],i+1,1);}
    for(int i=3;i>=2;--i)elite_session_destroy(s[i]);
    for(int i=1;i>=0;--i) {
        for(unsigned step=0;step<sizeof(widths)/sizeof(widths[0]);++step) {
            unsigned cols=widths[step];
            assert(elite_session_resize(s[i],(cols*3)/10,cols)==0);
            drain(s[i]);
        }
        check_e199_prompt(s[i],(unsigned)i+1,2);
        elite_session_destroy(s[i]);
    }
    puts("E199_FOUR_BASH_PTY_LIFECYCLE_OK");
}

int main(void) {
    char *const env[] = {"PATH=/usr/bin:/bin", "TERM=xterm", NULL};
    char *const args[] = {
        "sh", "-c",
        "IFS= read -r value; printf '\\033[2J\\033[H\\033[32m%s\\033[0m' \"$value\"; exit 7",
        NULL
    };

    assert(elite_session_poll(NULL, 0) == ELITE_SESSION_ERROR && errno == EINVAL);
    assert(elite_session_write(NULL, "x", 1) == -1 && errno == EINVAL);
    assert(elite_session_resize(NULL, 4, 40) == -1 && errno == EINVAL);
    assert(elite_session_reap(NULL, NULL) == -1 && errno == EINVAL);
    assert(!elite_session_screen(NULL));
    assert(!elite_session_start("/missing-elite-shell", args, env, "/", 4, 40));
    assert(errno == ENOENT);
    struct elite_session *session = elite_session_start("/bin/sh", args, env, "/", 4, 40);
    assert(session);
    assert(elite_session_poll(session, -2) == ELITE_SESSION_ERROR && errno == EINVAL);
    assert(elite_session_write(session, NULL, 1) == -1 && errno == EINVAL);
    assert(elite_session_write(session, NULL, 0) == 0);
    const struct elite_screen *initial = elite_session_screen(session);
    assert(elite_session_resize(session, 4, 40) == 0 && initial == elite_session_screen(session));
    assert(elite_session_poll(session, 0) == ELITE_SESSION_IDLE);
    assert(elite_session_write(session, "Elite\n", 6) == 6);

    enum elite_session_event event = ELITE_SESSION_IDLE;
    for (int i = 0; i < 20 && event != ELITE_SESSION_EOF; i++) {
        event = elite_session_poll(session, 100);
        assert(event != ELITE_SESSION_ERROR);
    }
    assert(event == ELITE_SESSION_EOF);
    const struct elite_cell *cells = elite_screen_cells(elite_session_screen(session));
    const char word[] = "Elite";
    for (size_t i = 0; i < sizeof(word) - 1; i++)
        assert(cells[i].codepoint == (uint32_t)word[i] && cells[i].foreground == 2);

    int status;
    int exited = 0;
    for (int i = 0; i < 100 && !exited; i++) {
        exited = elite_session_reap(session, &status);
        assert(exited >= 0);
        if (!exited) {
            struct timespec delay = {.tv_nsec = 10000000};
            nanosleep(&delay, NULL);
        }
    }
    assert(exited == 1 && WIFEXITED(status) && WEXITSTATUS(status) == 7);
    assert(elite_session_reap(session, &status) == 1 && WEXITSTATUS(status) == 7);
    assert(elite_session_write(session, "x", 1) == -1 && errno == EPIPE);
    elite_session_destroy(session);

    session = elite_session_start("/bin/sh", args, env, "/", 4, 40);
    assert(session);
    elite_session_destroy(session);
    char *const resize_args[] = {"sh", "-c",
        "IFS= read -r value; printf '\\033[2J\\033[H'; stty size", NULL};
    session = elite_session_start("/bin/sh", resize_args, env, "/", 4, 40);
    assert(session);
    assert(elite_session_resize(session, 0, 40) == -1 && errno == EINVAL);
    unsigned rows, columns;
    elite_screen_dimensions(elite_session_screen(session), &rows, &columns);
    assert(rows == 4 && columns == 40);
    assert(elite_session_resize(session, 7, 17) == 0);
    elite_screen_dimensions(elite_session_screen(session), &rows, &columns);
    assert(rows == 7 && columns == 17);
    assert(elite_session_write(session, "x\n", 2) == 2);
    event = ELITE_SESSION_IDLE;
    for (int i = 0; i < 30 && event != ELITE_SESSION_EOF; i++) {
        event = elite_session_poll(session, 100);
        assert(event != ELITE_SESSION_ERROR);
    }
    assert(event == ELITE_SESSION_EOF);
    const struct elite_cell *size_cells = elite_screen_cells(elite_session_screen(session));
    assert(size_cells[0].codepoint == '7' && size_cells[1].codepoint == ' ' &&
           size_cells[2].codepoint == '1' && size_cells[3].codepoint == '7');
    assert(elite_session_resize(session, 4, 40) == -1 && errno == EPIPE);
    elite_session_destroy(session);
    char *const truncated_args[]={"sh","-c","printf 'A\\342\\202'",NULL};
    session=elite_session_start("/bin/sh",truncated_args,env,"/tmp",3,10);assert(session);
    event=ELITE_SESSION_IDLE;
    for(int i=0;i<30 && event!=ELITE_SESSION_EOF;++i) {
        event=elite_session_poll(session,100);assert(event!=ELITE_SESSION_ERROR);
    }
    assert(event==ELITE_SESSION_EOF);
    cells=elite_screen_cells(elite_session_screen(session));
    assert(cells[0].codepoint=='A' && cells[1].codepoint==0xfffd && cells[2].codepoint==' ');
    assert(elite_session_poll(session,0)==ELITE_SESSION_EOF);
    assert(cells[2].codepoint==' ');
    elite_session_destroy(session);
    bash_zoom();
    readline_prompt_replay();
    progress_resize_transaction();
    unrelated_cursor_save();
    idle_cursor_save();
    pending_overwrite_zoom();
    cursor_excursion_preserves_text();
    two_session_zoom();
    four_shell_lifecycle_zoom();
    puts("Sessão: PTY e tela redimensionados e tamanho do kernel conferido.");
    puts("Sessão: entrada, ANSI, saída final, status e encerramento verificados.");
}
