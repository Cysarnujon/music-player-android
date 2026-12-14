# Nexus Music

Player Android **somente de áudio local**, feito para uma biblioteca grande
(~12 mil faixas) sem travar a busca, a rolagem ou a reprodução. Repositório:
[`Cysarnujon/music-player-android`](https://github.com/Cysarnujon/music-player-android).

O app lê a biblioteca do aparelho (MediaStore), mantém um cache local em Room,
e oferece Home com mixes por categoria, Biblioteca agrupada e paginada,
playlists (inclusive inteligentes), fila de reprodução, editor de metadados
com sugestões para revisão e reprodução em segundo plano via Media3.

## Stack

| Camada | Tecnologia (versões em `app/build.gradle.kts`) |
| --- | --- |
| Linguagem / UI | Kotlin (JVM 17), Jetpack Compose (BOM 2024.12.01), Material 3 |
| Reprodução | AndroidX Media3 1.5.1 — ExoPlayer + MediaSession |
| Banco local | Room 2.6.1 (KSP) + Paging 3.3.2 (listas de grupos paginadas por SQL) |
| Tags de áudio | Jaudiotagger 3.0.1 (MP3/FLAC/M4A/OGG) no editor de metadados |
| Testes | JUnit 4.13.2 — testes unitários JVM em `app/src/test` |
| Build | Gradle Wrapper 8.9, Android Gradle Plugin via `build.gradle.kts` raiz |

- `applicationId`/`namespace`: `com.nexus.music`
- `minSdk` 24, `targetSdk`/`compileSdk` 35
- `versionCode`/`versionName` padrão `1`/`1.0.0`, sobrescrevíveis por
  `VERSION_CODE`/`VERSION_NAME` (o CI usa essas variáveis)

## Estrutura

```text
app/src/main/java/com/nexus/music/
  MainActivity.kt          telas principais (Home, Biblioteca, Playlists, Fila,
                           player, busca), navegação e estado da UI
  MusicPlaybackService.kt  serviço de mídia: ExoPlayer + MediaSession fora da tela
  PlaybackQueue.kt         janela de fila do player (±250 faixas) e ordem de shuffle
  PlaybackExtras.kt        telas extras existentes (ex.: Letras, Estatísticas)
  HomeMixes.kt             mixes completos por categoria (artista/álbum/gênero/ano/playlist)
  ArtistNames.kt           separação de artistas participantes ("feat."/"part.")
  MetadataEditorScreen.kt  editor de metadados (arquivo único) e gênero por artista
  MetadataLookup.kt        sugestões Deezer/iTunes e gênero por artista (MusicBrainz)
  data/                    Room (MusicLibraryDatabase) e sincronização com MediaStore
  cloud/                   contratos de nuvem — somente contratos, sem login ativo
docs/ARQUITETURA-REPRODUCAO.md   arquitetura do serviço de reprodução e validações
docs/NEXUS_CLOUD_ARCHITECTURE.md contratos de nuvem (pausados, ver regras abaixo)
memoria/ESTADO_ATUAL.md     estado, decisões e histórico de validação
memoria/FILA_EXECUCAO.md   fila NM-001..NM-004
```

A reprodução segue o desenho de `docs/ARQUITETURA-REPRODUCAO.md`:
`MusicPlaybackService` mantém ExoPlayer e MediaSession em foreground service
`mediaPlayback`; a UI conversa com o serviço pelo `MediaController`. A fila
lógica completa continua disponível na tela de fila, mas a timeline entregue
ao player é uma janela deslizante (±250 faixas ao redor da atual) para não
montar milhares de `MediaItem`s a cada toque.

## Como compilar e testar

Pré-requisitos:

- **JDK 17** (`JAVA_HOME` definido ou `java` no `PATH`)
- **Android SDK** com `platforms;android-35` e `build-tools;35.0.0`,
  apontado por `ANDROID_HOME` ou por `sdk.dir` no `local.properties`
  (gitignored — nunca commitar). Sem SDK, o Gradle falha antes de compilar.

Comandos (Linux/macOS `./gradlew`; no Windows, `gradlew.bat`):

```bash
./gradlew testDebugUnitTest   # testes unitários JVM (app/src/test)
./gradlew lintDebug           # lint com baseline (erros legados congelados)
./gradlew assembleDebug       # APK debug em app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease     # APK release (minify + shrink; ver assinatura abaixo)
```

APK debug gerado localmente pode ser instalado com
`adb install -r app/build/outputs/apk/debug/app-debug.apk` em
emulador/dispositivo. Atenção: o APK debug local usa a chave debug desta
máquina; o APK do CI usa uma chave debug estável em cache — para atualizar
**por cima** mantendo os dados, baixe o artifact do CI em vez de instalar o
build local (ou desinstale antes, perdendo dados locais do app).

Variáveis úteis:

- `ANDROID_HOME` — caminho do Android SDK
- `VERSION_CODE` / `VERSION_NAME` — sobrescrevem `versionCode`/`versionName`
- `NEXUS_KEYSTORE`, `NEXUS_KEYSTORE_PASSWORD`, `NEXUS_KEY_ALIAS`,
  `NEXUS_KEY_PASSWORD` — assinatura do release (nunca commitar
  keystore/senhas). Sem elas, o release sai sem assinatura; o debug não muda.

CI: GitHub Actions (`.github/workflows/build-apk.yml`, workflow
"Build Nexus Music APK") roda em push para `main`/`feat/**`/`fix/**`, em
pull requests e manualmente (`workflow_dispatch`): `testDebugUnitTest` +
`lintDebug` (com baseline em `app/lint-baseline.xml`) + `assembleDebug` +
`assembleRelease` (sem assinatura, só para exercitar o R8), com upload do APK
debug como artifact. O histórico de runs validados por branch está em
`memoria/ESTADO_ATUAL.md` — builds verdes não substituem teste em aparelho
real (reprodução com tela bloqueada, notificações, foco de áudio, fones).

## Regras do projeto

- **Manter todas as funções e telas existentes**, em especial a organização
  da Home já aprovada. Nada de reestruturar navegação sem validação no aparelho.
- **Tema minimalista preto/verde de linhas finas**: fundo escuro
  (`0xFF0B0D12`), verde-limão de destaque (`0xFFB6F36B`), cards/linhas com
  borda fina de 1dp (`Hairline`) em vez de fundos preenchidos nas telas
  principais. Telas secundárias mantêm o visual anterior (decisão registrada).
- **Áudio local apenas — nada de vídeo.** A fase Premium é só de música:
  nada de vídeo, player de vídeo ou extração de áudio de vídeo/streaming.
- **Nuvem/OAuth pausados.** `cloud/` e `docs/NEXUS_CLOUD_ARCHITECTURE.md`
  são só contratos/modelos; nenhum login, token ou permissão extra de nuvem
  foi ativado. Não reintroduzir fontes online instáveis nem OAuth sem
  evidência e autorização. As consultas atuais do editor (Deezer/iTunes sem
  chave e MusicBrainz para gênero por artista) só preenchem uma *sugestão
  para revisão* — nada é gravado sem confirmação do usuário.
- **Referências são só referência**: VLC apenas como referência de áudio;
  Pulsar/Lark apenas inspiração de organização de recursos de música
  (ex.: playlists inteligentes, cor da capa no player). Não copiar
  assets/código dessas apps.
- **Mudanças mínimas e reversíveis**: preferir correções contidas a refactors;
  não trocar dependências/schema/banco sem teste de migração em aparelho.
  Preservar playlists, favoritos, metadados, fila e comportamento do player.
- Segredos (chaves de API, senhas de assinatura) ficam só no aparelho/ambiente
  — nunca no APK nem no repositório.

## Documentação

- Estado atual, decisões e histórico de validação: [`memoria/ESTADO_ATUAL.md`](memoria/ESTADO_ATUAL.md)
- Fila de execução: [`memoria/FILA_EXECUCAO.md`](memoria/FILA_EXECUCAO.md)
- Arquitetura de reprodução: [`docs/ARQUITETURA-REPRODUCAO.md`](docs/ARQUITETURA-REPRODUCAO.md)
- Contratos de nuvem (pausados): [`docs/NEXUS_CLOUD_ARCHITECTURE.md`](docs/NEXUS_CLOUD_ARCHITECTURE.md)
