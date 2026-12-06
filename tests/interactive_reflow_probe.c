/* Live Debian Bash/Readline, sudo and APT on the production PTY and
 * screen implementation. The Docker fixture is disposable, not the
 * Android rootfs. Inspect private C state only inside this host test. */
#define _POSIX_C_SOURCE 200809L
#define main replay_main
#include "apt_reflow_probe.c"
#undef main
#include "../native/elite_pty.h"
/* Compare stable ASCII records to the bytes delivered by the real PTY.
 * Volatile counters and version/architecture strings come from that run. */
enum { RECORD_WIDTH=1024, RECORD_LIMIT=96 };
static struct {
    char records[RECORD_LIMIT][RECORD_WIDTH],pending[RECORD_WIDTH];
    size_t count,length;
    bool cr,escape,csi;
} capture;
static bool stable_record(const char *line) {
    static const char *const starts[]={"Preparing to unpack ","Unpacking ","Setting up ",
        "update-alternatives: ","Processing triggers for ","  Upgrading: ","  Download size: ",
        "  Space needed: ","Selecting previously unselected package "};
    for(size_t i=0;i<sizeof(starts)/sizeof(starts[0]);++i)
        if(!strncmp(line,starts[i],strlen(starts[i])))return true;
    return false;
}
static void collect_pty(struct elite_screen *s,const uint8_t *data,size_t size) {
    for(size_t i=0;i<size;++i) {
        unsigned b=data[i];
        if(capture.csi) {
            if(b>=0x40 && b<=0x7e)capture.csi=false;
            continue;
        }
        if(capture.escape) {
            capture.escape=false;
            capture.csi=b=='[';
            if(b=='8')capture.length=0;
            continue;
        }
        if(b==0x1b){capture.escape=true;continue;}
        if(b=='\n' && capture.cr && capture.length<RECORD_WIDTH) {
            capture.pending[capture.length]=0;
            if(stable_record(capture.pending)) {
                assert(capture.count<RECORD_LIMIT);
                memcpy(capture.records[capture.count++],capture.pending,capture.length+1);
            }
        }
        if(b=='\r') {
            if(capture.cr)capture.length=0;
            capture.cr=true;
            continue;
        }
        if(capture.cr || b=='\n')capture.length=0;
        capture.cr=false;
        if(b<32)continue;
        if(capture.length<RECORD_WIDTH)capture.pending[capture.length++]=(char)b;

    }
    elite_screen_feed(s,data,size);
}
#define elite_screen_feed collect_pty
#include "../native/elite_session.c"
#undef elite_screen_feed

static void verify_records(struct elite_screen *s,bool final) {
    struct transcript t=snapshot(s);
    char line[RECORD_WIDTH];size_t length=0,seen=0;
    for(size_t i=0;i<t.count;++i) {
        const struct elite_cell *c=&t.cells[i];
        if(c->codepoint!='\n') {
            if(c->width && length<sizeof(line)-1)
                line[length++]=c->codepoint<128?(char)c->codepoint:'?';
            continue;
        }
        while(length && line[length-1]==' ')--length;
        line[length]=0;
        if(stable_record(line) && (final || seen<capture.count)) {
            if(seen>=capture.count || strcmp(line,capture.records[seen])) {
                fprintf(stderr,"APT_RECORD_DIFF record=%zu expected=[%s] actual=[%s]\n",
                    seen,seen<capture.count?capture.records[seen]:"",line);
                assert(false);
            }
            ++seen;
        }
        length=0;
    }
    free(t.cells);
    if(seen!=capture.count)fprintf(stderr,"APT_RECORD_MISSING record=%zu expected=[%s]\n",seen,capture.records[seen]);
    assert(seen==capture.count);
}

