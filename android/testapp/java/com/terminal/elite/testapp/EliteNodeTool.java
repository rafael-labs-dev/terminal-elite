package com.terminal.elite.testapp;

import android.content.Context;
import android.content.pm.PackageManager;
import com.terminal.elite.product.RuntimeEnvironment;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.Iterator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Prepares the npm JavaScript from the separately installed, verified test APK. */
final class EliteNodeTool {
    private static final String CLI = "bin/npm-cli.js";
    private static final long MAX_ARCHIVE = 32L * 1024 * 1024;
    private static final long MAX_CONTENT = 64L * 1024 * 1024;

    private EliteNodeTool() {}

    static String[] environment(Context host, RuntimeEnvironment runtime, String[] environment)
            throws IOException, GeneralSecurityException {
        File node;
        File npm;
        // Both signed fixture versions are legitimate optional installs.
        // Resolve both executables against the same exact version.
        try {
            node = EliteToolTestActivity.installedExecutable(host, "libelite_node.so", 2);
            npm = EliteToolTestActivity.installedExecutable(host, "libelite_npm.so", 2);
        } catch (IOException | GeneralSecurityException newestUnavailable) {
            node = EliteToolTestActivity.installedExecutable(host, "libelite_node.so", 1);
            npm = EliteToolTestActivity.installedExecutable(host, "libelite_npm.so", 1);
        }
        Context fixture;
        try {
            fixture = host.createPackageContext(EliteToolTestActivity.FIXTURE, 0);
        } catch (PackageManager.NameNotFoundException missing) {
            throw new IOException("Node.js package disappeared", missing);
        }
        File libraryDir = new File(fixture.getApplicationInfo().nativeLibraryDir).getCanonicalFile();
        if (!libraryDir.equals(node.getParentFile()) || !libraryDir.equals(npm.getParentFile())) {
            throw new IOException("Node.js package changed while resolving npm");
        }

        String sha = new String(EliteToolTestActivity.asset(host, "npm.sha256"),
            StandardCharsets.US_ASCII).trim();
        if (!sha.matches("[0-9a-f]{64}")) throw new IOException("Invalid npm bundle digest");
        File cli = prepareNpm(fixture, runtime.root(), sha).toFile();
        return runtime.withNode(environment, node, npm, cli);
    }

    private static Path prepareNpm(Context fixture, File root, String sha)
            throws IOException, GeneralSecurityException {
        File generations = new File(root, "npm-generations");
        if (!generations.mkdir() && !generations.isDirectory()) {
            throw new IOException("Cannot create npm generation directory");
        }
        if (!generations.getCanonicalFile().equals(generations.getAbsoluteFile())) {
            throw new IOException("Invalid npm generation directory");
        }
        Path parent = generations.toPath();
        Path ready = parent.resolve(sha);
        Path cli = ready.resolve(CLI);
        if (Files.exists(ready, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(cli, LinkOption.NOFOLLOW_LINKS) ||
                    !cli.toFile().getCanonicalFile().equals(cli.toFile().getAbsoluteFile())) {
                throw new IOException("Incomplete npm generation");
            }
            return cli;
        }

        Path stage = Files.createTempDirectory(parent, ".npm-");
        try {
            Path zip = stage.resolve("npm.zip");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = new DigestInputStream(fixture.getAssets().open("npm.zip"), digest);
                    OutputStream output = Files.newOutputStream(zip, StandardOpenOption.CREATE_NEW)) {
                copyBounded(input, output, MAX_ARCHIVE);
            }
            StringBuilder actual = new StringBuilder(64);
            for (byte b : digest.digest()) {
                actual.append(Character.forDigit((b >>> 4) & 15, 16));
                actual.append(Character.forDigit(b & 15, 16));
            }
            if (!sha.contentEquals(actual)) throw new GeneralSecurityException("npm bundle digest mismatch");

            Path content = Files.createDirectory(stage.resolve("content"));
            extract(zip, content);
            if (!Files.isRegularFile(content.resolve(CLI))) throw new IOException("npm CLI missing");
            Files.move(content, ready, StandardCopyOption.ATOMIC_MOVE);
            return cli;
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(stage)) {
                Iterator<Path> pathsInReverse = paths.sorted(Comparator.reverseOrder()).iterator();
                while (pathsInReverse.hasNext()) Files.deleteIfExists(pathsInReverse.next());
            }
        }
    }

    private static void extract(Path archive, Path destination) throws IOException {
        long remaining = MAX_CONTENT;
        int count = 0;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                Path target = destination.resolve(entry.getName()).normalize();
                if (++count > 8192 || entry.isDirectory() || !target.startsWith(destination) ||
                        target.equals(destination) || !target.equals(destination.resolve(entry.getName()))) {
                    throw new IOException("Invalid npm archive entry");
                }
                Files.createDirectories(target.getParent());
                try (OutputStream output = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                    remaining -= copyBounded(zip, output, remaining);
                }
            }
        }
    }

    private static long copyBounded(InputStream input, OutputStream output, long limit) throws IOException {
        byte[] buffer = new byte[8192];
        long total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > limit) throw new IOException("npm archive exceeds size limit");
            output.write(buffer, 0, count);
        }
        return total;
    }
}
