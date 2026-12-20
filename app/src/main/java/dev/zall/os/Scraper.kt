package dev.zall.os

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Capas, fundos e logos dos jogos.
 * - libretro-thumbnails (padrão): grátis e sem login. Acha o jogo pelo nome do arquivo.
 * - ScreenScraper: só funciona com a chave de desenvolvedor do ZallOS (local.properties → ss.devid / ss.devpassword)
 *   mais a conta grátis do usuário. Sem a chave a API deles recusa qualquer pedido.
 * Tudo fica em /sdcard/ZallOS/media/<sistema>/.
 */
object Scraper {
    /** ids de sistema do ScreenScraper */
    private val SYSID = mapOf(
        "md" to 1, "nes" to 3, "snes" to 4, "gb" to 9, "gbc" to 10, "gba" to 12, "n64" to 14,
        "nds" to 15, "3ds" to 17, "ps1" to 57, "psp" to 61, "arc" to 75,
    )
    /** repositórios do libretro-thumbnails */
    private val LIBRETRO = mapOf(
        "nds" to "Nintendo_-_Nintendo_DS", "3ds" to "Nintendo_-_Nintendo_3DS", "gba" to "Nintendo_-_Game_Boy_Advance",
        "gbc" to "Nintendo_-_Game_Boy_Color", "gb" to "Nintendo_-_Game_Boy", "snes" to "Nintendo_-_Super_Nintendo_Entertainment_System",
        "nes" to "Nintendo_-_Nintendo_Entertainment_System", "n64" to "Nintendo_-_Nintendo_64", "md" to "Sega_-_Mega_Drive_-_Genesis",
        "ps1" to "Sony_-_PlayStation", "psp" to "Sony_-_PlayStation_Portable",
    )
    private val REGIONS = listOf("br", "us", "wor", "ss", "eu", "jp")

    enum class Kind(val folder: String, val types: List<String>, val libretro: List<String>, val sgdb: String) {
        COVER("covers", listOf("box-2D", "box-3D", "sstitle"), listOf("Named_Boxarts"), "sgdb-grid"),
        // fundo = arte do jogo: fanart do ScreenScraper; no libretro a capa (fica desfocada), depois tela-título e gameplay
        BACKGROUND("backgrounds", listOf("fanart"), emptyList(), "sgdb-hero"),
        LOGO("logos", listOf("wheel", "wheel-hd", "wheel-carbon"), listOf("Named_Logos"), "sgdb-logo"),
    }

    data class Media(val type: String, val region: String, val url: String, val name: String = "")

    fun dir(sys: String) = File(Catalog.userDir(), "Capas/$sys")
    fun file(g: Game, k: Kind) = File(dir(g.sys), "${k.folder}/${g.fileStem}.png")
    private fun infoFile(g: Game) = File(dir(g.sys), "info/${g.fileStem}.json")

    /** ScreenScraper só entra quando o APK tem a chave de desenvolvedor e o usuário conectou a conta. */
    fun screenScraper(store: Store) = BuildConfig.SS_DEVID.isNotEmpty() && store.ssUser.isNotEmpty()
    fun sourceName(store: Store) = if (screenScraper(store)) "ScreenScraper" else "libretro"
    fun supports(g: Game) = g.pkg == null && (g.sys in LIBRETRO || g.sys in SYSID)

    /** Confere usuário e senha no ScreenScraper. null = ok, senão a mensagem de erro. */
    fun checkAccount(user: String, pass: String): String? {
        if (BuildConfig.SS_DEVID.isEmpty()) return "Este APK não tem a chave de desenvolvedor do ScreenScraper. As capas vêm do libretro."
        return runCatching {
            val q = params(user, pass)
            val body = get("https://api.screenscraper.fr/api2/ssuserInfos.php?" + q.entries.joinToString("&") { "${it.key}=${enc(it.value)}" })
            if (!body.trimStart().startsWith("{")) body.trim().take(120) else null
        }.getOrElse { "Sem resposta do ScreenScraper (${it.message})" }
    }

