package dev.zall.os

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.CRC32
import java.util.zip.ZipInputStream

/**
 * Biblioteca do RetroAchievements: todos os jogos com conquistas de cada sistema, quais você tem,
 * as versões (hashes) aceitas de cada um, as traduções PT-BR e os patches de tradução.
 * O ZallOS não baixa jogos: usa os seus arquivos. Patches de tradução são aplicados na sua ROM.
 */
object Library {
    /** homebrew = jogo independente/feito por fãs, distribuído de graça pelo próprio autor */
    data class RaGame(val id: Int, val title: String, val icon: String, val achs: Int, val points: Int, val hashes: List<String>, val homebrew: Boolean = false)
    data class Version(val md5: String, val name: String, val labels: List<String>, val patch: String?) {
        val ptbr get() = PTBR.containsMatchIn(name) || labels.any { PTBR.containsMatchIn(it) }
    }

    private val PTBR = Regex("""(?i)pt[-_ ]?br|brazil|portugu|\[t[-+]?(por|bra)|tradu[cç]""")
    private val dir get() = File(Catalog.userDir(), "ra")

    /** sistemas que o RetroAchievements cobre (e o ZallOS sabe identificar) */
    fun systems(): List<Sys> = Catalog.systems.filter { Cheevos.consoleId(it.id) != null }

    // ---------- lista de jogos de um sistema ----------
    private val games = HashMap<String, List<RaGame>>()
    fun cachedGames(sys: String) = games[sys]

