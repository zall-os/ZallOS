# Loja do ZallOS: jogos Android

A aba **Android** da Loja instala jogos Android grátis e de código aberto, baixados direto da origem oficial (GitHub ou F-Droid). O ZallOS não hospeda nenhum APK.

## Como funciona no console

| Onde | Botão | O que faz |
|---|---|---|
| Grade | A | Abre os detalhes do jogo |
| Grade | X | Desinstala (se instalado) |
| Grade | Y | Troca o filtro: Todos, Instalados, PT-BR, RPG, Estratégia, Corrida, Plataforma, Puzzle |
| Grade | SELECT | Ordena por nome ou por gênero |
| Detalhes | A | Instala, ou abre o jogo se já estiver instalado |
| Detalhes | X | Desinstala |
| Detalhes | ◀ ▶ | Troca a foto grande da tela de cima |
| Detalhes | ↑ ↓ | Rola a descrição |

A tela de detalhes mostra versão (lida na origem na hora), tamanho, Android mínimo, idiomas (PT-BR em destaque), controles, gênero, origem, licença, o código-fonte e se o jogo foi testado no RG DS.

### Instalação

1. O ZallOS consulta a origem e pega o APK oficial mais novo (no GitHub, o de arm64 ou universal).
2. Baixa para a pasta temporária do ZallOS, mostrando o progresso.
3. **Confere o arquivo antes de instalar**, e recusa se algo não bater:
   - o tamanho é o anunciado pela origem;
   - **GitHub:** o SHA-256 é o publicado pelo GitHub (`digest` do release);
   - **F-Droid:** o certificado de assinatura é o listado em `certs` no catálogo;
   - é um APK válido e do pacote esperado.
4. Passa para o instalador do Android, que pede a confirmação dele (o ZallOS não pula essa etapa).
5. O APK baixado é apagado ao terminar, dê certo ou não. APKs que sobraram de versões antigas são apagados ao abrir o ZallOS.

### Desinstalação

O ZallOS avisa antes que o Android apaga o jogo **e os saves guardados dentro dele**, e depois abre a desinstalação do próprio Android, que pede outra confirmação. Nada do ZallOS, dos emuladores ou de outros jogos é tocado.

### Registro dos jogos instalados

`ZallOS/Loja/android-instalados.json`: pacote, nome, versão instalada, origem, fonte, licença, gênero, status, capa e data de instalação. É atualizado a cada busca de jogos. Fica separado das ROMs: os jogos Android não usam `ZallOS/Roms` nem as pastas dos emuladores.

## Como adicionar um jogo

O catálogo é `app/src/main/assets/android_games.json`. O ZallOS também baixa a versão do GitHub do projeto ao abrir a Loja, então um jogo novo aparece sem atualizar o app.

```json
{
 "id": "antimine",
 "pkg": "dev.lucanlm.antimine",
 "name": "Antimine",
 "src": {"fdroid": "dev.lucanlm.antimine"},
 "genre": "Puzzle", "genre_en": "Puzzle",
 "cats": ["puzzle"],
 "dev": "Lucas Nunes (lucasnlm)",
 "license": "GPL-3.0",
 "color": "#3FB27F", "icon": "atom",
 "langs": ["pt-BR", "en", "es", "+ outros"],
 "controls": "Toque",
 "rgds": "ok", "tested": "17.6.3 F",
 "note": "Testado no RG DS: …", "note_en": "Tested on the RG DS: …",
 "desc": "…", "desc_en": "…",
 "images": ["https://f-droid.org/repo/…/featureGraphic.png", "…/phoneScreenshots/1.png"],
 "minAndroid": "5.0",
 "source": "https://github.com/lucasnlm/antimine-android",
 "page": "https://f-droid.org/packages/dev.lucanlm.antimine",
 "certs": ["5b7e1417…"]
}
```

| Campo | Obrigatório | O que é |
|---|---|---|
| `id` | sim | Nome curto e único |
| `pkg` | sim | Nome do pacote Android (o APK é recusado se for outro) |
| `name` | sim | Nome mostrado |
| `src` | sim | `{"github": "dono/repo", "asset": "regex do APK"}` ou `{"fdroid": "pacote"}` |
| `genre`, `genre_en` | sim | Gênero mostrado, em português e inglês |
| `cats` | sim | Filtros: `rpg`, `estrategia`, `corrida`, `plataforma`, `puzzle`, `aventura` |
| `dev` | sim | Autor ou equipe |
| `license` | sim | Licença (SPDX) |
| `langs` | sim | Idiomas; `pt-BR` liga o selo PT |
| `desc`, `desc_en` | sim | Descrição curta |
| `images` | não | Capa e fotos (a primeira é a capa) |
| `controls` | sim | Controle, toque, teclado… |
| `rgds` | sim | `ok`, `parcial`, `nao` ou `?` (não testado) |
| `tested`, `note`, `note_en` | se testado | Versão testada e o que foi visto |
| `minAndroid` | sim | Android mínimo |
| `source`, `page` | sim | Código-fonte e página oficial de download |
| `certs` | **F-Droid: sim** | SHA-256 do certificado de assinatura (`signer` no `index-v2.json` do F-Droid) |
| `color`, `icon` | não | Cor e ícone pixel da capa gerada quando não há imagem |

Fontes aceitas: **GitHub** (preferida: o GitHub publica o hash de cada arquivo) e **F-Droid** (confere pela assinatura). Sites que bloqueiam acesso automático, como o itch.io, não servem.

## Licença: o que pode entrar

- Só jogos que o autor distribui de graça e cujo download é **oficial** (release do próprio projeto ou F-Droid).
- Código aberto (GPL, MIT, MPL, Apache…) ou permissão explícita do autor.
- **Não entram:** ROMs comerciais, APKs de terceiros ou modificados, fangames com personagens ou marcas de outras empresas (Mario, Sonic, Pokémon, FNAF…), jogos pagos.
- Jogos Android não se misturam com ROMs: nada vai para `ZallOS/Roms`.

## Teste de compatibilidade no RG DS (antes de marcar `"rgds": "ok"`)

1. **Baixar** pela Loja: a conferência de hash ou assinatura passa.
2. **Instalar**: o Android pede confirmação e o jogo instala.
3. **Abrir**: abre na tela de cima (640×480), a interface cabe e o texto é legível.
4. **Controles físicos**: direcional, A/B e Start funcionam no jogo, ou o toque basta. Testar no console de verdade: botões mandados pelo PC (adb) não chegam a vários jogos (libGDX).
5. **Fechar e reabrir**: volta ao ZallOS e abre de novo.
6. **Desinstalar** pela Loja: o pacote some, o ✓ some e os outros jogos, emuladores e o ZallOS continuam funcionando.

Se algum passo falhar, marque `"rgds": "parcial"` ou `"nao"` e escreva o motivo em `note`. Um jogo com `"nao"` não deve ficar no catálogo como compatível.

### Testados até agora

| Jogo | Origem | Resultado |
|---|---|---|
| Shattered Pixel Dungeon 4.0.4 | GitHub (hash ok) | ok: tela de cima, toque, fecha e reabre |
| Unciv 5.0.8 | GitHub (hash ok) | ok: feito para toque; PT-BR na primeira tela |
| Pixel Wheels 1.0.1 | F-Droid (assinatura ok) | ok: 16:9 com faixas pretas |
| Antimine 17.6.3 | F-Droid (assinatura ok) | ok: instala, abre, desinstala sem afetar os outros |
| Simon Tatham's Puzzles | GitHub (hash ok) | ok: 640×480 legível; só inglês |

Controles físicos desses jogos ainda precisam ser conferidos no console.
