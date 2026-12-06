#ifndef ELITE_SESSION_H
#define ELITE_SESSION_H

#include "elite_screen.h"

#include <sys/types.h>

struct elite_session;

enum elite_session_event {
    ELITE_SESSION_ERROR = -1,
    ELITE_SESSION_IDLE,
    ELITE_SESSION_OUTPUT,
    ELITE_SESSION_EOF
};

struct elite_session *elite_session_start(const char *executable, char *const argv[],
    char *const envp[], const char *directory, unsigned rows, unsigned columns);
/* Ends the owned original process group before reaping the leader.
 * Detached jobs or other process groups are outside this guarantee. */
void elite_session_destroy(struct elite_session *session);
/* Resize the PTY and both screen buffers as a single operation.
 * Screen pointers obtained before a successful resize become invalid. */
int elite_session_resize(struct elite_session *session, unsigned rows, unsigned columns);

/* One thread owns the session. Poll timeouts are in milliseconds; -1 waits
 * indefinitely. OUTPUT also reports geometry committed without PTY bytes. */
enum elite_session_event elite_session_poll(struct elite_session *session, int timeout);
/* Returns bytes accepted. A short write or EAGAIN leaves the remainder with the caller. */
ssize_t elite_session_write(struct elite_session *session, const void *bytes, size_t length);
/* Returns 1 with a cached wait status, 0 while running, or -1 on error.
 * On leader exit, terminates the original process group before reaping.
 * The caller must exclusively own the child and must not auto-reap SIGCHLD. */
int elite_session_reap(struct elite_session *session, int *status);
const struct elite_screen *elite_session_screen(const struct elite_session *session);

#endif