    fun games(store: Store, sys: String): List<RaGame> {
        games[sys]?.let { return it }
        val arr = Cheevos.gameList(store, sys) ?: return emptyList()
        val list = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optInt("NumAchievements") > 0 }
            .map { o ->
                val hs = o.optJSONArray("Hashes")
                val t = o.optString("Title")
                val hb = t.startsWith("~Homebrew~")
                RaGame(o.getInt("ID"), if (hb) t.removePrefix("~Homebrew~").trim() else t, o.optString("ImageIcon"), o.optInt("NumAchievements"), o.optInt("Points"),
                    if (hs == null) emptyList() else (0 until hs.length()).map { hs.getString(it).lowercase() }, hb)
            }
            // ~Hack~, ~Prototype~, ~Unlicensed~ etc. ficam de fora; ~Homebrew~ fica (são gratuitos dos autores)
            .filter { it.homebrew || !it.title.startsWith("~") }
            .sortedBy { it.title.lowercase() }
        games[sys] = list
        return list
    }

    // ---------- versões aceitas de um jogo (com patch, quando existe) ----------
    private val versions = HashMap<Int, List<Version>>()
    fun cachedVersions(id: Int): List<Version>? = versions[id] ?: File(dir, "versions/$id.json").takeIf { it.exists() }?.let { f -> runCatching { parseVersions(f.readText()) }.getOrNull()?.also { versions[id] = it } }

    fun versions(store: Store, id: Int, force: Boolean = false): List<Version> {
        val f = File(dir, "versions/$id.json")
        if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86_400_000) cachedVersions(id)?.let { return it }
        val raw = Cheevos.api("API_GetGameHashes.php?i=$id&y=" + Cheevos.enc(store.raKey))
        f.parentFile?.mkdirs(); f.writeText(raw)
        return parseVersions(raw).also { versions[id] = it }
    }

    private fun parseVersions(raw: String): List<Version> {
        val arr = JSONObject(raw).optJSONArray("Results") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            val l = o.optJSONArray("Labels")
            Version(o.optString("MD5").lowercase(), o.optString("Name"), if (l == null) emptyList() else (0 until l.length()).map { l.getString(it) },
                o.optString("PatchUrl").takeIf { it.isNotEmpty() && it != "null" })
        }
    }

    // ---------- seus jogos: hash de cada ROM do sistema ----------
    /** hash → seu jogo (calcula uma vez e guarda) */
    fun owned(games: List<Game>): Map<String, Game> = games.filter { it.pkg == null }.mapNotNull { g -> Cheevos.cachedHash(g)?.let { it to g } }.toMap()

    // ---------- homebrew baixado: procura na pasta Download e leva para a pasta de jogos ----------
    /** procura em Download um arquivo deste jogo (pelo hash) e move para Roms/<pasta do sistema>; devolve o arquivo novo */
    fun importDownloaded(s: Sys, g: RaGame, roots: List<File>): File? {
        val dl = File(android.os.Environment.getExternalStorageDirectory(), "Download")
        val arch = setOf("zip", "rar", "7z")
        val files = dl.walkTopDown().maxDepth(2).filter { it.isFile && (it.extension.lowercase() in s.exts || it.extension.lowercase() in arch) && it.length() < 96L * 1024 * 1024 }
            .sortedByDescending { it.lastModified() }.toList()
        val root = roots.firstOrNull { it.exists() } ?: roots.firstOrNull() ?: return null
        val dir = File(root, s.folders.first()).apply { mkdirs() }
        fun norm(x: String) = x.lowercase().replace(Regex("[^a-z0-9]"), "")
        val title = norm(g.title.substringBefore(" ("))
        for (f in files) {
            val ext = f.extension.lowercase()
            if (ext == "zip") {
                // abre o zip e procura a ROM certa pelo hash
                java.util.zip.ZipFile(f).use { z ->
                    for (e in z.entries()) {
                        val n = e.name.substringAfterLast('/')
                        if (e.isDirectory || n.substringAfterLast('.', "").lowercase() !in s.exts) continue
                        val bytes = z.getInputStream(e).use { it.readBytes() }
                        if (Cheevos.hashBytes(s.id, bytes)?.lowercase() in g.hashes) { val d = File(dir, n); d.writeBytes(bytes); f.delete(); return d }
                    }
                }
                continue
            }
            if (ext in arch) {
                // .rar/.7z: o Android não abre; o SeedlessDS (DS) lê direto. Vai pelo nome do arquivo
                val words = g.title.substringBefore(" (").lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it != "the" && it != "and" }
                if (s.id == "nds" && words.isNotEmpty() && words.all { norm(f.nameWithoutExtension).contains(it) }) {
                    val d = File(dir, f.name); if (!f.renameTo(d)) { f.copyTo(d, true); f.delete() }; return d
                }
                continue
            }
            val h = Cheevos.hash(Game(f.nameWithoutExtension, f.path, s.id)) ?: continue
            if (h !in g.hashes) continue
            val dest = File(dir, f.name)
            if (!f.renameTo(dest)) { f.copyTo(dest, overwrite = true); f.delete() }
            return dest
        }
        return null
    }

    // ---------- patch de tradução ----------
    /**
     * Baixa o patch da versão [v] e aplica numa ROM sua do mesmo jogo. Salva o arquivo novo na mesma pasta.
     * Confere o resultado pelo hash: só fica se for exatamente a versão que o RetroAchievements aceita.
     */
    fun applyPatch(sys: String, v: Version, bases: List<Game>): File {
        val url = v.patch ?: throw IllegalStateException("Esta versão não tem patch")
        if (bases.isEmpty()) throw IllegalStateException("Você precisa ter uma ROM deste jogo para aplicar o patch")
        val patches = unpack(download(url))
        if (patches.isEmpty()) throw IllegalStateException("Não achei o arquivo do patch (.bps / .ips)")
        for (base in bases) {
            val (inner, ext) = readRom(File(base.path)) ?: continue
            for (src in variants(sys, inner)) for ((_, p) in patches) {
                val out = runCatching { patch(src, p) }.getOrNull() ?: continue
                if (Cheevos.hashBytes(sys, out) == v.md5) {
                    val name = v.name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifEmpty { base.title + " (PT-BR)" }
                    val f = File(File(base.path).parentFile, if (name.endsWith(".$ext", true)) name else "$name.$ext")
                    f.writeBytes(out)
                    return f
                }
            }
        }
        throw IllegalStateException("O patch não bate com a sua ROM (precisa da versão original indicada no RetroAchievements)")
    }

    /** a ROM com e sem cabeçalho (NES 16 bytes, SNES 512): cada patch espera um jeito */
    private fun variants(sys: String, b: ByteArray): List<ByteArray> = buildList {
        add(b)
        if (sys == "nes" && b.size > 16 && b[0] == 'N'.code.toByte() && b[1] == 'E'.code.toByte()) add(b.copyOfRange(16, b.size))
        if (sys == "snes" && b.size % 8192 == 512) add(b.copyOfRange(512, b.size))
    }

    private fun readRom(f: File): Pair<ByteArray, String>? {
        if (f.extension.equals("zip", true)) ZipInputStream(f.inputStream()).use { z ->
            while (true) { val e = z.nextEntry ?: return null; if (!e.isDirectory) return z.readBytes() to File(e.name).extension.ifEmpty { "bin" } }
        }
        if (f.length() > 96L * 1024 * 1024) return null
        return f.readBytes() to f.extension
    }

    /** patch solto ou dentro de .zip → lista (nome, bytes) */
    private fun unpack(b: ByteArray): List<Pair<String, ByteArray>> {
        if (b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) {
            val out = mutableListOf<Pair<String, ByteArray>>()
            ZipInputStream(ByteArrayInputStream(b)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val n = e.name.lowercase()
                    if (!e.isDirectory && (n.endsWith(".bps") || n.endsWith(".ips") || n.endsWith(".ups"))) out += e.name to z.readBytes()
                }
            }
            return out
        }
        return listOf("patch" to b)
    }

    private fun patch(src: ByteArray, p: ByteArray): ByteArray? = when {
        p.size > 4 && String(p, 0, 4, Charsets.ISO_8859_1) == "BPS1" -> bps(src, p)
        p.size > 5 && String(p, 0, 5, Charsets.ISO_8859_1) == "PATCH" -> ips(src, p)
        else -> null
    }

    private fun ips(src: ByteArray, p: ByteArray): ByteArray {
        var out = src.copyOf(); var i = 5
        fun grow(n: Int) { if (n > out.size) out = out.copyOf(n) }
        while (i + 3 <= p.size) {
            if (p[i] == 'E'.code.toByte() && p[i + 1] == 'O'.code.toByte() && p[i + 2] == 'F'.code.toByte()) {
                if (i + 6 <= p.size) out = out.copyOf(u(p, i + 3, 3))   // tamanho final (opcional)
                break
            }
            val off = u(p, i, 3); val len = u(p, i + 3, 2); i += 5
            if (len == 0) { val n = u(p, i, 2); val v = p[i + 2]; i += 3; grow(off + n); for (k in 0 until n) out[off + k] = v }
            else { grow(off + len); System.arraycopy(p, i, out, off, len); i += len }
        }
        return out
    }

    private fun u(b: ByteArray, o: Int, n: Int): Int { var v = 0; for (k in 0 until n) v = (v shl 8) or (b[o + k].toInt() and 0xFF); return v }

    private fun bps(src: ByteArray, p: ByteArray): ByteArray? {
        var i = 4
        fun num(): Long { var data = 0L; var shift = 1L
            while (true) { val x = p[i++].toInt() and 0xFF; data += (x and 0x7F) * shift; if (x and 0x80 != 0) break; shift = shift shl 7; data += shift }
            return data }
        fun crc(b: ByteArray, n: Int = b.size) = CRC32().apply { update(b, 0, n) }.value
        fun le32(o: Int) = (p[o].toLong() and 0xFF) or ((p[o + 1].toLong() and 0xFF) shl 8) or ((p[o + 2].toLong() and 0xFF) shl 16) or ((p[o + 3].toLong() and 0xFF) shl 24)
        val end = p.size - 12
        if (crc(src) != le32(end)) return null   // a ROM não é a base que o patch espera
        val srcSize = num().toInt(); val dstSize = num().toInt(); val meta = num().toInt(); i += meta
        if (srcSize != src.size) return null
        val out = ByteArray(dstSize); var o = 0; var sRel = 0; var tRel = 0
        while (i < end) {
            val d = num(); val cmd = (d and 3).toInt(); val len = ((d shr 2) + 1).toInt()
            when (cmd) {
                0 -> { System.arraycopy(src, o, out, o, len); o += len }
                1 -> { System.arraycopy(p, i, out, o, len); i += len; o += len }
                2 -> { val x = num(); sRel += ((if (x and 1L == 1L) -1 else 1) * (x shr 1)).toInt(); System.arraycopy(src, sRel, out, o, len); sRel += len; o += len }
                else -> { val x = num(); tRel += ((if (x and 1L == 1L) -1 else 1) * (x shr 1)).toInt(); repeat(len) { out[o++] = out[tRel++] } }
            }
        }
        if (crc(out) != le32(end + 4)) return null
        return out
    }

    private fun download(url: String): ByteArray {
        var u = url
        repeat(6) {
            val c = (URL(u).openConnection() as HttpURLConnection).apply { instanceFollowRedirects = false; connectTimeout = 15_000; readTimeout = 60_000; setRequestProperty("User-Agent", "ZallOS") }
            try {
                if (c.responseCode in 300..399) { u = URL(URL(u), c.getHeaderField("Location")).toString(); return@repeat }
                if (c.responseCode != 200) throw IllegalStateException("O patch respondeu ${c.responseCode}")
                return c.inputStream.use { it.readBytes() }
            } finally { c.disconnect() }
        }
        throw IllegalStateException("Redirecionamentos demais")
    }
}
