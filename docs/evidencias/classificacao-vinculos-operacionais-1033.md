# Classificação operacional da base 1033
Data: 01/12/2026. Fonte: APK ARM64 1033 não assinado, payload previamente comparado com o APK assinado. Inspeção estática do ZIP de bootstrap, sem execução dos scripts.

## Vínculos comprovadamente operacionais

- bin/pkg, linha 11: source "/data/data/com.termux/files/usr/bin/termux-setup-package-manager" || exit 1. O interpretador na linha 1 usa com.terminal.elite, mas o arquivo sourced pertence ao prefixo antigo. Há outros caminhos legados para cache, mirrors e configuração APT. É uma causa concreta de incompatibilidade na base; a mensagem de falha exata no aparelho ainda não foi coletada.
- bin/login, linhas 25 e 48–57: procura shells, bibliotecas LD_PRELOAD e script de inicialização no prefixo antigo. A correção parcial da 1033 evita parte do problema, mas não torna o bootstrap independente.
- etc/motd.sh, linha 4: source do helper antigo.
- etc/profile.d/init-termux-properties.sh, linhas 1–3: consulta/cria/copia configurações no HOME de outro pacote.
- var/lib/dpkg/info/termux-tools.preinst, linhas 1, 5–6: interpretador antigo e tentativa de alterar mirrors antigos. Não executar nem atualizar a partir dessa origem.
- etc/apt/sources.list, linha 2: origem oficial de binários do Termux ativa; reproduzida pelo proprietário no Moto G73.

## Achados de natureza não operacional ou ainda não comprovada

- bin/termux-exec-ld-preload-lib, linha 104: ocorrência do caminho em comentário, não prova de acesso executado.
- etc/termux-login.sh, linha 2: documentação de origem do script.
- Outros arquivos do inventário, incluindo exemplos e cabeçalhos, requerem interpretação contextual; não remover avisos de licença ou atribuição.

## Política de substituição

Os oito componentes classificados para substituição são command-not-found, termux-am, termux-am-socket, termux-core, termux-exec, termux-keyring, termux-licenses e termux-tools. Não copiar seus binários ou infraestrutura para o motor independente. Reimplementar apenas as funções exigidas pelo produto, usando APIs Android e fontes permitidas. Preservar avisos e obrigações de licença, inclusive para pacotes eventualmente distribuídos. O antigo repositório não deve ser ativado na nova instalação.

Os oito componentes que exigem avaliação de portabilidade são apt, apt-ftparchive, dpkg, libandroid-glob, libandroid-posix-semaphore, libandroid-selinux, libandroid-support e libandroid-utimes. Os 132 restantes são candidatos à compilação upstream independente, não pacotes já aprovados. Cada componente deve passar por avaliação de fonte e licença, dependências, ABI/prefixo, segurança e execução no Android.

## Fronteira funcional proposta para integração

Motor nativo próprio -> JNI -> controlador e registro de sessões -> adaptador da interface do produto. A interface deve receber estado, entrada e eventos do motor sem usar as classes de execução herdadas. Os 77 recursos de referência identificados por hash orientam a preservação do design; não incorporar recursos sem confirmar proveniência e licença. Manter o produto 1033 instalado até a validação real. O fluxo de pacotes depende de ambiente e fontes próprias, e não da mera troca de nome ou prefixo.

A classificação é parcial e orientada a riscos; o inventário lexical restante e as obrigações por componente precisam ser fechados à medida que as substituições forem realizadas. Não constitui parecer jurídico, teste funcional nem autorização de publicação.
