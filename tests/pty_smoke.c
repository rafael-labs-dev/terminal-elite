#include "../native/elite_pty.h"

#include <assert.h>
#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

int main(void) {
    struct elite_pty session;
    char *const args[] = {"sh", "-c", "read x; test -t 0 && test -t 1 && printf 'cwd=%s\n' \"$PWD\" && stty size && printf 'input=%s\n' \"$x\"", NULL};
    char *const environment[] = {"PATH=/usr/bin:/bin", "TERM=xterm", NULL};

    assert(elite_pty_start(&session, NULL, args, environment, "/", 24, 80) < 0);
    assert(errno == EINVAL && session.master == -1 && session.child == -1);
    assert(elite_pty_start(&session, "/missing-elite-shell", args, environment, "/", 24, 80) < 0);
    assert(errno == ENOENT && session.master == -1 && session.child == -1);
    assert(elite_pty_start(&session, "/bin/sh", args, environment, "/", 0, 80) < 0);
    assert(errno == EINVAL);
    assert(elite_pty_start(&session, "/bin/sh", args, environment, "/", 24, 80) == 0);
    assert(elite_pty_resize(session.master, 41, 97) == 0);
    assert(write(session.master, "elite\n", 6) == 6);

    char output[1024];
    size_t length = 0;
    ssize_t count;
    while ((count = read(session.master, output + length, sizeof(output) - length - 1)) > 0)
        length += (size_t)count;
    output[length] = '\0';

    int status;
    assert(waitpid(session.child, &status, 0) == session.child);
    assert(WIFEXITED(status) && WEXITSTATUS(status) == 0);
    close(session.master);
    assert(strstr(output, "cwd=/\r\n41 97\r\ninput=elite\r\n"));
    puts("PTY: shell, diretório, entrada, saída, redimensionamento e falha de execução verificados.");
}
