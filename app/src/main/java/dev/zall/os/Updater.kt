package dev.zall.os

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Procura versão nova do ZallOS nos releases do GitHub do projeto e instala pelo mesmo caminho dos emuladores. */
object Updater {
    data class Release(val version: String, val notes: String, val apkUrl: String)

    fun repo() = BuildConfig.UPDATE_REPO

    /** null = nada novo (ou sem internet). Roda fora da thread da tela. */
    fun check(): Release? = runCatching {
        if (repo().isEmpty()) return null
        val c = (URL("https://api.github.com/repos/${repo()}/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000; setRequestProperty("User-Agent", "ZallOS/" + BuildConfig.VERSION_NAME)
        }
        val o = try { if (c.responseCode != 200) return null; JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
        val ver = o.getString("tag_name").removePrefix("v")
        if (!newer(ver, BuildConfig.VERSION_NAME)) return null
        val assets = o.getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
        Release(ver, o.optString("body").take(400), apk.getString("browser_download_url"))
    }.getOrNull()

    fun newer(a: String, b: String): Boolean {
        val x = a.split('.', '-').mapNotNull { it.toIntOrNull() }; val y = b.split('.', '-').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    fun install(ctx: Context, r: Release, progress: (String) -> Unit): String? =
        Installer.installUrl(ctx, r.apkUrl, "ZallOS ${r.version}", "zallos-update", progress = progress)
}
