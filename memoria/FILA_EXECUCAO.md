# Fila de Execução — Nexus Music

## NM-001 — Auditoria de desempenho da biblioteca grande
- Estado: EM ANDAMENTO — Fases 1 e 2 (2a/2b) implementadas na branch `feat/fase2-performance` (sem migração de esquema), CI verde nos runs 48703933657, 48966828981 e 48967294455; aguarda validação no aparelho.
- Verificar carregamento, busca, debounce, rolagem, agrupamentos e consultas para biblioteca de aproximadamente 12 mil músicas.
- Critério: identificar gargalos com medições reproduzíveis; preservar banco e dados.
- Fase 2 entregue: fila em janela (±250 faixas) no MediaSession, sincronização incremental por diff de ids, contagens/grupos de busca via SQL e listas de grupos + detalhe de grupo paginados via SQL.
- Resta busca FTS: adiada de propósito — exige migração de esquema do Room que precisa de teste em aparelho sobre banco real antes do merge (ver `ESTADO_ATUAL.md`).

## NM-002 — Auditoria de requisitos do player
- Estado: PENDENTE
- Verificar fila, equalizador, destaque da faixa atual, shuffle/repeat, crossfade e comportamento de parar após a faixa.
- Distinguir recursos funcionais, parciais e ausentes.
- Nota da Fase 2: a timeline do player agora é uma janela deslizante (±250 faixas ao redor da atual) sobre a fila lógica completa; validar no aparelho avanço automático, próxima/anterior, repetir tudo/um e crossfade nas bordas da janela e no fim da fila (ver NM-001).

## NM-003 — Verificar recursos avançados pendentes
- Estado: PENDENTE
- Avaliar downloads offline de servidor, AutoEQ e áudio espacial/Dolby Atmos sem prometer suporte que o dispositivo/API não oferece.
- Pesquisar implementações e licenças antes de integrar.

## NM-004 — Regressão e distribuição
- Estado: PENDENTE
- Testes unitários, assembleDebug e validação no aparelho real para funções que dependam de Android/áudio.
- Registrar run ID e SHA exatos.
