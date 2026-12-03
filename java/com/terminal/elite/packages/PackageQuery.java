package com.terminal.elite.packages;

import java.security.GeneralSecurityException;
import java.util.Map;

/** Read-only command dispatch for a verified catalog and authenticated inventory.
 * Transport, permission requests and mutating operations are intentionally not
 * implemented here. Arguments are tokens, never a shell command string.
 */
public final class PackageQuery {
    private PackageQuery() {}

    public static String help() {
        return "Consultas disponíveis: list, search <termo>, info <identidade>, plan <identidade>\n" +
            "plan apenas apresenta alterações; não instala nem atualiza ferramentas.\n";
    }

    public static String execute(SignedPackageIndex index, Map<String, Long> installed,
            String... args) throws GeneralSecurityException {
        if (args == null || args.length == 0 || args.length > 2 || args[0] == null)
            throw new IllegalArgumentException("Comando ou argumentos inválidos");
        String action = args[0];
        boolean single = "help".equals(action) || "list".equals(action);
        boolean named = "search".equals(action) || "info".equals(action) || "plan".equals(action);
        if ((!single && !named) || args.length != (single ? 1 : 2))
            throw new IllegalArgumentException("Consulta não suportada ou argumentos inválidos");
        String target = named ? args[1] : "";
        if (target == null || (named && !target.matches("[a-z0-9][a-z0-9._-]{0,63}")))
            throw new IllegalArgumentException("Identificador de consulta inválido");

        Map<String, Long> inventory = index.checkedInventory(installed);
        if ("help".equals(action))
            return help();

        StringBuilder text = new StringBuilder();
        text.append("Revisão do catálogo: ").append(index.revision()).append('\n');
        if ("plan".equals(action)) {
            text.append("Plano de instalação/atualização (somente leitura):\n");
            java.util.List<SignedPackageIndex.Entry> plan = index.planInstall(target, inventory);
            for (SignedPackageIndex.Entry entry : plan) {
                text.append(inventory.containsKey(entry.name) ? "ATUALIZAR " : "INSTALAR ");
                row(text, entry, inventory);
            }
            if (plan.isEmpty()) text.append("Nenhuma alteração necessária.\n");
            return text.toString();
        }
        int matches = 0;
        for (SignedPackageIndex.Entry entry : index.entries()) {
            if ("info".equals(action) && !entry.name.equals(target)) continue;
            if ("search".equals(action) && !entry.name.contains(target)) continue;
            matches++;
            row(text, entry, inventory);
            if ("info".equals(action)) {
                text.append("Licença: ").append(entry.license).append('\n')
                    .append("Fonte: ").append(entry.source.toASCIIString()).append('\n')
                    .append("SHA-256 do pacote: ").append(entry.sha256).append('\n')
                    .append("SHA-256 da fonte: ").append(entry.sourceSha256).append('\n')
                    .append("Dependências:");
                if (entry.dependencies.isEmpty()) text.append(" nenhuma");
                for (Map.Entry<String, Long> dependency : entry.dependencies.entrySet()) {
                    text.append(' ').append(dependency.getKey()).append(">=").append(dependency.getValue());
                }
                text.append('\n');
            }
        }
        if (matches == 0) {
            if ("info".equals(action)) throw new GeneralSecurityException("Identidade ausente do catálogo");
            text.append("Nenhum pacote correspondente.\n");
        }
        return text.toString();
    }

    private static void row(StringBuilder text, SignedPackageIndex.Entry entry,
            Map<String, Long> inventory) {
        Long version = inventory.get(entry.name);
        String state = version == null ? "NÃO_INSTALADO" :
            version == entry.version ? "ATUAL" :
            version < entry.version ? "ATUALIZAÇÃO_DISPONÍVEL" : "VERSÃO_SUPERIOR_INSTALADA";
        text.append(entry.name).append(" catálogo=").append(entry.version)
            .append(" instalado=").append(version == null ? "-" : version.toString())
            .append(" estado=").append(state).append('\n');
    }
}
