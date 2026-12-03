package com.terminal.elite.packages;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Signed metadata for APK-delivered ARM64 tools. Verification does not install packages. */
public final class SignedPackageIndex {
    public static final class Entry {
        public final String name, sha256, license, sourceSha256;
        public final URI source;
        public final Map<String, Long> dependencies;
        public final long version;
        private Entry(String name, long version, String sha256, String license, URI source,
                String sourceSha256, Map<String, Long> dependencies) {
            this.name = name;
            this.version = version;
            this.sha256 = sha256;
            this.license = license;
            this.source = source;
            this.sourceSha256 = sourceSha256;
            this.dependencies = Collections.unmodifiableMap(dependencies);
        }
    }

    private final long revision;
    private final List<Entry> entries;
    private final List<Entry> ordered;

    private SignedPackageIndex(long revision, List<Entry> entries) throws GeneralSecurityException {
        this.revision = revision;
        this.entries = Collections.unmodifiableList(entries);
        this.ordered = dependencyOrder(entries);
    }

    public long revision() { return revision; }
    public List<Entry> entries() { return entries; }

    public static SignedPackageIndex verify(byte[] index, byte[] signature, PublicKey trustedKey,
            long minimumRevision, long nowEpochSeconds) throws GeneralSecurityException {
        if (index.length == 0 || index.length > 262144 || signature.length == 0 ||
                signature.length > 1024 || minimumRevision < 0)
            throw new GeneralSecurityException("Catalog bounds exceeded");
        byte[] data = index.clone();
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(trustedKey);
        verifier.update(data);
        if (!verifier.verify(signature)) throw new GeneralSecurityException("Invalid catalog signature");

        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data)).toString();
            String[] lines = text.split("\n", -1);
            if (lines.length < 3 || lines.length > 2048 || !lines[lines.length - 1].isEmpty())
                throw new GeneralSecurityException("Malformed index");
            String[] header = lines[0].split("\t", -1);
            if (header.length != 4 || !"elite-index-v2".equals(header[0]) ||
                    !"arm64-v8a".equals(header[3]))
                throw new GeneralSecurityException("Unsupported index format or ABI");
            long revision = positive(header[1]);
            long expiration = positive(header[2]);
            if (revision < minimumRevision || expiration <= nowEpochSeconds)
                throw new GeneralSecurityException("Expired or obsolete catalog");
            List<Entry> entries = new ArrayList<>();
            Set<String> packages = new HashSet<>();
            for (int row = 1; row < lines.length - 1; row++) {
                String[] fields = lines[row].split("\t", -1);
                if (fields.length != 7 || !packageName(fields[0]) ||
                        !fields[2].matches("[0-9a-f]{64}") || !fields[5].matches("[0-9a-f]{64}") ||
                        !fields[3].matches("[A-Za-z0-9][A-Za-z0-9.+-]{0,79}") ||
                        !packages.add(fields[0]))
                    throw new GeneralSecurityException("Invalid or duplicate package entry");
                URI source = new URI(fields[4]);
                if (!"https".equals(source.getScheme()) || source.getHost() == null ||
                        source.getUserInfo() != null || source.getFragment() != null ||
                        source.getRawPath().isEmpty())
                    throw new GeneralSecurityException("Invalid source URL");
                entries.add(new Entry(fields[0], positive(fields[1]), fields[2], fields[3],
                    source, fields[5], parseDependencies(fields[6])));
            }
            return new SignedPackageIndex(revision, entries);
        } catch (java.nio.charset.CharacterCodingException | java.net.URISyntaxException | NumberFormatException error) {
            throw new GeneralSecurityException("Malformed catalog", error);
        }
    }

    private static boolean packageName(String name) {
        return name.matches("[a-z][a-z0-9._-]{0,63}");
    }

    private static Map<String, Long> parseDependencies(String list) throws GeneralSecurityException {
        Map<String, Long> dependencies = new LinkedHashMap<>();
        if (list.isEmpty()) return dependencies;
        String[] items = list.split(",", -1);
        if (items.length > 32) throw new GeneralSecurityException("Too many dependencies");
        for (String item : items) {
            String[] parts = item.split("@", -1);
            if (parts.length != 2 || !packageName(parts[0]) ||
                    dependencies.put(parts[0], positive(parts[1])) != null)
                throw new GeneralSecurityException("Invalid or duplicate dependency");
        }
        return dependencies;
    }

    private static List<Entry> dependencyOrder(List<Entry> entries) throws GeneralSecurityException {
        Map<String, Entry> byName = new LinkedHashMap<>();
        Map<String, List<Entry>> dependents = new LinkedHashMap<>();
        Map<String, Integer> remaining = new LinkedHashMap<>();
        ArrayDeque<Entry> ready = new ArrayDeque<>();
        for (Entry entry : entries) byName.put(entry.name, entry);
        for (Entry entry : entries) {
            remaining.put(entry.name, entry.dependencies.size());
            if (entry.dependencies.isEmpty()) ready.addLast(entry);
            for (Map.Entry<String, Long> dependency : entry.dependencies.entrySet()) {
                Entry target = byName.get(dependency.getKey());
                if (target == null || target.version < dependency.getValue())
                    throw new GeneralSecurityException("Missing or incompatible dependency: " + dependency.getKey());
                dependents.computeIfAbsent(target.name, key -> new ArrayList<>()).add(entry);
            }
        }
        List<Entry> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            Entry entry = ready.removeFirst();
            ordered.add(entry);
            for (Entry dependent : dependents.getOrDefault(entry.name, Collections.emptyList())) {
                int next = remaining.get(dependent.name) - 1;
                remaining.put(dependent.name, next);
                if (next == 0) ready.addLast(dependent);
            }
        }
        if (ordered.size() != entries.size()) throw new GeneralSecurityException("Dependency cycle");
        return ordered;
    }

    /** Includes the target and its transitive dependencies, dependencies first. */
    public List<Entry> installOrder(String packageName) throws GeneralSecurityException {
        Set<String> needed = new HashSet<>();
        needed.add(packageName);
        List<Entry> result = new ArrayList<>();
        for (int i = ordered.size() - 1; i >= 0; i--) {
            Entry entry = ordered.get(i);
            if (needed.contains(entry.name)) {
                result.add(entry);
                needed.addAll(entry.dependencies.keySet());
            }
        }
        if (result.isEmpty()) throw new GeneralSecurityException("Unknown package");
        Collections.reverse(result);
        return Collections.unmodifiableList(result);
    }

    /**
     * Read-only install plan against a complete, authenticated managed inventory.
     * The caller must reject unknown signer/identity states before supplying the
     * inventory. A missing key means a confirmed absent package, not a hidden or
     * unreadable package. V2 has exactly one catalog version per identity.
     * This method never stages or installs anything and does not authorize
     * bypassing Android confirmation. It cannot select alternate versions.
     */
    public List<Entry> planInstall(String packageName, Map<String, Long> installedVersions)
            throws GeneralSecurityException {
        Map<String, Long> inventory = checkedInventory(installedVersions);
        List<Entry> plan = new ArrayList<>();
        for (Entry entry : installOrder(packageName)) {
            Long installed = inventory.get(entry.name);
            if (installed != null && installed > entry.version)
                throw new GeneralSecurityException("Catalog cannot authorize downgrade: " + entry.name);
            if (installed == null || installed < entry.version) plan.add(entry);
        }
        return Collections.unmodifiableList(plan);
    }

    /**
     * Checks removal of one package against the exact installed signed versions.
     * Older/newer installed metadata is not inferred from the current catalog:
     * refuse removal until a matching complete inventory is available. No
     * automatic cascading deletion, and no removal of user files.
     */
    public void requireSafeRemoval(String packageName, Map<String, Long> installedVersions)
            throws GeneralSecurityException {
        Map<String, Long> inventory = checkedInventory(installedVersions);
        if (!inventory.containsKey(packageName))
            throw new GeneralSecurityException("Package is not installed: " + packageName);
        for (Entry entry : entries) {
            Long installed = inventory.get(entry.name);
            if (installed == null) continue;
            if (installed != entry.version)
                throw new GeneralSecurityException("Installed metadata not available: " + entry.name);
            for (Map.Entry<String, Long> dependency : entry.dependencies.entrySet()) {
                Long actual = inventory.get(dependency.getKey());
                if (actual == null || actual < dependency.getValue())
                    throw new GeneralSecurityException("Inconsistent installed dependency: " + dependency.getKey());
                if (packageName.equals(dependency.getKey()))
                    throw new GeneralSecurityException("Package required by: " + entry.name);
            }
        }
    }

    Map<String, Long> checkedInventory(Map<String, Long> installedVersions)
            throws GeneralSecurityException {
        if (installedVersions == null || installedVersions.size() > entries.size())
            throw new GeneralSecurityException("Invalid or incomplete managed inventory");
        Set<String> known = new HashSet<>();
        for (Entry entry : entries) known.add(entry.name);
        Map<String, Long> copy = new LinkedHashMap<>(installedVersions);
        for (Map.Entry<String, Long> item : copy.entrySet()) {
            if (!known.contains(item.getKey()) || item.getValue() == null || item.getValue() <= 0)
                throw new GeneralSecurityException("Unknown identity or invalid installed version");
        }
        return copy;
    }

    /** Verify a staged artifact before handing it to the Android package installer. */
    public static void verifyArtifact(Entry entry, InputStream source, long maximumBytes)
            throws IOException, GeneralSecurityException {
        if (maximumBytes <= 0) throw new GeneralSecurityException("Invalid artifact limit");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192];
        long remaining = maximumBytes;
        int count;
        while ((count = source.read(buffer)) != -1) {
            if (count <= 0 || count > remaining) throw new IOException("Artifact bounds exceeded");
            digest.update(buffer, 0, count);
            remaining -= count;
        }
        byte[] expected = new byte[32];
        for (int i = 0; i < expected.length; i++)
            expected[i] = (byte) Integer.parseInt(entry.sha256.substring(i * 2, i * 2 + 2), 16);
        if (remaining == maximumBytes || !MessageDigest.isEqual(expected, digest.digest()))
            throw new GeneralSecurityException("Artifact digest mismatch");
    }

    private static long positive(String text) {
        if (!text.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
        return Long.parseLong(text);
    }
}
