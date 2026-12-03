package com.terminal.elite.packages;

import android.content.Context;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;

/** Private, bounded EPQ1 read-only IPC. Same-UID processes are not a security
 * boundary; this endpoint does not expose credentials or mutate packages. */
public final class PackageQuerySocket implements Closeable {
    public interface Backend {
        String query(String[] tokens) throws IOException, GeneralSecurityException;
    }
    private static final int LIMIT = 512 * 1024;
    private final File directory, path;
    private final LocalSocket owner;
    private final LocalServerSocket listener;
    private final StructStat identity;
    private final Backend backend;
    private final Thread worker;
    private volatile boolean closed;
    private LocalSocket active;

    public PackageQuerySocket(Context context, Backend backend) throws IOException {
        this.backend = backend;
        directory = Files.createTempDirectory(context.getCacheDir().getCanonicalFile().toPath(),
            "pq-").toFile();
        path = new File(directory, "s");
        LocalSocket socket = new LocalSocket();
        LocalServerSocket server = null;
        try {
            Os.chmod(directory.getPath(), 0700);
            if (path.getPath().getBytes(StandardCharsets.UTF_8).length > 107)
                throw new IOException("IPC path too long");
            socket.bind(new LocalSocketAddress(path.getPath(), LocalSocketAddress.Namespace.FILESYSTEM));
            Os.chmod(path.getPath(), 0600);
            identity = Os.lstat(path.getPath());
            if (!OsConstants.S_ISSOCK(identity.st_mode) || identity.st_uid != android.os.Process.myUid()
                    || (identity.st_mode & 0777) != 0600)
                throw new IOException("Unexpected IPC endpoint");
            server = new LocalServerSocket(socket.getFileDescriptor());
        } catch (Exception failure) {
            if (server != null) try { server.close(); } catch (IOException ignored) { }
            try { socket.close(); } catch (IOException ignored) { }
            // Fresh exclusive directory; never delete a preexisting path.
            path.delete();
            directory.delete();
            throw new IOException("Private package IPC unavailable", failure);
        }
        owner = socket;
        listener = server;
        worker = new Thread(this::serve, "elite-package-query");
        worker.setDaemon(true);
        worker.start();
    }

    public String endpoint() { return path.getPath(); }
    public boolean isClosed() { return closed; }

    private void serve() {
        try {
            while (!closed) {
                LocalSocket accepted;
                try { accepted = listener.accept(); }
                catch (IOException failure) { return; }
                try (LocalSocket peer = accepted) {
                    synchronized (this) {
                        if (closed) return;
                        active = peer;
                    }
                    if (peer.getPeerCredentials().getUid() == android.os.Process.myUid())
                        handle(peer);
                } catch (IOException | RuntimeException failure) {
                    if (closed) return;
                    // A malformed or disconnected peer cannot terminate the service.
                } finally {
                    synchronized (this) { active = null; }
                }
            }
        } finally {
            if (!closed) close();
        }
    }

    private static int read(LocalSocket peer, InputStream in, long deadline) throws IOException {
        long left = deadline - SystemClock.elapsedRealtime();
        if (left <= 0) throw new IOException("IPC request timeout");
        peer.setSoTimeout((int)left);
        return in.read();
    }

    private void handle(LocalSocket peer) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + 2000;
        InputStream in = peer.getInputStream();
        int status = 0;
        String response;
        try {
            for (byte b : new byte[]{'E','P','Q','1'})
                if (read(peer, in, deadline) != b) throw new IllegalArgumentException();
            int count = read(peer, in, deadline);
            if (count < 1 || count > 2) throw new IllegalArgumentException();
            String[] tokens = new String[count];
            for (int i = 0; i < count; i++) {
                int size = read(peer, in, deadline);
                if (size < 1 || size > 64) throw new IllegalArgumentException();
                StringBuilder token = new StringBuilder(size);
                for (int j = 0; j < size; j++) {
                    int c = read(peer, in, deadline);
                    if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' ||
                            c == '.' || c == '_' || c == '-')) throw new IllegalArgumentException();
                    token.append((char)c);
                }
                tokens[i] = token.toString();
            }
            if (read(peer, in, deadline) != -1) throw new IllegalArgumentException();
            // Explicit allowlist independent of the supplied backend.
            if (!java.util.Arrays.asList("help", "list", "search", "info", "plan").contains(tokens[0]))
                throw new IllegalArgumentException();
            response = backend.query(tokens);
        } catch (IllegalArgumentException rejected) {
            status = 2; response = "Consulta inválida ou operação não suportada.\n";
        } catch (IOException | GeneralSecurityException rejected) {
            status = 3; response = "Catálogo ou inventário não disponível/verificado.\n";
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > LIMIT) {
            status = 3; bytes = "Resposta excede o limite.\n".getBytes(StandardCharsets.UTF_8);
        }
        peer.setSoTimeout(2000);
        DataOutputStream out = new DataOutputStream(peer.getOutputStream());
        out.writeByte(status);
        out.writeInt(bytes.length);
        out.write(bytes);
        out.flush();
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (active != null) try { active.close(); } catch (IOException ignored) { }
        try { listener.close(); } catch (IOException ignored) { }
        try { owner.close(); } catch (IOException ignored) { }
        try {
            StructStat current = Os.lstat(path.getPath());
            if (current.st_ino == identity.st_ino && current.st_dev == identity.st_dev &&
                    current.st_uid == identity.st_uid && OsConstants.S_ISSOCK(current.st_mode)) {
                if (!path.delete()) return;
                directory.delete();
            }
        } catch (android.system.ErrnoException ignored) { }
    }
}
