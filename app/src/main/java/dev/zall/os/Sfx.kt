package dev.zall.os

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Efeitos sonoros leves, gerados no próprio app (sem arquivos de áudio): senoides curtas e suaves,
 * com ataque e queda macios para não estalar. Volume baixo.
 */
object Sfx {
    enum class S { MOVE, OK, BACK, BOOT, LAUNCH, ERROR, DONE }

    var enabled = true
    private const val RATE = 22050
    private val tracks = HashMap<S, AudioTrack>()

    /** nota: frequência, início e duração em segundos */
    private data class N(val f: Double, val at: Double, val len: Double, val vol: Double = 1.0)

    private fun notes(s: S) = when (s) {
        S.MOVE -> listOf(N(1046.5, 0.0, .07, .5))                                      // (desenhado à parte em render)
        S.OK -> listOf(N(880.0, 0.0, .07), N(1318.5, .055, .11))                      // "plim"
        S.BACK -> listOf(N(1046.5, 0.0, .06, .8), N(784.0, .05, .09, .8))             // desce
        S.BOOT -> listOf(N(523.3, .0, .22), N(659.3, .11, .22), N(784.0, .22, .24), N(1046.5, .34, .45)) // dó-mi-sol-dó
        S.LAUNCH -> listOf(N(659.3, 0.0, .09), N(880.0, .08, .09), N(1174.7, .16, .2)) // sobe
        S.ERROR -> listOf(N(392.0, 0.0, .1, .7), N(370.0, .1, .14, .7))
        S.DONE -> listOf(N(784.0, 0.0, .08), N(1046.5, .07, .08), N(1568.0, .14, .18, .8))
    }

    private fun render(s: S): ShortArray {
        if (s == S.MOVE) return pop()
        val ns = notes(s)
        val total = ((ns.maxOf { it.at + it.len } + .05) * RATE).toInt()
        val buf = DoubleArray(total)
        for (n in ns) {
            val start = (n.at * RATE).toInt(); val len = (n.len * RATE).toInt()
            for (i in 0 until len) {
                val t = i.toDouble() / RATE
                val env = minOf(1.0, i / (RATE * .006)) * exp(-5.0 * i / len)      // ataque 6 ms, queda suave
                // senoide + um pouco do 2º harmônico: soa como um sininho
                buf[start + i] += (sin(2 * PI * n.f * t) + .18 * sin(4 * PI * n.f * t)) * env * n.vol
            }
        }
        val vol = 0.16 * Short.MAX_VALUE
        return ShortArray(total) { (buf[it].coerceIn(-1.4, 1.4) / 1.4 * vol).toInt().toShort() }
    }

    /** prepara os sons numa thread (leva poucos milissegundos) */
    fun init() = Thread {
        for (s in S.values()) runCatching {
            val pcm = render(s)
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
            t.write(pcm, 0, pcm.size)
            synchronized(tracks) { tracks[s] = t }
        }
    }.start()

    fun play(s: S) {
        if (!enabled) return
        val t = synchronized(tracks) { tracks[s] } ?: return
        runCatching { if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() }
    }

    /**
     * som de passar (sistemas e jogos): um "pop" redondo de marimba — a nota sobe um pouquinho no ataque
     * e cai rápido, com um harmônico de madeira por baixo. Curto, macio e sem estalo.
     */
    private fun pop(): ShortArray {
        val len = .085; val total = ((len + .02) * RATE).toInt(); val buf = DoubleArray(total)
        var ph1 = 0.0; var ph2 = 0.0
        for (i in 0 until total) {
            val t = i.toDouble() / RATE
            val f = 1180.0 + 220.0 * (1 - exp(-t * 160))          // sobe de 1180 para ~1400 Hz nos primeiros ms
            ph1 += 2 * PI * f / RATE; ph2 += 2 * PI * f * 0.5 / RATE
            val env = minOf(1.0, i / (RATE * .003)) * exp(-t * 48)
            buf[i] = (sin(ph1) * .9 + sin(ph2) * .35 * exp(-t * 90) + sin(ph1 * 3.0) * .06) * env
        }
        val vol = 0.17 * Short.MAX_VALUE
        return ShortArray(total) { (buf[it].coerceIn(-1.3, 1.3) / 1.3 * vol).toInt().toShort() }
    }

    // ---------- som de cada sistema: "toc" de madeira + uma nota da escala pentatônica, timbre por família ----------
    private val sysTracks = HashMap<String, AudioTrack>()
    private val order = listOf("nds", "3ds", "gba", "gb", "gbc", "nes", "snes", "n64", "ps1", "psp", "md", "arc", "and", "rec", "fav", "all", "lib", "store", "opt", "free")
    private val penta = doubleArrayOf(523.3, 587.3, 659.3, 784.0, 880.0, 1046.5, 1174.7, 1318.5, 1568.0, 1760.0)

    private fun renderSys(id: String): ShortArray {
        val idx = order.indexOf(id).let { if (it < 0) (id.hashCode() and 0x7fff) % penta.size else it }
        val f = penta[idx % penta.size]
        // família: Nintendo portátil = pluck brilhante; Nintendo de mesa = sino redondo; Sony = suave; o resto = madeira
        val fam = when (id) { "nds", "3ds", "gba", "gb", "gbc" -> 0; "nes", "snes", "n64" -> 1; "ps1", "psp" -> 2; else -> 3 }
        val len = .16; val total = ((len + .04) * RATE).toInt()
        val buf = DoubleArray(total)
        for (i in 0 until total) {
            val t = i.toDouble() / RATE
            // toc: ruído filtrado bem curto (3 ms) com um grave rápido
            val click = if (i < RATE * .012) (sin(2 * PI * 180 * t) * exp(-t * 400)) * .9 else 0.0
            val env = minOf(1.0, i / (RATE * .004)) * exp(-t * (if (fam == 2) 22.0 else 30.0))
            val tone = when (fam) {
                0 -> sin(2 * PI * f * t) + .45 * sin(4 * PI * f * t) + .2 * sin(6 * PI * f * t)       // pluck
                1 -> sin(2 * PI * f * t) + .3 * sin(2 * PI * f * 2.76 * t)                             // sino
                2 -> sin(2 * PI * f * t) + .08 * sin(4 * PI * f * t)                                   // suave
                else -> sin(2 * PI * f * t) + .25 * sin(2 * PI * f * 1.5 * t)                          // madeira
            }
            buf[i] = click + tone * env * .8
        }
        val vol = 0.14 * Short.MAX_VALUE
        return ShortArray(total) { (buf[it].coerceIn(-1.5, 1.5) / 1.5 * vol).toInt().toShort() }
    }

    /** toca o som do sistema [id] (gera na primeira vez) */
    fun sys(id: String) {
        play(S.MOVE); return   // um som só para tudo (pedido): o mesmo "pop" ao passar sistemas e jogos
        @Suppress("UNREACHABLE_CODE")
        if (!enabled) return
        val t = synchronized(sysTracks) { sysTracks.getOrPut(id) {
            val pcm = renderSys(id)
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build().also { it.write(pcm, 0, pcm.size) }
        } }
        runCatching { if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() }
    }

    fun release() = synchronized(tracks) { synchronized(sysTracks) { sysTracks.values.forEach { runCatching { it.release() } }; sysTracks.clear() }; tracks.values.forEach { runCatching { it.release() } }; tracks.clear() }
}
