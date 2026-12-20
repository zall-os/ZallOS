package dev.zall.os

import android.view.KeyEvent
import android.view.View

/** Estado e navegação do ZallOS. As duas telas (TopView e BottomView) só desenham o que está aqui. */
class App(val act: MainActivity) {
    val store = Store(act)

    enum class Mode { BOOT, SETUP, HOME, LIST, OPTIONS, MEDIA, EMUS, LAUNCH, PLAY, ACH, CFG, LIB, LIBGAME, STORE, TROPHY, APPS, MUSIC, CHAT, FILES }
    data class Tile(val id: String, val name: String, val short: String, val color: Int)
    data class Opt(val label: String, val value: String = "", val cycle: Boolean = false, val run: (Int) -> Unit)

    var games: Map<String, List<Game>> = emptyMap()
    var scanning = true
    /** no modo Hub não existe mais o Início de quadrados: qualquer ida para HOME cai no Hub */
    var mode: Mode = if (store.bootSplash || !store.setupDone) Mode.BOOT else if (store.listStyle == "hub" && !store.hubCar) Mode.LIST else Mode.HOME
        set(v) { field = if (v == Mode.HOME && hub() && !store.hubCar) Mode.LIST else v }
    var step = 0
    val bootAt = System.currentTimeMillis()
    var si = 0; var gi = 0; var oi = 0
    var mediaTab = 0; var mi = 0; var ei = 0
    var toast: String? = null; private var toastAt = 0L
    var busy: String? = null          // mensagem de algo rápido ("Entrando…")
    var covers: String? = null        // capas baixando em segundo plano ("Capas 3/40")
    var installing: String? = null    // emulador ou atualização baixando
    var update: Updater.Release? = null
    val views = mutableListOf<View>()

    // jogo abrindo (animação do cartucho) e jogo rodando na tela de cima
    var launching: Game? = null; var launchAt = 0L
    var playing: Game? = null; var playAt = 0L; var playEmu: Emu? = null
    var achPage = 0

    fun redraw() = views.forEach { it.postInvalidate() }
    fun say(msg: String) { toast = msg; toastAt = System.currentTimeMillis(); redraw(); act.window.decorView.postDelayed({ if (System.currentTimeMillis() - toastAt >= 3900) { toast = null; redraw() } }, 4000) }

    // ---------- dados ----------
    fun all() = games.values.flatten()
    // listas guardadas por um instante: o desenho pede várias vezes por quadro (antes recalculava tudo, com leituras de preferências)
    private var tilesMemo: Pair<Long, List<Tile>>? = null
    private val listMemo = HashMap<String, Pair<Long, List<Game>>>()
    private var memoGames: Any? = null
    fun forgetLists() { tilesMemo = null; listMemo.clear() }
    private var memoRev = -1
    private fun memoOk(at: Long): Boolean {
        if (memoRev != store.rev) { memoRev = store.rev; tilesMemo = null; listMemo.clear(); return false }
        return memoGames === games && System.currentTimeMillis() - at < 1500
    }
    fun tiles(): List<Tile> { tilesMemo?.let { if (memoOk(it.first)) return it.second }
        return tilesRaw().also { memoGames = games; tilesMemo = System.currentTimeMillis() to it } }
    private fun tilesRaw(): List<Tile> = Catalog.systems.filter { games[it.id]?.isNotEmpty() == true }.map { Tile(it.id, it.name, it.short, store.sysColor(it.id, it.color)) } +
        (if (hub()) listOf(Tile("all", "Todos", "∞", 0xFF2E8B83.toInt())) else emptyList()) +
        listOf(Tile("rec", "Recentes", "⟲", 0xFF20A4B8.toInt()), Tile("fav", "Favoritos", "★", 0xFFFFB800.toInt()),
            Tile("lib", "Conquistas", "🏆", 0xFFF2843A.toInt()), Tile("store", "Loja", "🛒", 0xFF20A4B8.toInt()), Tile("apps", "Apps", "▦", 0xFF7B5CFF.toInt()), Tile("opt", "Opções", "⚙", 0xFF6B7585.toInt()))
    fun tile() = tiles().getOrNull(si)
    fun list(id: String): List<Game> { listMemo[id]?.let { if (memoOk(it.first)) return it.second }
        return listRaw(id).also { memoGames = games; listMemo[id] = System.currentTimeMillis() to it } }
    private fun listRaw(id: String): List<Game> = when (id) {
        "rec" -> store.recent().mapNotNull { k -> all().firstOrNull { it.key == k } }
        "fav" -> all().filter { store.isFav(it.key) }
        "all" -> all().sortedBy { it.title.lowercase() }
        else -> games[id] ?: emptyList()
    }
    fun game(): Game? = tile()?.let { list(it.id).getOrNull(gi) }
    fun mediaKind() = Scraper.Kind.values()[mediaTab]
    /** só as imagens que realmente carregam: as que falharam somem da grade */
    fun mediaList(): List<Scraper.Media> = (found ?: game()?.let { Scraper.candidates(it, mediaKind()) } ?: emptyList()).filter { !Art.isMissing(it.url) }
    val mediaCols = 4
    /** resultado da busca manual (null = mostrando o que foi achado automaticamente) */
    var found: List<Scraper.Media>? = null; var foundLabel = ""
    private var lastTerm = ""; private var lastSite = ""

    /** X na tela de imagens: buscar por nome em um site */
    fun askSearch() {
        val g = game() ?: return
        val sites = Scraper.sites(store, g)
        if (sites.isEmpty()) { say("Sem site de imagens para este sistema"); return }
        act.askMediaSearch(lastTerm.ifEmpty { g.title.substringBefore(" (").substringBefore(" [") }, sites, lastSite) { term, site -> searchMedia(term, site) }
    }

    fun searchMedia(term: String, site: Scraper.Site) {
        val g = game() ?: return; val k = mediaKind()
        lastTerm = term; lastSite = site.id
        busy = "Procurando \"$term\" no ${site.name}…"; redraw()
        Thread {
            val r = runCatching { Scraper.search(store, g, k, term, site.id) }
            act.runOnUiThread {
                busy = null
                r.onSuccess { found = it; foundLabel = "\"$term\" · ${site.name}"; mi = 0; if (it.isEmpty()) say("Nada encontrado para \"$term\"") }
                r.onFailure { say("Falha na busca: ${it.message}") }
                redraw()
            }
        }.start()
    }

    /** DS e 3DS usam as duas telas; o resto (e jogos Android) abre só na de cima. */
    fun dualScreen(g: Game) = g.sys == "nds" || g.sys == "3ds" || (g.pkg != null && g.pkg in Ports.dualPkgs(act))

    /** linhas da tela "Instalar emuladores" */
    data class EmuRow(val emu: Emu, val pkg: String?, val systems: String)
    fun emuRows(): List<EmuRow> = Installer.installable().map { e ->
        EmuRow(e, Launcher.resolvePackage(act, e, store),
            Catalog.systems.filter { s -> s.emus.any { id -> Catalog.emus[id]?.install?.github == e.install?.github } }.joinToString(" · ") { it.short })
    } + emuExtra
    /** outros emuladores instalados no aparelho (sem download oficial no ZallOS): só abrir ou desinstalar */
    private var emuExtra: List<EmuRow> = emptyList()
    fun loadEmuExtra() = Thread {
        val r = Scanner.extraEmus(act).map { (pkg, label) -> EmuRow(Emu("x_$pkg", label, listOf(pkg), null, null, null, null, emptyMap(), emptyList(), null, false, false, null), pkg, "instalado no aparelho") }
        act.runOnUiThread { emuExtra = r; redraw() }
    }.start()

    /** desinstalar um app (jogo Android ou emulador): o Android pede a confirmação */
    var rescanOnResume = false
    private var uninstalling: Pair<String, String>? = null
    fun uninstall(pkg: String, name: String) {
        runCatching { act.startActivity(android.content.Intent(android.content.Intent.ACTION_DELETE, android.net.Uri.parse("package:$pkg"))); rescanOnResume = true; uninstalling = pkg to name }
            .onFailure { say("Não deu para desinstalar $name") }
    }

    // ---------- configuração inicial ----------
    data class Step(val title: String, val text: String, val color: Int, val art: String, val key: String = "")
    fun stepKey() = steps.getOrNull(step)?.key ?: ""
    val steps = listOf(
        Step("Olá!", "Vamos deixar o ZallOS pronto. Tudo pode ser mudado depois em Opções.", 0xFF2F8CFF.toInt(), "dual"),
        Step("Pasta do ZallOS", "Escolha aqui embaixo: aparelho ou cartão SD", 0xFFE0A030.toInt(), "all", "folder"),
        Step("Seus jogos", "", 0xFF2F8CFF.toInt(), "ports", "roms"),
        Step("Wi-Fi", "Para baixar emuladores, capas e conquistas", 0xFF21B573.toInt(), "web"),
        Step("Seu visual", "Veja a prévia aqui em cima", 0xFF7B5CFF.toInt(), "opt", "visual"),
        Step("Emuladores", "Oficiais, baixados do GitHub e dos sites dos autores", 0xFF7B5CFF.toInt(), "apps"),
        Step("Suas contas", "Todas opcionais · dá para entrar depois em Opções › Conta", 0xFFFFB800.toInt(), "lib"),
        Step("Capas", "Leves, guardadas na pasta Capas", 0xFFFF5C8A.toInt(), "snes"),
        Step("Pronto", "", 0xFF21B573.toInt(), "dual"),
    )
    fun stepInfo() = steps[step].let { if (step == steps.lastIndex) it.copy(title = welcome(), text = "Seus jogos estão aqui embaixo. Bom jogo!") else it }
    fun welcome() = if (store.profileName.isEmpty()) "Bem-vindo!" else "Bem-vindo, ${store.profileName}!"

    private fun gb(b: Long) = if (b >= 1L shl 30) "%.0f GB livres".format(b / (1L shl 30).toDouble()) else "${b / (1L shl 20)} MB livres"

    fun setupItems(): List<Opt> {
        val next = Opt(if (step == steps.lastIndex) "Começar" else "Continuar", "›") { nextStep() }
        val items = when (step) {
            0 -> listOf(Opt("🌐 Idioma", if (store.lang == "en") "‹ English ›" else "‹ Português ›", true) {
                    store.lang = if (store.lang == "en") "pt" else "en"; Tr.en = store.lang == "en"; Ports.relangAndroid(); redraw() },
                Opt("Nome do perfil", store.profileName.ifEmpty { "toque para escrever" }) { act.askName() })
            1 -> act.volumes().map { (name, root, free) ->
                val dir = java.io.File(root, "ZallOS")
                val cur = Catalog.userDir().absolutePath == dir.absolutePath
                Opt(name, (if (cur) "✓ " else "") + gb(free)) {
                    store.baseDir = if (root.startsWith("/storage/emulated/")) "" else dir.absolutePath
                    Catalog.base = store.baseDir.takeIf { it.isNotEmpty() }?.let { java.io.File(it) }
                    Catalog.makeFolders(); Ports.makeFolders()
                    say("Pasta do ZallOS: $name ✓")
                }
            }
            2 -> romItems()
            3 -> listOf(Opt("Wi-Fi", if (act.online()) "✓ conectado" else "abrir ›") { act.openWifi() })
            4 -> listOf(
                Opt("Estilo", if (store.hubCar) "‹ Carrossel ›" else "‹ Hub ›", true) { store.hubCar = !store.hubCar },
                Opt("Cor de destaque", "‹ ${Pal.tints.getOrElse(Pal.tint) { Pal.tints[0] }.first} ›", true) { d -> Pal.tint = (Pal.tint + (if (d < 0) Pal.tints.size - 1 else 1)) % Pal.tints.size; store.tint = Pal.tint },
                Opt("Tema", if (store.dark) "‹ Escuro ›" else "‹ Claro ›", true) { store.dark = !store.dark; Pal.dark = store.dark },
            )
            5 -> {
                val m = Installer.missing(act, this)
                listOf(Opt("Baixar emuladores", when { installing != null -> "baixando…"; m.isEmpty() && games.isNotEmpty() -> "✓ prontos"; else -> "${Installer.installable().size} disponíveis ›" }) {
                    val todo = Installer.installable().filter { Launcher.resolvePackage(act, it, store) == null && it.id != "azahar" }
                    if (todo.isEmpty()) say("Todos já instalados") else installEmus(todo)
                }, Opt("Escolher um por um", "›") { mode = Mode.EMUS; loadEmuExtra(); ei = 0 })
            }
            6 -> listOfNotNull(
                Opt("Google (saves na nuvem)", if (store.driveOn) "✓ conectada" else "entrar ›") { if (!store.driveOn) act.googleLogin() },
                if (store.driveOn) Opt("Salvar meus saves agora", if (Cloud.busy) "salvando…" else store.cloudLast.takeIf { it > 0 }?.let { "✓ salvos" } ?: "›") { act.driveSaveNow() } else null,
                Opt("RetroAchievements", if (Cheevos.connected(store)) "✓ ${store.raUser}" else "entrar ›") { act.askRetroAchievements() },
                Opt("ScreenScraper (mais capas)", if (store.ssUser.isEmpty()) "›" else "✓ ${store.ssUser}") { act.askScreenScraper() },
                Opt("SteamGridDB (artes de PC)", if (store.sgdbKey.isEmpty()) "›" else "✓ conectada") { act.askSgdb() },
            )
            7 -> listOf(Opt("Baixar capas agora", covers ?: "›") { scrapeAll(force = true) })
            else -> listOf(Opt("Usar como tela inicial", if (act.isDefaultHome()) "✓" else "›") { act.openHomeSettings() })
        }
        return items + next
    }

