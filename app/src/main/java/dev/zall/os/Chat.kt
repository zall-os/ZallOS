package dev.zall.os

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Comunidade: salas de conversa por idioma entre quem usa o ZallOS.
 * As mensagens passam por um servidor público de avisos (ntfy) e ficam guardadas por 12 horas.
 * Não precisa de conta: o apelido é o nome do seu perfil no ZallOS.
 */
object Chat {
    const val SERVER = "https://ntfy.sh"
    private const val PREFIX = "zallos-comunidade-v1-"
    const val MAX = 280

    data class Room(val id: String, val name: String)
    val rooms = listOf(Room("pt", "Português"), Room("en", "English"), Room("es", "Español"), Room("fr", "Français"), Room("ja", "日本語"))

    data class Msg(val id: String, val nick: String, val text: String, val time: Long, val mine: Boolean)

    private val msgs = HashMap<String, List<Msg>>()
    private val mineIds = HashSet<String>()
    @Volatile var loading = false; private set
    @Volatile var error: String? = null; private set
    var onUpdate: (() -> Unit)? = null
    /** tela da conversa aberta (ChatActivity) e qualquer outra coisa que mostre a sala (tela de cima) */
    var onScreen: (() -> Unit)? = null
    var onAny: (() -> Unit)? = null
    var room = defaultRoom()
    private fun changed() { onUpdate?.invoke(); onScreen?.invoke(); onAny?.invoke() }

    /** endereços de site: http(s)://, www. ou algo.com / algo.com.br / bit.ly/… */
    private val LINK = Regex("(?i)(https?://|www\\.|\\b[a-z0-9-]{2,}\\s*(\\.|\\[\\.\\]|\\(\\.\\)|\\s+ponto\\s+)\\s*(com|net|org|br|io|gg|ly|me|co|xyz|app|dev|tv|info|site|link|online|ru|cn|tk|ml|ga|cf|gq|top|shop|store|click|zip|mov)\\b)")
    /** link que chegou de outro lugar (cliente antigo ou modificado): some da tela */
    private fun noLinks(t: String) = LINK.replace(t) { "[link removido]" }

    /** segurança: não deixa mandar e-mail, telefone, CPF ou cartão no chat público */
    fun blocked(t: String): String? {
        val digits = t.replace(Regex("[\\s.()/-]"), "")
        return when {
            Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+").containsMatchIn(t) -> "Por segurança, não mande e-mail no chat público"
            LINK.containsMatchIn(t) -> "Links não são permitidos no chat (para ninguém cair em site perigoso)"
            Regex("\\d{8,}").containsMatchIn(digits) -> "Por segurança, não mande telefone, CPF ou números de documento/cartão"
            Regex("(?i)senha|password").containsMatchIn(t) && t.length < 80 && Regex("[:=]").containsMatchIn(t) -> "Nunca mande senhas no chat"
            else -> null
        }
    }

    /** sala do idioma do ZallOS (Português, ou English se o ZallOS estiver em inglês) */
    fun defaultRoom(): Int = if (Tr.en) 1 else 0
    fun list(room: Int): List<Msg>? = synchronized(msgs) { msgs[rooms[room].id] }

    // ---- recebimento: um histórico por sala (uma vez) + UMA conexão aberta que recebe tudo na hora ----
    // (o ntfy.sh grátis limita pedidos; perguntar de tempos em tempos estouraria o limite)
    @Volatile private var active = false
    private var stream: Thread? = null
    @Volatile private var conn: HttpURLConnection? = null
    private val loaded = HashSet<String>()
    @Volatile var nick = "Jogador"
    /** ícone do perfil na lista de online: o console que a pessoa jogou por último */
    @Volatile var icon = "nds"

    private fun topic(id: String) = PREFIX + id
    private fun ptopic(id: String) = PREFIX + "online-" + id

    /** abre a sala: busca o histórico dela (se ainda não tem) e mantém a conexão ao vivo */
    fun open(room: Int) {
        this.room = room
        active = true
        val id = rooms[room].id
        if (synchronized(loaded) { loaded.add(id) }) Thread { history(room); beat(room); presenceHistory(room) }.start() else Thread { beat(room) }.start()
        if (stream?.isAlive != true) stream = Thread { live() }.apply { isDaemon = true; start() }
        if (beater?.isAlive != true) beater = Thread { while (active) { Thread.sleep(60_000); if (active) beat(this.room) } }.apply { isDaemon = true; start() }
    }
    fun close() { active = false; runCatching { conn?.disconnect() } }

