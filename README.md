# Terminal Elite — Debian 13.8 ARM64 e integração Android

Projeto de código aberto sob GPL-3.0-only, preservadas as licenças dos componentes independentes, conforme LICENSE e android/product/assets/licencas/. Em desenvolvimento; não é uma release de produção homologada.

## Ambiente de desenvolvimento — transição ao GitHub

Destino oficial autorizado em 03/12/2026: https://github.com/rafael-labs-dev/terminal-elite. O desenvolvimento e builds devem migrar ao GitHub, com assinatura protegida e Ubuntu apenas como ponte após validação. Consultar [migração GitHub](docs/migracao-github.md). Não excluir o laboratório antes dos gates. Etapa 14 aberta, etapa 15 última. O histórico abaixo conserva os marcos anteriores.

### Node.js e npm no Debian ARM64

Em um ensaio no Moto G73, instalações pequenas passaram com Node 20/npm 9 e Node 24/npm 11. A resolução do grafo do Desktop Commander 0.3.4 com cache vazio apresentou `ENOENT` ao renomear uma entrada do cache com npm 9.2.0, tanto com Node 20.19.2 quanto com Node 24.22.1. Com npm 11.19.1, a resolução passou nas duas versões do Node. A causa interna segue em investigação.

Mantenha a instalação do APT. Para ferramentas que exigem Node 22.12 ou superior, como o Desktop Commander, use o Node.js oficial para Linux ARM64 e o npm que o acompanha em uma pasta privada do Debian. Verifique o SHA-256 da distribuição no [arquivo oficial do Node.js](https://nodejs.org/en/download/archive/v24.22.1) e adicione o diretório `bin` ao `PATH` apenas na sessão que precisa dele. Confirme a seleção com `node -v` e `npm -v`.

## Estado vigente — etapa 14 em execução

**Compatibilidade Linux real:** /proc integral mapeado via PRoot por autorização do proprietário, sem elevar permissões Android. free -h validado no PTY e total comparado ao kernel; alguns arquivos procfs continuam negados pelo Android. [Resultados e limites](docs/evidencias/debian-compatibilidade-procfs-etapa12.log).

A infraestrutura Linux foi redefinida pelo proprietário em 02/12/2026: Debian 13.8 Trixie ARM64, rootfs mínimo oficial, APT/DPKG e PRoot como camada candidata já aprovada em ensaio inicial Android target35. PTY/JNI, emulação, sessões, Black Neon, identidade, assinatura e integração Android são preservados. APT será a autoridade dos pacotes do convidado. Não reconstruir ferramentas Linux por padrão. O build nativo Node foi interrompido; código legado somente será removido após validação de substituição e backup. Consulte AGENTS.md, CONTINUIDADE.md e [auditoria da transição](docs/auditoria-transicao-debian.md). Não interpretar os checkpoints históricos abaixo como instruções vigentes.

**Marco de encerramento 02/12/2026:** [evidência final da etapa 8](docs/evidencias/debian-apt-encerramento-etapa8.log). APT/DPKG, central, ferramentas e projetos, autenticação administrativa e recuperação de falhas de transporte aprovados no Moto G73. Retiradas 19 receitas antigas com backup verificável; guard do APK Debian impede retorno do backend antigo. Os builds/testes do userland antigo são históricos e não devem ser executados no checkout vigente; receitas retiradas disponíveis no backup e histórico Git. Build ativo: scripts/build-debian-pty-probe.sh. Preservar JNI/SDK, licenças e alterações históricas. Não confundir marco funcional com homologação de produção. Etapa 9 aguarda autorização.

**Retomada etapa 9 (02/12/2026):** [confiança SSH e SFTP](docs/evidencias/debian-ssh-sftp-inicio-etapa9.log) aprovados no Moto G73 com OpenSSH nativo e backend de servidor existente. Etapa aberta para implementação da central cliente, favoritos, credenciais e fluxos de segurança restantes. Consultar CONTINUIDADE.md.

**Encerramento etapa 9 (02/12/2026):** [evidências](docs/evidencias/debian-ssh-sftp-encerramento-etapa9.log). Centrais SSH/SFTP e comandos integradas, confiança de host, favoritos, PTY remota, transferência LAN externa e regressões aprovadas no Moto G73. Escopo e limites documentados; etapa 10 aguarda autorização.

**Etapa 10 encerrada no escopo funcional demonstrado:** [evidências](docs/evidencias/debian-configuracoes-encerramento-etapa10.log). Catálogo de configurações e menu operacional, persistência após reinício e substituição experimental do APK, eventos IME/teclas, acessibilidade básica e regressões aprovados. Limites de homologação registrados; etapa 11 aguarda autorização.

## Antecipação das interfaces originais (etapas 12 e 13)

Por autorização específica do proprietário, notificação Black Neon e configuração inicial real do Debian foram implementadas antecipadamente e testadas no Moto G73, incluindo ações de sessão/CPU, preparação idempotente e recuperação de geração inválida. [Evidências e limites](docs/evidencias/debian-antecipacao-interfaces-12-13.log). A etapa 8 permanece no checkpoint anterior, sem iniciar etapa 9 nem publicar APK de produção. Consultar CONTINUIDADE.md.

## Histórico — arquitetura anterior (não retomar)

## Estado vigente — etapa 8 de 15

Leia primeiro [AGENTS.md](AGENTS.md), a norma permanente de arquitetura, liberdade operacional, segurança, instalação mínima, expansão e governança. O estado e a próxima ação oficiais constam no início de [CONTINUIDADE.md](CONTINUIDADE.md). O trabalho atual é Node.js/npm no Android ARM64; tree e Git já foram validados no prompt no escopo experimental. A etapa 15 permanece exclusivamente última. Os checkpoints abaixo são históricos e não substituem a retomada vigente.
**Metodologia vigente de reaproveitamento máximo:** AGENTS.md §2, autorizado em 02/12/2026, determina consulta obrigatória a componentes prontos, upstreams e fontes oficiais do Termux antes de novas implementações ou builds longos; reutilizar, adaptar, recompilar somente se necessário, desenvolver novo como último recurso, validar. A arquitetura, a identidade, a instalação mínima e a distribuição independentes são preservadas. Ver [auditoria de reaproveitamento](docs/evidencias/reaproveitamento-termux-etapa8.log). Afirmações históricas de uso exclusivamente como referência não impedem adaptações compatíveis e licenciadas autorizadas pela norma vigente.

## Etapa 8 — correção incremental Node.js e regressão da base (02/12/2026)

O primeiro make encerrou com código 2: linkedição de openssl-cli falhou em android_getCpuFeatures, referenciado pelo zlib. A biblioteca oficial cpufeatures do NDK r27c foi compilada para API 29 e vinculada estaticamente apenas aos alvos Android, com -Wl,-u,android_getCpuFeatures. O retry incremental reaproveita os objetos existentes e preserva build-attempt1.log, build-attempt1.exit e resume-build.sh em /workspaces/elite-builds/node-port. O executável auxiliar openssl-cli foi gerado após a correção. O build principal segue em execução; não há node final nem homologação Android. O script de retomada copia o binário final ao armazenamento persistente se make retornar zero.

A receita scripts/build-node-android.sh foi criada, com fonte fixada por hash, NDK r27c, GYP_DEFINES android_ndk_path e host_os=linux, compiladores separados e registro de licenças. A configuração limpa --configure-only passou após correção das duas variáveis GYP. O build integral dessa receita ainda não foi executado. O empacotamento experimental inclui licença/aviso do cpufeatures, validação ELF, alinhamento 16 KiB, dependência libc++_shared ausente e limite de 128 MiB por APK. O npm upstream contém 2.128 arquivos regulares, 14.582.310 bytes, sem symlinks, dentro dos limites de extração. A resolução de Node/npm passou a aceitar a versão exata de qualquer uma das duas entradas assinadas de teste, sem exigir atualização antes do uso. A compilação Java dessa mudança passou; a instalação e a execução permanecem pendentes. As alterações de integração são experimentais, não uma homologação de produção.

Moto G73: instalação limpa da variante básica com SHA-256 33085b7c25283daa8b17b6825ef998a79d86011dbcb16774ced5dbf9a7db558b, sem permissão INTERNET. ELITE_SESSION_INSTRUMENTATION_OK e ELITE_BLACK_NEON_OK; pacote de teste removido e metadados 1033 idênticos. A rede do aparelho não foi desligada (ADB via Wi-Fi); o app não dispõe de acesso à rede. O ensaio de instalação inicial com o aparelho efetivamente desconectado ainda não foi realizado.

Próximo: verificar build.exit e binário persistido; validar ELF/NEEDED/alinhamento, preparar APKs experimentais e catálogo assinado, instalar mediante confirmação nativa, executar node/npm e o projeto fixado no Moto G73, validar acesso pelo navegador e limpar exclusivamente os pacotes de teste. Não desligar o Codespace enquanto a compilação estiver ativa. As fontes/objetos de trabalho da tentativa atual ainda residem em /tmp; tarball, receitas, backups e logs estão preservados em /workspaces. Etapa 8 permanece aberta.


## Etapa 8 — retomada Node.js/npm: pré-validação de 02/12/2026

A main remota foi conferida em 44bfcc194ca3affba3907b4d96798c98670e8173. O checkout histórico do Codespace estava divergente e modificado; foi preservado. A árvore isolada /workspaces/elite-node-stage8, em HEAD destacado nesse commit, já continha alterações de integração ainda não commitadas e a compilação Node.js em execução. Não houve reset nem novo download. A fonte Node.js 24.22.3 teve SHA-256 confirmado; npm 11.19.1 foi conferido no tarball. Configuração Android ARM64/API 29 concluída, build make -j4 V=1 ainda em curso na última observação. A fonte extraída e os objetos estão em /tmp, sujeitos à perda por reinício; tarball, logs e cópias do diff e dos arquivos não rastreados estão em /workspaces/elite-builds/node-port. Não confundir esse estado com conclusão do build.

Pré-validação no Codespace: javac API 35 com avisos tratados como erros passou; sintaxe Bash passou; lançador npm compilado para ARM64/Bionic com alinhamento ELF de 16 KiB (não é homologação em dispositivo de 16 KiB); CTest da base existente 11/11 passou. Build completo da variante básica sem catálogo experimental passou na verificação de ausência de ferramentas opcionais e não declara INTERNET. APK SHA-256 33085b7c25283daa8b17b6825ef998a79d86011dbcb16774ced5dbf9a7db558b. Nenhuma instalação Android foi realizada nesta retomada. Moto G73 visível por ADB; 1033 permaneceu presente, pacotes descartáveis ausentes. Evidência: docs/evidencias/node-prevalidacao-etapa8.log.

Próximo: verificar build.exit, preservar o binário final em /workspaces, auditar ELF/NEEDED/alinhamento, concluir e validar pacote assinado separado, testar node/npm no prompt e servidor local no Moto G73, limpar somente os pacotes de teste e comparar metadados 1033. Instalação básica nova sem rede, addons nativos, coexistência de versões, catálogo de produção e matriz Android continuam pendentes. Não avançar de etapa sem autorização.


Motor próprio destinado ao produto Terminal Elite 1033 confirmado pelo proprietário. O código do motor é independente; preservar integralmente a identidade com.terminal.elite, o certificado permanente e o design Black Neon da versão instalada. O aplicativo experimental é apenas instrumento de diagnóstico. O planejamento vigente está em docs/planejamento-integracao-1033.md e substitui roteiros históricos incompatíveis.

## Estado histórico — checkpoint da etapa 7

**Retomada histórica: etapa 7 de 15, base técnica 31a818f (superada pela etapa 8).** Dash com libedit/ncurses estáticos e 32 verificações no Moto G73. Iniciar pela recuperação do perfil editável inicial interrompido, depois estratégia de ferramentas adicionais e validação de armazenamento compartilhado com consentimento. Consultar a seção Retomada imediata no Work em CONTINUIDADE.md; os checkpoints históricos não são instruções para reiniciar. Servidor ARM64, worktree /tmp/elite-plan14-work-4a472de; Codespace desligado. Preservar instalação 1033. Evidência docs/evidencias/validacao-edicao-shell-etapa7.log.

Etapas 3, 4 e 5 concluídas tecnicamente no escopo validado: motor ANSI/VT e Unicode, histórico, seleção, reflow, atributos, aplicações interativas e ponte JNI v5. A ponte utiliza identificadores opacos não reutilizados, oito slots nativos, leases exclusivos, validação de argumentos e snapshots, rollback de inicialização e tratamento de falhas de memória. Somente os onze métodos JNI são exportados. Release/UBSan, testes Java/JNI e compilação SDK35 aprovados; NDK r27c oficial e regressão final Moto G73 11/11 C e 10/10 ART/JNI, incluindo OOM real e recuperação. Evidências docs/evidencias/validacao-final-etapa3-1033.log e docs/evidencias/validacao-final-etapa4-1033.log. Não é homologação do produto integrado; limitações e pendências constam das evidências. Produto 1033 e teclado padrão preservados.

Etapa 5: registro e ciclo de vida revisados, descarte de frames na remoção, serviço em primeiro plano sem wakelock e parada automática, testes de concorrência e instrumentação de Activity, segundo plano, alternância e Gboard no Moto G73 aprovados. Evidência docs/evidencias/validacao-final-etapa5-1033.log. Etapa 6: integração técnica Black Neon e contratos de navegação validados no Moto G73 (27 verificações); matriz docs/criterios-aceitacao-etapa6.md. Etapa 7 em execução conforme a retomada vigente acima; funcionalidades dependentes e homologação integral permanecem obrigatórias. O planejamento de 15 etapas em docs/planejamento-integracao-1033.md prevalece sobre registros históricos.

Para repetir os testes no Linux:

    cc -std=c11 -Wall -Wextra -Werror native/elite_pty.c tests/pty_smoke.c -o /tmp/terminal-elite-pty-smoke
    timeout 10 /tmp/terminal-elite-pty-smoke
    cc -std=c11 -Wall -Wextra -Werror native/elite_screen.c tests/screen_smoke.c -o /tmp/terminal-elite-screen-smoke
    /tmp/terminal-elite-screen-smoke
    cc -std=c11 -Wall -Wextra -Werror native/elite_pty.c native/elite_screen.c native/elite_session.c tests/session_smoke.c -o /tmp/terminal-elite-session-smoke
    timeout 10 /tmp/terminal-elite-session-smoke

## Próximas integrações — roteiro histórico inicial

Referência histórica; seguir o planejamento vigente de 15 etapas, não a numeração abaixo.

1. Validar a camada PTY com Android NDK ARM64, integrar o ciclo de vida das sessões e testar suspensão, retomada e troca de aplicativo.
2. Ampliar o interpretador ANSI/VT e integrar histórico, seleção, teclas e renderização própria. Conferir o comportamento com aplicações interativas.
3. Validar PRoot e um sistema de arquivos ARM64 em aparelho sem depender da instalação de outro terminal. O conjunto inicial proposto inclui Bash, coreutils, findutils, grep, sed, tar, gzip, certificados CA e APT. Git, Python e ferramentas adicionais entram pelo catálogo após validar dependências e registrar licenças. O repositório de pacotes precisa de índices assinados.
4. Reproduzir Black Neon, prompt de duas linhas, menu lateral, teclas auxiliares, sessões e seletor de diretório. Solicitar acesso a arquivos na primeira abertura, respeitar recusa e revogação, e manter o shell utilizável em qualquer caso.
5. Testar o aplicativo completo no Moto G73, inclusive ao alternar para outro app. Assinar o APK com o certificado permanente do proprietário somente após verificar pacote, arquitetura, versão e estratégia de instalação.

Tratar arquivos do protótipo e da versão instalada como ambientes separados até validar migração. Manter dados de assinatura fora do código e registrar licenças e avisos das dependências antes de distribuí-las.

## Registro de continuidade — 01/12/2026

Melhoria do motor de tela independente: modos DEC 1049 e DEC 25, sem alteração do design Android. A tela principal é restaurada ao sair da tela alternativa; a memória para duas telas é reservada na criação, limitada pelas dimensões máximas, evitando falha de alocação durante a troca. O teste de tela cobre sequências fragmentadas, reentrada, restauração e parâmetros inválidos. Esta etapa não implementa servidor gráfico, renderização Android ou APK.

Validação: 3/3 testes em Debug e 3/3 em Release; teste da tela com UBSan aprovado. AddressSanitizer não executou por limitação do espaço virtual ARM64 no ambiente de testes; não há homologação Android nesta etapa.

## Checkpoint — redimensionamento e auditoria nativa

O proprietário autorizou a execução contínua das etapas, com correções, testes e registros, sem solicitações intermediárias por mera mudança de etapa. Permanecem as restrições de não instalar APK por ADB, não assumir despesas não autorizadas e não declarar homologação sem testes reais. O protótipo independente continua separado da versão 1033, que serve exclusivamente de referência; nenhuma parte do aplicativo legado foi substituída ou alterada neste checkpoint.

A árvore do motor independente foi clonada no Codespace em /workspaces/terminal-elite-engine, a partir de cc43b1f00785692bb13116d6c68a37b404d4a6c5. O baseline Release passou nos três testes existentes. Implementados elite_screen_resize_copy, elite_screen_dimensions e elite_session_resize: recorte de células sem reflow, preservação das duas telas, estado do parser UTF-8/ANSI, cursor limitado às dimensões e alteração do PTY por ioctl antes da troca de buffer. Falhas deixam o buffer anterior intacto; mesmo tamanho evita nova alocação. Foram corrigidas entradas inválidas na API de sessão e a inicialização da estrutura PTY em caso de erro. O primeiro teste de resize falhou por escapes duplicados na fixture C, corrigidos antes da nova validação.

Debug, Release e UBSan: quatro testes aprovados em cada configuração, incluindo teste determinístico de estresse de 20.000 operações de parser e redimensionamento e teste do tamanho efetivo do PTY via stty. NDK 27.2.12479018, Clang 18.0.3, API 21, arm64-v8a: biblioteca estática compilada; objetos ELF64 AArch64 verificados. Evidência: docs/evidencias/validacao-redimensionamento-arm64.log. Biblioteca em /tmp/elite-engine-android-arm64/libelite_engine.a, SHA-256 b249498f8d1191daeab80432027a783d6e805c71b41e2d51e697e6ef0f5a6a8a. Artefato temporário reproduzível; não é APK nem teste Android.

Próximo ponto: integração JNI própria e testes de ciclo de vida, seguida de renderização e entrada Android, histórico de tela e compatibilidade Unicode/ANSI avançada. Ainda é necessário validar PTY e processos no Android, ambiente Linux independente, gerenciamento de pacotes, integração visual Black Neon e homologação. Não há emulador/aparelho validado neste checkpoint. Não presumir que a etapa completa está concluída. Não usar código do Termux como base para o novo motor.

## Checkpoint — ponte JNI independente

Continuidade imediata do checkpoint c69329daf584b32a5a4b290290f86ac7887a2e84. A ponte JNI foi implementada em native/elite_jni.c, e seu proprietário Java em java/com/terminal/elite/engine/NativeSession.java. A API abre um PTY real com executável, diretório, argumentos e ambiente explícitos; recebe entrada, devolve eventos de saída/EOF, redimensiona, retorna o código de saída e entrega uma cópia das células e do cursor para renderização. A classe é AutoCloseable, serializa chamadas e invalida o handle antes de fechar; deve ser usada por um worker e fechada explicitamente. O código não injeta comandos em outras sessões. Há limites de dimensão, espera, entrada e argumentos; UTF-8 é validado sem NUL e sem conversão JNI modified UTF-8 de caminhos. O snapshot é um vetor novo, sem exposição de ponteiros nativos. Escrita parcial e EAGAIN são tratados pelo contrato de bytes aceitos, cabendo ao futuro controlador manter a fila restante.

O CMake gera libelite_jni.so por padrão no Android; no host habilitar ELITE_BUILD_JNI=ON. O teste tests/JniSmoke.java exercita PTY real com shell do host, falha de abertura, rejeição de NUL, UTF-8, cor, redimensionamento, status e encerramento idempotente. Quatro testes C passaram novamente e o teste JNI passou com -Xcheck:jni. A primeira compilação Android da ponte falhou devido à colisão da função auxiliar raise com signal.h; corrigido para elite_jni_throw, recompilado e testado. A JVM do host é JDK 25; as classes foram compiladas com --release 8 para compatibilidade de bytecode e o aviso de acesso nativo foi tratado na execução do teste. Não houve execução na ART do Android.

Para reproduzir no host com CMake e JDK 11 ou superior:

    cmake -S . -B /tmp/elite-engine-jni-host -DCMAKE_BUILD_TYPE=Release -DELITE_BUILD_JNI=ON
    cmake --build /tmp/elite-engine-jni-host
    ctest --test-dir /tmp/elite-engine-jni-host --output-on-failure
    mkdir -p /tmp/elite-engine-jni-classes
    javac --release 8 -d /tmp/elite-engine-jni-classes java/com/terminal/elite/engine/NativeSession.java tests/JniSmoke.java
    java -Xcheck:jni -Djava.library.path=/tmp/elite-engine-jni-host -cp /tmp/elite-engine-jni-classes JniSmoke

Em JDK recente, acrescentar --enable-native-access=ALL-UNNAMED se exigido pelo runtime. No Android, usar o toolchain CMake do NDK 27.2.12479018, ANDROID_ABI=arm64-v8a, ANDROID_PLATFORM=android-21, ELITE_BUILD_JNI=ON e BUILD_TESTING=OFF.

Biblioteca Android ARM64 validada estaticamente: /tmp/elite-engine-android-arm64/libelite_jni.so, SHA-256 b461833b76b57916adfda7b0563864a3bc4b07c5e18994ebeab9f93ca1622f24. ELF64 AArch64, sete exports JNI esperados, dependências dinâmicas libc.so/libm.so/libdl.so. Evidência em docs/evidencias/validacao-jni-arm64.log. Artefato temporário reproduzível. Nenhum APK foi criado, assinado ou instalado nesta intervenção.

Próximo ponto exato: criar controlador de sessão em worker com fila de entrada limitada e tratamento de escrita parcial, ciclo de vida Android e renderização própria do snapshot, preservando Black Neon como referência visual. Validar PTY/JNI e suspensão/retomada na ART e no Moto G73 antes de homologar integração. Histórico de rolagem, reflow, largura dupla/combinação Unicode, atributos ANSI/VT avançados e gerenciamento de processos descendentes ainda exigem desenvolvimento/testes; o encerramento atual controla o filho direto e não garante terminar todos os descendentes. Sistema de arquivos e ambiente Linux independente, catálogo de pacotes, conexão, comandos, configurações, ajuda, segurança e otimização completa permanecem pendentes. Preservar a versão 1033 como referência; não copiar código ou motor do Termux para a nova implementação. Manter autorização contínua, documentação e testes por checkpoint, sem aprovações intermediárias meramente formais; respeitar bloqueios reais e não declarar conclusão sem evidência.

## Checkpoint — controlador de sessões em worker

Base 8385b6add9d8cbe9680f04ecd97c524a5b072207. Implementado SessionController.java no motor independente, com proprietário de sessão em worker, estados STARTING/RUNNING/DRAINING/EXITED/FAILED/CLOSED, fila FIFO limitada a 65536 bytes, envio de blocos de até 4096 bytes, tratamento de escritas parciais e zero, rejeição explícita quando a fila está cheia, coalescência de redimensionamento, fechamento assíncrono e preservação de snapshots imutáveis. A atualização de frames durante a atividade é limitada a aproximadamente 30/s, com publicação final ao EOF. O controlador não referencia Activity, não depende de código Termux e não instala APK. O consumidor deve tratar send=false como contrapressão e repetir ou avisar; close descarta entrada pendente e pode ocorrer com uma operação já em curso. O fechamento atual controla o filho direto, não garante encerramento de todos os descendentes.

Validação em Linux x86_64 no Codespace, bytecode Java 8 e JNI com -Xcheck:jni: 4/4 testes nativos, regressão JNI aprovada, 20 execuções consecutivas da bateria ControllerSmoke aprovadas. Casos: PTY real, saída/cor/Unicode, dimensões, snapshot defensivo, saída natural, fila cheia, escrita parcial e zero simuladas, falha de inicialização, fechamento idempotente durante execução e inicialização, duas sessões reais independentes. Corrigidos escapes duplicados da fixture Java de duas sessões, que inicialmente impediam compilação e depois deixavam o shell aguardando newline. A evidência final está em docs/evidencias/validacao-controlador-sessoes.log. Não equivale a teste ART ou Android real.

Próximo ponto: renderizador Android próprio consumindo Frame, entrada física/IME e teclas auxiliares; retenção do controlador durante recriação de interface, validação de recursos e ciclo de vida; depois ambiente Linux independente e catálogo de pacotes. Preservar o aplicativo 1033 e o desenho Black Neon como referência, não reutilizar seu motor, não instalar por ADB. Nenhuma homologação Android, APK novo, assinatura ou publicação nesta etapa. Prosseguir com a autorização contínua já registrada.

## Checkpoint — renderizador Android inicial e entrada de teclado

Base 5bef12834fa84034ab0bf5176e24474af75ba804. Implementados TerminalView.java em android/java/com/terminal/elite/engine/, TerminalInput.java e TerminalPalette.java em java/com/terminal/elite/engine/. O renderizador usa Canvas e os frames imutáveis do SessionController, desenha fundo, células, 16 cores ANSI e cursor, solicita redimensionamento conforme área útil e tamanho de fonte, limita a consulta visual a aproximadamente 30/s e suspende a consulta ao ocultar/desanexar a View. Não é proprietário da sessão. Conexões IME antigas são invalidadas ao trocar sessão, perder foco ou desanexar a View. Suporta entrada UTF-8, teclas de navegação, Enter, Backspace, Tab, Escape, controle e Alt, composição/commit básicos da IME e rejeição explícita de entrada quando a fila não aceita bytes. Teclas auxiliares podem chamar os métodos de envio da View; a barra gráfica ainda não foi implementada. Paleta inicial escura compatível com o conceito Black Neon; não é homologação do design completo.

Validação: InputSmoke aprovou 14 teclas e verificações de controle, Alt, Unicode, limites, exclusão e paleta. Quatro testes nativos, JNI e controlador passaram. O código Java Android compilou contra android-35/android.jar com bytecode Java 8 e avisos tratados como erros. Corrigido o uso de scaledDensity obsoleto com TypedValue.applyDimension. Logs: docs/evidencias/validacao-renderizador-entrada.log. Não houve execução da View na ART, teste de IME real, renderização em dispositivo ou APK. Largura dupla/combinação, histórico, seleção, reflow, teclas de função, modos avançados de entrada, acessibilidade de conteúdo e comportamento de IME ainda exigem desenvolvimento e validação. A renderização atual recorta cada glifo à célula; não a confundir com emulação completa.

A partir deste checkpoint, o arquivo CONTINUIDADE.md é o registro operacional obrigatório de retomada. O README conserva o histórico; as evidências permanecem versionadas. Atualizar ambos conforme necessário e sincronizar com o GitHub ao concluir cada checkpoint. Próximo passo: proprietário de múltiplas sessões independente de Activity, integração de ciclo de vida Android e aplicativo de teste separado, sem substituir a 1033; validar renderização e entrada na ART antes de integrar ambiente Linux independente.

## Checkpoint — proprietário de múltiplas sessões

Base ddf72e8ce7e9205b5a1ac271c5f669090a69de23. SessionRegistry.java centraliza a propriedade dos SessionController sem referência Android. Limite configurável de 1 a 8 sessões; IDs monotônicos não reutilizados, seleção automática ao criar. Renomeação preserva identidade/controlador; remoção fecha a sessão e seleciona a próxima, ou anterior no fim da lista; sessões em encerramento conservam capacidade até o worker terminar. Lista e metadados são snapshots imutáveis. SessionController.isTerminated distingue estado lógico de término do worker. A View continua consumidora, sem responsabilidade de fechamento. Identidade estável durante a vida do registro, não persistida após morte de processo.

Validação: CMake Release, 4/4 CTest, compilação Java 8 com avisos tratados como erros, InputSmoke, JniSmoke e ControllerSmoke aprovados; RegistrySmoke aprovado em 20 execuções consecutivas com -Xcheck:jni. Exercitados IDs, seleção, renomeação, snapshots, limite, remoção, encerramento, ocupação durante inicialização bloqueada, troca simulada de consumidor e isolamento de PTYs reais. SDK temporário ausente; nenhuma execução ART, recriação Android real ou APK neste checkpoint. Nenhum código, infraestrutura ou pacote Termux incorporado, nenhuma alteração visual ou na versão 1033. Evidência e hashes: docs/evidencias/validacao-registro-sessoes.log. Reproduzir com comandos atualizados em CONTINUIDADE.md.

Próximo ponto: integração de ciclo de vida Android com SessionRegistry, recriação de Activity, IME e barra auxiliar Black Neon, seguida de APK de teste de identidade separada e validação real. O limite de oito é uma decisão inicial de proteção de recursos, sujeita à medição em dispositivo.

## Checkpoint — aplicativo Android experimental separado

Base 112af2228d7e006c0358288c4c3d81d1e97d6980. Criados android/testapp/AndroidManifest.xml, EliteTestApplication e EliteTestActivity e scripts/build-test-apk.sh. A Application é proprietária process-local do SessionRegistry; a Activity não fecha sessões ao ser destruída, apenas desanexa a View e suspende consultas ao ocultar. A seleção é restaurada da Application ao iniciar Activity; morte de processo perde as sessões. Interface experimental usa a paleta Black Neon do próprio motor, com abas, criação, renomeação, confirmação de remoção, estado, IME, ESC/TAB/CTRL+C/CTRL+D, setas, HOME/END/ENTER. TerminalView limpa teclas físicas pendentes ao trocar sessão. Não é o desenho final aprovado, não contém código ou infraestrutura Termux. O shell /system/bin/sh é apenas fixture do Android, não o ambiente Linux independente.

SDK 35 rev. 2, Build Tools 35.0.0 e NDK 27.2.12479018 restaurados a partir das distribuições oficiais com checksums SHA-1 conferidos. Primeira compilação Java falhou por API SOFT_INPUT_ADJUST_RESIZE obsoleta; removida chamada redundante, mantendo declaração no manifest e insets modernos. Corrigido título de largura zero em container rolável e atualização ao onStart. Java 8 com avisos tratados como erros, D8, aapt2, NDK ARM64/API 21, zipalign 16 KiB e assinatura teste v1/v2/v3 aprovados. Aviso do próprio apksigner sobre acesso nativo no JDK 25 não impediu assinatura ou verificação. JNI contém sete exports e depende apenas de libc, libm e libdl. Regressões: 4/4 nativas, InputSmoke, JniSmoke, ControllerSmoke e RegistrySmoke passaram. Evidência completa em docs/evidencias/validacao-apk-teste-arm64.log.

APK experimental: pacote com.terminal.elite.engine.testapp, versionCode 1, 0.1-test, API mínima 21, alvo 35, arm64-v8a, 168462 bytes. SHA-256 e3b4d7467ca423005eb389e301f84f72e435fb90ecacef1cb9a65bdbcd4f2ed3. JNI SHA-256 c464b2ec940a7042f215f2403c0e30d07d806d8675903e6b10fd89bc33dc46a7. Certificado de teste SHA-256 8c1f3ec2c4c1c858df6f3fdb9a0ab33b8e2af7865a2a358146b61d31bc429102. Artefato preservado fora da árvore Git em /workspaces/terminal-elite-artifacts/0.1-test-arm64/terminal-elite-engine-test-arm64.apk e SHA256SUMS. A versão 1033 tem applicationId com.terminal.elite e não foi alterada. Não foi usado certificado de produção. Reproduzir com ANDROID_SDK_ROOT=/tmp/elite-independent-sdk scripts/build-test-apk.sh. Chave exclusivamente de teste fora da árvore; não publicar nem misturar com chaves de produção.

Pendente: instalação manual e validação ART real no Moto G73 conforme docs/validacao-android-manual.md. Nenhum APK foi instalado por ADB ou homologado. A emulação ANSI/Unicode completa, ambiente Linux independente, gerenciamento de pacotes e desenho integral permanecem pendentes. Não passar build estático por teste em aparelho.

## Checkpoint parcial — distribuição privada do APK experimental

Pré-release privada [engine-test-0.1-arm64](https://github.com/rafael-labs-dev/terminal-elite-engine/releases/tag/engine-test-0.1-arm64), vinculada ao commit de build 19bc3157e1eb9bad6fe2ec880d0b24b1aab2b196, com APK e SHA256SUMS. Artefato baixado novamente e integridade SHA-256 confirmada. A etapa Android ainda depende da instalação manual e execução real; nenhuma alteração de código ou homologação adicional.

## Checkpoint parcial — consolidação do produto 1033

Inventário estático reproduzível de 423 arquivos, 249 arquivos textuais com referências ao legado, 77 recursos visuais/fontes/licença e nove binários por hash. Duas execuções idênticas. Regras de identidade, assinatura e preservação visual e sequência de 12 etapas consolidadas em docs/planejamento-integracao-1033.md. O código do produto, recursos e assinatura não foram alterados. Auditoria recursiva, proveniência e integração ainda pendentes. Não confundir a verificação do APK 1033 com assinatura de um novo build.

## Checkpoint parcial — inspeção binária da base 1033

Auditoria por leitura do APK, bootstrap ELF/ZIP, catálogo e seis DEB, sem execução ou alteração do produto. 764 arquivos de payload idênticos entre APK assinado e não assinado, certificado permanente e hashes reconferidos. 18.424 arquivos do bootstrap inspecionados, 148 registros dpkg e 410 achados lexicais no bootstrap. Evidência: docs/evidencias/inventario-binario-1033.json; matriz inicial e limites em docs/planejamento-integracao-1033.md. Próximo: proveniência/licenças e classificação de vínculos operacionais, guarda de assinatura e identidade; validação Android pendente.

## Checkpoint parcial — proveniência, guarda de identidade e requisitos de pacotes

Classificados os 148 pacotes (132 candidatos upstream, oito avaliar portabilidade, oito substituir/reimplementar) e 77 recursos da base 1033; correspondência histórica não certifica licença ou compatibilidade. Implementada guarda de applicationId, sharedUserId, versionCode, ARM64 e certificado permanente, com 10 testes aprovados e rejeição de artefatos/chave divergentes. Evidências: docs/evidencias/proveniencia-base-1033.json, validacao-guarda-produto-1033.log e relato-android-1033.md. Catálogo amplo sob demanda; pkg, apt, dpkg e Node.js priorizados para ambiente próprio. Próximo: conectar guarda ao workflow autorizado e verificar chave no runner; não usar chave de teste para produto. Nenhum novo APK ou execução Android.

## Checkpoint — preflight de assinatura e vínculos operacionais

O workflow de verificação foi adicionado ao repositório que contém os segredos permanentes. Run 46683514120 aprovado, com alias e certificado conferidos sem exposição da chave. Revisão endurecida 5f573ea, run 46683822940. Classificação estática confirma caminhos operacionais incompatíveis em pkg, login, perfis e preinst, além da origem APT legada. Evidências em docs/evidencias/validacao-certificado-permanente.log e classificacao-vinculos-operacionais-1033.md. Nenhuma instalação ou compilação de produto nesta intervenção.

A revisão reforçada do preflight (5f573ea, run 46683822940) passou e confirmou o certificado e alias. Regressão Release do motor no host: CTest 4/4 e quatro baterias Java/JNI aprovadas, evidência docs/evidencias/validacao-regressao-pty-1033.log. A auditoria jurídica definitiva e testes Android permanecem pendentes; nenhum APK de produto criado.

## Checkpoint — encerramento de grupos PTY

O motor próprio usa waitid WNOWAIT antes de sinalizar o grupo original liderado pelo filho, evitando sinalizar o identificador após o reap. Encerramento explícito e saída natural do líder terminam esse grupo via SIGKILL antes de waitpid, com status em cache e drenagem de saída armazenada. Não altera disposição global de sinais; rejeita auto-reap SIGCHLD. Requer propriedade exclusiva do filho. Testes Release e Debug/UBSan 5/5, fixture de grupos 50/50, quatro baterias Java/JNI e build NDK ARM64/API 21 aprovados. Limites: grupos distintos de job control, processos destacados e forks concorrentes não abrangidos; sem execução real Android. Nenhum novo APK ou alteração visual. Evidência: docs/evidencias/validacao-grupos-pty-1033.log.

## Checkpoint — primeira ampliação ANSI/VT

Regiões de rolagem, origem, inserção/remoção de caracteres e linhas, deslocamentos, save/restore, autowrap, isolamento de estado da tela alternativa e descarte de ESC intermediários não suportados. Implementação própria; referência semântica XTerm Control Sequences, sem incorporar código. Margens reiniciadas no resize, ainda sem reflow; célula e JNI mantidos. Release/UBSan 6/6, VT 50/50, quatro baterias Java/JNI e NDK ARM64 aprovados. Evidência docs/evidencias/validacao-vt-avancado-1033.log. Etapa 3 parcial; histórico, Unicode avançado, cores estendidas, seleção, reflow, respostas, teclado e validação Android pendentes.

## Planejamento anterior — 14 etapas

Reorganização autorizada pelo proprietário: etapas 1–11 preservadas; etapa 12, modernização da notificação permanente, e etapa 13, modernização da instalação inicial das dependências, com duas referências visuais oficiais documentadas em docs/referencias-visuais/etapas-12-13.md. A antiga etapa 12 passa a 14, otimização global e homologação final, somente após validação das demais. Ver docs/planejamento-integracao-1033.md e CONTINUIDADE.md. Checkpoint técnico de retomada: etapa 3, emulação VT 4a472de; sem alteração do motor ou da 1033 neste registro. O texto histórico de 12 etapas acima descreve o planejamento anterior, não o vigente.

## Checkpoint — histórico nativo limitado

Ring do histórico primário com até 1000 linhas e 512 KiB de células por sessão, alocação sob demanda, descarte das mais antigas, preservação de cores, isolamento da tela alternativa, limpeza CSI 3J e resize com cópia independente sem reflow. API C disponível; JNI e interface ainda não expõem o histórico. Release, UBSan e Release/JNI: 7/7 em cada bateria; history_smoke 50/50; quatro baterias Java/JNI aprovadas no servidor. Codespace desligado, ARM64 e Android real pendentes. Evidência docs/evidencias/validacao-historico-nativo-1033.log.

## Checkpoint — navegação no histórico

Histórico nativo acessível por JNI com metadados de invalidação, capturas imutáveis sob demanda pelo controlador e captura ao sair naturalmente; interface experimental permite arrasto vertical, roda e ações de acessibilidade, com retorno à tela viva ao enviar comando. Invalida capturas ao limpar, alternar buffer ou redimensionar. Não copia todo o ring a cada frame e não altera o design 1033. A memória da cópia Java é adicional ao limite nativo. Host Release/JNI e UBSan 7/7, HistoryBridgeSmoke 30/30, demais baterias Java/JNI e Java contra SDK 35 aprovados. NDK Android, gestos reais, seleção, Unicode avançado e reflow pendentes. Ver docs/evidencias/validacao-integracao-historico-1033.log.

## Checkpoint — largura Unicode e marcas combinadas

Tabelas UCD 16.0.0 geradas de forma reproduzível com Python e licença Unicode v3 preservada em docs/licencas/Unicode-3.0.txt. Política de duas células para W/F atribuídos, uma para ambíguos, até três marcas Mn/Me contíguas; tratamento de pares em edição, histórico, tela alternativa e resize sem reflow. JNI v2 com sete inteiros por célula; recompilar Java e JNI juntos. Histórico nativo continua limitado a 512 KiB e 1000 linhas; memória de telas e capturas aumentou. CTest Release/JNI e UBSan 8/8, Unicode 50/50, HistoryBridge 20/20 adicionais, demais baterias Java/JNI e Java contra SDK 35 aprovados. Não é suporte completo a clusters, emoji ZWJ, bidi ou shaping. Sem build NDK Android, APK ou teste ART nesta revisão. Próximo: seleção/cópia, reflow, cores, respostas e teclas de função. Evidência docs/evidencias/validacao-unicode-1033.log.

## Checkpoint — seleção e cópia de textos

TerminalSelection seleciona glifos completos, marcas combinadas e conteúdo histórico em viewport congelada. Interface experimental: toque prolongado/arrasto, destaque temporário, Copiar/Cancelar, Ctrl+Shift+C e ESC; clipboard explícito com limite de 65536 unidades UTF-16 e indicação de sensibilidade compatível, sem log do conteúdo. Não confundir linhas físicas com quebras lógicas; reflow e seleção além da viewport pendentes. Release/JNI 8/8, seis baterias Java/JNI, SelectionSmoke 20/20 adicionais, compilação Java SDK 35 final aprovada. Testes Android reais e NDK pendentes. Evidência docs/evidencias/validacao-selecao-1033.log.

## Checkpoint — reflow inicial e quebras lógicas

Metadados de linha distinguem quebra suave e ocupação real. Reflow da saída primária sequencial com cursor ao fim lógico, sem achatar todo o histórico; redimensionamento preserva glifos, marcas e linhas retidas, com fallback de recorte para layouts complexos/alternativos. JNI v3 acrescenta um inteiro por linha e requer biblioteca da mesma revisão. Seleção une quebras suaves conhecidas e conserva as reais. Release/JNI e UBSan 9/9, reflow 50/50, seis baterias Java/JNI, seleção 20/20 adicionais, Java SDK 35 aprovados. Reflow de layouts editados, NDK Android e validação no dispositivo pendentes. Ver docs/evidencias/validacao-reflow-1033.log.

## Checkpoint — cores estendidas e atributos SGR

Suporte a 256 cores indexadas, RGB de 24 bits e atributos de texto com resets seletivos. Paleta Black Neon original preservada; histórico/reflow, cursores salvos e tela alternativa transportam os atributos. JNI v4 acrescenta um inteiro de atributos por célula. View experimental aplica estilos, e cópia explícita mascara texto oculto. Release/JNI e UBSan 10/10, SGR 50/50, seis baterias Java/JNI, histórico e seleção 20/20 adicionais cada, Java SDK 35 aprovados. Sem NDK Android, APK ou validação real; SGR avançado adicional, respostas e modos/teclas pendentes. Evidência docs/evidencias/validacao-cores-sgr-1033.log.

## Checkpoint — respostas às consultas ANSI/VT

DSR, CPR normal/privado, DA primária conservadora e dimensão em células; fila limitada por sessão, drenagem não bloqueante via PTY e preservação no resize. Nenhum acesso a clipboard ou dados do usuário. JNI v4 e interface 1033 intactos. CTest 11/11 Release/JNI e UBSan, consultas 50/50, sete baterias Java/JNI, QueryBridgeSmoke 20/20 adicionais e Java SDK 35 aprovados. Não constitui homologação VT100/xterm completa. Próximo: modos de teclado, teclas de função e aplicativos interativos; NDK Android e testes reais pendentes. Evidência docs/evidencias/validacao-consultas-terminal-1033.log.

## Planejamento vigente — 15 etapas

Etapas 1–13 mantidas; etapa 14 Terminal Elite Update Manager e central Atualizações e novidades, conforme docs/update-manager.md; etapa 15 otimização e homologação definitiva, exclusivamente última. O updater deve preservar dados e assinatura e bloquear incompatibilidades; distribuição pública exige autorização. Teclado F1–F12 e DECCKM validados: CTest Release/JNI e UBSan 11/11, oito baterias Java/JNI, 20/20 repetições de teclado e compilação Java SDK 35. Próximo: terminfo e aplicações interativas. Não há APK novo ou homologação Android. Ver CONTINUIDADE.md e docs/evidencias/validacao-teclado-independencia-1033.log.

Destino de distribuição confirmado: https://github.com/rafael-labs-dev/terminal-elite, público e vazio até conclusão/homologação das 15 etapas. Os repositórios de desenvolvimento continuam privados e com nomes preservados. Publicação somente após auditoria de licenças, segurança e conteúdo. Ver docs/update-manager.md.

## Checkpoint — terminfo próprio

Descrição terminal-elite.src sem herança de outro terminal. Compilação tic, leitura infocmp, tput colors=256, fixture ncurses real aprovada e 20/20 repetições adicionais; CTest Release/JNI 11/11. Integração no ambiente Android, aplicações adicionais, NDK/ART e emulação restante pendentes. Evidência docs/evidencias/validacao-terminfo-1033.log.

## Checkpoint — aplicações interativas reais

Testes Bash/Readline 5.3.9, Less 668 e Neovim 0.11.6 com TERM=terminal-elite e PTY/JNI no host. Teste inicial aprovado, 20/20 repetições adicionais por programa, CTest 11/11. Evidência docs/evidencias/validacao-aplicacoes-interativas-1033.log. Sem homologação Android ou compatibilidade universal; modos adicionais, Unicode/reflow e NDK/ART pendentes.

## Checkpoint — keypad e colagem delimitada

Modos de teclado numérico e DEC 2004, colagem explícita protegida, cancelamento por desativação do modo antes do envio e validação com Bash real. Release/JNI e UBSan 11/11, onze baterias Java/JNI, PasteBridge 20/20 adicionais, Java SDK 35. Não é garantia universal contra execução involuntária; IME, interface Android e NDK ainda pendentes. Evidência docs/evidencias/validacao-colagem-teclado-1033.log. Próximo Unicode/reflow e Android.

## Checkpoint — Unicode e recuperação de reflow

Tratamento de UTF-8 inválido/truncado no EOF, recuperação de reflow após limpeza em condições seguras e preservação do alvo de marcas combinadas no resize. Release/JNI e UBSan 11/11, 90 repetições adicionais, onze baterias Java/JNI. Evidência docs/evidencias/validacao-unicode-reflow-1033.log. Teclado padrão Android via IME e barra auxiliar original; nenhum teclado personalizado. Clusters complexos, reflow adicional e NDK/Android pendentes.

## Checkpoint — combinações de emoji Unicode 16

Suporte limitado a modificadores de emoji e sequências ZWJ de pictogramas largos, com dados Unicode oficiais e gerador reproduzível. Sem aumentar a estrutura da célula. Histórico, cópia e resize validados. Release/JNI e UBSan 11/11, 90 repetições adicionais e onze baterias Java/JNI. Evidência docs/evidencias/validacao-emoji-unicode16-1033.log. Clusters universais, NDK ARM64 desta revisão e renderização Android ainda pendentes.

## Checkpoint — validação ARM64/Bionic

Compilação alternativa reproduzível no host aarch64 com Clang 21/GNU ld e sysroot oficial NDK r27c/API21. Dois binários idênticos, ELF64 ARM64, páginas 16 KiB e onze JNI verificados estaticamente. Release 11/11, Java SDK35 aprovado. Script scripts/validar-arm64-bionic.sh; evidência docs/evidencias/validacao-bionic-arm64-1033.log. Toolchain NDK completo e execução Android/ART ainda pendentes; não é build de produção.

## Checkpoint — testes reais Moto G73

Android 14 ARM64: 11/11 baterias C, 9/9 ART/JNI, 100/100 repetições adicionais; 120 testes no aparelho, sem instalação ou alteração do produto. Evidência docs/evidencias/validacao-moto-g73-etapa3.log. Validação em ADB shell; contexto de aplicativo, View/IME, NDK oficial completo e casos Unicode/reflow restantes pendentes.

## Checkpoint — gráficos DEC e tabulações

Gráficos G0/G1, ACS, tabulações configuráveis e terminfo próprio. Release/JNI e UBSan 11/11, 40 repetições VT/ncurses e regressão Moto G73 11/11 C + 9/9 ART/JNI. Script scripts/validar-android-etapa3.sh executa testes isolados e limpeza, sem instalação. Evidência docs/evidencias/validacao-dec-tabulacao-1033.log. Contexto de aplicativo, IME, NDK completo e critérios finais Unicode/reflow pendentes.

## Checkpoint — indicadores regionais Unicode

Pares regionais em células largas, histórico, reflow e cópia via JNI. Release/JNI e UBSan 11/11, 60/60 repetições e onze baterias Java/JNI. Moto G73 11/11 C + 9/9 ART/JNI; sem instalação, fixtures removidas. Evidência docs/evidencias/validacao-indicadores-regionais-1033.log. Política de largura de indicador isolado e clusters limitados documentada; NDK completo e View/IME pendentes.

## Checkpoint — instrumentação View/IME

Moto G73: 7/7 instrumentações experimentais (4 iniciais + 3 reforçadas com linha exata e Canvas RGB), Gboard padrão visível, PTY no UID do aplicativo, InputConnection, composição, exclusão e rejeição de conexão antiga. Protótipo removido, produto 1033 e IME inalterados. Build experimental alternativo scripts/build-test-apk-arm64-host.sh. Evidência docs/evidencias/validacao-view-ime-moto-g73-1033.log. Toolchain completo NDK e critérios finais Unicode/reflow pendentes; sem homologação visual integral do produto.

## Checkpoint — resize vertical

Preserva linha ativa no fallback primário com largura constante e margens completas, transferindo linhas superiores deslocadas ao histórico físico limitado. Release/JNI e UBSan 11/11, 40 repetições adicionais, onze baterias Java/JNI e Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-resize-vertical-1033.log. Matriz atual docs/criterios-aceitacao-etapa3.md; toolchain completo NDK e revisão da cobertura Unicode/reflow pendentes.

## Checkpoint — NDK oficial r27c

Arquivo completo verificado, Clang/LLD originais 18.0.3 executados via QEMU temporário, build CMake Android ARM64/API21, ELF 16 KiB, onze JNI e 11/11 testes Bionic. Evidência docs/evidencias/validacao-ndk-oficial-r27c-1033.log. ART local abortou na inicialização, ADB desconectado; regressão JNI desta biblioteca no Moto G73 e cobertura final Unicode/reflow pendentes. Sem mudança no produto, instalação global ou Codespace.

## Checkpoint — regressão oficial no Moto G73

NDK r27c oficial: SHA256 conferido no aparelho, 11/11 testes nativos e 9/9 ART/JNI com CheckJNI, incluindo stress 20000 operações. Fixtures removidas; 1033 inalterada. Evidência docs/evidencias/validacao-ndk-oficial-moto-g73-1033.log. Marco NDK/ART aprovado, revisão final Unicode/reflow pendente.

## Checkpoint — instrumentação oficial Unicode e resize IME

3/3 instrumentações finais com NDK oficial, PTY no UID do protótipo, texto português, marca combinante, CJK e par regional na grade, Canvas RGB e linha ativa preservada durante resize real do Gboard. Limitação do editor mksh com indicadores regionais reproduzida; validar shell próprio na etapa 7. Protótipo removido, 1033 preservada. Evidência docs/evidencias/validacao-view-unicode-resize-ndk-oficial-1033.log. Cobertura Unicode/reflow e critérios de aceitação ainda pendentes.

## Checkpoint — keycaps Unicode

Promoção de largura e realocação sequencial segura, seleção por histórico sem lacuna artificial. Release/UBSan 11/11, 60 repetições, onze Java/JNI, novo build NDK oficial e Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-keycaps-ndk-oficial-1033.log. Produto 1033 preservado. VS16 geral, clusters longos e reflow endereçado pendentes.

## Checkpoint — seletores de apresentação Unicode

Tabela oficial Unicode 16 e promoção segura VS16, política estável VS15. Release/UBSan 11/11, 60/60 repetições, onze Java/JNI, NDK oficial e Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-seletores-unicode-ndk-oficial-1033.log. Clusters longos e reflow endereçado pendentes. Produto preservado.

## Encerramento técnico da etapa 3

Motor ANSI/VT, histórico, seleção, reflow, atributos, Unicode e aplicações interativas no escopo validado. Seletores e 1468/1468 RGI ZWJ Unicode16, JNI v5, resize endereçado simultâneo, Release/UBSan 11/11, 30/30 repetições, onze Java/JNI, SDK35, NDK oficial e Moto G73 11/11 C + 9/9 ART/JNI + 1/1 instrumentação final. Evidência docs/evidencias/validacao-final-etapa3-1033.log e matriz docs/criterios-aceitacao-etapa3.md. Limites explícitos de clusters/recorte/fontes/IME e trade-off de memória (52 bytes por célula, histórico 512 KiB). Produto 1033 preservado, protótipo removido. Próximo etapa 4, revisão JNI e recursos; produto integrado e homologação global ainda pendentes.

## Encerramento técnico da etapa 4

Ponte JNI v5 endurecida: identificadores opacos, oito slots, leases exclusivos, escrita com cópia limitada, OOM, validação de snapshots, onze exports necessários. Release/UBSan 11/11, cinco JniSmoke adicionais, 150 ciclos de abertura/resize/fechamento e descritores PTY restaurados, testes Java/JNI e SDK35; NDK oficial final e Moto G73 11/11 C + 10/10 ART/JNI. Evidência docs/evidencias/validacao-final-etapa4-1033.log. Sem alteração da versão 1033 ou do IME. Próxima etapa 5; testes de ciclo Android, serviços e produto integrado ainda pendentes.

## Encerramento técnico da etapa 5

Reserva/rollback do registro, fechamento seguro e descarte de snapshots, oito proprietários concorrentes, contagem de workers e foreground service independente. Release C 11/11, doze Java/JNI, cinco repetições de concorrência, duas instrumentações finais no Moto G73 (8/8 verificações de sessão e 8/8 de View/IME). Sem novo build nativo: biblioteca oficial da etapa 4 com hash conferido. Protótipo removido, 1033 preservada. Limites de sobrevivência Android e notificação funcional registrados em docs/evidencias/validacao-final-etapa5-1033.log; não confundir com homologação do produto. Próxima etapa 6, interface original Black Neon.


## Checkpoint — integração inicial Black Neon 1033

Etapa 6 em execução. BlackNeonScreen independente, 23 arquivos visuais/fonte/licença conferidos, tela principal/menu, painel, prompt e 14 teclas integrados ao motor. Moto G73: 5/5 BlackNeon, 8/8 View/IME, 8/8 sessões/serviço, três instrumentações finais aprovadas. Capturas em docs/evidencias/black-neon-1033/, inventário docs/evidencias/recursos-visuais-integracao-1033.json e evidência docs/evidencias/validacao-integracao-black-neon-1033.log. Protótipo removido, 1033/IME preservados. Revisão jurídica pendente. Próximo: fechar equivalência de gesto lateral, teclas avançadas e contratos/fluxos secundários; funções de ambiente, pacotes e configurações dependem de 7/8/10. Não declarar etapa 6 integralmente concluída ou equivalência pixel a pixel, nem iniciar 7 neste checkpoint.

## Checkpoint — gestos e teclas auxiliares Black Neon

Etapa 6 em curso. BlackNeon 8/8, View/IME 8/8 e sessões 8/8 no Moto G73. Gestos horizontais, popup cancelado, ALT bloqueado e repetição da seta comprovados. Evidência docs/evidencias/validacao-gestos-black-neon-1033.log. Próximo: contratos secundários, seletor de diretório independente e proteção de envio durante troca de sessão. Sem alteração da 1033.

## Checkpoint — seletor de diretórios independente

Etapa 6: seletor assíncrono com raiz privada fornecida, navegação e abertura de nova sessão diretamente no cwd escolhido, metadado inicial, rejeição de caminho fora da raiz, contratos secundários e fechamento da janela preservando sessões. BlackNeon 11/11, View/IME 8/8 e sessões 8/8 no Moto G73; protótipo removido e 1033/IME preservados. Evidência docs/evidencias/validacao-seletor-diretorios-1033.log. Acesso externo e permissões na etapa 7, catálogo e operações na 8, preferências e documentação na 10. Não declarar operação externa ou de pacotes homologada. Próximo: preservar interface visual de pacotes e fechar contratos da etapa 6.

## Checkpoint — interface visual do catálogo

Gerenciador de pacotes com estado indisponível explícito e controles desativados até catálogo verificado; sem operações fictícias ou fontes legadas. BlackNeon 11/11, View/IME 8/8, sessões 8/8 no Moto G73. Evidência docs/evidencias/validacao-catalogo-visual-1033.log. Seletor privado funcional no checkpoint anterior; armazenamento externo etapa 7, catálogo real etapa 8, preferências e documentação etapa 10. Próximo: revisar equivalência visual de configurações/ajuda e os contratos dessas integrações; etapa 6 ainda não integralmente homologada. Sem APK de produção, assinatura permanente ou alteração da instalação original.

## Encerramento técnico — etapa 6

Tela principal, menu, sessões, Gboard, gestos, seletor privado e superfícies secundárias integrados no escopo validado. 11/11 BlackNeon, 8/8 View/IME e 8/8 sessões no Moto G73. Protótipo removido, 1033 preservada. Evidência docs/evidencias/validacao-final-etapa6-1033.log e matriz docs/criterios-aceitacao-etapa6.md. Próximo trabalho etapa 7; catálogo real na 8 e preferências/ajuda definitivas na 10. Não é homologação integral ou entrega de atualização assinada.

## Runtime independente — etapa 7

Fonte runtime/dash-source.lock e patches runtime/patches/, licença docs/licencas/Dash-COPYING.txt. Build scripts/build-dash-android.sh NDK_DIR ARCHIVE. Build experimental ARM64-host requer ELITE_DASH_ARTIFACTS e ELITE_DASH_SHA256; fluxo SDK oficial requer ELITE_DASH_SOURCE. Dash ARM64, HOME/terminfo próprios e comandos básicos Android; 30 verificações Moto G73. Evidência docs/evidencias/validacao-runtime-dash-etapa7-1033.log. Etapa 7 ainda em execução: compatibilidade avançada, acesso compartilhado, recuperação e estratégia de ferramentas; plano docs/migracao-ambiente-1033.md. Produto 1033 preservado.

## Checkpoint — recuperação de terminfo e POSIX

Etapa 7 em execução. Teste PTY Bionic de globbing/job control/sinais, terminfo por gerações verificadas, Moto G73 31 PASS, 1033 preservada. Evidência docs/evidencias/validacao-recuperacao-runtime-etapa7.log. Não é homologação da edição de linha, perfil parcial ou armazenamento compartilhado.

## Checkpoint — edição avançada do shell

Dash com libedit/ncurses estáticos, fontes pinadas em runtime/line-edit-source.lock, licenças e patches versionados; 32 verificações Moto G73. Evidência docs/evidencias/validacao-edicao-shell-etapa7.log. Build das bibliotecas via scripts/build-line-edit-android.sh com Clang/LLD explícitos, integração Dash via ELITE_LINE_EDIT_ARTIFACTS, ELITE_LIBEDIT_SHA256 e ELITE_TINFO_SHA256. Próximo: perfil inicial interrompido, ferramentas adicionais, armazenamento compartilhado com consentimento. Etapa 7 aberta, sem alteração da 1033.

### Etapa 7 — perfil recuperado e ferramentas adicionais

O perfil inicial vazio ou truncado em prefixo estrito do modelo fica preservado byte a byte. A sessão usa uma cópia padrão verificada em geração separada. Uma personalização que diverge do modelo volta a ser usada. Um perfil vazio intencional pode ser representado por um comentário para eliminar a ambiguidade. Testes do APK isolado no Moto G73 e comparação dos metadados da 1033 em docs/evidencias/validacao-perfil-work-etapa7.log.

A estratégia para ferramentas nativas adicionais usa ARM64/Bionic PIE, auditoria de dependências e distribuição como código instalado pelo PackageManager. Dash foi validado por essa via. Scripts interpretados podem ser suportados explicitamente sob as permissões do processo. ELF baixados em diretórios graváveis não são candidatos a execução direta sob target Android moderno. Referência: https://developer.android.com/about/versions/10/behavior-changes-10#execute-permission . O catálogo da etapa 8 permanece fora deste checkpoint.

Pendência ativa: declarar armazenamento compartilhado em variante experimental, obter concessão manual na tela Android e validar concessão, recusa e revogação com arquivos artificiais. Etapa 7 segue aberta; 1033 e assinatura permanente preservadas.

Variante isolada de armazenamento preparada no Moto G73. Antes da concessão, o teste bloqueou a raiz compartilhada e resolveu o HOME privado. A tela de ajustes foi aberta para o pacote com.terminal.elite.engine.testapp. Aguardar concessão explícita pelo usuário, rodar EliteSharedStorageInstrumentation com -e grant yes, validar revogação manual e remover o pacote experimental. Evidência docs/evidencias/validacao-compartilhado-work-etapa7.log.

Etapa 7 encerrada no escopo autorizado. No Moto G73, teste isolado confirmou bloqueio inicial, escrita pelo Dash em pasta artificial após concessão manual e bloqueio após revogação manual. HOME privado acessível sem concessão. Pacote experimental removido. Metadados da 1033 idênticos antes/depois. A migração real, a homologação individual de novas ferramentas e a distribuição de produção permanecem nos marcos previstos. Etapa 8 aguarda autorização.

Etapa 8 autorizada e iniciada a partir de 3255241. Primeiro checkpoint: verificador JVM do índice ARM64 assinado (RSA/SHA-256), validação de revisão mínima e validade, identificação e licença por entrada e SHA-256 do artefato com limite de tamanho. Chave efêmera de teste, sem catálogo de produção ou alteração da 1033. Próximo: definir dependências e procedência no formato, persistir revisão monotônica, integrar fonte verificada e inventário, implementar e validar instalação, atualização e remoção em ambiente isolado. Evidência docs/evidencias/validacao-indice-etapa8.log.

### Etapa 8 — dependências, procedência e revisão do catálogo

O índice experimental passou para elite-index-v2. Cada linha TSV traz nome, versão, SHA-256 do APK, identificador de licença, URL HTTPS do fonte, SHA-256 do fonte e dependências opcionais no formato nome@versão-mínima separadas por vírgula. O verificador valida o grafo inteiro e calcula a ordem transitiva a partir do pacote escolhido. V1 não é aceito; não havia catálogo V1 distribuído. Metadados de fonte assinados não comprovam que o código já foi auditado ou republicado.

CatalogRevisionStore prepara a persistência Android em getNoBackupFilesDir, com AtomicFile, leitura de confirmação e resumo vinculado à revisão. A mesma revisão só aceita os mesmos bytes; serialização é no mesmo processo. Validado no Moto G73 em pacote isolado: aceitação idempotente, rejeição de revisão menor, rejeição de conteúdo diferente na mesma revisão e avanço para revisão maior. Cada verificação reabriu o armazenamento por uma nova instância. A interface permanece sem operações até existir catálogo de teste e integração. Próximo: configurar fonte de teste, inventário e operações nativas de instalação, atualização e remoção isoladas. Etapa 8 aberta. Ver docs/evidencias/validacao-dependencias-etapa8.log.

### Etapa 8 — ampliação do motor e compatibilidade Android

O planejamento inclui Android 10–16, preparação para versões futuras, múltiplas ABIs e fabricantes, operação sem root, capacidades de desenvolvimento, distribuição autenticada, diagnóstico e recuperação. A homologação exige matriz com emulação e aparelhos físicos. Este checkpoint atualiza os requisitos e preserva o trabalho anterior. A cobertura adicional está pendente. A otimização integral continua no último marco.

### Etapa 8 — Git no catálogo experimental

Build do Codespace: host ARM64 4bee1921d5f603111e4532f1e5de16e0db9a752ba866e8f2ef8f97f2522ba8eb, pacote Git de teste 3f9c07307e85a18ddd3c19f2e8cc17df5ccc79d015dcd9cb2b86c88dd395aa66. O pacote separado contém Git, helper HTTPS e licenças. O host de teste prepara PATH, GIT_EXEC_PATH, uma pasta de templates vazia e o bundle CA conferido. O Moto G73 instalou a versão 4 pelo catálogo e clonou via HTTPS na sessão Dash. O status avançou sem saída. O log encontrou o paginador less ausente. A sessão Git agora define PAGER=cat, preservando a possibilidade de configurar o paginador do Git. No reteste no Moto G73, git log -1 --oneline mostrou o commit 1a41b51 e a tag 2.3.2 na sessão Dash. O clone de teste sobreviveu à atualização do APK experimental. Os dois pacotes descartáveis foram removidos e o caminho do APK, a versão e a data de atualização da 1033 permaneceram iguais. Fluxo experimental do Git concluído para esse cenário. Próxima ferramenta prioritária: Node.js/npm. Catálogo de produção e homologação ampliada permanecem pendentes.

### Etapa 8 — Git ARM64 e clone HTTPS

Git 2.56.1, libcurl e OpenSSL compilados no Codespace. O Moto G73 executou git, clonou por HTTPS e confirmou estado limpo e log pelo shell ADB. Ambiente temporário removido. Receita em scripts/build-git-android.sh e resultado em docs/evidencias/git-arm64-etapa8.log. Próximo: empacotar executável, helper remoto, templates, licenças e estratégia de CA para instalar pelo catálogo e executar em sessão privada.

### Etapa 8 — comando tree no prompt de teste

O Codespace compilou a variante ARM64 com catálogo assinado, APK separado e resolução do executável para novas sessões privadas. O PATH de uma nova sessão inclui o alias tree apenas quando o APK instalado corresponde à entrada e ao certificado esperado. A ausência da ferramenta permite abrir a sessão normalmente. O APK de teste tem SHA-256 b32fbe21c1c24a859b26e55b00dbe6fe8ea74e018fff20694029cd84c11b43a4. No Moto G73, o inventário confirmou o gerenciador de teste como instalador. A captura do proprietário confirmou a saída tree v2.3.2 após digitar tree --version em uma sessão privada Dash. Ambos os pacotes temporários foram removidos, e caminho do APK, código de versão e data de atualização da 1033 foram comparados antes e depois. A etapa 8 segue aberta para ferramentas e catálogo de produção.

### Etapa 8 — compilação no GitHub Codespaces

Codespace terminal-elite-engine-jrgg9wp5pj7vfpj6q criado para main do repositório privado do motor, com 4 vCPUs, 16 GB de RAM e disco de 32 GB. Checkout conferido em 480b62b. SDK Android 35, Build Tools 35.0.0, NDK r27c e CMake instalados em /workspaces/elite-android-sdk. Compilação do motor e CTest no host x86_64 aprovaram 11/11. Ubuntu reservado à ponte para GitHub e ADB. A auditoria de APT/dpkg de 1 e 2 de dezembro não indicou instalações globais, mas encontrou arquivos temporários de compilação em /tmp. O primeiro APK experimental ARM64 também foi gerado no Codespace usando scripts/build-test-apk.sh, identidade com.terminal.elite.engine.testapp e chave efêmera de teste. SHA-256 39fbd4021d49c9aa4a91806196d98021a06d7ee3f6c12d088bee6493811a1b1c. Artefato em /workspaces/elite-builds/elite-test-apk.8jKCQM/terminal-elite-engine-test-arm64.apk. Esta compilação valida a ferramenta de build. O teste pós-instalação do comando tree na PTY segue na etapa 8.

### Etapa 8 — pacote separado para tree

O motor próprio continua como base. A receita scripts/build-tree-tool-test-apk.sh cria um pacote auxiliar descartável ARM64 com o executável real e sua licença. O resolvedor consulta o PackageManager e verifica identidade, versão e certificado antes de devolver o caminho executável. Build e assinatura efêmera conferidos no Ubuntu. Pacote ligado ao catálogo assinado da variante de teste. O host foi compilado, instalado e aberto no Moto G73. Instalação da versão 3 confirmada pelo inventário Android, e a interface confirmou a execução de tree v2.3.2 a partir do pacote separado. Os dois pacotes de teste foram removidos, com metadados da 1033 preservados. Próximo: expor o comando na sessão PTY e testá-lo após instalação pelo catálogo. Evidência docs/evidencias/tree-pacote-separado-etapa8.log.

### Etapa 8 — primeira ferramenta real ARM64

Selecionado tree 2.3.2 como primeira prova de portabilidade de um utilitário independente. Origem: https://github.com/Old-Man-Programmer/tree, revisão e hash fixados na receita scripts/build-tree-android.sh. Licença GPL-2.0-or-later conforme cabeçalhos upstream. Preservar licença, fonte correspondente e receita quando houver distribuição. Build Android API 29 com Bionic, PIE e segmentos alinhados a 16 KiB. Validação no Moto G73 via shell ADB, com listagem JSON de arquivos artificiais, seguida de limpeza. Ver docs/evidencias/tree-arm64-etapa8.log.

O APK isolado incorporou tree no diretório nativo e a licença nos assets. No Moto G73, a PTY privada executou a consulta de versão e a listagem JSON em HOME artificial. Regressão Black Neon aprovada. O pacote de teste foi desinstalado, e os metadados da 1033 permaneceram iguais. Próximo: validar instalação pelo catálogo e disponibilização da ferramenta para sessões, a partir de um pacote separado. A homologação em Android com páginas de 16 KiB permanece pendente.

### Etapa 8 — fluxo de desenvolvimento web

A referência funcional é o uso diário de programação do proprietário. O roteiro no planejamento exige Git, Node.js/npm, instalação de dependências, build, testes e acesso ao site local pelo navegador no Moto G73. Extensões nativas e persistência do projeto têm testes próprios. O roteiro foi registrado. A portabilidade das ferramentas e a execução do cenário permanecem pendentes.

### Etapa 8 — planejamento de compatibilidade Linux

A matriz de compatibilidade em docs/planejamento-integracao-1033.md organiza pacotes, CLI, runtimes, rede, integração Android e ambientes convidados sem depender do motor Termux. A análise inicial cobre famílias e restrições de portabilidade. O inventário individual e as provas de execução ainda são parte do trabalho. Próxima entrega técnica: selecionar o primeiro pacote real, vincular sua proveniência e preparar a prova de execução.

### Etapa 8 — identidades autorizadas do catálogo

ToolTrust vincula identificadores Android aos hashes de certificados fornecidos pela configuração do aplicativo, com proteção do pacote principal e do host de teste. CatalogRevisionStore verifica a política antes de persistir uma revisão. ToolInstall usa o certificado dessa política, e a variante descartável foi adaptada ao mesmo contrato. Compilação Java/API 35 e regressões JVM aprovadas. O ciclo Android registrado anteriormente antecede este ajuste. Fonte e certificados de produção ainda precisam ser provisionados. Evidência docs/evidencias/identidades-catalogo-etapa8.log.

### Etapa 8 — variante isolada do gerenciador

O build experimental ARM64 aceita um conjunto local de dois APKs e catálogos assinados. A variante oferece um caminho de teste no launcher e no menu lateral Black Neon, consulta exclusivamente com.terminal.elite.engine.fixture e usa o instalador e o desinstalador nativos do Android. As permissões de instalar e remover pacotes são declaradas somente quando a variante inclui os artefatos de teste. A instalação exige habilitar a fonte nas configurações do Android e confirmar as operações na tela do aparelho.

Instalação da versão 1 confirmada no Moto G73 pelo inventário Android, que identificou o aplicativo de teste como instalador. Atualização para a versão 2 confirmada pelo inventário Android, com horário original de instalação preservado. Remoção da ferramenta confirmada pelo inventário Android antes da limpeza do gerenciador temporário. Os dois pacotes descartáveis estão ausentes. O caminho do APK, a versão e a data de atualização da 1033 permaneceram iguais. O ciclo isolado foi validado. A integração de produção e a homologação da etapa 8 seguem pendentes. Ver docs/evidencias/gerenciador-isolado-etapa8.log.

### Etapa 8 — preparação do instalador Android

A camada ToolInstall recebe uma entrada verificada e a identidade da ferramenta definida pelo chamador. Confere inventário, nome, versão, certificado e SHA-256 do APK antes de entregar os bytes ao PackageInstaller. Exige confirmação do usuário no Android 12 ou posterior. Operações com dependências ainda ficam bloqueadas. Foram preparados dois APKs descartáveis, versões 1 e 2, de com.terminal.elite.engine.fixture com um certificado efêmero. O proprietário autorizou o pacote auxiliar no Moto G73 com limpeza dos pacotes e arquivos de teste após o ensaio.

Compilação e validação local registradas em docs/evidencias/preparacao-instalador-etapa8.log. Próximo: integrar lista de identidades confiáveis, confirmação e resultados à interface de teste, implementar remoção e validar o ciclo no Moto G73 antes de homologar a etapa 8.

### Etapa 8 — inventário e identidade APK no Android

InstalledTool consulta a versão e compara o certificado atual único de cada pacote Android com a identidade esperada. Distingue pacote indisponível (ausente ou não visível), assinatura divergente, versão atual, atualização disponível e versão instalada superior. A verificação de APK exige pacote, versão e certificado correspondentes. Ela complementa o hash do artefato fornecido pelo índice; a operação futura deve verificar e instalar o mesmo arquivo privado, sem reabertura a partir de origem gravável por terceiros. A aplicação ainda precisa configurar o vínculo entre entrada e identidade Android confiável e declarar a visibilidade somente dos pacotes admitidos. Nenhum instalador foi ativado.

Validação: compilação com android.jar API35 e regressão do índice no host, evidência docs/evidencias/validacao-inventario-etapa8.log. Moto G73 reconectado. Instrumentação isolada validou inventário de pacote atual, atualização disponível, pacote ausente e certificado divergente. APK real aceito com identidade exata; pacote, versão e certificado divergentes foram rejeitados separadamente. O mesmo ensaio revalidou o registro de revisão. Próximo: integrar catálogo, identidade autorizada de ferramentas, interface e operações do instalador Android. Etapa 8 aberta.

**Etapa 11:** [encerramento funcional e riscos residuais](docs/evidencias/debian-seguranca-encerramento-etapa11.log). O bootstrap oficial recebe três correções Debian autenticadas em novas gerações; não modifica automaticamente as existentes. A etapa 12 foi concluída funcionalmente.

**Etapa 12:** [encerramento funcional e limites de homologação](docs/evidencias/debian-notificacao-encerramento-etapa12.log). Etapa 13 aguarda autorização.

**Etapa 13:** [preparação persistente, recuperação e limites](docs/evidencias/debian-provisionamento-inicio-etapa13.log).

**Etapa 13:** [encerramento funcional e limites](docs/evidencias/debian-provisionamento-encerramento-etapa13.log). Etapa 14 aguarda autorização.

**Etapa 14:** [consulta, cache e manifesto do updater](docs/evidencias/debian-updater-inicio-etapa14.log). Instalação e atualização completa ainda pendentes.