    private fun nextStep() {
        if (stepKey() == "folder") { Catalog.makeFolders(); Ports.makeFolders() }
        if (steps.getOrNull(step + 1)?.key == "roms" && romFound == null) findRoms()
        if (step < steps.lastIndex) { step++; oi = 0; return }
        store.setupDone = true; mode = Mode.HOME; Sfx.play(Sfx.S.DONE); say(welcome())
    }

    /** abas das Opções (L/R ou toque troca de aba) */
    val optTabs = listOf("Conta", "Jogos", "Emuladores", "Visual", "Sistema")
    var optTab = 0

    private fun cloudOpts(): List<Opt> {
        val on = store.driveOn
        val last = store.cloudLast.takeIf { it > 0 }?.let { java.text.SimpleDateFormat("dd/MM HH:mm").format(java.util.Date(it)) }
        val o = mutableListOf(Opt("Conta Google (saves na nuvem)", if (on) "✓ conectada ›" else "entrar ›") { if (on) act.googleLogout() else act.googleLogin() })
        if (on) {
            o += Opt("Salvar na nuvem agora", if (Cloud.busy) "salvando…" else last?.let { "último: $it ›" } ?: "›") { act.driveSaveNow() }
            o += Opt("Salvar sozinho ao sair do jogo", if (store.cloudAuto) "‹ Sim ›" else "‹ Não ›", true) { store.cloudAuto = !store.cloudAuto }
            o += Opt("Restaurar saves do Google Drive", "›") { act.driveRestore() }
        }
        return o
    }

    fun options(): List<Opt> = when (optTabs[optTab]) {
        "Conta" -> listOf(
            Opt("Nome do perfil", store.profileName.ifEmpty { "›" }) { act.askName() },
            Opt("Conta RetroAchievements", if (Cheevos.connected(store)) "✓ ${store.raUser}" else "não conectada ›") { act.askRetroAchievements() },
            Opt("Conquistas dentro do jogo (RetroArch)", if (store.raToken.isNotEmpty()) "✓ ligadas" else "entrar ›") { act.askRaGameLogin() },
            Opt("Conta ScreenScraper", if (store.ssUser.isEmpty()) "opcional ›" else "✓ ${store.ssUser}") { act.askScreenScraper() },
            Opt("Chave SteamGridDB", if (store.sgdbKey.isEmpty()) "opcional ›" else "✓ conectada") { act.askSgdb() },
        ) + cloudOpts()
        "Jogos" -> listOf(
            Opt("Procurar jogos de novo", if (scanning) "procurando…" else "›") { act.rescan() },
            Opt("Pastas das ROMs", "${store.roots(act).count { it.isDirectory }} pastas ›") { romFolders() },
            Opt("Fonte das imagens", listOfNotNull(if (Scraper.screenScraper(store)) "ScreenScraper" else "libretro", if (store.sgdbKey.isNotEmpty()) "SteamGridDB" else null).joinToString(" + ")) { },
            Opt("Baixar capas agora", covers ?: "›") { scrapeAll(force = true) },
            Opt("Baixar capas sozinho", if (store.autoScrape) "‹ Sim ›" else "‹ Não ›", true) { store.autoScrape = !store.autoScrape },
            Opt("Capas das músicas pela internet", if (store.musicCovers) "‹ Sim ›" else "‹ Não ›", true) { store.musicCovers = !store.musicCovers; ZallMusic.onlineCovers = store.musicCovers },
        )
        "Emuladores" -> {
            val missing = Installer.missing(act, this).size
            val o = mutableListOf(Opt("Emuladores", if (missing > 0) "faltam $missing ›" else "✓ prontos ›") { mode = Mode.EMUS; loadEmuExtra(); ei = 0 })
            for (s in Catalog.systems) {
                if (s.emus.size < 2) continue
                val cur = Launcher.emuFor(store, s) ?: continue
                o += Opt("Emulador · ${s.short}", "‹ ${cur.name} ›", true) { d ->
                    val ids = s.emus.filter { it in Catalog.emus }
                    val i = (ids.indexOf(cur.id) + d + ids.size) % ids.size
                    store.setEmu(s.id, ids[i])
                }
            }
            o.add(1, Opt("RetroArch com a configuração do ZallOS", if (store.raManaged) "‹ Sim ›" else "‹ Não ›", true) { store.raManaged = !store.raManaged })
            o.add(2, Opt("Botões no RetroArch", if (store.raNintendo) "‹ Nintendo (A à direita) ›" else "‹ Xbox (A embaixo) ›", true) { store.raNintendo = !store.raNintendo })
            o.add(1, Opt("Fechar o emulador ao sair do jogo", if (store.closeEmu) "‹ Sim ›" else "‹ Não ›", true) { store.closeEmu = !store.closeEmu })
            if (android.os.Build.VERSION.SDK_INT >= 34) o.add(2, Opt("Permitir fechar emuladores", if (Closer.available()) "✓ ligado" else "ligar ›") {
                if (!Closer.available()) { act.openAccessibility(); say("Ligue \"ZallOS · fechar emuladores\" (em Apps instalados/baixados)") } })
            o.add(1, Opt("Atualizar emuladores sozinho", if (store.emuAuto) "‹ Sim ›" else "‹ Não ›", true) { store.emuAuto = !store.emuAuto })
            o.add(2, Opt("Procurar atualizações", emuUpd ?: "›") { checkEmus(manual = true) })
            o.add(3, Opt("Otimizar PPSSPP para o RG DS", "›") { tunePpsspp() })
            o
        }
        "Visual" -> listOf(
            Opt("Tema", if (store.dark) "‹ Escuro ›" else "‹ Claro ›", true) { store.dark = !store.dark; Pal.dark = store.dark },
            Opt("Idioma", if (store.lang == "en") "‹ English ›" else "‹ Português ›", true) {
                store.lang = if (store.lang == "en") "pt" else "en"; Tr.en = store.lang == "en"; Ports.relangAndroid(); redraw() },
            Opt("Fundo", if (store.bgStyle == "liso") "‹ Liso (minimalista) ›" else "‹ Quadriculado ›", true) {
                store.bgStyle = if (store.bgStyle == "liso") "grid" else "liso"; Pal.liso = store.bgStyle == "liso" },
            Opt("Cor de destaque", "‹ ${Pal.tints.getOrElse(Pal.tint) { Pal.tints[0] }.first} ›", true) { d -> Pal.tint = (Pal.tint + (if (d < 0) Pal.tints.size - 1 else 1)) % Pal.tints.size; store.tint = Pal.tint },
            Opt("Modo da biblioteca", if (store.hubCar) "‹ Carrossel ›" else "‹ Hub ›", true) { store.hubCar = !store.hubCar },
            Opt("Nome no carrossel de capas", if (store.listLogo) "‹ Logo do jogo ›" else "‹ Texto ›", true) { store.listLogo = !store.listLogo },
            Opt("Carrossel do Início", if (store.homeStyle == "hcarousel") "‹ Horizontal ›" else "‹ Vertical ›", true) { store.homeStyle = if (store.homeStyle == "hcarousel") "carousel" else "hcarousel" },
            Opt("Sons", if (store.sounds) "‹ Sim ›" else "‹ Não ›", true) { store.sounds = !store.sounds; Sfx.enabled = store.sounds; Sfx.play(Sfx.S.OK) },
            Opt("Abertura ao ligar", if (store.bootSplash) "‹ Sim ›" else "‹ Não ›", true) { store.bootSplash = !store.bootSplash },
            Opt("Inverter as telas", "›") { act.swapScreens() },
            Opt("Visual de cada sistema", "X no sistema ›") { mode = Mode.HOME; say("No Início, escolha o sistema e aperte X") },
        )
        else -> listOf(
            Opt("Jogos abertos", openList().size.let { if (it == 0) "nenhum ›" else "$it aberto${if (it > 1) "s" else ""} ›" }) { showOpen() },
            Opt("Wi-Fi", if (act.online()) "✓ conectado ›" else "desconectado ›") { act.openWifi() },
            Opt("Atualização do ZallOS", update?.let { "v${it.version} disponível ›" } ?: "v${BuildConfig.VERSION_NAME} · procurar ›") { update?.let { installUpdate(it) } ?: checkUpdate(manual = true) },
            Opt("Segurança e privacidade", "›") { act.showPrivacy() },
            Opt("Ver apps abertos", "›") { recents() },
            Opt("Sair para o Android", "›") { act.confirm("Sair para o Android?", "Vai para a tela normal do Android. O ZallOS não abre sozinho: para voltar, toque no ícone do ZallOS.", "Sair") { act.exitToAndroid() } },
            Opt("Desligar o console", "›") { power(false) },
            Opt("Reiniciar o console", "›") { power(true) },
            Opt("Usar como tela inicial", if (act.isDefaultHome()) "✓ ZallOS ›" else "›") { act.openHomeSettings() },
            Opt("Botões no ZallOS", if (store.swapAB) "‹ A embaixo ›" else "‹ A à direita ›", true) { store.swapAB = !store.swapAB },
            Opt("Refazer configuração inicial", "›") { step = 0; oi = 0; mode = Mode.SETUP },
        )
    }

    /** arte de fundo do jogo: busca sozinha (SteamGridDB) na primeira vez que o jogo aparece */
    private val bgTried = HashSet<String>(); private var bgHint = false
    fun wantBackground(g: Game) {
        if (g.pkg != null || Scraper.file(g, Scraper.Kind.BACKGROUND).exists() || !bgTried.add(g.key)) return
        if (store.sgdbKey.isEmpty()) {
            if (!bgHint) { bgHint = true; say("Artes de fundo dos jogos: conecte o SteamGridDB em Opções › Conta") }
            return
        }
        Thread {
            val ok = runCatching { Scraper.fetchBackground(store, g) }.getOrDefault(false)
            if (ok) act.runOnUiThread { Art.forget(g, Scraper.Kind.BACKGROUND); redraw() }
        }.start()
    }

    // ---------- Biblioteca do RetroAchievements ----------
    var libSys = 0; var li = 0; var vi = 0; var libFilter = 0; var libQuery = ""
    var libLoading: String? = null; var libScan: String? = null
    private val ownedBySys = HashMap<String, Map<String, Game>>()
    private var scanToken = 0
    val libFilters = listOf("Todos", "Tenho", "PT‑BR")

