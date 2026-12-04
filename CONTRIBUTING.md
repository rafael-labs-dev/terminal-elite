# Contribuir com o Terminal Elite

Para relatar falhas, use [Issues](https://github.com/rafael-labs-dev/terminal-elite/issues). Informe versão do aplicativo, Android, modelo, passos e resultado esperado. Não envie credenciais, dados pessoais ou arquivos privados.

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


## Formato de distribuição oficial

A Release estável utiliza uma tag de versão sem espaços (por exemplo, v1.0.0), alinhada à versão efetivamente homologada. O versionCode Android deve crescer monotonicamente; o nome da tag não é usado como versionCode.

Os nomes dos ativos são obrigatórios para o atualizador:

- `Terminal-Elite.apk`: APK ARM64 oficial, assinado permanentemente.
- `terminal-elite-release.json`: manifesto de atualização gerado a partir do APK assinado e da versão mínima de origem homologada.
- `SHA256SUMS.txt`: SHA-256 do APK publicado.

O [gerador de manifesto](scripts/gerar-manifesto-release.py) verifica identidade, certificado, ABI, versão e digest; ele não assina nem publica. A origem de atualização deve ser validada antes de gerar o manifesto. O APK e o manifesto devem corresponder exatamente. As notas devem descrever novidades, melhorias, correções e segurança, sem informações internas.

A página [Releases](https://github.com/rafael-labs-dev/terminal-elite/releases) é o ponto estável de consulta. Após existir uma Release estável com o ativo canônico, o GitHub também fornece a rota releases/latest/download/Terminal-Elite.apk. Não divulgar essa rota como download ativo enquanto não houver uma Release publicada.

