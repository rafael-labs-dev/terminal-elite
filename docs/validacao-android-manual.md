# Validação manual — Terminal Elite Engine Test

Checkpoint Android experimental. Nenhum teste deste roteiro foi executado em dispositivo até o registro inicial. Não usar ADB, não desinstalar nem substituir a versão 1033, não usar dados/credenciais de produção.

## Artefato

- Codespace: termux-dev-96xxw4g9g7grfx9jw.
- APK: /workspaces/terminal-elite-artifacts/0.1-test-arm64/terminal-elite-engine-test-arm64.apk.
- SHA-256: e3b4d7467ca423005eb389e301f84f72e435fb90ecacef1cb9a65bdbcd4f2ed3.
- Pacote: com.terminal.elite.engine.testapp; versionCode 1; 0.1-test; ARM64.
- Certificado somente teste: 8c1f3ec2c4c1c858df6f3fdb9a0ab33b8e2af7865a2a358146b61d31bc429102.
- A versão 1033 usa com.terminal.elite. Não é atualização daquele aplicativo.

## Testes a executar no Moto G73

1. Baixar o [APK da pré-release privada](https://github.com/rafael-labs-dev/terminal-elite-engine/releases/download/engine-test-0.1-arm64/terminal-elite-engine-test-arm64.apk) (autenticar-se no GitHub) ou do Codespace e confirmar hash antes de instalar manualmente. Confirmar presença simultânea dos dois aplicativos. Se o instalador indicar substituição da 1033, cancelar.
2. Abrir Terminal Elite Engine Test. Verificar se o shell chega a RUNNING e exibe prompt. Executar `printf 'ELITE_OK\\n'`, `pwd` e `echo $$`; anotar saída e PID. O diretório deve ser privado do aplicativo de teste.
3. Digitar por IME texto com acentos e executar `printf 'ação\\n'`. Conferir Enter, Backspace, ESC, TAB e teclas auxiliares; testar CTRL+C em um `sleep 10`. Não assumir Unicode de largura dupla como implementado.
4. Criar uma segunda sessão, executar `echo $$` e `printf 'SESSAO_B\\n'`, alternar para a primeira e verificar PID e tela anteriores. Renomear e conferir a identidade da sessão.
5. Rotacionar a tela, voltar à orientação original e minimizar/retomar o aplicativo sem forçar parada. Verificar seleção, nomes, PID, tela e envio de entrada. Não confundir morte de processo Android com recriação de Activity.
6. Encerrar a segunda sessão pela confirmação e verificar que a primeira continua funcionando. Abrir sessões até o limite e confirmar rejeição sem travamento; fechar algumas e confirmar reaproveitamento das vagas. Encerrar todas explicitamente.
7. Registrar modelo do aparelho, versão Android, passos, saídas, capturas de tela sem dados pessoais, falhas e resultado por item. Se houver erro de PTY/JNI ou ART, registrar a mensagem exibida; não declarar sucesso por instalação isolada.

A ausência de execução em dispositivo impede homologação desta etapa. O ambiente Linux completo, permissões de arquivos, catálogo de pacotes e design integral não fazem parte deste APK de teste.
