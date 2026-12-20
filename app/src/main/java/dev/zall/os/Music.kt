package dev.zall.os

import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File

/** música tema do jogo escolhido no Hub: toca o arquivo que você colocou em media/<sistema>/music/<nome da ROM>.mp3 (ou .ogg/.m4a) */
object Music {
    private var player: MediaPlayer? = null
    private var current: String? = null
    private var pending: String? = null
    private val h = Handler(Looper.getMainLooper())
    private val start = Runnable { play(pending) }

    fun fileFor(g: Game): File? {
        if (g.pkg != null) return null
        val dir = File(Scraper.dir(g.sys), "music")
        return listOf("mp3", "ogg", "m4a", "opus", "flac").map { File(dir, "${g.fileStem}.$it") }.firstOrNull { it.exists() }
    }

    /** pede a música (null = silêncio); só começa depois de 800 ms parado no jogo, para não tocar pedaços ao passar */
    fun want(path: String?) {
        if (path == current && path != null) { h.removeCallbacks(start); pending = path; return }
        if (path == pending) return
        pending = path; h.removeCallbacks(start)
        if (path == null) { stop(); return }
        if (current != null) stop()
        h.postDelayed(start, 800)
    }

    val playing get() = current != null && !isMenu(current)

    private fun play(path: String?) {
        stop(); path ?: return
        runCatching {
            val menu = isMenu(path)
            player = MediaPlayer().apply {
                setDataSource(path); isLooping = !menu; setVolume(if (menu) 0.34f else 0.55f, if (menu) 0.34f else 0.55f)
                // tema do ZallOS: quando uma versão acaba, entra a próxima (Loja → Café → Loja …)
                if (menu) setOnCompletionListener { val ps = menuPaths ?: return@setOnCompletionListener; verIdx = (verIdx + 1) % ps.size; val nx = ps[verIdx]; pending = nx; play(nx) }
                prepare(); start() }
            current = path
        }.onFailure { stop() }
    }

    fun stop() {
        h.removeCallbacks(start)
        runCatching { player?.stop() }; runCatching { player?.release() }
        player = null; current = null
    }

    fun release() { pending = null; stop() }

    // ---------------- música do ZallOS: 2 versões do tema, feitas por nós (assets/music), que se revezam ----------------
    private val VERSIONS = listOf("loja", "cafe")
    private var menuPaths: List<String>? = null
    private var verIdx = -1
    private fun isMenu(p: String?) = p != null && menuPaths?.contains(p) == true
    /** nome da versão tocando agora (para mostrar na tela, se quiser) */
    val menuVersion get() = VERSIONS.getOrNull(verIdx)

    /** caminho da versão do tema que deve tocar agora; começa pela que combina com a hora do dia */
    fun menu(ctx: android.content.Context): String? {
        val ps = menuPaths ?: VERSIONS.mapNotNull { v ->
            val f = File(ctx.filesDir, "tema_${v}_v1.ogg")
            if (!f.exists() || f.length() < 1000) runCatching { ctx.assets.open("music/tema-$v.ogg").use { i -> f.outputStream().use { o -> i.copyTo(o) } } }
            f.takeIf { it.exists() && it.length() > 1000 }?.path
        }.also { if (it.isNotEmpty()) { menuPaths = it; listOf("zallos_theme_v1.wav", "zallos_theme_v2.wav").forEach { n -> File(ctx.filesDir, n).delete() } } }
        if (ps.isEmpty()) return null
        if (verIdx < 0) verIdx = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) { in 6..17 -> 0; else -> 1 } % ps.size
        return ps[verIdx]
    }

    private fun compose(): ByteArray {
        val sr = 22050; val bpm = 76.0; val e8 = 60.0 / bpm / 2           // duração de uma colcheia
        val bars = 16; val n = (bars * 8 * e8 * sr).toInt()
        val mix = FloatArray(n)
        fun hz(m: Int) = 440.0 * Math.pow(2.0, (m - 69) / 12.0)
        fun note(m: Int, at: Double, len: Double, vol: Float, kind: Int) {
            if (m < 0) return
            val f = hz(m); val s0 = (at * sr).toInt(); val ln = (len * sr).toInt()
            for (i in 0 until ln) { val k = s0 + i; if (k >= n) break
                val t = i.toDouble() / sr
                val vib = if (kind == 0 && t > 0.15) 1 + 0.004 * Math.sin(2 * Math.PI * 5.5 * t) else 1.0
                val ph = (f * vib * t) % 1.0
                val w = when (kind) {
                    0 -> if (ph < 0.25) 1.0 else -1.0                       // pulso 25% (melodia)
                    1 -> 4 * Math.abs(ph - 0.5) - 1                          // triângulo (baixo)
                    else -> if (ph < 0.125) 1.0 else -1.0                    // pulso fino (arpejo)
                }
                val atk = minOf(1.0, t / 0.006); val rel = minOf(1.0, (len - t) / (len * 0.25 + 1e-4))
                val dec = if (kind == 1) 1.0 else 0.55 + 0.45 * Math.exp(-t * 5)
                mix[k] += (w * atk * rel * dec * vol).toFloat()
            }
        }
        val chords = listOf(intArrayOf(48, 60, 64, 67), intArrayOf(45, 57, 60, 64), intArrayOf(41, 53, 57, 60), intArrayOf(43, 55, 59, 62))
        val a = listOf(76 to 2, 79 to 2, 81 to 2, 79 to 2, 76 to 4, 72 to 4, 74 to 2, 76 to 2, 72 to 2, 69 to 2, 72 to 6, -1 to 2,
            69 to 2, 72 to 2, 74 to 2, 76 to 2, 79 to 4, 76 to 4, 74 to 2, 76 to 2, 74 to 2, 71 to 2, 74 to 6, -1 to 2)
        val b = listOf(79 to 2, 81 to 2, 84 to 2, 81 to 2, 79 to 4, 76 to 4) + a.subList(6, 18) + listOf(74 to 2, 72 to 2, 71 to 2, 67 to 2, 72 to 6, -1 to 2)
        var t = 0.0
        for ((m, l) in a + b) { note(m, t, l * e8 * 0.95, 0.16f, 0); t += l * e8 }
        for (bar in 0 until bars) {
            val ch = chords[(bar / 2) % 4]; val bt = bar * 8 * e8
            note(ch[0], bt, 3.6 * e8, 0.24f, 1); note(ch[0] + 7, bt + 4 * e8, 3.6 * e8, 0.2f, 1)
            for (i in 0 until 8) note(ch[1 + i % 3] + 12, bt + i * e8, e8 * 0.6, 0.045f, 2)
        }
        // eco suave e um passa-baixa simples para ficar macio
        val d = (3 * e8 * sr).toInt()
        for (i in d until n) mix[i] += mix[i - d] * 0.22f
        var lp = 0f
        val pcm = ByteArray(n * 2)
        for (i in 0 until n) { lp += (mix[i] - lp) * 0.35f; val v = (lp.coerceIn(-1f, 1f) * 32767 * 0.8f).toInt()
            pcm[i * 2] = (v and 0xFF).toByte(); pcm[i * 2 + 1] = (v shr 8 and 0xFF).toByte() }
        val hd = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        hd.put("RIFF".toByteArray()); hd.putInt(36 + pcm.size); hd.put("WAVE".toByteArray()); hd.put("fmt ".toByteArray())
        hd.putInt(16); hd.putShort(1); hd.putShort(1); hd.putInt(sr); hd.putInt(sr * 2); hd.putShort(2); hd.putShort(16)
        hd.put("data".toByteArray()); hd.putInt(pcm.size)
        return hd.array() + pcm
    }
}
