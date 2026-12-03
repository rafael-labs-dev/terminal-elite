# Terminal Elite — planejamento oficial consolidado

## Ambiente de desenvolvimento — transição ao GitHub

Destino oficial autorizado em 03/12/2026: https://github.com/rafael-labs-dev/terminal-elite. O desenvolvimento e builds devem migrar ao GitHub, com assinatura protegida e Ubuntu apenas como ponte após validação. Consultar [migração GitHub](migracao-github.md). Não excluir o laboratório antes dos gates. Etapa 14 aberta, etapa 15 última. O histórico abaixo conserva os marcos anteriores.

## Requisitos vigentes — arquitetura Debian 13.8 ARM64

**Etapa 10 encerrada no escopo funcional demonstrado:** [evidências](evidencias/debian-configuracoes-encerramento-etapa10.log). Catálogo de configurações e menu operacional, persistência após reinício e substituição experimental do APK, eventos IME/teclas, acessibilidade básica e regressões aprovados. Limites de homologação registrados; etapa 11 aguarda autorização.


**Encerramento funcional da etapa 9:** [evidências finais](evidencias/debian-ssh-sftp-encerramento-etapa9.log). Centrais cliente e comandos, confiança de host, favoritos, execução contextual, SSH/SFTP local e LAN externa Ubuntu -> Android aprovados; regressões 11/11. Bind restrito /proc/self/fd. Limites de credenciais, rede e segurança registrados; homologação integral nas etapas 11 e 15. Etapa 10 aguarda autorização. Checkpoints abaixo são históricos.

**Etapa 9 autorizada (02/12/2026):** [primeiro marco de SSH/SFTP](evidencias/debian-ssh-sftp-inicio-etapa9.log), host verificado, rejeição de divergência, autenticação por chave, transferência bidirecional e reconexão aprovadas no OpenSSH nativo. Central cliente, favoritos, credenciais e integração ainda pendentes. Não avançar à 10.

**Encerramento da etapa 8 (02/12/2026):** [evidência final](evidencias/debian-apt-encerramento-etapa8.log). Autenticação administrativa via sessão APT, falha controlada de conexão e recuperação, DPKG íntegro, retirada de 19 receitas antigas com backup, guard de ausência do backend legado e regressões aprovados no Moto G73. Encerrada a integração funcional no escopo demonstrado; sem homologação de produção. Os checkpoints seguintes nesta seção documentam o histórico e não indicam pendências vigentes de sudo/rede no escopo ensaiado. Etapa 9 somente após autorização; independência integral, migração, licenças, matriz Android e homologação final nos marcos já previstos.

**Retomada 02/12/2026:** design Black Neon 1034 aprovado pelo proprietário. Etapa 8 retomada em APT/DPKG, sem retorno às etapas anteriores. O fluxo de sessão do backend da central, sincronização de inventário e integridade DPKG já passaram em ensaio isolado. Não avançar até homologar critérios restantes, apresentar evidências e obter autorização expressa.

**Provas desta rodada:** [integração APT/DPKG](evidencias/debian-apt-integracao-etapa8.log): ciclo de sessões da central, sincronização com APT, bloqueio nativo, recuperação de pacote desembalado, atualização real, instalação/execução/persistência/remoção de Node/npm/Git/Python. A etapa continua aberta para os testes restantes descritos no CONTINUIDADE.md.

**Homologação complementar:** [central gráfica e interrupção real](evidencias/debian-apt-homologacao-complementar-etapa8.log) aprovadas nos ensaios descritos; sudo e falha/restabelecimento de rede não testados nesta rodada por bloqueio da ferramenta. Etapa 8 permanece aberta.

**Projetos e auditoria estática:** [evidências](evidencias/debian-apt-projetos-e-auditoria-etapa8.log) comprovam npm/Git/Python/Node HTTP e execução de projeto persistido na PTY. Gerenciador legado ausente do APK ativo. Permanecem provas manuais de sudo e rede e revisão da retirada definitiva de resíduos; etapa 8 aberta.


Autorização definitiva em 02/12/2026, conforme AGENTS.md §§2–4. Debian 13.8-slim ARM64/glibc como infraestrutura operacional obrigatória, PRoot como integração candidata já aprovada em ensaio inicial. Preservar a camada Android do Elite, design, identidade e assinatura. APT/DPKG originais e repositórios Debian autenticados, sem resolvedor ou inventário duplicado. A etapa 8 continua ativa; revalidar interfaces afetadas das etapas 1–7 e preservar evidências, sem reiniciar tudo. Etapas 9–15 continuam conforme dependências; otimização integral última. [Auditoria](auditoria-transicao-debian.md), [especificação](expansao-motor-etapa8.md) e CONTINUIDADE.md regem o trabalho atual. Nenhuma entrega de produção até migração, segurança, licenças e equivalência homologadas. Remover exclusivamente componentes legados após comprovar substituição funcional e recuperação.

## Antecipação autorizada de interfaces — 02/12/2026

O proprietário autorizou antecipar exclusivamente as implementações visual e funcional das etapas 12 e 13 antes de retomar a etapa 8 no checkpoint c3c2f9935c41c53f4105064dcd075ee9226e07f5. Não renumerar etapas nem dispensar dependências e homologação final. Implementações principais e ensaios reais de notificação, preparação, reabertura, erro/recuperação e regressão aprovados no Moto G73; critérios complementares registrados em [evidências](evidencias/debian-antecipacao-interfaces-12-13.log). A retomada original permanece APT no prompt com rede/DNS, central gráfica e testes das ferramentas. A etapa 15 continua obrigatoriamente última. Não confundir a antecipação autorizada com homologação definitiva das etapas 12 e 13.

## Antecipação autorizada do assistente de configuração inicial — 02/12/2026

O proprietário autorizou o assistente de criação de conta, privilégios, preferências de inicialização, SSH/SFTP, revisão e aplicação após o provisionamento Debian. Fluxo de conta, preferências, recuperação, SSH/SFTP integrado, autenticação, gestão de chaves públicas e início/encerramento aprovados no Moto G73. Preview limpo instalado para avaliação pessoal; casos complementares e homologação de produção permanecem nos marcos originais. [Evidências e limites](evidencias/debian-assistente-conta-etapa8.log). Não confundir provas do preview com homologação de produção. O proprietário abrirá e configurará pessoalmente a instalação limpa. Não renumerar etapas ou dispensar provas dos marcos originais.

## Revisão autorizada de UX, entrada e segurança de conta — 02/12/2026

Após avaliação pessoal do preview, o proprietário autorizou aprimorar diálogos, menu contextual, cópia/colagem, pinça e auditar o assistente Debian. Implementações principais e regressões reais aprovadas em pacote isolado, preservando a instalação pessoal. [Evidências, bloqueio e pendências](evidencias/debian-auditoria-ux-conta-etapa8.log). Não confundir validação de InputConnection com homologação da interface de todos os teclados; não sobrescrever clipboard ou atualizar a instalação pessoal sem autorização. Revogação e reaplicação de privilégios, clipboard Android e Copiar IP aprovados após reconexão. Colagem pelo painel Gboard aprovada manualmente pelo proprietário; reversão em falha síncrona e recuperação após interrupção real, nove diálogos em duas orientações e regressão final aprovados no Moto G73. Retomar checkpoint original da etapa 8; manter matriz de compatibilidade, demais estados visuais, interrupção elétrica e migração na homologação de produção. Não renumerar etapas.

