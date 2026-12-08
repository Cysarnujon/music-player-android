# Estado Atual — Nexus Music

- Repositório: Cysarnujon/music-player-android
- Branch principal: main
- Último SHA observado: 25685a8a9cb01ac5624b3625269fa480f15a024b
- Último CI validado: Build Nexus Music APK, run 48181509057 — SUCCESS
- Evidência: testes unitários e assembleDebug passaram; artifact Nexus-Music-APK-debug enviado (7.045.729 bytes).
- Atualização: 2026-12-08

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

## Próxima ação
Auditar o desempenho da biblioteca grande e o estado real das funções pendentes, comparando o código e os testes atuais com a fila de requisitos; criar benchmarks reproduzíveis antes de mudanças.
