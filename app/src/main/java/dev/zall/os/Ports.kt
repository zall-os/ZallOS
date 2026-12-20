package dev.zall.os

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Loja do ZallOS, em três abas:
 *  - 2 Telas: jogos que usam as duas telas do RG DS;
 *  - 1 Tela: ports de jogos de PC (usam os arquivos do SEU jogo, comprado na Steam/GOG) e jogos Android livres;
 *  - Homebrew: jogos novos de Game Boy, GBC, GBA e NES do Homebrew Hub, liberados pelos autores.
 * Tudo vem do lugar oficial de cada projeto (GitHub do port, F-Droid, scummvm.org, hh3.gbdev.io).
 * O ZallOS não baixa jogos comerciais: os ports precisam dos arquivos do jogo que você comprou.
 */
object Ports {
    enum class Tab(val label: String, val icon: String) { DUAL("2 Telas", "dual"), SINGLE("1 Tela", "ports"), ANDROID("Android", "and"), HOMEBREW("Homebrew", "homebrew") }

    sealed class Src {
        data class GitHub(val repo: String, val asset: String, val tag: String? = null) : Src()
        data class FDroid(val pkg: String) : Src()
        data class Page(val url: String, val rx: String) : Src()
        data class Rom(val url: String, val sys: String, val file: String) : Src()
    }

    data class Item(
        val id: String, val name: String, val genre: String, val desc: String, val color: Int, val icon: String,
        val src: Src, val pkgs: List<String> = emptyList(),
        /** o que é preciso do jogo original (null = é grátis, não precisa de nada) */
        val needs: String? = null,
        /** pasta em /ZallOS/Steam onde você põe os arquivos */
        val folder: String? = null,
        val steps: List<String> = emptyList(),
        val by: String = "", val license: String = "", val tags: List<String> = emptyList(),
        val shots: List<String> = emptyList(), val pt: Boolean = false, val extra: String? = null,
        /** jogos Android da Loja: ficha técnica e compatibilidade com o RG DS */
        val droid: Droid? = null,
    ) { val free get() = needs == null }

    /** ficha de um jogo Android (assets/android_games.json) */
    data class Droid(
        val langs: List<String>, val minAndroid: String, val controls: String, val cats: List<String>,
        /** ok = testado e aprovado no RG DS; parcial = funciona com ressalvas; nao = não funciona; ? = ainda não testado */
        val rgds: String, val tested: String, val note: String,
        val source: String, val page: String, val origin: String,
        /** SHA-256 dos certificados de assinatura aceitos (F-Droid); vazio = confere pelo hash do GitHub */
        val certs: List<String>,
    )

    // ---------------- 2 telas ----------------
    private const val THOR = " Feito para o AYN Thor: no RG DS o painel de cima pode ficar mais apertado."
    private const val HEAVY = " Pesado: no RG DS pode rodar abaixo de 60 fps."
    /** port que usa a ROM do seu cartucho */
    private fun rom(id: String, name: String, genre: String, desc: String, color: Int, icon: String, repo: String, rom: String, folder: String, heavy: Boolean = false, dual: Boolean = true, pt: Boolean = false, asset: String = "\\.apk$") =
        Item(id, name, genre, desc + (if (dual) THOR else "") + (if (heavy) HEAVY else ""), color, icon, Src.GitHub(repo, asset),
            needs = "A ROM do seu cartucho ($rom)", folder = folder,
            steps = listOf("Faça o dump do seu cartucho/disco e copie a ROM ($rom) para ZallOS/Steam/$folder",
                "Aperte A aqui para baixar e instalar",
                "Abra o jogo: na primeira vez ele pede a ROM; escolha a de ZallOS/Steam/$folder"),
            by = repo.substringBefore('/'), license = "código aberto", tags = listOfNotNull(if (dual) "2 telas" else null, if (heavy) "Pesado" else null), pt = pt)
    /** port que usa os arquivos do seu jogo de PC */
    private fun pc(id: String, name: String, genre: String, desc: String, color: Int, icon: String, repo: String, store: String, folder: String, what: String, heavy: Boolean = false, dual: Boolean = true, pt: Boolean = false, asset: String = "\\.apk$") =
        Item(id, name, genre, desc + (if (dual) THOR else "") + (if (heavy) HEAVY else ""), color, icon, Src.GitHub(repo, asset),
            needs = "$name da $store", folder = folder,
            steps = listOf("No PC, abra a pasta do jogo (Steam: botão direito › Gerenciar › Ver arquivos locais)",
                "Copie $what para ZallOS/Steam/$folder no RG DS",
                "Aperte A aqui para baixar e instalar",
                "Abra o jogo e escolha a pasta ZallOS/Steam/$folder quando ele pedir"),
            by = repo.substringBefore('/'), license = "código aberto", tags = listOfNotNull(if (dual) "2 telas" else null, if (heavy) "Pesado" else null), pt = pt)

