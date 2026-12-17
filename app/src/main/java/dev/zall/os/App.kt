package dev.zall.os

import android.view.KeyEvent
import android.view.View

/** Estado e navegação do ZallOS. As duas telas (TopView e BottomView) só desenham o que está aqui. */
class App(val act: MainActivity) {
    val store = Store(act)

    enum class Mode { BOOT, SETUP, HOME, LIST, OPTIONS, MEDIA, EMUS, LAUNCH, PLAY, ACH, CFG, LIB, LIBGAME }
    data class Tile(val id: String, val name: String, val short: String, val color: Int)
    data class Opt(val label: String, val value: String = "", val cycle: Boolean = false, val run: (Int) -> Unit)

    var games: Map<String, List<Game>> = emptyMap()
    var scanning = true
    var mode = if (store.bootSplash || !store.setupDone) Mode.BOOT else Mode.HOME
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
        listOf(Tile("rec", "Recentes", "⟲", 0xFF20A4B8.toInt()), Tile("fav", "Favoritos", "★", 0xFFFFB800.toInt()),
            Tile("lib", "Biblioteca", "🏆", 0xFFF2843A.toInt()), Tile("free", "Jogos grátis", "🎁", 0xFFFA5C5C.toInt()), Tile("opt", "Opções", "⚙", 0xFF6B7585.toInt()))
    fun tile() = tiles().getOrNull(si)
    fun list(id: String): List<Game> { listMemo[id]?.let { if (memoOk(it.first)) return it.second }
        return listRaw(id).also { memoGames = games; listMemo[id] = System.currentTimeMillis() to it } }
    private fun listRaw(id: String): List<Game> = when (id) {
        "rec" -> store.recent().mapNotNull { k -> all().firstOrNull { it.key == k } }
        "fav" -> all().filter { store.isFav(it.key) }
        else -> games[id] ?: emptyList()
    }
    fun game(): Game? = tile()?.let { list(it.id).getOrNull(gi) }
    fun mediaKind() = Scraper.Kind.values()[mediaTab]
    fun mediaList(): List<Scraper.Media> = found ?: game()?.let { Scraper.candidates(it, mediaKind()) } ?: emptyList()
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
    fun dualScreen(g: Game) = g.sys == "nds" || g.sys == "3ds"

    /** linhas da tela "Instalar emuladores" */
    data class EmuRow(val emu: Emu, val pkg: String?, val systems: String)
    fun emuRows(): List<EmuRow> = Installer.installable().map { e ->
        EmuRow(e, Launcher.resolvePackage(act, e, store),
            Catalog.systems.filter { s -> s.emus.any { id -> Catalog.emus[id]?.install?.github == e.install?.github } }.joinToString(" · ") { it.short })
    }

    // ---------- configuração inicial ----------
    data class Step(val title: String, val text: String, val color: Int, val art: String)
    val steps = listOf(
        Step("Olá!", "Vamos deixar o ZallOS pronto em poucos passos. Tudo pode ser mudado depois em Opções.", 0xFF2F8CFF.toInt(), "nds"),
        Step("Wi-Fi", "Conecte à internet para baixar emuladores, capas e conquistas.", 0xFF21B573.toInt(), "opt"),
        Step("Emuladores", "O ZallOS baixa os emuladores oficiais. O Android pede para confirmar cada um.", 0xFF7B5CFF.toInt(), "gba"),
        Step("RetroAchievements", "Mostra suas conquistas na tela de cima e durante o jogo.", 0xFFFFB800.toInt(), "fav"),
        Step("Capas", "As capas, fundos e logos vêm do libretro, sem login. O ScreenScraper é opcional.", 0xFFFF5C8A.toInt(), "snes"),
        Step("Pronto", "", 0xFF21B573.toInt(), "n64"),
    )
    fun stepInfo() = steps[step].let { if (step == steps.lastIndex) it.copy(title = welcome(), text = "Seus jogos estão aqui embaixo. Bom jogo!") else it }
    fun welcome() = if (store.profileName.isEmpty()) "Bem-vindo!" else "Bem-vindo, ${store.profileName}!"

