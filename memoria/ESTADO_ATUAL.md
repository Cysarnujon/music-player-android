# Estado Atual — Nexus Music

- Repositório: Cysarnujon/music-player-android
- Branch principal: main
- Último SHA observado: 90e0d7b31ab5e57ef7085753d48a29cc856ec687 (branch feat/fase1-performance; main em 939f71c)
- Último CI validado: Build Nexus Music APK, run 48703933657 — SUCCESS (branch feat/fase1-performance, workflow disparado manualmente)
- Evidência: testes unitários (`testDebugUnitTest`) e `assembleDebug` passaram no run 48703933657.
- Atualização: 2026-12-10

## Objetivo
Player Android moderno, leve e confiável, capaz de lidar com biblioteca local próxima de 12 mil músicas sem travamentos, lentidão de pesquisa ou rolagem.

## Diretrizes do usuário
- Design minimalista e moderno, linhas finas, preservar organização da tela inicial já aprovada.
- Carregamento progressivo e pesquisa com debounce; resultados agrupados por artista/álbum/gênero/ano e lista de músicas.
- Seleção de artista abre suas músicas; seleção de faixa posiciona a lista; destacar faixa atual.
- Remover abas inferiores Biblioteca, Playlist e Pastas conforme decisões anteriores; manter acessos pertinentes na lateral/cartões.
- Fila e equalizador acessíveis pela lateral; botão de fila no player.
- Preservar configurações de aleatório/repetição/destaque já definidas.
- Fontes online removidas por instabilidade; não reintroduzir sem evidência e autorização.
- Integrações de nuvem OAuth ficaram pausadas.

## Estado confirmado
- Commit mais recente observado: 25685a8a9cb01ac5624b3625269fa480f15a024b (“Align crossfade duration with remaining track time”).
- Actions run 47731307920: success.
- Workflow executa testes unitários e assembleDebug, depois publica artifact APK debug.
- Crossfade e AutoEQ têm histórico recente de implementação/testes; não presumir que recursos pendentes estejam concluídos sem auditoria de código.
- Recursos que já foram apontados como pendentes em conversas anteriores: downloads offline por servidor e AutoEQ/Dolby Atmos completo; confirmar estado atual antes de planejar.

## Restrições
- Preservar dados, playlists, metadados, banco, fila e comportamento do player.
- Priorizar consumo baixo de RAM/CPU e desempenho em bibliotecas grandes.
- Não adicionar fontes online instáveis ou OAuth sem confirmação.

## Fase 1 de desempenho — implementada e validada no CI (aguarda aparelho)

Auditoria estática do caminho de biblioteca grande (~12 mil faixas) concluída e correções aplicadas na branch `feat/fase1-performance`, sem migração de esquema nem perda de dados:

- Playlists e exportação M3U: lookup `id -> MusicTrack` em mapa (`remember`) em vez de `firstOrNull` por item dentro da composição.
- Busca e contagens da Home/Coleção: strings de busca, contagens distintas (passada única) e agrupamentos de busca (`unifiedSearchGroups`) calculados em `Dispatchers.Default`, fora da composição; mapas de grupo construídos uma vez por snapshot da biblioteca.
- Sincronização: o `replaceAll` no Room é pulado quando o scan do MediaStore é idêntico ao cache; gêneros persistidos são reaproveitados quando toda faixa já tem gênero conhecido no cache (evita o N+1 por gênero nas aberturas seguintes). A busca completa de gêneros continua no cache frio, com faixas novas/sem gênero e no "Atualizar coleção" manual (`forceGenreRefresh`).
- Histórico: leitura/gravação do JSON fora da thread principal (`recordAndGet` em IO, serializado por `Mutex`), sem parse + reescrita a cada troca de faixa na UI.
- Capas: miniaturas de lista decodificadas a 128px (player mantém 256px; a chave de cache inclui o tamanho) e cache LRU dimensionado a 1/8 da heap (8–64 MB) em vez de 8 MB fixos.

Validação: GitHub Actions run 48703933657 na branch `feat/fase1-performance` (código no SHA 90e0d7b31ab5e57ef7085753d48a29cc856ec687) concluído com sucesso, com `testDebugUnitTest` e `assembleDebug` passando. Resta a validação no aparelho real (abertura, busca, rolagem, play/troca). Itens estruturais da Fase 2 (UI 100% em paging, fila em janela em vez da biblioteca inteira na MediaSession, sincronização incremental por diff e busca FTS) seguem na fila.

## Próxima ação
Validar a Fase 1 no CI e no aparelho; depois auditar o estado real das funções pendentes (NM-002/NM-003), comparando código e testes atuais com a fila de requisitos.
