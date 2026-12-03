# Estratégia de migração do ambiente 1033

Esta especificação é parte da etapa 7. Não executa uma migração, não concede acesso a dados pessoais, não altera a instalação 1033. A implementação de migração do produto exige validação com fixtures, etapas 11/14/15 e autorização específica antes do teste sobre dados reais.

## Identidade e separação de ambientes

Manter package com.terminal.elite, sharedUserId, certificado permanente e versionCode crescente, conforme a guarda de identidade. Não desinstalar, limpar dados, trocar UID, copiar segredos de assinatura nem fazer downgrade. O ambiente novo usa um diretório versionado elite-runtime-v1 sob getFilesDir(), e não substitui files/home ou files/usr da instalação anterior. O HOME e o prefixo anteriores permanecem intactos até uma futura operação de limpeza expressamente autorizada. O shell independente e seus executáveis confiáveis vêm do código instalado pelo Android. O HOME, configuração, terminfo, cache, temporários e inventário de pacotes são dados separados.

## Inventário e backup antes de qualquer ativação

1. Detectar a versão de origem e o layout real sob o UID do produto. Não procurar, ler ou seguir caminhos privados de outros aplicativos. Usar caminhos derivados de Context e validar raiz/caminhos canônicos.
2. Solicitar que as sessões e operações de pacotes estejam encerradas; adquirir lock exclusivo de migração. Não prometer retomar processos encerrados. Verificar espaço livre para preservar origem, backup e destino.
3. Criar inventário privado, sem seguir symlinks: diretórios, arquivos regulares (tamanho, SHA-256, modo), links (texto do alvo), entradas especiais e estado de configuração. Não incluir conteúdo, caminhos pessoais ou credenciais em logs enviados ao GitHub. Uma entrada não suportada deve ser registrada localmente; não declarar backup integral se houver lacuna.
4. Copiar para backup local protegido, com arquivos temporários e sincronização, verificar bytes/hash e permissões; não sobrescrever backup anterior. Detectar mudanças concorrentes e abortar. Não migrar dados de outros usuários do Android. Sem backup completo verificado, não ativar destino.
5. Preservar o estado anterior do banco de pacotes e preferências sem executá-lo; registrar inventário de equivalências e pendências para as etapas 8/10. Manter chaves SSH, tokens e arquivos ocultos em backup privado, com permissões restritas, nunca em logs ou destinos públicos.

## Preparação e publicação do novo ambiente

Criar diretórios versionados e assets verificados, sem overwrite de arquivos existentes. Migrar documentos e configurações de usuário por cópia validada; o conteúdo de perfis, hooks, executáveis, links e arquivos de inicialização antigos permanece inativo para revisão, evitando reintroduzir caminhos, scripts ou fontes incompatíveis. Não transformar binários do prefixo anterior em executáveis do novo ambiente. Arquivos e links não migráveis automaticamente continuam preservados na origem e no backup; apresentar motivo ao usuário.

O catálogo independente deve reinstalar apenas equivalências verificadas, sem apontar para fontes antigas. Preferências novas devem migrar por esquema conhecido; desconhecidas ficam preservadas para recuperação. Nunca resetar configurações silenciosamente. A migração deve ser reentrante e registrar fases (inventário, backup, preparação, verificação, commit), com escrita atômica de marcador e recuperação após interrupção. A ativação do novo ambiente exige verificação completa e mudança atômica de referência, sem renomear ou apagar a origem. Em falha, manter origem e backup acessíveis e não ativar destino incompleto. Retorno à versão anterior do APK não é garantido pelo Android; recuperação de dados e compatibilidade de versão são requisitos separados.

## Restrições de armazenamento e executáveis

Android 10+ com targetSdk >=29 restringe execve sobre arquivos graváveis do HOME. Não contornar SELinux nem alterar permissões do sistema. O protótipo usa shell PIE ARM64 instalado em nativeLibraryDir pelo PackageManager e ferramentas Android explicitamente disponíveis. O formato de entrega de ferramentas e pacotes adicionais (APK assinado, scripts interpretados ou outros mecanismos suportados) deve ser homologado na etapa 8, sem presumir que um .deb extraído no HOME seja executável. Não elevar targetSdk do produto original nesta etapa. Acesso amplo ao armazenamento compartilhado é distinto da pasta externa exclusiva do app; deve ser declarado, solicitado somente pela ação do usuário e verificado a cada abertura. SAF usa URIs, não permite converter arbitrariamente uma árvore documental em cwd POSIX. Não alegar acesso a pastas de outros apps.

Fontes oficiais: https://developer.android.com/about/versions/10/behavior-changes-10#execute-permission ; https://developer.android.com/privacy-and-security/security-best-practices ; https://developer.android.com/training/data-storage/manage-all-files ; https://developer.android.com/training/data-storage/shared/documents-files .

## Critérios antes da homologação

Fixtures com arquivos ocultos, chaves fictícias, perfis, espaços/aspas/Unicode, arquivos grandes, links internos/externos, conflitos, falta de espaço, falha de hash, interrupção e retomada. Provar origem byte a byte inalterada, backup restaurável, nenhuma execução de perfil antigo, política de conflito explícita e dados de usuário preservados. Testar processo de atualização com a identidade permanente somente em ambiente isolado representativo e com dados artificiais. Não utilizar a instalação pessoal 1033 como fixture. A validação nesta etapa restringe-se à criação idempotente do novo runtime e à preservação de arquivos artificiais no seu próprio HOME; não é evidência de migração integral.

## Evidência etapa 11 — backup privado e trava de ativação

DebianLegacyBackup e DebianGenerationRecoveryInstrumentation aprovados em fixture isolada. Sem backup íntegro a nova geração não é ativada quando home/usr legados existem; cópia inerte, links registrados em manifesto, SHA256, permissões restritas, original e backup anterior preservados. O mecanismo não importa automaticamente dados legados, não oferece isolamento contra código do mesmo UID e requer que o chamador obtenha consentimento e encerre operações do runtime anterior. O fluxo de migração real, restauração e atualização assinada continua pendente. Ver docs/evidencias/debian-seguranca-continuacao-etapa11.log.

## Atualização de segurança e consentimento (etapa 11)

A Activity solicita autorização explícita para o backup legado, exige encerramento prévio das operações antigas e usa o tema compartilhado. Testada a trava em fixture, não a migração da 1033 real. A geração nova recebe os três pacotes essenciais de segurança autenticados antes da ativação. Marcadores antigos continuam aceitos sem substituição da geração ou atualização silenciosa. A recuperação/restauração em atualização oficial permanece gate das etapas 14/15.
