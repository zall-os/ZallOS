package dev.zall.os

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * RetroAchievements: conta do usuário (nome + chave da Web API, em retroachievements.org › Configurações › Keys),
 * foto do perfil e as conquistas do jogo. O jogo é identificado pelo hash da ROM, do mesmo jeito que os emuladores fazem.
 */
object Cheevos {
    /** ids de console do RetroAchievements */
    private val CONSOLE = mapOf("md" to 1, "n64" to 2, "snes" to 3, "gb" to 4, "gba" to 5, "gbc" to 6, "nes" to 7, "nds" to 18, "arc" to 27, "ps1" to 12, "psp" to 41)
    /** discos (PS1/PSP): o hash do rcheevos lê o sistema de arquivos do disco; aqui o jogo é achado pelo nome */
    private val BY_NAME = setOf("ps1", "psp")

    data class Ach(val title: String, val desc: String, val points: Int, val badge: String, val earned: Boolean, val hardcore: Boolean)
    data class Progress(val gameId: Int, val title: String, val list: List<Ach>) {
        val got get() = list.count { it.earned }
        val points get() = list.filter { it.earned }.sumOf { it.points }
        val total get() = list.sumOf { it.points }
    }

    private val dir get() = File(Catalog.userDir(), "ra")
    private val progressCache = HashMap<String, Pair<Long, Progress?>>()

    fun connected(store: Store) = store.raUser.isNotEmpty() && store.raKey.isNotEmpty()
    fun supports(g: Game) = g.pkg == null && g.sys in CONSOLE
    fun consoleId(sys: String) = CONSOLE[sys]
    fun api(path: String) = get(path)

