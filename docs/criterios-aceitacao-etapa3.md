# Etapa 3 — matriz de aceitação e encerramento técnico

Registro consolidado em 01/12/2026. Base de produto 1033; motor independente. Esta matriz consolida a conclusão técnica do escopo do motor em 01/12/2026. Não constitui conformidade universal VT/Unicode, homologação do produto integrado ou autorização autônoma para iniciar a etapa 4. Limites e testes de equivalência posteriores permanecem obrigatórios.

| Domínio | Evidência comprovada | Limites ou pendências |
|---|---|---|
| ANSI/VT, atributos, cores, respostas | Testes nativos Release/UBSan, DEC/ACS, ncurses real, PTY, consulta automática | Conjunto de capacidades anunciado pelo terminfo próprio; não alegar emulação VT/xterm integral. |
| Unicode e largura | UCD16, UTF-8 inválido/truncado, largura dupla, marcas, pares regionais, keycaps, VS16, modificadores, 1468/1468 sequências RGI ZWJ do Unicode 16 (máximo dez escalares) em C e no Moto G73; cópia longa JNI e Canvas | Limite de nove escalares adicionais, VS15 largura estável, fallback de borda, indicadores isolados largos. Não conformidade UAX29/UTS51 universal, bidi/shaping ou todas as fontes. |
| Histórico, seleção e reflow | Histórico limitado, reflow sequencial, seleção de glifos completos e resize primário simultâneo de largura/altura preservando a linha ativa e arquivando linhas superiores deslocadas | Layout endereçado/alternativo conserva coordenadas e recorte; crescimento não restaura automaticamente histórico em todos os casos. Sem promessa de reflow arbitrário sem perdas. Validar equivalência na interface final. |
| Teclas, colagem e aplicações | Bash/Readline, Less, Neovim, ncurses, modos de cursor/keypad, colagem delimitada e proteção testada | Aplicações interativas GNU avaliadas no host; ambiente Linux próprio e catálogo a homologar nas etapas 7/8. Colagem não garante segurança universal. |
| Android real | Moto G73 API34 ARM64: baterias C e ART/JNI; 7/7 instrumentações experimentais anteriores com binário alternativo, 3/3 com binário NDK oficial anterior e 1/1 com protocolo v5 final, Gboard, PTY no UID do app, InputConnection, Canvas RGB, Unicode e resize real do IME | Instrumentação não abrange todos os IMEs, gestos e fontes. Regressão oficial em ADB shell e instrumentação no UID do protótipo; homologação visual final na etapa 6 e otimização final na 15. |
| Toolchain | NDK integral r27c verificado, Clang/LLD oficiais 18.0.3 via QEMU temporário, android.toolchain.cmake, Release ARM64/API21, ELF 16 KiB, 11 símbolos JNI, Bionic 11/11; compilação Java SDK35 | Regressão da biblioteca oficial no Moto G73: 11/11 nativos e 9/9 ART/JNI com CheckJNI, SHA256 conferido no dispositivo. Moto G73 usa páginas 4 KiB; teste real de 16 KiB permanece distinto. |

## Marco NDK/ART aprovado — registro histórico anterior ao encerramento

O build oficial do motor atual foi concluído com NDK r27c (27.2.12479018), Clang/LLD originais via QEMU temporário e android.toolchain.cmake. SHA256 da biblioteca: f7f37d521f2cd96a0ff1eda5a90684378aeb3c9111b034518ac4602c495748fe. Verificações estáticas e Bionic 11/11 aprovadas. ADB reconectado e regressão do binário oficial no Moto G73 concluída: 11/11 C, 9/9 ART/JNI com CheckJNI. A revisão final da cobertura Unicode/reflow e demais pendências do planejamento antecede a declaração de conclusão. Não instalar ou substituir o produto 1033, não publicar APK, não expor chave permanente e não modificar teclado padrão/Black Neon.

Evidências: docs/evidencias/validacao-unicode-1033.log, validacao-reflow-1033.log, validacao-emoji-unicode16-1033.log, validacao-indicadores-regionais-1033.log, validacao-dec-tabulacao-1033.log, validacao-aplicacoes-interativas-1033.log, validacao-moto-g73-etapa3.log, validacao-view-ime-moto-g73-1033.log, validacao-bionic-arm64-1033.log e validacao-resize-vertical-1033.log, além dos checkpoints do planejamento e CONTINUIDADE.md.


Evidência adicional: docs/evidencias/validacao-ndk-oficial-r27c-1033.log.

