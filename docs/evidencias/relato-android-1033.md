# Relato do proprietário — versão 1033

Data: 01/12/2026. Evidência fornecida pelo proprietário em conversa; não é uma sessão remota nem um teste independente conduzido pelo agente.

- Prompt Terminal Elite no diretório home.
- node -v retornou "-sh: 6: node: not found". Não determina se o executável está ausente ou fora do PATH.
- O proprietário relata que pkg não funciona. Não forneceu a mensagem de erro exata; causa ainda não diagnosticada.
- apt-cache policy mostrou banco dpkg em /data/data/com.terminal.elite/files/usr/var/lib/dpkg/status, prioridade 100, e origem https://packages-cf.termux.dev/apt/termux-main stable/main aarch64, prioridade 500.
- cat "$PREFIX/etc/apt/sources.list" mostrou a origem acima ativa e https://packages.termux.dev/apt/termux-main/ comentada.
- Não há evidência de apt upgrade concluído nem de instalação de novos pacotes. Não executar atualizações por fonte incompatível.

Requisito: catálogo independente tão amplo quanto a viabilidade técnica e licenças permitirem. Manter conjunto essencial leve e ferramentas opcionais instaláveis. Priorizar pkg, apt, dpkg, shell, Node.js/NPM, Python, Git, OpenSSH, compiladores, editores e ferramentas de rede. Não anunciar disponibilidade antes dos testes reais. Cada receita deve ter fonte, versão/hash, licenças, dependências, testes, arquitetura e política de atualização; publicação requer índices assinados e compatibilidade comprovada.

O proprietário deseja conexão direta ao terminal perto da homologação final, para executar testes de comandos. Não configurar acesso remoto ao aparelho sem autorização operacional e canal seguro na ocasião. Validações de host e Android intermediárias continuam obrigatórias. No teste final, usar ambiente isolado para instalação/atualização/remoção, verificar pkg/apt/dpkg, node/npm, git, python, ssh, armazenamento, sessões e regressões, sem alterar dados pessoais ou usar o repositório incompatível. Registrar resultados, código de saída e limitações.
