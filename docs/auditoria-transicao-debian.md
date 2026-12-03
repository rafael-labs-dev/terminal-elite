# Auditoria de transição — Debian 13.8 Trixie ARM64

Autorização definitiva: 02/12/2026. Escopo: infraestrutura Linux, preservando produto Android e dados. Base 6260ce47429f82169d3c9004e65d629efe322476. As evidências da viabilidade inicial estão em evidencias/debian-viabilidade-etapa8.log; este documento não declara conclusão integral da migração.

## Inventário e classificação de responsabilidades

| Área atual | Decisão de transição |
| --- | --- |
| native/elite_pty*, elite_screen*, elite_session*, elite_jni*, elite_unicode_data; java/.../engine; Android TerminalView e SessionForegroundService | Preservar, reusar e testar com Debian. Não são infraestrutura Linux substituída. |
| android/product/res, assets, BlackNeonScreen, DirectoryPicker, SecondaryScreens, StorageLocations e testes de interface | Preservar design/contratos, adaptar integração de caminhos e recursos. Não apagar fontes, avisos, identidade ou arquivos de assinatura. |
| RuntimeEnvironment e EliteTestApplication | Responsabilidades mistas: separar provisionamento e comando Debian das APIs de integração Android, retirar aliases/runtime Dash somente após equivalente validado. |
| java/.../packages, android/.../packages, PackageCatalogDialog, EliteToolTestActivity, EliteTreeInstrumentation, EliteNodeTool/Instrumentation, elite-pkg IPC | Resolver/inventário/companions legados tornam-se redundantes no Debian. Preservar UI e requisitos de segurança; adaptar à autoridade APT/DPKG. Remover exclusivamente código sem consumidor após nova integração. IPC não é obrigatório se fluxo APT seguro já atender. |
| runtime/dash-source.lock, line-edit-source.lock, runtime/patches, scripts/build-dash-android.sh, build-line-edit-android.sh, build-node-android.sh, build-git-android.sh, build-tree-android.sh, scripts de APK companion e npm-launcher.c | Candidatos exclusivos do userland antigo. Retirar após substituir referências de build/teste e validar novo ambiente. Não remover licenças ou fontes ainda necessárias a evidências, nem scripts mistos. |
| scripts/build-test-apk*, preparar-assets-runtime, CMakeLists, scripts/clang-android-host-arm64.sh, SDK wrappers, SDK/NDK/Java/ADB, toolchains de assinatura teste, REA | Dependências compartilhadas ou mistas. Adaptar builds ao Debian sem retirar suporte JNI/Android; inventariar antes de remover. |
| tests/fixtures/node-android-smoke, testes de sessão/PTY/Unicode/identidade, documentação de migração e Update Manager | Reutilizar fixtures e testes aplicáveis; atualizar requisitos de ambiente, manter histórico e fontes. |
| builds/node-port/arm64-host-config-check, builds antigos e arquivos de migração | Build Node interrompido; guardar fontes/objetos/logs e backups fora do novo fluxo. Identificar armazenamento exclusivamente obsoleto, remover somente após validação e recuperação comprovadas. |

Inventário integral de arquivos rastreados e estado anterior em builds/debian-viabilidade.roSyHY/reports/current-tracked-files.txt e current-worktree-status.txt. Backup bundle/diff/arquivos novos verificado em backup/; árvore anterior não foi resetada. A classificação por responsabilidade é inicial: antes de cada remoção, conferir referências de código, builds, manifests, testes, dependências e licenças; testar ausência de consumidores e build/regressão. Preservar histórico Git e evidências. Não tocar Drax-Bot, Termux original ou dependências compartilhadas.

## Ordem autorizada (etapa 8 permanece ativa)

1. Concluir prova PRoot/rootfs no PTY/JNI existente (entrada/saída, resize, concorrência, encerramento, persistência); build isolado de teste, sem APK de produção.
2. Criar provisionamento persistente idempotente, verificação de digest e arquivos, staging, instalação offline, recuperação de interrupção, permissões/links seguros e inventário mínimo.
3. Homologar APT/DPKG no prompt, dependências múltiplas, upgrade/removal, falha/recuperação, Node/npm/Git/Python e servidor local, usando binários Debian/upstream.
4. Integrar UI de pacotes e permissões Android, seleção direta de diretórios, dados e integração Android; revalidar Black Neon, sessões/serviço, ajustes e funções originais. Não prometer acesso irrestrito nem isolamento extra pelo PRoot.
5. Migração reversível e backup dos dados em ensaio isolado, licenças/fontes correspondentes, versões/API/ABI, 4/16 KiB, segurança, desempenho comparativo. Atualização APK separada de pacotes Debian.
6. Retirar código, dependências, configs e referências operacionais comprovadamente exclusivos do motor antigo, com teste de build/execução após retirada; guardar histórico/backups. Só concluir transição operacional após os critérios anteriores. Otimização global etapa 15; produção/publicação requer autorização própria.

Estado inicial: Debian 13.8 ARM64/APT 3.0.4, atualização de índices, instalação/execução/remoção tree e arquivo privado preservado comprovados no Moto G73 API34 target35 via PRoot. Não há homologação integral no PTY, armazenamento compartilhado, múltiplas dependências, migração ou performance. Não apagar recursos legados necessários à comparação/recuperação.

## Checkpoint PTY — 02/12/2026

