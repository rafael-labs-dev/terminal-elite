#define _POSIX_C_SOURCE 200809L
#include "elite_session.h"
#include "elite_pty.h"

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdbool.h>
#include <stdlib.h>
#include <sys/wait.h>
#include <unistd.h>
#include <time.h>

struct elite_session {
    struct elite_pty pty;
    struct elite_screen *screen;
    bool eof;
    bool resize_pending;
    unsigned pending_rows,pending_columns;
    int64_t footer_deadline_ms;
    struct elite_geometry geometry;
    bool tracked_resize;
    bool exited;
    int status;
};

bool elite_session_set_history_lines(struct elite_session *session,unsigned lines) {
    return session&&elite_screen_set_history_lines(session->screen,lines);
}

struct elite_session *elite_session_start(const char *executable, char *const argv[],
    char *const envp[], const char *directory, unsigned rows, unsigned columns) {
    struct elite_session *session = calloc(1, sizeof(*session));
    if (!session) return NULL;
    session->screen = elite_screen_create(rows, columns);
    if (!session->screen) {
        free(session);
        return NULL;
    }
    if (elite_pty_start(&session->pty, executable, argv, envp, directory, rows, columns) < 0) {
        int error = errno;
        elite_screen_destroy(session->screen);
        free(session);
        errno = error;
        return NULL;
    }
    int flags = fcntl(session->pty.master, F_GETFL);
    if (flags < 0 || fcntl(session->pty.master, F_SETFL, flags | O_NONBLOCK) < 0) {
        int error = errno;
        elite_session_destroy(session);
        errno = error;
        return NULL;
    }
    return session;
}

/* The successful PTY startup establishes a new session and group whose
 * leader is our child. Observe exit without reaping first, so the leader's
 * PID remains reserved until all group signalling is complete. This assumes
 * exclusive child ownership and no process-wide automatic SIGCHLD reaping. */
static int observe_child(struct elite_session *session, siginfo_t *info) {
    int result;
    do {
        *info = (siginfo_t){0};
        result = waitid(P_PID, (id_t)session->pty.child, info,
                        WEXITED | WNOHANG | WNOWAIT);
    } while (result < 0 && errno == EINTR);
    return result;
}

static int finish_group(struct elite_session *session) {
    pid_t leader = session->pty.child;
    /* A positive, still waitable leader is required before negative-PID kill.
     * Never signal a group after reaping its leader. */
    if (leader <= 1) {
        errno = EINVAL;
        return -1;
    }
    if (kill(-leader, SIGKILL) < 0 && errno != ESRCH) return -1;
    pid_t result;
    do result = waitpid(leader, &session->status, 0);
    while (result < 0 && errno == EINTR);
    if (result != leader) return -1;
    session->exited = true;
    return 0;
}

void elite_session_destroy(struct elite_session *session) {
    if (!session) return;
    if (!session->exited) {
        siginfo_t info;
        if (observe_child(session, &info) == 0)
            (void)finish_group(session);
    }
    /* The terminal hangup also applies to the foreground terminal group.
     * Jobs in different process groups or detached sessions may survive. */
    close(session->pty.master);
    elite_screen_destroy(session->screen);
    free(session);
}

static int resize_now(struct elite_session *session,unsigned rows,unsigned columns) {
    unsigned current_rows,current_columns;
    elite_screen_dimensions(session->screen,&current_rows,&current_columns);
    if(current_rows==rows&&current_columns==columns)return 0;
    struct elite_screen *next=elite_screen_resize_copy(session->screen,rows,columns);
    if(!next)return -1;
    if(elite_pty_resize(session->pty.master,rows,columns)<0) {
        int error=errno;
        elite_screen_destroy(next);
        errno=error;
        return -1;
    }
    elite_screen_destroy(session->screen);
    session->screen=next;
    return 0;
}

/* Allow split PTY reads to complete a footer prefix while bounding the
 * response to a standalone DECSC to about three UI frame intervals. */
enum { FOOTER_LOOKAHEAD_MS = 100 };

static int64_t monotonic_ms(void) {
    struct timespec now;
    if(clock_gettime(CLOCK_MONOTONIC,&now)<0)return -1;
    return (int64_t)now.tv_sec*1000+now.tv_nsec/1000000;
}