    /** lista completa de jogos do console (com hashes), guardada por 7 dias */
    fun gameList(store: Store, sys: String): JSONArray? {
        val cid = CONSOLE[sys] ?: return null
        val f = File(dir, "games-$cid.json")
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > 7 * 86_400_000L) refreshList(store, cid)
        return runCatching { JSONArray(f.readText()) }.getOrNull()
    }

    private fun refreshList(store: Store, cid: Int) {
        val raw = get("API_GetGameList.php?i=$cid&h=1&f=1&y=${enc(store.raKey)}")
        val arr = JSONArray(raw)
        val map = JSONObject()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i); val hs = o.optJSONArray("Hashes") ?: continue
            for (j in 0 until hs.length()) map.put(hs.getString(j).lowercase(), o.getInt("ID"))
        }
        dir.mkdirs()
        File(dir, "games-$cid.json").writeText(raw)
        File(dir, "hashes-$cid.json").writeText(map.toString())
        synchronized(indexes) { indexes.remove(cid) }
    }

    /** Confere a conta e guarda a foto do perfil. null = ok, senão a mensagem de erro. */
    fun login(store: Store, user: String, key: String): String? = runCatching {
        val o = JSONObject(get("API_GetUserProfile.php?u=${enc(user)}&y=${enc(key)}"))
        val pic = o.optString("UserPic").ifEmpty { return "Usuário ou chave inválidos" }
        store.raUser = o.optString("User", user); store.raKey = key
        download("https://media.retroachievements.org$pic", avatarFile())
        null
    }.getOrElse { "Não consegui entrar: ${it.message}" }

    fun logout(store: Store) { store.raUser = ""; store.raKey = ""; avatarFile().delete(); progressCache.clear() }

    fun avatarFile() = File(dir, "avatar.png")
    fun avatar(): Bitmap? = avatarFile().takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    /** Conquistas do jogo para o usuário. Guarda por 60 s (ou até forçar). Roda fora da thread da tela. */
    fun progress(store: Store, g: Game, force: Boolean = false): Progress? {
        if (!connected(store) || !supports(g)) return null
        progressCache[g.key]?.let { (t, p) -> if (!force && System.currentTimeMillis() - t < 60_000) return p }
        val id = runCatching { gameId(store, g) }.getOrNull()
        if (id == null) { progressCache[g.key] = System.currentTimeMillis() to null; return null }
        val p = runCatching {
            val raw = get("API_GetGameInfoAndUserProgress.php?g=$id&u=${enc(store.raUser)}&y=${enc(store.raKey)}")
            File(dir, "progress/$id.json").apply { parentFile?.mkdirs() }.writeText(raw)
            parse(id, raw)
        }.getOrNull() ?: progressCache[g.key]?.second   // sem internet: fica com o que já tinha
        progressCache[g.key] = System.currentTimeMillis() to p
        return p
    }

    private fun parse(id: Int, raw: String): Progress {
        val o = JSONObject(raw)
        val a = o.optJSONObject("Achievements") ?: JSONObject()
        val list = a.keys().asSequence().map { a.getJSONObject(it) }.sortedBy { it.optInt("DisplayOrder") }.map {
            Ach(it.optString("Title"), it.optString("Description"), it.optInt("Points"), it.optString("BadgeName"),
                it.has("DateEarned") || it.has("DateEarnedHardcore"), it.has("DateEarnedHardcore"))
        }.toList()
        return Progress(id, o.optString("Title"), list)
    }

    /** mostra na hora o que ficou salvo da última vez (o id vem do hash já guardado) */
    private fun fromDisk(g: Game): Boolean {
        val h = romHashes()[romKey(g)] ?: return false
        val id = index(CONSOLE[g.sys] ?: return false)?.get(h) ?: return false
        val f = File(dir, "progress/$id.json"); if (!f.exists()) return false
        val p = runCatching { parse(id, f.readText()) }.getOrNull() ?: return false
        progressCache[g.key] = 0L to p   // tempo 0: ainda atualiza pela internet
        return true
    }

    fun cached(g: Game): Progress? = progressCache[g.key]?.second

    /** chamado quando um emblema ou progresso termina de baixar (a tela redesenha) */
    var onUpdate: (() -> Unit)? = null
    private val badges = HashMap<String, Bitmap?>()
    private val loading = HashSet<String>()

    /** emblema da conquista. Não bloqueia: se ainda não tem, baixa em segundo plano e avisa por onUpdate. */
    fun badge(name: String, earned: Boolean): Bitmap? {
        val id = name + if (earned) "" else "_lock"
        synchronized(badges) { if (badges.containsKey(id)) return badges[id]; if (!loading.add(id)) return null }
        Thread {
            val f = File(dir, "badges/$id.png")
            if (!f.exists()) runCatching { download("https://media.retroachievements.org/Badge/$id.png", f) }
            val b = f.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
            synchronized(badges) { badges[id] = b; loading.remove(id) }
            onUpdate?.invoke()
        }.start()
        return null
    }

    /** true quando a busca deste jogo já terminou (achou ou não) */
    fun known(g: Game) = progressCache[g.key]?.let { it.first > 0 || it.second != null } == true
    private val fetching = HashSet<String>()

    /** busca o progresso em segundo plano (uma vez por jogo a cada minuto) */
    fun request(store: Store, g: Game) {
        if (!connected(store) || !supports(g)) return
        val fresh = progressCache[g.key]?.let { System.currentTimeMillis() - it.first < 60_000 } == true
        if (fresh) return
        synchronized(fetching) { if (!fetching.add(g.key)) return }
        Thread {
            if (!progressCache.containsKey(g.key) && runCatching { fromDisk(g) }.getOrDefault(false)) onUpdate?.invoke()
            runCatching { progress(store, g, force = true) }
            synchronized(fetching) { fetching.remove(g.key) }; onUpdate?.invoke()
        }.start()
    }

    /** hash da ROM → id do jogo, usando a lista de hashes do console (baixada uma vez por semana) */
    private fun gameId(store: Store, g: Game): Int? {
        val cid = CONSOLE[g.sys] ?: return null
        if (g.sys in BY_NAME) return byName(store, g)
        val hash = cachedHash(g) ?: return null
        val f = File(dir, "hashes-$cid.json")
        index(cid)?.let { m -> if (System.currentTimeMillis() - f.lastModified() < 7 * 86_400_000L || hash in m) return m[hash] }
        refreshList(store, cid)
        return index(cid)?.get(hash)
    }

    private fun norm(t: String) = t.lowercase().replace("&", "and").replace(Regex("\\(.*?\\)|\\[.*?]"), "").replace(Regex("[^a-z0-9]"), "")
    private fun byName(store: Store, g: Game): Int? {
        val arr = gameList(store, g.sys) ?: return null
        val want = norm(Scanner.cleanTitle(g.title))
        if (want.length < 3) return null
        var best: Int? = null
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i); val t = o.optString("Title")
            if (t.startsWith("~")) continue   // homebrew, hacks, protótipos
            val n = norm(t)
            if (n == want) return o.getInt("ID")
            if (best == null && n.length >= 6 && (n.startsWith(want) || want.startsWith(n))) best = o.getInt("ID")
        }
        return best
    }

    private val indexes = HashMap<Int, Map<String, Int>>()
    private fun index(cid: Int): Map<String, Int>? = synchronized(indexes) {
        indexes[cid] ?: File(dir, "hashes-$cid.json").takeIf { it.exists() }?.let { f ->
            val o = JSONObject(f.readText()); o.keys().asSequence().associateWith { o.getInt(it) }.also { indexes[cid] = it }
        }
    }

    // hash de cada ROM fica guardado (caminho + tamanho + data): não precisa ler o arquivo de novo
    private var hashes: MutableMap<String, String>? = null
    private fun romKey(g: Game) = File(g.path).let { "${it.path}|${it.length()}|${it.lastModified()}" }
    private fun romHashes(): MutableMap<String, String> = synchronized(this) {
        hashes ?: runCatching { JSONObject(File(dir, "romhash.json").readText()).let { o -> o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap() } }
            .getOrDefault(mutableMapOf()).also { hashes = it }
    }
    fun cachedHash(g: Game): String? {
        val k = romKey(g)
        romHashes()[k]?.let { return it }
        val h = hash(g) ?: return null
        synchronized(this) { romHashes()[k] = h; runCatching { File(dir, "romhash.json").apply { parentFile?.mkdirs() }.writeText(JSONObject(romHashes() as Map<*, *>).toString()) } }
        return h
    }

    // ---------- hash da ROM (regras do rcheevos) ----------
    fun hash(g: Game): String? = runCatching {
        if (g.sys in BY_NAME) return null
        if (g.sys == "arc") return md5(File(g.path).nameWithoutExtension.toByteArray())
        if (g.sys == "nds" && File(g.path).extension.equals("nds", true)) return ndsHashFile(File(g.path))
        hashBytes(g.sys, readRom(File(g.path)) ?: return null)
    }.getOrNull()

    /** hash dos bytes da ROM pelas regras do rcheevos (o mesmo usado para conferir o patch aplicado) */
    /** login de jogo (o mesmo do RetroArch): troca a senha por um token, que vai para a configuração do RetroArch */
    fun gameLogin(store: Store, password: String): String? = runCatching {
        val c = (java.net.URL("https://retroachievements.org/dorequest.php").openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 20_000
            setRequestProperty("User-Agent", "ZallOS/" + BuildConfig.VERSION_NAME)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        c.outputStream.use { it.write(("r=login2&u=" + java.net.URLEncoder.encode(store.raUser, "UTF-8") + "&p=" + java.net.URLEncoder.encode(password, "UTF-8")).toByteArray()) }
        val body = (if (c.responseCode in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
        val j = org.json.JSONObject(body)
        if (!j.optBoolean("Success")) return j.optString("Error", "Usuário ou senha errados")
        store.raToken = j.optString("Token"); null
    }.getOrElse { "Falha ao entrar: ${it.message}" }

    fun hashBytes(sys: String, bytes: ByteArray): String? = runCatching {
        when (sys) {
            "nes" -> md5(if (bytes.size > 16 && bytes[0] == 'N'.code.toByte() && bytes[1] == 'E'.code.toByte() && bytes[3] == 0x1A.toByte()) bytes.copyOfRange(16, bytes.size) else bytes)
            "snes" -> md5(if (bytes.size % 8192 == 512) bytes.copyOfRange(512, bytes.size) else bytes)
            "n64" -> md5(n64BigEndian(bytes))
            "nds" -> ndsHash(bytes)
            else -> md5(bytes)
        }
    }.getOrNull()

    private fun readRom(f: File): ByteArray? {
        if (f.length() > 96L * 1024 * 1024) return null
        if (f.extension.equals("zip", true)) {
            ZipInputStream(f.inputStream()).use { z ->
                while (true) { val e = z.nextEntry ?: return null; if (!e.isDirectory) return z.readBytes() }
            }
        }
        if (f.extension.equals("7z", true)) return null
        return f.readBytes()
    }

    private fun n64BigEndian(b: ByteArray): ByteArray = when (b[0].toInt() and 0xFF) {
        0x37 -> ByteArray(b.size) { i -> b[i xor 1] }                 // .v64: troca bytes de 2 em 2
        0x40 -> ByteArray(b.size) { i -> b[(i and 3.inv()) + 3 - (i and 3)] } // .n64: inverte de 4 em 4
        else -> b
    }

    private fun ndsHash(b: ByteArray): String? {
        fun u32(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
        val arm9 = u32(0x20); val arm9n = u32(0x2C); val arm7 = u32(0x30); val arm7n = u32(0x3C); val icon = u32(0x68)
        if (arm9n + arm7n > 16 * 1024 * 1024 || arm9 + arm9n > b.size || arm7 + arm7n > b.size) return null
        val md = MessageDigest.getInstance("MD5")
        md.update(b, 0, 0x160); md.update(b, arm9, arm9n); md.update(b, arm7, arm7n)
        if (icon > 0 && icon + 0xA00 <= b.size) md.update(b, icon, 0xA00) else md.update(ByteArray(0xA00))
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun ndsHashFile(f: File): String? = java.io.RandomAccessFile(f, "r").use { r ->
        val head = ByteArray(0x160); r.readFully(head)
        fun u32(o: Int) = (head[o].toInt() and 0xFF) or ((head[o + 1].toInt() and 0xFF) shl 8) or ((head[o + 2].toInt() and 0xFF) shl 16) or ((head[o + 3].toInt() and 0xFF) shl 24)
        val arm9 = u32(0x20); val arm9n = u32(0x2C); val arm7 = u32(0x30); val arm7n = u32(0x3C); val icon = u32(0x68)
        if (arm9n + arm7n > 16 * 1024 * 1024 || arm9 + arm9n > r.length() || arm7 + arm7n > r.length()) return null
        val md = MessageDigest.getInstance("MD5"); md.update(head)
        fun part(off: Int, n: Int) { val b = ByteArray(n); r.seek(off.toLong()); r.readFully(b); md.update(b) }
        part(arm9, arm9n); part(arm7, arm7n)
        if (icon > 0 && icon + 0xA00 <= r.length()) part(icon, 0xA00) else md.update(ByteArray(0xA00))
        md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

    // ---------- rede ----------
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 30_000; setRequestProperty("User-Agent", "ZallOS/" + BuildConfig.VERSION_NAME)
    }
    private fun get(api: String): String {
        val c = open("https://retroachievements.org/API/$api")
        try {
            if (c.responseCode != 200) throw IllegalStateException("RetroAchievements respondeu ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
    private fun download(url: String, out: File) {
        out.parentFile?.mkdirs()
        val c = open(url)
        try { if (c.responseCode == 200) c.inputStream.use { i: InputStream -> out.outputStream().use { i.copyTo(it) } } } finally { c.disconnect() }
    }
}
