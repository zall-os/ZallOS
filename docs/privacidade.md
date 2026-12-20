# Política de Privacidade do ZallOS

*Atualizada em 19/12/2026*

O ZallOS é um frontend (tela inicial) gratuito e de código aberto para consoles portáteis Android, como o Anbernic RG DS. Ele não tem conta própria, não mostra propaganda e não rastreia quem usa.

## O que fica no seu aparelho

- Nome do perfil, tempo de jogo, favoritos, playlists e configurações ficam só no aparelho e não são enviados para ninguém.
- Senhas e chaves de serviços que você conectar (RetroAchievements, ScreenScraper e SteamGridDB) ficam criptografadas no cofre do Android (Keystore), só no aparelho.
- O backup automático do Android fica desligado para o ZallOS.

## Saves na nuvem (Google Drive)

Só acontece se você tocar em **Entrar com Google** (Opções › Conta).

- O ZallOS pede apenas a permissão `drive.file` do Google Drive. Com ela, o ZallOS só consegue ver e alterar os arquivos que ele mesmo criou: o `zallos-saves.zip` com os saves dos seus jogos. Ele não vê nenhum outro arquivo do seu Drive.
- O arquivo fica no **seu** Google Drive. O desenvolvedor do ZallOS não recebe nem consegue ver os seus saves.
- A sua senha do Google fica com o Google. O ZallOS não a recebe.
- O ZallOS não guarda nem usa o seu e-mail, nome, contatos ou outros dados da conta Google.
- Para parar: Opções › Conta › Conta Google › Sair. Para tirar o acesso de vez: myaccount.google.com › Segurança › Apps de terceiros. O arquivo no Drive é seu e você pode apagá-lo quando quiser.

O uso de dados recebidos das APIs do Google segue a [Política de Dados do Usuário dos Serviços de API do Google](https://developers.google.com/terms/api-services-user-data-policy), incluindo os requisitos de uso limitado.

## Com quem o ZallOS fala pela internet

Só quando precisa:

- **RetroAchievements**: conquistas, se você conectar a conta.
- **ScreenScraper, SteamGridDB e libretro**: capas e imagens dos jogos.
- **MusicBrainz, Cover Art Archive e Deezer**: capas das músicas. Envia só o nome do artista e do álbum, e dá para desligar em Opções › Jogos.
- **GitHub**: Loja e atualizações.
- **ntfy.sh**: Comunidade (chat). É um servidor público: qualquer pessoa na sala lê o que você escreve. As mensagens não ficam salvas no aparelho, e o chat bloqueia links, e-mails, telefones e senhas.
- **Google Drive**: seus saves, se você entrar com o Google.

## ZallWeb

O navegador do ZallOS não guarda histórico, cookies, cache nem formulários, e apaga tudo ao fechar. Ele usa o navegador interno do Android do aparelho, que pode estar desatualizado: evite entrar em banco ou em contas importantes por ele.

## Contato

Dúvidas ou pedidos: abra uma issue em https://github.com/zall-os/ZallOS/issues