    fun setupItems(): List<Opt> {
        val next = Opt(if (step == steps.lastIndex) "Começar" else "Continuar", "›") { nextStep() }
        val items = when (step) {
            0 -> listOf(Opt("Nome do perfil", store.profileName.ifEmpty { "toque para escrever" }) { act.askName() })
            1 -> listOf(Opt("Wi-Fi", if (act.online()) "✓ conectado" else "abrir ›") { act.openWifi() })
            2 -> {
                val m = Installer.missing(act, this)
                listOf(Opt("Baixar emuladores", when { installing != null -> "baixando…"; m.isEmpty() && games.isNotEmpty() -> "✓ prontos"; else -> "${Installer.installable().size} disponíveis ›" }) {
                    val todo = Installer.installable().filter { Launcher.resolvePackage(act, it, store) == null && it.id != "azahar" }
                    if (todo.isEmpty()) say("Todos já instalados") else installEmus(todo)
                }, Opt("Escolher um por um", "›") { mode = Mode.EMUS; ei = 0 })
            }
            3 -> listOf(Opt("Conta RetroAchievements", if (Cheevos.connected(store)) "✓ ${store.raUser}" else "entrar ›") { act.askRetroAchievements() })
            4 -> listOf(
                Opt("Baixar capas agora", covers ?: "›") { scrapeAll(force = true) },
                Opt("SteamGridDB (opcional, mais capas)", if (store.sgdbKey.isEmpty()) "›" else "✓ conectada") { act.askSgdb() },
                Opt("Conta ScreenScraper (opcional)", if (store.ssUser.isEmpty()) "›" else "✓ ${store.ssUser}") { act.askScreenScraper() },
            )
            else -> listOf(Opt("Usar como tela inicial", if (act.isDefaultHome()) "✓" else "›") { act.openHomeSettings() })
        }
        return items + next
    }

    private fun nextStep() {
        if (step < steps.lastIndex) { step++; oi = 0; return }
        store.setupDone = true; mode = Mode.HOME; Sfx.play(Sfx.S.DONE); say(welcome())
    }

    /** abas das Opções (L/R ou toque troca de aba) */
    val optTabs = listOf("Conta", "Conexão", "Capas", "Emuladores", "Visual", "Sistema")
    var optTab = 0