    private val dual = listOf(
        Item("stardew", "Stardew Valley", "Fazenda / RPG", "A versão de PC com SMAPI pelo Cinderbox. Tela de baixo: o jogo. Tela de cima: painel com relógio, mapa e informações do dia (mod Thor Dual Screen). O ZallOS põe junto o mod ZallOS Scale, que deixa a interface do tamanho da tela de 640×480.",
            0xFF4FA83D.toInt(), "farm", Src.GitHub("Ekyso/Cinderbox", "Cinderbox.*\\.apk$"), listOf("com.game.cinderbox"),
            needs = "Stardew Valley da Steam (ou GOG)", folder = "Stardew Valley",
            steps = listOf(
                "No PC, abra a pasta do jogo na Steam: botão direito no Stardew › Gerenciar › Ver arquivos locais",
                "Compacte a pasta inteira em .zip e copie para ZallOS/Steam/Stardew Valley no RG DS",
                "Aperte A aqui: o ZallOS instala o Cinderbox e já deixa os mods de 2 telas e de tamanho prontos",
                "Abra o Cinderbox › Desktop (Zip/Steam) › Select Zip File › escolha o .zip",
                "Na primeira vez o carregamento demora: se o Android perguntar, toque em Aguardar"),
            by = "Ekyso · hung-eggie-do-covergo", license = "Cinderbox · GPL-3.0", tags = listOf("2 telas", "mods", "SMAPI"), pt = true,
            extra = "hung-eggie-do-covergo/stardew-thor-dual-screen"),
        pc("balatro", "Balatro", "Cartas / roguelike", "Pôquer roguelike: monte mãos absurdas com curingas. Na versão 2 telas a mão, a loja e os pacotes vão para a tela de cima.", 0xFFE0434E.toInt(), "cards",
            "rosbean/balatro-dualscreen", "Steam", "Balatro", "o Balatro.exe", pt = true),
        rom("zelda3ds", "Zelda: A Link to the Past", "Aventura", "O Zelda de Super Nintendo refeito nativo, com mapa, inventário e save states na tela de cima.", 0xFF3B9C3F.toInt(), "snes",
            "samyost1/zelda3-android", ".sfc do A Link to the Past", "Zelda 3").let { it.copy(pkgs = it.pkgs + "com.dishii.zelda3") },
        rom("tmc", "Zelda: The Minish Cap", "Aventura", "O Minish Cap refeito nativo, com mapa, inventário e equipamento na tela de cima.", 0xFF4FB26A.toInt(), "gba",
            "samyost1/tmc-android", "baserom.gba (EUA)", "Minish Cap").let { it.copy(pkgs = it.pkgs + "dev.picori.tmc") },
        rom("oracles", "Zelda: Oracle of Ages / Seasons", "Aventura", "Os dois Oracles refeitos nativos, com mapa e inventário na tela de cima.", 0xFF7A4FD6.toInt(), "gbc",
            "kirby-letsgo/oracles-decomp", ".gbc dos Oracles", "Zelda Oracles"),
        rom("emerald", "Pokémon Emerald", "RPG", "O Emerald refeito com menus de batalha no estilo da 4ª geração, time, mochila e mapa na tela de cima.", 0xFF1FA463.toInt(), "gba",
            "Goldoire/pokeemerald-dualscreen", ".gba do Emerald (EUA/Europa)", "Pokemon Emerald", pt = false),
        rom("gbads", "GBA-DS (Pokémon e outros)", "Emulador GBA", "mGBA com 2 telas: em jogos compatíveis (vários Pokémon e outros) mostra mapa, time e menus na tela de cima.", 0xFF7B5CFF.toInt(), "gba",
            "kyannon/gba-ds", ".gba dos seus jogos", "GBA-DS").let { it.copy(desc = it.desc.replace(THOR, " Feito e testado no RG DS Plus."), tags = listOf("2 telas", "Feito p/ RG DS")) },
        rom("supermetroid", "Super Metroid", "Ação / exploração", "Super Metroid com mapa ao vivo, itens e munição na tela de cima.", 0xFFD04A4A.toInt(), "snes",
            "Raekwon1603/super_metroid-android", ".sfc do Super Metroid", "Super Metroid"),
        rom("earthbound", "EarthBound", "RPG", "EarthBound nativo com mapa ao vivo, grupo, inventário e objetivos na tela de cima.", 0xFFE07A2E.toInt(), "snes",
            "dylosama/EarthboundDS", ".sfc do EarthBound", "EarthBound"),
        rom("lodis", "Tactics Ogre: Knight of Lodis", "Estratégia", "Recompilação do GBA com informações das unidades e inventário na tela de cima.", 0xFF8A5A2B.toInt(), "gba",
            "lucdubois/KnightOfLodisRecomp", ".gba do Knight of Lodis", "Knight of Lodis"),
        rom("legacygoku", "DBZ: Legacy of Goku I, II e Buu's Fury", "Ação / RPG", "A trilogia de GBA com inventário e equipamento na tela de cima (precisa também da BIOS do GBA).", 0xFFF28C1E.toInt(), "gba",
            "erpiopio/LegacyTrilogy-Thor", ".gba dos jogos + BIOS", "Legacy of Goku"),
        rom("ctr", "Crash Team Racing", "Corrida", "CTR nativo com mapa da pista, posições, itens e tempo na tela de cima.", 0xFFF28C1E.toInt(), "kart",
            "igawa6/ctr-native-android", ".bin ou .chd do seu disco", "CTR"),
        rom("tomba2", "Tomba! 2", "Plataforma", "Recompilação do PS1 com itens, eventos e um guia na tela de cima.", 0xFFFF7AB8.toInt(), "ps1",
            "igawa6/Tomba2RecompDS", "imagem do seu disco", "Tomba 2"),
        pc("ff6", "Final Fantasy VI", "RPG", "A versão de PC recompilada nativa, com grupo, local e HP dos inimigos na tela de cima.", 0xFF7B5CFF.toInt(), "sword",
            "GeigeeTech/AtmaRecomp", "Steam (versão de 2015)", "Final Fantasy VI", "a pasta inteira do jogo"),
        pc("ff7", "Final Fantasy VII", "RPG", "A versão de PC recompilada nativa, com grupo, local, HP dos inimigos e menus na tela de cima.", 0xFF2F8CFF.toInt(), "sword",
            "bhuiyah/ff7-recomp-android", "Steam", "Final Fantasy VII", "a pasta inteira do jogo"),
        pc("ff8", "Final Fantasy VIII", "RPG", "A versão de PC recompilada nativa, com GFs, junções e menus na tela de cima.", 0xFF3B82F6.toInt(), "sword",
            "bhuiyah/ff8-recomp-android", "Steam (2013 ou Remastered)", "Final Fantasy VIII", "a pasta inteira do jogo"),
        pc("re2", "Resident Evil 2", "Terror", "A versão de PC de 1998 recompilada nativa, com mapa ao vivo, itens e condição na tela de cima.", 0xFF8B1E1E.toInt(), "atom",
            "RetroWave64/re2-recomp", "GOG", "Resident Evil 2", "a pasta inteira do jogo"),
        pc("re3", "Resident Evil 3", "Terror", "A versão de PC de 1999 recompilada nativa, com mapa ao vivo, itens e condição na tela de cima.", 0xFF6B1616.toInt(), "atom",
            "RetroWave64/re3-recomp", "GOG", "Resident Evil 3", "a pasta inteira do jogo"),
        pc("hlds", "Half-Life (2 telas)", "Tiro", "Xash3D com o painel HEV: vida, armadura, armas e munição na tela de cima.", 0xFFF28C1E.toInt(), "lambda",
            "harmssi/thor-halflife", "Steam", "Half-Life", "a pasta valve (vai para /sdcard/xash/valve)"),
        pc("fo2ds", "Fallout 2 (2 telas)", "RPG", "Fallout 2 CE com mapa ao vivo, inventário, ficha e Pip-Boy na tela de cima.", 0xFFC48A2C.toInt(), "atom",
            "sirbilliams/Fallout2Ce-Dualscreen-Android", "Steam ou GOG", "Fallout 2", "master.dat, critter.dat, patch000.dat e a pasta data"),
        pc("d2", "Diablo II", "Ação / RPG", "Diablo II: LoD com personagem, habilidades, missões e inventário na tela de cima.", 0xFF8B1E1E.toInt(), "sword",
            "harmssi/thor-d2", "Battle.net / CD", "Diablo II", "os arquivos .mpq do jogo"),
        pc("caesar3", "Caesar III", "Construção de cidades", "Augustus com minimapa, botões de construção, avaliações e mensagens na tela de cima.", 0xFFD9B44A.toInt(), "castle",
            "simonbrtrnd/augustus-thor", "Steam, GOG ou CD", "Caesar III", "a pasta inteira do jogo"),
        pc("themehospital", "Theme Hospital", "Gerenciamento", "CorsixTH com os controles de construção, equipe e salas na tela de cima.", 0xFF21B573.toInt(), "castle",
            "mrmushrooms11/themehospitalthor", "GOG ou EA", "Theme Hospital", "a pasta inteira do jogo"),
        pc("ftl", "FTL: Faster Than Light", "Estratégia", "FTL nativo com sistemas da nave, tripulação e armas na tela de cima.", 0xFF6B7585.toInt(), "ports",
            "mrmushrooms11/FTLDS", "Steam ou GOG", "FTL", "a pasta inteira do jogo"),
        pc("brotato", "Brotato", "Ação / roguelite", "Brotato nativo, com vida, onda, armas e status na tela de cima. Aceita mods da Workshop.", 0xFFE07A2E.toInt(), "cave",
            "minic00pers/TwiceBaked", "Steam", "Brotato", "a pasta inteira do jogo", pt = true),
    )