    fun libSystems() = Library.systems().sortedByDescending { (games[it.id]?.size ?: 0) > 0 }
    fun libSysNow() = libSystems().getOrNull(libSys)
    fun owned(sys: String) = ownedBySys[sys] ?: emptyMap()
    fun ownsGame(r: Library.RaGame) = owned(libSysNow()?.id ?: "").let { o -> r.hashes.any { it in o } }
    fun libList(): List<Library.RaGame> {
        val s = libSysNow() ?: return emptyList()
        var l = Library.cachedGames(s.id) ?: return emptyList()
        if (libQuery.isNotEmpty()) { val w = libQuery.lowercase().split(' ').filter { it.isNotEmpty() }; l = l.filter { g -> w.all { it in g.title.lowercase() } } }
        val base = l.filter { it.homebrew == libFree }
        return when (libFilter) {
            1 -> base.filter { ownsGame(it) }
            2 -> base.filter { Library.cachedVersions(it.id)?.any { v -> v.ptbr } == true }
            else -> base
        }
    }
    fun libGame() = libList().getOrNull(li)
    fun libVersions(): List<Library.Version> = libGame()?.let { Library.cachedVersions(it.id) } ?: emptyList()
    /** ações extras no topo da tela de versões de um jogo grátis */
    fun libActions(): List<String> = if (libGame()?.homebrew == true) listOf("Baixar para o console", "Abrir a página do jogo", "Página no RetroAchievements", "Já baixei: trazer da pasta Download") else emptyList()
    fun libRows(): List<Any> = libActions() + libVersions()

    /** libFree: a pasta "Jogos grátis" usa a mesma tela da Biblioteca, mas só com os homebrew e visual próprio */
    var libFree = false
    fun openLibrary(free: Boolean) {
        if (!Cheevos.connected(store)) { say("Conecte o RetroAchievements em Opções › Conta para ver " + if (free) "os jogos grátis" else "a Biblioteca"); return }
        libFree = free; libFilter = 0; libQuery = ""
        mode = Mode.LIB; li = 0; loadLib()
    }
    fun filters(): List<String> = if (libFree) listOf("Todos", "Tenho") else libFilters

    fun pickLibSys(i: Int) { val n = libSystems().size; if (n == 0) return; libSys = (i + n) % n; li = 0; loadLib() }
    fun pickLibFilter(f: Int) { libFilter = f; li = 0; if (f == 2) scanTranslations(); redraw() }

    private fun loadLib() {
        val s = libSysNow() ?: return
        if (Library.cachedGames(s.id) == null) libLoading = "Baixando a lista de ${s.name} do RetroAchievements…"
        Thread {
            val r = runCatching { Library.games(store, s.id) }
            // seus jogos deste sistema: calcula o hash de cada ROM (só na primeira vez)
            val mine = runCatching { Library.owned(games[s.id] ?: emptyList()) }.getOrDefault(emptyMap())
            act.runOnUiThread {
                libLoading = null; ownedBySys[s.id] = mine
                r.onFailure { say("Falha ao baixar a lista: ${it.message}") }
                if (libFilter == 2) scanTranslations()
                redraw()
            }
        }.start()
    }

    /** filtro PT-BR: confere as versões de cada jogo aos poucos (fica guardado; da próxima vez é na hora) */
    private fun scanTranslations() {
        val s = libSysNow() ?: return
        val all = Library.cachedGames(s.id) ?: return
        val todo = all.filter { Library.cachedVersions(it.id) == null }
        if (todo.isEmpty()) { libScan = null; return }
        val token = ++scanToken
        Thread {
            todo.forEachIndexed { i, g ->
                if (token != scanToken || mode != Mode.LIB || libFilter != 2) return@Thread
                runCatching { Library.versions(store, g.id) }
                act.runOnUiThread { libScan = "Procurando traduções PT‑BR… ${i + 1}/${todo.size}"; if (i % 5 == 4) redraw() }
                Thread.sleep(120)
            }
            act.runOnUiThread { libScan = null; redraw() }
        }.start()
    }

    private fun loadVersions(g: Library.RaGame) {
        if (Library.cachedVersions(g.id) == null) libLoading = "Buscando as versões aceitas…"
        Thread {
            val r = runCatching { Library.versions(store, g.id) }
            act.runOnUiThread { libLoading = null; r.onFailure { say("Falha: ${it.message}") }; redraw() }
        }.start()
    }

    /** A numa versão: se você tem, avisa; se tem patch de tradução, aplica na sua ROM */
    private fun versionAction() {
        val g = libGame() ?: return; val s = libSysNow() ?: return
        val acts = libActions()
        val v = libVersions().getOrNull(vi - acts.size) ?: return
        val mine = owned(s.id)
        if (v.md5 in mine) { say("Você já tem esta versão: ${java.io.File(mine[v.md5]!!.path).name}"); return }
        if (v.patch == null) { say("Esta versão não tem patch. Use o seu próprio arquivo desta versão."); return }
        val bases = g.hashes.mapNotNull { mine[it] }
        if (bases.isEmpty()) { say("Você precisa ter uma ROM deste jogo para aplicar a tradução"); return }
        libLoading = "Baixando e aplicando o patch…"; redraw()
        Thread {
            val r = runCatching { Library.applyPatch(s.id, v, bases) }
            act.runOnUiThread {
                libLoading = null
                r.onSuccess { f -> Sfx.play(Sfx.S.DONE); say("Pronto ✓ ${f.name}"); act.rescan(); ownedBySys.remove(s.id); loadLib() }
                r.onFailure { Sfx.play(Sfx.S.ERROR); say(it.message ?: "Falha ao aplicar o patch") }
                redraw()
            }
        }.start()
    }

    fun tapLib(i: Int) { if (i == li) confirm() else li = i; redraw() }
    fun tapVersion(i: Int) { if (i == vi) confirm() else vi = i; redraw() }
    fun tapLibFilter(i: Int) = pickLibFilter(i)

    fun tapOptTab(i: Int) { optTab = i; oi = 0; redraw() }