    fun options(): List<Opt> = when (optTabs[optTab]) {
        "Conta" -> listOf(
            Opt("Nome do perfil", store.profileName.ifEmpty { "›" }) { act.askName() },
            Opt("Conta RetroAchievements", if (Cheevos.connected(store)) "✓ ${store.raUser}" else "não conectada ›") { act.askRetroAchievements() },
            Opt("Conquistas dentro do jogo (RetroArch)", if (store.raToken.isNotEmpty()) "✓ ligadas" else "entrar ›") { act.askRaGameLogin() },
            Opt("Conta ScreenScraper", if (store.ssUser.isEmpty()) "opcional ›" else "✓ ${store.ssUser}") { act.askScreenScraper() },
            Opt("Chave SteamGridDB", if (store.sgdbKey.isEmpty()) "opcional ›" else "✓ conectada") { act.askSgdb() },
        )
        "Conexão" -> listOf(
            Opt("Wi-Fi", if (act.online()) "✓ conectado ›" else "desconectado ›") { act.openWifi() },
            Opt("Atualização do ZallOS", update?.let { "v${it.version} disponível ›" } ?: "v${BuildConfig.VERSION_NAME} · procurar ›") { update?.let { installUpdate(it) } ?: checkUpdate(manual = true) },
        )
        "Capas" -> listOf(
            Opt("Fonte das imagens", listOfNotNull(if (Scraper.screenScraper(store)) "ScreenScraper" else "libretro", if (store.sgdbKey.isNotEmpty()) "SteamGridDB" else null).joinToString(" + ")) { },
            Opt("Baixar capas agora", covers ?: "›") { scrapeAll(force = true) },
            Opt("Baixar capas sozinho", if (store.autoScrape) "‹ Sim ›" else "‹ Não ›", true) { store.autoScrape = !store.autoScrape },
        )
        "Emuladores" -> {
            val missing = Installer.missing(act, this).size
            val o = mutableListOf(Opt("Instalar emuladores", if (missing > 0) "faltam $missing ›" else "✓ prontos ›") { mode = Mode.EMUS; ei = 0 })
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
                store.lang = if (store.lang == "en") "pt" else "en"; Tr.en = store.lang == "en"; redraw() },
            Opt("Fundo", if (store.bgStyle == "liso") "‹ Liso (minimalista) ›" else "‹ Quadriculado ›", true) {
                store.bgStyle = if (store.bgStyle == "liso") "grid" else "liso"; Pal.liso = store.bgStyle == "liso" },
            Opt("Estilo da lista de jogos", if (store.listStyle == "carousel") "‹ Carrossel de capas ›" else "‹ Lista ›", true) { store.listStyle = if (store.listStyle == "carousel") "list" else "carousel" },
            Opt("Nome no carrossel de capas", if (store.listLogo) "‹ Logo do jogo ›" else "‹ Texto ›", true) { store.listLogo = !store.listLogo },
            Opt("Estilo do Início", if (store.homeStyle == "carousel") "‹ Carrossel ›" else "‹ Blocos ›", true) { store.homeStyle = if (store.homeStyle == "carousel") "grid" else "carousel" },
            Opt("Sons", if (store.sounds) "‹ Sim ›" else "‹ Não ›", true) { store.sounds = !store.sounds; Sfx.enabled = store.sounds; Sfx.play(Sfx.S.OK) },
            Opt("Abertura ao ligar", if (store.bootSplash) "‹ Sim ›" else "‹ Não ›", true) { store.bootSplash = !store.bootSplash },
            Opt("Inverter as telas", "›") { act.swapScreens() },
            Opt("Visual de cada sistema", "X no sistema ›") { mode = Mode.HOME; say("No Início, escolha o sistema e aperte X") },
        )
        else -> listOf(
            Opt("Ver apps abertos", "›") { recents() },
            Opt("Ir para a tela do Android", "›") { act.androidHome() },
            Opt("Desligar o console", "›") { power(false) },
            Opt("Reiniciar o console", "›") { power(true) },
            Opt("Usar como tela inicial", if (act.isDefaultHome()) "✓ ZallOS ›" else "›") { act.openHomeSettings() },
            Opt("Botões no ZallOS", if (store.swapAB) "‹ A embaixo ›" else "‹ A à direita ›", true) { store.swapAB = !store.swapAB },
            Opt("Procurar jogos de novo", if (scanning) "procurando…" else "›") { act.rescan() },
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
        if (vi < acts.size) { freeAction(vi, g, s); return }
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

    /** jogo grátis: abre a página do autor (busca no itch.io), a página do RetroAchievements, ou importa o que já baixou */
    private fun freeAction(i: Int, g: Library.RaGame, s: Sys) {
        when (i) {
            0 -> {
                if (!act.online()) { say("Sem internet. Conecte o Wi-Fi em Opções › Wi-Fi"); return }
                libLoading = "Procurando ${g.title}…"; redraw()
                Thread {
                    val r = runCatching { Itch.install(s, g, store.roots(act)) { p -> act.runOnUiThread { libLoading = p; busy = p; redraw() } } }
                    act.runOnUiThread {
                        libLoading = null; busy = null
                        val res = r.getOrNull()
                        when {
                            res == null -> { Sfx.play(Sfx.S.ERROR); say(if (r.isFailure) "Falha ao baixar: ${r.exceptionOrNull()?.message}" else "Não achei para baixar direto · use \"Abrir a página do jogo\" e depois \"Já baixei\"") }
                            res.accepted -> { Sfx.play(Sfx.S.DONE); say("Pronto ✓ ${res.file.name} está em ${s.short}, com conquistas") }
                            else -> { Sfx.play(Sfx.S.DONE); say("Baixado ✓ ${res.file.name}, mas não é a versão aceita: as conquistas podem não funcionar") }
                        }
                        if (res != null) { act.rescan(); ownedBySys.remove(s.id); loadLib() }
                        redraw()
                    }
                }.start()
            }
            // página do jogo: o GameBrew (wiki de homebrew) quando tiver, senão a busca do itch.io
            1 -> Thread { val t = g.title.substringBefore(" (")
                val url = Itch.gamebrewPage(t) ?: "https://itch.io/search?q=" + java.net.URLEncoder.encode(t, "UTF-8")
                act.runOnUiThread { act.openUrl(url); if (url.contains("gamebrew")) say("Baixe no navegador; depois use \"Já baixei\"") } }.start()
            2 -> act.openUrl("https://retroachievements.org/game/${g.id}")
            else -> {
                libLoading = "Procurando ${g.title} na pasta Download…"; redraw()
                Thread {
                    val f = runCatching { Library.importDownloaded(s, g, store.roots(act)) }.getOrNull()
                    act.runOnUiThread {
                        libLoading = null
                        if (f != null) { Sfx.play(Sfx.S.DONE); say("Pronto ✓ ${f.name} está na sua lista"); act.rescan(); ownedBySys.remove(s.id); loadLib() }
                        else say("Não achei este jogo em Download (precisa ser a versão aceita, veja a lista)")
                        redraw()
                    }
                }.start()
            }
        }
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
            "UP", "DOWN", "LEFT", "RIGHT", "L", "R" -> Sfx.play(Sfx.S.MOVE)
            "A", "Y", "START" -> if (!(mode == Mode.LIST && r == "A")) Sfx.play(Sfx.S.OK)
            "B" -> if (mode != Mode.HOME) Sfx.play(Sfx.S.BACK)
        }
        when (r) {
            "UP" -> move(0, -1); "DOWN" -> move(0, 1); "LEFT" -> move(-1, 0); "RIGHT" -> move(1, 0)
            "A" -> confirm(); "B" -> back(); "START" -> start()
            "Y" -> if (mode == Mode.LIB) pickLibFilter((libFilter + 1) % filters().size) else fav()
            "X" -> when (mode) { Mode.MEDIA -> askSearch(); Mode.LIB -> act.askText("Procurar na biblioteca", "nome do jogo (ex.: zelda)", libQuery) { libQuery = it; li = 0; redraw() }; Mode.HOME -> openCfg(); else -> openAchievements() }
            "L" -> if (mode == Mode.LIB) pickLibSys(libSys - 1) else if (mode == Mode.OPTIONS) { optTab = (optTab + optTabs.size - 1) % optTabs.size; oi = 0 } else if (mode == Mode.MEDIA) { mediaTab = (mediaTab + 2) % 3; mi = 0; found = null } else if (mode == Mode.LIST) move(-1, 0)
            "R" -> if (mode == Mode.LIB) pickLibSys(libSys + 1) else if (mode == Mode.OPTIONS) { optTab = (optTab + 1) % optTabs.size; oi = 0 } else if (mode == Mode.MEDIA) { mediaTab = (mediaTab + 1) % 3; mi = 0; found = null } else if (mode == Mode.LIST) move(1, 0)
        }
        redraw(); return true
    }

