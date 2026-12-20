package dev.zall.os

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.File

/** Procura as ROMs nas pastas de cada sistema e os jogos Android instalados. Roda fora da thread da tela. */
object Scanner {
    private val tags = Regex("""\s*[\(\[][^)\]]*[\)\]]""")

    private val hexId = Regex("[0-9A-Fa-f]{16}")

    /**
     * Nome do jogo de 3DS lido de dentro do .3ds (o ícone "SMDH" do jogo guarda o nome em vários idiomas).
     * Funciona com jogo decriptado. Guardado numa lista do ZallOS para não ler o arquivo de novo.
     */
    fun name3ds(ctx: Context, f: File): String? {
        val memo = File(ctx.filesDir, "3ds-names.properties")
        val props = java.util.Properties().apply { runCatching { memo.inputStream().use { load(it) } } }
        val key = f.absolutePath + "|" + f.length()
        props.getProperty(key)?.let { return it.ifEmpty { null } }
        val name = runCatching { readSmdhName(f) }.getOrNull()
        props.setProperty(key, name ?: "")
        runCatching { memo.outputStream().use { props.store(it, null) } }
        return name
    }

    private fun readSmdhName(file: File): String? = java.io.RandomAccessFile(file, "r").use { f ->
        fun u32(b: ByteArray, o: Int) = (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)
        val h = ByteArray(0x200); f.seek(0); f.readFully(h)
        // .3ds (NCSD): a primeira partição é o jogo (NCCH). Um .cxi já começa no NCCH.
        val ncch = when {
            String(h, 0x100, 4, Charsets.US_ASCII) == "NCSD" -> u32(h, 0x120) * 0x200
            String(h, 0x100, 4, Charsets.US_ASCII) == "NCCH" -> 0L
            else -> return null
        }
        val n = ByteArray(0x200); f.seek(ncch); f.readFully(n)
        if (String(n, 0x100, 4, Charsets.US_ASCII) != "NCCH") return null
        val exefs = ncch + u32(n, 0x1A0) * 0x200
        if (u32(n, 0x1A0) == 0L) return null
        val e = ByteArray(0x200); f.seek(exefs); f.readFully(e)
        for (i in 0 until 10) {
            val nm = String(e, i * 16, 8, Charsets.US_ASCII).trimEnd('\u0000')
            if (nm != "icon") continue
            val smdh = ByteArray(0x2040); f.seek(exefs + 0x200 + u32(e, i * 16 + 8)); f.readFully(smdh)
            if (String(smdh, 0, 4, Charsets.US_ASCII) != "SMDH") return null   // criptografado
            fun title(lang: Int, long: Boolean): String {
                val o = 8 + lang * 0x200 + if (long) 0x80 else 0
                return String(smdh, o, if (long) 0x100 else 0x80, Charsets.UTF_16LE).substringBefore('\u0000').replace('\n', ' ').trim()
            }
            // português (9), inglês (1), depois o primeiro que tiver
            for (lang in intArrayOf(9, 1) + (0 until 12).toList().toIntArray()) {
                val t = title(lang, false).ifEmpty { title(lang, true) }
                if (t.isNotEmpty()) return t
            }
        }
        null
    }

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
                        val name = runCatching { File(f, "name.txt").readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
                            ?: name3ds(ctx, File(f, "game.3ds")) ?: f.name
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
                    // 3DS com nome de arquivo que é só o número do jogo (0004000000...): usa o nome gravado dentro do jogo
                    val title = if (s.id == "3ds" && hexId.matches(f.nameWithoutExtension)) name3ds(ctx, f) ?: f.nameWithoutExtension else f.nameWithoutExtension
                    found.putIfAbsent(f.absolutePath.lowercase(), Game(cleanTitle(title), f.absolutePath, s.id))
                }
            }
            if (found.isNotEmpty()) out[s.id] = found.values.sortedBy { it.title.lowercase() }
        }
        val android = androidGames(ctx, roots)
        if (android.isNotEmpty()) out["and"] = android
        return out
    }

    /**
     * Jogos Android, numa pasta própria: apps marcados como jogo pelo Android (pelo jeito novo ou antigo),
     * mais os .apk da pasta android/ do cartão (instalados abrem direto; não instalados, instalam ao abrir).
     */
    @Suppress("DEPRECATION")
    /** emulador (ou ferramenta de emulador) instalado que não está no catálogo: vai para Opções › Emuladores, não para Jogos Android */
    private val EMU_RX = Regex("(?i)emu|retroarch|ppsspp|dolphin|citra|azahar|lime3ds|drastic|melonds|seedless|yuzu|eden|sudachi|citron|skyline|ryujinx|strato|duckstation|aethersx2|nethersx2|pcsx|mupen|lemuroid|mgba|flycast|redream|reicast|winlator|gamehub|mobox|mame|fbneo|snes9x|vita3k|cemu|xenia|pizzaboy|myboy|johngba|nostalgia|epsxe|fpse|ppsspp|daijisho|es-de|esde|beacon|pegasus")
    fun isEmuApp(pkg: String, label: String) = EMU_RX.containsMatchIn(pkg) || EMU_RX.containsMatchIn(label.replace(" ", ""))

    /** emuladores instalados que o ZallOS não conhece (aparecem em Opções › Emuladores, com desinstalar) */
    fun extraEmus(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val known = Catalog.emus.values.flatMap { it.packages }.toSet() + ctx.packageName + Ports.allPkgs(ctx)
        return pm.getInstalledApplications(0).asSequence()
            .filter { it.packageName !in known && (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && pm.getLaunchIntentForPackage(it.packageName) != null }
            .map { it.packageName to pm.getApplicationLabel(it).toString() }
            .filter { (p, l) -> isEmuApp(p, l) }.sortedBy { it.second.lowercase() }.toList()
    }

    private fun androidGames(ctx: Context, roots: List<File>): List<Game> {
        val pm = ctx.packageManager
        val emuPkgs = Catalog.emus.values.flatMap { it.packages }.toSet() + ctx.packageName
        val out = LinkedHashMap<String, Game>()
        val storePkgs = Ports.allPkgs(ctx)
        for (a in pm.getInstalledApplications(0)) {
            val game = a.category == ApplicationInfo.CATEGORY_GAME || (a.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            if ((game || a.packageName in storePkgs) && a.packageName !in emuPkgs && pm.getLaunchIntentForPackage(a.packageName) != null) {
                val label = pm.getApplicationLabel(a).toString()
                if (a.packageName !in storePkgs && isEmuApp(a.packageName, label)) continue   // emulador: fica só em Opções
                out[a.packageName] = Game(label, "", "and", a.packageName)
            }
        }
        for (root in roots) for (folder in listOf("android", "Android Games", "apk", "APK", "apps")) {
            val files = File(root, folder).takeIf { it.isDirectory && !(folder == "android" && File(it, "data").isDirectory) }?.listFiles() ?: continue
            for (f in files) {
                if (!f.isFile || !f.extension.equals("apk", true)) continue
                val info = runCatching { pm.getPackageArchiveInfo(f.absolutePath, 0) }.getOrNull() ?: continue
                val pkg = info.packageName
                if (pkg in out || pkg in emuPkgs) continue
                if (pkg !in storePkgs && isEmuApp(pkg, f.nameWithoutExtension)) continue
                val installed = pm.getLaunchIntentForPackage(pkg) != null
                val label = runCatching { pm.getApplicationInfo(pkg, 0).let { pm.getApplicationLabel(it).toString() } }.getOrNull()
                    ?: runCatching { info.applicationInfo?.let { ai -> ai.sourceDir = f.absolutePath; ai.publicSourceDir = f.absolutePath; pm.getApplicationLabel(ai).toString() } }.getOrNull()
                    ?: cleanTitle(f.nameWithoutExtension)
                out[pkg] = if (installed) Game(label, "", "and", pkg) else Game("$label (instalar)", f.absolutePath, "and")
            }
        }
        return out.values.sortedBy { it.title.lowercase() }
    }
}
