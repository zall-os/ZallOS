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
        S.MOVE -> listOf(N(1318.5, 0.0, .045, .35))                                   // tique bem curto
        S.OK -> listOf(N(880.0, 0.0, .07), N(1318.5, .055, .11))                      // "plim"
        S.BACK -> listOf(N(1046.5, 0.0, .06, .8), N(784.0, .05, .09, .8))             // desce
        S.BOOT -> listOf(N(523.3, .0, .22), N(659.3, .11, .22), N(784.0, .22, .24), N(1046.5, .34, .45)) // dó-mi-sol-dó
        S.LAUNCH -> listOf(N(659.3, 0.0, .09), N(880.0, .08, .09), N(1174.7, .16, .2)) // sobe
        S.ERROR -> listOf(N(392.0, 0.0, .1, .7), N(370.0, .1, .14, .7))
        S.DONE -> listOf(N(784.0, 0.0, .08), N(1046.5, .07, .08), N(1568.0, .14, .18, .8))
    }

    private fun render(s: S): ShortArray {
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

    fun release() = synchronized(tracks) { tracks.values.forEach { runCatching { it.release() } }; tracks.clear() }
}
