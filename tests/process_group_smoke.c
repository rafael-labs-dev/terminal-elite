#define _POSIX_C_SOURCE 200809L
#include "../native/elite_session.h"
#include <assert.h>
#include <errno.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

static int fixture(void) {
    int ready[2];
    if (pipe(ready) < 0) return 100;
    if (signal(SIGHUP, SIG_IGN) == SIG_ERR) return 101;
    pid_t descendant = fork();
    if (descendant < 0) return 102;
    if (!descendant) {
        close(ready[0]);
        if (write(ready[1], "r", 1) != 1) _exit(103);
        close(ready[1]);
        for (;;) pause();
    }
    close(ready[1]);
    char ack;
    if (read(ready[0], &ack, 1) != 1) return 104;
    close(ready[0]);
    printf("PID=%ld\n", (long)descendant);
    fflush(stdout);
    if (getchar() == EOF) return 105;
    return 23;
}

static struct elite_session *start(void) {
    char *const argv[] = {"process_group_smoke", "--fixture", NULL};
    char *const env[] = {"PATH=/usr/bin:/bin", "TERM=xterm", NULL};
    struct elite_session *s = elite_session_start("/proc/self/exe", argv, env, "/", 4, 80);
    assert(s);
    return s;
}

static pid_t read_pid(struct elite_session *s) {
    for (int i = 0; i < 50; ++i) {
        assert(elite_session_poll(s, 100) != ELITE_SESSION_ERROR);
        const struct elite_cell *cells = elite_screen_cells(elite_session_screen(s));
        char line[81];
        for (int k = 0; k < 80; ++k) {
            unsigned cp = cells[k].codepoint;
            line[k] = cp < 128 && cp ? (char)cp : ' ';
        }
        line[80] = 0;
        long pid = 0;
        if (sscanf(line, "PID=%ld", &pid) == 1 && pid > 1) {
            unsigned row, col;
            elite_screen_cursor(elite_session_screen(s), &row, &col);
            if (row > 0) return (pid_t)pid;
        }
    }
    assert(!"fixture did not report descendant");
    return -1;
}

static void verify_killed(pid_t pid) {
    for (int i = 0; i < 100; ++i) {
        int status = 0;
        pid_t r = waitpid(pid, &status, WNOHANG);
        if (r == pid) {
            assert(WIFSIGNALED(status) && WTERMSIG(status) == SIGKILL);
            return;
        }
        assert(r == 0 || (r < 0 && errno == ECHILD));
        struct timespec delay = {.tv_nsec=10000000};
        nanosleep(&delay, NULL);
    }
    assert(!"descendant not killed/reaped");
}

int main(int argc, char **argv) {
    if (argc == 2 && strcmp(argv[1], "--fixture") == 0) return fixture();
    /* Only the test process is a subreaper; never set this globally in the app. */
    assert(prctl(PR_SET_CHILD_SUBREAPER, 1, 0, 0, 0) == 0);
    struct elite_session *a = start(), *b = start();
    pid_t pa = read_pid(a), pb = read_pid(b);
    assert(pa != pb);
    elite_session_destroy(a);
    verify_killed(pa);
    assert(kill(pb, 0) == 0);
    assert(elite_session_reap(b, NULL) == 0);
    assert(elite_session_write(b, "x\n", 2) == 2);
    int status = 0, result = 0;
    for (int i = 0; i < 100 && result == 0; ++i) {
        result = elite_session_reap(b, &status);
        assert(result >= 0);
        if (!result) {
            struct timespec delay = {.tv_nsec=10000000};
            nanosleep(&delay, NULL);
        }
    }
    assert(result == 1 && WIFEXITED(status) && WEXITSTATUS(status) == 23);
    verify_killed(pb);
    assert(elite_session_reap(b, &status) == 1 && WEXITSTATUS(status) == 23);
    enum elite_session_event event = ELITE_SESSION_IDLE;
    for (int i = 0; i < 50 && event != ELITE_SESSION_EOF; ++i)
        event = elite_session_poll(b, 100);
    assert(event == ELITE_SESSION_EOF);
    elite_session_destroy(b);
    struct sigaction original, ignored = {.sa_handler=SIG_IGN};
    sigemptyset(&ignored.sa_mask);
    assert(sigaction(SIGCHLD, &ignored, &original) == 0);
    char *const args[] = {"sh", NULL}, *const env[] = {"TERM=xterm", NULL};
    assert(!elite_session_start("/bin/sh", args, env, "/", 4, 80) && errno == ECHILD);
    assert(sigaction(SIGCHLD, &original, NULL) == 0);
    puts("Group cleanup: explicit close, natural exit, cached status, EOF, isolation and auto-reap rejection passed.");
}
