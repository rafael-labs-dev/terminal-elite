import com.terminal.elite.packages.SignedPackageIndex;
import com.terminal.elite.packages.ToolTrust;
import com.terminal.elite.packages.PackageQuery;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;

public final class SignedPackageIndexSmoke {
    private static byte[] sign(KeyPair key, byte[] bytes) throws Exception {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(key.getPrivate());
        signature.update(bytes);
        return signature.sign();
    }

    private static void reject(KeyPair key, byte[] bytes, byte[] signature, long revision, long now) throws Exception {
        try {
            SignedPackageIndex.verify(bytes, signature, key.getPublic(), revision, now);
        } catch (GeneralSecurityException expected) {
            return;
        }
        throw new AssertionError("Invalid catalog accepted");
    }

    private interface Checked { void run() throws Exception; }

    private static void rejectPlan(Checked task) throws Exception {
        try {
            task.run();
        } catch (GeneralSecurityException expected) {
            return;
        }
        throw new AssertionError("Unsafe package plan accepted");
    }

    private static void names(List<SignedPackageIndex.Entry> actual, String... expected) {
        if (actual.size() != expected.length) throw new AssertionError("Wrong plan size");
        for (int i = 0; i < expected.length; i++)
            if (!expected[i].equals(actual.get(i).name)) throw new AssertionError("Wrong plan order");
    }

    private static void testPlans(SignedPackageIndex index) throws Exception {
        Map<String, Long> installed = new LinkedHashMap<>();
        names(index.planInstall("child", installed), "dash", "parent", "child");
        installed.put("dash", 1L);
        names(index.planInstall("child", installed), "parent", "child");
        installed.put("parent", 1L);
        installed.put("child", 1L);
        names(index.planInstall("child", installed));
        rejectPlan(() -> index.requireSafeRemoval("dash", installed));
        rejectPlan(() -> index.requireSafeRemoval("parent", installed));
        index.requireSafeRemoval("child", installed);
        installed.remove("child");
        index.requireSafeRemoval("parent", installed);
        installed.remove("parent");
        index.requireSafeRemoval("dash", installed);
        rejectPlan(() -> index.requireSafeRemoval("child", installed));
        installed.put("dash", 2L);
        rejectPlan(() -> index.planInstall("child", installed));
        rejectPlan(() -> index.requireSafeRemoval("dash", installed));
        installed.put("dash", 0L);
        rejectPlan(() -> index.planInstall("child", installed));
        installed.put("dash", 1L);
        installed.put("unknown", 1L);
        rejectPlan(() -> index.planInstall("child", installed));
        rejectPlan(() -> index.requireSafeRemoval("dash", installed));
        installed.remove("unknown");
        installed.put("child", 1L);
        rejectPlan(() -> index.requireSafeRemoval("child", installed));
        rejectPlan(() -> index.planInstall("unknown", installed));
        // A repair plan may install missing dependencies even if the root is current.
        names(index.planInstall("child", installed), "parent");
        rejectPlan(() -> index.planInstall("child", null));
        System.out.println("ELITE_PACKAGE_PLAN_OK: install order, current versions, repair, downgrade and reverse dependencies");
    }

    private static void contains(String output, String expected) {
        if (!output.contains(expected)) throw new AssertionError("Missing query result: " + expected);
    }

    private static void rejectQuery(SignedPackageIndex index, Map<String, Long> inventory,
            String... args) throws Exception {
        try { PackageQuery.execute(index, inventory, args); }
        catch (IllegalArgumentException | GeneralSecurityException expected) { return; }
        throw new AssertionError("Invalid query accepted");
    }