    // ---------- botões (só os códigos padrão do Android; o ZallOS não mexe nos botões dos emuladores) ----------
    private fun role(code: Int): String? {
        val a = if (store.swapAB) "B" else "A"; val b = if (store.swapAB) "A" else "B"
        return when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> "UP"; KeyEvent.KEYCODE_DPAD_DOWN -> "DOWN"
            KeyEvent.KEYCODE_DPAD_LEFT -> "LEFT"; KeyEvent.KEYCODE_DPAD_RIGHT -> "RIGHT"
            KeyEvent.KEYCODE_BUTTON_A -> a; KeyEvent.KEYCODE_BUTTON_B -> b
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> "A"
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> "B"
            KeyEvent.KEYCODE_BUTTON_Y -> "Y"; KeyEvent.KEYCODE_BUTTON_X -> "X"
            KeyEvent.KEYCODE_BUTTON_START -> "START"; KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"
            KeyEvent.KEYCODE_BUTTON_L1 -> "L"; KeyEvent.KEYCODE_BUTTON_R1 -> "R"
            else -> null
        }
    }

    fun key(code: Int): Boolean {
        if (mode == Mode.BOOT) { endBoot(); return true }
        if (mode == Mode.LAUNCH) return true
        if (mode == Mode.PLAY) return false // o jogo está na outra tela
        val r = role(code) ?: return false
        when (r) {
            "UP", "DOWN", "LEFT", "RIGHT", "L", "R" -> if (mode != Mode.HOME && !(mode == Mode.LIST && hub() && (r == "L" || r == "R" || (!store.hubCar && (r == "UP" || r == "DOWN"))))) Sfx.play(Sfx.S.MOVE)
            "A", "Y", "START" -> if (!(mode == Mode.LIST && r == "A")) Sfx.play(Sfx.S.OK)
            "B" -> if (mode != Mode.HOME) Sfx.play(Sfx.S.BACK)
        }
        when (r) {
            "UP" -> move(0, -1); "DOWN" -> move(0, 1); "LEFT" -> move(-1, 0); "RIGHT" -> move(1, 0)
            "A" -> confirm(); "B" -> back(); "START" -> start()
            "SELECT" -> if (mode == Mode.STORE && storeTab == Ports.Tab.ANDROID && !storeInfo) { Ports.droidByGenre = !Ports.droidByGenre; pi = 0; say(if (Ports.droidByGenre) "Ordem: por gênero" else "Ordem: por nome") } else if (mode == Mode.MUSIC) { ZallMusic.repeatOne = !ZallMusic.repeatOne; say(if (ZallMusic.repeatOne) "Repetir esta música" else "Repetir desligado") }
            "Y" -> if (mode == Mode.FILES) transfer(move = false) else if (mode == Mode.EMUS) { emuRows().getOrNull(ei)?.let { r -> r.pkg?.let { uninstall(it, r.emu.name) } ?: say("${r.emu.name} não está instalado") } } else if (mode == Mode.MUSIC) { ZallMusic.shuffle = !ZallMusic.shuffle; say(if (ZallMusic.shuffle) "Aleatório ligado" else "Aleatório desligado") } else if (mode == Mode.LIB) pickLibFilter((libFilter + 1) % filters().size) else if (mode == Mode.STORE) storeFilterGo(1) else fav()
            "X" -> when (mode) { Mode.STORE -> storeX(); Mode.FILES -> filesX(); Mode.MUSIC -> musicX(); Mode.CHAT -> chatWrite(); Mode.APPS -> {}; Mode.MEDIA -> askSearch(); Mode.LIB -> act.askText("Procurar na biblioteca", "nome do jogo (ex.: zelda)", libQuery) { libQuery = it; li = 0; redraw() }; Mode.HOME -> openCfg(); else -> openAchievements() }
            "L" -> if (mode == Mode.MUSIC) pickMusicTab((musicTab + 2) % 3) else if (mode == Mode.CHAT) chatRoomGo(-1) else if (mode == Mode.TROPHY) trophyTabGo(-1) else if (mode == Mode.STORE) storeTabGo(-1) else if (mode == Mode.LIB) pickLibSys(libSys - 1) else if (mode == Mode.OPTIONS) { optTab = (optTab + optTabs.size - 1) % optTabs.size; oi = 0 } else if (mode == Mode.MEDIA) { mediaTab = (mediaTab + 2) % 3; mi = 0; found = null } else if (mode == Mode.LIST) { if (hub()) hubChip(-1) else move(-1, 0) }
            "R" -> if (mode == Mode.MUSIC) pickMusicTab((musicTab + 1) % 3) else if (mode == Mode.CHAT) chatRoomGo(1) else if (mode == Mode.TROPHY) trophyTabGo(1) else if (mode == Mode.STORE) storeTabGo(1) else if (mode == Mode.LIB) pickLibSys(libSys + 1) else if (mode == Mode.OPTIONS) { optTab = (optTab + 1) % optTabs.size; oi = 0 } else if (mode == Mode.MEDIA) { mediaTab = (mediaTab + 1) % 3; mi = 0; found = null } else if (mode == Mode.LIST) { if (hub()) hubChip(1) else move(1, 0) }
        }
        redraw(); return true
    }

    fun endBoot() {
        if (mode != Mode.BOOT) return
        // espera achar os jogos do cartão (no máximo 30 s)
        if (scanning && System.currentTimeMillis() - bootAt < 45_000) return
        if (!store.setupDone) { mode = Mode.SETUP; step = 0; oi = 0 }
        else if (hub() && !store.hubCar) { chips().firstOrNull()?.let { f -> si = tiles().indexOfFirst { it.id == f.id }.coerceAtLeast(0) }; gi = 0; mode = Mode.LIST }
        else mode = Mode.HOME
        redraw()
    }

    // ---------- estilo Hub: a tela de baixo é a biblioteca (chips de sistema + capas lado a lado) ----------
    fun hub() = store.listStyle == "hub"
    /** estilo do Início de verdade: no modo Hub são os blocos; no modo Carrossel, o carrossel escolhido (vertical/horizontal) */
    fun homeStyle() = if (hub() && !store.hubCar) "grid" else if (store.homeStyle == "grid" && hub()) "carousel" else store.homeStyle
    /** chips do Hub: os sistemas primeiro, depois Recentes, Favoritos e Todos por último */
    fun chips(): List<Tile> { val t = tiles()
        return t.filter { Catalog.sys(it.id) != null } + listOf("rec", "fav", "all", "store", "apps").mapNotNull { id -> t.firstOrNull { it.id == id }?.takeIf { id == "all" || id == "store" || id == "apps" || list(id).isNotEmpty() } } }
    fun hubChip(d: Int) { val ch = chips(); if (ch.isEmpty()) return
        val cur = ch.indexOfFirst { it.id == tile()?.id }.coerceAtLeast(0)
        pickChip(ch[(cur + d + ch.size) % ch.size].id) }
    fun pickChip(id: String) { Sfx.sys(id); si = tiles().indexOfFirst { it.id == id }.coerceAtLeast(0); gi = 0; lastMoveAt = System.currentTimeMillis(); redraw() }

    /** última vez que a seleção andou: a tela de cima segura as animações enquanto você passa pelos itens */
    @Volatile var lastMoveAt = 0L
    fun moving() = System.currentTimeMillis() - lastMoveAt < 450

    fun move(dx: Int, dy: Int) {
        lastMoveAt = System.currentTimeMillis(); Art.quietUntil = lastMoveAt + 700
        when (mode) {
            Mode.HOME -> { val n = tiles().size; val i = si + dx + dy * (if (homeStyle() == "carousel" || homeStyle() == "hcarousel") 1 else if (hub()) 5 else 6); if (i in 0 until n) { si = i; tile()?.let { Sfx.sys(it.id) } } }
            Mode.LIST -> if (hub() && !store.hubCar) { if (dy != 0) hubChip(dy) else { val n = tile()?.let { list(it.id).size } ?: 0; if (n > 0) gi = (gi + dx).coerceIn(0, n - 1) } }
                else { val n = tile()?.let { list(it.id).size } ?: 0; if (n > 0) gi = (gi + dy + dx * 5).coerceIn(0, n - 1) }
            Mode.OPTIONS -> {
                val o = options()
                if (dx != 0) o.getOrNull(oi)?.takeIf { it.cycle }?.run?.invoke(dx)
                else oi = (oi + dy).coerceIn(0, o.size - 1)
            }
            Mode.SETUP -> oi = (oi + dy).coerceIn(0, setupItems().size - 1)
            Mode.CFG -> {
                val o = cfgItems()
                if (dx != 0) o.getOrNull(ci)?.takeIf { it.cycle }?.run?.invoke(dx)
                else ci = (ci + dy).coerceIn(0, maxOf(0, o.size - 1))
            }
            Mode.LIB -> { val n = libList().size; if (n > 0) li = (li + dy + dx * 6).coerceIn(0, n - 1) }
            Mode.LIBGAME -> { val n = libRows().size; if (n > 0) vi = (vi + dy).coerceIn(0, n - 1) }
            Mode.ACH -> if (dy != 0 || dx != 0) achPage = maxOf(0, achPage + dy + dx)
            Mode.EMUS -> ei = (ei + dy).coerceIn(0, maxOf(0, emuRows().size - 1))
            Mode.TROPHY -> { val n = trophyCount(); if (n > 0) ti = (ti + (if (trophyTab == 1) dx + dy * 5 else dy)).coerceIn(0, n - 1) }
            Mode.APPS -> ai = (ai + dx + dy).coerceIn(0, apps.size - 1)
            Mode.FILES -> { if (dx != 0) side = if (dx > 0) 1 else 0 else { val n = fileItems().size; if (n > 0) fi = (fi + dy).coerceIn(0, n - 1) } }
            Mode.MUSIC -> { if (dx > 0) ZallMusic.next() else if (dx < 0) ZallMusic.prev(); val n = musicRows().size; if (n > 0) mui = (mui + dy).coerceIn(0, n - 1) }
            Mode.CHAT -> { val n = Chat.list(chatRoom)?.size ?: 0; chatOff = (chatOff - dy).coerceIn(0, maxOf(0, n - 1)) }
            Mode.STORE -> if (storeInfo) { val n = storeItem()?.shots?.size ?: 0; if (dx != 0 && n > 0) shotSel = (shotSel + dx + n) % n; if (dy != 0) descScroll = (descScroll + dy).coerceAtLeast(0) }
                else { val n = storeItems().size; if (n > 0) pi = (pi + dx + dy * 5).coerceIn(0, n - 1); storeLoad() }
            Mode.MEDIA -> mi = (mi + dx + dy * mediaCols).coerceIn(0, maxOf(0, mediaList().size - 1))
            else -> {}
        }
    }

    fun confirm() {
        when (mode) {
            Mode.HOME -> { val t = tile() ?: return; if (t.id == "opt") { mode = Mode.OPTIONS; oi = 0 } else if (t.id == "lib") openTrophies() else if (t.id == "store") openStore() else if (t.id == "apps") openApps() else { mode = Mode.LIST; gi = 0 } }
            Mode.LIB -> libGame()?.let { mode = Mode.LIBGAME; vi = 0; loadVersions(it) }
            Mode.LIBGAME -> versionAction()
            Mode.LIST -> {
                if (hub() && tile()?.id == "store") { openStore(); return }
                if (hub() && tile()?.id == "apps") { openApps(); return }
                val g = game() ?: return
                val e = if (g.pkg == null) Catalog.sys(g.sys)?.let { Launcher.emuFor(store, it) } else null
                if (e != null && e.install != null && Launcher.resolvePackage(act, e, store) == null) {
                    // emulador ainda não instalado: leva direto para a tela de instalar
                    mode = Mode.EMUS; loadEmuExtra(); ei = emuRows().indexOfFirst { it.emu.install?.github == e.install.github }.coerceAtLeast(0)
                    say("Instale o ${e.name} para jogar (A)"); return
                }
                startLaunch(g, e)
            }
            Mode.EMUS -> emuRows().getOrNull(ei)?.let { r -> if (r.emu.install == null) r.pkg?.let { p -> act.packageManager.getLaunchIntentForPackage(p)?.let { act.startActivity(it) } } else installEmus(listOf(r.emu)) }
            Mode.STORE -> storeItem()?.let { if (it.droid != null && !storeInfo) openInfo(it) else storeAction(it) }
            Mode.APPS -> openApp(ai)
            Mode.FILES -> fileItems().getOrNull(fi)?.run?.invoke(1)
            Mode.MUSIC -> musicA()
            Mode.CHAT -> chatWrite()
            Mode.TROPHY -> if (trophyTab == 2) openLibrary(free = false) else if (trophyTab == 1) trophyPlay()
            Mode.SETUP -> setupItems().getOrNull(oi)?.run?.invoke(1)
            Mode.OPTIONS -> options().getOrNull(oi)?.run?.invoke(1)
            Mode.CFG -> cfgItems().getOrNull(ci)?.run?.invoke(1)
            Mode.MEDIA -> chooseMedia()
            else -> {}
        }
    }

    fun back() {
        if (mode == Mode.STORE && storeInfo) { storeInfo = false; redraw(); return }
        if (achTopKey != null) { achTopKey = null; redraw(); return }
        if (mode == Mode.LIST && hub() && !store.hubCar) return   // no Hub a biblioteca é a tela principal: o B não sai dela
        if (mode == Mode.SETUP) { if (step > 0) { step--; oi = 0 }; return }
        if (mode == Mode.FILES) { fileBack(); redraw(); return }
        if (mode == Mode.MEDIA && found != null) { found = null; mi = 0; return }
        if (mode == Mode.LIB && libQuery.isNotEmpty()) { libQuery = ""; li = 0; return }
        if (mode == Mode.CHAT) Chat.close()
        if (mode == Mode.MUSIC && musicOpen != null) { musicOpen = null; mui = 0; return }
        mode = when (mode) { Mode.MUSIC, Mode.CHAT -> Mode.APPS; Mode.APPS -> Mode.HOME; Mode.LIBGAME -> Mode.LIB; Mode.LIB -> Mode.TROPHY; Mode.TROPHY -> Mode.HOME; Mode.CFG -> cfgFrom; Mode.ACH -> Mode.LIST; Mode.EMUS -> if (store.setupDone) Mode.OPTIONS else Mode.SETUP; Mode.MEDIA -> Mode.LIST; Mode.LIST, Mode.OPTIONS, Mode.STORE -> Mode.HOME; else -> mode }
    }

    /** X na lista de jogos (ou tocar em "Conquistas"): todas as conquistas do jogo na tela de baixo */
    /** no Hub, o detalhe das conquistas aparece só na tela de cima (a de baixo continua no Hub) */
    var achTopKey: String? = null
    fun openAchievements() {
        if (mode != Mode.LIST) return
        val g = game() ?: return
        when {
            !Cheevos.connected(store) -> say("Conecte o RetroAchievements em Opções")
            !Cheevos.supports(g) -> say("Este sistema não tem conquistas pelo ZallOS")
            hub() && !store.hubCar -> { achTopKey = if (achTopKey == g.key) null else g.key; Cheevos.request(store, g); redraw() }
            else -> { achPage = 0; mode = Mode.ACH; Cheevos.request(store, g) }
        }
    }

    fun fav() { if (mode == Mode.LIST) game()?.let { store.toggleFav(it.key) } }

    // ---------- START: configurações do jogo e do sistema (cada pasta com o seu visual) ----------
    var ci = 0; var cfgFrom = Mode.HOME
    val palette = listOf(0xFF7B5CFF, 0xFFE04848, 0xFFF2843A, 0xFFF2B316, 0xFF21B573, 0xFF20A4B8, 0xFF3D7BE0, 0xFFD84FB0, 0xFF6B7585, 0xFF2B2F3A).map { it.toInt() }
    fun cfgSys(): Sys? = tile()?.let { Catalog.sys(it.id) } ?: game()?.let { Catalog.sys(it.sys) }

    fun cfgItems(): List<Opt> {
        val o = mutableListOf<Opt>()
        val g = if (cfgFrom == Mode.LIST) game() else null
        if (g != null && g.pkg != null) {
            o += Opt(if (store.isFav(g.key)) "Tirar dos favoritos" else "Pôr nos favoritos", "Y") { store.toggleFav(g.key) }
            o += Opt("Desinstalar ${g.title}", "›") { uninstall(g.pkg, g.title) }
        }
        if (g != null && g.pkg == null) {
            o += Opt("Capa, fundo e logo do jogo", "›") { openMedia(g) }
            o += Opt("Buscar imagens deste jogo de novo", "›") { rescrape(g) }
            if (Cheevos.supports(g)) o += Opt("Conquistas", "X ›") { mode = Mode.LIST; openAchievements() }
            o += Opt(if (store.isFav(g.key)) "Tirar dos favoritos" else "Pôr nos favoritos", "Y") { store.toggleFav(g.key) }
        }
        val del = g?.takeIf { it.pkg == null }
        val s = cfgSys() ?: return o
        val emus = s.emus.filter { it in Catalog.emus }
        Launcher.emuFor(store, s)?.let { cur ->
            o += Opt("Emulador · ${s.short}", if (emus.size > 1) "‹ ${cur.name} ›" else cur.name, emus.size > 1) { d ->
                if (emus.size > 1) store.setEmu(s.id, emus[(emus.indexOf(cur.id) + d + emus.size) % emus.size]) }
        }
        val col = store.sysColor(s.id, s.color)
        o += Opt("Cor de ${s.short}", "‹ ● ›", true) { d ->
            val i = palette.indexOf(col).let { if (it < 0) 0 else it }
            store.setSysColor(s.id, palette[(i + d + palette.size) % palette.size]) }
        val arts = listOf("sys" to "desenho do sistema", "game" to "capa do último jogo", "none" to "sem arte")
        val ai = arts.indexOfFirst { it.first == store.sysArt(s.id) }.coerceAtLeast(0)
        o += Opt("Arte do banner", "‹ ${arts[ai].second} ›", true) { d -> store.setSysArt(s.id, arts[(ai + d + arts.size) % arts.size].first) }
        o += Opt("Listras no banner", if (store.sysStripes(s.id)) "‹ Sim ›" else "‹ Não ›", true) { store.setSysStripes(s.id, !store.sysStripes(s.id)) }
        o += Opt("Visual padrão de ${s.short}", "›") { store.resetSys(s.id); say("Visual de ${s.name} restaurado") }
        // fica no fim da lista e ainda pede confirmação (com "Cancelar" já escolhido)
        if (del != null) o += Opt("Excluir jogo do cartão…", "") { act.askDelete(del) }
        return o
    }

    fun openCfg() {
        val t = tile() ?: return
        if (mode == Mode.HOME && (t.id == "opt" || Catalog.sys(t.id) == null && t.id != "rec" && t.id != "fav")) return
        if (mode == Mode.HOME && Catalog.sys(t.id) == null) { say("Abra um jogo e aperte START"); return }
        cfgFrom = mode; ci = 0; mode = Mode.CFG
    }

    private fun openMedia(g: Game) {
        if (!Scraper.supports(g)) { say("Sem fonte de imagens para este sistema"); return }
        mode = Mode.MEDIA; mediaTab = 0; mi = 0; found = null; lastTerm = ""
        if (Scraper.candidates(g, Scraper.Kind.COVER).isEmpty()) rescrape(g) { ok -> if (!ok && mode == Mode.MEDIA) askSearch() }
    }

    private fun rescrape(g: Game, then: ((Boolean) -> Unit)? = null) {
        busy = "Buscando imagens de ${g.title}…"
        Thread { val ok = runCatching { Scraper.scrapeGame(store, g) }.getOrDefault(false); Scraper.Kind.values().forEach { Art.forget(g, it) }
            act.runOnUiThread { busy = null
                say(if (ok) "Imagens atualizadas ✓" else "Não achei pelo nome do arquivo · aperte X para buscar por nome")
                redraw(); then?.invoke(ok) } }.start()
    }

    fun start() {
        if (mode == Mode.MUSIC) { ZallMusic.toggle(); return }
        if (mode == Mode.EMUS) { val m = Installer.missing(act, this); if (m.isEmpty()) say("Nenhum emulador faltando") else installEmus(m); return }
        // no Início, START abre as opções do console inteiro; a pasta do sistema fica no X
        if (mode == Mode.HOME) { mode = Mode.OPTIONS; oi = 0; Sfx.play(Sfx.S.OK); return }
        if (mode == Mode.LIST) { openCfg(); return }
    }

    // ---------- abrir jogo: cartucho na tela de cima, depois o emulador ----------
    /** pacote do emulador que ficou aberto do último jogo (null = fechado) */
    var openPkg: String? = null

    /** desligar/reiniciar: com root direto; senão abre o menu de energia do Android pelo serviço do ZallOS */
    /** lista de apps abertos do Android (pelo serviço do ZallOS; alguns Androids não mostram com outra tela inicial) */
    fun recents() {
        if (Closer.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS) == true) return
        say("Ligue Opções › Emuladores › Permitir fechar emuladores, ou use \"Sair para o Android\"")
    }

    fun power(reboot: Boolean) {
        Thread {
            val ok = runCatching { Runtime.getRuntime().exec(arrayOf("su", "-c", if (reboot) "reboot" else "reboot -p")).waitFor() == 0 }.getOrDefault(false)
            if (!ok) act.runOnUiThread {
                if (Closer.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) == true) return@runOnUiThread
                say("Para desligar por aqui, ligue Opções › Emuladores › Permitir fechar emuladores")
            }
        }.start()
    }

    // ---------- jogos abertos (o Android não deixa ver os apps de outros, então o ZallOS anota o que ele abriu) ----------
    private fun bootAt() = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
    fun openList(): List<Pair<String, String>> {
        if (kotlin.math.abs(store.openBoot - bootAt()) > 120_000) { store.openApps = ""; store.openBoot = bootAt() }   // religou: nada aberto
        return store.openApps.lines().mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0] to it[1] } }
    }
    private fun markOpen(pkg: String, name: String) {
        val l = openList().filter { it.first != pkg } + (pkg to name.replace('\n', ' ').replace('\t', ' '))
        store.openApps = l.takeLast(12).joinToString("\n") { "${it.first}\t${it.second}" }
    }
    fun markClosed(pkg: String) { store.openApps = openList().filter { it.first != pkg }.joinToString("\n") { "${it.first}\t${it.second}" } }
    fun showOpen() {
        val l = openList().reversed()
        if (l.isEmpty()) { say("Nenhum jogo aberto pelo ZallOS desde que o console ligou"); return }
        fun label(p: Pair<String, String>) = p.second + if (Closer.instance?.hasWindow(p.first) == true) "  (na tela)" else ""
        act.pickFrom("Jogos abertos · escolha para fechar", l.map(::label) + "Fechar todos") { i ->
            val targets = if (i >= l.size) l else listOf(l[i])
            if (android.os.Build.VERSION.SDK_INT >= 34 && !Closer.available()) { act.closeApp(targets[0].first); return@pickFrom }   // explica como liberar
            act.confirm("Fechar ${if (targets.size == 1) targets[0].second else "${targets.size} jogos"}?",
                "Salve o jogo antes: fechar à força perde o que não foi salvo.", "Fechar") {
                Thread { targets.forEachIndexed { n, t ->
                    act.runOnUiThread { act.closeApp(t.first); markClosed(t.first); if (openPkg == t.first) openPkg = null }
                    if (n < targets.size - 1) Thread.sleep(4500)   // o atalho de "Forçar parada" faz um de cada vez
                }; act.runOnUiThread { say(if (targets.size == 1) "${targets[0].second} fechado ✓" else "Jogos fechados ✓"); redraw() } }.start()
            }
        }
    }

    /**
     * Saiu do jogo pelo menu do emulador: o Android deixa o emulador rodando escondido (DuckStation, PPSSPP,
     * SeedlessDS…). Com "Fechar o emulador ao sair do jogo" ligado, fecha de vez — só se ele não estiver mais
     * em nenhuma tela. O RetroArch fica de fora: o Quit dele já encerra o app.
     */
    fun closeLeftover(pkg: String?) {
        if (pkg == null || !store.closeEmu || "retroarch" in pkg) { pkg?.let { if ("retroarch" in it) markClosed(it) }; return }
        act.window.decorView.postDelayed({
            if (mode == Mode.PLAY || Closer.instance?.hasWindow(pkg) != false) return@postDelayed
            closingUntil = System.currentTimeMillis() + 5000; act.closeApp(pkg); markClosed(pkg)
        }, 1500)
    }

    fun closeOpen() { openPkg?.let { closingUntil = System.currentTimeMillis() + 5000; act.closeApp(it); markClosed(it) }; openPkg = null }

    /** enquanto um emulador está sendo fechado, o próximo jogo espera (senão o fechamento pegava o jogo novo) */
    @Volatile var closingUntil = 0L

    private var resumeSlot = -1
    private var raChecked = false
    private fun startLaunch(g: Game, e: Emu?, resumeSlot: Int = -1) {
        this.resumeSlot = resumeSlot
        // primeira vez no RetroArch sem login de jogo: pede a senha uma vez (dá para pular)
        if (e?.core != null && store.raManaged && store.raUser.isNotEmpty() && store.raToken.isEmpty() && !store.flag("ra_login_asked")) {
            store.setFlag("ra_login_asked"); act.askRaGameLogin(then = { startLaunch(g, e) }); return
        }
        val o = openPkg
        if (o != null && !store.closeEmu && act.isRunning(o)) {
            act.askCloseOpen(o) { close -> if (close) closeOpen() else openPkg = null; reallyLaunch(g, e) }
            return
        }
        if (o != null) closeOpen()
        reallyLaunch(g, e)
    }

    private fun reallyLaunch(g: Game, e: Emu?) {
        // SeedlessDS só abre jogos de pastas da biblioteca dele: na primeira vez, e sempre que os jogos de DS
        // mudarem de pasta, explica antes de abrir (depois o jogo cobre a tela e o aviso não aparece)
        if (g.pkg == null && e?.id == "seedlessds") { val dir = java.io.File(g.path).parentFile?.path
            if (dir != null && dir != store.seedlessDir) {
                val zall = Catalog.userDir().name; val folder = generateSequence(java.io.File(dir)) { it.parentFile }.firstOrNull { it.name.equals(zall, true) }?.name ?: java.io.File(dir).name
                // aparece um instante depois: o mesmo aperto do A que abriu o jogo não confirma o aviso sem querer
                act.window.decorView.postDelayed({ TrDialog(act).setTitle("SeedlessDS")
                    .setMessage("O SeedlessDS só abre jogos de pastas que estão na Biblioteca dele.\n\nSe ele disser \"Can't open game\": toque em OPEN LIBRARY, adicione a pasta \"$folder\" e abra o jogo de novo. É uma vez só e vale para todas as pastas dentro dela.")
                    .setPositiveButton("Abrir o jogo") { _, _ -> store.seedlessDir = dir; reallyLaunch(g, e) }
                    .setNegativeButton("Agora não", null).show() }, 400)
                return
            } }
        launching = g; launchAt = System.currentTimeMillis(); mode = Mode.LAUNCH; playEmu = e
        Sfx.play(Sfx.S.LAUNCH)
        val wait = (closingUntil - System.currentTimeMillis()).coerceAtLeast(0L)
        if (wait > 0) say("Terminando de fechar o emulador…")
        act.window.decorView.postDelayed({ doLaunch(g) }, 2500 + wait)
    }

    private fun doLaunch(g: Game) {
        if (mode != Mode.LAUNCH) return
        // RetroArch esquecido aberto: fecha antes, senão ele se encerra ao receber o jogo novo e o jogo não abre
        val e = playEmu
        if (g.pkg == null && e != null && e.id.startsWith("ra_") && !raChecked) {
            val pkg = Launcher.resolvePackage(act, e, store)
            if (pkg != null) { raKill(pkg) { raChecked = true; doLaunch(g); raChecked = false }; return }
        }
        launching = null
        Music.release(); ZallMusic.pause()   // entrou no jogo: para a música do ZallOS (e o ZallMusic)
        // PPSSPP: sempre com a configuração do RG DS (desempenho, botões Nintendo, tela cheia)
        if (playEmu?.id == "ppsspp") runCatching { Ppsspp.tune() }
        val dual = dualScreen(g)
        val top = if (!dual) act.topDisplayForGame() else null
        // jogo Android de 2 telas: o ZallOS sai da tela de cima para o painel do jogo aparecer lá (volta sozinho depois)
        // feitos para o AYN Thor: lá a tela "principal" é a de cima; no RG DS é a de baixo.
        // Abre o jogo direto na tela de cima, para ele ficar em cima e o painel embaixo.
        val flip = dual && Ports.flipOnRgds(act, g.pkg)
        val flipTo = if (flip) act.topDisplayForGame() else null
        // SeedlessDS: abre embaixo e ele mesmo põe a outra tela do DS em cima (janela dele, sem depender de toque).
        // Aberto em cima, o Android barrava a janela dele embaixo até a pessoa tocar no jogo.
        val seedless = g.pkg == null && playEmu?.id == "seedlessds"
        if (dual && (g.pkg != null || seedless) && !flip) act.topDisplayForGame()
        val err = Launcher.launch(act, g, store, top ?: flipTo)
        if (err != null) { act.restoreTop(); mode = Mode.LIST; Sfx.play(Sfx.S.ERROR); say(err); return }
        openPkg = if (g.pkg == null) playEmu?.let { Launcher.resolvePackage(act, it, store) } else null
        (g.pkg ?: openPkg)?.let { markOpen(it, g.title + (playEmu?.takeIf { g.pkg == null }?.let { " · ${it.name}" } ?: "")) }
        if (top != null) { playing = g; playAt = System.currentTimeMillis(); achPage = 0; playTab = 0; slot = 1; slots = emptyList(); Saves.reset(); mode = Mode.PLAY; act.enterPlay() }
        else mode = Mode.LIST
        // reabriu depois do login: volta para onde estava
        if (resumeSlot >= 0) { val n = resumeSlot; resumeSlot = -1; act.window.decorView.postDelayed({ Thread { runCatching { Saves.load(g, n) } }.start() }, 6000) }
        redraw()
    }

    /** jogo fechado (botão na tela de baixo, ou o RetroArch parou de responder) */
    /**
     * Fecha o RetroArch de vez. O QUIT nem sempre encerra o processo no Android; mas quando o RetroArch recebe
     * um pedido para abrir OUTRO jogo, ele se encerra sozinho (finish + exit). Usamos isso: só se ele ainda estiver aberto.
     */
    private fun raKill(pkg: String, always: Boolean = false, done: (() -> Unit)? = null) = Thread {
        closingUntil = System.currentTimeMillis() + 8000
        val running = Saves.running()
        if (running) {
            RaCmd.send("QUIT"); Thread.sleep(1200)
            // não manda mais "abrir outro jogo" (isso jogava o RetroArch na tela de baixo); usa o fechamento normal do sistema
            Thread.sleep(300)
        }
        // mesmo depois do "sair" o processo do RetroArch fica vivo: força a parada sempre
        if (running || always) {
            act.runOnUiThread { act.closeApp(pkg); markClosed(pkg) }; Thread.sleep(3000)
        }
        closingUntil = System.currentTimeMillis() + 800   // um respiro para o Android terminar de matar o processo
        done?.let { act.runOnUiThread(it) }
    }.start()

    fun endPlay(quit: Boolean) {
        if (mode != Mode.PLAY) return
        val raPkg = if (quit && playEmu?.id?.startsWith("ra_") == true) playEmu?.let { Launcher.resolvePackage(act, it, store) } else null
        if (quit && playEmu?.id?.startsWith("ra_") == true) { RaCmd.send("QUIT"); act.window.decorView.postDelayed({ RaCmd.send("QUIT") }, 300) }
        playing = null; mode = Mode.LIST
        store.finishSession()
        act.leavePlay()
        if (store.cloudAuto && store.driveOn) act.window.decorView.postDelayed({ act.driveSaveNow(quiet = true) }, 4000)
        if (raPkg != null && store.closeEmu) act.window.decorView.postDelayed({ raKill(raPkg, always = true) }, 600)
        else if (quit && store.closeEmu) act.window.decorView.postDelayed({ closeOpen() }, 1500)
        else if (!quit) closeLeftover(openPkg)   // saiu pelo menu do emulador
        redraw()
    }

    /** login do RetroAchievements a partir do jogo: o RetroArch só lê o login ao abrir, então salva, fecha e reabre o jogo */
    fun raLoginFromPlay() {
        val g = playing ?: return; val e = playEmu
        act.askRaGameLogin(then = {
            if (store.raToken.isEmpty()) return@askRaGameLogin
            say("Salvando e reabrindo o jogo com as conquistas…")
            Thread {
                runCatching { Saves.save(act, g, 9) }   // guarda onde estava (slot 9) antes de reabrir
                act.runOnUiThread {
                    endPlay(quit = true)
                    act.window.decorView.postDelayed({ mode = Mode.LIST; startLaunch(g, e, resumeSlot = 9) }, 2500)
                }
            }.start()
        })
    }

    fun raCommand(cmd: String, msg: String) { RaCmd.send(cmd); say(msg) }

    // ---------- saves por slot (aba da tela de baixo durante o jogo) ----------
    var playTab = 0; var slot = 1; var slots: List<Saves.Slot> = emptyList()
    fun refreshSlots() { val g = playing ?: return; Thread { val l = Saves.list(act, g, store.slotCount(g.key)); act.runOnUiThread { slots = l; redraw() } }.start() }
    fun pickPlayTab(t: Int) { playTab = t; if (t == 1) refreshSlots(); redraw() }
    fun pickSlot(n: Int) { slot = n; redraw() }
    fun addSlot() { val g = playing ?: return; val n = store.slotCount(g.key) + 1; if (n > 7) { say("Até 7 slots"); return }; store.setSlotCount(g.key, n); slot = n; refreshSlots() }
    fun saveSlot() { val g = playing ?: return; val n = slot; busy = "Salvando no slot $n…"; redraw()
        Thread { val m = Saves.save(act, g, n); act.runOnUiThread { busy = null; say(m); Sfx.play(Sfx.S.DONE) }; refreshSlots() }.start() }
    fun loadSlot() { val g = playing ?: return; val n = slot
        if (slots.firstOrNull { it.n == n }?.state == null) { say("O slot $n está vazio"); return }
        Thread { val m = Saves.load(g, n); act.runOnUiThread { say(m) } }.start() }

    private fun chooseMedia() {
        val g = game() ?: return; val m = mediaList().getOrNull(mi) ?: return; val k = mediaKind()
        busy = "Baixando ${m.name.ifEmpty { m.type }}…"; redraw()
        Thread { val ok = runCatching { Scraper.choose(m, g, k) }.isSuccess; Art.forget(g, k)
            act.runOnUiThread { busy = null; say(if (ok) "Imagem trocada" else "Falha ao baixar"); redraw() } }.start()
    }

    /** baixa capas de todos os jogos que ainda não têm (ao achar jogos novos, se ligado) */
    fun scrapeAll(force: Boolean = false) {
        if (covers != null || (!force && !store.autoScrape)) return
        if (!act.online()) { if (force) say("Sem internet. Conecte o Wi-Fi em Opções › Wi-Fi"); return }
        val list = all()
        Thread {
            Scraper.scrapeMissing(store, list, force) { d, t, name ->
                act.runOnUiThread { covers = if (d < t) "Capas $d/$t" else null; if (d >= t) { Art.clear(); if (force && t == 0) say("Todos os jogos já têm capa") }; redraw() }
            }
        }.start()
    }

    /** baixa e instala um ou mais emuladores, um de cada vez */
    // ---------- Conquistas: últimas ganhas · por jogo · biblioteca do RetroAchievements ----------
    var trophyTab = 0; var ti = 0
    val trophyTabs = listOf("Recentes", "Por jogo", "Biblioteca")
    fun openTrophies() { mode = Mode.TROPHY; ti = 0; Trophies.refresh(store) { act.runOnUiThread { redraw() } }; redraw() }
    fun trophyTabGo(d: Int) { trophyTab = (trophyTab + d + 3) % 3; ti = 0 }
    fun pickTrophyTab(i: Int) { trophyTab = i; ti = 0; redraw() }
    fun trophyCount() = when (trophyTab) { 0 -> Trophies.recent?.size ?: 0; 1 -> Trophies.games?.size ?: 0; else -> 0 }
    fun tapTrophy(i: Int) { if (mode != Mode.TROPHY) return; if (i == ti) confirm() else ti = i; redraw() }
    fun trophyGameId(): Int? = when (trophyTab) { 0 -> Trophies.recent?.getOrNull(ti)?.gameId; 1 -> Trophies.games?.getOrNull(ti)?.id; else -> null }
    /** A num jogo de "Por jogo": se você tem o jogo, abre */
    private fun trophyPlay() {
        val gp = Trophies.games?.getOrNull(ti) ?: return
        fun norm(t: String) = t.lowercase().replace(Regex("\\(.*?\\)|\\[.*?]|~.*?~"), "").replace(Regex("[^a-z0-9]"), "")
        val want = norm(gp.title)
        val g = list("all").firstOrNull { it.pkg == null && norm(it.title) == want }
        if (g == null) { say("${gp.title} não está nos seus jogos"); return }
        startLaunch(g, Catalog.sys(g.sys)?.let { Launcher.emuFor(store, it) })
    }

    // ---------- loja: 2 Telas · 1 Tela · Homebrew ----------
    var pi = 0
    var storeTab = Ports.Tab.DUAL
    var storeFilter = 0
    fun storeItems() = Ports.list(storeTab, storeFilter)
    fun storeItem() = storeItems().getOrNull(pi)
    // ---------- Apps: ZallWeb, ZallMusic e Comunidade ----------
    val apps = listOf("web", "music", "chat", "files")
    var ai = 0; var mui = 0; var chatOff = 0
    var chatRoom: Int get() = Chat.room; set(v) { Chat.room = v }
    fun openApps() { mode = Mode.APPS; redraw() }
    fun openApp(i: Int) {
        when (apps.getOrNull(i)) {
            "web" -> { ownActivity = true; act.startActivity(android.content.Intent(act, WebActivity::class.java)) }
            "music" -> { ZallMusic.init(act); ZallMusic.onlineCovers = store.musicCovers; mode = Mode.MUSIC; ZallMusic.onUpdate = { act.runOnUiThread { redraw() } }; ZallMusic.scan(); mui = ZallMusic.cur.coerceAtLeast(0) }
            "files" -> { mode = Mode.FILES; if (fdir[0] == null && fdir[1] == null) { fdir[0] = Catalog.userDir(); fdir[1] = null }; side = 0; Files.onEvent = { act.runOnUiThread { say(Files.lastEvent); redraw() } } }
            "chat" -> { mode = Mode.CHAT; ownActivity = true
                if (!chatPicked) { Chat.room = Chat.defaultRoom(); chatPicked = true }
                Chat.nick = store.profileName.ifBlank { "Jogador" }.take(20); Chat.icon = store.recent().firstOrNull()?.substringBefore('|')?.takeIf { PixelIcons.has(it) } ?: "nds"
                Chat.onAny = { act.runOnUiThread { redraw() } }; act.startActivity(android.content.Intent(act, ChatActivity::class.java)) }
        }
        redraw()
    }
    // ---------- pastas das ROMs ----------
    /** o que a procura achou: pasta → quantos jogos (null = procurando) */
    @Volatile var romFound: List<Pair<java.io.File, Int>>? = null
    fun pretty(f: java.io.File) = f.absolutePath.replace("/storage/emulated/0", "Aparelho").replace(Regex("^/storage/[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}"), "Cartão SD")

    /** procura jogos: nas pastas de sempre e em qualquer pasta (até 2 níveis) que tenha subpastas de consoles (nds, gba, psx…) */
    fun findRoms() {
        romFound = null; redraw()
        Thread {
            val sysFolders = Catalog.systems.flatMap { it.folders }.map { it.lowercase() }.toSet()
            val skip = setOf("android", "dcim", "pictures", "movies", "music", "alarms", "notifications", "ringtones", "podcasts", "audiobooks", "recordings", "documents", "lost.dir", "capas", "steam", "ra", "retroarch")
            fun hasSys(d: java.io.File) = d.listFiles()?.any { it.isDirectory && it.name.lowercase() in sysFolders } == true
            val vols = act.getExternalFilesDirs(null).filterNotNull().map { java.io.File(it.absolutePath.substringBefore("/Android/")) }.distinctBy { it.absolutePath }
            val cands = ArrayList<java.io.File>(store.roots(act))
            for (v in vols) for (a in v.listFiles() ?: emptyArray()) {
                if (!a.isDirectory || a.name.startsWith(".") || a.name.lowercase() in skip) continue
                if (hasSys(a)) cands += a
                for (b in a.listFiles() ?: emptyArray()) if (b.isDirectory && !b.name.startsWith(".") && b.name.lowercase() !in skip && hasSys(b)) cands += b
            }
            val out = ArrayList<Pair<java.io.File, Int>>()
            for (d in cands.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.path) }) {
                if (!d.isDirectory) continue
                if (out.any { d.absolutePath.startsWith(it.first.absolutePath + "/") }) continue
                val n = runCatching { Scanner.scan(act, listOf(d)).values.sumOf { it.size } }.getOrDefault(0)
                if (n > 0) out += d to n
            }
            // achou jogos fora das pastas de sempre: passa a procurar lá também
            val known = store.roots(act).map { it.absolutePath }.toSet()
            val novas = out.map { it.first }.filter { it.absolutePath !in known }
            novas.forEach { store.addRoot(it) }
            act.runOnUiThread { romFound = out; if (novas.isNotEmpty()) act.rescan(); redraw() }
        }.start()
    }

    fun romItems(): List<Opt> {
        val f = romFound ?: return listOf(Opt("Procurando seus jogos…", "") {}, Opt("Indicar a pasta dos jogos", "›") { act.pickRomFolder() })
        if (f.isEmpty()) return listOf(Opt("Indicar a pasta dos jogos", "›") { act.pickRomFolder() }, Opt("Procurar de novo", "›") { findRoms() })
        return f.map { (d, n) -> Opt(pretty(d), if (n == 1) "1 jogo" else "$n jogos") {} } +
            listOf(Opt("Indicar outra pasta", "›") { act.pickRomFolder() }, Opt("Procurar de novo", "›") { findRoms() })
    }

    /** Opções › Jogos › Pastas das ROMs */
    fun romFolders() {
        val extra = store.extraRoots
        val opts = ArrayList<Pair<String, () -> Unit>>()
        store.autoRoots(act).filter { it.isDirectory }.forEach { d -> opts += "✓ ${pretty(d)} (automática)" to {} }
        extra.forEach { d -> opts += "✕ Tirar ${pretty(d)}" to { act.confirm("Tirar esta pasta?", "O ZallOS para de procurar jogos em ${pretty(d)}. Nenhum arquivo é apagado.", "Tirar") { store.extraRoots = store.extraRoots.filter { it.absolutePath != d.absolutePath }; act.rescan(); say("Pasta tirada") } } }
        opts += "＋ Indicar outra pasta" to { act.pickRomFolder() }
        opts += "Procurar pastas com jogos" to { findRoms(); say("Procurando…") }
        act.pickFrom("Pastas das ROMs", opts.map { it.first }) { i -> opts.getOrNull(i)?.second?.invoke(); redraw() }
    }

    // ---------- ZallArquivos: dois painéis (esquerda e direita) ----------
    val fdir = arrayOfNulls<java.io.File>(2); val fidx = IntArray(2); var side = 0
    var fileDir: java.io.File? get() = fdir[side]; set(v) { fdir[side] = v }
    var fi: Int get() = fidx[side]; set(v) { fidx[side] = v }
    @Volatile var fileBusy: String? = null
    fun fileList(s: Int = side): List<java.io.File> = fdir[s]?.let { Files.list(it) } ?: emptyList()
    fun fileItems(s: Int = side): List<Opt> {
        val d = fdir[s] ?: return Files.roots(act).map { r ->
            Opt(r.name, runCatching { Files.size(android.os.StatFs(r.dir.path).availableBytes) + " livres" }.getOrDefault("")) { r.dir.mkdirs(); fdir[s] = r.dir; fidx[s] = 0 } }
        return Files.list(d).map { f -> Opt(f.name, if (f.isDirectory) "pasta" else Files.size(f.length())) { if (f.isDirectory) { fdir[s] = f; fidx[s] = 0 } else fileMenu(f) } }
    }
    private fun fileBack() {
        val d = fileDir ?: run { Files.stop(); mode = Mode.APPS; return }
        val atRoot = Files.roots(act).any { it.dir.absolutePath == d.absolutePath }
        val from = d.name
        fileDir = if (atRoot) null else d.parentFile
        fi = if (atRoot) 0 else fileList().indexOfFirst { it.name == from }.coerceAtLeast(0)
    }
    private fun fileDone(msg: String) { act.runOnUiThread { say(msg); for (s in 0..1) fidx[s] = fidx[s].coerceIn(0, maxOf(0, fileItems(s).size - 1)); redraw() } }

    /** copia ou move o item escolhido no painel do outro lado para a pasta aberta em [toSide] */
    fun transfer(move: Boolean, toSide: Int = 1 - side) {
        if (fileBusy != null) { say("Espere terminar: $fileBusy"); return }
        val from = 1 - toSide
        val src = fileList(from).getOrNull(fidx[from]) ?: run { say(if (fdir[from] == null) "Abra uma pasta do lado ${if (from == 0) "esquerdo" else "direito"}" else "Escolha um arquivo ou pasta"); return }
        val dst = fdir[toSide] ?: run { say("Abra uma pasta do lado ${if (toSide == 0) "esquerdo" else "direito"} primeiro"); return }
        if (src.parentFile?.absolutePath == dst.absolutePath) { say("Os dois lados estão na mesma pasta"); return }
        if (dst.absolutePath == src.absolutePath || dst.absolutePath.startsWith(src.absolutePath + "/")) { say("Não dá para pôr uma pasta dentro dela mesma"); return }
        fileBusy = (if (move) "Movendo " else "Copiando ") + src.name + "…"; redraw()
        Thread {
            val r = runCatching { Files.paste(src, dst, move) }
            act.runOnUiThread {
                fileBusy = null
                r.onSuccess { n -> fidx[toSide] = fileList(toSide).indexOfFirst { it.name == n.name }.coerceAtLeast(0) }
                fileDone(r.fold({ "${if (move) "Movido" else "Copiado"} ✓ ${it.name}" }, { "Não deu: ${it.message ?: "erro"}" }))
            }
        }.start()
    }

    fun fileMenu(f: java.io.File) {
        val to = if (side == 0) "→ direita" else "← esquerda"
        val opts = listOf("Copiar para a $to", "Mover para a $to", "Renomear", "Apagar")
        act.pickFrom(f.name, opts.map { it.replace("a → direita", "a direita →").replace("a ← esquerda", "a esquerda ←") }) { i ->
            when (i) {
                0, 1 -> transfer(move = i == 1)
                2 -> act.askText("Renomear", "novo nome", f.name) { n -> val nn = n.trim().substringAfterLast('/')
                    if (nn.isNotEmpty() && nn != f.name) { if (f.renameTo(java.io.File(f.parentFile, nn))) fileDone("Renomeado ✓") else fileDone("Não deu para renomear") } }
                3 -> act.confirm("Apagar ${f.name}?", if (f.isDirectory) "A pasta e tudo dentro dela serão apagados para sempre. Não dá para desfazer." else "O arquivo será apagado para sempre. Não dá para desfazer.", "Apagar", danger = true) {
                    Thread { val ok = f.deleteRecursively(); fileDone(if (ok) "Apagado" else "Não deu para apagar tudo") }.start() }
            }
            redraw()
        }
    }
    fun filesX() {
        val d = fileDir
        val sel = fileList().getOrNull(fi)
        val opts = ArrayList<Pair<String, () -> Unit>>()
        if (sel != null) opts += "${sel.name}…" to { fileMenu(sel) }
        if (d != null) opts += "Nova pasta" to { act.askText("Nova pasta", "nome da pasta", "") { n -> val nn = n.trim().substringAfterLast('/'); if (nn.isNotEmpty()) { java.io.File(d, nn).mkdirs(); fileDone("Pasta criada ✓") } } }
        if (fdir[1 - side] != null && d != null) opts += "Abrir esta pasta do outro lado" to { fdir[1 - side] = d; fidx[1 - side] = 0 }
        opts += (if (Files.running) "Desligar acesso pelo PC" else "Acessar pelo PC (Wi‑Fi)") to {
            if (Files.running) { Files.stop(); say("Acesso pelo PC desligado") }
            else if (Files.ip() == null) say("Conecte o Wi‑Fi primeiro")
            else { Files.start(act); say("Abra no PC o endereço da tela de cima") } }
        act.pickFrom(d?.name ?: "Arquivos", opts.map { it.first }) { i -> opts.getOrNull(i)?.second?.invoke(); redraw() }
    }

    /** abriu uma tela do próprio ZallOS (chat, navegador): a música do menu continua */
    var ownActivity = false
    /** outro app está na frente: o ZallOS fica quieto */
    @Volatile var away = false
    /** voltou do aviso de desinstalar: se o app saiu mesmo, sai das opções dele e volta para a lista */
    fun afterUninstall() {
        val (pkg, name) = uninstalling ?: return; uninstalling = null
        val gone = runCatching { act.packageManager.getPackageInfo(pkg, 0) }.isFailure
        if (!gone) return
        if (mode == Mode.CFG) { mode = cfgFrom; gi = 0 }
        say("$name desinstalado ✓")
    }
    private var chatPicked = false
    fun tapApp(i: Int) { if (mode != Mode.APPS) return; if (i == ai) confirm() else ai = i; redraw() }
    // ---------- ZallMusic: abas Todas / Playlists / Artistas ----------
    data class MRow(val kind: String, val title: String, val sub: String, val track: Int = -1, val key: String = "")
    val musicTabs = listOf("Todas", "Playlists", "Artistas")
    var musicTab = 0; var musicOpen: String? = null
    fun pickMusicTab(i: Int) { musicTab = i; musicOpen = null; mui = 0; redraw() }
    fun musicRows(): List<MRow> {
        val ts = ZallMusic.tracks ?: return emptyList()
        fun tr(i: Int) = MRow("track", ts[i].title, ts[i].artist + (if (ts[i].album.isNotEmpty()) " · " + ts[i].album else ""), i)
        val open = musicOpen
        return when {
            musicTab == 0 -> ts.indices.map(::tr)
            musicTab == 1 && open == null -> listOf(MRow("new", "Nova playlist", "criar uma lista")) + ZallMusic.playlists().map { MRow("pl", it.name, "${it.paths.size} músicas", key = it.name) }
            musicTab == 1 -> ZallMusic.playlistTracks(open!!).map(::tr)
            open == null -> ts.groupBy { it.artist }.map { (a, l) -> MRow("artist", a, "${l.size} músicas", key = a) }.sortedBy { it.title.lowercase() }
            else -> ts.indices.filter { ts[it].artist == open }.map(::tr)
        }
    }
    fun musicA() {
        val rows = musicRows(); val r = rows.getOrNull(mui) ?: return
        when (r.kind) {
            "track" -> if (r.track == ZallMusic.cur) ZallMusic.toggle() else ZallMusic.playQueue(rows.filter { it.kind == "track" }.map { it.track }, r.track)
            "new" -> act.askText("Nova playlist", "nome da playlist", "") { n -> if (ZallMusic.createPlaylist(n)) say("Playlist \"${n.trim()}\" criada · na aba Todas, X adiciona músicas") else if (n.isNotBlank()) say("Já existe uma playlist com esse nome"); redraw() }
            else -> { musicOpen = r.key; mui = 0 }
        }
        redraw()
    }
    /** X: na música, põe numa playlist (ou tira, dentro da playlist); na playlist, apaga */
    fun musicX() {
        val r = musicRows().getOrNull(mui) ?: return
        val ts = ZallMusic.tracks ?: return
        when {
            r.kind == "track" && musicTab == 1 && musicOpen != null -> { ZallMusic.removeFrom(musicOpen!!, ts[r.track].path); say("Tirada da playlist"); mui = mui.coerceAtMost(maxOf(0, musicRows().size - 1)) }
            r.kind == "track" -> {
                val path = ts[r.track].path
                fun nova() = act.askText("Nova playlist", "nome da playlist", "") { n ->
                    if (n.isNotBlank()) { ZallMusic.addTo(n, path); say("Adicionada em \"${n.trim()}\" ✓") }; redraw() }
                val names = ZallMusic.playlists().map { it.name }
                if (names.isEmpty()) nova()
                else act.pickFrom("Adicionar \"${r.title}\" em…", names + "＋ Nova playlist…") { i ->
                    if (i >= names.size) nova() else { ZallMusic.addTo(names[i], path); say("Adicionada em \"${names[i]}\" ✓"); redraw() } }
            }
            r.kind == "pl" -> act.askText("Apagar a playlist \"${r.title}\"?", "escreva APAGAR para confirmar (as músicas não são apagadas)", "") { t ->
                if (t.trim().equals("apagar", true)) { ZallMusic.deletePlaylist(r.key); mui = 0; say("Playlist apagada") }; redraw() }
        }
        redraw()
    }

    fun tapTrack(i: Int) { if (mode != Mode.MUSIC) return; if (i == mui) confirm() else mui = i; redraw() }
    fun chatRoomGo(d: Int) { val n = Chat.rooms.size; pickChatRoom((chatRoom + d + n) % n) }
    fun pickChatRoom(i: Int) { chatRoom = i; chatOff = 0; Chat.open(i); redraw() }
    fun chatWrite() {
        val room = chatRoom
        act.askText("Mensagem para a sala ${Chat.rooms[room].name}", "escreva aqui (até ${Chat.MAX} letras)", "") { t ->
            if (t.isNotBlank()) Chat.send(room, store.profileName.ifBlank { "Jogador" }, t) { err -> act.runOnUiThread { if (err != null) say(err); chatOff = 0; redraw() } }
        }
    }

    fun openStore() { mode = Mode.STORE; pi = 0; storeInfo = false; if (act.online()) Ports.refreshAndroid(act) { act.runOnUiThread { redraw() } }; Thread { Ports.makeFolders(); Ports.scanFiles(act); act.runOnUiThread { redraw() } }.start(); storeLoad(); redraw() }
    /** tela de detalhes de um jogo Android (fotos grandes, ficha técnica, instalar / jogar / desinstalar) */
    var storeInfo = false; var shotSel = 0; var descScroll = 0
    fun openInfo(p: Ports.Item) { storeInfo = true; shotSel = 0; descScroll = 0; Ports.resolvePack(p) { act.runOnUiThread { redraw() } }; redraw() }
    fun storeX() {
        val p = storeItem() ?: return
        if (p.droid == null) { openAchievements(); return }
        val pkg = p.pkgs.firstOrNull { Ports.droidInstalled.contains(it) } ?: Ports.pkgOf(act, p)
        if (pkg == null) { if (!storeInfo) openInfo(p) else say("${p.name} não está instalado"); return }
        askUninstall(p, pkg)
    }
    /** desinstala pelo Android, depois de avisar o que acontece com os saves */
    fun askUninstall(p: Ports.Item, pkg: String) {
        act.confirm("Desinstalar ${p.name}?",
            "O Android remove o jogo e os dados guardados dentro dele (saves e configurações), a não ser que o próprio jogo tenha backup na nuvem ou numa pasta sua. Seus outros jogos, emuladores e o ZallOS não são afetados.",
            "Desinstalar") { uninstall(pkg, p.name) }
    }

    fun storeTabGo(d: Int) { if (storeInfo) return; val t = Ports.Tab.values(); storeTab = t[(storeTab.ordinal + d + t.size) % t.size]; storeFilter = 0; pi = 0; storeLoad() }
    fun storeFilterGo(d: Int) { if (storeInfo) return; val n = Ports.filters(storeTab).size; if (n < 2) return; storeFilter = (storeFilter + d + n) % n; pi = 0; storeLoad() }
    fun pickStoreTab(t: Ports.Tab) { storeInfo = false; storeTab = t; storeFilter = 0; pi = 0; storeLoad(); redraw() }
    fun pickStoreFilter(f: Int) { storeFilter = f; pi = 0; storeLoad(); redraw() }
    /** homebrew: carrega mais quando chega perto do fim da lista */
    fun storeLoad() {
        if (storeTab != Ports.Tab.HOMEBREW) return
        val n = storeItems().size
        if ((n == 0 || pi >= n - 10) && Ports.hbMore(storeFilter) && act.online()) Ports.loadHomebrew(storeFilter) { act.runOnUiThread { redraw() } }
    }
    fun tapPort(i: Int) { if (mode != Mode.STORE) return; if (i == pi) confirm() else pi = i; storeLoad(); redraw() }

    /** instalado: abre; senão baixa do lugar oficial (APK, ou a ROM homebrew para a pasta do sistema) */
    private fun storeAction(p: Ports.Item) {
        val src = p.src
        if (src is Ports.Src.Rom) {
            val f = Ports.romFile(act, src) ?: run { say("Não achei a pasta Roms: escolha em Opções"); return }
            if (f.exists()) { val sys = Catalog.sys(src.sys); startLaunch(Game(p.name, f.path, src.sys), sys?.let { Launcher.emuFor(store, it) }); return }
            if (installing != null) return
            if (!act.online()) { say("Sem internet. Conecte o Wi-Fi em Opções › Wi-Fi"); return }
            installing = "Baixando ${p.name}…"; redraw()
            Thread {
                val err = runCatching { Installer.fetch(src.url, f) { pct -> act.runOnUiThread { installing = "Baixando ${p.name}… $pct%"; redraw() } } }.exceptionOrNull()
                act.runOnUiThread {
                    installing = null
                    if (err == null) { Sfx.play(Sfx.S.DONE); act.rescan(); say("${p.name} baixado ✓ · está em ${Catalog.sys(src.sys)?.short ?: src.sys} no Hub (A joga)") }
                    else { Sfx.play(Sfx.S.ERROR); say("Falha ao baixar ${p.name}: ${err.message}") }
                    redraw()
                }
            }.start()
            return
        }
        Ports.pkgOf(act, p)?.let { pkg -> startLaunch(Game(p.name, "", "and", pkg), null); return }
        if (installing != null) return
        if (p.droid != null) { installDroid(p); return }
        if (!act.online()) { say("Sem internet. Conecte o Wi-Fi em Opções › Wi-Fi"); return }
        if (!Installer.canInstall(act)) { say("Permita que o ZallOS instale apps e aperte A de novo"); Installer.askPermission(act); return }
        installing = "Procurando ${p.name}…"; redraw()
        Thread {
            val err = runCatching {
                if (p.id == "stardew") stardewMods { msg -> act.runOnUiThread { installing = msg; redraw() } }
                Installer.installUrl(act, Ports.downloadUrl(p), p.name, "port-" + p.id, onPkg = { store.setPortPkg(p.id, it) }) { msg -> act.runOnUiThread { installing = msg; redraw() } }
            }.getOrElse { "Falha ao baixar o ${p.name}: ${it.message}" }
            act.runOnUiThread { installing = null; err?.let(::say); redraw() }
        }.start()
    }

    /** jogo Android da Loja: baixa da origem oficial, confere hash/assinatura/pacote e manda o Android instalar (ele pede confirmação) */
    private fun installDroid(p: Ports.Item) {
        if (!act.online()) { say("Sem internet. Conecte o Wi-Fi em Opções › Wi-Fi"); return }
        if (!Installer.canInstall(act)) { say("Permita que o ZallOS instale apps e aperte A de novo"); Installer.askPermission(act); return }
        installing = "Procurando ${p.name}…"; redraw()
        Thread {
            val err = runCatching {
                val pk = Ports.pack(p) ?: Ports.packOf(p)
                Installer.installUrl(act, pk.url, p.name, "loja-" + p.id, onPkg = { store.setPortPkg(p.id, it) }, check = { apk -> Ports.verify(act, p, pk, apk) }) { msg -> act.runOnUiThread { installing = msg; redraw() } }
            }.getOrElse { "Falha ao baixar ${p.name}: ${it.message}" }
            act.runOnUiThread { installing = null; err?.let { Sfx.play(Sfx.S.ERROR); say(it) }; redraw() }
        }.start()
    }

    /** Stardew: deixa na pasta Mods o painel de 2 telas (Thor Dual Screen) e o ZallOS Scale (interface do tamanho da tela) */
    private fun stardewMods(progress: (String) -> Unit) {
        val mods = java.io.File(android.os.Environment.getExternalStorageDirectory(), "StardewValley/desktop/Mods").apply { mkdirs() }
        val scale = java.io.File(mods, "ZallScale").apply { mkdirs() }
        for (n in listOf("ZallScale.dll", "manifest.json")) act.assets.open("mods/ZallScale/$n").use { i -> java.io.File(scale, n).outputStream().use { i.copyTo(it) } }
        progress("Baixando o mod de 2 telas…")
        val url = Ports.assetUrl("hung-eggie-do-covergo/stardew-thor-dual-screen", "\\.zip$") ?: return
        val zip = java.io.File(act.externalCacheDir ?: act.cacheDir, "thor.zip")
        Installer.fetch(url, zip) { pct -> progress("Baixando o mod de 2 telas… $pct%") }
        java.util.zip.ZipInputStream(zip.inputStream()).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val out = java.io.File(mods, e.name)
                if (out.canonicalPath.startsWith(mods.canonicalPath)) { if (e.isDirectory) out.mkdirs() else { out.parentFile?.mkdirs(); out.outputStream().use { z.copyTo(it) } } }
                e = z.nextEntry
            }
        }
        zip.delete()
    }

    fun installEmus(list: List<Emu>) {
        if (installing != null || list.isEmpty()) return
        if (!act.online()) { say("Sem internet. Conecte o Wi-Fi em Opções › Wi-Fi"); return }
        if (!Installer.canInstall(act)) { say("Permita que o ZallOS instale apps e aperte A de novo"); Installer.askPermission(act); return }
        Thread {
            for (e in list) {
                val err = Installer.install(act, e, store) { msg -> act.runOnUiThread { installing = msg; redraw() } }
                act.runOnUiThread { installing = null; err?.let(::say); redraw() }
                if (err != null) break
            }
        }.start()
    }

    fun installed(msg: String) {
        Sfx.play(if ("✓" in msg) Sfx.S.DONE else Sfx.S.ERROR)
        if ("✓" in msg) act.rescan()   // jogo da loja instalado: aparece em Jogos Android
        say(if (msg.startsWith("RetroArch")) "RetroArch instalado ✓ · abra ele uma vez e baixe os cores em Atualizador online" else msg)
        redraw()
    }

    // ---------- atualização do ZallOS ----------
    var emuUpd: String? = null

    /** procura versão nova dos emuladores instalados e atualiza um por um (o Android pode pedir confirmação) */
    fun checkEmus(manual: Boolean) {
        if (!act.online()) { if (manual) say("Sem internet. Conecte o Wi-Fi em Opções › Wi-Fi"); return }
        if (installing != null) return
        if (manual) { emuUpd = "procurando…"; redraw() }
        Thread {
            val ups = Installer.updates(act, store)
            store.lastEmuCheck = System.currentTimeMillis()
            act.runOnUiThread {
                emuUpd = if (ups.isEmpty()) "✓ tudo em dia" else "${ups.size} atualizando…"
                if (ups.isEmpty()) { if (manual) say("Os emuladores já estão na versão mais nova") }
                else if (manual || store.emuAuto) updateEmus(ups)
                redraw()
            }
        }.start()
    }

    private fun updateEmus(ups: List<Installer.Upd>) {
        val u = ups.firstOrNull() ?: run { installing = null; emuUpd = "✓ tudo em dia"; redraw(); return }
        installing = "Atualizando ${u.emu.name} ${u.from} → ${u.to}"; redraw()
        Thread {
            val err = Installer.install(act, u.emu, store) { p -> act.runOnUiThread { installing = p.replace("Baixando", "Atualizando"); redraw() } }
            act.runOnUiThread {
                if (err != null) say(err) else say("${u.emu.name} atualizado para ${u.to}")
                updateEmus(ups.drop(1))
            }
        }.start()
    }

    /** grava no ppsspp.ini as opções que rendem melhor na tela 640×480 do RG DS */
    private fun tunePpsspp() {
        val r = runCatching { Ppsspp.tune() }.getOrElse { "Não consegui mexer na configuração: ${it.message}" }
        say(r); redraw()
    }

    fun checkUpdate(manual: Boolean) {
        if (manual && !act.online()) { say("Sem internet. Conecte o Wi-Fi em Opções › Wi-Fi"); return }
        if (manual) { busy = "Procurando atualização…"; redraw() }
        Thread {
            val r = Updater.check()
            store.lastUpdateCheck = System.currentTimeMillis()
            act.runOnUiThread {
                busy = null; update = r
                if (r != null) say("ZallOS ${r.version} disponível · Opções › Atualização") else if (manual) say("Você já tem a versão mais nova (${BuildConfig.VERSION_NAME})")
                redraw()
            }
        }.start()
    }

    private fun installUpdate(r: Updater.Release) {
        if (installing != null) return
        if (!Installer.canInstall(act)) { say("Permita que o ZallOS instale apps e aperte A de novo"); Installer.askPermission(act); return }
        Thread {
            val err = Updater.install(act, r) { msg -> act.runOnUiThread { installing = msg; redraw() } }
            act.runOnUiThread { installing = null; err?.let(::say); redraw() }
        }.start()
    }

    // ---------- toque ----------
    fun tapTile(i: Int) { if (mode != Mode.HOME) return; if (i == si) confirm() else si = i; redraw() }
    fun tapGame(i: Int) { if (mode != Mode.LIST) return; if (i == gi) confirm() else gi = i; redraw() }
    fun tapCfg(i: Int) { if (i == ci) confirm() else ci = i; redraw() }
    fun tapOption(i: Int) { if (i == oi) confirm() else oi = i; redraw() }
    fun tapMedia(i: Int) { if (i == mi) confirm() else mi = i; redraw() }
    fun tapEmu(i: Int) { if (i == ei) confirm() else ei = i; redraw() }
    fun tapTab(i: Int) { mediaTab = i; mi = 0; found = null; redraw() }
}
