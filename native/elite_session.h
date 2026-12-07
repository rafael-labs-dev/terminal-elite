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

enum elite_resize_status {
    ELITE_RESIZE_INITIAL, ELITE_RESIZE_PENDING, ELITE_RESIZE_APPLIED,
    ELITE_RESIZE_REJECTED, ELITE_RESIZE_CANCELLED
};
enum elite_resize_wait {
    ELITE_RESIZE_READY, ELITE_RESIZE_FOOTER_PREFIX, ELITE_RESIZE_FOOTER, ELITE_RESIZE_CURSOR
};
struct elite_geometry {
    uint64_t requested, applied, output_bytes, applied_at;
    unsigned rows, columns;
    enum elite_resize_status status;
    enum elite_resize_wait wait;
    int error;
};
/* Requests are numbered by the owner. Operational failures are recorded
 * as rejections while the last committed screen remains available. */
int elite_session_request_resize(struct elite_session *session,uint64_t revision,
                                 unsigned rows,unsigned columns);
struct elite_geometry elite_session_geometry(const struct elite_session *session);

/* One thread owns the session. Poll timeouts are in milliseconds; -1 waits
 * indefinitely. OUTPUT also reports geometry committed without PTY bytes. */
enum elite_session_event elite_session_poll(struct elite_session *session, int timeout);
/* Returns bytes accepted. A short write or EAGAIN leaves the remainder with the caller. */
ssize_t elite_session_write(struct elite_session *session, const void *bytes, size_t length);
/* Returns 1 with a cached wait status, 0 while running, or -1 on error.
 * On leader exit, terminates the original process group before reaping.
 * The caller must exclusively own the child and must not auto-reap SIGCHLD. */
int elite_session_reap(struct elite_session *session, int *status);
bool elite_session_set_history_lines(struct elite_session *session,unsigned lines);
const struct elite_screen *elite_session_screen(const struct elite_session *session);

#endif
