package dev.zall.os

import android.content.Context
import android.graphics.Color
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Um sistema (console) e onde procurar os jogos dele. */
data class Sys(
    val id: String, val name: String, val short: String, val color: Int,
    val folders: List<String>, val exts: Set<String>, val emus: List<String>,
)

/** Como abrir um emulador (vem de assets/emulators.json ou de /sdcard/ZallOS/emulators.json). */
data class Emu(
    val id: String, val name: String, val packages: List<String>, val label: String?,
    val activity: String?, val action: String?, val data: String?,
    val extras: Map<String, String>, val flags: List<String>, val core: String?,
    val ra: Boolean, val check: Boolean, val install: Install?,
)

/** De onde baixar o APK oficial: último release do GitHub (arquivo que bate com "asset") ou "url" com a versão do release. */
data class Install(val github: String, val asset: String?, val url: String?)

/** Um jogo: arquivo de ROM, ou app Android (pkg). */
data class Game(val title: String, val path: String, val sys: String, val pkg: String? = null) {
    val key: String get() = "$sys|" + (pkg ?: path)
    val fileStem: String get() = File(path).nameWithoutExtension
}

object Catalog {
    var systems: List<Sys> = emptyList(); private set
    var emus: Map<String, Emu> = emptyMap(); private set

    /** pasta do ZallOS escolhida na configuração (aparelho ou cartão SD) */
    @Volatile var base: File? = null
    fun userDir(): File = base ?: File(Environment.getExternalStorageDirectory(), "ZallOS")
    /** cria as pastas do ZallOS: Roms (uma por console), Steam e Capas */
    fun makeFolders() = runCatching {
        val u = userDir()
        File(u, "Roms").mkdirs(); systems.filter { it.folders.isNotEmpty() }.forEach { File(u, "Roms/" + it.folders.first()).mkdirs() }
        File(u, "Steam").mkdirs(); File(u, "Capas").mkdirs()
        File(u, "LEIA-ME.txt").takeIf { !it.exists() }?.writeText("Pasta do ZallOS\n\nRoms: seus jogos, uma pasta por console.\nSteam: arquivos dos seus jogos de PC (veja o COMO-FAZER de cada um).\nCapas: imagens baixadas (leves; pode apagar que o ZallOS baixa de novo).\n")
    }

    fun load(ctx: Context) {
        systems = JSONArray(read(ctx, "systems.json")).objects().map { o ->
            Sys(
                o.getString("id"), o.getString("name"), o.getString("short"),
                Color.parseColor(o.getString("color")),
                o.optJSONArray("folders").strings(),
                o.optJSONArray("exts").strings().map { it.lowercase() }.toSet(),
                o.optJSONArray("emus").strings(),
            )
        }
        val list = JSONObject(read(ctx, "emulators.json")).getJSONArray("emulators").objects()
        val raw = list.associateBy { it.getString("id") }
        emus = list.associate { o ->
            // "extends": herda tudo do emulador base e troca só o que estiver aqui
            val base = o.optString("extends").takeIf { it.isNotEmpty() }?.let { raw[it] }
            fun s(k: String) = o.optString(k).ifEmpty { base?.optString(k).orEmpty() }.ifEmpty { null }
            fun arr(k: String) = (o.optJSONArray(k) ?: base?.optJSONArray(k)).strings()
            val ex = o.optJSONObject("extras") ?: base?.optJSONObject("extras")
            val id = o.getString("id")
            id to Emu(
                id, s("name") ?: id, arr("packages"), s("label"), s("activity"), s("action"), s("data"),
                ex?.keys()?.asSequence()?.associateWith { ex.getString(it) } ?: emptyMap(),
                arr("flags"), s("core"),
                o.optBoolean("ra", base?.optBoolean("ra") ?: false),
                o.optBoolean("check", false),
                (o.optJSONObject("install") ?: base?.optJSONObject("install"))?.let { Install(it.getString("github"), it.optString("asset").ifEmpty { null }, it.optString("url").ifEmpty { null }) },
            )
        }
    }

    fun sys(id: String): Sys? = systems.firstOrNull { it.id == id }

    /** Arquivo do usuário tem prioridade sobre o que vem no APK. */
    private fun read(ctx: Context, name: String): String {
        val user = File(userDir(), name)
        if (user.canRead()) runCatching { return user.readText() }
        return ctx.assets.open(name).bufferedReader().use { it.readText() }
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
}
