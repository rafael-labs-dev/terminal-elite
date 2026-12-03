#ifndef ELITE_PTY_H
#define ELITE_PTY_H

#include <sys/types.h>

struct elite_pty {
    int master;
    pid_t child;
};

/* The caller owns the master descriptor and must exclusively reap the child.
 * Successful startup creates a session/process group led by the child.
 * Automatic SIGCHLD reaping is not supported. */
int elite_pty_start(struct elite_pty *session, const char *executable,
                    char *const argv[], char *const envp[],
                    const char *directory, unsigned short rows, unsigned short cols);
int elite_pty_resize(int master, unsigned short rows, unsigned short cols);

#endif
