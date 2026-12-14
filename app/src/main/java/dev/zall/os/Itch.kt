package dev.zall.os

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipInputStream

/**
 * Baixa jogos homebrew gratuitos direto da página do autor no itch.io (o mesmo botão "Download" do site,
 * só para jogos de preço zero) e coloca na pasta do sistema. Confere pelo hash se é a versão aceita no RetroAchievements.
 */
object Itch {
    class Result(val file: File, val accepted: Boolean)

    private val cookies = HashMap<String, String>()

    private fun conn(url: String, post: String? = null): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) ZallOS/" + BuildConfig.VERSION_NAME)
        if (cookies.isNotEmpty()) c.setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        if (post != null) {
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(post.toByteArray()) }
        }
        c.headerFields["Set-Cookie"]?.forEach { h -> val kv = h.substringBefore(';'); cookies[kv.substringBefore('=')] = kv.substringAfter('=') }
        return c
    }

    private fun text(url: String, post: String? = null): String {
        var u = url; var body = post
        repeat(5) {
            val c = conn(u, body)
            if (c.responseCode in 301..308) { u = URL(URL(u), c.getHeaderField("Location")).toString(); body = null; c.disconnect(); return@repeat }
            try { return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
        }
        error("muitos redirecionamentos")
    }

    private fun bytes(url: String, max: Long, progress: (Int) -> Unit): Pair<String, ByteArray> {
        var u = url
        repeat(6) {
            val c = (URL(u).openConnection() as HttpURLConnection).apply { instanceFollowRedirects = false; connectTimeout = 15_000; readTimeout = 60_000; setRequestProperty("User-Agent", "ZallOS") }
            if (c.responseCode in 301..308) { u = URL(URL(u), c.getHeaderField("Location")).toString(); c.disconnect(); return@repeat }
            try {
                val total = c.contentLengthLong
                val fname = Regex("filename=\"?([^\";]+)").find(c.getHeaderField("Content-Disposition") ?: "")?.groupValues?.get(1) ?: u.substringBefore('?').substringAfterLast('/')
                if (total > max) error("arquivo grande demais")
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024); var got = 0L; var n: Int
                c.inputStream.use { inp -> while (inp.read(buf).also { n = it } > 0) { out.write(buf, 0, n); got += n; if (got > max) error("arquivo grande demais"); if (total > 0) progress((got * 100 / total).toInt()) } }
                return fname to out.toByteArray()
            } finally { c.disconnect() }
        }
        error("muitos redirecionamentos")
    }

    private fun csrf(html: String) = Regex("name=\"csrf_token\" value=\"([^\"]+)\"").find(html)?.groupValues?.get(1)

    /** páginas de jogo encontradas na busca do itch.io, na ordem do site */
    /** (página, título) dos jogos achados na busca do itch.io */
    private fun search(title: String): List<Pair<String, String>> {
        val html = text("https://itch.io/search?q=" + URLEncoder.encode(title, "UTF-8"))
        // cada resultado é um "game_cell": o link fica na capa e o título num <a> sem link (formato atual do itch.io)
        return html.split(Regex("class=\"game_cell[ \"]")).drop(1).mapNotNull { cell ->
            val href = Regex("href=\"(https://[a-z0-9-]+\\.itch\\.io/[a-z0-9-]+)\"").find(cell)?.groupValues?.get(1) ?: return@mapNotNull null
            val t = Regex("class=\"title game_link\"[^>]*>([^<]+)<").find(cell)?.groupValues?.get(1)
                ?: href.substringAfterLast('/').replace('-', ' ')
            href to android.text.Html.fromHtml(t, 0).toString().trim()
        }.filter { !it.second.contains("OST") && !it.second.contains("soundtrack", true) }.distinctBy { it.first }.take(12)
    }

    /** semelhança de títulos: fração das palavras do nome do jogo que aparecem no título achado (0..1) */
    private fun similar(a: String, b: String): Float {
        fun words(x: String) = x.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 1 && it !in setOf("the", "of", "and", "a") }.toSet()
        val wa = words(a); val wb = words(b); if (wa.isEmpty() || wb.isEmpty()) return 0f
        if (norm(a) == norm(b)) return 1f
        return (wa intersect wb).size.toFloat() / maxOf(wa.size, wb.size)
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /**
     * procura o jogo, baixa e salva em Roms/<pasta>. Prefere o arquivo cujo hash bate com uma versão aceita;
     * se nenhum bater, salva a primeira ROM do sistema encontrada (as conquistas podem não funcionar).
     */
    fun install(s: Sys, g: Library.RaGame, roots: List<File>, progress: (String) -> Unit): Result? {
        cookies.clear()
        val base = g.title.substringBefore(" (").substringBefore(" [").trim()
        // 1º Homebrew Hub (arquivo direto, GB/GBC/GBA/NES); 2º itch.io
        hub(s, g, base, roots, progress)?.let { return it }
        progress("Procurando ${base} no itch.io…")
        val nb = norm(base)
        val found = runCatching { search(base) }.getOrDefault(emptyList()) +
            runCatching { search(base.substringBefore(":").substringBefore(" - ").trim()).takeIf { base.contains(':') || base.contains(" - ") } ?: emptyList() }.getOrDefault(emptyList())
        // só páginas cujo título parece o do jogo (senão baixava jogos de outros)
        val pages = found.distinctBy { it.first }.map { (p, t) -> p to maxOf(similar(base, t), if (norm(p.substringAfterLast('/')) == nb) 1f else 0f) }
            .filter { it.second >= 0.6f }.sortedByDescending { it.second }.map { it.first }.take(3)
        if (pages.isEmpty()) return null
        var fallback: Pair<String, ByteArray>? = null
        var tries = 0
        for (page in pages) {
            val html = runCatching { text(page) }.getOrNull() ?: continue
            if (Regex("\"min_price\":([1-9])").containsMatchIn(html)) continue        // só jogos gratuitos
            val token = csrf(html) ?: continue
            val dlPage = runCatching { JSONObject(text("$page/download_url", "csrf_token=" + URLEncoder.encode(token, "UTF-8"))).optString("url") }.getOrNull()
            val listHtml = if (!dlPage.isNullOrEmpty()) runCatching { text(dlPage) }.getOrNull() ?: html else html
            // escolhe pelo nome do arquivo ANTES de baixar: a ROM do sistema primeiro; versões de PC, manuais e trilhas ficam de fora
            val ups = uploads(listHtml).map { it to rank(s, it.second, it.third) }.filter { it.second > -5 }.sortedByDescending { it.second }
            for ((u, r) in ups) {
                if (tries >= 3 || (r <= 0 && tries >= 1)) break
                tries++
                val tok = csrf(listHtml) ?: token
                val url = runCatching {
                    JSONObject(text("$page/file/${u.first}?source=view_game&as_props=1&after_download_lightbox=true", "csrf_token=" + URLEncoder.encode(tok, "UTF-8"))).optString("url")
                }.getOrNull()?.takeIf { it.isNotEmpty() } ?: continue
                progress("Baixando ${base}…")
                val (fname, data) = runCatching { bytes(url, 64L * 1024 * 1024) { p -> progress("Baixando ${base}… $p%") } }.getOrNull() ?: continue
                for ((name, rom) in roms(s, fname, data)) {
                    val h = Cheevos.hashBytes(s.id, rom)
                    if (h != null && h.lowercase() in g.hashes) return Result(save(s, roots, name, rom), true)
                    if (fallback == null) fallback = name to rom
                }
                if (fallback != null) break          // achou a ROM nesta página: não baixa mais nada
            }
            if (fallback != null || tries >= 3) break
        }
        return fallback?.let { Result(save(s, roots, it.first, it.second), false) }
    }

    /** página do jogo no GameBrew (wiki de homebrew). Os arquivos de lá só baixam pelo navegador: aqui só achamos a página */
    fun gamebrewPage(title: String): String? = runCatching {
        val arr = org.json.JSONArray(text("https://www.gamebrew.org/api.php?action=opensearch&limit=5&format=json&search=" + URLEncoder.encode(title, "UTF-8")))
        val names = arr.getJSONArray(1); val urls = arr.getJSONArray(3)
        (0 until names.length()).firstOrNull { similar(title, names.getString(it)) >= 0.6f }?.let { urls.getString(it) }
    }.getOrNull()

    /** Homebrew Hub (hh.gbdev.io): banco aberto de homebrew com o arquivo do jogo para baixar direto */
    private fun hub(s: Sys, g: Library.RaGame, base: String, roots: List<File>, progress: (String) -> Unit): Result? {
        val plats = when (s.id) { "gb" -> setOf("GB"); "gbc" -> setOf("GBC", "GB"); "gba" -> setOf("GBA"); "nes" -> setOf("NES"); else -> return null }
        progress("Procurando ${base} no Homebrew Hub…")
        val js = runCatching { JSONObject(text("https://hh3.gbdev.io/api/search?q=" + URLEncoder.encode(base, "UTF-8") + "&page_size=20")) }.getOrNull() ?: return null
        val arr = js.optJSONArray("entries") ?: return null
        val cands = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("platform") in plats && similar(base, it.optString("title")) >= 0.6f }
            .sortedByDescending { similar(base, it.optString("title")) }
        var fallback: Pair<String, ByteArray>? = null
        for (e in cands.take(3)) {
            val files = e.optJSONArray("files") ?: continue
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i); val fn = f.optString("filename")
                if (fn.substringAfterLast('.', "").lowercase() !in s.exts && !fn.endsWith(".zip", true)) continue
                val url = "https://hh3.gbdev.io/static/${e.optString("basepath")}/entries/${e.optString("slug")}/" + URLEncoder.encode(fn, "UTF-8").replace("+", "%20")
                progress("Baixando ${base}…")
                val (name, data) = runCatching { bytes(url, 64L * 1024 * 1024) { p -> progress("Baixando ${base}… $p%") } }.getOrNull() ?: continue
                val roms = if (data.size > 4 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()) roms(s, name, data) else listOf(fn to data)
                for ((n, rom) in roms) {
                    val h = Cheevos.hashBytes(s.id, rom)
                    if (h != null && h.lowercase() in g.hashes) return Result(save(s, roots, n, rom), true)
                    if (fallback == null) fallback = n to rom
                }
            }
        }
        // achou o jogo certo pelo nome, mas versão diferente: guarda mesmo assim (melhor que nada) só se o título bateu em cheio
        return fallback?.takeIf { cands.firstOrNull()?.let { similar(base, it.optString("title")) >= 0.99f } == true }
            ?.let { Result(save(s, roots, it.first, it.second), false) }
    }

    /** arquivos da página: (id, nome, tamanho em MB) */
    private fun uploads(html: String): List<Triple<String, String, Double>> =
        html.split("class=\"upload\"").drop(1).mapNotNull { b ->
            val id = Regex("data-upload_id=\"(\\d+)\"").find(b)?.groupValues?.get(1) ?: return@mapNotNull null
            val name = Regex("class=\"name\" title=\"([^\"]*)\"").find(b)?.groupValues?.get(1) ?: ""
            val sz = Regex("([\\d.]+)\\s*(kB|MB|GB)").find(b)?.let { m -> val v = m.groupValues[1].toDoubleOrNull() ?: 0.0; when (m.groupValues[2]) { "kB" -> v / 1024; "GB" -> v * 1024; else -> v } } ?: 0.0
            Triple(id, name, sz)
        }

    /** nota do arquivo pelo nome: + se parece a ROM do sistema, − se é versão de PC/celular, manual, trilha… */
    private fun rank(s: Sys, name: String, mb: Double): Int {
        if (mb > 64) return -9
        val n = name.lowercase()
        var r = 0
        val words = listOf(s.short.lowercase(), s.name.lowercase(), "rom", "cart", "cartridge") + s.exts.map { ".$it" } + when (s.id) {
            "gb" -> listOf("game boy", "gameboy", "dmg"); "gbc" -> listOf("game boy color", "gbc", "cgb"); "gba" -> listOf("game boy advance", "gba")
            "nes" -> listOf("nes", "famicom"); "snes" -> listOf("snes", "super nintendo", "sfc"); "md" -> listOf("genesis", "mega drive", "megadrive", "sega")
            else -> emptyList() }
        if (words.any { it.isNotBlank() && n.contains(it) }) r += 3
        if (listOf("windows", "win64", "win32", ".exe", "mac", "linux", "android", ".apk", "html", "web", "source", "soundtrack", "ost", "wallpaper", "artbook").any { n.contains(it) }) r -= 3
        if (n.contains("manual") && r <= 0) r -= 3
        return r
    }

    /** ROMs do sistema dentro do arquivo baixado (solto ou dentro de .zip) */
    private fun roms(s: Sys, fname: String, data: ByteArray): List<Pair<String, ByteArray>> {
        val isZip = data.size > 4 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()
        if (!isZip) return if (fname.substringAfterLast('.', "").lowercase() in s.exts) listOf(fname to data) else emptyList()
        val out = mutableListOf<Pair<String, ByteArray>>()
        ZipInputStream(data.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val n = e.name.substringAfterLast('/')
                if (!e.isDirectory && n.substringAfterLast('.', "").lowercase() in s.exts) out += n to z.readBytes()
            }
        }
        return out
    }

    private fun save(s: Sys, roots: List<File>, name: String, rom: ByteArray): File {
        val root = roots.firstOrNull { it.exists() } ?: roots.first()
        val f = File(File(root, s.folders.first()), name).apply { parentFile?.mkdirs() }
        f.writeBytes(rom); return f
    }
}
