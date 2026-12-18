package dev.zall.os

import android.content.Context
import org.json.JSONObject
import java.net.URL

/**
 * Loja de ports: jogos livres (código aberto) do F-Droid, a loja oficial de apps livres, escolhidos por
 * funcionarem com controle na tela do RG DS. O APK vem direto do f-droid.org.
 */
object Ports {
    data class Port(val pkg: String, val name: String, val genre: String, val desc: String, val color: Int)

    val list = listOf(
        Port("org.supertuxkart.stk", "SuperTuxKart", "Corrida 3D", "Kart com o Tux, pistas, modo história e itens", 0xFF2F8CFF.toInt()),
        Port("com.agateau.tinywheels.android", "Pixel Wheels", "Corrida", "Corrida vista de cima em pixel art, arcade e rápida", 0xFFFF9A1F.toInt()),
        Port("com.shatteredpixel.shatteredpixeldungeon", "Shattered Pixel Dungeon", "Aventura / roguelike", "Masmorras sempre diferentes, classes e muitos itens", 0xFF7B5CFF.toInt()),
        Port("net.minetest.minetest", "Luanti (Minetest)", "Construção", "Mundo de blocos para explorar e construir", 0xFF21B573.toInt()),
        Port("com.roguetemple.hyperroid", "HyperRogue", "Estratégia / roguelike", "Roguelike num mundo de geometria hiperbólica", 0xFFFA5C5C.toInt()),
    )

    fun installed(ctx: Context, pkg: String) = ctx.packageManager.getLaunchIntentForPackage(pkg) != null

    /** endereço do APK da versão recomendada no F-Droid */
    fun apkUrl(pkg: String): String {
        val c = URL("https://f-droid.org/api/v1/packages/$pkg").openConnection().apply { connectTimeout = 15_000; readTimeout = 20_000 }
        val vc = JSONObject(c.getInputStream().use { it.readBytes().decodeToString() }).getLong("suggestedVersionCode")
        return "https://f-droid.org/repo/${pkg}_$vc.apk"
    }
}
