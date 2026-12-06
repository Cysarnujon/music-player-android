# Nexus Cloud — arquitetura inicial

## Objetivo
Conectar Google Drive, OneDrive, Dropbox e MEGA ao Nexus Music sem misturar arquivos remotos com a biblioteca local.

## Estrutura preparada
- `CloudProviderId`: identificadores estáveis dos quatro serviços.
- `CloudAccount`: metadados da conta conectada.
- `CloudFile` e `CloudFilePage`: modelo comum de arquivos e paginação.
- `CloudPlaybackSource`: diferencia URL reproduzível de arquivo que exige download temporário.
- `CloudProvider`: contrato que cada integração implementará.
- `CloudAccountStore`: limite de persistência de contas, separado do armazenamento de tokens.

## Regras de implementação
1. Cada serviço terá implementação isolada do contrato `CloudProvider`.
2. A biblioteca local continuará independente e funcionando sem internet.
3. Listagens devem ser paginadas; não carregar a nuvem inteira na memória.
4. Tokens OAuth nunca serão gravados em texto puro. A camada segura de credenciais será definida antes de habilitar conexões reais.
5. O player tentará streaming quando o provedor oferecer uma fonte compatível; caso contrário, usará download/cache temporário.
6. Desconectar uma conta deve remover suas credenciais e metadados locais.

## Etapas seguintes
1. Implementar armazenamento seguro de contas e credenciais.
2. Integrar Google Drive e validar listagem, busca, streaming e cache.
3. Integrar OneDrive.
4. Integrar Dropbox.
5. Integrar MEGA.
6. Unificar pesquisa, downloads offline, sincronização e testes em aparelhos.

## Situação
Esta etapa contém somente contratos e documentação. Nenhum login, token, arquivo remoto ou permissão adicional foi ativado.