    // ---------------- 1 tela: ports (precisam dos arquivos do jogo) ----------------
    private val ports = listOf(
        Item("diablo", "Diablo", "Ação / RPG", "DevilutionX: o Diablo original refeito para rodar nativo, em 640×480 de verdade, perfeito para a tela do RG DS. Sem os arquivos, dá para jogar a demo grátis (Spawn).",
            0xFFB3261E.toInt(), "sword", Src.GitHub("diasurgical/devilutionX", "android\\.apk$"), listOf("org.diasurgical.devilutionx"),
            needs = "DIABDAT.MPQ do Diablo (GOG ou o CD)", folder = "Diablo",
            steps = listOf("Copie o arquivo DIABDAT.MPQ do jogo para ZallOS/Steam/Diablo",
                "Abra o DevilutionX e siga a tela dele para importar o DIABDAT.MPQ (ou, pelo PC, copie para Android/data/org.diasurgical.devilutionx/files)",
                "Sem o jogo? O DevilutionX oferece baixar a demo grátis (Spawn)"),
            by = "diasurgical", license = "Sustainable Use License", tags = listOf("640×480", "controle"), pt = true),
        Item("fallout1", "Fallout", "RPG", "Fallout Community Edition: o Fallout 1 refeito para rodar nativo em celulares, com controle e tela de 640×480.",
            0xFF8FA33A.toInt(), "atom", Src.GitHub("alexbatalov/fallout1-ce", "android\\.apk$"), listOf("com.alexbatalov.fallout1ce"),
            needs = "Fallout da Steam ou GOG", folder = "Fallout",
            steps = listOf("No PC, copie master.dat, critter.dat e a pasta data do Fallout (Steam: Ver arquivos locais) para ZallOS/Steam/Fallout",
                "Abra o Fallout CE e escolha a pasta ZallOS/Steam/Fallout quando ele pedir"),
            by = "alexbatalov", license = "Sustainable Use License", tags = listOf("640×480")),
        Item("fallout2", "Fallout 2", "RPG", "Fallout 2 Community Edition: o Fallout 2 refeito para rodar nativo, com correções e suporte a controle.",
            0xFFC48A2C.toInt(), "atom", Src.GitHub("alexbatalov/fallout2-ce", "android\\.apk$"), listOf("com.alexbatalov.fallout2ce"),
            needs = "Fallout 2 da Steam ou GOG", folder = "Fallout 2",
            steps = listOf("No PC, copie master.dat, critter.dat, patch000.dat e a pasta data do Fallout 2 para ZallOS/Steam/Fallout 2",
                "Abra o Fallout 2 CE e escolha a pasta ZallOS/Steam/Fallout 2 quando ele pedir"),
            by = "alexbatalov", license = "Sustainable Use License", tags = listOf("640×480")),
        Item("homm3", "Heroes of Might and Magic III", "Estratégia por turnos", "VCMI: o Heroes 3 refeito do zero, com interface que se adapta a telas pequenas.",
            0xFF2F6FD6.toInt(), "castle", Src.GitHub("vcmi/vcmi", "arm64-v8a\\.apk$"), listOf("is.xyz.vcmi", "eu.vcmi.vcmi"),
            needs = "Heroes 3 Complete (GOG) — a versão HD da Steam não serve", folder = "Heroes 3",
            steps = listOf("No PC, copie as pastas Data, Maps e Mp3 do Heroes 3 Complete para ZallOS/Steam/Heroes 3",
                "Abra o VCMI › Importar dados › escolha a pasta ZallOS/Steam/Heroes 3"),
            by = "VCMI Team", license = "GPL-2.0", tags = listOf("turnos", "toque")),
        Item("halflife", "Half-Life", "Tiro em primeira pessoa", "Xash3D FWGS: motor livre que roda o Half-Life original e muitos mods dele.",
            0xFFF28C1E.toInt(), "lambda", Src.GitHub("FWGS/xash3d-fwgs", "android\\.apk$", tag = "continuous"), listOf("su.xash.engine", "su.xash.engine.test"),
            needs = "Half-Life da Steam", folder = "Half-Life",
            steps = listOf("No PC, copie a pasta valve do Half-Life (Steam: Ver arquivos locais) para ZallOS/Steam/Half-Life",
                "Abra o Xash3D uma vez e dê a permissão de arquivos",
                "Mova a pasta valve para a pasta xash na raiz do cartão (/sdcard/xash/valve)"),
            by = "FWGS", license = "GPL-3.0", tags = listOf("3D", "mods")),
        Item("scummvm", "ScummVM", "Aventuras clássicas", "Roda dezenas de aventuras point-and-click: Monkey Island, Broken Sword, Day of the Tentacle… Vários estão na Steam. Tem também jogos grátis no site do ScummVM.",
            0xFF4CAF50.toInt(), "monkey", Src.Page("https://www.scummvm.org/downloads/", "https://downloads\\.scummvm\\.org/frs/scummvm/[0-9.]+/scummvm-[0-9.]+-android-arm64-v8a\\.apk"), listOf("org.scummvm.scummvm"),
            needs = "Os arquivos das aventuras (Steam/GOG) ou os grátis do scummvm.org", folder = "ScummVM",
            steps = listOf("Copie a pasta de cada aventura para ZallOS/Steam/ScummVM",
                "No ScummVM: Adicionar jogo › escolha a pasta da aventura",
                "Grátis e liberados: Beneath a Steel Sky, Flight of the Amazon Queen e Drascula (scummvm.org › Games)"),
            by = "ScummVM Team", license = "GPL-3.0", tags = listOf("4:3", "PT-BR em vários"), pt = true),
        Item("cavestory", "Cave Story", "Ação / plataforma", "doukutsu-rs: o motor do Cave Story refeito, com suporte a controle. Funciona com o Cave Story grátis original ou o Cave Story+ da Steam.",
            0xFFD04A4A.toInt(), "cave", Src.GitHub("doukutsu-rs/doukutsu-rs", "universal\\.apk$"), listOf("io.github.doukutsu_rs"),
            needs = "A pasta data do Cave Story (grátis no cavestory.org ou do Cave Story+ da Steam)", folder = "Cave Story",
            steps = listOf("Copie a pasta data do Cave Story para ZallOS/Steam/Cave Story",
                "Abra o doukutsu-rs: na primeira vez ele mostra onde colocar a pasta data"),
            by = "doukutsu-rs", license = "MIT", tags = listOf("pixel art")),
    )

