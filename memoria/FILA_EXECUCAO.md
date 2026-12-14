# Fila de Execução — Nexus Music

> Atualizado em 2026-12-14 (branch local `feat/editor-novo@4ee3d064f8c298873370476c60b58b5bad20ce53`, commit local não enviado; PR #2 aberto como baseline a validar). **NM-004 PASS local em `d4748c9`** com JDK 17 + Android SDK 35 fora do repositório (ambiente temporário desta máquina, variáveis só no processo — não é instrução permanente do projeto): `testDebugUnitTest` 41 testes/0 falhas + `assembleDebug` BUILD SUCCESSFUL (APK gerado); `lintDebug` forçado após `clean` PASS em `4ee3d06` (29 tasks, relatório novo; baseline filtra 96 errors/20 warnings); `lintDebug` não rerodado na 3ª fatia/diff atual. Nada abaixo declara recurso pronto sem evidência de aparelho — **não houve validação em aparelho/emulador**.

## NM-001 — Auditoria de desempenho da biblioteca grande
- Estado: EM ANDAMENTO — Fases 1 e 2 (2a/2b) implementadas na branch `feat/fase2-performance` (sem migração de esquema), CI verde nos runs 48703933657, 48966828981 e 48967294455; baseline local NM-004 PASS em `d4748c9` (ver NM-004); aguarda validação no aparelho. Próximo passo executável: medir no aparelho (abertura, busca, rolagem, play/troca em biblioteca ~12 mil faixas).
- Verificar carregamento, busca, debounce, rolagem, agrupamentos e consultas para biblioteca de aproximadamente 12 mil músicas.
- Critério: identificar gargalos com medições reproduzíveis; preservar banco e dados.
- Fase 2 entregue: fila em janela (±250 faixas) no MediaSession, sincronização incremental por diff de ids, contagens/grupos de busca via SQL e listas de grupos + detalhe de grupo paginados via SQL.
- Resta busca FTS: adiada de propósito — exige migração de esquema do Room que precisa de teste em aparelho sobre banco real antes do merge (ver `ESTADO_ATUAL.md`).

## NM-002 — Auditoria de requisitos do player
- Estado: PENDENTE (correção parcial aplicada) — baseline NM-004 concluída localmente (`d4748c9`); auditoria pode iniciar (estática/build ok; confirmação funcional exige aparelho). Navegação real já mapeada na fatia de 2026-12-14 (ver `ESTADO_ATUAL.md`): barra inferior só "Início", restante no drawer; Biblioteca já tem chips internos.
- Verificar fila, equalizador, destaque da faixa atual, shuffle/repeat, crossfade e comportamento de parar após a faixa.
- Distinguir recursos funcionais, parciais e ausentes. Parciais já registrados em `ESTADO_ATUAL.md` para confirmar (não presumir corrigidos): EQ/Virtualizer valendo só com a tela aberta; salvar tag da faixa que está tocando simultaneamente não bloqueado; busca da Biblioteca tocando a lista completa em vez da filtrada.
- Nota da Fase 2: a timeline do player agora é uma janela deslizante (±250 faixas ao redor da atual) sobre a fila lógica completa; validar no aparelho avanço automático, próxima/anterior, repetir tudo/um e crossfade nas bordas da janela e no fim da fila (ver NM-001).
- Correção parcial aplicada (2026-12-14, diff combinado): busca unificada e categoria Músicas agora tocam a partir da lista filtrada visível (`displayTracks.ifEmpty { tracks }`, com fallback para a biblioteca completa). A auditoria completa do player continua pendente — NM-002 **não** concluída. `lintDebug` não rerodado neste diff combinado; sem validação em aparelho/emulador.

## NM-003 — Verificar recursos avançados pendentes
- Estado: PENDENTE
- Avaliar downloads offline de servidor, AutoEQ e áudio espacial/Dolby Atmos sem prometer suporte que o dispositivo/API não oferece.
- Pesquisar implementações e licenças antes de integrar.
- Nuvem/OAuth seguem **pausados** por regra do projeto: `cloud/` + `docs/NEXUS_CLOUD_ARCHITECTURE.md` são só contratos (nenhum login/token ativo) e fontes online instáveis não devem ser reintroduzidas sem evidência e autorização. As telas/arquivos existentes (servidores, downloads, AutoEQ, áudio espacial) precisam de auditoria um a um antes de qualquer promessa de suporte.

## NM-004 — Regressão e distribuição
- Estado: **PASS local em `d4748c9f534498e1c9634ada2ee0e18fcb7866d5`** (2026-12-14) — com JDK 17 + Android SDK 35 localizados fora do repositório em pasta temporária de ferramentas desta máquina (variáveis de ambiente só no processo; `local.properties` segue gitignored e não commitado; o padrão permanente do projeto é JDK 17 + SDK 35): `.\gradlew.bat testDebugUnitTest assembleDebug --console=plain` → BUILD SUCCESSFUL, 41 testes unitários, 0 falhas/erros; APK debug gerado em `app/build/outputs/apk/debug/app-debug.apk`. `lintDebug` forçado após `clean` **PASS em `4ee3d06`** (29 tasks executadas, relatório novo, 0 errors/warnings fora do baseline; 96 errors/20 warnings legados filtrados — substitui o UP-TO-DATE anterior). Revalidação após a padronização do menu por faixa (fatia seguinte, sem commit ainda): mesmos comandos BUILD SUCCESSFUL (41/0, APK regenerado). Terceira fatia (sem commit): acesso ao Equalizador pelo overflow do player completo reusando o destino existente; `lintDebug` não reexecutado nesta terceira fatia (só no SHA anterior) — ver `ESTADO_ATUAL.md`.
- Testes unitários, assembleDebug e validação no aparelho real para funções que dependam de Android/áudio. **Pendente: validação em aparelho/emulador** (não executada).
- Registrar run ID e SHA exatos (CI da branch e o build local acima). Runs de CI seguem registrados em `ESTADO_ATUAL.md`; não reutilizar como evidência de SHA futuro sem reexecução.
