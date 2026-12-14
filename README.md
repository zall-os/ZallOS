# ZallOS — frontend de duas telas para o Anbernic RG DS

Um app Android leve, sem bibliotecas extras (só Kotlin e o próprio Android, tudo desenhado em Canvas).

- **Tela de cima:** banner do sistema com a arte ZallEngine, e no jogo: capa, logo, fundo apagado, tempo jogado e última vez.
- **Tela de baixo:** grade de sistemas, lista de jogos, opções e toque.
- **Só uma tela?** As duas telas ficam uma em cima da outra.

## Compilar

Pelo terminal (precisa de JDK 17 ou 21: o Java 25 que vem com o Android Studio é novo demais para o Gradle 8.7):

```
gradlew assembleRelease
```

O APK sai em `app/build/outputs/apk/release/` (cerca de 0,9 MB). Pelo Android Studio, basta abrir esta pasta.

Para as capas funcionarem, coloque em `local.properties` as credenciais de desenvolvedor do ScreenScraper (pedidas no fórum do screenscraper.fr; são do app, não do usuário):

```
ss.devid=SEU_DEVID
ss.devpassword=SUA_SENHA_DEV
```

Sem elas o app funciona, mas não baixa imagens. Instale no RG DS com `adb install app-release.apk`, ou copie o arquivo pelo cartão.

## Pastas no aparelho

| Caminho | O quê |
|---|---|
| `/sdcard/Roms/<sistema>/` (e `Roms/` no cartão) | jogos. Pastas: nds, 3ds, gba, gbc, gb, snes, nes, n64, md, ps1, psp, arcade |
| `/sdcard/ZallOS/media/<sistema>/covers, backgrounds, logos` | imagens baixadas do ScreenScraper |
| `/sdcard/ZallOS/emulators.json` | (opcional) cópia editável de `app/src/main/assets/emulators.json` |
| `/sdcard/ZallOS/retroarch/zallos.cfg` | botões do RetroArch que o ZallOS gera |

## Primeira vez

Abertura desenhada (ZallOS caindo e quicando + "Bem-vindo, <nome>!") e configuração inicial em 6 passos: nome do perfil, Wi-Fi, emuladores, RetroAchievements, capas e pronto. Dá para refazer em **Opções › Refazer configuração inicial**.

## Controles

O ZallOS usa os botões que o Android já reconhece e **não mexe na configuração de botões dos emuladores**.

| Botão | Ação |
|---|---|
| A | abrir ou jogar |
| B | voltar |
| Y | favoritar |
| START na lista de jogos | escolher capa, fundo ou logo (L/R trocam a aba) |

Se A e B estiverem trocados no seu aparelho: **Opções › Botões no ZallOS**.

## Jogando

- **DS e 3DS** usam as duas telas.
- **Os outros sistemas e jogos Android** abrem só na tela de cima. A de baixo vira um painel com o tempo de jogo, as conquistas do RetroAchievements e, no RetroArch, **Salvar / Carregar estado, Slot e Menu**. Esses botões precisam de **Configurações › Rede › Comandos de rede** ligado no RetroArch.
- Ao abrir um jogo, um cartucho com a capa cai na tela de cima e entra no slot.

## Atualizações

O app procura versão nova uma vez por dia nos releases deste repositório e avisa. Também há **Opções › Atualização**. Toda versão precisa ser assinada com a mesma chave (`signing.store` em `local.properties`).

## Emuladores

Em **Opções › Instalar emuladores** (ou automaticamente na primeira vez que faltar algum), o ZallOS baixa o APK oficial da versão estável mais nova e o Android pede para confirmar a instalação:

| Emulador | Sistemas | De onde vem |
|---|---|---|
| SeedlessDS | DS | GitHub SapphireRhodonite/SeedlessDS |
| Pocket Native | 3DS | GitHub whovian64/pocket-native |
| Azahar | 3DS (alternativa) | GitHub azahar-emu/azahar (versão vanilla) |
| RetroArch | GBA, GB, GBC, SNES, NES, N64, MD, PS1, Arcade | buildbot.libretro.com (stable) |
| PPSSPP | PSP | ppsspp.org |

O DraStic não é usado. Capas, fundos e logos vêm do **libretro-thumbnails** (sem login); o ScreenScraper só funciona com a chave de desenvolvedor dele. Os cores do RetroArch precisam ser baixados uma vez dentro do próprio RetroArch (**Atualizador online › Baixar núcleo**), porque o Android não deixa outro app colocar cores na pasta dele.

## Precisa testar no RG DS

- [ ] Qual tela o Android trata como principal. Se a lista aparecer em cima, use **Opções › Inverter as telas**.
- [ ] Se o botão Home chega até o app ou se o sistema o captura. A tela de aprender botões mostra isso.
- [ ] Abrir o jogo direto no **SeedlessDS** (extra `rom_uri`) e no **Azahar** (`EmulationActivity` + VIEW), tirados do código-fonte deles. O **Pocket Native** só tem a tela inicial, então o ZallOS abre o app. Ajuste em `/sdcard/ZallOS/emulators.json` sem recompilar.
- [ ] Os extras do melonDS (`uri`).
- [ ] SeedlessDS e Azahar: os botões ainda são configurados dentro deles (próxima etapa).

## Próximas etapas

RetroAchievements (conquistas na tela de cima), assistente da primeira vez, packs visuais dos sistemas e jogos Android com capa do ScreenScraper/SteamGridDB.
