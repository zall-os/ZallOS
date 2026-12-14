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

    enum class Kind(val folder: String, val types: List<String>, val libretro: List<String>) {
        COVER("covers", listOf("box-2D", "box-3D", "sstitle"), listOf("Named_Boxarts")),
        // fundo = arte do jogo: fanart do ScreenScraper; no libretro a capa (fica desfocada), depois tela-título e gameplay
        BACKGROUND("backgrounds", listOf("fanart", "box-2D", "sstitle", "ss"), listOf("Named_Boxarts", "Named_Titles", "Named_Snaps")),
        LOGO("logos", listOf("wheel", "wheel-hd", "wheel-carbon"), listOf("Named_Logos")),
    }

    data class Media(val type: String, val region: String, val url: String)

    fun dir(sys: String) = File(Catalog.userDir(), "media/$sys")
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
    fun scrapeMissing(store: Store, games: List<Game>, progress: (done: Int, total: Int, msg: String) -> Unit) {
        val todo = games.filter { supports(it) && !file(it, Kind.COVER).exists() && !infoFile(it).exists() }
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
        if (medias.length() == 0) libretroMedias(g).forEach { medias.put(it) }
        infoFile(g).apply { parentFile?.mkdirs() }.writeText(medias.toString())
        var any = false
        for (k in Kind.values()) {
            // fundo só é baixado se for arte de verdade (fanart); sem isso o ZallOS usa a capa desfocada
            val m = candidates(g, k).firstOrNull()?.takeIf { k != Kind.BACKGROUND || it.type == "fanart" } ?: continue
            runCatching { download(m, file(g, k)); any = true }
        }
        return any
    }

    /** Imagens disponíveis para o jogo, de um tipo (tela de escolher capa/fundo/logo). */
    fun candidates(g: Game, k: Kind): List<Media> {
        val f = infoFile(g); if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        val all = (0 until arr.length()).map { arr.getJSONObject(it) }
            .map { Media(it.optString("type"), it.optString("region"), it.optString("url")) }
            .filter { (it.type in k.types || it.type in k.libretro) && it.url.isNotEmpty() }
        val order = k.types + k.libretro
        return all.sortedWith(compareBy({ order.indexOf(it.type) }, { REGIONS.indexOf(it.region).let { r -> if (r < 0) 99 else r } }))
    }

    fun choose(m: Media, g: Game, k: Kind) = download(m, file(g, k))

    // ---------- ScreenScraper ----------
    private fun screenScraperMedias(store: Store, g: Game): JSONArray {
        val rom = File(g.path)
        val q = params(store.ssUser, store.ssPass) + mapOf("systemeid" to SYSID[g.sys].toString(), "romtype" to "rom", "romnom" to rom.name, "romtaille" to rom.length().toString())
        val json = JSONObject(get("https://api.screenscraper.fr/api2/jeuInfos.php?" + q.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }))
        return json.getJSONObject("response").getJSONObject("jeu").optJSONArray("medias") ?: JSONArray()
    }

    private fun params(user: String, pass: String) = mapOf(
        "devid" to BuildConfig.SS_DEVID, "devpassword" to BuildConfig.SS_DEVPASSWORD,
        "softname" to "ZallOS", "output" to "json", "ssid" to user, "sspassword" to pass,
    )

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
            for (n in hits.take(8)) out += JSONObject().put("type", folder).put("region", region(n))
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
            tmp.renameTo(out)
        } finally { c.disconnect() }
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
