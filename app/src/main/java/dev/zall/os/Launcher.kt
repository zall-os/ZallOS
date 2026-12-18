package dev.zall.os

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Abre o jogo no emulador escolhido para o sistema. Devolve uma mensagem de erro ou null. */
object Launcher {

    var appCtx: Context? = null
    /** emulador do sistema: o escolhido; senão o primeiro da lista que está instalado; senão o primeiro da lista */
    private val emuMemo = HashMap<String, Pair<Long, Emu?>>(); private var emuRev = -1
    /** guardado por 5 s: conferir o que está instalado consulta o sistema, caro demais para cada quadro */
    fun emuFor(store: Store, sys: Sys): Emu? {
        if (emuRev != store.rev) { emuRev = store.rev; emuMemo.clear() }
        emuMemo[sys.id]?.let { if (System.currentTimeMillis() - it.first < 5000) return it.second }
        return emuForRaw(store, sys).also { emuMemo[sys.id] = System.currentTimeMillis() to it }
    }
    fun forgetEmu() = emuMemo.clear()
    private fun emuForRaw(store: Store, sys: Sys): Emu? {
        store.emuFor(sys.id)?.let { Catalog.emus[it] }?.let { return it }
        val list = sys.emus.mapNotNull { Catalog.emus[it] }
        val ctx = appCtx ?: return list.firstOrNull()
        return list.firstOrNull { runCatching { resolvePackage(ctx, it, store) != null }.getOrDefault(false) } ?: list.firstOrNull()
    }

    fun installed(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    /** Pacote do emulador: o primeiro instalado da lista, ou um app cujo nome contenha "label". */
    fun resolvePackage(ctx: Context, e: Emu, store: Store): String? {
        store.pkg(e.id)?.takeIf { installed(ctx, it) }?.let { return it }
        e.packages.firstOrNull { installed(ctx, it) }?.let { return it }
        val label = e.label ?: return null
        val pm = ctx.packageManager
        return pm.getInstalledApplications(0).firstOrNull {
            pm.getApplicationLabel(it).toString().contains(label, ignoreCase = true) && pm.getLaunchIntentForPackage(it.packageName) != null
        }?.packageName
    }

    fun launch(ctx: Context, g: Game, store: Store, displayId: Int? = null): String? {
        if (g.pkg != null) {
            val i = ctx.packageManager.getLaunchIntentForPackage(g.pkg) ?: return "Não achei o app ${g.title}"
            start(ctx, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), displayId); store.markLaunch(g.key); return null
        }
        // jogo Android da pasta android/ ainda não instalado: instala o .apk (o Android pede confirmação)
        if (g.sys == "and" && g.path.endsWith(".apk", true)) { Installer.installFile(ctx, java.io.File(g.path), g.title); return "Instalando ${g.title}… depois é só abrir de novo" }
        val sys = Catalog.sys(g.sys) ?: return "Sistema desconhecido"
        val e = emuFor(store, sys) ?: return "Nenhum emulador configurado para ${sys.name}"
        val pkg = resolvePackage(ctx, e, store) ?: return "Instale o ${e.name} em Opções › Instalar emuladores"
        // PS1 só com .bin (sem .cue): cria o .cue de cada disco e aponta a lista .m3u para eles
        if (g.sys == "ps1") runCatching { Disc.prepare(g.path)?.let { return launch(ctx, g.copy(path = it), store, displayId) } }
        val romUri = RomProvider.uri(g.path)
        fun fill(t: String) = t.replace("{romName}", java.io.File(g.path).name).replace("{rom}", g.path).replace("{romUri}", romUri.toString())
            .replace("{pkg}", pkg).replace("{core}", e.core.orEmpty())

        // Pocket Native: abre o jogo já montado (pasta games/<title id> dele). Jogo .3ds ainda não montado: abre o app
        if (e.id == "pocketnative") {
            val id = titleId(g.path)
            if (id != null) {
                // o Pocket Native guarda os jogos no armazenamento com mais espaço livre (interno ou cartão)
                val vols = ctx.getExternalFilesDirs(null).filterNotNull().sortedByDescending { it.usableSpace }
                val base = vols.firstOrNull()?.path?.replace(ctx.packageName, pkg) ?: "/storage/emulated/0/Android/data/$pkg/files"
                val dir = "$base/games/$id"
                val pi = Intent("io.github.pocketnative.PLAY").setClassName(pkg, "io.github.pocketnative.Launcher").putExtra("game", dir)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                start(ctx, pi, displayId); store.markLaunch(g.key); return null
            }
        }
        val i: Intent
        if (e.activity == null && e.action == null && e.data == null) {
            // só abre o app (ex.: Pocket Native, que tem a própria lista de jogos)
            i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return "Não consegui abrir o ${e.name}"
        } else {
            i = Intent()
            e.action?.let { i.action = if (it == "VIEW") Intent.ACTION_VIEW else it }
            if (e.activity != null) i.setClassName(pkg, e.activity) else i.setPackage(pkg)
            e.data?.let { i.setDataAndType(Uri.parse(fill(it)), "application/octet-stream") }
            e.extras.forEach { (k, v) -> i.putExtra(k, fill(v)) }
        }
        // RetroArch: usa a configuração do ZallOS (botões no padrão Nintendo, comandos de rede para os saves)
        if (e.core != null && store.raManaged) RaConfig.prepare(store)?.let { i.putExtra("CONFIGFILE", it) }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if ("clear_task" in e.flags) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if ("clear_top" in e.flags) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        ctx.grantUriPermission(pkg, romUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

        return try {
            start(ctx, i, displayId); store.markLaunch(g.key); null
        } catch (x: ActivityNotFoundException) {
            "O ${e.name} não aceitou o jogo (${x.message}). Ajuste em /sdcard/ZallOS/emulators.json"
        } catch (x: SecurityException) {
            "O ${e.name} recusou o pedido: ${x.message}"
        }
    }


    /** abre na tela pedida (jogo de uma tela vai para a de cima) */
    private fun start(ctx: Context, i: Intent, displayId: Int?) {
        if (displayId == null) { ctx.startActivity(i); return }
        i.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        val opts = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
        // tela de espera por baixo do emulador: quando ele fecha, o ZallOS fica sabendo na hora
        runCatching { ctx.startActivity(Intent(ctx, TopHolder::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION), opts) }
        try { ctx.startActivity(i, opts) } catch (t: Throwable) { TopHolder.close(); throw t }
    }

    /** title id de um .3ds/.cci (cabeçalho NCSD), como o Pocket Native nomeia a pasta do jogo montado */
    fun titleId(path: String): String? = runCatching {
        java.io.RandomAccessFile(path, "r").use { f ->
            val h = ByteArray(0x110); f.readFully(h)
            if (String(h, 0x100, 4, Charsets.US_ASCII) != "NCSD") return null
            var id = 0L; for (k in 7 downTo 0) id = (id shl 8) or (h[0x108 + k].toLong() and 0xFF)
            "%016X".format(id)
        }
    }.getOrNull()
}