A primeira prova de integração JNI/PTY da nova arquitetura foi aprovada no Moto G73; duas sessões Bash concorrentes, dimensões independentes, redimensionamento, saída limpa e reabertura com arquivo preservado. APT 3.0.4 e Debian 13.8 confirmados. [Evidência](evidencias/debian-pty-etapa8.log). Não equivale à integração completa da interface/sessões/serviço nem à migração. O próximo marco é provisionamento persistente e integração com SessionRegistry/Black Neon. Ainda não remover componentes antigos: critérios de substituição e regressão pendentes.

## Checkpoint provisionamento e Black Neon — 02/12/2026

Prova experimental da instalação mínima, provisionamento persistente e abertura do Bash Debian pela interface reutilizada aprovada, incluindo nova sessão, arquivo preservado após force-stop e recusa de substituição de geração inválida. [Evidência](evidencias/debian-provisionamento-ui-etapa8.log). Próximo: armazenamento e rede/APT. A etapa de remoção definitiva permanece condicionada às provas restantes.

## Checkpoint seletor de armazenamento — 02/12/2026

Abertura de pastas privadas e externas exclusivas do app pelo menu Arquivos, tradução de caminhos, bind PRoot limitado, leitura/escrita e persistência após force-stop aprovadas no Moto G73. Seleções fora das raízes e link de fuga recusados. [Evidência](evidencias/debian-seletor-armazenamento-etapa8.log). Acesso compartilhado e SAF ainda pendentes, não conceder ou simular autorização.

## Checkpoint compartilhado — consentimento pendente

Recusa de acesso sem concessão e regressões aprovadas. Variante experimental implementa solicitação nativa opcional e bind da subpasta escolhida. Concessão real, persistência, revogação e SAF ainda pendentes. [Evidências](evidencias/debian-armazenamento-compartilhado-etapa8.log).

Concessão manual confirmada; leitura e escrita reais em fixture de Downloads por PTY NativeSession e persistência da autorização após force-stop aprovadas. Revogação manual pendente; não considerar homologados o encerramento de sessões compartilhadas ativas, seletor gráfico com grant ou SAF.

Revogação manual comprovada: appops deny e instrumentação sem grant aprovada; APK descartável removido e metadados 1033 iguais. Ciclo de autorização e recusa aprovado no escopo NativeSession. SAF, seletor concedido e encerramento de sessões ativas na revogação continuam pendentes.

## Checkpoint SAF — ensaio controlado aprovado

Importação de arquivo e árvore, edição PTY, exportação de cópia e guardas aprovadas com provedor de teste no mesmo UID. Seletor nativo e autorização externa ainda aguardam ensaio real; sem grant amplo. [Evidência](evidencias/debian-saf-etapa8.log).

## Correção de escopo — orientação do proprietário prevalece

SAF/importação/exportação rejeitados e retirados da operação. Não retomar esses ensaios. Apenas acesso POSIX autorizado e abertura direta de pasta. Padronização dos diálogos pela paleta do original, sem nova dependência. [Evidência](evidencias/debian-correcao-escopo-dialogos-etapa8.log).

## Auditoria estática complementar da distribuição Debian (02/12/2026)

Base 8c8e087. O script de build Debian seleciona as classes do motor, da integração Debian e da UI reutilizada; não seleciona o pacote de gerenciamento legado nem RuntimeEnvironment. Inspeção direta do APK oficial de avaliação 1034 e do APK audit atual: classes DebianPackages/DebianEnvironment presentes, RuntimeEnvironment/PackageQuerySocket/ToolInstall/InstalledTool/EliteToolTestActivity ausentes, nenhum APK/DEB auxiliar, cinco bibliotecas ARM64, rootfs com 78 registros DPKG sem Node/npm/Git/Python/tree/GCC. Repositórios trixie, trixie-updates e trixie-security vinculados ao keyring Debian. Foram encontrados 76 arquivos de copyright no rootfs; isto é inventário, não auditoria completa de licenças/fontes. O alinhamento 16 KiB e a assinatura experimental do APK audit foram verificados; não equivalem a ensaio em aparelho 16 KiB.

O legado permanece no código histórico e nos testes antigos; não existe segundo gerenciador operacional no APK Debian. Referências compartilhadas e arquivos locais não commitados preservados. Backup verificável em builds/etapa8-legado-inventario.mNP1Iu/ com patch, arquivos não rastreados e inventário. Nenhuma exclusão autorizada nesta rodada antes da validação completa da substituição. Não remover bibliotecas/SDK/JNI, evidências, dependências de outros projetos nem alterar o Drax-Bot.

## Retirada operacional de receitas antigas e encerramento funcional (02/12/2026)

Autenticação administrativa e falha controlada de conexão APT passaram no Moto G73; [evidência final](evidencias/debian-apt-encerramento-etapa8.log). Retirados 19 arquivos limpos exclusivamente relacionados ao userland anterior, conforme inventário retired-paths.txt em builds/etapa8-retirada-legado.ZYOmO8/; tar comparado e SHA verificado antes da retirada. Guard do build ativo recusa backend e assets/runtime antigos, além de APK/DEB auxiliares. Build após retirada, prompt, diálogos e regressão host aprovados. Scripts mistos de build/testapp e classes históricos ainda presentes não fazem parte do fluxo ativo e não devem ser executados no checkout atual: recuperação histórica em checkout separado do commit 465a3a28c437ce269b2ea9d777e72d515cdc3a5f com backup das alterações locais. Manter fontes, licenças, histórico, JNI, SDK, evidências e artefatos pinados. Etapa 8 encerrada no escopo funcional demonstrado; independência integral e homologação de produção mantêm os critérios das etapas 11 e 15.