static int footer_wait(struct elite_session *session) {
    if(!elite_screen_resize_barrier_tentative(session->screen)) {
        session->footer_deadline_ms=0;
        return 0;
    }
    int64_t now=monotonic_ms();
    if(now<0)return -1;
    if(!session->footer_deadline_ms)session->footer_deadline_ms=now+FOOTER_LOOKAHEAD_MS;
    int64_t left=session->footer_deadline_ms-now;
    return left>0?(int)left:0;
}

static int reject_resize(struct elite_session *session) {
    if(!session->tracked_resize)return -1;
    session->geometry.status=ELITE_RESIZE_REJECTED;
    session->geometry.error=errno;
    session->geometry.wait=ELITE_RESIZE_READY;
    session->resize_pending=false;
    session->footer_deadline_ms=0;
    return 1;
}

static void confirm_resize(struct elite_session *session) {
    session->geometry.applied=session->geometry.requested;
    session->geometry.applied_at=session->geometry.output_bytes;
    session->geometry.status=ELITE_RESIZE_APPLIED;
    session->geometry.wait=ELITE_RESIZE_READY;
}

/* Returns 1 for an observable commit or rejection, 0 while waiting. */
static int apply_pending_resize(struct elite_session *session) {
    if(!session->resize_pending)return 0;
    int wait=footer_wait(session);
    if(wait<0)return reject_resize(session);
    if(wait) {
        session->geometry.wait=ELITE_RESIZE_FOOTER_PREFIX;
        return 0;
    }
    if(elite_screen_resize_barrier(session->screen) &&
       !elite_screen_resize_barrier_tentative(session->screen)) {
        session->geometry.wait=ELITE_RESIZE_FOOTER;
        return 0;
    }
    if(elite_screen_resize_would_hide_cursor(session->screen,session->pending_rows,session->pending_columns)) {
        session->geometry.wait=ELITE_RESIZE_CURSOR;
        return 0;
    }
    if(resize_now(session,session->pending_rows,session->pending_columns)<0)
        return reject_resize(session);
    session->resize_pending=false;
    session->footer_deadline_ms=0;
    if(session->tracked_resize)confirm_resize(session);
    return 1;
}

static int request_resize(struct elite_session *session,uint64_t revision,unsigned rows,unsigned columns) {
    if(!session || !rows || !columns ||
       rows>ELITE_SCREEN_DIMENSION_LIMIT||columns>ELITE_SCREEN_DIMENSION_LIMIT ||
       (revision && revision<=session->geometry.requested)) {
        errno=EINVAL;
        return -1;
    }
    if(session->eof){errno=EPIPE;return -1;}
    session->tracked_resize=revision!=0;
    if(revision) {
        session->geometry.requested=revision;
        session->geometry.rows=rows;
        session->geometry.columns=columns;
        session->geometry.status=ELITE_RESIZE_PENDING;
        session->geometry.wait=ELITE_RESIZE_READY;
        session->geometry.error=0;
    }
    unsigned current_rows,current_columns;
    elite_screen_dimensions(session->screen,&current_rows,&current_columns);
    session->resize_pending=rows!=current_rows || columns!=current_columns;
    session->pending_rows=rows;
    session->pending_columns=columns;
    /* Return to the current dimensions cancels an obsolete request. */
    if(!session->resize_pending) {
        session->footer_deadline_ms=0;
        if(revision)confirm_resize(session);
        return 0;
    }
    /* Consume already-readable split footer bytes before expiry. */
    if(elite_screen_resize_barrier_tentative(session->screen)) {
        session->geometry.wait=ELITE_RESIZE_FOOTER_PREFIX;
        if(footer_wait(session)<0)return reject_resize(session)<0?-1:0;
        return 0;
    }
    return apply_pending_resize(session)<0?-1:0;
}

int elite_session_resize(struct elite_session *session,unsigned rows,unsigned columns) {
    return request_resize(session,0,rows,columns);
}

int elite_session_request_resize(struct elite_session *session,uint64_t revision,unsigned rows,unsigned columns) {
    if(!revision){errno=EINVAL;return -1;}
    return request_resize(session,revision,rows,columns);
}

struct elite_geometry elite_session_geometry(const struct elite_session *session) {
    return session->geometry;
}

/* Replies share the same PTY input stream as user input. Preserve partial
 * writes and service pending replies before accepting more user bytes. */
