package dev.zall.os

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.File

/** Procura as ROMs nas pastas de cada sistema e os jogos Android instalados. Roda fora da thread da tela. */
object Scanner {
    private val tags = Regex("""\s*[\(\[][^)\]]*[\)\]]""")

    fun cleanTitle(name: String) = name.replace(tags, "").replace('_', ' ').trim().ifEmpty { name }

    fun scan(ctx: Context, roots: List<File>): Map<String, List<Game>> {
        val out = LinkedHashMap<String, List<Game>>()
        for (s in Catalog.systems) {
            if (s.id == "and") continue
            val found = LinkedHashMap<String, Game>()
            for (root in roots) for (folder in s.folders) {
                val dir = File(root, folder)
                if (s.id == "ps1" && dir.isDirectory) runCatching { Disc.fixFolder(dir) }
                val files = dir.listFiles() ?: continue
                val listed = if (s.id == "ps1") files.filter { it.extension.equals("m3u", true) }
                    .flatMap { m -> runCatching { m.readLines().map { it.trim().lowercase() } }.getOrDefault(emptyList()) }.toSet() else emptySet()
                for (f in files) {
                    // jogo montado pelo kit do Pocket Native: pasta <title id> com game.3ds dentro
                    if (s.id == "3ds" && f.isDirectory && File(f, "game.3ds").isFile) {
                        val name = runCatching { File(f, "name.txt").readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: f.name
                        found.putIfAbsent(f.absolutePath.lowercase(), Game(cleanTitle(name), File(f, "game.3ds").absolutePath, s.id))
                        continue
                    }
                    if (!f.isFile || f.name.startsWith(".")) continue
                    if (f.extension.lowercase() !in s.exts) continue
                    // .cue/.bin: mostra só o .cue (ou .m3u) para não repetir o jogo
                    // disco que já está numa lista .m3u: mostra só a lista
                    if (s.id == "ps1" && !f.extension.equals("m3u", true) && listed.contains(f.name.lowercase())) continue
                    if (s.id == "ps1" && f.extension.equals("bin", true)) {
                        // .bin sozinho (sem .cue e sem lista .m3u na pasta) também aparece; o .cue é criado ao abrir
                        val hasCue = File(f.parentFile, f.nameWithoutExtension + ".cue").isFile
                        val hasList = files.any { it.extension.equals("m3u", true) || it.extension.equals("cue", true) }
                        if (hasCue || hasList) continue
                    }
                    found.putIfAbsent(f.absolutePath.lowercase(), Game(cleanTitle(f.nameWithoutExtension), f.absolutePath, s.id))
                }
            }
            if (found.isNotEmpty()) out[s.id] = found.values.sortedBy { it.title.lowercase() }
        }
        val android = androidGames(ctx)
        if (android.isNotEmpty()) out["and"] = android
        return out
    }

    /** Apps marcados como jogo pelo próprio Android, tirando os emuladores. */
    private fun androidGames(ctx: Context): List<Game> {
        val pm = ctx.packageManager
        val emuPkgs = Catalog.emus.values.flatMap { it.packages }.toSet()
        return pm.getInstalledApplications(0)
            .filter { it.category == ApplicationInfo.CATEGORY_GAME && it.packageName !in emuPkgs && pm.getLaunchIntentForPackage(it.packageName) != null }
            .map { Game(pm.getApplicationLabel(it).toString(), "", "and", it.packageName) }
            .sortedBy { it.title.lowercase() }
    }
}
