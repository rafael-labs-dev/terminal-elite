package com.terminal.elite.testapp;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.Context;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.terminal.elite.packages.CatalogRevisionStore;
import com.terminal.elite.packages.InstalledTool;
import com.terminal.elite.packages.SignedPackageIndex;
import com.terminal.elite.packages.ToolInstall;
import com.terminal.elite.packages.ToolTrust;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Exercises the installer against a single disposable identity in the isolated build. */
public final class EliteToolTestActivity extends Activity {
    static final String FIXTURE = "com.terminal.elite.engine.fixture";
    private static final String RESULT = "com.terminal.elite.engine.testapp.TOOL_RESULT";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private Button install;
    private Button remove;
    private boolean busy;

    static String query(Context context, String[] tokens)
            throws IOException, GeneralSecurityException {
        if (tokens.length == 1 && "help".equals(tokens[0]))
            return com.terminal.elite.packages.PackageQuery.help();
        if (!available(context)) throw new IOException("No signed catalog provisioned");
        SignedPackageIndex latest = catalog(context, 2, false);
        if (latest.revision() < new CatalogRevisionStore(context).minimumRevision())
            throw new GeneralSecurityException("Obsolete query catalog");
        return ToolInstall.query(context, latest, trust(context),
            java.util.Collections.singleton(FIXTURE), tokens);
    }

