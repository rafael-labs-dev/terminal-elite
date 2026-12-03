package com.terminal.elite.packages;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Reads the Android inventory for a tool whose identity is configured by the app. */
@SuppressWarnings("deprecation")
public final class InstalledTool {
    public enum State { UNAVAILABLE, UNTRUSTED, CURRENT, UPDATE_AVAILABLE, NEWER }

    private InstalledTool() {}

    public static State inspect(PackageManager manager, String packageName,
            byte[] expectedCertificate, SignedPackageIndex.Entry entry) {
        if (expectedCertificate.length != 32) throw new IllegalArgumentException("Expected SHA-256");
        boolean modern = Build.VERSION.SDK_INT >= 28;
        PackageInfo info;
        try {
            info = manager.getPackageInfo(packageName,
                modern ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
        } catch (PackageManager.NameNotFoundException missingOrHidden) {
            return State.UNAVAILABLE;
        }
        if (!trusted(info, modern, expectedCertificate)) return State.UNTRUSTED;
        long version = version(info, modern);
        if (version < entry.version) return State.UPDATE_AVAILABLE;
        if (version > entry.version) return State.NEWER;
        return State.CURRENT;
    }

    /**
     * Reads the full signed managed namespace, without treating an untrusted
     * signer or an undeclared query as absence. The caller supplies the set of
     * identities explicitly queryable by its own manifest (or its own test UID).
     * This is a point-in-time read, not a lock on PackageManager. Production
     * transactions must revalidate state and handle concurrent system changes.
     */
    public static Map<String, Long> managedVersions(PackageManager manager,
            SignedPackageIndex index, ToolTrust trust, Set<String> declaredQueries)
            throws GeneralSecurityException {
        trust.requireCompleteIndex(index);
        if (declaredQueries == null)
            throw new GeneralSecurityException("Missing visibility declaration");
        for (SignedPackageIndex.Entry entry : index.entries()) {
            if (!declaredQueries.contains(entry.name))
                throw new GeneralSecurityException("Package visibility not established: " + entry.name);
        }
        boolean modern = Build.VERSION.SDK_INT >= 28;
        Map<String, Long> result = new LinkedHashMap<>();
        for (SignedPackageIndex.Entry entry : index.entries()) {
            PackageInfo info;
            try {
                info = manager.getPackageInfo(entry.name,
                    modern ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
            } catch (PackageManager.NameNotFoundException absent) {
                // Only for the explicitly queryable, provisioned namespace.
                continue;
            }
            long installed = version(info, modern);
            if (!entry.name.equals(info.packageName) || installed <= 0 ||
                    !trusted(info, modern, trust.certificateFor(entry)))
                throw new GeneralSecurityException("Untrusted installed identity: " + entry.name);
            result.put(entry.name, installed);
        }
        return Collections.unmodifiableMap(result);
    }

    /** Check archive metadata in addition to the independently verified artifact digest. */
    public static void verifyArchive(PackageManager manager, File apk, String packageName,
            byte[] expectedCertificate, SignedPackageIndex.Entry entry) throws GeneralSecurityException {
        if (expectedCertificate.length != 32) throw new IllegalArgumentException("Expected SHA-256");
        boolean modern = Build.VERSION.SDK_INT >= 28;
        PackageInfo info = manager.getPackageArchiveInfo(apk.getPath(),
            modern ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
        if (info == null || !packageName.equals(info.packageName) ||
                version(info, modern) != entry.version || !trusted(info, modern, expectedCertificate))
            throw new GeneralSecurityException("Tool archive does not match the trusted identity");
    }

    /** Resolves an executable from an installed, pinned companion using one package snapshot. */
    public static File resolveExecutable(PackageManager manager, ToolTrust trust,
            SignedPackageIndex.Entry entry, String nativeFilename)
            throws java.io.IOException, GeneralSecurityException {
        if (!nativeFilename.matches("lib[a-z0-9_]+\\.so")) {
            throw new IllegalArgumentException("Expected a native executable filename");
        }
        byte[] certificate = trust.certificateFor(entry);
        boolean modern = Build.VERSION.SDK_INT >= 28;
        PackageInfo info;
        try {
            info = manager.getPackageInfo(entry.name,
                modern ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
        } catch (PackageManager.NameNotFoundException missing) {
            throw new GeneralSecurityException("Tool package is unavailable", missing);
        }
        if (!trusted(info, modern, certificate) || version(info, modern) != entry.version ||
                info.applicationInfo == null || info.applicationInfo.nativeLibraryDir == null) {
            throw new GeneralSecurityException("Installed tool does not match the catalog");
        }
        File directory = new File(info.applicationInfo.nativeLibraryDir).getCanonicalFile();
        File executable = new File(directory, nativeFilename);
        if (!new File(info.applicationInfo.nativeLibraryDir).isAbsolute() ||
                !executable.equals(executable.getCanonicalFile()) ||
                !executable.isFile() || !executable.canExecute()) {
            throw new java.io.IOException("Installed tool executable is unavailable");
        }
        return executable;
    }

    private static long version(PackageInfo info, boolean modern) {
        return modern ? info.getLongVersionCode() : info.versionCode;
    }

    private static boolean trusted(PackageInfo info, boolean modern, byte[] expectedCertificate) {
        Signature[] signers = modern
            ? (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners())
            : info.signatures;
        return signers != null && signers.length == 1 && matches(signers[0], expectedCertificate);
    }

    private static boolean matches(Signature signer, byte[] expected) {
        try {
            return MessageDigest.isEqual(expected,
                MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
