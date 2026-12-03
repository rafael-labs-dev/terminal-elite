package com.terminal.elite.packages;

import android.content.Context;
import android.content.IntentSender;
import android.content.Intent;
import android.net.Uri;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Set;

/** Stages a verified tool for Android's interactive package installer. */
public final class ToolInstall {
    private static final long MAX_APK_BYTES = 128L * 1024 * 1024;

    private ToolInstall() {}

    /** The same read-only plan is available to UI and future CLI callers. */
    public static List<SignedPackageIndex.Entry> plan(Context context,
            SignedPackageIndex index, ToolTrust trust, Set<String> declaredQueries,
            String packageName) throws GeneralSecurityException {
        return index.planInstall(packageName, InstalledTool.managedVersions(
            context.getPackageManager(), index, trust, declaredQueries));
    }

    /** Read-only command backend; obtains the same verified inventory as plan(). */
    public static String query(Context context, SignedPackageIndex index,
            ToolTrust trust, Set<String> declaredQueries, String... args)
            throws GeneralSecurityException {
        return PackageQuery.execute(index, InstalledTool.managedVersions(
            context.getPackageManager(), index, trust, declaredQueries), args);
    }

    private static void protect(Context context, String packageName)
            throws GeneralSecurityException {
        if (packageName.equals(context.getPackageName()) || packageName.equals("com.terminal.elite"))
            throw new GeneralSecurityException("Protected package identity");
    }

    /** Single-package execution only; no partially applied dependency plan. */
    private static SignedPackageIndex.Entry singleInstall(Context context,
            SignedPackageIndex index, ToolTrust trust, Set<String> declaredQueries,
            String packageName) throws GeneralSecurityException {
        protect(context, packageName);
        List<SignedPackageIndex.Entry> entries = plan(context, index, trust, declaredQueries, packageName);
        if (entries.size() != 1 || !packageName.equals(entries.get(0).name) ||
                !entries.get(0).dependencies.isEmpty())
            throw new GeneralSecurityException("Unsupported or empty dependency transaction");
        return entries.get(0);
    }

    /**
     * Requests native user confirmation only after a fresh, authenticated
     * inventory check. The exact installed metadata must be supplied.
     * This does not remove anything by itself.
     */
    public static Intent removalIntent(Context context, SignedPackageIndex index,
            ToolTrust trust, Set<String> declaredQueries, String packageName)
            throws GeneralSecurityException {
        protect(context, packageName);
        index.requireSafeRemoval(packageName, InstalledTool.managedVersions(
            context.getPackageManager(), index, trust, declaredQueries));
        return new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null));
    }

    public static void request(Context context, SignedPackageIndex index,
            ToolTrust trust, Set<String> declaredQueries, String packageName,
            InputStream source, IntentSender result)
            throws IOException, GeneralSecurityException {
        SignedPackageIndex.Entry entry = singleInstall(context, index, trust, declaredQueries, packageName);
        PackageManager manager = context.getPackageManager();
        byte[] certificate = trust.certificateFor(entry);
        if (!manager.canRequestPackageInstalls())
            throw new GeneralSecurityException("Android installation permission not granted");
        File staged = File.createTempFile("elite-tool-", ".apk", context.getCacheDir());
        try {
            try (OutputStream output = new FileOutputStream(staged)) {
                byte[] buffer = new byte[8192];
                long remaining = MAX_APK_BYTES;
                int count;
                while ((count = source.read(buffer)) != -1) {
                    if (count <= 0 || count > remaining) throw new IOException("APK exceeds size limit");
                    output.write(buffer, 0, count);
                    remaining -= count;
                }
            }
            try (InputStream input = new FileInputStream(staged)) {
                SignedPackageIndex.verifyArtifact(entry, input, MAX_APK_BYTES);
            }
            InstalledTool.verifyArchive(manager, staged, packageName, certificate, entry);
            // Recheck the full inventory after staging; do not submit a stale plan.
            singleInstall(context, index, trust, declaredQueries, packageName);
            commit(manager.getPackageInstaller(), packageName, staged, result);
        } finally {
            if (!staged.delete() && staged.exists()) {
                android.util.Log.w("EliteToolInstall", "Could not delete cache file");
            }
        }
    }

    private static void commit(PackageInstaller installer, String packageName, File apk,
            IntentSender result) throws IOException {
        PackageInstaller.SessionParams params =
            new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(packageName);
        params.setSize(apk.length());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        }
        int id = installer.createSession(params);
        boolean submitted = false;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream input = new FileInputStream(apk);
                    OutputStream output = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                session.fsync(output);
            }
            session.commit(result);
            submitted = true;
        } finally {
            if (!submitted) installer.abandonSession(id);
        }
    }
}