#include <poll.h>
#include <unistd.h>
#include <fcntl.h>
#include <signal.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <time.h>
extern char **environ;
static unsigned char recent_bytes[160];
static size_t offset;
static void trace_feed(struct elite_screen *s,const unsigned char *p,size_t n) {
    for(size_t i=0;i<n;++i) {
        bool old=s->linear;
        enum footer_phase phase=s->footer;
        recent_bytes[offset%sizeof(recent_bytes)]=p[i];
        ++offset;
        elite_screen_feed(s,p+i,1);
        if(old!=s->linear||phase!=s->footer) {
            fprintf(stderr,"LIVE_TRANSITION offset=%zu linear=%d->%d phase=%d->%d row=%u col=%u bytes=",
                    offset,old,s->linear,phase,s->footer,s->row,s->column);
            size_t start=offset>sizeof(recent_bytes)?offset-sizeof(recent_bytes):0;
            for(size_t k=start;k<offset;++k)fprintf(stderr,"%02x",recent_bytes[k%sizeof(recent_bytes)]);
            fputc('\n',stderr);
        }
    }
}
static void send_all(int fd,const char *buf,size_t len) {
    while(len) {
        ssize_t n=write(fd,buf,len);
        if(n<0&&(errno==EINTR||errno==EAGAIN)){struct pollfd p={fd,POLLOUT,0};poll(&p,1,100);continue;}
        assert(n>0);buf+=n;len-=(size_t)n;
    }
}
static unsigned pump(struct elite_screen *s,int fd,FILE *raw,int ms) {
    struct pollfd p={fd,POLLIN,0};
    int n=poll(&p,1,ms);
    if(n<0&&errno==EINTR)return 0;
    assert(n>=0);
    if(!n)return 0;
    unsigned char buf[8192];ssize_t count=read(fd,buf,sizeof(buf));
    if(count<0&&(errno==EAGAIN||errno==EINTR))return 0;
    assert(count>0);
    fwrite(buf,1,(size_t)count,raw);fflush(raw);
    trace_feed(s,buf,(size_t)count);
    const uint8_t *reply_bytes;
    size_t reply_n=elite_screen_reply(s,&reply_bytes);
    if(reply_n){send_all(fd,(const char*)reply_bytes,reply_n);elite_screen_reply_consume(s,reply_n);}
    return (unsigned)count;
}
static bool prompt_ready(struct elite_screen *s) {
    return s->bracketed_paste && s->column>0 &&
        s->cells[(size_t)s->row*s->columns+s->column-1].codepoint==' ';
}
static void await_prompt(struct elite_screen *s,int fd,FILE *raw,bool command) {
    bool saw_output=!command;
    unsigned idle=0;
    for(unsigned i=0;i<2400;++i) {
        if(pump(s,fd,raw,50)){saw_output=true;idle=0;}
        else ++idle;
        if(saw_output&&idle>=6&&prompt_ready(s))return;
    }
    fprintf(stderr,"LIVE_PROMPT_TIMEOUT row=%u col=%u bracketed=%d\n",s->row,s->column,s->bracketed_paste);
    assert(false);
}
static void run_command(struct elite_screen *s,int fd,FILE *raw,const char *cmd) {
    fprintf(stderr,"LIVE_COMMAND %s\n",cmd);
    send_all(fd,cmd,strlen(cmd));send_all(fd,"\n",1);
    await_prompt(s,fd,raw,true);
    fprintf(stderr,"LIVE_COMMAND_DONE linear=%d footer=%d row=%u col=%u history=%u\n",
            s->linear,s->footer,s->row,s->column,s->history_count);
}
static void check(struct elite_screen *s,const char *marker,unsigned step) {
    if(!contains_marker(s,marker)) {
        fprintf(stderr,"LIVE_REFLOW_LOSS marker=\"%s\" step=%u linear=%d footer=%d rows=%u cols=%u cursor=%u,%u\n",
                marker,step,s->linear,s->footer,s->rows,s->columns,s->row,s->column);
        assert(false);
    }
}
/* Live installation, with the same session transaction used by JNI.
 * Unlike the replay probe, resize requests go through the production
 * barrier and are interleaved with real Bash/Readline/APT output. */