## Invariantes permanentes

- Identificador de instalação com.terminal.elite, imutável. Preservar também o sharedUserId com.terminal.elite presente na versão 1033; qualquer futura migração de UID exige estudo específico e autorização, não uma simples alteração de manifest.
- Certificado permanente RSA 4096, alias terminal-elite, SHA-256 9f543792feed96f5b7d95c83372744caf96bf2de47cd60194e4902438fb9d86d. Segredos do GitHub Actions TERMINAL_ELITE_RELEASE_STORE_BASE64 e TERMINAL_ELITE_RELEASE_STORE_PASSWORD existem no repositório termux-otimizado; não expor, copiar para outro repositório, rotacionar ou substituir. A versão 1033 foi baixada novamente, hash e assinatura v2/v3 verificados. Para uma futura compilação distribuível do produto, verificar previamente o certificado da chave pelo mecanismo autorizado de assinatura, no runner com acesso aos segredos, e verificar novamente o APK final. Falhar de modo seguro se houver divergência. O repositório do motor não tem esses segredos. Não confundir verificação do APK histórico com prova da chave disponível para uma nova assinatura.
- Design Black Neon da versão 1033: nenhuma alteração não autorizada. Recursos visuais de referência inventariados por hash, incluindo fonte e licença. Preservar painel, cabeçalho, fundo, ícones, menu lateral, sessões, seletor, teclado e preferências. Não entregar interface experimental como produto.
- Preservar a camada nativa Android aprovada e independência operacional; incorporar somente o rootfs Debian oficial mínimo e a compatibilidade necessária, sem dependência do aplicativo Termux. Conforme AGENTS.md §2, reutilizar e adaptar componentes, receitas, patches e artefatos compatíveis, mantendo histórico, licenças, avisos, fontes correspondentes e atribuições exigíveis. Recursos derivados exigem avaliação de proveniência e licença antes de incorporação.
- Não apagar dados, substituir a instalação sem testes de migração, instalar o produto via ADB (exceção somente para protótipo isolado de teste autorizado, com remoção e preservação comprovada da 1033), publicar externamente ou assumir despesas. Preservar outros projetos. Cada checkpoint registra testes, limitações, hashes, pendências e próxima ação no README.md, CONTINUIDADE.md e evidências, com commit e conferência remota.

## Compatibilidade com o ecossistema Linux

Debian ARM64/glibc é a base; Android/Bionic somente na camada nativa de integração. O kernel e as permissões continuam Android. PRoot não garante systemd, cgroups, mounts, módulos de kernel, acesso irrestrito ou compatibilidade universal. APT/DPKG usam fontes trixie, trixie-updates e trixie-security autenticadas. Validar cada fluxo real, armazenamento autorizado, permissões e revogação, PTY, sessões, dependências, upgrade, recuperação, segurança, migração e desempenho. Prioridades: Node/npm, Git, Python, SSH/SFTP e desenvolvimento web (instalar sob demanda e verificar servidor local no navegador); versões binárias upstream Linux ARM64 podem ser estudadas se Debian estável não atender. Não misturar ABI/Bionic/glibc. Consultar a matriz e critérios em [expansão da etapa 8](expansao-motor-etapa8.md). Manter arquitetura e dependências do app Android independentes das atualizações do convidado.

## Sequência de execução (15 etapas)

1. Auditoria e consolidação da base 1033: inventário, proveniência, dependências e identidade; fixar referência visual, assinatura e plano de migração. Em execução: inventário estático reproduzível concluído; auditoria recursiva dos binários, licenças e matriz de equivalência ainda pendentes.
2. Motor nativo PTY: criação, entrada, saída e redimensionamento de processos. Implementado e validado no host; teste Android e controle completo dos descendentes pendentes.
3. Motor de emulação ANSI/VT e Unicode: concluir histórico, seleção, reflow, largura dupla, combinações, atributos e compatibilidade de aplicações interativas. Concluída tecnicamente no escopo implementado e validado em 01/12/2026; matriz docs/criterios-aceitacao-etapa3.md explicita limites de Unicode, reflow, fontes e testes de equivalência posteriores.
4. Comunicação JNI: integração segura de memória e recursos. Concluída tecnicamente em 01/12/2026; IDs opacos, controle de propriedade, falhas de memória, exports restritos, NDK oficial e regressão ART/JNI aprovados. Evidência docs/evidencias/validacao-final-etapa4-1033.log.
5. Gerenciamento de sessões: propriedade, ciclo de vida, nomes, seleção, encerramento e isolamento. Concluída tecnicamente em 01/12/2026; concorrência, descarte de snapshots, Activity/segundo plano e serviço em primeiro plano aprovados no escopo testado. Evidência docs/evidencias/validacao-final-etapa5-1033.log; sobrevivência sob morte do processo e Doze prolongado não garantida.
6. Integração do design original: implementar a interface do produto fiel à 1033, conectá-la ao motor próprio, sem mudanças visuais não autorizadas; preservar fluxos e permissões. Comparar visualmente no Moto G73; testar progressivamente e manter dados existentes. Não usar o APK experimental como interface final. Núcleo visual e contratos de navegação tecnicamente validados em 01/12/2026, conforme docs/criterios-aceitacao-etapa6.md; funcionalidades dependentes nas etapas 7/8/10 e homologação integral na 15, sem dispensa de equivalência.
7. Infraestrutura Debian mínima: substituir userland experimental Dash/Bionic por Debian 13.8-slim ARM64, PRoot, extração segura, ambiente persistente, permissões, caminhos, recuperação e migração. Etapa 7 anterior aprovada no escopo legado; revalidar interfaces modificadas durante a transição autorizada da etapa 8. Não apagar evidências.
8. Integração Debian e gerenciamento de pacotes (concluída funcionalmente no Moto G73, 02/12/2026): APT/DPKG como autoridade única; terminal/PTY e central gráfica, dependências, versões, autenticação, instalação, atualização, remoção, falhas, dados e recuperação. Homologar Node/npm, Git, Python e fluxos reais; validar e retirar exclusivamente a infraestrutura obsoleta após backup e substituição comprovada.
9. Centrais de conexões e comandos (concluída funcionalmente no Moto G73, 02/12/2026): SSH/SFTP, verificação de host, credenciais seguras, favoritos, execução contextual e confirmação de risco.
10. Configurações e central de ajuda (concluída funcionalmente no Moto G73, 02/12/2026): preferências, armazenamento, acessibilidade, persistência e ajuda correspondente ao funcionamento real.
11. Segurança e independência integral (concluída funcionalmente em 02/12/2026; gates de distribuição e homologação mantidos): concluir eliminação de vínculos operacionais, auditar componentes, licenças, permissões, armazenamento e migração; preservar avisos legais. Segurança e testes também são transversais desde o início.
12. Modernização da notificação permanente (concluída funcionalmente em 02/12/2026; evidências/debian-notificacao-encerramento-etapa12.log; homologação final na etapa 15): referência visual 1, identidade Black Neon, ícone oficial, sessões e estado reais, ações em português, serviço e energia seguros. Depende das etapas 5, 6, 7, 10 e 11. Critérios em docs/referencias-visuais/etapas-12-13.md.
13. Modernização da instalação inicial das dependências essenciais (concluída funcionalmente em 02/12/2026; evidencias/debian-provisionamento-encerramento-etapa13.log; gates de homologação na 15): referência visual 2, interface própria, progresso mensurável ou indeterminado, eventos reais, recuperação e migração segura. Depende das etapas 6, 7, 8, 10 e 11. Critérios em docs/referencias-visuais/etapas-12-13.md. Proibida instalação automática de ferramentas opcionais; validar base mínima offline e guardas de APK/bootstrap.
14. Terminal Elite Update Manager e central Atualizações e novidades (em execução desde 02/12/2026): GitHub Releases, verificação automática e manual, notificações, download, instalação segura, histórico/cache, migração e preservação de dados. Depende das etapas 5–13; especificação obrigatória em docs/update-manager.md. Publicação pública exige autorização específica.
15. Otimização global e homologação definitiva (obrigatoriamente última): iniciar somente quando as etapas 1–14 estiverem funcionalmente implementadas, testadas e validadas, incluindo segurança e regressões das etapas 12–14. Medir RAM, CPU, bateria, armazenamento, inicialização e eficiência operacional; regressão completa, assinatura permanente, atualização compatível e teste manual no Moto G73. Entregar somente após validação.