    private val portsRom = listOf(
        rom("soh1", "Zelda: Ocarina of Time", "Aventura 3D", "Ship of Harkinian: o Ocarina of Time refeito para rodar nativo, com melhorias, 60 fps e mods.", 0xFF2E9E5B.toInt(), "n64",
            "Waterdish/Shipwright-Android", ".z64 do Ocarina of Time", "Zelda OoT", heavy = true, dual = false).let { it.copy(desc = it.desc + " Deixe a resolução interna em 1x e 30 fps.") },
        rom("2s2h", "Zelda: Majora's Mask", "Aventura 3D", "2 Ship 2 Harkinian: o Majora's Mask refeito para rodar nativo, com melhorias.", 0xFF7A4FD6.toInt(), "n64",
            "Waterdish/2ship2harkinian-Android", ".z64 do Majora's Mask (MM.z64)", "Zelda MM", heavy = true, dual = false).let { it.copy(desc = it.desc + " Deixe a resolução interna em 1x e 30 fps.") },
    )

    fun list(tab: Tab, filter: Int = 0): List<Item> = when (tab) {
        Tab.DUAL -> dual
        Tab.SINGLE -> portsRom + ports
        Tab.ANDROID -> droidList(filter)
        Tab.HOMEBREW -> homebrew(filter)
    }

