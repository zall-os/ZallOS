package dev.zall.os

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import java.io.File

/** Imagens: artes dos sistemas (ZallEngine, no APK) e capas/logos/fundos baixados. Com cache pequeno. */
object Art {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val missing = HashSet<String>()

    fun clear() { cache.evictAll(); missing.clear() }

    fun system(ctx: Context, id: String): Bitmap? = get("sys:$id") {
        runCatching { ctx.assets.open("systems/$id.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }

    /** o tamanho entra na chave: a miniatura da lista não pode ser reaproveitada esticada na capa grande */
    fun media(g: Game, k: Scraper.Kind, maxPx: Int = 480): Bitmap? = get("${k.name}:${g.key}:$maxPx") { decode(Scraper.file(g, k), maxPx) }

    /**
     * fundo da tela de cima: a imagem de fundo escolhida, ou a própria capa (arte do jogo),
     * reduzida a poucos pixels; esticada de volta fica um desfoque suave e leve de desenhar
     */
    fun backdrop(g: Game): Bitmap? = get("BLUR:${g.key}") {
        val src = media(g, Scraper.Kind.BACKGROUND, 320) ?: media(g, Scraper.Kind.COVER, 320) ?: return@get null
        val w = 28; val h = maxOf(1, (src.height * w / src.width.toFloat()).toInt())
        Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(src, w * 2, h * 2, true), w, h, true)
    }

    /** ícone do app Android, para jogos Android */
    fun appIcon(ctx: Context, pkg: String): Bitmap? = get("app:$pkg") {
        runCatching {
            val d = ctx.packageManager.getApplicationIcon(pkg)
            Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, 192, 192); d.draw(Canvas(b)) }
        }.getOrNull()
    }

    fun forget(g: Game, k: Scraper.Kind) {
        cache.remove("BLUR:${g.key}"); missing.remove("BLUR:${g.key}")
        val p = "${k.name}:${g.key}:"
        cache.snapshot().keys.filter { it.startsWith(p) }.forEach { cache.remove(it) }
        missing.removeAll { it.startsWith(p) }
    }

    private inline fun get(key: String, load: () -> Bitmap?): Bitmap? {
        cache.get(key)?.let { return it }
        if (key in missing) return null
        val b = load()
        if (b == null) missing += key else cache.put(key, b)
        return b
    }

    private fun decode(f: File, maxPx: Int): Bitmap? {
        if (!f.exists()) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        // só reduz enquanto continuar maior que o tamanho pedido (nunca fica menor que o que vai aparecer)
        var s = 1; while (minOf(o.outWidth, o.outHeight) / (s * 2) >= maxPx) s *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }
}
