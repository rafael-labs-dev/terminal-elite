# Compatibilidade nativa Android — etapa 11

Arquivos-fonte verificados (SHA256 em sources.sha256):
- https://github.com/termux/libandroid-shmem/archive/refs/tags/v0.7.tar.gz
- https://www.samba.org/ftp/talloc/talloc-2.5.0.tar.gz
- https://github.com/termux/proot/archive/v5.1.107.104.zip (commit c0b2d098469a64a88c0a7e240b1a1dc252988cdb)

Receita de referência talloc 2.5.0: https://github.com/termux/termux-packages/blob/master/packages/libtalloc/build.sh (conteúdo consultado SHA256 b722c5adb89e4d4ad4595dbba40be562d9894103a190777392c363b57b1a7201). As respostas cruzadas coincidem exatamente com o bloco publicado; não equivalem a testes runtime independentes. A receita própria não instala ou apaga arquivos de um prefixo global.

Build isolado: source /home/rafa/terminal-elite-lab/env.sh; bash scripts/debian-native/build.sh "$ELITE_LAB/builds/stage11-native-source.DcI4pt". O build aprovado original está nessa pasta e os binários pinados em artifacts/debian-native-arm64-stage11. O script é uma receita de reconstrução, ainda não executada integralmente como script único. A construção original foi executada em três comandos; PRoot foi religado somente à libtalloc própria com igualdade byte a byte. Rebuilds devem passar na revisão de hashes, ABI, permissões, licenças e testes de dispositivo. Sem instalação global e sem alteração do Termux original.

Patches: libandroid-shmem usa caminho temporário privado, separação por UID real, autenticação do UID do peer e timeout, além da recusa de erro persistente de criação de link. PRoot recebe cabeçalho C faltante, mensagem genérica de wrapper e geração de deslocamento de loader em Python com verificação de símbolos. Não modificam SELinux, permissões globais ou políticas do Android. O modo SysV IPC opcional ainda exige teste dedicado; PRoot não é isolamento forte entre usuários Debian. Advertências do compilador upstream não equivalem a vulnerabilidades demonstradas; revisar antes da distribuição.

Avisos legais continuam no APK. libtalloc: LGPL-3.0-or-later no código upstream, apesar do metadado GPL-3.0 da receita de referência. PRoot/libandroid-shmem mantêm seus avisos. A origem de código aberto não constitui dependência operacional do aplicativo Termux.
