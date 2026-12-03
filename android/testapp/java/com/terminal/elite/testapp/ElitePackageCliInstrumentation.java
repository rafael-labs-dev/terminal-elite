package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Bundle;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import com.terminal.elite.engine.SessionController;
import java.io.DataInputStream;
import java.io.File;
import java.io.InputStream;
import android.os.ParcelFileDescriptor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** End-to-end tests from the real private PTY; no package mutation. */
public final class ElitePackageCliInstrumentation extends Instrumentation {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static String quote(Path path) {
        return "'" + path.toString().replace("'", "'\\''") + "'";
    }
    private static String command(SessionController session, Path root, String id,
            String command, int expected) throws Exception {
        Path log = root.resolve(id + ".log"), status = root.resolve(id + ".status");
        String line = "( " + command + " ) >" + quote(log) + " 2>&1; printf '%s\\n' \"$?\" >" +
            quote(root.resolve(id + ".tmp")) + " && mv " + quote(root.resolve(id + ".tmp")) +
            " " + quote(status) + "\n";
        check(session.send(line.getBytes(StandardCharsets.UTF_8)), "PTY input rejected");
        long deadline = SystemClock.elapsedRealtime() + 12000;
        while (!Files.isRegularFile(status) && SystemClock.elapsedRealtime() < deadline)
            Thread.sleep(50);
        check(Files.isRegularFile(status), "PTY timed out: " + id);
        String output = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        String code = new String(Files.readAllBytes(status), StandardCharsets.US_ASCII).trim();
        check(Integer.toString(expected).equals(code), id + " exit=" + code + " output=" + output);
        return output;
    }
    private static void malformed(String endpoint, byte[] bytes) throws Exception {
        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress(endpoint, LocalSocketAddress.Namespace.FILESYSTEM));
            socket.setSoTimeout(4000);
            socket.getOutputStream().write(bytes);
            socket.shutdownOutput();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            check(in.readUnsignedByte() == 2, "Malformed IPC request accepted");
            int size = in.readInt();
            check(size > 0 && size <= 512, "Malformed request response bounds");
            in.readFully(new byte[size]);
        }
    }
    private void checkForeignUid(String endpoint, Bundle result) throws Exception {
        // The test socket is still live when the shell UID attempts a real
        // connection. Do not grant the shell access to the private directory.
        check(endpoint.matches("/[a-zA-Z0-9/._-]+"), "Unexpected endpoint path");
        String command = "id -u; toybox nc -U -w 2 -W 2 '" + endpoint +
            "' </dev/null 2>&1; printf 'external_exit=%s\\n' \"$?\"";
        ParcelFileDescriptor fd = getUiAutomation().executeShellCommand(command);
        String output;
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[128];
            int count;
            while ((count = in.read(buffer)) != -1) {
                check(bytes.size() + count <= 2048, "Unexpected shell output");
                bytes.write(buffer, 0, count);
            }
            output = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        }
        check(output.startsWith("2000\n") && output.contains("Permission denied") &&
            !output.contains("external_exit=0"), "Foreign UID connection not proved refused: " + output);
        result.putString("foreign_uid", "ELITE_IPC_FOREIGN_UID_DENIED");
        result.putString("foreign_uid_output", output);
    }

    private static void slowPeer(String endpoint) throws Exception {
        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress(endpoint, LocalSocketAddress.Namespace.FILESYSTEM));
            socket.setSoTimeout(4500);
            socket.getOutputStream().write(new byte[]{'E','P'});
            DataInputStream in = new DataInputStream(socket.getInputStream());
            long start = SystemClock.elapsedRealtime();
            check(in.readUnsignedByte() == 3, "Incomplete request not refused");
            int size = in.readInt();
            check(size > 0 && size <= 512, "Timeout response out of bounds");
            in.readFully(new byte[size]);
            check(SystemClock.elapsedRealtime() - start <= 4000, "Server request timeout exceeded");
        }
    }

    private static void awaitWorkerStopped() throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 3000;
        do {
            boolean alive = false;
            for (Thread thread : Thread.getAllStackTraces().keySet()) {
                if (thread.isAlive() && "elite-package-query".equals(thread.getName())) alive = true;
            }
            if (!alive) return;
            Thread.sleep(50);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("IPC worker remained alive after close");
    }

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        EliteTestApplication app = (EliteTestApplication)getTargetContext().getApplicationContext();
        EliteBlackNeonActivity activity = null;
        int code = Activity.RESULT_CANCELED;
        try {
            activity = (EliteBlackNeonActivity)startActivitySync(new Intent(getTargetContext(),
                EliteBlackNeonActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SessionController session = app.sessions().selected().controller();
            long deadline = SystemClock.elapsedRealtime() + 10000;
            while (session.frame() == null && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50);
            check(session.frame() != null, "PTY unavailable");
            Path root = Files.createTempDirectory(app.productHome().toPath(), "pkg-cli-proof-");
            String endpoint = app.packageEndpoint();
            StructStat socket = Os.lstat(endpoint);
            StructStat dir = Os.lstat(new File(endpoint).getParent());
            check(OsConstants.S_ISSOCK(socket.st_mode) && (socket.st_mode & 0777) == 0600 &&
                (dir.st_mode & 0777) == 0700 && socket.st_uid == android.os.Process.myUid(),
                "Unexpected endpoint permissions");
            result.putString("endpoint", endpoint);
            checkForeignUid(endpoint, result);
            check(command(session, root, "help", "command -v elite-pkg && elite-pkg help", 0)
                .contains("Consultas disponíveis"), "CLI help missing");
            boolean catalog = EliteToolTestActivity.available(app);
            String list = command(session, root, "list", "elite-pkg list", catalog ? 0 : 3);
            if (catalog) {
                check(list.contains("com.terminal.elite.engine.fixture") &&
                    list.contains("NÃO_INSTALADO"), "Authenticated fixture inventory not returned");
                check(command(session, root, "search", "elite-pkg search fixture", 0)
                    .contains("com.terminal.elite.engine.fixture"), "Search failed");
                check(command(session, root, "info", "elite-pkg info com.terminal.elite.engine.fixture", 0)
                    .contains("SHA-256 do pacote:"), "Info failed");
                check(command(session, root, "plan", "elite-pkg plan com.terminal.elite.engine.fixture", 0)
                    .contains("INSTALAR com.terminal.elite.engine.fixture"), "Plan failed");
            } else {
                check(list.contains("não disponível/verificado"), "Unavailable catalog not reported");
            }
            result.putString("list", list);
            command(session, root, "mutation", "elite-pkg install com.terminal.elite.engine.fixture", 2);
            command(session, root, "invalid", "elite-pkg search '../x;id'", 2);
            malformed(endpoint, new byte[]{'E','P','Q','1',3});
            malformed(endpoint, new byte[]{'E','P','Q','1',1,65});
            malformed(endpoint, new byte[]{'E','P','Q','1',1,4,'l','i','s','t','x'});
            malformed(endpoint, new byte[]{'E','P','Q','1',2,4,'i','n','f','o',1,';'});
            slowPeer(endpoint);
            result.putString("slow_peer", "ELITE_IPC_TIMEOUT_OK");
            check(command(session, root, "after-malformed", "elite-pkg help", 0)
                .contains("Consultas disponíveis"), "Malformed request disrupted endpoint");
            app.closePackageSocket();
            check(!new File(endpoint).exists(), "Endpoint left after close");
            awaitWorkerStopped();
            command(session, root, "closed", "elite-pkg help", 3);
            String next = app.packageEndpoint();
            check(!next.equals(endpoint), "Stale endpoint reused");
            app.closePackageSocket();
            check(!new File(next).exists(), "New endpoint left after close");
            awaitWorkerStopped();
            result.putString("lifecycle", "ELITE_IPC_WORKER_STOPPED");
            result.putString("stream", "ELITE_PACKAGE_CLI_PTY_OK\n");
            code = Activity.RESULT_OK;
        } catch (Exception | AssertionError error) {
            result.putString("stream", "ELITE_PACKAGE_CLI_PTY_FAILED: " + error + "\n");
        } finally {
            app.closePackageSocket();
            app.sessions().close();
            if (activity != null) {
                EliteBlackNeonActivity closing = activity;
                runOnMainSync(closing::finish);
            }
        }
        finish(code, result);
    }
}
