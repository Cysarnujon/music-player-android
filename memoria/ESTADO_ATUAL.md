# Estado Atual — Nexus Music

- Repositório: Cysarnujon/music-player-android
- Branch principal: main
- Último SHA observado: b04e1923fa03d2a3049807d7e0f9c5a767d5715e (branch feat/editor-novo, consolidada em feat/organizador-ia/PR #2; main em 939f71c)
- Último CI validado: Build Nexus Music APK, run 49016216218 — SUCCESS (branch feat/editor-novo, workflow disparado manualmente)
- Evidência: testes unitários (`testDebugUnitTest`) e `assembleDebug` passaram nos runs 48703933657 (Fase 1), 48966828981 (Fase 2a), 48967294455 (Fase 2b), 48968922707 (design), 48971614045 (navegação/busca), 48972481349 (restauração — APK fechou ao abrir), 48973832042 (blindagem — também fechou), 48974605850 (efeito removido), 48978549808 (listSaver), 48981581084 (Premium-1), 48985411269 (Editor biblioteca+Deezer/iTunes), 48988123123 (gênero por artista), 48989505998 (correções do Editor), 48991113231 (Home mista), 48993380229 (mixes), 48994011329 (organizador), 48995798122 (permissão de escrita), 48996976421 (sniff + gênero p/ todos), 48998928804 (IA sob demanda), 49001374733 (fluxo único), 49003470615 (refresh forçado de gênero), 49008943025 (editor novo), 49010312827 (padrão Gemini), 49011586752 (IA em lote separada), 49014645140 (write-back robusto) e 49016216218 (retry de formato).
- Atualização: 2026-12-12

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

Validação: GitHub Actions run 48703933657 na branch `feat/fase1-performance` (código no SHA 90e0d7b31ab5e57ef7085753d48a29cc856ec687) concluído com sucesso, com `testDebugUnitTest` e `assembleDebug` passando. Resta a validação no aparelho real (abertura, busca, rolagem, play/troca). A Fase 2 estrutural está descrita na seção seguinte.

## Fase 2 de desempenho — 2a/2b validadas no CI (aguarda aparelho)

Branch `feat/fase2-performance` (empilhada sobre a Fase 1; a branch contém os commits das duas fases — mesclar esta branch diretamente ou respeitar a ordem Fase 1 → Fase 2):

- Fila em janela (2a): o player recebe no máximo 501 faixas (±250 ao redor da atual) em vez da biblioteca inteira como `MediaItem`s a cada toque; a janela desliza perto das bordas no listener de transição, e próxima/anterior nas bordas deslizam a janela antes de tocar. A fila lógica completa continua na tela de fila; o crossfade passa a copiar apenas a janela. Limites em `queueWindowBounds` (PlaybackQueue.kt), com testes.
- Sincronização incremental (2a): `LocalMusicRepository` aplica o diff de `planMusicLibraryDiff` (deleta ids removidos, upsert apenas novos/alterados, em transação) em vez de reescrever a tabela inteira; testes em `MusicLibraryDiffTest`.
- SQL na Home e na busca (2a): contagens distintas via `COUNT(DISTINCT ...)` e grupos da busca unificada via `GROUP BY` no Room.
- Grupos paginados (2b): listas de Álbuns/Artistas/Gêneros/Ano/Pastas e faixas dentro de um grupo vêm de `PagingSource`s SQL (anos em ordem numérica decrescente, como antes); tocar a partir do detalhe de um grupo usa a lista completa do grupo, resolvida uma vez por toque (`tracksOfGroup`). O detalhe por artista passou a casamento exato, consistente com a consulta SQL (antes era `contains`).
- Validação CI: runs 48966828981 (2a, código `1f45787`) e 48967294455 (2b, código `72452e69832eb8c17b3e71bc14a0f80ed0eaa507`) com sucesso.

Pendente de propósito — busca FTS: exige bump de versão do Room com migração (tabela virtual + triggers + rebuild). Sem aparelho/emulador para validar a migração sobre um banco real de ~12 mil faixas, o risco de crash na atualização é alto; implementar somente com teste de migração em aparelho antes do merge. A busca atual (LIKE paginado no Room) permanece.

## Design — refino minimalista de linhas finas (aguarda aparelho)

Branch `feat/design-minimalista` (empilhada sobre a Fase 2), somente visual, sem mudança de comportamento ou de organização das telas:

- Cards e linhas das telas principais (Início, Biblioteca, Playlists, Fila, grupos) trocam o fundo preenchido `SurfaceDark` por transparente com borda fina de 1dp (`Hairline`); dados e lógica das Fases 1–2 intactos.
- Fundos sólidos verde-escuros (`0xFF293322`) viram `AccentTint` (~8% do accent); faixa atual/selecionada usa `AccentBorder` (~30%) na borda. Menu lateral e barra de navegação ficam planos sobre o fundo, com hairline separando o mini-player.
- Capas sem arte: fundo neutro com contorno fino e ícone em `Muted` (antes accent). Buscas com contêiner transparente e bordas hairline/accent suaves. Títulos principais de Bold para SemiBold, títulos de faixa para Medium, indicador de carregamento da Home com 2dp.
- Validação CI: run 48968922707 com sucesso (a primeira tentativa, run 48968781761, falhou por falta do import `Modifier.border`, corrigido em `84c2681`).
- Fora do escopo desta rodada (decisão registrada do usuário): telas secundárias (Letras, Estatísticas, Equalizador, Backup, Servidores, Downloads) mantêm o visual anterior.

## Navegação entre abas e busca da Home — correção (aguarda aparelho)

Branch `fix/navegacao-busca` (empilhada sobre o design), somente `MainActivity.kt`:

- Busca da Home com estado explícito de abertura: fecha ao tocar fora, voltar, limpar ou escolher; ao escolher, limpa o texto — não ressuscita ao voltar para o Início (antes o menu reabria sozinho via `rememberSaveable` e só fechava com menos de 2 letras).
- Resultados de grupo são concretos (artista/álbum/gênero/ano específico que casa com a busca): tocar abre a Biblioteca já na categoria e dentro daquele grupo. Tocar numa música toca e abre a Biblioteca filtrada pelo título dela, com a faixa destacada. Tocar numa playlist abre diretamente aquela playlist.
- Pedidos Home→Biblioteca viraram evento único com nonce (`CollectionNavigationRequest`), consumido ao aplicar: repetir o toque no mesmo card sempre funciona, reentrar na aba preserva a navegação manual (sem ressuscitar grupo/busca antigos) e pedido sem busca relacionada limpa o texto da Coleção.
- "Início" (barra inferior) e o toque no mini-player agora limpam a tela lateral aberta antes de navegar (antes a tela lateral ficava por cima e a ação parecia travada).
- Pilha de abas salva junto do estado e ir para o Início a reinicia: voltar de qualquer aba vai ao Início uma vez, sem ping-pong; o redirecionamento legado mantém `[Início, Biblioteca]`.
- Nova entrada "Playlists" no menu lateral (abre a lista de playlists).
- Validação CI: run 48971614045 com sucesso.
- Fora do escopo aprovado: restaurar faixa/mini-player após a morte do processo com o serviço tocando (item 6 da auditoria de navegação) — permanece para rodada futura.

## Restauração de sessão após recriação da UI (aguarda aparelho)

Branch `fix/restaurar-sessao` (empilhada sobre o fix de navegação), somente `MainActivity.kt`:

- Se a activity é destruída mas o processo/serviço de mídia segue vivo (ex.: pressão de memória, "não manter atividades"), a timeline do `MediaController` reconectado permanece intacta, mas `currentTrack`/`queueTracks` (memória comum) eram perdidos — o app reabria sem mini-player mesmo tocando.
- Correção: com biblioteca carregada, timeline não vazia e nenhuma faixa selecionada nesta UI, reconstrói faixa atual, fila, índice, posição e tocando a partir dos `mediaId`s da timeline. Se o usuário já escolheu uma faixa, nada é sobrescrito.
- Limites honestos: a fila recuperada é a janela da timeline (±250 faixas da Fase 2), usada também como ordem original de fallback; se o processo inteiro morre, o serviço morre junto e não há o que recuperar.
- Validação CI: run 48972481349 com sucesso, **mas o APK do run #194 fechou ao abrir no aparelho (Android 16, instalação limpa)**. Bisecção pelos runs: #188 (Fase 1), #190 (Fase 2) e #193 (design+navegação) abrem; o #194 difere do #193 apenas pelo efeito de recuperação. Correção na branch `fix/crash-inicializacao`: efeito chaveado em `tracks.isNotEmpty()` (sem a lista de 12 mil como chave) e leituras do controller dentro de `runCatching` — a recuperação é best-effort e nunca derruba a abertura. CI: run 48973832042 (run #195) com sucesso, **mas o #195 também fechou ao abrir no aparelho**. Investigação posterior no fonte oficial do `runtime-saveable` 1.7.5 encontrou a causa raiz no commit de navegação (#193): `rememberSaveable { mutableStateListOf(...) }` na pilha de abas **sem saver** — a 1.7.5 não tem saver automático para `SnapshotStateList` (o `AutoSaver` é identidade e o registro lança `IllegalArgumentException` ao salvar o estado: diálogo de permissão, segundo plano, rotação). Isso também explica o #193 "abrir" em teste curto sem salvar estado. Correção: `listSaver` convertendo para/de `List<String>` (`e261202` + ajuste de nome do tipo em `42e4aab`); CI run 48978549808 (run #198) com sucesso, aguarda reteste no aparelho. O efeito de restauração segue removido e só deve voltar com o listSaver validado no aparelho — provável que fosse inocente, mas não religar sem teste.

## Premium — Fase 1 (só música, sem vídeo) (aguarda aparelho)

Branch `feat/premium-musica-1` (empilhada sobre o fix de crash), inspirada nos recursos de música de Lark Player/Pulsar/VLC (sem vídeo, sem anúncios):

- Playlists inteligentes na tela Playlists (estilo Pulsar): **Mais tocadas** e **Tocadas recentemente** derivadas do histórico, **Últimas adições** pelo novo campo `dateAdded` (MediaStore `DATE_ADDED`; Room schema v2 com migração `ADD COLUMN` — o banco é cache reconstruível e playlists/favoritos vivem em SharedPrefs, não no Room). Itens abrem como playlists normais (play/tocar fila) sem ações de remover/renomear/exportar.
- Utilitários nas linhas de faixa e no player: **Compartilhar** (intent de áudio com permissão temporária), **Definir como toque** (`RingtoneManager` + fluxo de permissão `WRITE_SETTINGS` quando necessário) e **Excluir arquivo** (`MediaStore.createDeleteRequest` no API 30+ com confirmação do sistema; fallback de deleção direta abaixo disso).
- **Cor da capa no player** (vitrine do Lark): cor média amostrada da arte já decodificada tingindo botão de play, progresso do player completo e barrinha do mini-player, com fallback para o verde-limão em capas extremas e cor de conteúdo por luminância.
- Editor de metadados: temp agora usa a **extensão real do arquivo** (antes sempre `.mp3`, o que quebrava leitura de tags FLAC/M4A/OGG no Jaudiotagger).
- CI: **assinatura debug estável** via cache do GitHub Actions (`~/.android/debug.keystore` gerado uma vez e restaurado nas runs seguintes) — builds consecutivos passam a instalar como atualização por cima, sem desinstalar; `setup-java` atualizado para v5.
- Validação CI: primeira tentativa (run 48981324480) falhou na compilação (retorno `void` do `setActualDefaultRingtoneUri` e API correta `MediaStore.createDeleteRequest(resolver, uris)`), corrigido em `d36b351`; run 48981581084 com sucesso.
- Pendente: reteste no aparelho (inclui a confirmação do build com `listSaver`, run #198, que ficou sem resposta). Próximas frentes Premium não iniciadas: temas claro/escuro, visualizador/gestos no player, capas online/imagem de artista, Android Auto, Chromecast, FTS.

## Editor — seletor interno e metadados Deezer/iTunes (aguarda aparelho)

Branch `feat/editor-biblioteca-metadados` (empilhada sobre o Premium-1):

- **Seletor interno pela biblioteca**: o editor agora abre com “Escolher da biblioteca” (busca + lista das faixas já escaneadas, paginada por take(100) com busca incremental no diálogo) em vez de forçar o gerenciador de arquivos do Android; o picker do sistema vira opção secundária (“Abrir arquivo do dispositivo”, também no menu de opções). A faixa escolhida entra pelo mesmo `loadUri` de antes.
- **Fora o MP3-only**: removidos os `require(audio is MP3File)` de leitura e salvamento — o editor aceita MP3/FLAC/M4A/OGG via Jaudiotagger genérico (o temp já usava a extensão real desde o Premium-1). Sem isso, faixas FLAC/M4A escolhidas na biblioteca eram recusadas.
- **Busca de metadados sem chave** (`MetadataLookupService`): Deezer (`/search` + detalhe do álbum para ano/gênero) e iTunes Search (`country=BR`, capa 600px), por título+artista atuais; capas baixadas como bitmap. Na UI, seção “Metadados online” com cards de sugestão (fonte, álbum, ano, duração, capa) — tocar numa sugestão preenche os campos para revisão antes de salvar, mesmo padrão do reconhecimento AcoustID existente.
- **Decisões registradas a pedido do usuário** (2026-12-12): sem vídeo no escopo Premium; Spotify/YouTube Music **não** implementados — Spotify exigiria credenciais do usuário no editor (viável, mas Deezer/iTunes cobrem o caso sem chave) e YouTube Music não tem API oficial (só endpoints não-oficiais frágeis/contra os termos).
- Validação CI: run 48985411269 com sucesso na primeira tentativa.
- **Gênero reconhecido pelo artista** (branch `feat/genero-por-artista`, a pedido do usuário após ver “Brazilian Music” num teste): quando o gênero da sugestão é genérico ou vazio, o `MetadataLookupService` resolve o estilo do artista — primeiro um mapa curado de artistas brasileiros conhecidos (Gusttavo Lima → Sertanejo, Wesley Safadão → Forró, Chico Buarque → MPB, Matuê → Trap etc., chave normalizada sem acentos), depois os gêneros do artista no MusicBrainz (score ≥ 85, tags genéricas puladas, tags EN mapeadas para rótulos PT-BR, throttle de 1s entre chamadas por cortesia à API). Gênero específico de catálogo não é sobrescrito. O card da sugestão agora exibe o gênero para conferência antes de aplicar. CI: run 48988123123 com sucesso; aguarda teste no aparelho (ex.: faixa do Gusttavo Lima deve sugerir “Sertanejo”).
- **Correções após teste no aparelho** (branch `feat/editor-corrigir-falhas`): (1) o gênero continuava genérico porque a detecção de “genérico” só tinha termos em inglês — o iTunes `country=BR` devolve “Música brasileira”, que escapava; agora a detecção cobre variantes em PT (substring “brasileir”/“brazil”/“latina”) e o mapa curado sempre vence para o artista; (2) faixas escolhidas da biblioteca “nem abriam”: formatos que o Jaudiotagger não lê (AAC puro, WMA, sem extensão etc.) falhavam em silêncio com o erro só no fim da tela rolável — agora a extensão do temp vem do nome real (minúscula) com fallback por MIME, falhas de leitura/salvamento mostram toast, o status é espelhado no topo do Editor e, quando a faixa vem da biblioteca, o Editor abre pré-preenchido com os metadados da biblioteca avisando que salvar pode falhar naquele formato. CI: run 48989505998 com sucesso; aguarda reteste.

## Home mista Spotify+YouTube (só biblioteca local) (aguarda aparelho)

Branch `feat/home-mista` (empilhada sobre as correções do Editor), somente `MainActivity.kt`, a pedido do usuário:

- Cabeçalho com saudação por horário (Bom dia/tarde/noite) e contagem formatada da biblioteca; busca atual preservada logo abaixo.
- Chips estilo Spotify/YouTube (Tudo volta ao topo; Recentes/Mais tocadas/Últimas adições abrem as playlists inteligentes; Artistas/Álbuns vão à Biblioteca).
- **Escolhas rápidas** (grade 2 colunas estilo YouTube): Favoritas, Mais tocadas, Tocadas recentemente, Últimas adições e Mix do dia tocável.
- **Ouvir de novo**: carrossel horizontal do histórico com tempo relativo (“agora”, “há 2 h”, “há 1 dia”) e Ver tudo para a inteligente de recentes.
- **Seus artistas**: círculos com a capa do primeiro álbum; ordem por plays no histórico com fallback para frequência na biblioteca; toque abre o detalhe do artista.
- **Feito para você**: Mix do dia (semente pela data, muda todo dia) e Não ouvidas há tempo (biblioteca fora do histórico), ambos tocáveis com fila própria.
- **Suas playlists**: carrossel com capa da primeira faixa (ou ícone) e Ver tudo para a aba Playlists.
- Cards “SUA COLEÇÃO” e “TOCANDO AGORA” mantidos no fim da página. Tudo derivado localmente (histórico/biblioteca/favoritos) — nenhuma fonte online nova.
- Validação CI: run 48991113231 com sucesso na primeira tentativa; aguarda teste visual no aparelho.

## Mixes por categoria + Organizador de metadados (aguarda aparelho)

Branch `feat/mixes-e-organizador` (empilhada sobre as correções do Editor), a pedido do usuário:

- **Mixes para você** na Home (nova prateleira após “Feito para você”): mixes por **artista** (top 3), **gênero** (top 3 com ≥3 faixas), **década** (top 2 com ≥10 faixas, ex.: “Anos 2010”), **álbum** (top 2 por plays/biblioteca, ≥2 faixas) e **playlist** (primeiras 3 do usuário) — todos embaralhados com semente pela data (estáveis no dia), até 50 faixas, tocar abre a fila do mix. Tudo derivado localmente.
- **Organizador de metadados** (Editor → “Organizar biblioteca inteira”), preview antes de aplicar:
  - *Análise local* (instantânea): gênero por artista via mapa curado BR quando genérico/vazio; padronizar artista/álbum para a grafia mais frequente do grupo (chave normalizada sem acentos/caixa); limpar títulos (prefixo numérico, sufixos de clipe oficial, underscores).
  - *Busca online* (progresso/cancelar): para faixas com artista/álbum desconhecidos, ano 0 ou gênero genérico restante — Deezer/iTunes via `MetadataLookupService` + gênero MusicBrainz por artista distinto (curado primeiro, pausa de 1,1 s entre chamadas). Propõe **só campos vazios/genéricos**.
  - *Aplicar selecionados*: grava tags via Jaudiotagger (temp + commit + cópia de volta, mesmo fluxo do Editor), ignora/conta falhas de formato, reescaneia os arquivos alterados (`MediaScannerConnection`) e dispara refresh da biblioteca. Capas em lote ficam fora desta versão.
- Validação CI: mixes no run 48993380229; organizador falhou na 1ª tentativa (run 48993845923, sintaxe de aspas aninhadas) e passou no run 48994011329 após correção (`2ddddde`). Aguarda teste no aparelho.
- **Correção pós-teste no aparelho** (“não está aplicando as alterações”): faixas da biblioteca são URIs `content://media/...`; no Android 11+ escrever nelas exige o consentimento do sistema (`MediaStore.createWriteRequest`), sem o qual o `openOutputStream(uri, "wt")` falhava e nada era gravado (o caminho pelo seletor de arquivos funcionava porque a escolha já concede escrita). Editor e Organizador agora solicitam essa permissão antes de salvar/aplicar (uma caixa do sistema para o lote), e o refresh da biblioteca acontece no callback do `MediaScannerConnection` para não reler valores velhos do MediaStore. CI: run 48995798122 com sucesso; aguarda reteste.
- **Correções seguintes** (após novo teste no aparelho: “não fez alterações”, “formato não suportado”, “analisando só Brazilian Music, tem que analisar todos”): (1) download disfarçado de `.mp3` com conteúdo Opus/M4A fazia o Jaudiotagger falhar pela extensão — `copyToCache` agora detecta o contêiner pelos primeiros bytes (`ID3`/frame MP3, `OggS`, `fLaC`, `ftyp`, `RIFF`, `FORM`) antes de nome/MIME; (2) análise de gênero cobre **todos** os artistas: curado propõe sempre que difere do atual (qualquer gênero, não só genéricos) e a fase online resolve o gênero por artista distinto para toda a biblioteca (frequência desc, MusicBrainz com throttle e cache), antes de completar campos vazios; (3) falhas da aplicação mostram a primeira mensagem de erro real. CI: run 48996976421 com sucesso; aguarda reteste.
- **IA sob demanda no Organizador** (branch `feat/organizador-ia`, a pedido explícito do usuário — “uma inteligência artificial analise e organize os metadados”, escopo pessoal/sem distribuição e sem rodar sempre): cartão no Organizador com URL base + modelo + chave de API (qualquer endpoint compatível com OpenAI: OpenAI padrão `https://api.openai.com/v1` + `gpt-4o-mini`, Gemini via `https://generativelanguage.googleapis.com/v1beta/openai`, OpenRouter `https://openrouter.ai/api/v1`), salvos só no aparelho no mesmo store das chaves AcoustID (`nexus_music_secrets`) — **nenhuma chave vai no APK/commits**. “Analisar metadados com IA” envia só as faixas com problema (campos vazios/desconhecidos, gênero genérico, título sujo) em lotes de 40 ao chat-completions, com progresso/cancelar e timeout de 90s; o retorno (array JSON estrito no prompt) vira sugestões do grupo “Sugerido por IA” na mesma revisão/aplicação existentes. Sem chave, o caminho continua regras locais + MusicBrainz para todos os artistas (a lista curada é só atalho, não teto). CI: run 48998928804 com sucesso; aguarda teste no aparelho com uma chave real.
- **Diagnóstico do “falha ao salvar” via amostras USB**: com JDK+Jaudiotagger no PC sobre as 4 amostras da pasta `Download`, leitura/edição/commit funcionaram nos 4 arquivos (gênero relido = Sertanejo) — logo o problema restante estava na etapa de **devolver o arquivo ao URI do MediaStore** no Android. `writeTempBackToUri` agora tenta `"wt"` e, se recusado, cai para `"w"` + truncamento explícito via `FileOutputStream.channel.truncate(...)`, com várias falhas mostrando o erro real. CI: run 49014645140 com sucesso; aguarda reteste no aparelho.
- **Retry de formato ao abrir** (após o usuário relatar “formato não suportado” ao escolher da biblioteca): downloads costumam trazer Opus/M4A com nome `.mp3`; o `copyToCache` agora lê 128 bytes de cabeçalho (incl. detecção de `OpusHead` em streams Ogg) e, se a biblioteca de tags não conseguir parsear a extensão detectada, tenta as demais candidatas (mp3/ogg/opus/flac/m4a/wav) sobre cópias temporárias, ficando com a primeira que abrir — vale para abrir e para salvar. Formatos que o Jaudiotagger realmente não lê (AAC puro, WMA etc.) mantêm o caminho de pré-preenchimento com aviso. CI: run 49016216218 com sucesso; aguarda reteste. (se ainda falhar, a mensagem final mostra o `ex.:` para diagnóstico).
- **Padrão Gemini no APK**: a URL base e o modelo padrão do cartão de IA passaram a ser `https://generativelanguage.googleapis.com/v1beta/openai` + `gemini-3.8-flash` (endpoint compatível com OpenAI do Google AI Studio) — quem já salvou outra configuração mantém a sua; nenhuma chave vai embutida no APK, o usuário cola a própria chave de AI Studio só no aparelho. CI: run 49010312827 com sucesso.
- **IA em lote separada** (mesma branch, a pedido do usuário para a IA analisar tudo com inteligência própria, separada de Deezer/iTunes): nova tela **“Organizar com IA”** no Editor (botão no cartão inicial) — campos de endpoint/modelo/chave próprios (mesmas chaves salvas `ai_*`), botão único que roda **só o modelo de IA** sobre todas as faixas com problema (gênero genérico/vazio, artista/álbum desconhecido, ano 0, título sujo, grafias variantes do mesmo artista) em lotes de 40 com progresso/cancelar e publicação incremental; sugestões entram marcadas em grupo “Sugerido por IA” para revisão e aplicação pelo fluxo já corrigido (consentimento único do lote → sniff → temp → commit → cópia de volta → MediaScanner → refresh forçado). O botão “Sugerir metadados” de faixa única continua como está. CI: primeira tentativa falhou por import faltante (`IconButton`), corrigido; run 49011586752 com sucesso; aguarda teste no aparelho com chave real.
- **Fluxo em um botão** (a pedido do usuário para não deixar pontas soltas): “Analisar biblioteca” + “Buscar online” viraram um único **Organizar biblioteca** (análise local encadeia a fase online respeitando cancelar entre fases); o cartão de IA avisa quando não há chave cadastrada. PR único `feat/organizador-ia → main` aberto reunindo todo o stack desde `939f71c`. CI do fluxo: run 49001374733 com sucesso; aguarda teste no aparelho.
- **Causa raiz do “não fez alterações” encontrada via USB** (branch atual): o celular foi acessado por MTP a partir do notebook (`moto g15`, pasta `Download` com 11.665 itens — é onde está a biblioteca) e 4 amostras foram copiadas para `Downloads\NexusAmostra` no PC: todas MP3/ID3v2.3/320 kbps com tags válidas e **graváveis** (escrita testada com mutagen no PC), incluindo a da Mari Fernandez com `TCON=Brazilian Music` já gravado no arquivo e a do Cristiano Araújo **sem gênero**. O problema estava no refresh pós-aplicação: a otimização de gêneros da Fase 1 reutilizava o gênero do cache do Room sempre que ele não era vazio — após gravar “Sertanejo” no arquivo, o refresh descartava o valor novo e mostrava o antigo (“Brazilian Music” para sempre). Correção: `onLibraryModified` agora chama `refreshLibrary(forceGenreRefresh = true)`; mapa curado ganhou Mari Fernandez e Naiara Azevedo (vistos nas amostras). CI: run 49003470615 (run #212) com sucesso; aguarda reteste.
- **Editor reescrito do zero** (branch `feat/editor-novo`, consolidada no PR #2 via fast-forward de `feat/organizador-ia`): tela única simples — escolher da biblioteca (arquivo do dispositivo só como secundário), **todos os campos preservados** (título, artista, álbum, gênero, ano, artista do álbum, compositor, faixa/total, disco/total, letra, comentários e capa com escolher/remover), botão único “Sugerir metadados” (IA com chave cadastrada ou Deezer/iTunes, preenchendo só vazio/genérico para revisão nos campos) e Salvar pelo fluxo já corrigido (consentimento de escrita → sniff de formato → temp → commit → cópia de volta → MediaScanner → refresh forçado). Identificação AcoustID mantida. O organizador em lote foi removido desta tela (pode voltar depois que o editor individual for validado no aparelho). CI: run 49008943025 com sucesso; aguarda teste no aparelho.

## Rodada de correção ampla — 2026-12-13 (build local verde; aguarda CI no aparelho)

Auditoria multi-agente (funcional Android + build/testes/CI + UX/acessibilidade) sobre `feat/editor-novo` e correção dos itens confirmados de maior severidade, tudo local e **ainda não commitado** nesta rodada. Validação local completa: `testDebugUnitTest` (24 testes, 0 falhas — inclui o novo `AudioSniffTest` com 10 casos do sniff de formato), `assembleDebug` e `lintDebug` verdes, APK debug gerado.

- **Editor de metadados** (`MetadataEditorScreen.kt`): `busy` preso para sempre ao trocar de aba/girar durante load/save/suggest corrigido com `try/finally`; write-back agora propaga erro de truncate (via `Os.ftruncate`, fd único), confere o tamanho final gravado vs. temp e só apaga o temp após gravação verificada (na falha, o temp fica no cache como cópia de recuperação); guarda contra descarte silencioso (diálogo ao fechar/trocar com alterações não salvas); aviso quando campos preenchidos foram esvaziados (seriam apagados do arquivo); toast de sucesso ao salvar; `pendingSaveAfterWriteGrant` virou `rememberSaveable`; decode de capa fora da main thread; permissão SAF persistida (`takePersistableUriPermission`); retry de extensão limpa temps em caso de falha no meio; rodapé "100 primeiras" no seletor.
- **Player/biblioteca** (`MainActivity.kt`): erro de reprodução pula para a próxima faixa (trava anti-loop de 5 erros seguidos, resetada em transição válida); "parar após esta faixa" não polui mais o histórico; `refreshLibrary` com `catch` que preserva o índice em cache em vez de derrubar a abertura; consulta de gêneros vazia/parcial não zera mais os gêneros persistidos (fallback por faixa pelo cache); arquivo na raiz não vira mais pasta "0" e pastas aninhadas mantêm o caminho sob a raiz; progresso do mini-player volta a andar (polling com bucket de 1s); `POST_NOTIFICATIONS` solicitada no API 33+ (manifest já declarava); card de permissão na Home com "Permitir acesso"/"Abrir ajustes do app" em vez de "carregando…" eterno; descrições dinâmicas em play/pause/shuffle (mini-player inclusive).
- **Letra embutida**: `loadEmbedded` usava temp com extensão `.audio` e o Jaudiotagger nunca lia — agora usa o sniff real do arquivo (mesmo helper do editor, `sniffAudioExtension` virou `internal` e testável).
- **Widget**: `goAsync()`/`finish()` e `releaseFuture` em `finally` mesmo se `future.get()` falhar.
- **Backup**: restauração pede confirmação explícita de substituição dos dados atuais.
- **Build/CI**: Gradle Wrapper 8.9 gerado e CI trocado para `./gradlew`; novo `.gitignore` (inclui `.kotlin/`); JitPack removido (sem uso); build `release` com minify/shrink + proguard e signing por variáveis de ambiente (`NEXUS_KEYSTORE` etc.), `versionCode`/`versionName` via env — sem env, release sai sem assinatura e o debug não muda; `debug` sem minify (R8 só no release); gatilhos de CI em push `feat/**`/`fix/**` e PR + `lintDebug` com baseline (96 `UnsafeOptInUsageError` pré-existentes congelados no `lint-baseline.xml`; erros novos falham); README com instruções de build local.

Pendentes honestos desta rodada: **validar no aparelho** (tudo acima, em especial editor write-back em USB/convertido, pulo de faixa em erro, card de permissão e o reteste do crash de abertura #198); EQ/Virtualizer continuam valendo só com a tela aberta (correção exige mover os efeitos para o serviço — não feita por risco); salvar tag da faixa que está tocando simultaneamente não foi bloqueado; busca da Biblioteca tocando a lista completa em vez da filtrada permanece; FTS continua adiado de propósito (migração sem teste em aparelho); atalhos de descoberta do Editor (drawer) e preview de sugestões do editor ficam para próxima rodada de UX. O APK local usa a chave debug padrão desta máquina — **não atualiza por cima** do APK do CI (chave estável do cache do Actions) sem desinstalar; para instalar por cima mantendo os dados, commitar/pushar a branch e baixar o APK do CI.

## Próxima ação
Validar no aparelho real: desempenho (janela da fila, grupos, sincronização incremental), o visual de linhas finas e a navegação — busca da Home fecha ao escolher e abre a lista escolhida, Início/mini-player a partir de telas laterais, voltar das abas, repetição dos cards da Home, restauração da sessão de reprodução e recursos Premium-1 (playlists inteligentes, cor da capa, compartilhar/toque/excluir). Depois, auditar NM-002/NM-003; FTS somente com teste de migração em aparelho.
