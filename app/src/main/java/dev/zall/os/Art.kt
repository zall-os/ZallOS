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
    fun media(g: Game, k: Scraper.Kind, maxPx: Int = 480): Bitmap? = get("${k.name}:${g.key}:$maxPx") {
        decode(Scraper.file(g, k), maxPx)?.let { if (k == Scraper.Kind.LOGO) trim(it) else it }
    }

    /** corta a borda transparente da logo (muitas vêm com sobra e ficariam pequenas) */
    private fun trim(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var bo = -1
        for (y in 0 until h) for (x in 0 until w) if ((px[y * w + x] ushr 24) > 16) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > bo) bo = y }
        if (r < l || bo < t) return b
        if (l == 0 && t == 0 && r == w - 1 && bo == h - 1) return b
        return Bitmap.createBitmap(b, l, t, r - l + 1, bo - t + 1)
    }

    /**
     * fundo da tela de cima: a imagem de fundo escolhida, ou a própria capa (arte do jogo),
     * reduzida a poucos pixels; esticada de volta fica um desfoque suave e leve de desenhar
     */
    fun backdrop(g: Game): Bitmap? = get("BLUR:${g.key}") {
        // só arte de fundo de verdade (nunca a capa); desfoque leve: reduz para 200 px e o desenho estica de volta
        val src = media(g, Scraper.Kind.BACKGROUND, 480) ?: return@get null
        val w = 200; val h = maxOf(1, (src.height * w / src.width.toFloat()).toInt())
        Bitmap.createScaledBitmap(src, w, h, true)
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

    /** miniatura de uma imagem da internet (prévia na busca de capas); baixa em segundo plano e chama [done] */
    private val remoteLoading = HashSet<String>()
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
    fun remote(url: String, maxPx: Int, done: () -> Unit): Bitmap? {
        val key = "URL:$url"
        cache.get(key)?.let { return it }
        if (key in missing) return null
        synchronized(remoteLoading) { if (!remoteLoading.add(key)) return null }
        pool.execute {
            val b = runCatching {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 15_000; c.setRequestProperty("User-Agent", "ZallOS")
                val bytes = try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var s = 1; while (minOf(o.outWidth, o.outHeight) / (s * 2) >= maxPx) s *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
            }.getOrNull()
            if (b == null) missing += key else cache.put(key, b)
            synchronized(remoteLoading) { remoteLoading.remove(key) }
            done()
        }
        return null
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
