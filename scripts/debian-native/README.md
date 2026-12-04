# Compatibilidade nativa Android ARM64

Receita de reconstrução de PRoot, talloc e libandroid-shmem; fontes, versões e hashes em `sources.sha256`, patches neste diretório. Os binários são produzidos em diretório isolado; não há instalação global.

Use Python 3, Bash, make, patch e o NDK Android 27.2.12479018. Defina `ELITE_LAB` para uma área de build criada pelo operador e `ELITE_NATIVE_TOOLCHAIN_BIN` para o diretório bin do toolchain LLVM do NDK. O diretório `ELITE_LAB/builds` deve existir. Recupere os arquivos upstream com `python3 scripts/obter-insumos-debian.py DIRETORIO_NOVO --native-only`; execute `bash scripts/debian-native/build.sh DIRETORIO_NOVO/fontes-nativas`. Consulte o workflow público validar-insumos-debian.yml para o ambiente completo e verificações.

O script verifica os hashes antes de extrair, aplica patches e produz bibliotecas ARM64 e SHA256SUMS. A reconstrução deve ser validada quanto à ABI, permissões, licenças e execução real no Android antes de distribuição. PRoot não é isolamento forte entre usuários convidados. As licenças e avisos continuam no APK.
