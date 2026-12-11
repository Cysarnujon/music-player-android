# Fila de Execução — Nexus Music

## NM-001 — Auditoria de desempenho da biblioteca grande
- Estado: EM ANDAMENTO — Fase 1 implementada na branch `feat/fase1-performance` (sem migração de esquema), CI verde no run 48703933657; aguarda validação no aparelho.
- Verificar carregamento, busca, debounce, rolagem, agrupamentos e consultas para biblioteca de aproximadamente 12 mil músicas.
- Critério: identificar gargalos com medições reproduzíveis; preservar banco e dados.
- Fase 2 (estrutural): UI 100% em paging (grupos via SQL), fila em janela no MediaSession, sincronização incremental por diff de ids e busca com FTS.

## NM-002 — Auditoria de requisitos do player
- Estado: PENDENTE
- Verificar fila, equalizador, destaque da faixa atual, shuffle/repeat, crossfade e comportamento de parar após a faixa.
- Distinguir recursos funcionais, parciais e ausentes.

## NM-003 — Verificar recursos avançados pendentes
- Estado: PENDENTE
- Avaliar downloads offline de servidor, AutoEQ e áudio espacial/Dolby Atmos sem prometer suporte que o dispositivo/API não oferece.
- Pesquisar implementações e licenças antes de integrar.

## NM-004 — Regressão e distribuição
- Estado: PENDENTE
- Testes unitários, assembleDebug e validação no aparelho real para funções que dependam de Android/áudio.
- Registrar run ID e SHA exatos.
