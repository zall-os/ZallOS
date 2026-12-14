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

    private val DISC = Regex("""\s*\((Disc|Disco|CD)\s*(\d+)[^)]*\)""", RegexOption.IGNORE_CASE)

    /** lista .m3u boa: texto, e cada linha aponta para um arquivo que existe */
    private fun validList(m: File): Boolean = runCatching {
        val bytes = m.readBytes()
        if (bytes.isEmpty() || bytes.any { it == 0.toByte() } || (bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte())) return false
        val lines = String(bytes).lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        lines.isNotEmpty() && lines.all { File(m.parentFile, it).isFile || File(it).isFile }
    }.getOrDefault(false)

    /**
     * Arruma a pasta de PS1 sozinho (roda ao procurar os jogos):
     * - .bin sem .cue ganha um .cue
     * - jogo de vários discos ("(Disc 1)", "(Disc 2)"…) ganha uma lista .m3u (uma entrada só no ZallOS)
     * - .m3u quebrada (imagem, vazia, ou apontando para arquivos que não existem) é refeita; a velha fica como .m3u.bak
     */
    fun fixFolder(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") } ?: return
        // 1) .cue para cada .bin solto (se nenhum .cue da pasta já cita esse .bin)
        val cues = files.filter { it.extension.equals("cue", true) }
        val cited = cues.flatMap { c -> runCatching { Regex("FILE\\s+\"([^\"]+)\"").findAll(c.readText()).map { it.groupValues[1].lowercase() }.toList() }.getOrDefault(emptyList()) }.toSet()
        for (b in files.filter { it.extension.equals("bin", true) }) {
            if (b.name.lowercase() in cited || File(dir, b.nameWithoutExtension + ".cue").isFile) continue
            if (b.length() % 2352 != 0L) continue   // não parece disco de PS1 (pode ser a faixa de áudio de outro .cue)
            runCatching { cueFor(b) }
        }
        // 2) agrupa os discos de cada jogo
        val discs = (dir.listFiles() ?: return).filter { it.isFile && (it.extension.equals("cue", true) || it.extension.equals("chd", true) || it.extension.equals("pbp", true)) }
        val groups = discs.mapNotNull { f -> DISC.find(f.nameWithoutExtension)?.let { m -> Triple(f.nameWithoutExtension.replace(DISC, "").trim(), m.groupValues[2].toInt(), f) } }
            .groupBy { it.first }.filterValues { it.size > 1 }
        for ((game, list) in groups) {
            val m3u = File(dir, "$game.m3u")
            if (m3u.isFile && validList(m3u)) continue
            if (m3u.isFile) runCatching { val bak = File(m3u.path + ".bak"); if (!bak.exists()) m3u.renameTo(bak) else m3u.delete() }
            runCatching { m3u.writeText(list.sortedBy { it.second }.joinToString("\n") { it.third.name } + "\n") }
        }
        // 3) outras .m3u quebradas: refaz com os discos do mesmo nome, se houver
        for (m in (dir.listFiles() ?: return).filter { it.extension.equals("m3u", true) }) {
            if (validList(m)) continue
            val base = m.nameWithoutExtension
            val mine = discs.filter { it.nameWithoutExtension.replace(DISC, "").trim().equals(base, true) }
                .sortedBy { DISC.find(it.nameWithoutExtension)?.groupValues?.get(2)?.toIntOrNull() ?: 0 }
            runCatching {
                val bak = File(m.path + ".bak"); if (!bak.exists()) m.renameTo(bak) else m.delete()
                if (mine.isNotEmpty()) File(dir, m.name).writeText(mine.joinToString("\n") { it.name } + "\n")
            }
        }
    }
}
