package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import com.terminal.elite.packages.CatalogRevisionStore;
import com.terminal.elite.packages.InstalledTool;
import com.terminal.elite.packages.SignedPackageIndex;
import com.terminal.elite.packages.ToolTrust;
import com.terminal.elite.packages.ToolInstall;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.io.File;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;

public final class EliteCatalogInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    private void accept(KeyPair key, int revision, String name) throws Exception {
        String digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        byte[] index = ("elite-index-v2\t" + revision + "\t200\tarm64-v8a\n" +
            name + "\t1\t" + digest + "\tMIT\thttps://example.org/source.tar.gz\t" + digest + "\t\n")
            .getBytes(StandardCharsets.UTF_8);
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key.getPrivate());
        signer.update(index);
        if (new CatalogRevisionStore(getTargetContext()).accept(index, signer.sign(),
                key.getPublic(), 1, 100).revision() != revision)
            throw new AssertionError("Unexpected accepted revision");
    }

    private void reject(KeyPair key, int revision, String name) throws Exception {
        try {
            accept(key, revision, name);
        } catch (GeneralSecurityException expected) {
            return;
        }
        throw new AssertionError("Invalid revision accepted");
    }

    private SignedPackageIndex.Entry tool(KeyPair key, long version) throws Exception {
        String hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        byte[] index = ("elite-index-v2\t1\t200\tarm64-v8a\ntest-tool\t" + version +
            "\t" + hash + "\tMIT\thttps://example.org/source.tar.gz\t" + hash + "\t\n")
            .getBytes(StandardCharsets.UTF_8);
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key.getPrivate());
        signer.update(index);
        return SignedPackageIndex.verify(index, signer.sign(), key.getPublic(), 1, 100).entries().get(0);
    }

    private void checkInventory(KeyPair key) throws Exception {
        PackageManager manager = getTargetContext().getPackageManager();
        String name = getTargetContext().getPackageName();
        PackageInfo installed = manager.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES);
        byte[] certificate = MessageDigest.getInstance("SHA-256")
            .digest(installed.signingInfo.getApkContentsSigners()[0].toByteArray());
        long version = installed.getLongVersionCode();
        SignedPackageIndex.Entry current = tool(key, version);
        SignedPackageIndex.Entry newer = tool(key, version + 1);
        byte[] wrong = certificate.clone();
        wrong[0] ^= 1;
        if (InstalledTool.inspect(manager, name, certificate, current) != InstalledTool.State.CURRENT ||
                InstalledTool.inspect(manager, name, certificate, newer) != InstalledTool.State.UPDATE_AVAILABLE ||
                InstalledTool.inspect(manager, name, wrong, current) != InstalledTool.State.UNTRUSTED ||
                InstalledTool.inspect(manager, name + ".missing", certificate, current) != InstalledTool.State.UNAVAILABLE)
            throw new AssertionError("Unexpected inventory classification");

        File archive = new File(getTargetContext().getApplicationInfo().sourceDir);
        InstalledTool.verifyArchive(manager, archive, name, certificate, current);
        rejectArchive(manager, archive, name, certificate, newer);
        rejectArchive(manager, archive, name, wrong, current);
        rejectArchive(manager, archive, name + ".missing", certificate, current);
    }

    private SignedPackageIndex managedIndex(KeyPair key, String name, long version) throws Exception {
        String hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        byte[] bytes = ("elite-index-v2\t1\t200\tarm64-v8a\n" + name + "\t" + version +
            "\t" + hash + "\tMIT\thttps://example.org/source.tar.gz\t" + hash + "\t\n")
            .getBytes(StandardCharsets.UTF_8);
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key.getPrivate());
        signer.update(bytes);
        return SignedPackageIndex.verify(bytes, signer.sign(), key.getPublic(), 1, 100);
    }

    private interface Checked { void run() throws Exception; }

    private static void rejectManaged(Checked check) throws Exception {
        try { check.run(); }
        catch (GeneralSecurityException expected) { return; }
        throw new AssertionError("Unsafe managed inventory accepted");
    }

    private void checkManagedInventory(KeyPair key) throws Exception {
        PackageManager manager = getTargetContext().getPackageManager();
        // Self is visible to Android. This pin is for a read-only test, never an
        // install/uninstall target. Production keeps its own identity protected.
        String name = getTargetContext().getPackageName();
        PackageInfo info = manager.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES);
        byte[] certificate = MessageDigest.getInstance("SHA-256")
            .digest(info.signingInfo.getApkContentsSigners()[0].toByteArray());
        long version = info.getLongVersionCode();
        SignedPackageIndex index = managedIndex(key, name, version);
        ToolTrust trust = new ToolTrust(Collections.singletonMap(name, certificate), Collections.emptySet());
        Map<String, Long> inventory = InstalledTool.managedVersions(manager, index, trust,
            Collections.singleton(name));
        if (!Long.valueOf(version).equals(inventory.get(name)) || inventory.size() != 1 ||
                !index.planInstall(name, inventory).isEmpty())
            throw new AssertionError("Installed inventory differs from PackageManager");
        try {
            inventory.clear();
            throw new AssertionError("Mutable inventory");
        } catch (UnsupportedOperationException expected) { }
        SignedPackageIndex upgrade = managedIndex(key, name, version + 1);
        if (upgrade.planInstall(name, inventory).size() != 1)
            throw new AssertionError("Missing upgrade plan");
        rejectManaged(() -> upgrade.requireSafeRemoval(name, inventory));
        rejectManaged(() -> InstalledTool.managedVersions(manager, index, trust, Collections.emptySet()));
        byte[] wrong = certificate.clone();
        wrong[0] ^= 1;
        ToolTrust wrongTrust = new ToolTrust(Collections.singletonMap(name, wrong), Collections.emptySet());
        rejectManaged(() -> InstalledTool.managedVersions(manager, index, wrongTrust, Collections.singleton(name)));
        Map<String, byte[]> pins = new LinkedHashMap<>();
        pins.put(name, certificate);
        pins.put("com.terminal.elite.engine.fixture", certificate);
        ToolTrust incomplete = new ToolTrust(pins, Collections.emptySet());
        rejectManaged(() -> InstalledTool.managedVersions(manager, index, incomplete, pins.keySet()));
        if (!ToolInstall.plan(getTargetContext(), index, trust, Collections.singleton(name), name).isEmpty() ||
                ToolInstall.plan(getTargetContext(), upgrade, trust, Collections.singleton(name), name).size() != 1)
            throw new AssertionError("Shared service plan differs from authenticated inventory");
        rejectManaged(() -> ToolInstall.plan(getTargetContext(), index, wrongTrust,
            Collections.singleton(name), name));
        String listed = ToolInstall.query(getTargetContext(), index, trust, Collections.singleton(name), "list");
        if (!listed.contains(name + " catálogo=" + version + " instalado=" + version + " estado=ATUAL"))
            throw new AssertionError("Query does not describe authenticated inventory");
        String planned = ToolInstall.query(getTargetContext(), upgrade, trust,
            Collections.singleton(name), "plan", name);
        if (!planned.contains("ATUALIZAR " + name))
            throw new AssertionError("Query does not describe signed update plan");
        String details = ToolInstall.query(getTargetContext(), index, trust,
            Collections.singleton(name), "info", name);
        if (!details.contains("Licença: MIT") || !details.contains("SHA-256 do pacote:"))
            throw new AssertionError("Missing verified metadata");
        rejectManaged(() -> ToolInstall.query(getTargetContext(), index, wrongTrust,
            Collections.singleton(name), "list"));
        rejectManaged(() -> ToolInstall.query(getTargetContext(), index, trust,
            Collections.emptySet(), "list"));

        rejectManaged(() -> ToolInstall.removalIntent(getTargetContext(), index, trust,
            Collections.singleton(name), name));
        rejectManaged(() -> ToolInstall.request(getTargetContext(), upgrade, trust,
            Collections.singleton(name), name, null, null));
        // Even a caller that provides an erroneous provisioned pin cannot
        // request changes to the production application identity.
        String production = "com.terminal.elite";
        SignedPackageIndex protectedIndex = managedIndex(key, production, 1034);
        ToolTrust erroneous = new ToolTrust(Collections.singletonMap(production, certificate), Collections.emptySet());
        rejectManaged(() -> ToolInstall.removalIntent(getTargetContext(), protectedIndex, erroneous,
            Collections.singleton(production), production));
        rejectManaged(() -> ToolInstall.request(getTargetContext(), protectedIndex, erroneous,
            Collections.singleton(production), production, null, null));

    }

    private static void rejectArchive(PackageManager manager, File archive, String name,
            byte[] certificate, SignedPackageIndex.Entry entry) throws Exception {
        try {
            InstalledTool.verifyArchive(manager, archive, name, certificate, entry);
        } catch (GeneralSecurityException expected) {
            return;
        }
        throw new AssertionError("Mismatched archive accepted");
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair key = generator.generateKeyPair();
            CatalogRevisionStore revisions = new CatalogRevisionStore(getTargetContext());
            if (revisions.minimumRevision() != 0) throw new AssertionError("Fresh checkpoint required");
            accept(key, 2, "first");
            if (revisions.minimumRevision() != 2) throw new AssertionError("Wrong revision floor");
            accept(key, 2, "first");
            reject(key, 1, "first");
            reject(key, 2, "changed");
            accept(key, 3, "changed");
            reject(key, 2, "first");
            if (revisions.minimumRevision() != 3) throw new AssertionError("Rollback changed floor");
            checkInventory(key);
            checkManagedInventory(key);
            result.putString("managed_inventory", "ELITE_MANAGED_INVENTORY_OK");
            result.putString("shared_service", "ELITE_SHARED_PACKAGE_SERVICE_OK");
            result.putString("query_backend", "ELITE_ANDROID_PACKAGE_QUERY_OK");
            result.putString("inventory", "ELITE_ANDROID_INVENTORY_OK");
            result.putString("stream", "ELITE_CATALOG_REVISION_OK\n");
            code = Activity.RESULT_OK;
        } catch (Exception | AssertionError error) {
            result.putString("stream", "ELITE_CATALOG_REVISION_FAILED: " + error + "\n");
        }
        finish(code, result);
    }
}