A reorganização vigente de 01/12/2026 conserva as etapas 1–13, insere o Update Manager na etapa 14 e desloca a otimização final para a etapa 15. A revisão de segurança é transversal e repetida após 12, 13 e 14. A ordem é de dependências e entregas, não de porcentagem linear. Marcos anteriormente aprovados no host não precisam ser reimplementados. A validação em Android deve ocorrer progressivamente, inclusive nas etapas 3–7; nenhuma alegação de homologação baseada só em compilação.

## Evidências e riscos atuais

- Produto base: repositório rafael-labs-dev/termux-otimizado, branch terminal-elite-visual, commit de build 1973e8f8bbbe720efab1c06930708dd1a7b01301, tag terminal-elite-test-1033. HEAD remoto 096f14614cb9c21e3e516696d97b431cd3b84029 inclui dois commits posteriores de assinatura e documentação, sem mudança de código do APK. Checkout visual local permanece no commit de build, com __pycache__ não rastreado preservado.
- APK assinado 1033: SHA-256 1acad741e538f30e84ac3882e7c9278c9222dcc9495dc399dae3de3f2eace619; certificado permanente acima; workflow de assinatura aprovado: https://github.com/rafael-labs-dev/termux-otimizado/actions/runs/46610994352. Manifesto binário do APK assinado e não assinado tem SHA-256 idêntico 9befa8631c5056a026945d7c13bb4c326aa5ab062a3190579133294d74194c48. Identidade, sharedUserId, versão 1033, minSdk 24, targetSdk 28 confirmados. Uma mudança de targetSdk exige testes específicos de execução de binários, permissões, serviços e armazenamento.
- Bibliotecas herdadas no APK: libtermux.so, libtermux-bootstrap.so, liblocal-socket.so; assets de pacotes incluem termux-tools e repo.zip. Não renomear bibliotecas para simular independência.
- Inventário estático: 423 arquivos rastreados no baseline; 249 arquivos de texto com referência lexical, 221 com namespace com.termux, 4 com caminhos privados antigos e 14 com URLs associadas; categorias sobrepostas. 77 recursos de referência (75 res e dois arquivos de fonte/licença) e nove binários inventariados por hash. O git grep anterior encontrou 250 arquivos, incluindo ocorrência binária; o script exclui binários da contagem textual. Arquivos binários não foram extraídos nem auditados recursivamente nesta execução. Ver docs/evidencias/inventario-integracao-1033.json.
- Licenças declaradas no legado: GPLv3-only, exceções Apache 2.0, MIT e GPLv2 com Classpath exception. Não há conclusão jurídica de independência ou liberação para distribuição fechada.
- A falha de acesso ao caminho de outro aplicativo reportada pelo usuário deve ser reproduzida e diagnosticada em Android; a presença de referências no código não identifica sozinha a causa de execução.
- Próximo trabalho exato: completar inventário recursivo do APK/bootstrap/catálogo e dependências, verificar proveniência/licenças dos recursos e definir matriz de equivalência dos fluxos 1033; depois preparar integração do motor sob a identidade imutável e mecanismo de assinatura existente, sem usar o protótipo como produto. A execução real ART e atualização sobre 1033 permanecem pendentes. Não iniciar distribuição de atualização sem a guarda de identidade, certificado, migração e funcionalidades.

## Checkpoint — inspeção binária do produto 1033

Script scripts/auditar-apk-1033.py e relatório docs/evidencias/inventario-binario-1033.json. Inspeção por leitura, sem executar scripts ou binários e sem extrair em caminhos do usuário. O hash do APK não assinado confere com o workflow original. O APK assinado baixado do GitHub foi verificado novamente no servidor: assinatura v2/v3, certificado permanente e SHA-256 da release aprovados. Os manifestos de conteúdo (nome, tamanho e SHA-256 de cada entrada ZIP, ordenados, excluindo apenas metadados de assinatura) coincidem nos dois APKs: 764 arquivos, digest e297701e7f6173d9103abefa9725e3608d8a1aeab5f19177d2cd15faf1db9f65.

Foram inspecionados 759 arquivos diretamente no APK, 18.424 arquivos do ZIP embutido no ELF de bootstrap (19.418 entradas ao incluir diretórios), seis arquivos não-DEB do catálogo e os fluxos de controle/dados de seis arquivos DEB. O banco dpkg do bootstrap contém 148 registros. Achados lexicais: 17 arquivos no APK direto, 410 no bootstrap (18 com caminho privado legado, 99 com URL associada, categorias sobrepostas), um no catálogo e achados individuais nos seis DEB. O pacote termux-tools aparece tanto no asset de migração quanto no catálogo. Não são contagens de dependências executadas nem prova de que todos os achados sejam falhas. Arquivos comprimidos adicionais dentro do bootstrap não foram decodificados recursivamente. Não houve execução Android, modificação da 1033, nova assinatura ou instalação.

## Matriz inicial de equivalência funcional

O produto integrado deverá conservar estes fluxos e seus comportamentos visuais. A matriz é um critério de aceitação, não um registro de aprovação em dispositivo.

