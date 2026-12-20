package dev.zall.os

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import java.io.File

/** Imagens: artes dos sistemas (ZallEngine, no APK) e capas/logos/fundos baixados. Com cache pequeno. */
object Art {
    // memória para as imagens: 1/5 do que o app pode usar (entre 24 e 64 MB), para não ficar recarregando ao passar rápido
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 4).toInt().coerceIn(32 shl 20, 128 shl 20)) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val missing: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet<String>())

    // ---------- imagens grandes carregam fora da tela: a lista não engasga ao passar pelos jogos ----------
    /** chamado quando uma imagem termina de carregar (o MainActivity redesenha as telas) */
    @Volatile var onLoaded: (() -> Unit)? = null
    /**
     * 3 ajudantes, e o pedido mais novo é atendido primeiro (pilha): passando rápido pela lista, a capa/logo do jogo
     * em que você parou carrega na hora, em vez de esperar as dos jogos por onde você só passou.
     */
    private val worker = java.util.concurrent.ThreadPoolExecutor(3, 3, 30, java.util.concurrent.TimeUnit.SECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() { override fun offer(e: Runnable) = offerFirst(e) }
    ) { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "art").apply { isDaemon = true } }

    /**
     * Pré-carregamento (imagens que ainda não aparecem): 1 ajudante só, prioridade mínima, que espera
     * enquanto você navega e não manda redesenhar as telas. Assim não disputa o processador com o carrossel.
     */
    private val warmer = java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() { override fun offer(e: Runnable) = offerFirst(e) }
    ) { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST); r.run() }, "art-warm").apply { isDaemon = true } }
    /** até quando segurar o pré-carregamento (a seleção andou há pouco) */
    @Volatile var quietUntil = 0L
    private var warming = false
    private val pendingWarm: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet<String>())
    private val pending: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet<String>())

    /** imagem que acabou de ser carregada e já saiu da memória: espera um pouco antes de carregar de novo (evita o pisca-pisca sem fim) */
    private val loadedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun later(key: String, load: () -> Bitmap?): Bitmap? {
        cache.get(key)?.let { return it }
        if (key in missing) return null
        loadedAt[key]?.let { if (System.currentTimeMillis() - it < 3000) return null }
        if (warming) {
            if (key !in pending && pendingWarm.add(key)) warmer.execute {
                while (System.currentTimeMillis() < quietUntil) runCatching { Thread.sleep(120) }
                // se a tela já pediu esta imagem (fila normal), não carrega de novo
                val b = if (cache.get(key) == null && key !in pending) runCatching(load).getOrNull() else null
                if (b != null && cache.get(key) == null) { cache.put(key, b); loadedAt[key] = System.currentTimeMillis() }
                pendingWarm.remove(key)
            }
            return null
        }
        if (pending.add(key)) worker.execute {
            val b = runCatching(load).getOrNull()
            if (b == null) missing += key else { cache.put(key, b); loadedAt[key] = System.currentTimeMillis() }
            pending.remove(key)
            if (b != null) onLoaded?.invoke()
        }
        return null
    }

    fun clear() { cache.evictAll(); missing.clear() }

    /**
     * [src] reduzida com qualidade para w×h, feita em segundo plano (na tela principal custava 10–30 ms
     * a cada troca de jogo e dava tranco no carrossel). Até ficar pronta devolve null.
     */
    fun fitted(src: Bitmap, w: Int, h: Int): Bitmap? = later("FIT:${System.identityHashCode(src)}:${w}x$h") {
        var cur = src
        while (cur.width / 2 >= w && cur.height / 2 >= h) cur = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
        Bitmap.createScaledBitmap(cur, w, h, true)
    }

    /** tamanho da tela de cima (o fundo do jogo é preparado já nesse tamanho) */
    @Volatile var topW = 0; @Volatile var topH = 0; @Volatile var unit = 1f

    /**
     * Deixa prontas, em segundo plano, as imagens dos primeiros jogos de uma pasta (capa, nome em imagem e fundo),
     * para a pasta abrir já com tudo. Só pede o que ainda não está na memória; a fila atende o item atual primeiro.
     */
    fun warm(games: List<Game>) {
        val cover = (250 * unit).toInt()
        warming = true
        try { games.take(3).forEachIndexed { i, g ->
            if (g.pkg != null) return@forEachIndexed
            media(g, Scraper.Kind.COVER, cover)
            if (i < 2) media(g, Scraper.Kind.LOGO, 720)
            if (i == 0 && topW > 0) backdrop(g, topW, topH)
        } } finally { warming = false }
    }

    fun system(ctx: Context, id: String): Bitmap? = get("sys:$id") {
        PixelIcons.sized(id, 192)   // só pixel‑art (os desenhos antigos saíram)
    }

    /** troféu da Biblioteca, desenhado no traço da ZallEngine (tinta grossa, hachura e brilho), em 256×256 */
    /** caixa de presente da pasta Grátis, no mesmo traço */
    private fun gift(): Bitmap {
        val b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
        val ink = 0xFF0B0606.toInt()
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeJoin = android.graphics.Paint.Join.ROUND; strokeCap = android.graphics.Paint.Cap.ROUND }
        fun box(x: Float, y: Float, w: Float, h: Float, r: Float, col: Int, sw: Float) {
            val rc = android.graphics.RectF(x, y, x + w, y + h); fill.color = col; c.drawRoundRect(rc, r, r, fill)
            line.color = ink; line.strokeWidth = sw; c.drawRoundRect(rc, r, r, line) }
        // laço
        for (m in listOf(-1f, 1f)) {
            val p = android.graphics.Path().apply { moveTo(128f, 86f); cubicTo(128 + 70 * m, 20f, 128 + 82 * m, 92f, 128f, 86f); close() }
            fill.color = 0xFFFFD23A.toInt(); c.drawPath(p, fill); line.color = ink; line.strokeWidth = 5f; c.drawPath(p, line)
        }
        box(50f, 132f, 156f, 92f, 10f, 0xFFFA5C5C.toInt(), 5f)       // caixa
        // hachura da sombra
        c.save(); c.clipRect(130f, 132f, 206f, 224f); line.color = 0x44000000; line.strokeWidth = 2.2f
        var x = 100f; while (x < 260f) { c.drawLine(x, 230f, x + 60f, 120f, line); x += 6f }; c.restore()
        line.color = ink; line.strokeWidth = 5f; c.drawRoundRect(android.graphics.RectF(50f, 132f, 206f, 224f), 10f, 10f, line)
        box(40f, 92f, 176f, 44f, 10f, 0xFFFF7A7A.toInt(), 5f)        // tampa
        box(114f, 92f, 28f, 132f, 4f, 0xFFFFD23A.toInt(), 4f)        // fita
        line.color = 0xCCFFFFFF.toInt(); line.strokeWidth = 4f; c.drawLine(62f, 104f, 96f, 104f, line); c.drawLine(64f, 146f, 64f, 196f, line)
        return b
    }

    private fun trophy(): Bitmap {
        val b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
        val ink = 0xFF0B0606.toInt(); val gold = 0xFFFFC42E.toInt()
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeJoin = android.graphics.Paint.Join.ROUND; strokeCap = android.graphics.Paint.Cap.ROUND }
        fun shape(p: android.graphics.Path, col: Int, w: Float) { fill.color = col; c.drawPath(p, fill); line.color = ink; line.strokeWidth = w; c.drawPath(p, line) }
        fun rr(x: Float, y: Float, w: Float, h: Float, r: Float) = android.graphics.Path().apply { addRoundRect(android.graphics.RectF(x, y, x + w, y + h), r, r, android.graphics.Path.Direction.CW) }
        // alças: tinta grossa por baixo, dourado por cima
        for (m in listOf(1f, -1f)) {
            val h = android.graphics.Path().apply { moveTo(128 - 48 * m, 62f); quadTo(128 - 88 * m, 60f, 128 - 84 * m, 96f); quadTo(128 - 80 * m, 126f, 128 - 40 * m, 130f) }
            line.color = ink; line.strokeWidth = 13f; c.drawPath(h, line); line.color = gold; line.strokeWidth = 5f; c.drawPath(h, line)
        }
        shape(rr(114f, 160f, 28f, 30f, 4f), 0xFFE0A21B.toInt(), 4f)                   // haste
        val cup = android.graphics.Path().apply { moveTo(78f, 48f); lineTo(178f, 48f); lineTo(174f, 118f); quadTo(168f, 156f, 128f, 164f); quadTo(88f, 156f, 82f, 118f); close() }
        fill.color = gold; c.drawPath(cup, fill)
        // hachura do lado da sombra
        c.save(); c.clipPath(cup); line.color = 0x55000000; line.strokeWidth = 2.2f
        var x = 120f; while (x < 260f) { c.drawLine(x, 170f, x + 60f, 40f, line); x += 6f }
        c.restore()
        line.color = ink; line.strokeWidth = 5f; c.drawPath(cup, line)
        // estrela
        val star = android.graphics.Path(); for (i in 0 until 10) { val a = Math.PI * i / 5; val r = if (i % 2 == 0) 30.0 else 13.0
            val px = (128 + Math.sin(a) * r).toFloat(); val py = (102 - Math.cos(a) * r).toFloat(); if (i == 0) star.moveTo(px, py) else star.lineTo(px, py) }
        star.close(); shape(star, 0xFFFFF3B0.toInt(), 3f)
        shape(rr(86f, 186f, 84f, 32f, 8f), 0xFF7B5CFF.toInt(), 4f)                   // base
        shape(rr(104f, 195f, 48f, 13f, 4f), 0xFFFFD23A.toInt(), 2.6f)                // plaquinha
        // brilho
        line.color = 0xCCFFFFFF.toInt(); line.strokeWidth = 4f
        c.drawPath(android.graphics.Path().apply { moveTo(96f, 60f); quadTo(92f, 96f, 104f, 130f) }, line)
        return b
    }

    /** o tamanho entra na chave: a miniatura da lista não pode ser reaproveitada esticada na capa grande */
    fun media(g: Game, k: Scraper.Kind, maxPx: Int = 480): Bitmap? = later("${k.name}:${g.key}:$maxPx") {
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
    /** fundo da tela de cima: a arte do jogo já recortada no tamanho exato da tela (nítida, sem esticar nem desfocar) */
    fun backdrop(g: Game, w: Int, h: Int): Bitmap? = later("BLUR:${g.key}:${w}x$h") {
        val src = decode(Scraper.file(g, Scraper.Kind.BACKGROUND), maxOf(w, h) * 2) ?: return@later null
        val k = maxOf(w / src.width.toFloat(), h / src.height.toFloat())
        val cw = (w / k).toInt().coerceAtMost(src.width); val ch = (h / k).toInt().coerceAtMost(src.height)
        val crop = Bitmap.createBitmap(src, (src.width - cw) / 2, (src.height - ch) / 2, cw, ch)
        // reduz em etapas (no máximo metade por vez) para não serrilhar, até o tamanho da tela
        var cur = crop
        while (cur.width / 2 >= w && cur.height / 2 >= h) cur = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
        Bitmap.createScaledBitmap(cur, w, h, true)
    }

    /** desfoque leve: média de caixa 3×3 repetida [passes] vezes */
    private fun softBlur(b0: Bitmap, passes: Int): Bitmap {
        val b = if (b0.isMutable) b0 else b0.copy(Bitmap.Config.ARGB_8888, true)
        val w = b.width; val h = b.height; var px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); var out = IntArray(w * h)
        repeat(passes) {
            for (y in 0 until h) for (x in 0 until w) {
                var r = 0; var g = 0; var bl = 0; var n = 0
                for (dy in -1..1) { val yy = y + dy; if (yy < 0 || yy >= h) continue
                    for (dx in -1..1) { val xx = x + dx; if (xx < 0 || xx >= w) continue
                        val p = px[yy * w + xx]; r += (p shr 16) and 255; g += (p shr 8) and 255; bl += p and 255; n++ } }
                out[y * w + x] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (bl / n)
            }
            val t = px; px = out; out = t
        }
        b.setPixels(px, 0, w, 0, 0, w, h); return b
    }

    /** ícone do app Android, para jogos Android */
    /** capa dos ports da Loja: degradê na cor do jogo com o ícone pixel dele (o ícone do app quase nunca tem a ver com o jogo) */
    private fun portCover(ctx: Context, pkg: String): Bitmap? = runCatching {
        val it = Ports.itemFor(ctx, pkg) ?: return@runCatching null
        if (!PixelIcons.has(it.icon)) return@runCatching null
        val n = 256; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, n.toFloat(), n.toFloat(), it.color, StoreArt.mix(it.color, 0xFF120F1A.toInt(), 0.62f), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, n.toFloat(), n.toFloat(), p)
        PixelIcons.sized(it.icon, (n * 0.6f).toInt())?.let { ic -> c.drawBitmap(ic, (n - ic.width) / 2f, (n - ic.height) / 2f, null) }
        b
    }.getOrNull()

    fun appIcon(ctx: Context, pkg: String): Bitmap? = get("app:$pkg") {
        portCover(ctx, pkg) ?: runCatching {
            val d = ctx.packageManager.getApplicationIcon(pkg)
            Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, 192, 192); d.draw(Canvas(b)) }
        }.getOrNull()
    }

    fun forget(g: Game, k: Scraper.Kind) {
        cache.snapshot().keys.filter { it.startsWith("BLUR:${g.key}") }.forEach { cache.remove(it) }; missing.removeAll { it.startsWith("BLUR:${g.key}") }
        val p = "${k.name}:${g.key}:"
        cache.snapshot().keys.filter { it.startsWith(p) }.forEach { cache.remove(it) }
        missing.removeAll { it.startsWith(p) }
    }

    /** miniatura de uma imagem da internet (prévia na busca de capas); baixa em segundo plano e chama [done] */
    private val remoteLoading = HashSet<String>()
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
    /** a imagem desse endereço já falhou (não baixou ou não é imagem) */
    fun isMissing(url: String) = "URL:$url" in missing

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
