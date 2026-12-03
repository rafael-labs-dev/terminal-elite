# Evidências de migração GitHub — 03/12/2026

- Fonte pública oficial: fcc4f25fd251d4b51e86af140790bb9c635ccaec, 346 arquivos, main remota verificada. Os 199 arquivos de código, recursos e receitas anteriores foram comparados byte a byte. Os registros privados integrais permanecem no snapshot 6019a7dd30a10ab51d9ea8fcba276d2668bfc50d (342 arquivos).
- CI público: https://github.com/rafael-labs-dev/terminal-elite/actions/runs/47033981473 — concluído com sucesso.
- CI privado com checkout do commit público exato: run 47034101295, commit do workflow 1973909320a0a73576620c3bab7510c7285d4970 — concluído com sucesso. Checkout oficial, hashes de insumos, CTest 11/11, SDK API35, bibliotecas nativas, 35 dependências AndroidX/Kotlin, 78 pacotes Debian e auditoria APK aprovados. Marcadores ELITE_OFFICIAL_PUBLIC_CHECKOUT_VERIFIED, DEBIAN_PTY_APK_OK e ELITE_DEBIAN_NO_LEGACY_BACKEND_OK confirmados.
- APK audit gerado no runner SHA256 2f5884b859187c4b13221dcb87b5c9ed2e4004cd5fcedc1fa4ccca5c60dc4843. Artefato privado 15686085872, 38.296.382 bytes, digest SHA256 2d7746fc1d1725828bd262943558c9a0a9e441452b453b6fbb4347cf5008feda; retenção de um dia. Assinatura descartável; não é uma release do produto.
- Preflight da chave permanente no ambiente privado original: run 46683822940, tentativa 2 concluída com sucesso, PASS permanent certificate and alias. Nenhum segredo transferido ao repositório público e nenhum APK novo assinado com a chave de produção.
- Build independente do servidor demonstrado com insumos pinados no GitHub privado. Distribuição pública autossuficiente de todos os insumos, fontes correspondentes, integração final de assinatura do código oficial, auditoria de backups históricos e homologação das etapas 14/15 continuam pendentes.
- Nenhuma exclusão local ou desinstalação realizada. Não remover laboratório nem dependências até todos os gates da migração serem comprovados. O desenvolvimento futuro deve usar o repositório público; os ensaios de build/assinatura permanecem em ambientes GitHub autorizados e o servidor é ponte.

## Auditoria complementar

- Snapshot privado: 342/342 arquivos locais, zero ausentes, extras ou divergentes. Comparação privada/pública: 230 idênticos, 110 modificados e 2 ausentes somente documentais, 7 novos.
- Preservação de 13 backups: 39 arquivos, manifests originais conferidos; arquivo tar.gz recuperado do GitHub e comparado byte a byte. Commit privado 980c1ad30524a7f67c59832b0989aa915c9a08e2; SHA256 38e4f1ba662a0687383645981df79103af977041531106ddd90592f0bfda2140.
- Referência visual original: 427/427 blobs idênticos no commit privado 1fb45f9d5fc429586ac186582ea76de96dcb0284.
- Execução privada original 46683822940 (preflight) confirmada com sucesso; sem assinatura de produção.
- Dois arquivos históricos de migração integral ainda locais, 5.673.258.592 bytes; revisão de conteúdo sensível e preservação segura pendentes. Arquivos menores conferidos por SHA256.
- CI público testa motor nativo; reconstrução privada gera APK audit usando rootfs e JNI extraídos dos dois APKs arquivados por hash, além dos demais insumos fixados. A rota pública integral e a assinatura oficial não foram homologadas.
- Nenhuma remoção ou desinstalação realizada.

## Inventário e recuperação histórica ampliada

