package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import com.terminal.elite.engine.SessionController;
import com.terminal.elite.engine.SessionRegistry;
import com.terminal.elite.packages.CatalogRevisionStore;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/** Private PTY proof for the separately installed tree companion. */
public final class EliteTreeInstrumentation extends Instrumentation {
    private boolean expectAbsent;
    private long expectedVersion = -1, expectedRevision = -1;
    private String probeMode = "";
    private static final byte[] PROBE = "Terminal Elite: dados privados anteriores à atualização"
        .getBytes(StandardCharsets.UTF_8);

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        if (arguments != null) {
            expectAbsent = "true".equals(arguments.getString("expect_absent"));
            expectedVersion = Long.parseLong(arguments.getString("expect_version", "-1"));
            expectedRevision = Long.parseLong(arguments.getString("expect_revision", "-1"));
            probeMode = arguments.getString("probe_mode", "");
        }
        start();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static String quote(String path) {
        return "'" + path.replace("'", "'\\''") + "'";
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        EliteBlackNeonActivity activity = null;
        EliteTestApplication app = (EliteTestApplication) getTargetContext().getApplicationContext();
        int code = Activity.RESULT_CANCELED;
        try {
            check(EliteToolTestActivity.available(app) && !EliteToolTestActivity.hasGitCatalog(app) &&
                !EliteToolTestActivity.hasNodeCatalog(app), "Tree fixture catalog required");
            if (expectedRevision >= 0) {
                long floor = new CatalogRevisionStore(app).minimumRevision();
                check(floor == expectedRevision, "Unexpected catalog revision floor: " + floor);
                result.putString("revision_floor", Long.toString(floor));
            }
            if (expectedVersion >= 0) {
                long version = app.getPackageManager().getPackageInfo(
                    EliteToolTestActivity.FIXTURE, 0).getLongVersionCode();
                check(version == expectedVersion, "Unexpected installed APK version: " + version);
                result.putString("installed_version", Long.toString(version));
            }
            File binary = null;
            if (!expectAbsent) binary = EliteToolTestActivity.installedTree(app);
            activity = (EliteBlackNeonActivity) startActivitySync(new Intent(getTargetContext(),
                EliteBlackNeonActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SessionRegistry.Entry entry = app.sessions().selected();
            check(entry != null, "Private PTY missing");
            SessionController session = entry.controller();
            long ready = SystemClock.elapsedRealtime() + 10000;
            while (session.frame() == null && SystemClock.elapsedRealtime() < ready) Thread.sleep(50);
            check(session.frame() != null && session.state() == SessionController.State.RUNNING,
                "Private PTY not running");
            Path home = app.productHome().toPath();
            Path probe = home.resolve(".tree-update-proof");
            if ("create".equals(probeMode)) {
                Files.write(probe, PROBE, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                result.putString("data_probe", "ELITE_UPDATE_PROBE_CREATED");
            } else if ("check".equals(probeMode)) {
                check(Files.isRegularFile(probe) && Arrays.equals(PROBE, Files.readAllBytes(probe)),
                    "Private data changed or disappeared");
                result.putString("data_probe", "ELITE_UPDATE_PROBE_PRESERVED");
            } else {
                check(probeMode.isEmpty(), "Unknown probe mode");
            }
            Path project = Files.createTempDirectory(home, "tree-proof-");
            Path log = project.resolve("output");
            Path status = project.resolve("status");
            Files.createDirectory(project.resolve("sub"));
            Files.write(project.resolve("sub/arquivo.txt"), new byte[]{42});
            String body;
            if (expectAbsent) {
                body = "! command -v tree";
            } else {
                body = "command -v tree; test \"$(readlink -f \"$(command -v tree)\")\" = " +
                    quote(binary.getCanonicalPath()) + "; tree --version; tree -J sub";
            }
            String command = "(set -e; cd " + quote(project.toString()) + " || exit 125; " + body +
                ") >" + quote(log.toString()) + " 2>&1; printf '%s\\n' \"$?\" >" +
                quote(status.toString() + ".tmp") + " && mv " + quote(status.toString() + ".tmp") +
                " " + quote(status.toString()) + "\n";
            check(session.send(command.getBytes(StandardCharsets.UTF_8)), "PTY command not queued");
            long deadline = SystemClock.elapsedRealtime() + 15000;
            while (!Files.isRegularFile(status) && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50);
            String output = Files.isRegularFile(log) ?
                new String(Files.readAllBytes(log), StandardCharsets.UTF_8) : "(no output)";
            check(Files.isRegularFile(status), "PTY timed out: " + output);
            check("0".equals(new String(Files.readAllBytes(status), StandardCharsets.US_ASCII).trim()),
                "PTY command failed: " + output);
            if (!expectAbsent) check(output.contains("tree v2.3.2") && output.contains("arquivo.txt"),
                "Unexpected tree output: " + output);
            result.putString("output", output);
            result.putString("stream", expectAbsent ? "ELITE_TREE_ABSENT_PTY_OK\n" : "ELITE_TREE_PRIVATE_PTY_OK\n");
            code = Activity.RESULT_OK;
        } catch (Exception | AssertionError error) {
            result.putString("stream", "ELITE_TREE_PRIVATE_PTY_FAILED: " + error + "\n");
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