    fun filters(tab: Tab): List<String> = when (tab) {
        Tab.DUAL -> listOf("Todos")
        Tab.SINGLE -> listOf("Todos")
        Tab.ANDROID -> DROID_FILTERS.map { it.first }
        Tab.HOMEBREW -> HB_FILTERS.map { it.first }
    }

    // ---------------- jogos Android ----------------
    /** filtros da aba Android: todos, instalados (a biblioteca da Loja), em português e por gênero */
    private val DROID_FILTERS = listOf("Todos" to "", "Instalados" to "@inst", "PT-BR" to "@pt", "RPG" to "rpg", "Estratégia" to "estrategia",
        "Corrida" to "corrida", "Plataforma" to "plataforma", "Puzzle" to "puzzle")
    @Volatile var droidGames: List<Item> = emptyList(); private set
    @Volatile private var droidJson: String? = null
    /** pacotes da Loja instalados agora (atualizado a cada busca de jogos) */
    @Volatile var droidInstalled: Set<String> = emptySet(); private set
    /** ordem da lista: nome ou gênero */
    @Volatile var droidByGenre = false
    private const val DROID_URL = "https://raw.githubusercontent.com/zall-os/ZallOS/main/app/src/main/assets/android_games.json"

    private fun droidList(f: Int): List<Item> {
        val key = DROID_FILTERS.getOrNull(f)?.second ?: ""
        val l = droidGames.filter { when (key) { "" -> true; "@inst" -> it.pkgs.any { p -> p in droidInstalled }; "@pt" -> it.pt; else -> it.droid?.cats?.contains(key) == true } }
        return if (droidByGenre) l.sortedWith(compareBy({ it.genre.lowercase() }, { it.name.lowercase() })) else if (key == "@inst") l.sortedBy { it.name.lowercase() } else l
    }

    fun loadAndroid(ctx: Context) {
        val local = runCatching { ctx.assets.open("android_games.json").bufferedReader().use { it.readText() } }.getOrNull()
        val cached = runCatching { File(ctx.filesDir, "android_games.json").readText() }.getOrNull()
        for (j in listOfNotNull(local, cached)) parseAndroid(j)?.let { if (it.size >= droidGames.size) { droidGames = it; droidJson = j } }
        refreshInstalled(ctx)
    }
    /** relê o catálogo no idioma novo */
    fun relangAndroid() { droidJson?.let { j -> parseAndroid(j)?.let { droidGames = it } } }
    /** catálogo mais novo do GitHub do ZallOS (jogo novo entra sem atualizar o app) */
    fun refreshAndroid(ctx: Context, done: () -> Unit) = Thread {
        runCatching {
            val j = get(DROID_URL); val l = parseAndroid(j) ?: return@runCatching
            if (l.size >= droidGames.size) { droidGames = l; droidJson = j; File(ctx.filesDir, "android_games.json").writeText(j); done() }
        }
    }.start()
    fun refreshInstalled(ctx: Context) { val pm = ctx.packageManager
        droidInstalled = droidGames.flatMap { it.pkgs }.filter { p -> runCatching { pm.getPackageInfo(p, 0) }.isSuccess }.toSet() }

    private fun parseAndroid(j: String): List<Item>? = runCatching {
        val arr = JSONObject(j).getJSONArray("games"); val en = Tr.en
        (0 until arr.length()).map { i ->
            val g = arr.getJSONObject(i)
            fun loc(k: String) = (if (en) g.optString(k + "_en") else "").ifEmpty { g.optString(k) }
            fun strs(k: String) = g.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            val s = g.getJSONObject("src")
            val src = if (s.has("fdroid")) Src.FDroid(s.getString("fdroid")) else Src.GitHub(s.getString("github"), s.optString("asset", "\\.apk$"))
            val langs = strs("langs")
            Item(g.getString("id"), g.getString("name"), loc("genre"), loc("desc"),
                runCatching { android.graphics.Color.parseColor(g.optString("color")) }.getOrDefault(0xFF3FB27F.toInt()), g.optString("icon", "and"),
                src, listOf(g.getString("pkg")), by = g.optString("dev"), license = g.optString("license"),
                tags = listOfNotNull(loc("genre").substringBefore(" · ")), shots = strs("images"), pt = "pt-BR" in langs,
                droid = Droid(langs, g.optString("minAndroid"), g.optString("controls"), strs("cats"), g.optString("rgds", "?"), g.optString("tested"), loc("note"),
                    g.optString("source"), g.optString("page"), if (s.has("fdroid")) "F-Droid" else "GitHub", strs("certs")))
        }
    }.getOrNull()

