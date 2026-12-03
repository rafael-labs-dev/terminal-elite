#define _POSIX_C_SOURCE 200809L
#include "../native/elite_session.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include <termios.h>
#include <unistd.h>
#include <sys/wait.h>
#include <time.h>

static void feed(struct elite_screen *s,const char *v) {
    for(size_t i=0;i<strlen(v);++i) elite_screen_feed(s,(const uint8_t*)v+i,1);
}
static void expect(struct elite_screen *s,const char *v) {
    const uint8_t *bytes;
    size_t n=elite_screen_reply(s,&bytes);
    assert(n==strlen(v) && !memcmp(bytes,v,n));
    elite_screen_reply_consume(s,n);
}
static int fixture(void) {
    struct termios mode;
    if(tcgetattr(STDIN_FILENO,&mode)<0) return 10;
    mode.c_lflag&=~(ICANON|ECHO);
    mode.c_cc[VMIN]=1;mode.c_cc[VTIME]=0;
    if(tcsetattr(STDIN_FILENO,TCSANOW,&mode)<0) return 11;
    const char query[]="\033[2;3H\033[6n\033[5n\033[c\033[18t";
    if(write(STDOUT_FILENO,query,sizeof(query)-1)!=(ssize_t)sizeof(query)-1) return 12;
    const char expected[]="\033[2;3R\033[0n\033[?1;0c\033[8;4;40t";
    char got[sizeof(expected)-1];
    size_t used=0;
    while(used<sizeof(got)) {
        ssize_t n=read(STDIN_FILENO,got+used,sizeof(got)-used);
        if(n<=0) return 13;
        used+=(size_t)n;
    }
    if(memcmp(got,expected,sizeof(got))) return 14;
    if(write(STDOUT_FILENO,"\033[HOK",5)!=5) return 15;
    return 0;
}
int main(int argc,char **argv) {
    if(argc==2 && !strcmp(argv[1],"--fixture")) return fixture();
    struct elite_screen *s=elite_screen_create(4,10);assert(s);
    feed(s,"ABC\033[5n\033[6n\033[c\033[18t");
    expect(s,"\033[0n\033[1;4R\033[?1;0c\033[8;4;10t");
    struct elite_screen *n=elite_screen_resize_copy(s,4,2);assert(n);
    assert(elite_screen_cells(n)[0].codepoint=='A' && elite_screen_cells(n)[2].codepoint=='C');
    elite_screen_destroy(n);
    feed(s,"\033[2;4r\033[?6h\033[2;3H\033[?6n");
    expect(s,"\033[?2;3R");
    feed(s,"\033[999n\033[>c\033[52t\033]52;c;?\007\033[5;6n");
    expect(s,"");
    feed(s,"\033[5n\033[5n");
    elite_screen_reply_consume(s,3);
    expect(s,"n\033[0n");
    for(int i=0;i<2000;++i) feed(s,"\033[5n");
    const uint8_t *bytes;
    size_t count=elite_screen_reply(s,&bytes);
    assert(count==4096);
    for(size_t i=0;i<count;i+=4) assert(!memcmp(bytes+i,"\033[0n",4));
    n=elite_screen_resize_copy(s,5,20);assert(n);
    assert(elite_screen_reply(n,NULL)==count);
    elite_screen_reply_consume(n,count);
    assert(elite_screen_reply(s,NULL)==count);
    elite_screen_destroy(n);elite_screen_destroy(s);
    char *const args[]={"query_smoke","--fixture",NULL};
    char *const env[]={"PATH=/usr/bin:/bin","TERM=xterm",NULL};
    struct elite_session *a=elite_session_start("/proc/self/exe",args,env,"/",4,40);
    struct elite_session *b=elite_session_start("/proc/self/exe",args,env,"/",4,40);
    assert(a&&b);
    struct elite_session *sessions[]={a,b};
    for(int k=0;k<2;++k) {
        struct elite_session *q=sessions[k];
        enum elite_session_event event=ELITE_SESSION_IDLE;
        for(int i=0;i<50&&event!=ELITE_SESSION_EOF;++i) {
            event=elite_session_poll(q,100);
            assert(event!=ELITE_SESSION_ERROR);
        }
        assert(event==ELITE_SESSION_EOF);
        int status=0,done=0;
        for(int i=0;i<50&&!done;++i) {
            done=elite_session_reap(q,&status);assert(done>=0);
            if(!done) {struct timespec delay={.tv_nsec=10000000};nanosleep(&delay,NULL);}
        }
        assert(done==1 && WIFEXITED(status) && WEXITSTATUS(status)==0);
        assert(elite_screen_cells(elite_session_screen(q))[0].codepoint=='O');
        elite_session_destroy(q);
    }
    puts("Queries: DSR/CPR, primary DA, window cells, fragmented input, saturation, resize, reflow and two real PTYs passed.");
}
