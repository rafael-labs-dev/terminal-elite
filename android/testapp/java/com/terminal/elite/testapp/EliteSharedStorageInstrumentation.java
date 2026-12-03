package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Environment;
import com.terminal.elite.product.RuntimeEnvironment;
import com.terminal.elite.product.StorageLocations;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

public final class EliteSharedStorageInstrumentation extends Instrumentation {
    private boolean expectGrant;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        expectGrant = args != null && "yes".equals(args.getString("grant"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            RuntimeEnvironment runtime = RuntimeEnvironment.prepare(getTargetContext());
            if (StorageLocations.sharedGranted(getTargetContext()) != expectGrant)
                throw new IOException("Unexpected Android permission state");
            if (!StorageLocations.resolve(getTargetContext(), runtime.home(), runtime.home()).equals(runtime.home()))
                throw new IOException("Private HOME unavailable");
            File shared = Environment.getExternalStorageDirectory().getCanonicalFile();
            if (expectGrant) {
                File fixture = Files.createTempDirectory(shared.toPath(), "elite-stage7-fixture-").toFile();
                try {
                    if (!StorageLocations.resolve(getTargetContext(), runtime.home(), fixture).equals(fixture))
                        throw new IOException("Fixture could not be resolved");
                    Process shell = new ProcessBuilder(runtime.shell().getPath(), "-c", "printf elite > probe.txt")
                        .directory(fixture).start();
                    if (!shell.waitFor(5, TimeUnit.SECONDS)) {
                        shell.destroyForcibly();
                        throw new IOException("Shell fixture timeout");
                    }
                    if (shell.exitValue() != 0 || !new File(fixture, "probe.txt").isFile())
                        throw new IOException("Shell could not write fixture");
                } finally {
                    Files.deleteIfExists(new File(fixture, "probe.txt").toPath());
                    Files.deleteIfExists(fixture.toPath());
                }
            } else {
                boolean rejected = false;
                try { StorageLocations.resolve(getTargetContext(), runtime.home(), shared); }
                catch (IOException expected) { rejected = true; }
                if (!rejected) throw new IOException("Shared root exposed without permission");
            }
            result.putString("stream", expectGrant ? "ELITE_SHARED_GRANTED_OK\n" : "ELITE_SHARED_DENIED_OK\n");
            code = Activity.RESULT_OK;
        } catch (Exception error) {
            result.putString("stream", "ELITE_SHARED_FAILED: " + error.getClass().getSimpleName() + "\n");
        }
        finish(code, result);
    }
}
