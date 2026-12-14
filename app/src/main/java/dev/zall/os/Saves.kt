package dev.zall.os

import android.content.Context
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Saves do RetroArch por slot, com fotinho: salva/carrega com SAVE_STATE_SLOT / LOAD_STATE_SLOT (comandos de rede),
 * acha os arquivos .stateN e guarda uma foto da tela para cada slot (a miniatura do próprio RetroArch, ou um SCREENSHOT).
 */
object Saves {
    data class Slot(val n: Int, val state: File?, val thumb: File?, val time: Long)

    @Volatile private var stateDir: String? = null
    @Volatile private var shotDir: String? = null
    /** caminho do slot 0 que o RetroArch respondeu, por jogo (o resto deriva dele) */
    private val known = HashMap<String, String>()

    /** manda e espera a resposta (null = sem resposta). Bloqueia: chamar fora da thread da tela */
    private fun ask(cmd: String, timeout: Int = 1500): String? = runCatching {
        DatagramSocket().use { s ->
            s.soTimeout = timeout
            val b = cmd.toByteArray(); s.send(DatagramPacket(b, b.size, InetAddress.getLoopbackAddress(), 55355))
            val r = DatagramPacket(ByteArray(4096), 4096); s.receive(r); String(r.data, 0, r.length).trim()
        }
    }.getOrNull()

    private fun param(name: String): String? = ask("GET_CONFIG_PARAM $name")?.split(' ', limit = 3)?.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() && it != "unsupported" && it != "default" }

    private fun dirs() {
        if (stateDir == null) stateDir = param("savestate_directory")
        if (shotDir == null) shotDir = param("screenshot_directory")
    }

    private fun suffix(n: Int) = if (n == 0) ".state" else ".state$n"
    private fun base(g: Game) = File(g.path).nameWithoutExtension

    /** arquivo do slot n: pelo caminho que o RetroArch já respondeu, ou procurando na pasta de saves e na da ROM */
    private fun stateFile(g: Game, n: Int): File? {
        known[g.key]?.let { p0 -> return File(p0.removeSuffix(".state") + suffix(n)) }
        val name = base(g) + suffix(n)
        val roots = listOfNotNull(stateDir?.let(::File), File(g.path).parentFile)
        for (r in roots) {
            File(r, name).takeIf { it.isFile }?.let { return it }
            r.listFiles()?.filter { it.isDirectory }?.forEach { d -> File(d, name).takeIf { it.isFile }?.let { return it } }
        }
        return null
    }

    private fun ownThumb(ctx: Context, g: Game, n: Int) = File(File(ctx.filesDir, "slots").apply { mkdirs() }, "${g.key.hashCode()}-$n.png")

    fun list(ctx: Context, g: Game, count: Int): List<Slot> {
        dirs()
        return (1..count).map { n ->
            val st = stateFile(g, n)?.takeIf { it.isFile }
            val own = ownThumb(ctx, g, n).takeIf { it.isFile }
            val ra = st?.let { File(it.path + ".png") }?.takeIf { it.isFile }
            Slot(n, st, own ?: ra, st?.lastModified() ?: 0L)
        }
    }

    /** devolve a mensagem para mostrar */
    fun save(ctx: Context, g: Game, n: Int): String {
        dirs()
        val t0 = System.currentTimeMillis()
        val reply = ask("SAVE_STATE_SLOT $n", 5000)
        Regex("\"([^\"]+\\.state\\d*)\"").find(reply ?: "")?.groupValues?.get(1)?.let { p -> known[g.key] = p.replace(Regex("\\.state\\d*$"), ".state") }
        if (reply != null && reply.contains("error", true)) return "O RetroArch não salvou: ${reply.substringAfter(' ').take(80)}"
        // espera o arquivo aparecer
        var st: File? = null
        repeat(12) { st = stateFile(g, n)?.takeIf { it.isFile && it.lastModified() >= t0 - 2000 }; if (st != null) return@repeat; Thread.sleep(250) }
        if (st == null && reply == null) return "Sem resposta do RetroArch · atualize o RetroArch (Opções › Emuladores) e ligue os comandos de rede"
        // fotinho: a miniatura do RetroArch, se ele gravou; senão uma captura de tela
        val own = ownThumb(ctx, g, n)
        val raPng = st?.let { File(it.path + ".png") }
        Thread.sleep(400)
        if (raPng != null && raPng.isFile && raPng.lastModified() >= t0 - 2000) runCatching { raPng.copyTo(own, true) }
        else shot(g, t0)?.let { runCatching { it.copyTo(own, true) } }
        return "Salvo no slot $n ✓"
    }

    private fun shot(g: Game, t0: Long): File? {
        ask("SCREENSHOT", 800)
        val dirs = listOfNotNull(shotDir?.let(::File), File(g.path).parentFile)
        repeat(10) {
            Thread.sleep(250)
            dirs.asSequence().flatMap { d -> (d.listFiles()?.asSequence() ?: emptySequence()) + (d.listFiles()?.filter { it.isDirectory }?.asSequence()?.flatMap { it.listFiles()?.asSequence() ?: emptySequence() } ?: emptySequence()) }
                .filter { it.isFile && it.extension.equals("png", true) && it.lastModified() >= t0 - 1000 }
                .maxByOrNull { it.lastModified() }?.let { return it }
        }
        return null
    }

    fun load(g: Game, n: Int): String {
        val reply = ask("LOAD_STATE_SLOT $n", 5000)
        return when {
            reply == null -> "Carregando o slot $n…"
            reply.contains("error", true) -> "Não carregou: ${reply.substringAfter(' ').take(80)}"
            else -> "Slot $n carregado ✓"
        }
    }
}