    static boolean available(Context activity) {
        try (InputStream input = activity.getAssets().open("tool-test/catalog.der")) {
            return input.read() != -1;
        } catch (IOException missing) {
            return false;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        install = new Button(this);
        remove = new Button(this);
        Button verify = new Button(this);
        verify.setText("Verificar execução do tree");
        verify.setOnClickListener(view -> verifyTree());
        remove.setText("Remover pacote descartável");
        remove.setOnClickListener(view -> requestRemoval());
        content.addView(status);
        content.addView(install);
        content.addView(remove);
        if (!hasGitCatalog(this) && !hasNodeCatalog(this)) content.addView(verify);
        setContentView(content);
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    private void handle(Intent intent) {
        if (!RESULT.equals(intent.getAction())) return;
        busy = false;
        int result = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (result == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmation = confirmation(intent);
            if (confirmation != null) startActivity(confirmation);
            else status.setText("Confirmação do Android indisponível.");
        } else {
            status.setText(result == PackageInstaller.STATUS_SUCCESS
                ? "Operação concluída pelo Android." : "Operação cancelada ou recusada pelo Android.");
        }
    }

    @SuppressWarnings("deprecation")
    private static Intent confirmation(Intent intent) {
        return intent.getParcelableExtra(Intent.EXTRA_INTENT);
    }

    private void refresh() {
        install.setEnabled(false);
        remove.setEnabled(false);
        if (busy) return;
        try {
            InstalledTool.State state = inventory();
            boolean absent = state == InstalledTool.State.UNAVAILABLE;
            boolean update = state == InstalledTool.State.UPDATE_AVAILABLE;
            status.setText((hasNodeCatalog(this) ? "Node.js e npm" : "Pacote descartável") + " · " + state);
            int slot = absent ? initialInstallSlot() : 2;
            long version = entry(slot, false).version;
            install.setText((absent ? "Instalar versão " : "Atualizar para versão ") + version);
            install.setEnabled(absent || update);
            install.setOnClickListener(view -> request(slot));
            remove.setEnabled(update || state == InstalledTool.State.CURRENT);
        } catch (IOException | GeneralSecurityException error) {
            status.setText("Catálogo de teste indisponível.");
        }
    }

    private int initialInstallSlot() throws IOException, GeneralSecurityException {
        long floor = new CatalogRevisionStore(this).minimumRevision();
        return catalog(this, 1, false).revision() < floor ? 2 : 1;
    }

    private InstalledTool.State inventory() throws IOException, GeneralSecurityException {
        SignedPackageIndex.Entry current = entry(2, false);
        return InstalledTool.inspect(getPackageManager(), current.name, trust().certificateFor(current), current);
    }

    // The experimental APK declares exactly this companion in <queries>.
    private static java.util.Map<String, Long> managedInventory(Context context,
            SignedPackageIndex index, ToolTrust trust) throws GeneralSecurityException {
        return InstalledTool.managedVersions(context.getPackageManager(), index, trust,
            java.util.Collections.singleton(FIXTURE));
    }

    private void requestRemoval() {
        if (busy) return;
        try {
            ToolTrust pinned = trust();
            SignedPackageIndex latest = catalog(this, 2, false);
            java.util.Map<String, Long> inventory = managedInventory(this, latest, pinned);
            Long installed = inventory.get(FIXTURE);
            if (installed == null) throw new GeneralSecurityException("No verified installed tool");
            SignedPackageIndex matching = latest.entries().get(0).version == installed
                ? latest : catalog(this, 1, false);
            startActivity(ToolInstall.removalIntent(this, matching, pinned,
                java.util.Collections.singleton(FIXTURE), FIXTURE));
        } catch (IOException | GeneralSecurityException | RuntimeException error) {
            status.setText("Remoção recusada: inventário ou versão não verificados.");
        }
    }

    private void request(int version) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + getPackageName())));
            return;
        }
        busy = true;
        refresh();
        worker.execute(() -> {
            try (InputStream apk = getAssets().open("tool-test/tool-" + version + ".apk")) {
                Intent callback = new Intent(this, EliteToolTestActivity.class).setAction(RESULT)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                int flags = PendingIntent.FLAG_CANCEL_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent result = PendingIntent.getActivity(this, version, callback, flags);
                ToolTrust pinned = trust();
                SignedPackageIndex selected = catalog(this, version, false);
                java.util.List<SignedPackageIndex.Entry> plan = ToolInstall.plan(this, selected, pinned,
                    java.util.Collections.singleton(FIXTURE), FIXTURE);
                if (plan.size() != 1 || !FIXTURE.equals(plan.get(0).name))
                    throw new GeneralSecurityException("Unsupported or empty installation plan");
                // Persist the accepted catalog revision only after the read-only
                // plan passed. ToolInstall independently rechecks state/hash.
                ToolInstall.request(this, catalog(this, version, true), pinned,
                    java.util.Collections.singleton(FIXTURE), FIXTURE, apk, result.getIntentSender());
            } catch (IOException | GeneralSecurityException | RuntimeException error) {
                runOnUiThread(() -> {
                    busy = false;
                    refresh();
                    status.setText("Falha ao preparar a instalação: " + error.getClass().getSimpleName());
                });
            }
        });
    }

    private void verifyTree() {
        worker.execute(() -> {
            String message;
            try {
                java.io.File executable = installedTree(this);
                Process process = new ProcessBuilder(executable.getPath(), "--version")
                    .redirectErrorStream(true).start();
                String output;
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(process.getInputStream(),
                            java.nio.charset.StandardCharsets.UTF_8))) {
                    output = reader.readLine();
                }
                if (process.waitFor() != 0 || output == null || !output.startsWith("tree v2.3.2")) {
                    throw new IOException("Unexpected tree output");
                }
                message = "Execução confirmada: " + output;
            } catch (IOException | GeneralSecurityException | InterruptedException error) {
                message = "Falha na execução: " + error.getClass().getSimpleName();
            }
            String result = message;
            runOnUiThread(() -> status.setText(result));
        });
    }

    static boolean hasNodeCatalog(Context context) {
        try (InputStream in = context.getAssets().open("tool-test/npm.sha256")) {
            return in.read() != -1;
        } catch (IOException missing) {
            return false;
        }
    }

    static boolean hasGitCatalog(Context context) {
        try (InputStream in = context.getAssets().open("tool-test/git-ca.pem")) {
            return in.read() != -1;
        } catch (IOException missing) {
            return false;
        }
    }

    static java.io.File installedTree(Context context) throws IOException, GeneralSecurityException {
        return installedExecutable(context, "libelite_tree.so");
    }

    static java.io.File installedExecutable(Context context, String name)
            throws IOException, GeneralSecurityException {
        ToolTrust pinned = trust(context);
        SignedPackageIndex latest = catalog(context, 2, false);
        Long installed = managedInventory(context, latest, pinned).get(FIXTURE);
        if (installed == null) throw new GeneralSecurityException("Tool package is unavailable");
        SignedPackageIndex matching = latest.entries().get(0).version == installed
            ? latest : catalog(context, 1, false);
        return InstalledTool.resolveExecutable(context.getPackageManager(), pinned,
            matching.entries().get(0), name);
    }

    static java.io.File installedExecutable(Context context, String name, int slot)
            throws IOException, GeneralSecurityException {
        return InstalledTool.resolveExecutable(context.getPackageManager(), trust(context), entry(context, slot, false),
            name);
    }

    private SignedPackageIndex.Entry entry(int version, boolean persist)
            throws IOException, GeneralSecurityException {
        return entry(this, version, persist);
    }

    private static SignedPackageIndex.Entry entry(Context context, int version, boolean persist)
            throws IOException, GeneralSecurityException {
        return catalog(context, version, persist).entries().get(0);
    }

    private static SignedPackageIndex catalog(Context context, int version, boolean persist)
            throws IOException, GeneralSecurityException {
        byte[] index = asset(context, "index-" + version);
        byte[] signature = asset(context, "index-" + version + ".sig");
        java.security.PublicKey key = KeyFactory.getInstance("RSA")
            .generatePublic(new X509EncodedKeySpec(asset(context, "catalog.der")));
        long now = System.currentTimeMillis() / 1000;
        SignedPackageIndex verified = persist
            ? new CatalogRevisionStore(context).accept(index, signature, key, 1, now, trust(context))
            : SignedPackageIndex.verify(index, signature, key, 1, now);
        trust(context).validate(verified);
        if (verified.entries().size() != 1 || !FIXTURE.equals(verified.entries().get(0).name)) {
            throw new GeneralSecurityException("Unexpected fixture identity");
        }
        return verified;
    }

    private ToolTrust trust() throws IOException {
        return trust(this);
    }

    private static ToolTrust trust(Context context) throws IOException {
        java.util.Set<String> protectedPackages = new java.util.HashSet<>();
        protectedPackages.add(context.getPackageName());
        protectedPackages.add("com.terminal.elite");
        return new ToolTrust(java.util.Collections.singletonMap(FIXTURE, asset(context, "certificate.bin")),
            protectedPackages);
    }

    static byte[] asset(Context context, String name) throws IOException {
        try (InputStream input = context.getAssets().open("tool-test/" + name);
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > 262144) throw new IOException("Oversized fixture metadata");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

}