| Fluxo existente | Substituição/contrato independente | Validação requerida |
|---|---|---|
| Inicialização e prompt | Resolver diretórios por Context, ambiente próprio, shell validado; não acessar dados privados de outro aplicativo | Sessão real, pwd, HOME, PATH e prompt compacto |
| Cabeçalho, painel e papel de parede | Mesma identidade visual, recursos com proveniência e hashes registrados, dados reais do motor | Comparação visual com 1033 no Moto G73 |
| Sessões e menu lateral | SessionRegistry e controlador próprio; preservar ordem, nomes, seleção e confirmação de encerramento | Alternância, isolamento, rotação, retomada, encerramento |
| Teclado e teclas auxiliares | TerminalView e TerminalInput, completar funções e IME | Entrada física/virtual, modificadores, edição e teclado |
| Histórico, seleção e renderização | Emulação própria, histórico e Unicode completos | Aplicações interativas, caracteres, seleção e rolagem |
| Arquivos e armazenamento | Seletor com permissões Android e caminho real, sem injeção de comandos | Permissão negada/concedida, pasta válida, pwd, preservação de dados |
| Gerenciador de pacotes | Fonte e catálogo independentes, operações seguras e fechamento de dependências | Instalar, atualizar e remover em ambiente isolado e depois Android |
| Configurações, ajuda e sobre | Preferências preservadas e documentação coerente com recursos reais | Migração, persistência, navegação e regressão visual |
| Processo em segundo plano | Propriedade de sessões independente da Activity e serviço apropriado ao Android | Retomada, encerramento e limites de recursos |
| Instalação e atualização | Mesmo pacote e UID compartilhado atual, assinatura permanente, versionCode superior a 1033 | Verificação estática, atualização manual controlada, migração e recuperação |

Próximo trabalho: fechar a proveniência e licenças por recurso/dependência do produto, classificar achados operacionais e preparar a guarda de identidade/certificado para builds de produção. Após isso avançar a integração; não remover o ambiente existente antes de demonstrar substituição equivalente. O inventário binário não equivale a uma auditoria jurídica integral.

## Checkpoint — classificação de proveniência e guarda do produto

O relatório docs/evidencias/proveniencia-base-1033.json associa os 148 registros do bootstrap por nome, versão e arquitetura aos 207 registros históricos de receitas, com declaração de licença, hashes e expressões de fonte quando registradas. Nenhum registro sem correspondência histórica. A política é preliminar: 132 candidatos à reconstrução de upstream, oito componentes a avaliar para portabilidade Android e oito a substituir/reimplementar. Não reutilizar receitas ou binários específicos do Termux como infraestrutura do produto independente. O cruzamento não certifica bytes instalados, segurança, licença definitiva ou compatibilidade. Os 65 metadados de dependências Android são históricos. Os 77 recursos de referência foram comparados ao caminho na revisão de origem: 39 ausentes, 30 idênticos, oito alterados; isso não prova autoria ou titularidade. Toda incorporação requer comprovação de proveniência e licença.

Implementada scripts/verificar-identidade-produto.py: valida applicationId e sharedUserId exatos, rejeita sharedUserMaxSdkVersion sem migração autorizada, requer ARM64 e versionCode superior a 1033 para nova release. Modo signed exige certificado permanente, um signatário e esquemas v2/v3. Modo keystore exige alias terminal-elite como PrivateKeyEntry e compara SHA-256 do certificado público, sem imprimir chave, senha ou stderr. Modo baseline restrito à auditoria 1033. Dez testes unitários aprovados; APK 1033 aceito somente como baseline, APK experimental e certificado PKCS12 temporário divergente rejeitados. A chave permanente não foi acessada, copiada nem alterada. A guarda deverá ser integrada ao workflow autorizado no repositório que contém os segredos, antes da compilação de produto e após a assinatura. Não confundir teste negativo com validação da disponibilidade atual da chave de produção.

Relato Android e requisitos de catálogo: docs/evidencias/relato-android-1033.md. Os erros de node e pkg e a origem APT incompatível foram registrados sem diagnóstico inventado. A validação final direta do terminal será planejada com o proprietário, sem dispensar testes intermediários. Nenhuma instalação no aparelho nesta intervenção.

Próximo: integrar a guarda ao fluxo autorizado de assinatura/compilação sem copiar segredos, verificar certificado permanente no runner, consolidar classificação dos achados e fronteira de integração da interface. As licenças dos componentes a incorporar devem ser verificadas durante cada implementação; nenhuma distribuição final sem conformidade. Não declarar etapa 1 integralmente concluída sem verificar a guarda real e suas pendências.

## Checkpoint — preflight oficial e classificação operacional

Preflight adicionado ao repositório de assinatura, execução inicial 46683514120 com sucesso e certificado permanente confirmado. Revisão 5f573ea reforça as restrições e declaração de segredos; conferir execução 46683822940. Guardas não substituem a verificação do futuro APK final nem homologação Android. Diagnóstico dos caminhos executáveis e fronteira motor/JNI/controlador/interface em docs/evidencias/classificacao-vinculos-operacionais-1033.md. Próximo: confirmar revisão do workflow, fechar critérios da auditoria e retomar validação PTY; licenças específicas e migração devem ser verificadas antes de incorporar cada componente.

Confirmação posterior: run 46683822940 aprovado. Regressão PTY e integrações no host aprovadas em novo build Release (4/4 CTest e Input/JNI/Controller/Registry). A auditoria de licenças por componente e a validação no Android seguem pendentes; não considerar a etapa 1 integralmente homologada nem a etapa 2 validada em dispositivo.

## Checkpoint — controle do grupo original PTY

Encerramento por grupo original implementado e validado no host, preservando isolamento entre sessões e status de saída. 5/5 Release e 5/5 Debug/UBSan, teste de grupos 50/50, Java/JNI e ARM64 aprovados. Próximo: emulação avançada e avaliação de job control em grupos distintos, além da revisão de proveniência e validação Android. Não considerar encerramento universal de descendentes ou homologação da etapa 2 em dispositivo. Nenhuma alteração na versão 1033, design ou chave.

## Checkpoint — emulação VT avançada inicial

Etapa 3 em andamento. Novos modos de margem, origem, edição, rolagem, cursor e autowrap com testes fragmentados. Release/UBSan 6/6, VT 50/50, Java/JNI e ARM64 aprovados; sem alteração da interface 1033. Próximo: histórico limitado, Unicode (largura e combinações), seleção/reflow, cores, respostas e teclas, além de validação Android. Não declarar etapa 3 finalizada. Pendências de auditoria jurídica e controle de grupos distintos continuam registradas.

## Checkpoint — ampliação autorizada para 14 etapas

Base anterior 4a472de99190f8dca5b0effaf20ce72ae94b954b. O proprietário autorizou duas intervenções exclusivamente visuais/funcionais nos componentes de notificação permanente e instalação inicial, conforme as duas imagens oficiais recebidas. Etapas 12 e 13 inseridas, otimização deslocada para 14 e mantida obrigatoriamente por último. Contratos, dependências, testes e identificação verificável das imagens em docs/referencias-visuais/etapas-12-13.md. Preservar o restante do Black Neon e a identidade permanente. Nenhum trabalho anterior reiniciado, nenhuma implementação visual antecipada. Retomar exatamente a etapa 3: histórico de rolagem limitado, Unicode, seleção, reflow, cores, respostas e teclas. A auditoria jurídica e a validação Android continuam pendentes.

## Checkpoint — núcleo do histórico de rolagem

Etapa 3 retomada após registrar as 14 etapas. Implementado histórico primário limitado, API C, isolamento da tela alternativa e preservação de linhas recentes no redimensionamento. Testes de host Release/UBSan/JNI 7/7 cada, histórico 50/50 e baterias Java/JNI aprovadas. Não considerar histórico disponível na interface antes da integração JNI/controlador e testes Android. Próximo: integração de histórico e emulação Unicode avançada, seleção/reflow, cores, respostas e teclas. Sem mudança visual ou otimização global antecipada.

