#define _GNU_SOURCE
#include "elite_pty.h"

#include <errno.h>
#include <fcntl.h>
#include <stdlib.h>
#include <signal.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <unistd.h>

int elite_pty_resize(int master, unsigned short rows, unsigned short cols) {
    if (rows == 0 || cols == 0) {
        errno = EINVAL;
        return -1;
    }
    struct winsize size = {.ws_row = rows, .ws_col = cols};
    return ioctl(master, TIOCSWINSZ, &size);
}

static void child_failure(int error_fd) {
    int error = errno;
    ssize_t sent;
    do {
        sent = write(error_fd, &error, sizeof(error));
    } while (sent == -1 && errno == EINTR);
    _exit(127);
}

int elite_pty_start(struct elite_pty *session, const char *executable,
                    char *const argv[], char *const envp[],
                    const char *directory, unsigned short rows, unsigned short cols) {
    if (!session) {
        errno = EINVAL;
        return -1;
    }
    *session = (struct elite_pty){.master = -1, .child = -1};
    if (!executable || !argv || !argv[0] || !envp || !directory || !rows || !cols) {
        errno = EINVAL;
        return -1;
    }
    /* The owner must retain waitable children; automatic SIGCHLD reaping
     * would invalidate the numeric process-group identity. Never alter the
     * process-wide signal disposition from this library. */
    struct sigaction child_action;
    if (sigaction(SIGCHLD, NULL, &child_action) < 0) return -1;
    if (child_action.sa_handler == SIG_IGN || (child_action.sa_flags & SA_NOCLDWAIT)) {
        errno = ECHILD;
        return -1;
    }
    int master = posix_openpt(O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (master < 0) return -1;

    char path[128];
    if (grantpt(master) < 0 || unlockpt(master) < 0) goto fail_master;
    int name_error = ptsname_r(master, path, sizeof(path));
    if (name_error != 0) {
        errno = name_error;
        goto fail_master;
    }
    if (elite_pty_resize(master, rows, cols) < 0) goto fail_master;

    int error_pipe[2];
    if (pipe2(error_pipe, O_CLOEXEC) < 0) goto fail_master;

    /* Keep the startup error channel away from the standard descriptors. */
    int error_fd = fcntl(error_pipe[1], F_DUPFD_CLOEXEC, 3);
    int duplicate_error = errno;
    close(error_pipe[1]);
    if (error_fd < 0) {
        close(error_pipe[0]);
        errno = duplicate_error;
        goto fail_master;
    }

    pid_t child = fork();
    if (child == 0) {
        close(error_pipe[0]);
        close(master);
        if (setsid() < 0) child_failure(error_fd);
        int slave = open(path, O_RDWR | O_NOCTTY);
        if (slave < 0 || ioctl(slave, TIOCSCTTY, 0) < 0) child_failure(error_fd);
        for (int fd = STDIN_FILENO; fd <= STDERR_FILENO; fd++) {
            if (dup2(slave, fd) < 0) child_failure(error_fd);
        }
        if (slave > STDERR_FILENO) close(slave);
        if (chdir(directory) < 0) child_failure(error_fd);
        execve(executable, argv, envp);
        child_failure(error_fd);
    }

    int startup_error = errno;
    close(error_fd);
    if (child > 0) {
        ssize_t count;
        do {
            count = read(error_pipe[0], &startup_error, sizeof(startup_error));
        } while (count < 0 && errno == EINTR);
        if (count == 0) {
            close(error_pipe[0]);
            *session = (struct elite_pty){.master = master, .child = child};
            return 0;
        }
        if (count != sizeof(startup_error))
            startup_error = count < 0 ? errno : EIO;
    }
    close(error_pipe[0]);
    close(master);
    if (child > 0) {
        while (waitpid(child, NULL, 0) < 0 && errno == EINTR) {}
    }
    errno = startup_error;
    return -1;

fail_master: {
        int error = errno;
        close(master);
        errno = error;
        return -1;
    }
}
