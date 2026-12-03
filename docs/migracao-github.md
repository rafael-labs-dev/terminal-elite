# Migração definitiva para GitHub

Autorizada pelo proprietário em 03/12/2026. Manter Debian ARM64, identidade de instalação e Black Neon. O servidor será somente ponte após a validação integral da migração.

## Preservação

- Checkpoint funcional da etapa 14: 63c207c23b02e2ac8022465c922227d00848ffec.
- Snapshot privado exato: 6019a7dd30a10ab51d9ea8fcba276d2668bfc50d (342 arquivos), incluindo dez alterações locais históricas. Não reativar a infraestrutura legada.
- Referência visual privada: 1fb45f9d5fc429586ac186582ea76de96dcb0284. Os recursos ativos do produto foram preservados.
- Insumos privados da reconstrução: 107 arquivos, 51.804.340 bytes, na branch recuperacao-build-github-20261203 do repositório privado terminal-elite-engine. SHA256 do manifesto: 0766ff8f321dcd8aac8c1abc4b01fd780a9616efbe3666f95c4f0e8aa6ddff61.
- Registros operacionais originais permanecem privados; o [índice](evidencias/INDICE-ARQUIVO-PRIVADO.md) identifica os arquivos e seus hashes. A árvore pública contém código e documentação revisada, sem replicação indiscriminada de históricos privados ou backups binários.

## Prova de build remoto

Execução privada 47033013334, commit a35cb93e2dc0f1dd5a6583773d36da36895167f5, Ubuntu 24.04 x86-64, Android API 35 e build tools 35.0.0: checkout, hashes de todos os insumos, CTest 11/11, bibliotecas nativas, WorkManager (35 dependências), bootstrap Debian 78 pacotes, APK experimental e auditoria de ausência de backend legado aprovados. SHA256 APK audit d9d0513063a4488527ca5fb7f938ae8595293b6eb4e421ffbb6c134f8ad6b7d4. O runner gerou chave descartável; não foi usado o certificado de produção. O APK do ensaio não é uma atualização distribuível.

A receita de recuperação usa um checkout privado contendo INSUMOS-MIGRACAO.sha256 e insumos-migracao/. Em ambiente GitHub autorizado, instalar JDK, SDK Android API35 e Build Tools35.0.0. Na raiz do código, executar:

    ELITE_INPUT_ROOT=/caminho/checkout-recuperacao ANDROID_SDK_ROOT=/caminho/sdk bash scripts/migracao-build-recuperado.sh

O script verifica os insumos e usa somente assinatura descartável. A integração pública dos insumos requer conformidade de redistribuição e reconstrução a partir de fontes correspondentes; não publicar binários privados antes desse gate. O código pode ser mantido no repositório oficial; a construção integral atualmente depende do arquivo privado GitHub, não do servidor.

## Assinatura

Preflight privado 46683822940, tentativa 2, em 03/12/2026: certificado permanente e alias aprovados, sem compilação ou publicação de produção. O segredo não precisa ser exposto nem movido ao repositório público. Para futura produção, usar workflow privado com autorização, origem fixada por commit, verificação antes/depois da assinatura e guarda de identidade. O CI público não usa segredos de produção.

## Gates restantes

Validar o código do repositório oficial em runner independente; disponibilizar APKs de auditoria para testes físicos sem chave permanente; completar fontes correspondentes/licenças e recuperar os registros históricos necessários. Confirmar a etapa 14 (instalação real, migração de dados, avisos e release de teste) e depois a etapa 15 (homologação global). Não habilitar a instalação antes da prova.

Não remover laboratório ou dependências até comprovar recuperação integral, assinatura, build, preservação dos dados e inventário. Proteger ferramentas compartilhadas, Termux e Drax-Bot. Medir espaço antes e depois de eventual limpeza.

## Validação do checkout oficial

Código público fcc4f25, CI público aprovado, reconstrução APK audit a partir do checkout público comprovada na execução privada 47034101295. Artefato privado disponível por um dia. [Evidências](evidencias/migracao-github-20261203.md). Os gates de limpeza e assinatura de produção não foram dispensados.

## Preservação complementar

Os 13 backups de etapas foram arquivados no GitHub privado e recuperados integralmente para conferência. A referência visual original e o preflight permanente foram confirmados no repositório privado de origem. Permanecem os gates de arquivos históricos integrais, insumos/fontes e assinatura da versão oficial. A compilação audit utiliza rootfs e JNI extraídos de APKs fixados por hash; não confundir essa reconstrução com uma build pública integral a partir das fontes. Nenhuma exclusão autorizada pelos gates atuais.

## Inventário e recuperação histórica ampliada

O inventário dependencia.md foi lido integralmente e sua cópia no arquivo privado foi verificada byte a byte. Foram recuperadas alterações históricas de worktrees e receitas retiradas, incluindo o checkpoint Codespace que não estava no remoto (preservado em bundle incremental validado). Ver as evidências de integridade. A limpeza continua condicionada à preservação dos arquivos históricos restantes, cadeia de compilação e assinatura oficial.


## Validação da compilação pública e auditoria complementar

O pipeline validar-insumos-debian.yml concluiu todos os quatro jobs em 47038740031. O modo source-audit monta o APK experimental sem extrair APKs anteriores, recuperando os insumos fixados e recompilando JNI/PRoot/talloc/shmem com NDK oficial. Os hashes originais continuam exigidos no modo anterior; não substituir binários homologados sem ensaio. O certificado descartável não é a identidade permanente. CTest aprovado 11/11 em 47038739601. O repositório privado preserva o snapshot original, os insumos, os backups, os logs técnicos e as referências históricas. O inventário local foi conferido, mas arquivos integrais de migração e evidências binárias ainda precisam de verificação específica. O laboratório permanece preservado. Nenhuma limpeza antes da autorização expressa posterior à auditoria completa.