## Checkpoint — integração do histórico

Etapa 3 continua: JNI, SessionController e navegação na TerminalView experimental implementados, com capturas sob demanda e final, invalidando em limpeza/alternância/resize. Release/JNI e UBSan 7/7, integração 30/30, Java SDK 35 aprovado; ainda sem compilação Android NDK desta revisão ou teste de gestos no Moto G73. Próximo: largura Unicode, caracteres combinados, seleção/cópia, reflow, cores e teclas de função. Não antecipar as etapas 12–14 nem declarar homologação da etapa 3. Evidências em docs/evidencias/validacao-integracao-historico-1033.log.

## Checkpoint — Unicode inicial avançado

Etapa 3 continua em execução: largura de células baseada em UCD 16.0, marcas combinadas limitadas, tratamento de pares, JNI v2 e renderização experimental. Testes Release/JNI e UBSan 8/8, Unicode 50/50, HistoryBridge 20/20 adicionais e Java SDK 35 aprovados. Tabela e licença versionadas; incluir aviso na distribuição. Seleção/cópia, reflow, cores, respostas, teclas, Unicode complexo e validação NDK/Android real pendentes. Otimização global continua reservada à etapa 14. Ver docs/evidencias/validacao-unicode-1033.log.

## Checkpoint — seleção/cópia inicial

Etapa 3 em andamento. Modelo de seleção testado com Unicode, histórico real e direção reversa; gesto e ações de clipboard implementados na View experimental e compilados contra SDK 35. CTest 8/8, seis baterias Java/JNI e SelectionSmoke 20/20 adicionais. Sem homologação Android de gestos/clipboard. Próximo: reflow, linhas lógicas, cores, respostas e teclas; Unicode complexo e demais pendências permanecem. Evidência docs/evidencias/validacao-selecao-1033.log.

## Checkpoint — reflow inicial

Etapa 3 continua: reflow conservador de fluxo sequencial, metadados de linha no JNI v3, integração seleção/histórico; preserva recorte em layouts complexos e não promete reflow universal. CTest Release/JNI e UBSan 9/9, 50/50 reflow, seis baterias Java/JNI, seleção 20/20 adicionais e Java SDK 35 aprovados. Próximo: ampliar reflow em layouts editados, cores/atributos, respostas, teclas e testes interativos reais. Sem NDK Android ou homologação no dispositivo nesta revisão. Evidência docs/evidencias/validacao-reflow-1033.log. Roteiro 14 etapas mantido.

## Checkpoint — cores e atributos SGR

Etapa 3 continua: cores indexadas e RGB, atributos iniciais, JNI v4, renderização e seleção experimental. Release/JNI e UBSan 10/10, SGR 50/50, seis baterias Java/JNI e Java SDK 35 aprovados. Próximo: respostas do terminal, modos de teclado/teclas de função, aplicações interativas, ampliação de reflow e Unicode. NDK Android e testes reais pendentes. Evidência docs/evidencias/validacao-cores-sgr-1033.log. Otimização global permanece na etapa 14.

## Checkpoint — consultas ANSI/VT

Etapa 3 continua: respostas iniciais do terminal via PTY com fila limitada e isolamento. Release/JNI e UBSan 11/11, consultas 50/50, sete baterias Java/JNI, QueryBridgeSmoke 20/20 adicionais, Java SDK 35. Base visual e tag 1033 inalteradas. Próximo: modos de teclado/teclas de função, terminfo e aplicações interativas; demais pendências técnicas e NDK/Android real mantidas. Evidência docs/evidencias/validacao-consultas-terminal-1033.log. Otimização global exclusivamente na etapa 14.

## Reforço obrigatório de independência e equivalência — 01/12/2026

Autorização expressa do proprietário: auditoria transversal da estrutura completa e substituição efetiva de toda tecnologia específica do Termux. Preservar a base 1033 como referência imutável, sem reiniciar trabalhos e sem modificar a ordem das etapas 1–13. Nenhuma alteração visual fora dos componentes autorizados nas etapas 12, 13 e 14. Preservar aparência, finalidade, fluxos e funcionalidades, incluindo cabeçalho, Black Neon, menu, ícones, botões, teclado auxiliar, atalhos, configurações, sessões, arquivos/armazenamento, centrais e instalação/atualização. Não retirar uma funcionalidade para eliminar uma dependência: demonstrar equivalente independente antes de desativar o componente antigo.

Critérios obrigatórios, além dos inventários existentes:
- Inventariar fonte, recursos, build, dependências diretas/transitivas, SBOM, DEX, ELF e dependências dinâmicas, APK/manifesto, assets/arquivos comprimidos recursivamente, bootstrap, pacotes e scripts de instalação, serviços, permissões, variáveis, caminhos, repositórios, certificados e assinaturas. Registrar escopo, versões, origem, hashes, achados, exclusões e limitações.
- Classificar cada achado operacional, estrutural ou técnico por componente e fluxo; registrar substituto próprio ou upstream independente, evidência da remoção real, licença e testes de equivalência. Renomeação isolada não é substituição. Dependências gerais de terceiros, quando necessárias, exigem proveniência e licença; não confundir código independente de upstream com infraestrutura específica do Termux.
- Manter com.terminal.elite, sharedUserId vigente, assinatura permanente e compatibilidade com atualização. Não apagar dados ou chaves. Verificar assinatura antes da compilação distribuível e depois da assinatura; certificados de teste nunca podem entrar no produto.
- Repetir auditoria na integração, na etapa 11 e após as etapas 12 e 13; exigir ausência de vínculos técnicos/operacionais indevidos no artefato final e na execução. Testar ambiente limpo e migração preservando dados, caminhos, serviços, pacotes, rede, armazenamento e todos os fluxos da matriz. Comparar interface e comportamento com a 1033 em Android real. Documentar achados resolvidos, pendentes, licenças/atribuições exigíveis e evidências negativas com cobertura explícita. Referências históricas, avisos legais e evidências de auditoria não devem ser apagados para simular independência.
- Uma busca lexical sem resultados ou teste do protótipo não comprova independência integral. Nenhuma declaração de conclusão sem inspeção do artefato de produção, proveniência, testes funcionais, regressões e validação de segurança. A otimização global continua exclusivamente na etapa 15.

O ponto técnico permanece na etapa 3: teclas de função e DECCKM implementados e validados após 1fb4aeb; próximo trabalho terminfo e aplicações interativas. Não adicionar botões F1–F12 ao teclado auxiliar existente. A integração do produto 1033 continua prevista para a etapa 6.

## Reorganização vigente — 15 etapas

Autorização de 01/12/2026: inserir etapa 14 Update Manager e central de novidades, mantendo etapas 1–13 e deslocando otimização/homologação para 15. A especificação docs/update-manager.md é obrigatória. Registros históricos de 14 etapas permanecem como evidências, mas não prevalecem sobre a sequência vigente. Nenhuma implementação de atualização ou publicação foi iniciada; retomar a etapa 3 e manter a base visual 1033. Os repositórios privados exigem autenticação; distribuição pública separada é proposta condicionada à autorização e licenças.

