#define _GNU_SOURCE
#include <errno.h>
#include <limits.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

static int64_t now_ms(void) {
    struct timespec t;
    if (clock_gettime(CLOCK_MONOTONIC, &t) != 0) return -1;
    return (int64_t)t.tv_sec * 1000 + t.tv_nsec / 1000000;
}
static int ready(int fd, short events, int64_t deadline) {
    for (;;) {
        int64_t left = deadline - now_ms();
        if (left <= 0 || left > 10000) return -1;
        struct pollfd p = { .fd = fd, .events = events };
        int r = poll(&p, 1, (int)left);
        if (r > 0) return 0;
        if (r == 0 || errno != EINTR) return -1;
    }
}
static int transfer(int fd, unsigned char *data, size_t n, int writing, int64_t deadline) {
    while (n) {
        if (ready(fd, writing ? POLLOUT : POLLIN, deadline) != 0) return -1;
        ssize_t r = writing ? send(fd, data, n, MSG_NOSIGNAL) : recv(fd, data, n, 0);
        if (r < 0 && (errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK)) continue;
        if (r <= 0) return -1;
        data += r; n -= (size_t)r;
    }
    return 0;
}
int main(int argc, char **argv) {
    // Fixed EPQ1 operation. The launcher supplies the real Android UID,
    // not the guest UID emulated by PRoot. This is not a same-UID sandbox.
    static const unsigned char fixed[] = {
        'E','P','Q','1',2,4,'i','n','f','o',17,
        's','y','s','t','e','m','-','m','o','n','i','t','o','r','-','v','1'
    };
    unsigned char request[sizeof(fixed)];
    memcpy(request,fixed,sizeof(fixed));
    (void)argv;
    if (argc != 1) { fputs("elite-monitor-client: argumento inválido\n",stderr); return 2; }
    const char *path=getenv("ELITE_MONITOR_SOCKET");
    const char *uid_text=getenv("ELITE_MONITOR_UID");
    if (!uid_text || !*uid_text || strlen(uid_text)>10 ||
            strspn(uid_text,"0123456789")!=strlen(uid_text)) return 3;
    errno=0;
    unsigned long expected=strtoul(uid_text,NULL,10);
    if (errno || (unsigned long)(uid_t)expected!=expected || (uid_t)expected==(uid_t)-1) return 3;
    struct sockaddr_un addr = { .sun_family = AF_UNIX };
    if (!path || path[0] != '/' || strlen(path) >= sizeof(addr.sun_path)) {
        fputs("elite-monitor-client: serviço privado indisponível\n", stderr); return 3;
    }
    memcpy(addr.sun_path, path, strlen(path) + 1);
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    if (fd < 0) goto failure;
    int64_t deadline = now_ms() + 2500;
    if (connect(fd, (struct sockaddr *)&addr, sizeof(addr)) != 0) {
        if (errno != EINPROGRESS && errno != EAGAIN) goto failure;
        if (ready(fd, POLLOUT, deadline) != 0) goto failure;
        int error = 0; socklen_t len = sizeof(error);
        if (getsockopt(fd, SOL_SOCKET, SO_ERROR, &error, &len) != 0 || error) goto failure;
    }
    struct ucred peer;
    socklen_t len = sizeof(peer);
    if (getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &peer, &len) != 0 || peer.uid != (uid_t)expected) goto failure;
    if (transfer(fd, request, sizeof(request), 1, deadline) != 0 || shutdown(fd, SHUT_WR) != 0) goto failure;
    unsigned char header[5];
    if (transfer(fd, header, sizeof(header), 0, deadline) != 0) goto failure;
    uint32_t size = ((uint32_t)header[1] << 24) | ((uint32_t)header[2] << 16) |
                    ((uint32_t)header[3] << 8) | header[4];
    if (size > 8192u || (header[0] != 0 && header[0] != 2 && header[0] != 3)) goto failure;
    unsigned char *response = malloc(size ? size : 1);
    if (!response) goto failure;
    if (transfer(fd, response, size, 0, deadline) != 0) {
        free(response); goto failure;
    }
    close(fd);
    size_t written = fwrite(response, 1, size, header[0] ? stderr : stdout);
    free(response);
    return written == size ? header[0] : 3;
failure:
    if (fd >= 0) close(fd);
    fputs("elite-monitor-client: falha de comunicação com o serviço privado\n", stderr);
    return 3;
}
