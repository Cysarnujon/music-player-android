# music-player-android

Nexus Music — player Android (Kotlin + Jetpack Compose + Media3/ExoPlayer + Room)
para biblioteca local grande (~12 mil faixas), com editor de metadados,
organizador, playlists inteligentes e reprodução com janela de fila.

## Build local

Requer **JDK 17** e **Android SDK** (platforms;android-35, build-tools;35.0.0):

```bash
./gradlew testDebugUnitTest   # testes unitários JVM
./gradlew lintDebug           # lint com baseline (erros legados congelados)
./gradlew assembleDebug       # APK debug em app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease     # APK release (minify + shrink; assinado apenas se
                              # NEXUS_KEYSTORE e demais variáveis estiverem definidos)
```

> O Gradle Wrapper (8.9) está versionado no repositório — `./gradlew` baixa
> a distribuição sozinho na primeira execução. No Windows, use `gradlew.bat`.

Variáveis úteis:

- `ANDROID_HOME` — caminho do Android SDK (ou `sdk.dir` no `local.properties`, que é gitignored)
- `VERSION_CODE` / `VERSION_NAME` — sobrescrevem `versionCode`/`versionName`
- `NEXUS_KEYSTORE`, `NEXUS_KEYSTORE_PASSWORD`, `NEXUS_KEY_ALIAS`, `NEXUS_KEY_PASSWORD` — assinatura do release (nunca commitar keystore/senhas)

## CI

GitHub Actions (`.github/workflows/build-apk.yml`) roda em push para
`main`/`feat/**`/`fix/**`, em pull requests e manualmente
(`workflow_dispatch`): testes unitários + `lintDebug` (com baseline) +
`assembleDebug` + `assembleRelease` (sem assinatura, só para exercitar o
R8), com upload do APK debug como artifact (assinatura debug estável via
cache de keystore).

## Projeto

- Estado atual, decisões e histórico de validação: [`memoria/ESTADO_ATUAL.md`](memoria/ESTADO_ATUAL.md)
- Fila de execução: [`memoria/FILA_EXECUCAO.md`](memoria/FILA_EXECUCAO.md)
- Arquitetura de reprodução: [`docs/ARQUITETURA-REPRODUCAO.md`](docs/ARQUITETURA-REPRODUCAO.md)