## Checkpoint de teclado

F1–F12 e DECCKM inicial, CTest Release/JNI e UBSan 11/11, oito baterias Java/JNI, 20/20 repetições adicionais e Java SDK 35. Evidência docs/evidencias/validacao-teclado-independencia-1033.log. Próximo terminfo e aplicações interativas; pendências NDK, Android real, auditoria jurídica e integração preservadas.

## Destino oficial de código aberto

Decisão posterior do proprietário em 01/12/2026: manter o desenvolvimento privado até concluir todas as 15 etapas e tornar o projeto código aberto com nome oficial Terminal Elite. Nome de repositório preferencial terminal-elite, sujeito à disponibilidade e à escolha definitiva da estrutura. Avaliar a renomeação de termux-otimizado ou consolidação oficial sem comprometer assinatura, histórico, releases e workflows. Preparar auditoria de licenças, segredos, histórico e artefatos na etapa 11 e validar na etapa 15; a publicação é marco posterior à homologação, não nova etapa de desenvolvimento. Endpoint oficial do Update Manager deve usar o destino final. Nenhuma alteração de nome/visibilidade nesta retomada. Ver docs/update-manager.md.

## Checkpoint — capacidades terminfo e ncurses

Etapa 3 continua: descrição terminal-elite independente, tic/infocmp/tput e fixture ncurses real validados, 20/20 repetições adicionais e CTest Release/JNI 11/11. Próximo: aplicações interativas adicionais, modos restantes, reflow/Unicode e NDK/Android. A integração do terminfo no ambiente próprio ainda não foi realizada. Evidência docs/evidencias/validacao-terminfo-1033.log. Sem alteração de design ou publicação. Etapa 15 permanece última.

## Checkpoint — aplicativos interativos reais

Etapa 3: Bash/Readline, Less e Neovim testados com terminfo próprio, PTY/JNI e fixtures isoladas. Teste inicial aprovado, 20/20 repetições por aplicação e CTest Release/JNI 11/11. Próximo: modos adicionais de teclado e colagem, Unicode/reflow e NDK/Android. Evidência docs/evidencias/validacao-aplicacoes-interativas-1033.log. Nenhuma mudança visual, publicação ou renomeação. Etapa 15 permanece última.

## Destino oficial confirmado

Decisão posterior do proprietário em 01/12/2026: repositório público rafael-labs-dev/terminal-elite criado exclusivamente para a publicação final, verificado vazio. Não renomear nem excluir termux-otimizado ou terminal-elite-engine durante o desenvolvimento. Não adicionar arquivos, commits, releases, APKs ou código ao destino público antes da conclusão e homologação das 15 etapas, auditoria de licenças e revisão das informações a publicar. A assinatura permanente não deve ser exposta nem transferida ao destino público. O endpoint do Update Manager será o GitHub Releases do novo repositório oficial. Este registro substitui as propostas anteriores de renomeação ou criação futura. Ver docs/update-manager.md.

## Checkpoint — teclado numérico e colagem

Etapa 3: keypad de aplicação e colagem delimitada DEC 2004 implementados e validados no host, com rejeição de controles e revalidação do modo antes da primeira escrita. Release/JNI e UBSan 11/11, onze baterias Java/JNI, 20/20 repetições adicionais com Bash real, Java SDK 35. Evidência docs/evidencias/validacao-colagem-teclado-1033.log. Próximo: Unicode/reflow, modos restantes e NDK/Android. Sem alteração de design da 1033, APK ou publicação. Etapa 15 permanece última.

## Checkpoint — robustez Unicode e reflow

Etapa 3: tratamento UTF-8 inválido e EOF, recuperação de reflow em tela primária limpa na origem sem histórico e preservação da célula de combinação no resize. Release/JNI e UBSan 11/11, 30/30 repetições de três baterias nativas e onze baterias Java/JNI. Requisito obrigatório para etapas 3 e 6: usar IME padrão do Android, sem teclado virtual personalizado, preservar a barra auxiliar da 1033. Evidência docs/evidencias/validacao-unicode-reflow-1033.log. Próximo: clusters Unicode, reflow adicional e validação NDK/Android. Etapa 15 permanece última.

## Checkpoint — combinações Unicode de emoji

Etapa 3: dados Emoji 16.0 verificados e gerador reproduzível; suporte limitado a modificadores e ZWJ em pictogramas largos sem alterar ABI da célula. Release/JNI e UBSan 11/11, Unicode/reflow/seleção 30/30 cada, onze baterias Java/JNI. Evidência docs/evidencias/validacao-emoji-unicode16-1033.log. Sem nova compilação NDK ou homologação Android real; Codespace desligado. Próximo: NDK ARM64, casos restantes de Unicode/reflow e Android. Preservar IME padrão e design 1033; publicação somente após homologação da etapa 15.

## Checkpoint — validação alternativa ARM64/Bionic

Etapa 3: ligação ARM64/API21 contra sysroot NDK r27c com compilador/linker Linux do servidor, duas compilações idênticas, alinhamento 16 KiB, onze JNI, dependências Bionic e proteções ELF. Release 11/11 e Java SDK35. Evidência docs/evidencias/validacao-bionic-arm64-1033.log. Manter teste do toolchain oficial completo e ART como pendências, sem ativar máquinas com risco de cobrança não autorizada. Preservar IME padrão, design e assinatura; etapa 15 continua última.

## Checkpoint — validação Android 14 no Moto G73

Etapa 3: 11/11 C, 9/9 ART/JNI com CheckJNI, 55/55 e 45/45 repetições adicionais. Execução real via ADB shell, 120 baterias no aparelho. Evidência docs/evidencias/validacao-moto-g73-etapa3.log. Não equivale a execução no UID de aplicativo, homologação View/IME, toolchain oficial ou páginas de 16 KiB reais. Sem instalar APK, preservar 1033, teclado padrão, design, assinatura e repositório público vazio. Pendências de compatibilidade restantes registradas; otimização final etapa 15.

## Checkpoint — gráficos DEC e tabulações

Etapa 3: G0/G1, ACS, HTS/TBC/CHT/CBT, terminfo próprio e bordas ncurses. Release/JNI e UBSan 11/11, 40 repetições VT/ncurses, onze baterias Java/JNI, Moto G73 11/11 C e 9/9 ART/JNI. Script de validação ADB isolada e evidência docs/evidencias/validacao-dec-tabulacao-1033.log. Persistem critérios finais Unicode/reflow, homologação View/IME e NDK oficial completo; autorização específica exigida para instalação experimental por ADB. Preservar teclado padrão, design, assinatura e 1033. Etapa 15 permanece última.

## Checkpoint — indicadores regionais Unicode

Etapa 3: pares regionais, largura estável, preservação em histórico/reflow/seleção. Release/JNI e UBSan 11/11, 60 repetições adicionais, onze baterias Java/JNI e Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-indicadores-regionais-1033.log. Pendências de critérios Unicode/reflow, NDK oficial e View/IME no contexto de aplicativo permanecem; autorização específica para instalação experimental, sem substituir 1033. Otimização global apenas etapa 15.

## Checkpoint — instrumentação experimental em Android real