static void session_send(struct elite_session *session,const char *data) {
    size_t left=strlen(data);
    while(left) {
        ssize_t n=elite_session_write(session,data,left);
        if(n<0&&(errno==EAGAIN||errno==EWOULDBLOCK)) {
            assert(elite_session_poll(session,25)!=ELITE_SESSION_ERROR);
            continue;
        }
        assert(n>0);data+=n;left-=(size_t)n;
    }
}
static void check_session_geometry(struct elite_session *session) {
    struct winsize size;
    assert(ioctl(session->pty.master,TIOCGWINSZ,&size)==0);
    assert(session->screen->rows==size.ws_row && session->screen->columns==size.ws_col);
}
static void check_progress_region(struct elite_screen *s) {
    const char prefix[]="Progress:";
    size_t matched=0;
    size_t limit=s->history_count+s->rows-(elite_screen_resize_barrier(s)?1U:0U);
    struct reflow_source_context context={.screen=s};
    for(size_t r=0;r<limit;++r) {
        struct elite_reflow_source_row line;
        assert(reflow_source_row(&context,r,&line));
        for(unsigned c=0;c<line.meta.used;++c) {
            uint32_t ch=line.cells[c].codepoint;
            matched=ch==(unsigned char)prefix[matched]?matched+1:(ch=='P');
            if(!prefix[matched]) {
                fprintf(stderr,"APT_PROGRESS_OUTSIDE_FOOTER row=%zu geometry=%ux%u\n",r,s->rows,s->columns);
                assert(false);
            }
        }
        if(!line.meta.soft)matched=0;
    }
}
static void active_apt_zoom(char *const args[],const char *package) {
    memset(&capture,0,sizeof(capture));
    struct elite_session *session=elite_session_start("/usr/bin/docker",args,environ,"/tmp",17,88);
    assert(session);
    bool ready=false;
    for(unsigned k=0;k<400&&!ready;++k) {
        assert(elite_session_poll(session,50)!=ELITE_SESSION_ERROR);
        ready=prompt_ready(session->screen);
    }
    assert(ready);
    /* Keyboard height changes, then a pinch and a return to the original
     * geometry, with the actual prompt and TIOCGWINSZ checked each time. */
    const unsigned layout[][2]={{6,88},{17,88},{4,24},{17,88}};
    for(size_t i=0;i<sizeof(layout)/sizeof(layout[0]);++i) {
        assert(elite_session_resize(session,layout[i][0],layout[i][1])==0);
        check_session_geometry(session);
        for(unsigned j=0;j<6;++j)assert(elite_session_poll(session,20)!=ELITE_SESSION_ERROR);
        check(session->screen,"Terminal Elite",(unsigned)i);
    }
    const char *before="ELITE_ACTIVE_BEFORE_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM";
    const char *after="ELITE_ACTIVE_AFTER_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM";
    const char *status="ELITE_DPKG_STATUS=installed";
    char command[80],query[100],batch[640],unpacking[64],setting[64];
    snprintf(command,sizeof(command),"sudo apt install --reinstall -y %s",package);
    snprintf(query,sizeof(query),"dpkg-query -W -f='ELITE_DPKG_STATUS=${db:Status-Status}\\n' %s",package);
    snprintf(unpacking,sizeof(unpacking),"Unpacking %s (",package);
    snprintf(setting,sizeof(setting),"Setting up %s (",package);
    const char *first="printf '%s%s\\n' 'ELITE_ACTIVE_BEFORE_ABCDEFGHIJKLMNOPQRSTUVWXYZ_' '0123456789_FIM'";
    const char *last="printf '%s%s\\n' 'ELITE_ACTIVE_AFTER_0123456789_' 'ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM'";
    const char *exercise=!strcmp(package,"figlet")?"figlet 'Terminal Elite'":
        (!strcmp(package,"tree")?"tree --version":"jq --version");
    int length=snprintf(batch,sizeof(batch),
        "\033[200~%s\nsudo apt update\n%s\n%s\n%s\n%s\n%s\033[201~",
        first,command,exercise,command,query,last);
    assert(length>0 && (size_t)length<sizeof(batch));
    session_send(session,batch);
    for(unsigned k=0;k<10;++k)assert(elite_session_poll(session,25)!=ELITE_SESSION_ERROR);
    session_send(session,"\n");
    const unsigned widths[]={66,44,24,14,10,14,24,44,66,88};
    unsigned step=0,idle=0,progress_resizes=0;
    bool started=false,returning=false,saw_unpack=false,saw_prepare=false;
    for(unsigned k=0;k<3600&&idle<6;++k) {
        enum elite_session_event e=elite_session_poll(session,50);
        assert(e==ELITE_SESSION_OUTPUT||e==ELITE_SESSION_IDLE);
        struct elite_screen *screen=session->screen;
        if(!started && !screen->bracketed_paste && contains_marker(screen,before))started=true;
        if(!started)continue;
        check_progress_region(screen);
        if(contains_marker(screen,"Preparing to unpack"))saw_prepare=true;
        if(contains_marker(screen,unpacking))saw_unpack=true;

        /* Once Readline starts the final prompt, stop triggering redraws
         * and let that PTY output settle before checking the transcript. */
        if(screen->bracketed_paste)returning=true;
        if(returning) {
            if(e==ELITE_SESSION_OUTPUT)idle=0;else ++idle;
            continue;
        }
        /* Keep every prior output checkpoint within the bounded history;
         * the decorated bottom row is transient until the release. */
        bool reserved=elite_screen_resize_barrier(screen);
        if(k%2==0 || (reserved && !progress_resizes)) {
            unsigned cols=widths[step%10],rows=17*cols/88;
            if(rows<2)rows=2;
            if(step%12==10){rows=4;cols=88;}
            if(step%12==11){rows=17;cols=88;}
            check(screen,before,200+step);
            fprintf(stderr,"ACTIVE_APT_RESIZE step=%u request=%ux%u actual=%ux%u footer=%d linear=%d prepare=%d unpack=%d\n",
                step,rows,cols,screen->rows,screen->columns,screen->footer,screen->linear,saw_prepare,saw_unpack);
            if(reserved)++progress_resizes;
            assert(elite_session_resize(session,rows,cols)==0);
            check_session_geometry(session);
            screen=session->screen;
            check(screen,before,200+step);
            if(saw_prepare)check(screen,"Preparing to unpack",200+step);
            if(saw_unpack)check(screen,unpacking,200+step);
            check(screen,first,step);check(screen,command,step);check(screen,query,step);check(screen,last,step);
            verify_records(screen,false);
            ++step;
        }
    }
    assert(returning && idle==6 && prompt_ready(session->screen));
    assert(step>0 && progress_resizes>0 && saw_prepare && saw_unpack);
    assert(elite_session_resize(session,17,88)==0);
    for(unsigned k=0;k<12;++k)assert(elite_session_poll(session,25)!=ELITE_SESSION_ERROR);
    check(session->screen,before,500);check(session->screen,after,501);
    check(session->screen,"Preparing to unpack",502);
    check(session->screen,unpacking,503);
    check(session->screen,setting,504);
    assert(!contains_marker(session->screen,"Progress:"));
    verify_records(session->screen,true);
    check(session->screen,"Summary:",506);
    unsigned installed=0;
    for(size_t i=0;i<capture.count;++i)
        if(!strncmp(capture.records[i],setting,strlen(setting)))++installed;
    assert(installed==2);
    check(session->screen,status,505);
    check_session_geometry(session);
    fprintf(stderr,"LIVE_APT_ACTIVE_SESSION_RESIZE_OK package=%s steps=%u progress_resizes=%u stable_records=%zu\n",
            package,step,progress_resizes,capture.count);
    session_send(session,"exit\n");
    elite_session_destroy(session);
}

