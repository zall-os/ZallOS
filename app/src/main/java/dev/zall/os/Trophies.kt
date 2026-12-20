package dev.zall.os

import org.json.JSONArray
import org.json.JSONObject

/**
 * Tela de Conquistas: as últimas conquistas que você ganhou no RetroAchievements e o seu progresso em cada jogo.
 * Usa a Web API do RetroAchievements com a sua chave (a mesma de Opções › Conta).
 */
object Trophies {
    data class Recent(val title: String, val desc: String, val points: Int, val badge: String, val game: String, val gameIcon: String,
                      val console: String, val date: String, val hardcore: Boolean, val gameId: Int)
    data class GameProg(val id: Int, val title: String, val icon: String, val console: String, val total: Int, val got: Int, val gotHc: Int,
                        val last: String, val award: String)
    data class Ach(val title: String, val desc: String, val points: Int, val badge: String, val earned: Boolean, val hardcore: Boolean, val date: String)
    data class Detail(val id: Int, val title: String, val icon: String, val console: String, val list: List<Ach>) {
        val got get() = list.count { it.earned }
        val points get() = list.filter { it.earned }.sumOf { it.points }
        val total get() = list.sumOf { it.points }
    }

    @Volatile var recent: List<Recent>? = null; private set
    @Volatile var games: List<GameProg>? = null; private set
    @Volatile var error: String? = null; private set
    @Volatile var loading = false; private set
    private var loadedAt = 0L
    private val details = HashMap<Int, Detail>()
    private val detailLoading = HashSet<Int>()

    fun refresh(store: Store, force: Boolean = false, done: () -> Unit) {
        if (!Cheevos.connected(store)) { error = "Conecte o RetroAchievements em Opções › Conta"; done(); return }
        if (loading || (!force && System.currentTimeMillis() - loadedAt < 5 * 60_000 && recent != null)) return
        loading = true
        Thread {
            runCatching {
                val u = Cheevos.enc(store.raUser); val y = Cheevos.enc(store.raKey)
                val now = System.currentTimeMillis() / 1000
                val arr = JSONArray(Cheevos.api("API_GetAchievementsEarnedBetween.php?u=$u&f=${now - 365L * 86400}&t=$now&y=$y"))
                recent = (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
                    Recent(o.optString("Title"), o.optString("Description"), o.optInt("Points"), o.optString("BadgeName"), clean(o.optString("GameTitle")),
                        o.optString("GameIcon"), o.optString("ConsoleName"), o.optString("Date"), o.optInt("HardcoreMode") == 1, o.optInt("GameID"))
                }.sortedByDescending { it.date }.take(60)
                val g = JSONObject(Cheevos.api("API_GetUserCompletionProgress.php?u=$u&c=200&y=$y")).optJSONArray("Results") ?: JSONArray()
                games = (0 until g.length()).map { g.getJSONObject(it) }.map { o ->
                    GameProg(o.optInt("GameID"), clean(o.optString("Title")), o.optString("ImageIcon"), o.optString("ConsoleName"), o.optInt("MaxPossible"),
                        o.optInt("NumAwarded"), o.optInt("NumAwardedHardcore"), o.optString("MostRecentAwardedDate"), o.optString("HighestAwardKind"))
                }.filter { it.total > 0 }.sortedByDescending { it.last }
                error = null; loadedAt = System.currentTimeMillis()
            }.onFailure { error = "Não consegui falar com o RetroAchievements (${it.message})" }
            loading = false; done()
        }.start()
    }

    fun detail(store: Store, id: Int, done: () -> Unit): Detail? {
        synchronized(details) { details[id]?.let { return it }; if (!detailLoading.add(id)) return null }
        Thread {
            runCatching {
                val o = JSONObject(Cheevos.api("API_GetGameInfoAndUserProgress.php?g=$id&u=${Cheevos.enc(store.raUser)}&y=${Cheevos.enc(store.raKey)}"))
                val achs = o.optJSONObject("Achievements")
                val list = achs?.keys()?.asSequence()?.map { k -> achs.getJSONObject(k) }?.map { a ->
                    val d = a.optString("DateEarned").takeIf { it.isNotEmpty() && it != "null" } ?: ""
                    val hd = a.optString("DateEarnedHardcore").takeIf { it.isNotEmpty() && it != "null" } ?: ""
                    Ach(a.optString("Title"), a.optString("Description"), a.optInt("Points"), a.optString("BadgeName"), d.isNotEmpty() || hd.isNotEmpty(), hd.isNotEmpty(), maxOf(d, hd)) to a.optInt("DisplayOrder")
                }?.sortedBy { it.second }?.map { it.first }?.toList() ?: emptyList()
                // ganhas primeiro (as mais novas na frente), depois as que faltam
                val sorted = list.filter { it.earned }.sortedByDescending { it.date } + list.filter { !it.earned }
                synchronized(details) { details[id] = Detail(id, clean(o.optString("Title")), o.optString("ImageIcon"), o.optString("ConsoleName"), sorted) }
            }
            synchronized(details) { detailLoading.remove(id) }
            done()
        }.start()
        return null
    }

    /** tira as marcas do RetroAchievements do nome ("~Homebrew~ Claw Express" → "Claw Express") */
    fun clean(t: String) = t.replace(Regex("~[^~]+~\\s*"), "").trim()

    /** "2026-12-19 18:04:27" → "há 3 h" */
    fun ago(date: String): String = runCatching {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        agoMs(f.parse(date)!!.time)
    }.getOrDefault("")

    fun agoMs(t: Long): String { val m = (System.currentTimeMillis() - t) / 60_000
        return when { m < 1 -> "agora"; m < 60 -> "há $m min"; m < 60 * 24 -> "há ${m / 60} h"; m < 60 * 24 * 30 -> "há ${m / 1440} d"; else -> "há ${m / 43200} meses" } }

    fun icon(path: String) = if (path.isEmpty()) null else "https://media.retroachievements.org" + (if (path.startsWith("/")) path else "/$path")
}
