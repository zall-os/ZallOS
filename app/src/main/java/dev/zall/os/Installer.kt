package dev.zall.os

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Baixa os emuladores dos lugares oficiais (GitHub do projeto, buildbot do RetroArch, site do PPSSPP)
 * e pede ao Android para instalar. O Android sempre mostra a confirmação de instalação ao usuário.
 */
object Installer {
    private const val ACTION = "dev.zall.os.INSTALL_DONE"

    /** Emuladores que dá para baixar, sem repetir o RetroArch para cada core. */
    fun installable(): List<Emu> = Catalog.emus.values.filter { it.install != null && !it.id.startsWith("ra_") }
        .distinctBy { it.install!!.github }

    /** Emuladores padrão dos sistemas que têm jogos e ainda não estão instalados. */
    fun missing(ctx: Context, app: App): List<Emu> = installable().filter { e ->
        Launcher.resolvePackage(ctx, e, app.store) == null &&
            Catalog.systems.any { s -> s.id in app.games && Launcher.emuFor(app.store, s)?.let { it.install?.github == e.install!!.github } == true }
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    /** Leva para a tela "Instalar apps desconhecidos" do ZallOS (uma vez só). */
    fun askPermission(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Roda fora da thread da tela. Devolve null se deu certo até a confirmação do Android, ou o erro. */
    fun install(ctx: Context, e: Emu, store: Store, progress: (String) -> Unit): String? = runCatching {
        val inst = e.install ?: return "O ${e.name} não tem download configurado"
        progress("Procurando a versão mais nova do ${e.name}…")
        val (url, tag) = resolve(inst) ?: return "Não achei o APK do ${e.name} no GitHub"
        val apk = File(ctx.externalCacheDir ?: ctx.cacheDir, "emu-${e.id}.apk")
        download(url, apk) { pct -> progress("Baixando ${e.name}… $pct%") }
        // guarda o nome do pacote: assim o ZallOS acha o emulador mesmo sem conhecer o pacote antes (Pocket Native)
        ctx.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName?.let { store.setPackage(e.id, it) }
            ?: return "O arquivo baixado do ${e.name} não é um APK válido"
        progress("Instalando ${e.name}…")
        commit(ctx, apk, e.name)
        store.setEmuTag(e.id, tag)
        null
    }.getOrElse { "Falha ao baixar o ${e.name}: ${it.message}" }

    // ---------- atualização dos emuladores ----------
    data class Upd(val emu: Emu, val pkg: String, val from: String, val to: String)

    /** compara versões pelos números ("v1.18.1" < "1.19"); null se não der para ler */
    private fun newer(a: String, b: String): Boolean? {
        val na = Regex("\\d+").findAll(a).map { it.value.toInt() }.toList(); val nb = Regex("\\d+").findAll(b).map { it.value.toInt() }.toList()
        if (na.isEmpty() || nb.isEmpty()) return null
        for (i in 0 until maxOf(na.size, nb.size)) { val x = na.getOrElse(i) { 0 }; val y = nb.getOrElse(i) { 0 }; if (x != y) return x > y }
        return false
    }

    /** emuladores instalados que têm versão nova no lugar oficial (roda fora da thread da tela) */
    fun updates(ctx: Context, store: Store): List<Upd> = installable().mapNotNull { e ->
        runCatching {
            val pkg = Launcher.resolvePackage(ctx, e, store) ?: return@mapNotNull null
            if (pkg.endsWith("gold")) return@mapNotNull null              // versão paga: quem atualiza é a loja
            val have = ctx.packageManager.getPackageInfo(pkg, 0).versionName ?: ""
            val tag = latestTag(e.install!!) ?: return@mapNotNull null
            val mine = store.emuTag(e.id)
            val isNew = when { mine != null -> mine != tag && newer(tag, mine) != false; else -> newer(tag, have) == true }
            if (isNew) Upd(e, pkg, have.ifEmpty { mine ?: "?" }, tag.removePrefix("v")) else null
        }.getOrNull()
    }

    private fun latestTag(i: Install): String? {
        val arr = JSONArray(get("https://api.github.com/repos/${i.github}/releases?per_page=10"))
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .firstOrNull { !it.optBoolean("prerelease") && !it.optBoolean("draft") }?.getString("tag_name")
    }

    /** baixa um APK de um endereço e manda instalar (usado também para atualizar o próprio ZallOS) */
    fun installUrl(ctx: Context, url: String, name: String, file: String, onPkg: (String) -> Unit = {}, check: ((File) -> Unit)? = null, progress: (String) -> Unit): String? {
        val apk = File(ctx.externalCacheDir ?: ctx.cacheDir, "$file.apk")
        return runCatching {
            download(url, apk) { pct -> progress("Baixando $name… $pct%") }
            // confere se o arquivo é íntegro e oficial antes de mandar instalar
            if (check != null) { progress("Conferindo $name…"); check(apk) }
            ctx.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName?.let(onPkg)
            progress("Instalando $name…")
            commit(ctx, apk, name)
            null
        }.getOrElse { apk.delete(); "Falha ao baixar $name: ${it.message}" }
    }

    /** APKs baixados que ficaram para trás (instalação de antes desta versão, ou cancelada): apaga os com mais de 1 hora */
    fun cleanCache(ctx: Context) = runCatching {
        (ctx.externalCacheDir ?: ctx.cacheDir).listFiles()?.filter { it.isFile && (it.name.endsWith(".apk") || it.name.endsWith(".apk.part")) && System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
    }

    /** endereço do APK mais novo e a tag da versão */
    private fun resolve(i: Install): Pair<String, String>? {
        val arr = JSONArray(get("https://api.github.com/repos/${i.github}/releases?per_page=10"))
        val rel = (0 until arr.length()).map { arr.getJSONObject(it) }
            .firstOrNull { !it.optBoolean("prerelease") && !it.optBoolean("draft") } ?: return null
        val tag = rel.getString("tag_name")
        if (i.url != null) {
            val ver = tag.removePrefix("v")
            return i.url.replace("{ver}", ver).replace("{ver_}", ver.replace('.', '_')) to tag
        }
        val rx = Regex(i.asset ?: "\\.apk$")
        val assets = rel.getJSONArray("assets")
        return (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { rx.containsMatchIn(it.getString("name")) }?.getString("browser_download_url")?.let { it to tag }
    }

    /** instala um .apk que já está no cartão (jogos Android da pasta android/) */
    fun installFile(ctx: Context, apk: File, name: String) { Thread { runCatching { commit(ctx, apk, name) } }.start() }

    private fun commit(ctx: Context, apk: File, name: String) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        // Android 12+: se foi o ZallOS que instalou, a atualização entra sem perguntar (senão o Android pede confirmação, normal)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            apk.inputStream().use { inp -> s.openWrite("base.apk", 0, apk.length()).use { out -> inp.copyTo(out); s.fsync(out) } }
            val intent = Intent(ACTION).setPackage(ctx.packageName).putExtra("name", name).putExtra("apk", apk.path)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
        }
    }

    /** instalação terminou: apaga o APK baixado (só os da pasta temporária do ZallOS, nunca os do cartão) */
    private fun apkDone(c: Context, i: Intent) { val p = i.getStringExtra("apk") ?: return; val cache = (c.externalCacheDir ?: c.cacheDir).path
        if (p.startsWith(cache)) File(p).delete() }

    /** Recebe o resultado da instalação. Quando o Android pede confirmação, abre a tela dele. */
    fun register(ctx: Context, done: (String) -> Unit): BroadcastReceiver {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val name = i.getStringExtra("name") ?: "emulador"
                when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        confirm?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                    PackageInstaller.STATUS_SUCCESS -> { apkDone(c, i); done("$name instalado ✓") }
                    else -> { apkDone(c, i); done("$name não foi instalado: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "cancelado"}") }
                }
            }
        }
        val f = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else ctx.registerReceiver(r, f)
        return r
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 60_000; instanceFollowRedirects = true
        setRequestProperty("User-Agent", "ZallOS/" + BuildConfig.VERSION_NAME)
    }

    private fun get(url: String): String {
        val c = open(url)
        try { return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    /** baixa um arquivo qualquer (ROM homebrew, mod) direto do lugar oficial */
    fun fetch(url: String, out: File, pct: (Int) -> Unit) { out.parentFile?.mkdirs(); val tmp = File(out.path + ".part"); download(url, tmp, pct); if (!tmp.renameTo(out)) { tmp.copyTo(out, true); tmp.delete() } }

    private fun download(url: String, out: File, pct: (Int) -> Unit) {
        var c = open(url)
        // o GitHub manda para outro domínio (redirecionamento entre https não é seguido sozinho em todos os casos)
        var hops = 0
        while (c.responseCode in 301..308 && hops++ < 5) { val next = c.getHeaderField("Location"); c.disconnect(); c = open(next) }
        try {
            if (c.responseCode != 200) throw IllegalStateException("servidor respondeu ${c.responseCode}")
            val total = c.contentLengthLong
            c.inputStream.use { inp ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var n: Int; var got = 0L; var last = -1
                    while (inp.read(buf).also { n = it } > 0) {
                        o.write(buf, 0, n); got += n
                        if (total > 0) { val p = (got * 100 / total).toInt(); if (p != last && p % 5 == 0) { last = p; pct(p) } }
                    }
                }
            }
        } finally { c.disconnect() }
    }
}
