# Reprodução em segundo plano

O Nexus Music usa AndroidX Media3 com uma arquitetura separada da interface:

- `MusicPlaybackService`: mantém o ExoPlayer e a MediaSession fora do ciclo de vida da tela.
- `MainActivity`: conecta-se ao serviço por meio de `MediaController`.
- O serviço é declarado como foreground service do tipo `mediaPlayback`, permitindo controles de mídia do Android e reprodução em segundo plano.
- A notificação de mídia é gerenciada pelo Media3 a partir da sessão.

## Validação

A compilação do GitHub Actions verifica se o projeto compila. O comportamento de reprodução com tela bloqueada e notificação ainda precisa ser testado em um aparelho Android físico.