    private static void testQueries(SignedPackageIndex index) throws Exception {
        Map<String, Long> inventory = new LinkedHashMap<>();
        inventory.put("dash", 1L);
        String list = PackageQuery.execute(index, inventory, "list");
        contains(list, "dash catálogo=1 instalado=1 estado=ATUAL");
        contains(list, "child catálogo=1 instalado=- estado=NÃO_INSTALADO");
        String search = PackageQuery.execute(index, inventory, "search", "chil");
        contains(search, "child catálogo=1");
        if (search.contains("parent catálogo=")) throw new AssertionError("Unexpected search result");
        contains(PackageQuery.execute(index, inventory, "search", "missing"), "Nenhum pacote");
        String info = PackageQuery.execute(index, inventory, "info", "child");
        contains(info, "Licença: BSD-3-Clause");
        contains(info, "Fonte: https://example.org/source.tar.gz");
        contains(info, "SHA-256 do pacote:");
        contains(info, "Dependências: parent>=1 dash>=1");
        String plan = PackageQuery.execute(index, inventory, "plan", "child");
        contains(plan, "INSTALAR parent");
        contains(plan, "INSTALAR child");
        if (plan.contains("INSTALAR dash") || plan.indexOf("INSTALAR parent") >= plan.indexOf("INSTALAR child"))
            throw new AssertionError("Wrong plan order");
        inventory.put("parent", 1L);
        inventory.put("child", 1L);
        contains(PackageQuery.execute(index, inventory, "plan", "child"), "Nenhuma alteração necessária");
        inventory.put("dash", 2L);
        contains(PackageQuery.execute(index, inventory, "list"), "VERSÃO_SUPERIOR_INSTALADA");
        rejectQuery(index, inventory, "plan", "child");
        inventory.put("dash", 1L);
        rejectQuery(index, inventory, "info", "unknown");
        rejectQuery(index, inventory, "info", "../dash");
        rejectQuery(index, inventory, "search", "dash;id");
        rejectQuery(index, inventory, "search", "dash\n");
        rejectQuery(index, inventory, "list", "extra");
        rejectQuery(index, inventory, "install", "child");
        rejectQuery(index, inventory, "remove", "dash");
        rejectQuery(index, inventory, "plan");
        rejectQuery(index, inventory, "info", null);
        inventory.put("unknown", 1L);
        rejectQuery(index, inventory, "list");
        contains(PackageQuery.execute(index, Collections.emptyMap(), "help"), "não instala");
        System.out.println("ELITE_PACKAGE_QUERY_OK");
    }

    public static void main(String[] args) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair key = generator.generateKeyPair();
        String hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        String row = "dash\t1\t" + hash + "\tBSD-3-Clause\thttps://example.org/source.tar.gz\t" + hash + "\t\n";
        String index = "elite-index-v2\t2\t200\tarm64-v8a\n" + row;
        byte[] bytes = index.getBytes(StandardCharsets.UTF_8);
        byte[] signature = sign(key, bytes);
        SignedPackageIndex verified = SignedPackageIndex.verify(bytes, signature, key.getPublic(), 2, 100);
        if (verified.revision() != 2 || verified.entries().size() != 1 ||
                !"dash".equals(verified.entries().get(0).name))
            throw new AssertionError("Verified index contents mismatch");
        reject(key, bytes, signature, 3, 100);
        reject(key, bytes, signature, 2, 200);
        reject(generator.generateKeyPair(), bytes, signature, 2, 100);
        reject(key, index.replace("dash", "bash").getBytes(StandardCharsets.UTF_8), signature, 2, 100);
        for (String invalid : new String[]{index + row, index.replace("arm64-v8a", "x86"),
                index.replace("dash", "../dash"), index.replace(hash, "invalid"), index.trim()}) {
            byte[] bad = invalid.getBytes(StandardCharsets.UTF_8);
            reject(key, bad, sign(key, bad), 2, 100);
        }
        byte[] malformed = {(byte)0xc0, (byte)0xaf};
        reject(key, malformed, sign(key, malformed), 2, 100);
        byte[] oversized = new byte[262145];
        reject(key, oversized, sign(key, oversized), 2, 100);
        String parent = row.replace("dash", "parent").replace("\t\n", "\tdash@1\n");
        String child = row.replace("dash", "child").replace("\t\n", "\tparent@1,dash@1\n");
        byte[] graph = (index + child + parent).getBytes(StandardCharsets.UTF_8);
        java.util.List<SignedPackageIndex.Entry> plan =
            SignedPackageIndex.verify(graph, sign(key, graph), key.getPublic(), 2, 100).installOrder("child");
        if (plan.size() != 3 || !"dash".equals(plan.get(0).name) ||
                !"parent".equals(plan.get(1).name) || !"child".equals(plan.get(2).name) ||
                !hash.equals(plan.get(2).sourceSha256))
            throw new AssertionError("Dependency order or source metadata mismatch");
        for (String invalid : new String[]{index + child, index + parent.replace("dash@1", "dash@2"),
                index + parent.replace("dash@1", "parent@1"),
                index + child + parent.replace("dash@1", "child@1"),
                index + parent.replace("dash@1", "dash@1,dash@1"),
                index.replace("https://", "http://"), index.replace("elite-index-v2", "elite-index-v1")}) {
            byte[] bad = invalid.getBytes(StandardCharsets.UTF_8);
            reject(key, bad, sign(key, bad), 2, 100);
        }
        SignedPackageIndex graphIndex = SignedPackageIndex.verify(graph, sign(key, graph), key.getPublic(), 2, 100);
        testPlans(graphIndex);
        testQueries(graphIndex);
        byte[] upgradeGraph = (index.replace("dash\t1\t", "dash\t2\t") + child + parent)
            .getBytes(StandardCharsets.UTF_8);
        SignedPackageIndex upgrade = SignedPackageIndex.verify(upgradeGraph,
            sign(key, upgradeGraph), key.getPublic(), 2, 100);
        Map<String, Long> oldVersions = new LinkedHashMap<>();
        oldVersions.put("dash", 1L);
        oldVersions.put("parent", 1L);
        oldVersions.put("child", 1L);
        List<SignedPackageIndex.Entry> updatePlan = upgrade.planInstall("child", oldVersions);
        names(updatePlan, "dash");
        if (updatePlan.get(0).version != 2) throw new AssertionError("Wrong update version");
        try {
            updatePlan.clear();
            throw new AssertionError("Mutable update plan");
        } catch (UnsupportedOperationException expected) { }
        rejectPlan(() -> upgrade.requireSafeRemoval("child", oldVersions));
        oldVersions.put("dash", 2L);
        names(upgrade.planInstall("child", oldVersions));
        upgrade.requireSafeRemoval("child", oldVersions);
        System.out.println("ELITE_PACKAGE_UPDATE_PLAN_OK: signed version upgrade and immutable plan");