    fun endBoot() {
        if (mode != Mode.BOOT) return
        // espera achar os jogos do cartão (no máximo 30 s)
        if (scanning && System.currentTimeMillis() - bootAt < 45_000) return
        if (!store.setupDone) { mode = Mode.SETUP; step = 0; oi = 0 } else mode = Mode.HOME
        redraw()
    }

    /** última vez que a seleção andou: a tela de cima segura as animações enquanto você passa pelos itens */
    @Volatile var lastMoveAt = 0L
    fun moving() = System.currentTimeMillis() - lastMoveAt < 450

    fun move(dx: Int, dy: Int) {
        lastMoveAt = System.currentTimeMillis()
        when (mode) {
            Mode.HOME -> { val n = tiles().size; val i = si + dx + dy * (if (store.homeStyle == "carousel") 1 else 6); if (i in 0 until n) si = i }
            Mode.LIST -> { val n = tile()?.let { list(it.id).size } ?: 0; if (n > 0) gi = (gi + dy + dx * 5).coerceIn(0, n - 1) }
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
            Mode.MEDIA -> { if (dx != 0) { mediaTab = (mediaTab + dx + 3) % 3; mi = 0; found = null } else mi = (mi + dy).coerceIn(0, maxOf(0, mediaList().size - 1)) }
            else -> {}
        }
    }

