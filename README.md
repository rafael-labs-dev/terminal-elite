# Terminal Elite

Terminal Android de código aberto com ambiente Debian 13.8 (Trixie) ARM64, shell Bash, APT/DPKG e interface Black Neon. O sistema Debian usa glibc e PRoot sobre o kernel Android, sem acesso root real e sem depender da instalação do Termux.

## Utilização

Crie sessões independentes, utilize o teclado auxiliar e o gerenciador de pacotes, e configure conexões SSH/SFTP conforme necessário. O acesso ao armazenamento depende das permissões concedidas pelo Android. O servidor SSH deve ser habilitado apenas quando necessário e em rede confiável. PRoot não constitui fronteira de segurança adicional.

Os builds de avaliação ainda não representam homologação universal nem uma release de produção. Preserve os arquivos e projetos do usuário e não desinstale uma instalação existente para aplicar uma atualização.

## Código e compilação

- `native/`, `java/`: motor de terminal, PTY/JNI, registro de sessões e testes do motor.
- `android/`: aplicação, integração Debian, interface, recursos e instrumentações.
- `scripts/`: receitas de reconstrução, preparação, montagem e verificação.
- `docs/insumos/`: manifestos de dependências verificáveis, consumidos pelos scripts.
- `docs/licencas/` e `android/product/assets/licencas/`: licenças, avisos e procedência.

Para compilar e testar o motor em host Linux com CMake, compilador C e JDK:

```sh
cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build
ctest --test-dir build --output-on-failure
```

A montagem Android ARM64 usa SDK 35, Build Tools 35.0.0, NDK 27.2.12479018, Python 3 e insumos fixados por SHA-256. O workflow [Validar insumos Debian](.github/workflows/validar-insumos-debian.yml) documenta e executa a reconstrução de rootfs, JNI, dependências e compatibilidade nativa, além do APK descartável de auditoria sem segredos privados. Consulte [receita nativa](scripts/debian-native/README.md) e [manifestos](docs/insumos/README.md). O workflow [Validar motor](.github/workflows/validar-motor.yml) executa os testes de host.

A montagem descartável não é uma atualização oficial. APKs oficiais exigem a identidade do aplicativo e a assinatura permanente do mantenedor, mantida fora deste repositório. Não use chaves de teste para distribuir como atualização oficial. Consulte [LICENSE](LICENSE) e os avisos de terceiros para licenciamento.