        byte[] artifact = "abc".getBytes(StandardCharsets.UTF_8);
        SignedPackageIndex.Entry entry = verified.entries().get(0);
        SignedPackageIndex.verifyArtifact(entry, new ByteArrayInputStream(artifact), 3);
        try {
            SignedPackageIndex.verifyArtifact(entry, new ByteArrayInputStream(artifact), 2);
            throw new AssertionError("Artifact over limit accepted");
        } catch (IOException expected) { }
        artifact[0] = 0;
        try {
            SignedPackageIndex.verifyArtifact(entry, new ByteArrayInputStream(artifact), 3);
            throw new AssertionError("Modified artifact accepted");
        } catch (GeneralSecurityException expected) { }
        byte[] toolIndex = index.replace("dash", "com.elite.tools.dash").getBytes(StandardCharsets.UTF_8);
        SignedPackageIndex tools = SignedPackageIndex.verify(toolIndex, sign(key, toolIndex), key.getPublic(), 2, 100);
        byte[] pin = new byte[32];
        pin[0] = 42;
        ToolTrust trust = new ToolTrust(Collections.singletonMap("com.elite.tools.dash", pin),
            Collections.singleton("com.terminal.elite"));
        trust.validate(tools);
        pin[0] = 0;
        trust.certificateFor(tools.entries().get(0))[0] = 0;
        if (trust.certificateFor(tools.entries().get(0))[0] != 42) throw new AssertionError("Mutable pin");
        try {
            trust.validate(verified);
            throw new AssertionError("Unprovisioned identity accepted");
        } catch (GeneralSecurityException expected) { }
        try {
            new ToolTrust(Collections.singletonMap("com.terminal.elite", pin),
                Collections.singleton("com.terminal.elite"));
            throw new AssertionError("Protected identity accepted");
        } catch (IllegalArgumentException expected) { }
        System.out.println("ELITE_TOOL_TRUST_OK");
        System.out.println("ELITE_SIGNED_INDEX_OK: 3 validações positivas, 20 rejeições");
    }
}
