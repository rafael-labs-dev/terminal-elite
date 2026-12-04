<p align="center">
  <img src=".github/media/banner.jpg" alt="Terminal Elite — ambiente Linux no Android, Debian, APT/DPKG e SSH/SFTP" width="100%">
</p>

<h1 align="center">Terminal Elite</h1>
<p align="center"><strong>Linux no Android. Seu ambiente, suas sessões, seu terminal.</strong></p>

<p align="center">
  <img src=".github/media/plataforma.svg" alt="Android 10 ou superior, ARM64">
  <a href="LICENSE"><img src=".github/media/licenca.svg" alt="Licença GPL-3.0"></a>
  <a href="https://github.com/rafael-labs-dev/terminal-elite/releases"><img src=".github/media/versao.svg" alt="Versão estável oficial"></a>
  <a href="https://github.com/rafael-labs-dev/terminal-elite/releases"><img src=".github/media/downloads.svg" alt="Downloads oficiais do APK"></a>
</p>

<p align="center">
  <a href="https://github.com/rafael-labs-dev/terminal-elite/releases"><img src=".github/media/baixar.svg" width="300" alt="Consultar downloads oficiais"></a>
</p>
<p align="center"><strong>Distribuição oficial pelo GitHub Releases.</strong> Consulte o indicador de versão e a página de Releases para saber se há um APK estável disponível.</p>

<p align="center"><a href="#recursos">Recursos</a> · <a href="#interface">Interface</a> · <a href="#compatibilidade">Compatibilidade</a> · <a href="#instalação-e-atualização">Instalação</a> · <a href="#suporte-e-licença">Suporte</a></p>

O Terminal Elite é um terminal de código aberto para Android, com ambiente Debian 13.8 (Trixie), Bash e identidade visual Black Neon. Ele reúne ferramentas Linux e uma interface projetada para facilitar o trabalho no celular, sem exigir root do Android nem a instalação do Termux.

## Recursos

| | |
| :--- | :--- |
| **Ambiente Linux** | Debian ARM64, Bash, APT e DPKG, com ferramentas dos repositórios oficiais. |
| **Sessões independentes** | Crie, renomeie, alterne e encerre sessões de terminal. |
| **Gerenciador de pacotes** | Consulte e gerencie pacotes e suas dependências. |
| **SSH/SFTP** | Recursos de conexão remota e transferência de arquivos. |
| **Teclado e armazenamento** | Teclas auxiliares de terminal e acesso às pastas autorizadas pelo Android. |
| **Notificação persistente** | Consulte sessões ativas e acesse os controles do terminal na notificação. |
| **Atualizações e novidades** | Central integrada para consultar versões e novidades oficiais. |

## Interface

<p align="center">
  <a href=".github/media/terminal.jpg"><img src=".github/media/terminal.jpg" width="45%" alt="Captura real: terminal Debian e teclado auxiliar"></a>
  <a href=".github/media/menu.jpg"><img src=".github/media/menu.jpg" width="45%" alt="Captura real: menu lateral, sessões e funcionalidades"></a>
</p>
<p align="center"><strong>Terminal principal · Menu lateral</strong></p>
<p align="center">
  <a href=".github/media/notificacao.jpg"><img src=".github/media/notificacao.jpg" width="600" alt="Captura real: notificação persistente com sessão ativa e controles"></a>
</p>
<p align="center"><strong>Notificação persistente</strong></p>

<details>
<summary>Ver apresentação animada da interface</summary>
<p align="center"><img src=".github/media/interface.gif" width="300" alt="Sequência animada de três capturas reais: terminal, menu e notificação"></p>
<p>Sequência de capturas reais da interface atual; não é uma gravação de interação. A aparência pode variar entre versões e dispositivos.</p>
</details>

## Compatibilidade

| Requisito | Informação |
| :--- | :--- |
| Sistema | Android 10 (API 29) ou superior, conforme compatibilidade do aparelho |
| Arquitetura | ARM64 / AArch64 |
| Ambiente | Debian 13.8 (Trixie), glibc, Bash e PRoot |
| Rede | Necessária para obter pacotes, conexões remotas e consultar atualizações |
| Permissões | Gerenciadas pelo Android; não exige root do aparelho |

A compatibilidade depende da versão do Android e dos recursos do dispositivo. Nem todos os aparelhos ou operações Linux têm suporte garantido.

## Instalação e atualização

Quando houver uma versão estável disponível, obtenha o APK exclusivamente na página oficial de [Releases](https://github.com/rafael-labs-dev/terminal-elite/releases).

1. Confira os requisitos e as notas da versão.
2. Verifique a integridade do APK pelo SHA-256 fornecido com a Release.
3. Abra o APK e siga a confirmação do instalador do Android.
4. Para atualizar, preserve os dados e utilize a central **Atualizações e novidades** ou uma versão oficial compatível. Não desinstale o aplicativo para atualizar.

<details>
<summary>Como verificar a integridade de um APK oficial?</summary>

O arquivo <code>SHA256SUMS.txt</code> acompanhará a distribuição oficial. No Linux, execute:

```sh
sha256sum -c SHA256SUMS.txt
```

Compare apenas com o checksum da Release correspondente. Um hash confirma integridade, mas não substitui a verificação da assinatura digital permanente pelo Android.

</details>

<details>
<summary>Segurança e permissões</summary>

O ambiente Debian utiliza PRoot sobre o kernel Android. O usuário root dentro do ambiente convidado não equivale a acesso root ao aparelho. PRoot não é uma barreira de segurança adicional.

Conceda somente as permissões necessárias, utilize redes confiáveis e habilite o servidor SSH apenas quando precisar. Proteja as credenciais e não compartilhe chaves privadas. Preserve os arquivos pessoais durante atualizações.

</details>

## Suporte e licença

- [Releases oficiais](https://github.com/rafael-labs-dev/terminal-elite/releases) — downloads e notas de versão quando disponíveis.
- [Issues](https://github.com/rafael-labs-dev/terminal-elite/issues) — relatar erros e sugerir melhorias.
- [Contribuir e compilar](CONTRIBUTING.md) — instruções técnicas para colaboradores.
- [Licença GPL-3.0](LICENSE) e [avisos de terceiros](android/product/assets/licencas/AVISOS.txt).

<p align="center"><sub>Terminal Elite · Black Neon · Software de código aberto</sub></p>
