# Manifestos de insumos de compilação

Estes JSONs são dados técnicos operacionais e não registros de auditoria:

- debian-security-debs.json: versões, arquitetura, tamanho e SHA-256 dos pacotes Debian de segurança incorporados.
- debian-security-sources.json: repositório, metadados de procedência e hashes das fontes correspondentes.
- workmanager-dependencias.json: dependências AndroidX e bibliotecas transitivas, URLs, hashes, tamanhos e licenças.

Os scripts de obtenção, preparação, montagem e auditoria consomem diretamente estes arquivos. Alterações devem manter as verificações de integridade e procedência.