Evidência adicional: docs/evidencias/validacao-ndk-oficial-moto-g73-1033.log.

## Revisão de cobertura no protótipo com NDK oficial — histórico

3/3 instrumentações finais com hash da biblioteca oficial conferido dentro do APK: entrada portuguesa BMP, marca combinante, CJK, par regional emitido por printf, preservação da linha ativa durante ocultação/reabertura do Gboard, Canvas RGB e PTY no UID do app. O editor interativo mksh descartou indicadores regionais em duas fixtures iniciais, reproduzido fora do motor. A validação da entrada suplementar no shell próprio fica explicitamente vinculada à etapa 7, sem alegar que mksh suporta essa entrada. Produto 1033 e teclado padrão preservados; protótipo removido. Evidência docs/evidencias/validacao-view-unicode-resize-ndk-oficial-1033.log.

O marco NDK/ART/View/IME está aprovado no escopo testado. Permanecem como pendências explícitas da etapa 3 a cobertura de clusters Unicode longos e largura variável (keycaps e VS16 elegíveis implementados, VS15 com largura estável), revisão de reflow endereçado e fechamento dos critérios de aceitação. Não reduzir requisitos ou contabilizar suporte universal. Fontes/shaping, gestos, acessibilidade e comparação Black Neon devem ter testes específicos na interface integrada. Não antecipar a etapa 4.

## Keycaps — revisão adicional histórica

Keycaps com VS16 opcional e U+20E3: largura promovida em condições seguras, realocação na borda sequencial e seleção preservada. Fallback estreito nos casos de borda incompatíveis. NDK oficial da revisão atual SHA256 890ec390179f0d89790db3c8d36b182bd737ee736506fa0ef054fdfb95658daf; Release/UBSan 11/11, 60 repetições, onze Java/JNI e Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-keycaps-ndk-oficial-1033.log. A instrumentação anterior permanece evidência histórica; não extrapolar renderização de todos os clusters. Restam VS16 geral, clusters longos e fallback endereçado.

## Seletores de apresentação — revisão adicional histórica

Tabela oficial Unicode 16.0, VS16 promove bases elegíveis, keycaps mantêm política própria, VS15 não contrai largura já emitida. Fallback seguro e seleção exata verificados. Release/UBSan 11/11, 60 repetições, onze Java/JNI, build oficial SHA256 e029313e9611e16498fb194e179cf6a763e29bd18aef368929fb98f2dd837cc2 e Moto G73 11/11 C + 9/9 ART/JNI. Evidência docs/evidencias/validacao-seletores-unicode-ndk-oficial-1033.log. Clusters longos, reflow endereçado e revisão final permanecem pendentes; não prometer contração VS15, conformidade universal ou nova instrumentação da View.

## Encerramento técnico e critérios finais

Concluídos os três pontos registrados no checkpoint anterior: seletores de apresentação com política de largura estável/segura, agrupamentos longos com 1468/1468 sequências RGI ZWJ Unicode 16 verificadas exatamente (até dez escalares), e resize endereçado simultâneo preservando a linha ativa com recorte físico conservador. JNI v5 e 52 bytes por célula; limite de histórico de 512 KiB mantém até 126 linhas a 80 colunas, contra 234 anteriormente. Registrar trade-off para a etapa 15. Release/UBSan 11/11, 30/30 repetições, onze baterias Java/JNI, SDK35; NDK oficial final SHA256 f6c1253c2abe5444f818dcb0e97a594049b02a4ab5c1d48fdb4aa5c179f2985b; Moto G73 11/11 C + 9/9 ART/JNI, corpus 1468/1468 e instrumentação final 1/1 (PTY, Gboard, Unicode, Canvas RGB, cluster longo, resize do IME, composição e conexão obsoleta). Evidência docs/evidencias/validacao-final-etapa3-1033.log.

Os itens da etapa 3 no planejamento foram implementados e testados no escopo funcional acima. As limitações explícitas não são alegações de conformidade universal nem dispensam correção futura se os testes de equivalência do produto demonstrarem regressão. A interface 1033 e os dados não foram modificados; a integração visual, shell próprio, auditorias e homologação global permanecem nas etapas correspondentes. O mksh não foi homologado para entrada suplementar; validação no shell próprio na etapa 7. Aparelho de 4 KiB, ELF/APK 16 KiB verificados estaticamente; teste real em 16 KiB é distinto. Próximo trabalho técnico: etapa 4 (JNI seguro e recursos). Não iniciar neste checkpoint.
