# ZallOS — frontend de duas telas para o Anbernic RG DS

**[Baixar a versão mais nova](https://github.com/zall-os/ZallOS/releases/latest)** · [English](#english) · [Privacidade](docs/privacidade.md)

Um app Android leve (cerca de 2 MB), sem bibliotecas extras: só Kotlin e o próprio Android, tudo desenhado em Canvas. Em português e inglês.

<p align="center"><img src="docs/img/inicio.gif" width="360" alt="Início do ZallOS nas duas telas, passando pelos consoles"></p>

## Tema escuro e tema claro

| Loja (escuro) | Detalhes do jogo (escuro) | Opções (claro) |
|:---:|:---:|:---:|
| <img src="docs/img/loja-escuro.png" width="270" alt="Loja, aba Android, no tema escuro"> | <img src="docs/img/detalhes-escuro.png" width="270" alt="Detalhes do Shattered Pixel Dungeon no tema escuro"> | <img src="docs/img/opcoes-claro.png" width="270" alt="Opções de visual no tema claro"> |

Tema, cor de destaque, fundo e idioma ficam em **Opções › Visual**.

## O que ele faz

- **Duas telas:** em cima, a arte do console e do jogo. Embaixo, a biblioteca, as opções e o toque.
- **Loja:** jogos e ports que usam as duas telas, ports de PC, jogos Android de código aberto e homebrews de GB, GBC, GBA e NES. Ports que precisam dos arquivos do jogo usam os seus: o ZallOS não inclui ROMs nem jogos comerciais.
- **Jogos Android conferidos:** antes de instalar, a Loja compara o arquivo com o hash do GitHub ou a assinatura do F-Droid. [Como funciona e como adicionar jogos](docs/LOJA-ANDROID.md).
- **Emuladores:** baixa os oficiais, abre o jogo direto e fecha o emulador ao sair.
- **RetroAchievements:** últimas conquistas e progresso por jogo.
- **Saves na nuvem:** opcional, no seu Google Drive.
- **Apps:** ZallWeb (navegador com cursor no controle), ZallMusic (músicas do cartão), Comunidade (chat por idioma) e ZallArquivos (pastas e envio de jogos pelo PC).

## Compilar

Pelo terminal (precisa de JDK 17 ou 21: o Java 25 que vem com o Android Studio é novo demais para o Gradle 8.7):

```
gradlew assembleRelease
```

O APK sai em `app/build/outputs/apk/release/` (cerca de 2 MB). Pelo Android Studio, basta abrir esta pasta.

As capas vêm do libretro-thumbnails, sem login. Para usar também o ScreenScraper, coloque em `local.properties` as credenciais de desenvolvedor do ScreenScraper (pedidas no fórum do screenscraper.fr; são do app, não do usuário):

```
ss.devid=SEU_DEVID
ss.devpassword=SUA_SENHA_DEV
```

Instale no RG DS com `adb install app-release.apk`, ou copie o arquivo pelo cartão.

## Pastas no aparelho

| Caminho | O quê |
|---|---|
| `/sdcard/ZallOS/Roms/<sistema>/` (e `Roms/` no cartão) | jogos. Pastas: nds, 3ds, gba, gbc, gb, snes, nes, n64, md, ps1, psp, arcade |
| `/sdcard/ZallOS/Steam/<jogo>/` | arquivos dos seus jogos de PC, para os ports da Loja |
| `/sdcard/ZallOS/Capas/<sistema>/` | capas, fundos e logos baixados |
| `/sdcard/ZallOS/Loja/android-instalados.json` | jogos Android instalados pela Loja |
| `/sdcard/ZallOS/emulators.json` | (opcional) cópia editável de `app/src/main/assets/emulators.json` |
| `/sdcard/ZallOS/retroarch/zallos.cfg` | botões do RetroArch que o ZallOS gera |

## Primeira vez

A configuração inicial passa por: pasta do ZallOS (aparelho ou cartão), seus jogos, Wi-Fi, visual, emuladores, contas (todas opcionais) e capas. Dá para refazer em **Opções › Refazer configuração inicial**.

## Controles

O ZallOS usa os botões que o Android já reconhece e **não mexe na configuração de botões dos emuladores**.

| Botão | Ação |
|---|---|
| A | abrir ou jogar |
| B | voltar |
| X | conquistas, na lista de jogos |
| Y | favoritar, na lista de jogos |
| START | opções, no Início; configurações do jogo, na lista |
| L / R | trocar de aba |

A barra de baixo sempre mostra o que cada botão faz na tela atual.

Se A e B estiverem trocados no seu aparelho: **Opções › Botões no ZallOS**.

## Jogando

- **DS e 3DS** usam as duas telas.
- **Os outros sistemas e jogos Android** abrem só na tela de cima. A de baixo vira um painel com o tempo de jogo, as conquistas do RetroAchievements e, no RetroArch, **Salvar / Carregar estado, Slot e Menu**. Esses botões precisam de **Configurações › Rede › Comandos de rede** ligado no RetroArch.
- Ao abrir um jogo, um cartucho com a capa cai na tela de cima e entra no slot.

## Atualizações

O app procura versão nova uma vez por dia nos releases deste repositório e avisa. Também dá para procurar na hora em **Opções › Sistema**. Toda versão precisa ser assinada com a mesma chave (`signing.store` em `local.properties`).

## Emuladores

Em **Opções › Emuladores › Emuladores** (ou automaticamente na primeira vez que faltar algum), o ZallOS baixa o APK oficial da versão estável mais nova e o Android pede para confirmar a instalação:

| Emulador | Sistemas | De onde vem |
|---|---|---|
| SeedlessDS | DS | GitHub SapphireRhodonite/SeedlessDS |
| Pocket Native | 3DS | GitHub whovian64/pocket-native |
| Azahar | 3DS (alternativa) | GitHub azahar-emu/azahar (versão vanilla) |
| RetroArch | GBA, GB, GBC, SNES, NES, N64, MD, Arcade | buildbot.libretro.com (stable) |
| PPSSPP | PSP | ppsspp.org |
| DuckStation | PS1 | instale à parte; sem ele, o PS1 pode abrir no RetroArch |

O DraStic não é usado. Capas, fundos e logos vêm do **libretro-thumbnails** (sem login); ScreenScraper e SteamGridDB são opcionais. Os cores do RetroArch precisam ser baixados uma vez dentro do próprio RetroArch (**Atualizador online › Baixar núcleo**), porque o Android não deixa outro app colocar cores na pasta dele.

## English

ZallOS is a lightweight dual-screen frontend for the **Anbernic RG DS** (Android 10+), in English and Portuguese. [Download the latest APK](https://github.com/zall-os/ZallOS/releases/latest).

- **Two screens:** console and game art on top; library, options and touch at the bottom.
- **Store:** dual-screen games and ports, PC ports, open source Android games, and GB, GBC, GBA and NES homebrew. Ports that need game files use your own copy: no ROMs or commercial games are included.
- **Checked installs:** Android games are verified against the GitHub hash or F-Droid signature before installing.
- **Emulators:** downloads the official builds, launches games directly and closes the emulator when you quit.
- **RetroAchievements**, optional **cloud saves** in your own Google Drive, and built-in browser, music player, community chat and file manager.
- **Dark and light themes** with accent colors.

Change the language in **Options › Look › Language**.