    private fun get(url: String, read: Int = 10000): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000; readTimeout = read; setRequestProperty("User-Agent", "ZallOS") }

    private fun parse(j: JSONObject) = Msg(j.optString("id"), clean(j.optString("title")).ifEmpty { "Jogador" }.take(20), noLinks(clean(j.optString("message"))).take(MAX), j.optLong("time") * 1000, synchronized(msgs) { j.optString("id") in mineIds })

    private fun add(id: String, news: List<Msg>) {
        if (news.isEmpty()) return
        synchronized(msgs) { msgs[id] = ((msgs[id] ?: emptyList()) + news).distinctBy { it.id }.sortedBy { it.time }.takeLast(200) }
    }

    private fun history(room: Int) {
        val id = rooms[room].id
        loading = true; changed()
        try {
            val lines = get("$SERVER/${topic(id)}/json?poll=1&since=12h").inputStream.bufferedReader().readLines()
            val news = lines.mapNotNull { l -> runCatching { JSONObject(l) }.getOrNull()?.takeIf { it.optString("event") == "message" }?.let { parse(it) } }
            synchronized(msgs) { if (msgs[id] == null) msgs[id] = emptyList() }
            add(id, news); error = null
        } catch (e: Exception) { synchronized(loaded) { loaded.remove(id) }; error = "Sem conexão com a Comunidade. Confira o Wi‑Fi." }
        loading = false; changed()
    }

    /** conexão ao vivo com todas as salas (e quem está online) */
    private fun live() {
        var since = (System.currentTimeMillis() / 1000).toString()
        val all = rooms.flatMap { listOf(topic(it.id), ptopic(it.id)) }.joinToString(",")
        while (active) {
            try {
                val c = get("$SERVER/$all/json?since=$since", read = 120_000); conn = c
                c.inputStream.bufferedReader().useLines { seq -> for (l in seq) {
                    if (!active) break
                    val j = runCatching { JSONObject(l) }.getOrNull() ?: continue
                    if (j.optString("event") != "message") continue
                    since = j.optString("id").ifEmpty { since }
                    val t = j.optString("topic")
                    val r = rooms.firstOrNull { t == topic(it.id) || t == ptopic(it.id) } ?: continue
                    if (t == ptopic(r.id)) seen(r.id, clean(j.optString("title")).take(20), j.optLong("time") * 1000, j.optString("message"))
                    else add(r.id, listOf(parse(j)))
                    error = null; changed()
                } }
            } catch (e: Exception) { if (active) Thread.sleep(3000) }
        }
    }

    // ---- quem está online: cada ZallOS com a Comunidade aberta avisa a cada minuto ----
    private val presence = HashMap<String, HashMap<String, Pair<Long, String>>>()
    private var beater: Thread? = null
    private fun seen(room: String, who: String, at: Long, msg: String) { if (who.isEmpty()) return
        val ic = msg.substringAfter("|", "").takeIf { PixelIcons.has(it) } ?: "nds"
        synchronized(presence) { val m = presence.getOrPut(room) { HashMap() }; if (at >= (m[who]?.first ?: 0L)) m[who] = at to ic } }

    /** apelidos vistos na sala nos últimos 2,5 min (você sempre aparece) */
    fun online(room: Int): List<Pair<String, String>> {
        val cut = System.currentTimeMillis() - 150_000
        val l = synchronized(presence) { presence[rooms[room].id]?.filter { it.value.first > cut }?.map { it.key to it.value.second } ?: emptyList() }
        return listOf(nick to icon) + l.filter { it.first != nick }.sortedBy { it.first.lowercase() }
    }

    private fun beat(room: Int) = runCatching {
        val body = JSONObject().put("topic", ptopic(rooms[room].id)).put("title", nick).put("message", "online|$icon").toString()
        val c = get(SERVER); c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        c.outputStream.use { it.write(body.toByteArray()) }; c.responseCode
    }

    private fun presenceHistory(room: Int) = runCatching {
        val id = rooms[room].id
        get("$SERVER/${ptopic(id)}/json?poll=1&since=3m").inputStream.bufferedReader().readLines().forEach { l ->
            runCatching { JSONObject(l) }.getOrNull()?.takeIf { it.optString("event") == "message" }?.let { seen(id, clean(it.optString("title")).take(20), it.optLong("time") * 1000, it.optString("message")) } }
        changed()
    }

    /** manda uma mensagem na sala (o servidor devolve o id, que marcamos como sua) */
    fun send(room: Int, nick: String, text: String, done: (String?) -> Unit) = Thread {
        val t = clean(text).take(MAX)
        if (t.isBlank()) { done(null); return@Thread }
        blocked(t)?.let { done(it); return@Thread }
        val r = runCatching {
            val body = JSONObject().put("topic", PREFIX + rooms[room].id).put("title", clean(nick).ifEmpty { "Jogador" }.take(20)).put("message", t).toString()
            val c = URL(SERVER).openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 8000; c.readTimeout = 10000
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8"); c.setRequestProperty("User-Agent", "ZallOS")
            c.outputStream.use { it.write(body.toByteArray()) }
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            synchronized(msgs) { mineIds += j.optString("id") }
            add(rooms[room].id, listOf(parse(j)))
        }
        if (r.isSuccess) changed()
        done(if (r.isSuccess) null else "Não deu para enviar. Confira o Wi‑Fi.")
    }.start()

    /** sem quebras de linha e sem caracteres de controle */
    private fun clean(s: String) = s.replace(Regex("[\\p{Cntrl}&&[^\\n]]"), "").replace('\n', ' ').trim()
}
