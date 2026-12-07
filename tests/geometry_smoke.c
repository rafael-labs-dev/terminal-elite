#define _POSIX_C_SOURCE 200809L
#include "../native/elite_session.h"
#include <assert.h>
#include <errno.h>
#include <stdio.h>
#include <string.h>

static int injected_error;
struct elite_screen *__real_elite_screen_resize_copy(const struct elite_screen *,unsigned,unsigned);
int __real_elite_pty_resize(int,unsigned,unsigned);

struct elite_screen *__wrap_elite_screen_resize_copy(const struct elite_screen *s,unsigned r,unsigned c) {
    if(injected_error==ENOMEM){errno=ENOMEM;return NULL;}
    return __real_elite_screen_resize_copy(s,r,c);
}
int __wrap_elite_pty_resize(int fd,unsigned r,unsigned c) {
    if(injected_error==EIO){errno=EIO;return -1;}
    return __real_elite_pty_resize(fd,r,c);
}

static void drain(struct elite_session *s) {
    for(unsigned i=0;i<100;++i) {
        enum elite_session_event event=elite_session_poll(s,25);
        if(event==ELITE_SESSION_IDLE)return;
        assert(event==ELITE_SESSION_OUTPUT);
    }
    assert(false);
}

static void expect(struct elite_session *s,uint64_t requested,uint64_t applied,
                   enum elite_resize_status status,unsigned rows,unsigned cols) {
    struct elite_geometry g=elite_session_geometry(s);
    assert(g.requested==requested && g.applied==applied && g.status==status);
    assert(g.applied_at<=g.output_bytes);
    unsigned r,c;elite_screen_dimensions(elite_session_screen(s),&r,&c);
    assert(r==rows&&c==cols);
}

static struct elite_screen *replay(size_t chunk) {
    const char *before="\033[96mBEGIN_\347\225\214_e\314\201_ABCDEFGHIJKLMNOPQRSTUVWXYZ\033[0m\r\n";
    const char *after="\033[1mNEXT_\360\237\230\200_0123456789\033[0m\r\n";
    struct elite_screen *screen=elite_screen_create(8,44);
    assert(screen);
    const char *part[]={before,after};
    for(size_t step=0;step<2;++step) {
        size_t length=strlen(part[step]);
        for(size_t offset=0;offset<length;offset+=chunk) {
            size_t bytes=length-offset<chunk?length-offset:chunk;
            elite_screen_feed(screen,(const uint8_t *)part[step]+offset,bytes);
        }
        struct elite_screen *next=elite_screen_resize_copy(screen,step?8:4,step?44:14);
        assert(next);
        elite_screen_destroy(screen);
        screen=next;
    }
    return screen;
}

static void compare_cells(const struct elite_cell *a,const struct elite_cell *b,unsigned cols) {
    for(unsigned c=0;c<cols;++c) {
        assert(a[c].codepoint==b[c].codepoint && a[c].width==b[c].width &&
               a[c].written==b[c].written && a[c].foreground==b[c].foreground &&
               a[c].background==b[c].background && a[c].attributes==b[c].attributes &&
               a[c].mark_count==b[c].mark_count &&
               !memcmp(a[c].marks,b[c].marks,sizeof(a[c].marks)));
    }
}

static void equivalent_partitions(void) {
    struct elite_screen *baseline=replay(8192);
    const size_t chunks[]={1,2,3,7};
    for(size_t i=0;i<sizeof(chunks)/sizeof(chunks[0]);++i) {
        struct elite_screen *screen=replay(chunks[i]);
        unsigned row,col,expected_row,expected_col;
        elite_screen_cursor(screen,&row,&col);
        elite_screen_cursor(baseline,&expected_row,&expected_col);
        assert(row==expected_row && col==expected_col);
        size_t history=elite_screen_history_count(baseline);
        assert(elite_screen_history_count(screen)==history);
        for(size_t r=0;r<history;++r) {
            assert(elite_screen_history_row_info(screen,r)==elite_screen_history_row_info(baseline,r));
            compare_cells(elite_screen_history_row(screen,r),elite_screen_history_row(baseline,r),44);
        }
        for(unsigned r=0;r<8;++r) {
            assert(elite_screen_row_info(screen,r)==elite_screen_row_info(baseline,r));
            compare_cells(elite_screen_cells(screen)+r*44,elite_screen_cells(baseline)+r*44,44);
        }
        elite_screen_destroy(screen);
    }
    elite_screen_destroy(baseline);
    puts("GEOMETRY_STREAM_PARTITIONS_OK");
}

int main(void) {
    char *const env[]={"PATH=/usr/bin:/bin",NULL};
    char *const argv[]={"sh","-c","stty -echo; printf 'ABCDEFGHIJKLMNOPQRSTUVWXYZ\\r'; "
        "read x; printf '\\n'; stty size; read x",NULL};
    struct elite_session *s=elite_session_start("/bin/sh",argv,env,"/",8,44);
    assert(s);drain(s);
    expect(s,0,0,ELITE_RESIZE_INITIAL,8,44);
    assert(elite_session_request_resize(s,1,2,10)==0);
    expect(s,1,0,ELITE_RESIZE_PENDING,8,44);
    assert(elite_session_geometry(s).wait==ELITE_RESIZE_CURSOR);
    assert(elite_session_request_resize(s,2,8,44)==0);
    expect(s,2,2,ELITE_RESIZE_APPLIED,8,44);
    assert(elite_session_request_resize(s,1,8,44)<0 && errno==EINVAL);

    const struct elite_screen *before=elite_session_screen(s);
    injected_error=ENOMEM;
    assert(elite_session_request_resize(s,3,12,44)==0);
    expect(s,3,2,ELITE_RESIZE_REJECTED,8,44);
    assert(elite_session_geometry(s).error==ENOMEM && elite_session_screen(s)==before);
    injected_error=EIO;
    assert(elite_session_request_resize(s,4,12,44)==0);
    expect(s,4,2,ELITE_RESIZE_REJECTED,8,44);
    assert(elite_session_geometry(s).error==EIO && elite_session_screen(s)==before);

    assert(elite_session_request_resize(s,5,2,10)==0);
    expect(s,5,2,ELITE_RESIZE_PENDING,8,44);
    assert(elite_session_write(s,"\n",1)==1);
    drain(s);
    expect(s,5,2,ELITE_RESIZE_REJECTED,8,44);
    const struct elite_cell *cells=elite_screen_cells(elite_session_screen(s));
    /* stty obtained the still-committed size from the kernel. */
    assert(cells[44].codepoint=='8' && cells[46].codepoint=='4' && cells[47].codepoint=='4');
    injected_error=0;
    assert(elite_session_request_resize(s,6,10,44)==0);
    expect(s,6,6,ELITE_RESIZE_APPLIED,10,44);
    assert(elite_session_geometry(s).applied_at==elite_session_geometry(s).output_bytes);
    elite_session_destroy(s);
    puts("GEOMETRY_REQUEST_ROLLBACK_OK");
    equivalent_partitions();
    return 0;
}
