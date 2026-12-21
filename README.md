# Nexus Music

Player Android de áudio local, pensado para bibliotecas grandes e para preservar a biblioteca, as playlists e o estado de reprodução. Repositório: [`Cysarnujon/music-player-android`](https://github.com/Cysarnujon/music-player-android).

Status desta documentação: 2026-12-21. `main` está publicado em `a5b7d5e`; a correção está commitada na branch `fix/mediastore-newapi-lint`, com PR #3 aberta para `main`.

## Plano geral

- Manter e evoluir o player Android priorizando reprodução local, desempenho em bibliotecas grandes, preservação dos dados e regressões controladas.
- Preservar o progresso recuperado. Esta correção segue em branch/PR a partir do `main` publicado em `a5b7d5e`, sem push direto em `main`.
- Metadados devem ser consultados localmente. Não usar AcoustID nem buscas online de metadados, mesmo com opt-in.
- Separar sempre o que está publicado, o que está somente no diff, o que ainda está planejado e o que está bloqueado. Não declarar um gate como aprovado sem evidência correspondente.

## Funções previstas e estado

### Publicado em `main` — `a5b7d5e`

- Leitura da biblioteca local via MediaStore, cache em Room v1, telas de Home e Biblioteca e reprodução/fila com Media3.
- Importação/exportação M3U local com deduplicação estável.
- Mixes jogáveis por artista e as funcionalidades detalhadas abaixo já estão integrados.
- `MusicRecognition.kt` não existe neste SHA; metadados permanecem locais, sem AcoustID ou busca online.
- O Actions `50783993141` passou `testDebugUnitTest`, mas falhou em `lintDebug` com 4 erros `NewApi` e 7 avisos (19 avisos filtrados pela baseline). Os builds APK debug/release foram pulados após a falha.

### Progresso integrado em `main` — `a5b7d5e`

As funcionalidades abaixo foram integradas pelo merge `a5b7d5e`; as notas de validação não implicam aprovação de todos os gates:

- **Biblioteca e Home:** Room v3/migrações, créditos de artistas persistidos e normalizados, consultas paginadas e ordenação, modos de exibição de faixas/grupos/playlists, seleção em lote, Info somente-leitura e prateleiras/mixes por categoria.
- **Playlists:** playlists ordenadas e inteligentes, importação/exportação M3U, modos lista/grade/compacta e ações para salvar a fila atual como playlist.
- **Player e fila:** fila lógica completa com timeline em janela, shuffle/Repeat, mini-player, gerenciamento e reordenação da fila, restauração de estado, timer persistente e ação “Próxima” do widget.
- **Editor e extras:** edição local de tags e gêneros/créditos de artistas, fluxo de permissão de escrita MediaStore, Equalizador/Áudio espacial, backup/restore, downloads offline e histórico.

- **Artistas/Home:** revisão estática aprovada por QA. Os caminhos de busca, “Seus artistas” e mixes usam identidade normalizada e rótulo canônico; os mixes reúnem a coleção completa sem IDs duplicados e preservam a ordem antes do shuffle diário. O card envia à fila a faixa inicial e a coleção integral por `HomeMixPlaybackRequest`.
- **Repeat:** revisão estática aprovada por QA para filas <501 e >=501 faixas, incluindo exatamente 501 e o retorno do Repeat All ao índice lógico zero. A validação em runtime segue pendente.
- **Metadados:** `MusicRecognition.kt` foi removido; a regra do projeto permanece consulta local, sem AcoustID ou busca online, inclusive opt-in.
- **Teste focado dos mixes:** o DEV reportou 5 testes aprovados em harness Kotlin/JUnit isolado com `HomeMixes.kt`, `LocalMetadata.kt` e `HomeMixesTest.kt` reais e um stub mínimo de `MusicTrack`; QA não executou nem observou esse runner. Isso valida, conforme o reporte, o caminho puro focado, não substitui a suíte Gradle nem o build Android.

### Correção de lint — PR #3 aberta

- Branch `fix/mediastore-newapi-lint`, baseada em `a5b7d5e`; o commit `631c88e` contém a correção dos 4 achados `NewApi` e teste de regressão para níveis API 24–28. A baseline não foi alterada.
- Causa: `check(Build.VERSION.SDK_INT >= ...)` não é reconhecido pelo lint como guarda; as chamadas MediaStore API 29/30 foram movidas para ramos explícitos de versão.
- Validação local observada: `:app:lintDebug` e `:app:testDebugUnitTest` terminaram com `BUILD SUCCESSFUL`. `:app:assembleDebug` estava `UP-TO-DATE`; `:app:assembleRelease` não foi concluído. O run de push `50793003889` passou para `631c88e`; esta atualização documental gera um novo SHA, que precisa dos próprios checks e revisão QA na PR.

### Planejado / próximo passo

- PR #3 está aberta. Aguardar Actions verde e revisão QA do mesmo SHA antes de mesclar.
- Validar instalação e reprodução em dispositivo/emulador; testar Room v1→v3 sobre banco real.

### Bloqueado / não validado

- `:app:assembleRelease` não foi concluído localmente nesta correção. O Actions `50783993141` valida somente o SHA publicado `a5b7d5e`; os APKs foram pulados após a falha de lint. A validação completa depende dos checks Actions da PR no SHA atualizado.
- Não há aparelho/emulador acessível para validar Room v1→v3 em banco real, instalação, reprodução em segundo plano, comportamento de Repeat em runtime ou screenshots do app executando.
- QA registrou um risco a verificar em runtime: Activity e serviço podem tratar `STATE_ENDED` na mesma transição e, em uma corrida, disparar dois recarregamentos.
- Os 5 testes focados reportados acima não equivalem à validação do Android completo. O run `49501066410` pertence à branch `feat/editor-novo`/SHA `6ffaccad`; não valida o merge `a5b7d5e` nem esta correção.

## Etapas, contribuições, estado e próximos passos

1. **Descoberta e plano — Pesquisador de Produto e Planejador:** definiram o aceite dos mixes, incluindo variantes de grafia, créditos múltiplos, IDs únicos, ordem estável e payload Home→fila. **Estado:** concluído e integrado em `a5b7d5e`.
2. **Implementação — DEV:** corrigiu o agrupamento canônico e o payload enviado à fila, preservando as demais alterações. **Estado:** progresso publicado em `a5b7d5e`; correção de lint commitada em `631c88e`, com `lintDebug`/testes unitários aprovados localmente.
3. **Revisão estática e documental — QA Android/Release:** aprovou os caminhos Artistas/Home e Repeat e revisou a precisão factual do README anterior. **Estado:** revisão independente do SHA atualizado da PR segue pendente.
4. **UI/UX — Designer:** não houve alteração visual no residual de mixes/Repeat desta rodada; mockup e auditoria por screenshot não foram produzidos. **Estado:** não aplicável ao fix funcional em análise; verificação visual do app segue bloqueada pelo ambiente Android.
5. **Coordenação e publicação — Coordenador:** determinou branch/PR para esta correção. **Estado:** branch publicada e PR #3 aberta; merge só com Actions verde e aprovação QA no mesmo SHA.

## Stack técnica

As versões abaixo descrevem o estado publicado e a correção em revisão na PR #3:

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

Em `main`, `HomeMixes.kt`, `ArtistNames.kt` e `LocalMetadata.kt` concentram
os mixes e a resolução local de créditos de artistas. O serviço mantém
ExoPlayer/MediaSession em foreground service `mediaPlayback`, e a UI conversa
com ele pelo `MediaController`. A fila lógica completa continua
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