    /** versão, tamanho e endereço do APK oficial (e o hash, quando a origem publica) */
    data class Pack(val url: String, val version: String, val size: Long, val sha256: String?)
    private val packs = java.util.concurrent.ConcurrentHashMap<String, Pack>()
    fun pack(it: Item): Pack? = packs[it.id]
    fun resolvePack(it: Item, done: () -> Unit) { if (packs.containsKey(it.id)) return; Thread { runCatching { packs[it.id] = packOf(it); done() } }.start() }
    fun packOf(it: Item): Pack = when (val s = it.src) {
        is Src.FDroid -> {
            val o = JSONObject(get("https://f-droid.org/api/v1/packages/${s.pkg}")); val vc = o.getLong("suggestedVersionCode")
            val ps = o.getJSONArray("packages"); val name = (0 until ps.length()).map { ps.getJSONObject(it) }.firstOrNull { it.getLong("versionCode") == vc }?.optString("versionName") ?: vc.toString()
            val url = "https://f-droid.org/repo/${s.pkg}_$vc.apk"
            val len = runCatching { (URL(url).openConnection() as HttpURLConnection).run { requestMethod = "HEAD"; instanceFollowRedirects = true; connectTimeout = 10000; contentLengthLong.also { disconnect() } } }.getOrDefault(-1L)
            Pack(url, name, len, null)
        }
        is Src.GitHub -> {
            val rels = JSONArray(get("https://api.github.com/repos/${s.repo}/releases?per_page=10")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            val rx = Regex(s.asset)
            rels.firstNotNullOfOrNull { rel ->
                val a = rel.getJSONArray("assets"); val hits = (0 until a.length()).map { a.getJSONObject(it) }.filter { rx.containsMatchIn(it.getString("name")) }
                val best = hits.firstOrNull { Regex("(?i)arm64|aarch64|universal").containsMatchIn(it.getString("name")) && !Regex("(?i)x86").containsMatchIn(it.getString("name")) }
                    ?: hits.firstOrNull { !Regex("(?i)x86|armeabi|v7a").containsMatchIn(it.getString("name")) } ?: hits.firstOrNull()
                best?.let { b -> Pack(b.getString("browser_download_url"), rel.getString("tag_name").removePrefix("v"), b.optLong("size", -1),
                    b.optString("digest").removePrefix("sha256:").takeIf { d -> d.length == 64 }) }
            } ?: throw IllegalStateException("não achei o APK no GitHub")
        }
        else -> throw IllegalStateException("origem desconhecida")
    }

    /**
     * Confere o APK baixado antes de instalar: é um APK válido, do pacote certo, do tamanho anunciado, com o hash
     * publicado pela origem (GitHub) e assinado pelo certificado esperado (F-Droid). Senão, recusa.
     */
    fun verify(ctx: Context, it: Item, p: Pack, apk: File) {
        if (p.size > 0 && apk.length() != p.size) throw IllegalStateException("tamanho diferente do oficial")
        p.sha256?.let { want -> if (sha256(apk) != want.lowercase()) throw IllegalStateException("arquivo diferente do oficial (hash)") }
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(apk.path, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES or android.content.pm.PackageManager.GET_SIGNATURES)
            ?: throw IllegalStateException("o arquivo não é um APK válido")
        if (info.packageName !in it.pkgs) throw IllegalStateException("o APK é de outro app (${info.packageName})")
        val certs = it.droid?.certs.orEmpty()
        if (certs.isNotEmpty()) {
            @Suppress("DEPRECATION")
            val sigs = info.signingInfo?.apkContentsSigners ?: info.signatures ?: emptyArray()
            val got = sigs.map { s -> java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { b -> "%02x".format(b) } }
            if (got.none { g -> g in certs }) throw IllegalStateException("assinatura diferente da oficial")
        }
    }
    private fun sha256(f: File): String { val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp -> val buf = ByteArray(1 shl 16); while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) } }

    /** registro dos jogos Android instalados pela Loja: ZallOS/Loja/android-instalados.json (para consultar e fazer backup) */
    fun syncRegistry(ctx: Context) = runCatching {
        refreshInstalled(ctx)
        val pm = ctx.packageManager; val arr = JSONArray()
        for (it in droidGames) for (p in it.pkgs) {
            val pi = runCatching { pm.getPackageInfo(p, 0) }.getOrNull() ?: continue
            @Suppress("DEPRECATION")
            arr.put(JSONObject().put("pacote", p).put("nome", it.name).put("versao", pi.versionName ?: pi.versionCode.toString())
                .put("origem", it.droid?.page ?: "").put("fonte", it.droid?.origin ?: "").put("licenca", it.license).put("genero", it.genre)
                .put("status", "instalado").put("capa", it.shots.firstOrNull() ?: "").put("instalado_em", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(pi.firstInstallTime))))
        }
        val dir = File(Catalog.userDir(), "Loja").apply { mkdirs() }
        File(dir, "android-instalados.json").writeText(JSONObject().put("jogos", arr).toString(1))
    }

    // ---------------- Homebrew Hub ----------------
    private val HB_FILTERS = listOf("Todos" to "", "GB" to "platform=GB", "GBC" to "platform=GBC", "GBA" to "platform=GBA", "NES" to "platform=NES",
        "Ação" to "tags=action", "Puzzle" to "tags=puzzle", "RPG" to "tags=rpg", "Plataforma" to "tags=platform")
    private val HB_SYS = mapOf("GB" to "gb", "GBC" to "gbc", "GBA" to "gba", "NES" to "nes")
    private val hb = HashMap<Int, MutableList<Item>>()
    private val hbPages = HashMap<Int, Int>()
    private val hbTotal = HashMap<Int, Int>()
    @Volatile private var hbLoading = false
    var hbError: String? = null; private set

    fun homebrew(f: Int): List<Item> = synchronized(hb) { hb[f]?.toList() ?: emptyList() }
    fun hbTotal(f: Int) = hbTotal[f]
    fun hbMore(f: Int) = (hbTotal[f] ?: 1) > homebrew(f).size
    fun hbBusy() = hbLoading

    /** baixa a próxima página (30 jogos) do filtro; chama done na thread de fundo */
    fun loadHomebrew(f: Int, done: () -> Unit) {
        if (hbLoading || !hbMore(f)) return
        hbLoading = true
        Thread {
            runCatching {
                val page = (hbPages[f] ?: 0) + 1
                val q = HB_FILTERS[f].second
                val o = JSONObject(get("https://hh3.gbdev.io/api/search?typetag=game&sort=date&order=desc&page_size=30&page=$page" + if (q.isEmpty()) "" else "&$q"))
                hbTotal[f] = o.optInt("results")
                val arr = o.optJSONArray("entries") ?: JSONArray()
                val items = (0 until arr.length()).mapNotNull { hbItem(arr.getJSONObject(it)) }
                synchronized(hb) { hb.getOrPut(f) { ArrayList() }.addAll(items) }
                hbPages[f] = page; hbError = null
            }.onFailure { hbError = "Não consegui abrir o Homebrew Hub (${it.message})" }
            hbLoading = false; done()
        }.start()
    }

    private fun hbItem(e: JSONObject): Item? {
        val plat = e.optString("platform"); val sys = HB_SYS[plat] ?: return null
        val base = "https://hh3.gbdev.io/static/${e.optString("basepath")}/entries/${e.optString("slug")}/"
        val files = e.optJSONArray("files") ?: return null
        val file = (0 until files.length()).map { files.getJSONObject(it) }.let { fs -> fs.firstOrNull { it.optBoolean("default") } ?: fs.firstOrNull { it.optBoolean("playable") } ?: fs.firstOrNull() } ?: return null
        val fname = file.optString("filename").takeIf { it.isNotEmpty() } ?: return null
        val shots = e.optJSONArray("screenshots")?.let { s -> (0 until s.length()).map { base + s.getString(it) } } ?: emptyList()
        val tags = e.optJSONArray("tags")?.let { t -> (0 until t.length()).map { t.getString(it).lowercase().replace('-', ' ') } }?.filter { ':' !in it && it != "open source" }?.distinct()?.map { it.replaceFirstChar(Char::uppercase) } ?: emptyList()
        // "developer" pode ser texto, um objeto ou uma lista de objetos
        val dev = when (val d = e.opt("developer")) {
            is JSONObject -> d.optString("name")
            is JSONArray -> (0 until d.length()).mapNotNull { i -> d.optJSONObject(i)?.optString("name") ?: d.optString(i) }.filter { it.isNotEmpty() }.joinToString(", ")
            else -> d?.toString() ?: ""
        }
        val color = Catalog.sys(sys)?.color ?: 0xFF5ED6C6.toInt()
        return Item("hb:" + e.optString("slug"), e.optString("title"), plat + (tags.firstOrNull()?.let { " · $it" } ?: ""),
            e.optString("description").replace(Regex("\\s+"), " ").take(600), color, sys,
            Src.Rom(base + fname, sys, fname), by = dev + (e.optString("date").take(4).takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
            license = e.optString("gameLicense"), tags = tags.take(3), shots = shots)
    }

    // ---------------- instalado? ----------------
    /** pacotes Android dos jogos da loja (entram em Jogos Android mesmo sem a marca de "jogo") */
    /** port feito para o AYN Thor: no RG DS abre na tela de cima (o Balatro já vem certo) */
    fun flipOnRgds(ctx: Context, pkg: String?): Boolean {
        val it = pkg?.let { p -> itemFor(ctx, p) } ?: return false
        return it.id != "balatro" && (THOR.trim() in it.desc || it.id == "stardew")
    }

    /** o port/jogo da Loja que instalou este app (para mostrar a arte dele em vez do ícone do app) */
    fun itemFor(ctx: Context, pkg: String): Item? { val st = Store(ctx); return (dual + portsRom + ports + droidGames).firstOrNull { pkg in it.pkgs || st.portPkg(it.id) == pkg } }
    fun allPkgs(ctx: Context): Set<String> { val st = Store(ctx); return (dual + portsRom + ports + droidGames).flatMap { it.pkgs + listOfNotNull(st.portPkg(it.id)) }.toSet() }

    fun pkgOf(ctx: Context, it: Item): String? {
        val pm = ctx.packageManager
        val known = Store(ctx).portPkg(it.id)
        return (listOfNotNull(known) + it.pkgs).firstOrNull { p -> pm.getLaunchIntentForPackage(p) != null }
    }
    fun installed(ctx: Context, it: Item) = when (val s = it.src) { is Src.Rom -> romFile(ctx, s)?.exists() == true; else -> pkgOf(ctx, it) != null }

    fun romFile(ctx: Context, s: Src.Rom): File? {
        val sys = Catalog.sys(s.sys) ?: return null
        val root = Store(ctx).roots(ctx).firstOrNull { it.exists() } ?: return null
        return File(File(root, sys.folders.first()), s.file)
    }

    /** endereço do APK (ou da ROM) mais novo, no lugar oficial */
    fun downloadUrl(it: Item): String = when (val s = it.src) {
        is Src.FDroid -> {
            val vc = JSONObject(get("https://f-droid.org/api/v1/packages/${s.pkg}")).getLong("suggestedVersionCode")
            "https://f-droid.org/repo/${s.pkg}_$vc.apk"
        }
        is Src.GitHub -> assetUrl(s.repo, s.asset, s.tag) ?: throw IllegalStateException("não achei o APK no GitHub")
        is Src.Page -> Regex(s.rx).findAll(get(s.url)).map { it.value }.maxByOrNull { u -> Regex("\\d+").findAll(u.substringAfterLast('/')).joinToString(".") { it.value.padStart(5, '0') } }
            ?: throw IllegalStateException("não achei o APK no site")
        is Src.Rom -> s.url
    }

    /** APK mais novo do projeto: procura nos últimos releases (alguns projetos publicam o APK só em parte deles) e prefere arm64/universal */
    fun assetUrl(repo: String, asset: String, tag: String? = null): String? {
        val rels = if (tag != null) listOf(JSONObject(get("https://api.github.com/repos/$repo/releases/tags/$tag")))
            else JSONArray(get("https://api.github.com/repos/$repo/releases?per_page=10")).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.filter { !it.optBoolean("draft") } }
        val rx = Regex(asset)
        for (rel in rels) {
            val a = rel.getJSONArray("assets")
            val hits = (0 until a.length()).map { a.getJSONObject(it) }.filter { rx.containsMatchIn(it.getString("name")) }
            if (hits.isEmpty()) continue
            val best = hits.firstOrNull { Regex("(?i)arm64|aarch64|universal").containsMatchIn(it.getString("name")) && !Regex("(?i)x86").containsMatchIn(it.getString("name")) }
                ?: hits.firstOrNull { !Regex("(?i)x86|armeabi|v7a").containsMatchIn(it.getString("name")) } ?: hits.first()
            return best.getString("browser_download_url")
        }
        return null
    }

    /** pacotes dos jogos de 2 telas instalados pela loja: o ZallOS solta a tela de cima para eles */
    fun dualPkgs(ctx: Context): Set<String> { val st = Store(ctx); return dual.flatMap { it.pkgs + listOfNotNull(st.portPkg(it.id)) }.toSet() }

    // ---------------- seus arquivos: a pasta do jogo colada em ZallOS/Steam (no aparelho ou no cartão) ----------------
    /** arquivos que identificam cada jogo; vale qualquer nome de pasta */
    private val MARKERS = mapOf(
        "balatro" to listOf("balatro.exe", "balatro.love"),
        "stardew" to listOf("stardew valley.exe", "stardew valley.dll", "stardewvalley.exe", "stardewvalley.zip", "stardew valley.zip"),
        "ff7" to listOf("ff7_en.exe", "ff7.exe", "ff7_launcher.exe"),
        "ff8" to listOf("ff8_launcher.exe", "ff8_en.exe", "ff8.exe"),
        "hlds" to listOf("valve/liblist.gam", "valve/halflife.wad"),
        "halflife" to listOf("valve/liblist.gam", "valve/halflife.wad"),
        "d2" to listOf("d2data.mpq"),
        "diablo" to listOf("diabdat.mpq"),
        "fallout1" to listOf("falloutw.exe"),
        "fallout2" to listOf("fallout2.exe", "patch000.dat"),
        "fo2ds" to listOf("fallout2.exe", "patch000.dat"),
        "caesar3" to listOf("c3.exe", "c3_model.txt"),
        "themehospital" to listOf("hospital.exe", "data/vblk-0.tab"),
        "ftl" to listOf("ftl.exe", "ftl.dat"),
        "brotato" to listOf("brotato.pck"),
        "homm3" to listOf("h3bitmap.lod"),
        "cavestory" to listOf("doukutsu.exe"),
    )
    /** jogo → pasta onde achei os arquivos dele */
    @Volatile var found: Map<String, File> = emptyMap(); private set
    fun filesFor(id: String): File? = found[id]

    /** procura em ZallOS/Steam de cada armazenamento (aparelho e cartão), até 5 pastas para dentro */
    fun scanFiles(ctx: android.content.Context) = runCatching {
        val bases = ctx.getExternalFilesDirs(null).filterNotNull().map { File(it.absolutePath.substringBefore("/Android/"), "ZallOS/Steam") }
            .distinctBy { it.absolutePath }.filter { it.isDirectory }
        val out = HashMap<String, File>(); var seen = 0
        fun walk(d: File, base: File, depth: Int) {
            val kids = d.listFiles() ?: return
            for (f in kids) {
                if (++seen > 30000) return
                if (f.isDirectory) { if (depth < 5) walk(f, base, depth + 1); continue }
                val rel = f.path.removePrefix(base.path).replace('\\', '/').lowercase()
                for ((id, ms) in MARKERS) if (id !in out) for (m in ms) if (rel.endsWith("/$m")) {
                    var dir = f.parentFile!!; repeat(m.count { it == '/' }) { dir = dir.parentFile ?: dir }
                    out[id] = dir
                }
            }
        }
        for (b in bases) walk(b, b, 0)
        found = out
    }

    /** cria ZallOS/Steam/<jogo> com o passo a passo, para cada port que precisa dos arquivos */
    fun makeFolders() = runCatching {
        val root = File(Catalog.userDir(), "Steam").apply { mkdirs() }
        File(root, "LEIA-ME.txt").takeIf { !it.exists() }?.writeText(
            "Pasta dos arquivos dos seus jogos de PC (Steam, GOG ou CD).\n\n" +
            "Cada pasta aqui é de um jogo da Loja do ZallOS (abas 2 Telas e 1 Tela).\n" +
            "Também pode colar aqui a pasta inteira do jogo, como vem da Steam (ex.: a pasta Balatro):\n" +
            "o ZallOS reconhece pelos arquivos de dentro, mesmo com outro nome, aqui ou em ZallOS/Steam no cartão.\n" +
            "Dentro de cada uma tem o COMO-FAZER.txt com o passo a passo.\n" +
            "O ZallOS não baixa jogos comerciais: use os arquivos do jogo que você comprou.\n")
        for (it in dual + portsRom + ports) {
            val f = it.folder ?: continue
            val d = File(root, f).apply { mkdirs() }
            File(d, "COMO-FAZER.txt").writeText(it.name + "\n\nPrecisa: " + it.needs + "\n\n" + it.steps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n") + "\n")
        }
    }

    private fun get(url: String): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 20_000; setRequestProperty("User-Agent", "ZallOS/" + BuildConfig.VERSION_NAME)
            setRequestProperty("Accept", "application/json, text/html")
        }
        try { return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }
}
