# Referências oficiais — etapas 12 e 13

Material autorizado pelo proprietário em 01/12/2026, anexado na conversa de reorganização. Imagens de referência, não capturas de uma implementação validada. Não reproduzir informações pessoais do sistema Android. Os nomes originais possuem extensão .png, mas os arquivos recebidos estão codificados em WebP. Os hashes identificam os bytes originais; não confundir descrição textual com cópia binária.

## Referência 1 — etapa 12: notificação permanente

Arquivo original: 1000014911.png; 864 × 1536 pixels; 39972 bytes; SHA-256 5784e42ea21bdda44f458b4c54e5bbe9352682781c6ac8c74da5f96951053ee1.
Identificador do anexo na conversa: file_00000000cfd4820ebd67a542aad0f923.

Contrato visual: painel de notificação silenciosa, superfície escura Black Neon, contorno ciano, ícone oficial à esquerda, marca Terminal Elite em branco e azul, título "Terminal Elite em execução", quantidade de sessões ativas, estado do ambiente, separador e ações "Abrir", "Manter dispositivo ativo" e "Encerrar". A quantidade e o estado exemplificados na imagem não são valores fixos. Respeitar a renderização, dimensões, canais, permissões e restrições nativas do Android, sem prometer reprodução pixel a pixel. Usar componentes nativos ou customização permitida com fallback nativo. Nunca simular os controles do próprio sistema.

Dependências: etapas 5, 6, 7, 10 e 11; proprietário real das sessões e serviço de longa duração. Auditar canais e identificações legadas, ícones, cores, temas, strings, layouts, PendingIntent, ciclo do serviço e gerenciamento de energia. O nome do aplicativo, rótulos de canal e conteúdo devem ser oficiais; não remover licenças/atribuições legais. As ações devem usar intenções explícitas com proteção contra disparo indevido; abertura preserva a sessão selecionada, bloqueio de suspensão é opcional e reversível, encerramento respeita confirmação/estado de tarefas e libera recursos. A contagem deve refletir apenas sessões realmente ativas; não apresentar ambiente pronto antes da validação. Testar estados zero/uma/múltiplas sessões, notificações compacta/expandida, permissões negadas/concedidas, recriação do serviço, bloqueio e desbloqueio de suspensão, encerramento e isolamento entre sessões, acessibilidade, consumo preliminar e Android real. Revalidar segurança após implementar.

## Referência 2 — etapa 13: instalação inicial de dependências

Arquivo original: 1000014912.png; 691 × 1536 pixels; 66352 bytes; SHA-256 003f4585a49ff51b6ed31817904e3b7cda433c57d9d460eaa99a35475ffeef82.
Identificador do anexo na conversa: file_000000001d54820eb61eb9f00fb73348.

Contrato visual: cabeçalho original, subtítulo "Preparando o ambiente...", fundo Black Neon original e teclas auxiliares preservadas. Substituir exclusivamente diálogo genérico pelo painel de configuração inicial, com ícone oficial central, moldura ciano, título, subtítulo "Configuração inicial do ambiente", descrição dinâmica, barra de progresso e lista de fases: "Atualizando repositórios", "Verificando dependências", "Instalando pacotes básicos", "Configurando ambiente" e "Finalizando preparação". Indicadores distinguem concluído, em andamento e pendente; incluir estado de falha e recuperação. Mensagem informativa explica a configuração inicial. 68% é ilustração, jamais valor programado. Exibir porcentagem somente se total e progresso forem mensuráveis; em outras situações, indicador indeterminado e estado real.

Dependências: etapas 6, 7, 8, 10 e 11. O instalador real é fonte única de verdade; eventos persistentes, retomada idempotente, exclusão mútua de instalação, verificação de integridade e assinaturas, espaço disponível, rede, dependências, códigos de saída e confirmação do ambiente utilizável. Não permitir que uma sessão execute comandos em ambiente ainda inconsistente; não apagar HOME, não reinstalar em cada abertura, distinguir primeira instalação e migração. Não anunciar conclusão antes de validar o shell e pacotes essenciais. Tratar rede indisponível, armazenamento insuficiente, interrupção, falha de pacote, reinício, migração e recuperação com mensagens em português e diagnóstico útil. Animações leves, compatibilidade com acessibilidade e preferências de animação. Testar instalação limpa e atualização controlada, progresso real, recuperação, rotação, processo recriado, legibilidade, regressão visual e Android real; revalidar segurança após implementar.

## Regras de implementação e preservação

Antes de executar cada etapa, localizar componentes reais da base 1033 e do motor independente; ler temas, estilos, cores, tipografia, layouts, ícones, drawables e código responsável. Reutilizar recursos aprovados, verificando proveniência/licenças; não criar duplicidades, dependências ou mudanças visuais fora dos dois componentes autorizados. Preservar com.terminal.elite, sharedUserId existente, chave permanente, menu, cabeçalho, fundo, teclado, fluxos existentes e dados pessoais. O erro anterior de caminho legado é tratado no roteiro já vigente, não é uma terceira alteração visual. Otimização global somente na etapa 15, após validação funcional e segurança das etapas 12 e 13.

Estado de preservação: anexos originais foram inspecionados no ambiente da conversa. Seus nomes, dimensões, hashes, identificadores e especificações estão registrados aqui. Os binários originais ainda não foram copiados ao repositório remoto; recuperar os anexos exatos e validar SHA-256 antes das comparações visuais finais. Não utilizar uma imagem recriada como substituição da referência original.


## Antecipação autorizada e adaptação Debian — 02/12/2026

Os anexos oficiais reenviados foram conferidos por SHA-256 e coincidem com os registros acima. O proprietário autorizou a implementação real antes da continuidade da etapa 8. Como o rootfs mínimo Debian incorporado é preparado offline, as fases reais são espaço e infraestrutura, integridade, extração de pacotes básicos, configuração/validação do shell/APT e finalização atômica. Não apresentar atualização de repositórios inexistente. O percentual é das cinco etapas concluídas, explicitado na UI; não é estimativa de tempo. Cabeçalho, teclado e ícone originais mantidos. Notificação utiliza RemoteViews e template obrigatório Android, sem duplicar o ícone; botões externos e cabeçalho dependem do sistema. O controle de CPU é opcional, não mantém a tela ligada nem desabilita Doze. Encerramento confirmado e recursos liberados. Ver [evidência](../evidencias/debian-antecipacao-interfaces-12-13.log). Implementação e provas principais aprovadas no Moto G73; cenários complementares e integração de produção permanecem abertos. Não gerar novas referências visuais nem declarar equivalência pixel a pixel.

## Encerramento funcional da notificação — 02/12/2026

Ver [evidências](../evidencias/debian-notificacao-encerramento-etapa12.log). Notificação, ações, estados reais, layouts, SystemUI, permissões concedida/negada em variantes separadas, segundo plano, energia e encerramento validados. Homologação definitiva de tela bloqueada, duração integral do wake lock, acessibilidade e consumo global mantida na etapa 15. Não implica conclusão da etapa 13.

## Encerramento funcional da preparação inicial — 02/12/2026

Ver [evidências](../evidencias/debian-provisionamento-encerramento-etapa13.log). Instalação offline, morte real do processo e recuperação, journal e geração única, painel e escala ampliada aprovados. Testes de guardas não equivalem a encher disco ou adulterar APK. Comparação visual manual e homologação definitiva mantidas na etapa 15.