    /** Baixa as imagens padrão de todos os jogos que ainda não têm capa. Roda numa thread separada. */
    fun scrapeMissing(store: Store, games: List<Game>, force: Boolean = false, progress: (done: Int, total: Int, msg: String) -> Unit) {
        // força: procura de novo jogos sem capa ou sem logo (por exemplo depois de colocar a chave do SteamGridDB)
        val todo = games.filter { supports(it) && (!file(it, Kind.COVER).exists() && (force || !infoFile(it).exists()) || force && !file(it, Kind.LOGO).exists()) }
        todo.forEachIndexed { i, g ->
            progress(i, todo.size, g.title)
            runCatching { scrapeGame(store, g) }
            if (screenScraper(store)) Thread.sleep(1200) // o ScreenScraper limita as requisições por segundo
        }
        progress(todo.size, todo.size, "")
    }

    /** Descobre as imagens disponíveis do jogo, guarda a lista e baixa a primeira de cada tipo. */
    fun scrapeGame(store: Store, g: Game): Boolean {
        val medias = if (screenScraper(store)) runCatching { screenScraperMedias(store, g) }.getOrDefault(JSONArray()) else JSONArray()
        if (medias.length() == 0) runCatching { libretroMedias(g) }.getOrDefault(emptyList()).forEach { medias.put(it) }
        // SteamGridDB (com a chave do usuário): completa o que faltou e traz artes de fundo ("heroes")
        if (store.sgdbKey.isNotEmpty()) runCatching { sgdbMedias(store.sgdbKey, g) }.getOrDefault(emptyList()).forEach { medias.put(it) }
        infoFile(g).apply { parentFile?.mkdirs() }.writeText(medias.toString())
        var any = false
        for (k in Kind.values()) {
            // fundo só é baixado se for arte de verdade (fanart / hero); sem isso o ZallOS usa a capa desfocada
            val m = candidates(g, k).firstOrNull()?.takeIf { k != Kind.BACKGROUND || it.type == "fanart" || it.type == "sgdb-hero" } ?: continue
            runCatching { download(m, file(g, k)); any = true }
        }
        return any
    }

    /** Imagens disponíveis para o jogo, de um tipo (tela de escolher capa/fundo/logo). */
    fun candidates(g: Game, k: Kind): List<Media> {
        val f = infoFile(g); if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        val all = (0 until arr.length()).map { arr.getJSONObject(it) }
            .map { Media(it.optString("type"), it.optString("region"), it.optString("url"), it.optString("name")) }
            .filter { (it.type in k.types || it.type in k.libretro || it.type == k.sgdb) && it.url.isNotEmpty() }
        // fundo: arte de verdade primeiro (fanart, hero); capa e logo: ScreenScraper, libretro, SteamGridDB
        val order = if (k == Kind.BACKGROUND) listOf("fanart", k.sgdb) + k.types + k.libretro else k.types + k.libretro + k.sgdb
        return all.sortedWith(compareBy({ order.indexOf(it.type) }, { REGIONS.indexOf(it.region).let { r -> if (r < 0) 99 else r } }))
    }

    fun choose(m: Media, g: Game, k: Kind) = download(m, file(g, k))

