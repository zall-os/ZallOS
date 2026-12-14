package dev.zall.os

import java.io.File

/** Discos de PS1 que vieram só com .bin: os emuladores precisam do .cue que descreve a trilha. */
object Disc {
    private fun cueFor(bin: File): File {
        val cue = File(bin.parentFile, bin.nameWithoutExtension + ".cue")
        if (!cue.isFile) cue.writeText("FILE \"${bin.name}\" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n")
        return cue
    }

    /** devolve o caminho novo para abrir (ou null se não precisa mudar nada) */
    fun prepare(path: String): String? {
        val f = File(path)
        when (f.extension.lowercase()) {
            "bin" -> return cueFor(f).path
            "m3u" -> {
                val lines = f.readLines()
                var changed = false
                val out = lines.map { l ->
                    val t = l.trim()
                    if (t.isEmpty() || t.startsWith("#") || !t.endsWith(".bin", true)) return@map l
                    val bin = File(f.parentFile, t).takeIf { it.isFile } ?: File(t).takeIf { it.isFile } ?: return@map l
                    changed = true; cueFor(bin).name
                }
                if (!changed) return null
                val bak = File(f.path + ".bak"); if (!bak.exists()) f.copyTo(bak)
                f.writeText(out.joinToString("\n") + "\n")
                return null   // mesma lista, agora com os .cue
            }
        }
        return null
    }
}