static int flush_replies(struct elite_session *session) {
    const uint8_t *bytes;
    size_t n=elite_screen_reply(session->screen,&bytes);
    if(!n) return 0;
    ssize_t count;
    do count=write(session->pty.master,bytes,n); while(count<0 && errno==EINTR);
    if(count>0) {
        elite_screen_reply_consume(session->screen,(size_t)count);
        return 0;
    }
    if(count==0 || errno==EAGAIN || errno==EWOULDBLOCK) return 0;
    /* A child may exit immediately after issuing a query. Poll/read still
     * must drain its final output rather than treating hangup as failure. */
    if(errno==EIO || errno==EPIPE) {
        elite_screen_reply_consume(session->screen,n);
        return 0;
    }
    return -1;
}

static enum elite_session_event poll_idle(struct elite_session *session) {
    int applied=apply_pending_resize(session);
    if(applied<0)return ELITE_SESSION_ERROR;
    return applied?ELITE_SESSION_OUTPUT:ELITE_SESSION_IDLE;
}

enum elite_session_event elite_session_poll(struct elite_session *session, int timeout) {
    if (!session || timeout < -1) {
        errno = EINVAL;
        return ELITE_SESSION_ERROR;
    }
    if (session->eof) return ELITE_SESSION_EOF;
    struct pollfd source = {.fd = session->pty.master, .events = POLLIN};
    if(elite_screen_reply(session->screen,NULL)) source.events|=POLLOUT;
    if(session->resize_pending && elite_screen_resize_barrier_tentative(session->screen)) {
        int wait=footer_wait(session);
        if(wait<0)return reject_resize(session)<0?ELITE_SESSION_ERROR:ELITE_SESSION_OUTPUT;
        if(timeout<0 || wait<timeout)timeout=wait;
    }
    int ready = poll(&source, 1, timeout);
    if(ready<0 && errno!=EINTR)return ELITE_SESSION_ERROR;
    if(ready<=0)return poll_idle(session);
    if (source.revents & POLLNVAL) {
        errno = EBADF;
        return ELITE_SESSION_ERROR;
    }
    if((source.revents&POLLOUT) && flush_replies(session)<0) return ELITE_SESSION_ERROR;
    if(!(source.revents&(POLLIN|POLLHUP|POLLERR)))return poll_idle(session);
    uint8_t bytes[8192];
    ssize_t count = read(source.fd, bytes, sizeof(bytes));
    if (count > 0) {
        session->geometry.output_bytes+=(uint64_t)count;
        elite_screen_feed(session->screen, bytes, (size_t)count);
        if(flush_replies(session)<0) return ELITE_SESSION_ERROR;
        if(apply_pending_resize(session)<0)return ELITE_SESSION_ERROR;
        return ELITE_SESSION_OUTPUT;
    }
    if (count == 0 || errno == EIO) {
        session->eof = true;
        if(session->resize_pending && session->tracked_resize) {
            session->geometry.status=ELITE_RESIZE_CANCELLED;
            session->geometry.wait=ELITE_RESIZE_READY;
        }
        session->resize_pending=false;
        elite_screen_finish(session->screen);
        elite_screen_reply_consume(session->screen,elite_screen_reply(session->screen,NULL));
        return ELITE_SESSION_EOF;
    }
    if(errno!=EAGAIN && errno!=EWOULDBLOCK && errno!=EINTR)return ELITE_SESSION_ERROR;

    return poll_idle(session);
}

ssize_t elite_session_write(struct elite_session *session, const void *bytes, size_t length) {
    if (!session || (!bytes && length)) {
        errno = EINVAL;
        return -1;
    }
    if (session->eof) {
        errno = EPIPE;
        return -1;
    }
    if (!length) return 0;
    if(flush_replies(session)<0) return -1;
    if(elite_screen_reply(session->screen,NULL)) {
        errno=EAGAIN;
        return -1;
    }
    ssize_t count;
    do count = write(session->pty.master, bytes, length);
    while (count < 0 && errno == EINTR);
    return count;
}

int elite_session_reap(struct elite_session *session, int *status) {
    if (!session) {
        errno = EINVAL;
        return -1;
    }
    if (!session->exited) {
        siginfo_t info;
        if (observe_child(session, &info) < 0) return -1;
        if (info.si_pid == 0) return 0;
        /* End the original group on natural leader exit as well. Buffered
         * terminal output remains readable until EOF; no group survives
         * merely because the leader exited before an explicit close. */
        if (finish_group(session) < 0) return -1;
    }
    if (status) *status = session->status;
    return 1;
}

const struct elite_screen *elite_session_screen(const struct elite_session *session) {
    return session ? session->screen : NULL;
}