- dependencia.md: 178 linhas, 23.864 bytes, cópia privada integralmente idêntica, SHA256 f30fad4439aa1c82229c9269dded36aab4133ec22dafcdb381696c1354680eb9.
- 44 itens adicionais de histórico preservados e recuperados byte a byte: commit privado f1f38be89e3e5f1406af2e33b6ab73492ca247b3, SHA256 7b659ee016a08886adbe44e8335eba3a22690c3a58e76e54ae779e6aebbb3e18. Excluídos do pacote caches Python e bundle ainda não revisado; originais locais preservados.
- Base antiga 5a6d1c1eb868795dce83a6c269387b9f82d21805 de dois checkouts de receitas confirmada no upstream oficial.
- Checkpoint 8057cbc2b1c1012a786182120970a1e3740c2b5d: seis blobs exclusivos revisados por heurística; push direto falhou por falta do Git LFS. Bundle incremental preservado no commit privado b06bf9f260c7476030b13ba4d58f8b4e07ac5bae, SHA256 81478261a41eb3a886feeb047a77e08059b1307b7439d920567eb86c979c5e68, recuperado e aprovado por git bundle verify; base remota 44bfcc194ca3affba3907b4d96798c98670e8173.
- Rootfs OCI original local confere com o digest do manifesto de origem 48fb00926fe468d83ca04ee6775f36350d17e0f328dfcb03aadb5de0c52ae3f6; digest distinto do rootfs incorporado no APK. Não confundir os dois.
- Nenhuma desinstalação ou remoção de dados existentes realizada.


## Compilação pública e auditoria complementar dos dois repositórios

- Commit de build b54760cb9be9847289506e0c7f611328e57d5fad, execução 47038740031: quatro jobs aprovados; ELITE_PUBLIC_SOURCE_ONLY_APK_AUDIT_OK. APK SHA256 a7bb456d6e8c2e0de47568154c46ce815f5a826ebbe8e9143345c97d5f19983e. Rootfs f4174763674745d5aa978ea067da5da0c9d9bf0d9e780f3a5d12d6379f99de0a, JNI candidata 108f71f374e9aca1a8f5f652020a38d07f38f83c609c235f3b216af267d233b0, 11 exportações, 83 insumos, 78 pacotes Debian. Teste do motor 47038739601: 11/11.
- Erros intermediários de localização do SDK Manager e HTTP 429 corrigidos no CI; execuções posteriores aprovadas. Candidatos recompilados não são os binários aprovados anteriormente. Não há instalação Android, atualização de produção ou assinatura permanente no ensaio público.
- Snapshot privado 6019a7d: 342/342 blobs locais iguais. Árvore pública b54760c: 350 blobs, duas imagens históricas mantidas no privado, alterações de build deliberadas em dois scripts, documentação e novas receitas.
- Arquivos privados recuperados: 39 backups e 44 itens históricos conferidos por SHA256; bundle incremental preservado; manifesto de recuperação com 107 entradas. 12 commits de dois bundles antigos encontrados e fixados em branches privadas. Manifesto privado 0eb1ffc320a1c83af2a683853e321fe9177c31d7, SHA256 87c73ca33b703be12e7337e0c18ebcfacb7a21c0ed6aca2ef5c37b277702a914. Os bundles completos originais não foram enviados como arquivos; seus commits estão no remoto.
- 535 logs textuais preservados e recuperados byte a byte; 26 arquivos binários excluídos do pacote para revisão. Commit privado 87d32278b7df28fd3a2ca0f627cf4c4bb7a5db72; SHA256 b998b8804560e17c7986aec835fff4e287a6ecc891e3c9c83913667671a27e0e. Varredura de credenciais heurística, não garantia absoluta.
- dependencia.md: 178 linhas, 23.864 bytes, SHA256 f30fad4439aa1c82229c9269dded36aab4133ec22dafcdb381696c1354680eb9, cópia privada idêntica. Nenhuma instalação/atualização dpkg observada nos logs disponíveis de 01 a 03/12. Ferramentas preexistentes e projetos vizinhos devem ser preservados.
- Espaço alocado estimado por medições de diretório: builds 18.598.492.160 bytes, migração 11.827.969.024, toolchains 4.894.938.624, repos 80.070.656, artifacts 10.086.912, logs 24.578.048, caches/tmp/bin 33.280. Total estimado 35.436.168.704 bytes, não é espaço efetivamente recuperado. Quatro temporários externos exigem revisão. ADB mantém cwd no laboratório; não parar ou apagar sem validação/consentimento.
- Preflight permanente 46683822940 aprovado no repositório privado original; nenhum segredo nos dois repositórios de migração, chave local fora da árvore de limpeza. Integração da assinatura oficial do novo código não demonstrada. Arquivos históricos integrais (5.673.258.592 bytes comprimidos) ainda não integralmente arquivados ou classificados como reproduzíveis. Nenhuma exclusão/desinstalação, autorização de limpeza ainda não solicitada por gates pendentes.
