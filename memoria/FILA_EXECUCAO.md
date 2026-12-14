# Fila de Execução — Nexus Music

> Atualizado em 2026-12-14 (fatia baseline/documentação, branch local `feat/editor-novo@129eff6`, PR #2 aberto como baseline a validar). Baseline local desta sessão **bloqueada por ambiente**: sem JDK/Android SDK nesta máquina (`gradlew.bat` → "JAVA_HOME is not set...", exit 9009), nenhum teste/build rodou localmente — os "CI verde" abaixo são runs históricos registrados em `ESTADO_ATUAL.md`, não revalidação do SHA atual. Nada abaixo declara recurso pronto sem evidência de aparelho.

## NM-001 — Auditoria de desempenho da biblioteca grande
- Estado: EM ANDAMENTO — Fases 1 e 2 (2a/2b) implementadas na branch `feat/fase2-performance` (sem migração de esquema), CI verde nos runs 48703933657, 48966828981 e 48967294455; aguarda validação no aparelho. Próximo passo executável: instalar JDK 17 + SDK 35, rodar `testDebugUnitTest`/`assembleDebug` localmente sobre o SHA atual, depois medir no aparelho (abertura, busca, rolagem, play/troca em biblioteca ~12 mil faixas).
- Verificar carregamento, busca, debounce, rolagem, agrupamentos e consultas para biblioteca de aproximadamente 12 mil músicas.
- Critério: identificar gargalos com medições reproduzíveis; preservar banco e dados.
- Fase 2 entregue: fila em janela (±250 faixas) no MediaSession, sincronização incremental por diff de ids, contagens/grupos de busca via SQL e listas de grupos + detalhe de grupo paginados via SQL.
- Resta busca FTS: adiada de propósito — exige migração de esquema do Room que precisa de teste em aparelho sobre banco real antes do merge (ver `ESTADO_ATUAL.md`).

## NM-002 — Auditoria de requisitos do player
- Estado: PENDENTE — iniciar após a baseline de ambiente/build da NM-004 sobre o SHA atual (sem JDK local, a auditoria fica só estática/CI).
- Verificar fila, equalizador, destaque da faixa atual, shuffle/repeat, crossfade e comportamento de parar após a faixa.
- Distinguir recursos funcionais, parciais e ausentes. Parciais já registrados em `ESTADO_ATUAL.md` para confirmar (não presumir corrigidos): EQ/Virtualizer valendo só com a tela aberta; salvar tag da faixa que está tocando simultaneamente não bloqueado; busca da Biblioteca tocando a lista completa em vez da filtrada.
- Nota da Fase 2: a timeline do player agora é uma janela deslizante (±250 faixas ao redor da atual) sobre a fila lógica completa; validar no aparelho avanço automático, próxima/anterior, repetir tudo/um e crossfade nas bordas da janela e no fim da fila (ver NM-001).

## NM-003 — Verificar recursos avançados pendentes
- Estado: PENDENTE
- Avaliar downloads offline de servidor, AutoEQ e áudio espacial/Dolby Atmos sem prometer suporte que o dispositivo/API não oferece.
- Pesquisar implementações e licenças antes de integrar.
- Nuvem/OAuth seguem **pausados** por regra do projeto: `cloud/` + `docs/NEXUS_CLOUD_ARCHITECTURE.md` são só contratos (nenhum login/token ativo) e fontes online instáveis não devem ser reintroduzidas sem evidência e autorização. As telas/arquivos existentes (servidores, downloads, AutoEQ, áudio espacial) precisam de auditoria um a um antes de qualquer promessa de suporte.

## NM-004 — Regressão e distribuição
- Estado: EM ANDAMENTO (baseline tentada em 2026-12-14, bloqueada por ambiente) — nesta máquina faltam JDK 17 e Android SDK (`JAVA_HOME`/`ANDROID_HOME` vazios, sem `java` no PATH), então `gradlew.bat testDebugUnitTest` e `assembleDebug` pararam no wrapper antes do Gradle. Instalar JDK 17 + SDK 35 é o primeiro passo desta fila.
- Testes unitários, assembleDebug e validação no aparelho real para funções que dependam de Android/áudio.
- Registrar run ID e SHA exatos (CI da branch e, quando houver, build local). Runs históricos de CI seguem registrados em `ESTADO_ATUAL.md`; não reutilizar como evidência do SHA atual sem reexecução.