Etapa 3: instalação isolada expressamente autorizada, 7/7 instrumentações Moto G73 (4 iniciais + 3 reforçadas), PTY no UID do aplicativo, Gboard visível, conexão Android, composição/exclusão, Canvas RGB e descarte de conexão antiga. Protótipo removido, 1033 e IME preservados. Evidência docs/evidencias/validacao-view-ime-moto-g73-1033.log. APK alternativo com sysroot oficial e compilador host, recursos API34 e Java SDK35. Não homologar integralmente design final, Unicode universal, NDK completo ou páginas reais 16 KiB. Próximo: critérios finais Unicode/reflow e NDK/LLD completo. Otimização global somente etapa 15. Repositório público permanece vazio.

## Checkpoint — resize vertical e matriz de aceitação

Etapa 3: fallback de altura preserva linha ativa em tela primária com largura constante e margens completas, histórico físico limitado e wrap. Release/JNI e UBSan 11/11, 40 repetições, onze Java/JNI, Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-resize-vertical-1033.log. Matriz docs/criterios-aceitacao-etapa3.md consolida escopo e limites sem reduzir requisitos. Próximo marco: NDK/LLD oficial e revisão da cobertura Unicode/reflow; não assumir despesas nem declarar etapa concluída. Sem APK, alteração visual ou publicação. Etapa 15 permanece última.

## Checkpoint — build completo NDK r27c

Etapa 3: arquivo oficial completo verificado, Clang/LLD 18.0.3 e CMake toolchain original sob emulação QEMU temporária. ARM64/API21, ELF 16 KiB, onze JNI, testes Bionic 11/11. Evidência docs/evidencias/validacao-ndk-oficial-r27c-1033.log; matriz docs/criterios-aceitacao-etapa3.md atualizada. ART do servidor abortou antes de teste sem JNI; ADB desconectado, regressão desta biblioteca no Moto G73 pendente, além da revisão Unicode/reflow. Sem APK, custo assumido ou alteração do motor/1033. Não avançar prematuramente para etapa 4.

## Checkpoint — regressão oficial NDK/ART no Moto G73

Etapa 3: binário oficial NDK r27c, hash conferido no dispositivo, regressão nativa 11/11 e ART/JNI 9/9, stress 20000 operações. Sem APK instalado; 1033 preservada, fixtures removidas. Evidência docs/evidencias/validacao-ndk-oficial-moto-g73-1033.log. Matriz de aceitação atualizada; marco NDK/ART aprovado, revisar cobertura final Unicode/reflow antes de declarar a etapa encerrada. Otimização global permanece na etapa 15.

## Checkpoint — instrumentação oficial Unicode e IME

Etapa 3: 3/3 instrumentações finais no Moto G73 com biblioteca NDK oficial, entrada BMP portuguesa, marcas, CJK e saída regional, PTY no UID do protótipo, Canvas RGB e preservação da linha ativa no resize real do Gboard. Limitação mksh com indicadores regionais reproduzida e registrada para validação do shell próprio na etapa 7. Protótipo removido, 1033 e IME preservados. Evidência docs/evidencias/validacao-view-unicode-resize-ndk-oficial-1033.log. Restam cobertura Unicode/reflow e critérios de aceitação da etapa 3; não antecipar etapa 4. Reafirmada preservação da tela principal e menu lateral 1033 (cabeçalho, painel, prompt, papel de parede, duas fileiras auxiliares, sessões, arquivos, pacotes, configurações, armazenamento, ajuda, sobre e fechamento), integração visual na etapa 6, somente alterações autorizadas nas etapas 12–14. Otimização global na etapa 15.

## Checkpoint — keycaps Unicode com NDK oficial

Etapa 3: promoção de largura keycap, realocação sequencial na borda e seleção preservada; fallback estreito conservador. Release/UBSan 11/11, 60 repetições, onze Java/JNI, build oficial e Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-keycaps-ndk-oficial-1033.log. Sem APK ou alteração visual. Restam VS16 geral, clusters longos e reflow endereçado; não antecipar etapa 4 ou otimização global.

## Checkpoint — seletores de apresentação Unicode

Etapa 3: VS16 elegível via tabela oficial, promoção segura, VS15 largura estável. Release/UBSan 11/11, 60/60 repetições, onze Java/JNI, NDK oficial e Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-seletores-unicode-ndk-oficial-1033.log. Restam clusters longos, reflow endereçado e revisão final; sem mudança de produto ou antecipação das etapas seguintes.

## Encerramento técnico — etapa 3

Seletores de apresentação, clusters longos (1468/1468 RGI ZWJ Unicode16), protocolo JNI v5, resize simultâneo da linha ativa, regressão Release/UBSan 11/11, 30/30 repetições, onze Java/JNI, SDK35, NDK oficial e Moto G73 11/11 C + 9/9 ART/JNI + 1/1 instrumentação final. Evidência docs/evidencias/validacao-final-etapa3-1033.log; matriz consolidada docs/criterios-aceitacao-etapa3.md. Limites e impacto de memória documentados; sem alegação de suporte universal ou reflow arbitrário sem perdas. 1033 e IME inalterados, protótipo removido. Etapa 4 é o próximo trabalho de revisão específica JNI/memória/recursos, sem reiniciar emulação. Não confundir conclusão da etapa 3 com homologação das demais, incluindo auditoria jurídica, grupos de processos distintos, integração Black Neon, ambiente Linux e atualização/migração. Otimização global permanece última, etapa 15.

## Encerramento técnico — etapa 4

IDs opacos monotônicos, oito slots nativos, leases exclusivos, rollback e liberação de recursos, validação de snapshots v5, escrita sem pin de array, onze exports JNI. Release/UBSan 11/11, 150 ciclos explícitos nas cinco repetições de JniSmoke, descritores PTY restaurados, falha real OOM e recuperação, Java/JNI e SDK35. NDK oficial ARM64 e Moto G73 11/11 C + 10/10 ART/JNI com CheckJNI; fixtures removidas, versão 1033 e IME inalterados. Evidência docs/evidencias/validacao-final-etapa4-1033.log. Não alegar segurança universal, ausência de leaks em todo cenário ou homologação da interface final. Próxima etapa 5: propriedade e ciclo de vida Android, Activity/serviço/segundo plano, concorrência, isolamento, fechamento e descarte de snapshots após saída natural. Etapa 15 permanece última; não iniciar etapa 5 neste checkpoint.

## Encerramento técnico — etapa 5

Registro e controlador com reserva/rollback, oito sessões, fechamento/descarte, concorrência e contagem de workers. Serviço foreground specialUse não exportado, sem wakelock, sem restart sticky, parada sem workers. Release 11/11, doze Java/JNI, cinco repetições concorrentes; Moto G73 instrumentação final de sessões 8/8 e View/IME 8/8, Gboard visível. Execução após onStop, retorno/recreate, alternância e input selecionado, saída natural e parada/reinício de serviço comprovados. Biblioteca oficial etapa 4 mantida, protótipo removido, 1033 preservada. Evidência docs/evidencias/validacao-final-etapa5-1033.log. Notificação mínima experimental não substitui etapa 12; limitações de sobrevivência e medições pendentes. Próxima etapa 6, integração visual/funcional original; não antecipar etapas 12–15 ou modificar produto sem homologação.