    // ---------- ScreenScraper ----------
    private fun screenScraperMedias(store: Store, g: Game): JSONArray {
        val rom = File(g.path)
        val q = params(store.ssUser, store.ssPass) + mapOf("systemeid" to SYSID[g.sys].toString(), "romtype" to "rom", "romnom" to rom.name, "romtaille" to rom.length().toString())
        val json = JSONObject(get("https://api.screenscraper.fr/api2/jeuInfos.php?" + q.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }))
        val jeu = json.getJSONObject("response").getJSONObject("jeu")
        saveSynopsis(g, jeu)
        return jeu.optJSONArray("medias") ?: JSONArray()
    }

    // ---------- resumo do jogo (sinopse do ScreenScraper, em português quando tiver) ----------
    private fun synopsisFile(g: Game) = File(dir(g.sys), "synopsis/${g.fileStem}.txt")
    private fun saveSynopsis(g: Game, jeu: JSONObject) {
        val arr = jeu.optJSONArray("synopsis") ?: return
        val all = (0 until arr.length()).map { arr.getJSONObject(it) }
        val pick = listOf("pt", "br", "en", "es", "fr").firstNotNullOfOrNull { l -> all.firstOrNull { it.optString("langue") == l } } ?: all.firstOrNull()
        val text = pick?.optString("text")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        val f = synopsisFile(g); f.parentFile?.mkdirs()
        runCatching { f.writeText(text) }   // vazio = já procurou e não tem
    }
    private val synMemo = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val synTried: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private val synWorker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "synopsis").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    /** resumo da Wikipédia (português, senão inglês): procura o artigo do jogo e pega o primeiro parágrafo */
    private fun wikiSummary(g: Game): String? {
        val name = g.title.replace(Regex("\\s*[\\(\\[].*?[\\)\\]]"), "").trim()
        val sysName = Catalog.sys(g.sys)?.name ?: ""
        for ((lang, word) in listOf("pt" to "jogo", "en" to "video game")) {
            val q = "$name $word $sysName".trim()
            val res = JSONObject(get("https://$lang.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=3&srsearch=" + enc(q)))
                .optJSONObject("query")?.optJSONArray("search") ?: continue
            val words = norm(name).split(' ').filter { it.length > 2 }
            for (i in 0 until res.length()) {
                val title = res.getJSONObject(i).optString("title")
                // o artigo tem que ter o nome do jogo (evita pegar a página da empresa ou do console)
                if (words.isNotEmpty() && words.count { it in norm(title) } * 2 < words.size) continue
                val sum = JSONObject(get("https://$lang.wikipedia.org/api/rest_v1/page/summary/" + enc(title.replace(' ', '_')).replace("+", "%20")))
                if (sum.optString("type") == "disambiguation") continue
                val txt = sum.optString("extract").trim()
                if (txt.length > 60) return txt
            }
        }
        return null
    }
    @Volatile var onSynopsis: (() -> Unit)? = null

    /** resumo do jogo; se ainda não tem, busca no ScreenScraper em segundo plano (uma vez) e devolve null */
    fun synopsis(store: Store, g: Game): String? {
        synMemo[g.key]?.let { return it.ifEmpty { null } }
        val f = synopsisFile(g)
        if (f.exists()) { val t = runCatching { f.readText() }.getOrDefault(""); synMemo[g.key] = t; return t.ifEmpty { null } }
        if (g.pkg == null && synTried.add(g.key)) synWorker.execute {
            if (screenScraper(store) && g.sys in SYSID) runCatching { screenScraperMedias(store, g) }
            if (!f.exists() || f.length() == 0L) {
                val w = runCatching { wikiSummary(g) }.getOrNull()
                if (w != null || !f.exists()) runCatching { f.parentFile?.mkdirs(); f.writeText(w ?: "") }
            }
            synMemo.remove(g.key); onSynopsis?.invoke()
        }
        return null
    }

    private fun params(user: String, pass: String) = mapOf(
        "devid" to BuildConfig.SS_DEVID, "devpassword" to BuildConfig.SS_DEVPASSWORD,
        "softname" to "ZallOS", "output" to "json", "ssid" to user, "sspassword" to pass,
    )

    // ---------- busca manual por nome (quando o nome da ROM não bate) ----------
    data class Site(val id: String, val name: String)
    fun sites(store: Store, g: Game): List<Site> = buildList {
        if (g.sys in LIBRETRO) add(Site("libretro", "libretro"))
        if (store.sgdbKey.isNotEmpty()) add(Site("sgdb", "SteamGridDB"))
        if (screenScraper(store) && g.sys in SYSID) add(Site("ss", "ScreenScraper"))
    }

    /** procura [term] no site escolhido e devolve imagens do tipo [k] com o nome do jogo achado */
    fun search(store: Store, g: Game, k: Kind, term: String, site: String): List<Media> {
        val words = norm(term).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return when (site) {
            "libretro" -> {
                val repo = LIBRETRO[g.sys] ?: return emptyList()
                val idx = libretroIndex(g.sys)
                k.libretro.flatMap { folder ->
                    (idx[folder] ?: emptyList()).filter { n -> norm(n).let { nn -> words.all { it in nn } } }
                        .sortedWith(compareBy({ it.length }, { regionRank(it) })).take(40)
                        .map { n -> Media(folder, region(n), "https://raw.githubusercontent.com/libretro-thumbnails/$repo/master/$folder/" + enc(n).replace("+", "%20") + ".png", n) }
                }.take(60)
            }
            "sgdb" -> {
                val key = store.sgdbKey
                val hits = sgdbGet(key, "search/autocomplete/" + enc(term.trim()).replace("+", "%20")).optJSONArray("data") ?: return emptyList()
                val path = when (k) { Kind.COVER -> "grids"; Kind.BACKGROUND -> "heroes"; Kind.LOGO -> "logos" }
                (0 until minOf(6, hits.length())).flatMap { i ->
                    val h = hits.getJSONObject(i); val name = h.optString("name")
                    val arr = runCatching { sgdbGet(key, "$path/game/${h.getInt("id")}" + if (k == Kind.COVER) "?dimensions=512x512,1024x1024" else "").optJSONArray("data") }.getOrNull()
                        ?: return@flatMap emptyList<Media>()
                    (0 until minOf(6, arr.length())).map { j -> arr.getJSONObject(j).let { o -> Media(k.sgdb, o.optString("style"), o.optString("url"), name) } }
                }
            }
            "ss" -> {
                val q = params(store.ssUser, store.ssPass) + mapOf("systemeid" to SYSID[g.sys].toString(), "recherche" to term.trim())
                val jogos = JSONObject(get("https://api.screenscraper.fr/api2/jeuRecherche.php?" + q.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }))
                    .getJSONObject("response").optJSONArray("jeux") ?: return emptyList()
                (0 until minOf(10, jogos.length())).flatMap { i ->
                    val j = jogos.getJSONObject(i)
                    val name = j.optJSONArray("noms")?.let { n -> (0 until n.length()).map { n.getJSONObject(it) }.firstOrNull()?.optString("text") } ?: ""
                    val ms = j.optJSONArray("medias") ?: return@flatMap emptyList<Media>()
                    (0 until ms.length()).map { ms.getJSONObject(it) }.filter { it.optString("type") in k.types }
                        .take(4).map { Media(it.optString("type"), it.optString("region"), it.optString("url"), name) }
                }
            }
            else -> emptyList()
        }
    }

    // ---------- SteamGridDB (chave grátis em steamgriddb.com › Preferences › API) ----------
    fun sgdbCheck(key: String): String? = runCatching {
        val c = open("https://www.steamgriddb.com/api/v2/search/autocomplete/mario"); c.setRequestProperty("Authorization", "Bearer $key")
        try { if (c.responseCode == 200) null else "Chave recusada pelo SteamGridDB (${c.responseCode})" } finally { c.disconnect() }
    }.getOrElse { "Sem resposta do SteamGridDB (${it.message})" }

    private fun sgdbGet(key: String, path: String): JSONObject {
        val c = open("https://www.steamgriddb.com/api/v2/$path"); c.setRequestProperty("Authorization", "Bearer $key")
        try {
            if (c.responseCode != 200) throw IllegalStateException("SteamGridDB respondeu ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    private fun sgdbMedias(key: String, g: Game): List<JSONObject> {
        val term = g.title.substringBefore(" (").substringBefore(" [").trim()
        val hits = sgdbGet(key, "search/autocomplete/" + enc(term).replace("+", "%20")).optJSONArray("data") ?: return emptyList()
        if (hits.length() == 0) return emptyList()
        val id = hits.getJSONObject(0).getInt("id")
        val out = mutableListOf<JSONObject>()
        fun add(type: String, path: String, max: Int) {
            val arr = runCatching { sgdbGet(key, path).optJSONArray("data") }.getOrNull() ?: return
            val list = (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { !it.optBoolean("nsfw") && !it.optBoolean("humor") }
                // a mais votada primeiro; logos pequenas (menos de 400 px) vão para o fim, porque ficam serrilhadas ampliadas
                .sortedWith(compareByDescending<JSONObject> { type != "sgdb-logo" || it.optInt("width") >= 400 }.thenByDescending { it.optInt("upvotes") - it.optInt("downvotes") })
            for (o in list.take(max)) {
                out += JSONObject().put("type", type).put("region", o.optString("style")).put("url", o.optString("url")).put("name", g.title)
            }
        }
        add("sgdb-grid", "grids/game/$id?dimensions=512x512,1024x1024", 8)   // capas quadradas, como no ZallOS
        if (out.isEmpty()) add("sgdb-grid", "grids/game/$id", 8)
        add("sgdb-hero", "heroes/game/$id", 8)
        add("sgdb-logo", "logos/game/$id", 8)
        return out
    }

    /** só a arte de fundo (SteamGridDB), para jogos já baixados antes; true se baixou */
    fun fetchBackground(store: Store, g: Game): Boolean {
        if (store.sgdbKey.isEmpty() || file(g, Kind.BACKGROUND).exists()) return false
        val heroes = sgdbMedias(store.sgdbKey, g).filter { it.optString("type") == "sgdb-hero" }
        val f = infoFile(g)
        val arr = runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
        val known = (0 until arr.length()).map { arr.getJSONObject(it).optString("url") }.toSet()
        heroes.filter { it.optString("url") !in known }.forEach { arr.put(it) }
        f.parentFile?.mkdirs(); f.writeText(arr.toString())
        val best = heroes.firstOrNull() ?: return false
        download(Media("sgdb-hero", best.optString("region"), best.optString("url")), file(g, Kind.BACKGROUND))
        return true
    }

    // ---------- libretro-thumbnails ----------
    /** nomes de imagem por pasta (Named_Boxarts → [nomes]), uma consulta por sistema, guardada por 30 dias */
    private fun libretroIndex(sys: String): Map<String, List<String>> {
        val repo = LIBRETRO[sys] ?: return emptyMap()
        val cache = File(dir(sys), "libretro-index.json")
        if (!cache.exists() || System.currentTimeMillis() - cache.lastModified() > 30L * 86_400_000) {
            val tree = JSONObject(get("https://api.github.com/repos/libretro-thumbnails/$repo/git/trees/master?recursive=1")).getJSONArray("tree")
            val out = JSONObject()
            for (i in 0 until tree.length()) {
                val p = tree.getJSONObject(i).getString("path")
                val folder = p.substringBefore('/', ""); if (folder.isEmpty() || !p.endsWith(".png")) continue
                (out.optJSONArray(folder) ?: JSONArray().also { out.put(folder, it) }).put(p.substringAfter('/').removeSuffix(".png"))
            }
            cache.parentFile?.mkdirs(); cache.writeText(out.toString())
        }
        val o = JSONObject(cache.readText())
        return o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { a -> (0 until a.length()).map(a::getString) } }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("""[\(\[].*?[\)\]]"""), " ").replace("&", " and ")
        .replace(Regex("""^the |, the\b"""), " ").replace(Regex("[^a-z0-9]+"), " ").trim()

    /** acha o jogo no libretro: primeiro o nome exato do arquivo, depois o mesmo título em outras regiões */
    private fun libretroMedias(g: Game): List<JSONObject> {
        val repo = LIBRETRO[g.sys] ?: return emptyList()
        val idx = libretroIndex(g.sys)
        val exact = g.fileStem.replace(Regex("""[&*/:`<>?\\|"]"""), "_")
        val want = norm(g.fileStem)
        val out = mutableListOf<JSONObject>()
        for ((folder, names) in idx) {
            val hits = names.filter { it == exact } + names.filter { it != exact && norm(it) == want }.sortedBy { regionRank(it) }
            for (n in hits.take(8)) out += JSONObject().put("type", folder).put("region", region(n)).put("name", n)
                .put("url", "https://raw.githubusercontent.com/libretro-thumbnails/$repo/master/$folder/" + enc(n).replace("+", "%20") + ".png")
        }
        return out
    }

    private fun region(n: String) = Regex("""\(([^)]*)\)""").find(n)?.groupValues?.get(1) ?: ""
    private fun regionRank(n: String) = listOf("Brazil", "USA", "World", "Europe", "Japan").indexOfFirst { it in n }.let { if (it < 0) 9 else it }

    // ---------- rede ----------
    private fun download(m: Media, out: File) {
        out.parentFile?.mkdirs()
        val url = if ("screenscraper" in m.url) m.url + (if ('?' in m.url) "&" else "?") + "maxwidth=480" else m.url
        val c = open(url)
        try {
            if (c.responseCode != 200) throw IllegalStateException("imagem respondeu ${c.responseCode}")
            val tmp = File(out.path + ".part")
            c.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
            if (out.parentFile?.name != "logos") shrink(tmp)
            tmp.renameTo(out)
        } finally { c.disconnect() }
    }

    /** capa/fundo grande: reduz para no máx. 512 px e guarda em JPEG (bem mais leve; o ZallOS lê pelo conteúdo) */
    private fun shrink(f: File) = runCatching {
        if (f.length() < 120_000) return@runCatching
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, o)
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 512) s *= 2
        val b = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = s }) ?: return@runCatching
        val k = minOf(1f, 512f / maxOf(b.width, b.height))
        val r = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
        val t = File(f.path + ".jpg"); t.outputStream().use { r.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
        if (t.length() in 1 until f.length()) t.renameTo(f) else t.delete()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 30_000; setRequestProperty("User-Agent", "ZallOS/" + BuildConfig.VERSION_NAME)
    }
    private fun get(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode != 200) throw IllegalStateException("servidor respondeu ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
