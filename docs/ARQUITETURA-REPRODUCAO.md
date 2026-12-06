# Reprodução em segundo plano

O Nexus Music usa AndroidX Media3 com uma arquitetura separada da interface:

- `MusicPlaybackService`: mantém o ExoPlayer e a MediaSession fora do ciclo de vida da tela.
- `MainActivity`: conecta-se ao serviço por meio de `MediaController`.
- O serviço é declarado como foreground service do tipo `mediaPlayback`.
- A notificação de mídia e os controles do sistema são publicados pela MediaSession do Media3.
- O player usa atributos de áudio de música e gerenciamento automático de foco de áudio.
- Ao desconectar fones, o player pausa automaticamente para evitar áudio inesperado no alto-falante.
- O modo de wake lock local permite manter a reprodução ativa com a tela apagada; a permissão `WAKE_LOCK` está declarada no Manifest.

## Validação automatizada

O workflow executa `gradle testDebugUnitTest` antes de `gradle assembleDebug`. Os testes unitários cobrem a seleção da fila, a posição inicial e a preservação do conjunto de faixas no modo aleatório.

## Validação em aparelho

A compilação e os testes unitários não substituem testes físicos. Ainda precisam ser validados em Android real:
- reprodução local com tela bloqueada;
- controles da notificação e da tela bloqueada;
- interrupção por chamadas e outros aplicativos de áudio;
- desconexão de fones Bluetooth e com fio;
- comportamento em diferentes versões e fabricantes Android.

## Integração Online

A navegação Online ainda não possui uma fonte de reprodução real integrada. A API oficial do YouTube não permite separar o áudio de vídeos nem oferecer reprodução em segundo plano fora das condições do player oficial. Uma futura integração deve usar um provedor autorizado ou abrir a experiência oficial do serviço, sem extrair áudio nem simular streaming.
