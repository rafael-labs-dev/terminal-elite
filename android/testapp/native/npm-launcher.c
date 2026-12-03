#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

int main(int argc, char **argv) {
    const char *node = getenv("ELITE_NODE_EXECUTABLE");
    const char *npm = getenv("ELITE_NPM_CLI");
    if (!node || node[0] != '/' || !npm || npm[0] != '/') {
        fputs("npm: o pacote Node.js não está disponível nesta sessão\n", stderr);
        return 126;
    }

    char **args = calloc((size_t)argc + 2, sizeof(*args));
    if (!args) {
        perror("npm");
        return 1;
    }
    args[0] = (char *)node;
    args[1] = (char *)npm;
    for (int i = 1; i < argc; i++) {
        args[i + 1] = argv[i];
    }
    execv(node, args);

    int error = errno;
    perror("npm: node");
    free(args);
    return error == ENOENT ? 127 : 126;
}