## Checkpoint — integração inicial Black Neon 1033

Etapa 6 em execução. BlackNeonScreen independente, 23 arquivos visuais/fonte/licença conferidos, tela principal/menu, painel, prompt e 14 teclas integrados ao motor. Moto G73: 5/5 BlackNeon, 8/8 View/IME, 8/8 sessões/serviço, três instrumentações finais aprovadas. Capturas em docs/evidencias/black-neon-1033/, inventário docs/evidencias/recursos-visuais-integracao-1033.json e evidência docs/evidencias/validacao-integracao-black-neon-1033.log. Protótipo removido, 1033/IME preservados. Revisão jurídica pendente. Próximo: fechar equivalência de gesto lateral, teclas avançadas e contratos/fluxos secundários; funções de ambiente, pacotes e configurações dependem de 7/8/10. Não declarar etapa 6 integralmente concluída ou equivalência pixel a pixel, nem iniciar 7 neste checkpoint.

## Checkpoint — gestos e teclas auxiliares Black Neon

Etapa 6 em curso. BlackNeon 8/8, View/IME 8/8 e sessões 8/8 no Moto G73. Gestos horizontais, popup cancelado, ALT bloqueado e repetição da seta comprovados. Evidência docs/evidencias/validacao-gestos-black-neon-1033.log. Próximo: contratos secundários, seletor de diretório independente e proteção de envio durante troca de sessão. Sem alteração da 1033.

## Checkpoint — seletor de diretórios independente

Etapa 6: seletor assíncrono com raiz privada fornecida, navegação e abertura de nova sessão diretamente no cwd escolhido, metadado inicial, rejeição de caminho fora da raiz, contratos secundários e fechamento da janela preservando sessões. BlackNeon 11/11, View/IME 8/8 e sessões 8/8 no Moto G73; protótipo removido e 1033/IME preservados. Evidência docs/evidencias/validacao-seletor-diretorios-1033.log. Acesso externo e permissões na etapa 7, catálogo e operações na 8, preferências e documentação na 10. Não declarar operação externa ou de pacotes homologada. Próximo: preservar interface visual de pacotes e fechar contratos da etapa 6.

## Checkpoint — interface visual do catálogo

Gerenciador de pacotes com estado indisponível explícito e controles desativados até catálogo verificado; sem operações fictícias ou fontes legadas. BlackNeon 11/11, View/IME 8/8, sessões 8/8 no Moto G73. Evidência docs/evidencias/validacao-catalogo-visual-1033.log. Seletor privado funcional no checkpoint anterior; armazenamento externo etapa 7, catálogo real etapa 8, preferências e documentação etapa 10. Próximo: revisar equivalência visual de configurações/ajuda e os contratos dessas integrações; etapa 6 ainda não integralmente homologada. Sem APK de produção, assinatura permanente ou alteração da instalação original.

## Encerramento técnico — etapa 6

27 verificações em Android real. Integração Black Neon, sessões, teclado, diretórios privados, contratos secundários, controles indisponíveis e ajuda local. Evidência docs/evidencias/validacao-final-etapa6-1033.log e matriz docs/criterios-aceitacao-etapa6.md. Próximo trabalho etapa 7; manter requisitos de armazenamento, catálogo, configurações e ajuda definitiva nas etapas correspondentes. Sem mudança da instalação ou uso da chave permanente.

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

### Etapa 8 — identidades autorizadas do catálogo

ToolTrust vincula identificadores Android aos hashes de certificados fornecidos pela configuração do aplicativo, com proteção do pacote principal e do host de teste. CatalogRevisionStore verifica a política antes de persistir uma revisão. ToolInstall usa o certificado dessa política, e a variante descartável foi adaptada ao mesmo contrato. Compilação Java/API 35 e regressões JVM aprovadas. O ciclo Android registrado anteriormente antecede este ajuste. Fonte e certificados de produção ainda precisam ser provisionados. Evidência docs/evidencias/identidades-catalogo-etapa8.log.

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

### Etapa 8 — variante isolada do gerenciador

O build experimental ARM64 aceita um conjunto local de dois APKs e catálogos assinados. A variante oferece um caminho de teste no launcher e no menu lateral Black Neon, consulta exclusivamente com.terminal.elite.engine.fixture e usa o instalador e o desinstalador nativos do Android. As permissões de instalar e remover pacotes são declaradas somente quando a variante inclui os artefatos de teste. A instalação exige habilitar a fonte nas configurações do Android e confirmar as operações na tela do aparelho.

Instalação da versão 1 confirmada no Moto G73 pelo inventário Android, que identificou o aplicativo de teste como instalador. Atualização para a versão 2 confirmada pelo inventário Android, com horário original de instalação preservado. Remoção da ferramenta confirmada pelo inventário Android antes da limpeza do gerenciador temporário. Os dois pacotes descartáveis estão ausentes. O caminho do APK, a versão e a data de atualização da 1033 permaneceram iguais. O ciclo isolado foi validado. A integração de produção e a homologação da etapa 8 seguem pendentes. Ver docs/evidencias/gerenciador-isolado-etapa8.log.

### Etapa 8 — preparação do instalador Android

A camada ToolInstall recebe uma entrada verificada e a identidade da ferramenta definida pelo chamador. Confere inventário, nome, versão, certificado e SHA-256 do APK antes de entregar os bytes ao PackageInstaller. Exige confirmação do usuário no Android 12 ou posterior. Operações com dependências ainda ficam bloqueadas. Foram preparados dois APKs descartáveis, versões 1 e 2, de com.terminal.elite.engine.fixture com um certificado efêmero. O proprietário autorizou o pacote auxiliar no Moto G73 com limpeza dos pacotes e arquivos de teste após o ensaio.

Compilação e validação local registradas em docs/evidencias/preparacao-instalador-etapa8.log. Próximo: integrar lista de identidades confiáveis, confirmação e resultados à interface de teste, implementar remoção e validar o ciclo no Moto G73 antes de homologar a etapa 8.

### Etapa 8 — inventário e identidade APK no Android

InstalledTool consulta a versão e compara o certificado atual único de cada pacote Android com a identidade esperada. Distingue pacote indisponível (ausente ou não visível), assinatura divergente, versão atual, atualização disponível e versão instalada superior. A verificação de APK exige pacote, versão e certificado correspondentes. Ela complementa o hash do artefato fornecido pelo índice; a operação futura deve verificar e instalar o mesmo arquivo privado, sem reabertura a partir de origem gravável por terceiros. A aplicação ainda precisa configurar o vínculo entre entrada e identidade Android confiável e declarar a visibilidade somente dos pacotes admitidos. Nenhum instalador foi ativado.

Validação: compilação com android.jar API35 e regressão do índice no host, evidência docs/evidencias/validacao-inventario-etapa8.log. Moto G73 reconectado. Instrumentação isolada validou inventário de pacote atual, atualização disponível, pacote ausente e certificado divergente. APK real aceito com identidade exata; pacote, versão e certificado divergentes foram rejeitados separadamente. O mesmo ensaio revalidou o registro de revisão. Próximo: integrar catálogo, identidade autorizada de ferramentas, interface e operações do instalador Android. Etapa 8 aberta.
