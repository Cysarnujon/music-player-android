# Nexus Online — Audius + Radio Browser

O Nexus Online oferece dois catálogos públicos independentes, sem conta do usuário, cadastro de desenvolvedor, chave de API ou servidor próprio.

## Audius
- Pesquisa faixas e artistas no catálogo Audius.
- Usa o endpoint público de descoberta em modo de leitura, identificando o aplicativo com `app_name=NexusMusicAndroid`.
- Solicita o stream da faixa ao endpoint de streaming do Audius.
- A disponibilidade depende de a faixa estar marcada como reproduzível e do serviço público estar acessível.
- O catálogo é majoritariamente de música independente; não promete disponibilidade de todo o repertório comercial.

## Radio Browser
- Pesquisa emissoras pelo nome e permite filtrar por Brasil, todas, rock, pop, sertanejo e notícias.
- Usa a API comunitária Radio Browser sem autenticação.
- Tenta servidores públicos alternativos se o primeiro estiver indisponível.
- Usa a URL de stream resolvida quando disponível e registra a reprodução no contador público de cliques.
- A disponibilidade e qualidade do stream dependem da própria emissora; rádios podem ficar offline ou mudar seus endereços.

## Reprodução
Os dois serviços enviam o áudio ao Media3/MediaSession já utilizado pelo Nexus Music. A biblioteca local, playlists e favoritos locais permanecem independentes. Não há download offline nesta etapa.

## Privacidade e limites
A pesquisa envia o texto digitado ao serviço público correspondente. Nenhuma conta, senha ou token pessoal é solicitado ou armazenado pelo Nexus Online. O uso das APIs públicas está sujeito à disponibilidade e às condições de cada serviço.