int main(int argc,char **argv) {
    assert(argc==2||argc==3);FILE *raw=fopen(argv[1],"wb");assert(raw);
    bool batch=argc==3;
    unsigned initial_rows=batch?17:32;
    char *const args[]={"docker","run","--rm","-it","-e","TERM=xterm-256color","-e","LANG=C.UTF-8","-e","COLORTERM=truecolor",
        "-e","PS1=\\[\\e[96m\\]╭─ \\[\\e[1;97m\\]Terminal Elite \\[\\e[96m\\]◆ \\[\\e[94m\\]$PWD\\[\\e[0m\\]\\n\\[\\e[96m\\]╰─ ⟫\\[\\e[0m\\] ",
        "-e","PROMPT_COMMAND=__elite_saved_ps1=$PS1; unset PROMPT_COMMAND; if [ -r \"$HOME/.bashrc\" ]; then . \"$HOME/.bashrc\"; fi; PS1=$__elite_saved_ps1; unset __elite_saved_ps1; if [ -x /usr/bin/dircolors ] && [ -z \"${LS_COLORS:-}\" ]; then eval \"$(/usr/bin/dircolors -b)\"; fi; if ! alias ls >/dev/null 2>&1; then alias ls='ls --color=auto'; fi",
        "elite-apt-interactive:ci","/bin/bash","--noprofile","--norc","-i",NULL};
    struct elite_pty pty;assert(elite_pty_start(&pty,"/usr/bin/docker",args,environ,"/tmp",initial_rows,88)==0);
    assert(fcntl(pty.master,F_SETFL,fcntl(pty.master,F_GETFL)|O_NONBLOCK)==0);
    struct elite_screen *s=elite_screen_create(initial_rows,88);assert(s);
    await_prompt(s,pty.master,raw,false);
    char geometry[80];snprintf(geometry,sizeof(geometry),"stty rows %u cols 88; stty size",initial_rows);
    run_command(s,pty.master,raw,geometry);
    if(batch) {
        const char *paste="\033[200~sudo apt update\n"
            "sudo apt install --reinstall -y tree\n"
            "tree --version\n"
            "tree -L 1 /usr\n"
            "printf '%s%s\\n' 'SESSAO_1_ABCDEFGHIJKLMNOPQRSTUVWXYZ_' '0123456789_abcdefghijklmnopqrstuvwxyz_FIM'\033[201~";
        fprintf(stderr,"LIVE_BATCH_PASTE\n");
        send_all(pty.master,paste,strlen(paste));
        for(unsigned k=0;k<12;++k)pump(s,pty.master,raw,25);
        send_all(pty.master,"\n",1);
        await_prompt(s,pty.master,raw,true);
        fprintf(stderr,"LIVE_BATCH_DONE linear=%d footer=%d row=%u col=%u\n",s->linear,s->footer,s->row,s->column);
    } else {
        run_command(s,pty.master,raw,"sudo apt update");
        run_command(s,pty.master,raw,"sudo apt install --reinstall -y tree");
        run_command(s,pty.master,raw,"tree --version");
        run_command(s,pty.master,raw,"tree -L 1 /usr");
        run_command(s,pty.master,raw,"printf '%s%s\\n' 'SESSAO_1_ABCDEFGHIJKLMNOPQRSTUVWXYZ_' '0123456789_abcdefghijklmnopqrstuvwxyz_FIM'");
    }
    const char *marker="SESSAO_1_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_abcdefghijklmnopqrstuvwxyz_FIM";
    check(s,marker,0);
    const unsigned widths[]={72,60,48,36,24,18,14,10,14,18,24,36,48,60,72,88};
    for(unsigned cycle=0;cycle<3;++cycle)for(unsigned i=0;i<sizeof(widths)/sizeof(widths[0]);++i) {
        unsigned cols=widths[i],rows=initial_rows*cols/88;
        if(rows<2)rows=2;
        struct elite_screen *next=elite_screen_resize_copy(s,rows,cols);assert(next);
        assert(elite_pty_resize(pty.master,rows,cols)==0);
        elite_screen_destroy(s);s=next;
        check(s,marker,1+cycle*32+i*2);
        for(unsigned k=0;k<8;k++)pump(s,pty.master,raw,25);
        check(s,marker,2+cycle*32+i*2);
        fprintf(stderr,"LIVE_ZOOM_OK cycle=%u rows=%u cols=%u linear=%d cursor=%u,%u\n",
                cycle,rows,cols,s->linear,s->row,s->column);
    }
    /* Exercise a real interactive pager, rather than an ANSI replay.
       Keep the pre-pager transcript and verify the shell remains usable
       after an actual SIGWINCH cycle and the pager's own quit command. */
    if(!batch) {
        const char *before="ELITE_PAGER_BEFORE_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_FIM";
        const char *after="ELITE_PAGER_AFTER_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM";
        run_command(s,pty.master,raw,"printf '%s%s\\n' 'ELITE_PAGER_BEFORE_ABCDEFGHIJKLMNOPQRSTUVWXYZ_' '0123456789_FIM'");
        check(s,before,100);
        const char *pager="LC_ALL=C seq 1 80 | LC_ALL=C /usr/bin/more\n";
        send_all(pty.master,pager,strlen(pager));
        bool waiting=false;
        for(unsigned k=0;k<200&&!waiting;++k) {
            pump(s,pty.master,raw,50);
            waiting=!s->bracketed_paste&&contains_marker(s,"--More--");
        }
        if(!waiting)fprintf(stderr,"LIVE_PAGER_NOT_INTERACTIVE\n");
        assert(waiting);
        const unsigned pager_widths[]={44,88};
        for(unsigned k=0;k<2;++k) {
            unsigned cols=pager_widths[k],rows=initial_rows*cols/88;
            struct elite_screen *next=elite_screen_resize_copy(s,rows,cols);assert(next);
            assert(elite_pty_resize(pty.master,rows,cols)==0);
            elite_screen_destroy(s);s=next;
            for(unsigned j=0;j<12;++j)pump(s,pty.master,raw,25);
        }
        send_all(pty.master,"q",1);
        await_prompt(s,pty.master,raw,true);
        check(s,before,101);
        run_command(s,pty.master,raw,"printf '%s%s\\n' 'ELITE_PAGER_AFTER_0123456789_' 'ABCDEFGHIJKLMNOPQRSTUVWXYZ_FIM'");
        check(s,after,102);
        check(s,before,103);
        puts("LIVE_MORE_PAGER_RESIZE_QUIT_OK");
    }
    send_all(pty.master,"exit\n",5);
    close(pty.master);kill(pty.child,SIGHUP);waitpid(pty.child,NULL,0);
    elite_screen_destroy(s);fclose(raw);puts("LIVE_BASH_SUDO_APT_SIGWINCH_OK");
    if(batch) {
        active_apt_zoom(args,"tree");
        active_apt_zoom(args,"figlet");
        active_apt_zoom(args,"jq");
    }
    return 0;
}