    fun confirm() {
        when (mode) {
            Mode.HOME -> { val t = tile() ?: return; if (t.id == "opt") { mode = Mode.OPTIONS; oi = 0 } else if (t.id == "lib") openLibrary(free = false) else if (t.id == "free") openLibrary(free = true) else { mode = Mode.LIST; gi = 0 } }
            Mode.LIB -> libGame()?.let { mode = Mode.LIBGAME; vi = 0; loadVersions(it) }
            Mode.LIBGAME -> versionAction()
            Mode.LIST -> {
                val g = game() ?: return
                val e = if (g.pkg == null) Catalog.sys(g.sys)?.let { Launcher.emuFor(store, it) } else null
                if (e != null && e.install != null && Launcher.resolvePackage(act, e, store) == null) {
                    // emulador ainda não instalado: leva direto para a tela de instalar
                    mode = Mode.EMUS; ei = emuRows().indexOfFirst { it.emu.install?.github == e.install.github }.coerceAtLeast(0)
                    say("Instale o ${e.name} para jogar (A)"); return
                }
                startLaunch(g, e)
            }
            Mode.EMUS -> emuRows().getOrNull(ei)?.let { installEmus(listOf(it.emu)) }
            Mode.SETUP -> setupItems().getOrNull(oi)?.run?.invoke(1)
            Mode.OPTIONS -> options().getOrNull(oi)?.run?.invoke(1)
            Mode.CFG -> cfgItems().getOrNull(ci)?.run?.invoke(1)
            Mode.MEDIA -> chooseMedia()
            else -> {}
        }
    }

    fun back() {
        if (mode == Mode.SETUP) { if (step > 0) { step--; oi = 0 }; return }
        if (mode == Mode.MEDIA && found != null) { found = null; mi = 0; return }
        if (mode == Mode.LIB && libQuery.isNotEmpty()) { libQuery = ""; li = 0; return }
        mode = when (mode) { Mode.LIBGAME -> Mode.LIB; Mode.LIB -> Mode.HOME; Mode.CFG -> cfgFrom; Mode.ACH -> Mode.LIST; Mode.EMUS -> if (store.setupDone) Mode.OPTIONS else Mode.SETUP; Mode.MEDIA -> Mode.LIST; Mode.LIST, Mode.OPTIONS -> Mode.HOME; else -> mode }
    }

    /** X na lista de jogos (ou tocar em "Conquistas"): todas as conquistas do jogo na tela de baixo */
    fun openAchievements() {
        if (mode != Mode.LIST) return
        val g = game() ?: return
        when {
            !Cheevos.connected(store) -> say("Conecte o RetroAchievements em Opções")
            !Cheevos.supports(g) -> say("Este sistema não tem conquistas pelo ZallOS")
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
        say("Ligue Opções › Emuladores › Permitir fechar emuladores, ou use \"Ir para a tela do Android\"")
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

    fun closeOpen() { openPkg?.let { closingUntil = System.currentTimeMillis() + 5000; act.closeApp(it) }; openPkg = null }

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
        // PPSSPP: sempre com a configuração do RG DS (desempenho, botões Nintendo, tela cheia)
        if (playEmu?.id == "ppsspp") runCatching { Ppsspp.tune() }
        val top = if (!dualScreen(g)) act.topDisplayForGame() else null
        val err = Launcher.launch(act, g, store, top)
        if (err != null) { act.restoreTop(); mode = Mode.LIST; Sfx.play(Sfx.S.ERROR); say(err); return }
        openPkg = if (g.pkg == null) playEmu?.let { Launcher.resolvePackage(act, it, store) } else null
        // SeedlessDS 1.0.3+: só abre jogos de pastas adicionadas na biblioteca dele
        if (playEmu?.id == "seedlessds" && !store.flag("seedless_tip")) { store.setFlag("seedless_tip")
            say("Se o SeedlessDS disser \"Can't open game\": na Biblioteca dele, adicione a pasta onde estão seus jogos de DS (uma vez só)") }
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
            act.runOnUiThread { act.closeApp(pkg) }; Thread.sleep(3000)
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
        if (raPkg != null && store.closeEmu) act.window.decorView.postDelayed({ raKill(raPkg, always = true) }, 600)
        else if (quit && store.closeEmu) act.window.decorView.postDelayed({ closeOpen() }, 1500)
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
