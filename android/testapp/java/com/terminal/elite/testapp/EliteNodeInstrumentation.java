package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.SessionRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Exercises the installed, verified optional runtime in a real private PTY.
 * Never installs packages or changes Android permissions itself. */
public final class EliteNodeInstrumentation extends Instrumentation {
    private static final String[] FIXTURE = {
        "package.json", "package-lock.json", "server.cjs", "server.test.cjs"
    };

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static String quote(Path path) {
        return "'" + path.toAbsolutePath().toString().replace("'", "'\\''") + "'";
    }

    private static String readLog(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return "(log unavailable)";
        byte[] bytes = new byte[8192];
        int length = 0;
        try (InputStream in = Files.newInputStream(path)) {
            while (length < bytes.length) {
                int count = in.read(bytes, length, bytes.length - length);
                if (count < 0) break;
                length += count;
            }
        }
        return new String(bytes, 0, length, StandardCharsets.UTF_8);
    }

    private static String run(SessionController session, Path project, String label,
            String command, long timeoutMs) throws Exception {
        Path log = project.resolve(label + ".log");
        Path partial = project.resolve(label + ".status.tmp");
        Path status = project.resolve(label + ".status");
        check(!Files.exists(status), "Unexpected stale status file");
        String line = "(set -e; cd " + quote(project) + " || exit 125; " + command + ") >" +
            quote(log) + " 2>&1; printf '%s\\n' \"$?\" >" + quote(partial) +
            " && mv " + quote(partial) + " " + quote(status) + "\n";
        check(session.send(line.getBytes(StandardCharsets.UTF_8)), "PTY command not queued: " + label);
        long end = SystemClock.elapsedRealtime() + timeoutMs;
        while (!Files.isRegularFile(status) && SystemClock.elapsedRealtime() < end) {
            if (session.state() != SessionController.State.RUNNING) break;
            Thread.sleep(100);
        }
        String output = readLog(log);
        check(Files.isRegularFile(status), label + " timed out or PTY ended: " + output);
        String exit = new String(Files.readAllBytes(status), StandardCharsets.US_ASCII).trim();
        check(exit.equals("0"), label + " exit=" + exit + ": " + output);
        return output;
    }

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        EliteBlackNeonActivity activity = null;
        EliteTestApplication app = (EliteTestApplication) getTargetContext().getApplicationContext();
        int code = Activity.RESULT_CANCELED;
        try {
            check(Build.VERSION.SDK_INT >= 29, "Node fixture requires Android API 29+");
            check(EliteToolTestActivity.hasNodeCatalog(app), "Node fixture catalog unavailable");
            activity = (EliteBlackNeonActivity) startActivitySync(
                new Intent(getTargetContext(), EliteBlackNeonActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SessionRegistry.Entry entry = app.sessions().selected();
            check(entry != null, "No private session");
            SessionController session = entry.controller();
            long ready = SystemClock.elapsedRealtime() + 10000;
            while (session.frame() == null && SystemClock.elapsedRealtime() < ready) Thread.sleep(50);
            check(session.frame() != null && session.state() == SessionController.State.RUNNING,
                "Private PTY not running");

            Path project = Files.createTempDirectory(app.productHome().toPath(), "node-smoke-");
            result.putString("project", project.toString());
            for (String name : FIXTURE) {
                try (InputStream in = app.getAssets().open("node-smoke/" + name)) {
                    Files.copy(in, project.resolve(name));
                }
            }
            byte[] lock = Files.readAllBytes(project.resolve("package-lock.json"));
            String versions = run(session, project, "versions",
                "command -v node; command -v npm; node --version; npm --version; " +
                "node -p 'process.platform + \" \" + process.arch'", 30000);
            check(Arrays.asList(versions.split("\\r?\\n")).contains("v24.22.3"), "Unexpected Node version: " + versions);
            check(Arrays.asList(versions.split("\\r?\\n")).contains("11.19.1"), "Unexpected npm version: " + versions);
            result.putString("versions", versions);

            String install = run(session, project, "npm-ci",
                "npm ci --ignore-scripts --no-audit --no-fund --cache .npm-smoke-cache", 180000);
            check(Files.isRegularFile(project.resolve("node_modules/picocolors/package.json")),
                "Locked dependency missing");
            check(Arrays.equals(lock, Files.readAllBytes(project.resolve("package-lock.json"))),
                "npm ci changed the lockfile");
            result.putString("npm_ci", install);
            String tests = run(session, project, "npm-test", "npm test", 60000);
            check(tests.contains("serves a response using the installed npm dependency"),
                "Expected HTTP test not reported: " + tests);
            result.putString("npm_test", tests);
            result.putString("stream", "ELITE_NODE_PRIVATE_PTY_OK\n");
            code = Activity.RESULT_OK;
        } catch (Throwable failure) {
            result.putString("stream", "ELITE_NODE_PRIVATE_PTY_FAILED: " + failure + "\n");
        } finally {
            app.sessions().close();
            if (activity != null) {
                EliteBlackNeonActivity closing = activity;
                runOnMainSync(closing::finish);
            }
        }
        finish(code, result);
    }
}
