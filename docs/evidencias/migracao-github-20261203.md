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
