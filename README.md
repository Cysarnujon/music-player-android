# Nexus Music

Player Android de áudio local, pensado para bibliotecas grandes e para preservar a biblioteca, as playlists e o estado de reprodução. Repositório: [`Cysarnujon/music-player-android`](https://github.com/Cysarnujon/music-player-android).

Status desta documentação: 2026-12-21. O estado publicado em `main` e o diff local não publicado são descritos separadamente; uma função existente apenas no diff não está disponível na versão publicada.

## Plano geral

- Manter e evoluir o player Android priorizando reprodução local, desempenho em bibliotecas grandes, preservação dos dados e regressões controladas.
- Continuar o trabalho diretamente sobre `main`, preservando o progresso recuperado. A base publicada é `555ecc3`; o diff local atual tem `MERGE_HEAD=6ffaccad` e ainda não foi publicado.
- Metadados devem ser consultados localmente. Não usar AcoustID nem buscas online de metadados, mesmo com opt-in.
- Separar sempre o que está publicado, o que está somente no diff, o que ainda está planejado e o que está bloqueado. Não declarar um gate como aprovado sem evidência correspondente.

## Funções previstas e estado

### Publicado em `main` — `555ecc3`

- Leitura da biblioteca local via MediaStore, cache em Room v1, telas de Home e Biblioteca e reprodução/fila com Media3.
- Importação/exportação M3U local com deduplicação estável.
- Não há mixes jogáveis por artista na `main` publicada.
- A `main` ainda contém `MusicRecognition.kt`, incluindo integração de reconhecimento/consulta online. Isso não atende à regra atual de metadados locais; a remoção aparece no diff local e ainda não foi publicada.

### Diff local, não publicado — base `main` + `MERGE_HEAD=6ffaccad`

O merge e as alterações locais permanecem sem commit/push. As frentes presentes no diff incluem os itens abaixo; sua presença não significa que todo o conjunto esteja validado nem disponível na `main`:

- **Biblioteca e Home:** Room v3/migrações, créditos de artistas persistidos e normalizados, consultas paginadas e ordenação, modos de exibição de faixas/grupos/playlists, seleção em lote, Info somente-leitura e prateleiras/mixes por categoria.
- **Playlists:** playlists ordenadas e inteligentes, importação/exportação M3U, modos lista/grade/compacta e ações para salvar a fila atual como playlist.
- **Player e fila:** fila lógica completa com timeline em janela, shuffle/Repeat, mini-player, gerenciamento e reordenação da fila, restauração de estado, timer persistente e ação “Próxima” do widget.
- **Editor e extras:** edição local de tags e gêneros/créditos de artistas, fluxo de permissão de escrita MediaStore, Equalizador/Áudio espacial, backup/restore, downloads offline e histórico.

- **Artistas/Home:** revisão estática aprovada por QA. Os caminhos de busca, “Seus artistas” e mixes usam identidade normalizada e rótulo canônico; os mixes reúnem a coleção completa sem IDs duplicados e preservam a ordem antes do shuffle diário. O card envia à fila a faixa inicial e a coleção integral por `HomeMixPlaybackRequest`.
- **Repeat:** revisão estática aprovada por QA para filas <501 e >=501 faixas, incluindo exatamente 501 e o retorno do Repeat All ao índice lógico zero. A validação em runtime segue pendente.
- **Metadados:** o diff remove `MusicRecognition.kt`; a regra do projeto permanece consulta de metadados local, sem AcoustID ou busca online, inclusive opt-in.
- **Teste focado dos mixes:** o DEV reportou 5 testes aprovados em harness Kotlin/JUnit isolado com `HomeMixes.kt`, `LocalMetadata.kt` e `HomeMixesTest.kt` reais e um stub mínimo de `MusicTrack`; QA não executou nem observou esse runner. Isso valida, conforme o reporte, o caminho puro focado, não substitui a suíte Gradle nem o build Android.

### Planejado / próximo passo

- Revisão factual deste README pela QA: concluída.
- Próximos gates: executar suíte Gradle, lint e builds em ambiente Android compatível; validar instalação e reprodução em dispositivo/emulador; testar Room v1→v3 sobre banco real.

### Bloqueado / não validado

- A validação Gradle do diff atual está bloqueada em `:app:processDebugResources`: o AAPT2/Build Tools disponível é x86-64 e não executa no host ARM64 do Sandbox. A suíte JVM via Gradle e os builds debug/release não foram concluídos; `lintDebug` não foi executado. Nenhum desses gates está aprovado para o diff atual.
- Não há aparelho/emulador acessível para validar Room v1→v3 em banco real, instalação, reprodução em segundo plano, comportamento de Repeat em runtime ou screenshots do app executando.
- QA registrou um risco a verificar em runtime: Activity e serviço podem tratar `STATE_ENDED` na mesma transição e, em uma corrida, disparar dois recarregamentos.
- Os 5 testes focados reportados acima não equivalem à validação do Android completo. O run do GitHub Actions `49501066410` pertence à branch `feat/editor-novo`/SHA `6ffaccad`, não valida o merge local atual.

## Etapas, contribuições, estado e próximos passos

1. **Descoberta e plano — Pesquisador de Produto e Planejador:** compararam `main` com o diff local e definiram o aceite dos mixes, incluindo variantes de grafia, créditos múltiplos, IDs únicos, ordem estável e payload Home→fila. **Estado:** concluído para esta rodada. **Próximo:** gates de suíte Gradle/build, validação em dispositivo e Room runtime.
2. **Implementação — DEV:** corrigiu o agrupamento canônico e o payload enviado à fila, preservando as demais alterações locais. **Estado:** correção focada implementada; o DEV reportou 5 testes isolados aprovados, não executados independentemente por QA; sem commit/push. **Próximo:** gates de suíte Gradle/build, validação em dispositivo e Room runtime.
3. **Revisão estática e documental — QA Android/Release:** aprovou estaticamente os caminhos Artistas/Home e Repeat e confirmou a precisão factual deste README; registrou separadamente os limites de runtime/build. **Estado:** revisão estática e factual concluída. **Próximo:** gates de suíte Gradle/build, validação em dispositivo e Room runtime.
4. **UI/UX — Designer:** não houve alteração visual no residual de mixes/Repeat desta rodada; mockup e auditoria por screenshot não foram produzidos. **Estado:** não aplicável ao fix funcional em análise; verificação visual do app segue bloqueada pelo ambiente Android.
5. **Coordenação e publicação — Coordenador:** manteve o escopo e determinou que este ciclo não inclua commit/push. **Estado:** publicação suspensa nesta rodada. **Próximo:** resolver os bloqueios de validação antes de reconsiderar publicação.

## Stack do diff local

As versões abaixo descrevem o estado local do projeto, não uma afirmação de que todas essas alterações já estejam em `main`:

| Camada | Tecnologia |
| --- | --- |
| Linguagem/UI | Kotlin, JVM 17, Jetpack Compose, Material 3 |
| Reprodução | AndroidX Media3 1.5.1 — ExoPlayer e MediaSession |
| Banco/paginação | Room 2.6.1, KSP e Paging 3.3.2 |
| Tags de áudio | Jaudiotagger 3.0.1 |
| Testes | JUnit 4.13.2, testes JVM em `app/src/test` |
| Build | Gradle Wrapper 8.9 e Android Gradle Plugin configurado na raiz |

- `applicationId`/`namespace`: `com.nexus.music`
- `minSdk`: 24; `targetSdk`/`compileSdk`: 35
- Versão padrão: `1`/`1.0.0`, sobrescrevível por `VERSION_CODE`/`VERSION_NAME`

## Estrutura e arquitetura

```text
app/src/main/java/com/nexus/music/
  MainActivity.kt          telas principais, navegação e estado da UI
  MusicPlaybackService.kt  ExoPlayer + MediaSession no serviço de reprodução
  PlaybackQueue.kt         lógica da fila e da janela de reprodução
  PlaybackExtras.kt        telas extras, como Letras e Estatísticas
  data/                    Room e sincronização com MediaStore
```

No diff local, `HomeMixes.kt`, `ArtistNames.kt` e `LocalMetadata.kt` concentram
os novos mixes e a resolução local de créditos de artistas. O serviço mantém
ExoPlayer/MediaSession em foreground service `mediaPlayback`, e a UI conversa
com ele pelo `MediaController`. No diff, a fila lógica completa continua
disponível na tela de fila; a timeline entregue ao player usa uma janela de até
501 faixas (±250 ao redor da atual).

## Como compilar e testar

Pré-requisitos: JDK 17 e Android SDK com `platforms;android-35` e `build-tools;35.0.0`, configurados em `ANDROID_HOME` ou `local.properties` (`sdk.dir`; arquivo ignorado pelo Git).

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
./gradlew assembleRelease
```

O workflow `.github/workflows/build-apk.yml` executa esses quatro gates em push para `main`/`feat/**`/`fix/**`, pull request e `workflow_dispatch`, e publica o APK debug como artifact. Um resultado histórico de outro SHA/branch não substitui a validação do diff atual.

Para instalar o APK debug local: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
O APK local usa a chave debug desta máquina; o artifact do CI usa uma chave
debug estável. Para atualizar por cima mantendo os dados do app, use o artifact
do CI; desinstalar antes apaga os dados locais.

Para assinatura release, as variáveis `NEXUS_KEYSTORE`, `NEXUS_KEYSTORE_PASSWORD`, `NEXUS_KEY_ALIAS` e `NEXUS_KEY_PASSWORD` são externas ao repositório. Nunca commitar keystores, senhas ou arquivos `.env`.

## Regras do projeto

- Preservar funções, organização já aprovada da Home, biblioteca, playlists, favoritos, metadados, fila e comportamento do player.
- Manter o tema minimalista escuro com destaque verde-limão e linhas finas nas telas principais; não reestruturar a navegação sem validação apropriada.
- Áudio local apenas; não adicionar vídeo, streaming, AcoustID nem buscas online de metadados, mesmo como opção.
- Não alterar banco/schema sem migração reversível e validação em banco real; não prometer validação em aparelho sem evidência.
- Manter nuvem/OAuth pausados e não introduzir dependências ou fontes online sem necessidade e autorização.
- Apps citados como referência servem apenas de inspiração de produto; não copiar assets nem código.
- Preferir mudanças mínimas e reversíveis; não incluir segredos no código, APK ou repositório.

## Documentação relacionada

- [Estado atual e histórico de validação](memoria/ESTADO_ATUAL.md)
- [Fila de execução](memoria/FILA_EXECUCAO.md)
- [Arquitetura de reprodução](docs/ARQUITETURA-REPRODUCAO.md)
- [Contratos de nuvem pausados](docs/NEXUS_CLOUD_ARCHITECTURE.md)
