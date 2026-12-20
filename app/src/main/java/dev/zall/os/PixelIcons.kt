package dev.zall.os

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF

/**
 * Ícones em pixel-art do ZallOS: cada um é desenhado com formas simples numa grade de 24×24, sem suavização.
 * Depois ganha contorno escuro de 1 pixel e o sombreado de pixel-art (borda de cima clara, de baixo escura)
 * e é ampliado sem filtro, para os pixels ficarem quadrados e nítidos.
 */
object PixelIcons {
    private const val N = 24
    private val cache = HashMap<String, Bitmap?>()
    private val scaled = HashMap<String, Bitmap>()

    private val blue = 0xFF6FC8FF.toInt(); private val shine = 0xFFA8E2FF.toInt(); private val dk = 0xFF2A2D34.toInt()
    private val outline = 0xFF15131B.toInt()

    fun has(id: String) = id in draws

    /** o ícone na grade original (24×24) */
    fun raw(id: String): Bitmap? = synchronized(cache) { cache.getOrPut(id) { draws[id]?.let { render(it) } } }

    /** ampliado por um número inteiro (pixels nítidos), o maior que caiba em [px] */
    fun sized(id: String, px: Int): Bitmap? {
        val k = Math.round(px / N.toFloat()).coerceAtLeast(1)
        val key = "$id:$k"
        synchronized(scaled) { scaled[key]?.let { return it } }
        val b = raw(id) ?: return null
        val out = Bitmap.createScaledBitmap(b, N * k, N * k, false)
        synchronized(scaled) { scaled[key] = out }
        return out
    }

    private fun render(draw: (G) -> Unit): Bitmap {
        val b = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888)
        draw(G(Canvas(b)))
        val px = IntArray(N * N); b.getPixels(px, 0, N, 0, 0, N, N)
        val solid = BooleanArray(N * N) { (px[it] ushr 24) > 128 }
        fun s(x: Int, y: Int) = x in 0 until N && y in 0 until N && solid[y * N + x]
        val out = IntArray(N * N)
        for (y in 0 until N) for (x in 0 until N) {
            val i = y * N + x
            if (!solid[i]) { out[i] = if (s(x - 1, y) || s(x + 1, y) || s(x, y - 1) || s(x, y + 1)) outline else 0; continue }
            val k = when { !s(x, y - 1) -> 1.25f; !s(x, y + 1) -> 0.72f; else -> 1f }
            val c = px[i]
            fun ch(v: Int) = (v * k).toInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (ch((c shr 16) and 255) shl 16) or (ch((c shr 8) and 255) shl 8) or ch(c and 255)
        }
        b.setPixels(out, 0, N, 0, 0, N, N)
        return b
    }

    /** pincel sem suavização, em coordenadas da grade */
    class G(val c: Canvas) {
        val p = Paint().apply { isAntiAlias = false }
        fun r(x: Float, y: Float, w: Float, h: Float, col: Int) { p.color = col; c.drawRect(x, y, x + w, y + h, p) }
        fun rr(x: Float, y: Float, w: Float, h: Float, rad: Float, col: Int) { p.color = col; c.drawRoundRect(RectF(x, y, x + w, y + h), rad, rad, p) }
        fun ci(x: Float, y: Float, rad: Float, col: Int) { p.color = col; c.drawCircle(x, y, rad, p) }
        fun dots(col: Int, vararg xy: Int) { var i = 0; while (i < xy.size) { r(xy[i].toFloat(), xy[i + 1].toFloat(), 1f, 1f, col); i += 2 } }
        fun hole(x: Float, y: Float, rad: Float) { p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR); c.drawCircle(x, y, rad, p); p.xfermode = null }
        fun poly(col: Int, vararg xy: Float) { p.color = col; val path = Path(); path.moveTo(xy[0], xy[1]); var i = 2; while (i < xy.size) { path.lineTo(xy[i], xy[i + 1]); i += 2 }; path.close(); c.drawPath(path, p) }
    }

    private fun ds(g: G, shell: Int, hinge: Int, wide: Boolean, light: Int) {
        val x0 = if (wide) 3f else 4f; val w = if (wide) 18f else 16f
        g.rr(x0, 2f, w, 10f, 2f, shell)
        if (wide) { g.r(5f, 4f, 14f, 6f, blue); g.r(5f, 4f, 14f, 2f, shine) } else { g.r(6f, 4f, 12f, 6f, blue); g.r(6f, 4f, 12f, 2f, shine) }
        g.r(x0, 12f, w, 1f, hinge)
        g.rr(x0, 13f, w, 9f, 2f, shell)
        g.r(9f, 14f, 6f, 5f, blue)
        if (wide) g.ci(6.5f, 16.5f, 1.6f, hinge) else { g.r(5f, 16f, 3f, 1f, dk); g.r(6f, 15f, 1f, 3f, dk) }
        val bx = if (wide) 18 else 17
        g.dots(light, bx, 15, bx - 1, 16, bx + 1, 16, bx, 17)
    }

    private fun handheld(g: G, body: Int, screen: Int, btn: Int) {
        g.rr(5f, 1f, 14f, 22f, 2f, body)
        g.r(7f, 3f, 10f, 8f, 0xFF5A5F6A.toInt()); g.r(8f, 4f, 8f, 6f, screen)
        g.r(7f, 15f, 3f, 1f, dk); g.r(8f, 14f, 1f, 3f, dk)
        g.r(15f, 13f, 2f, 2f, btn); g.r(13f, 15f, 2f, 2f, btn)
        g.r(10f, 19f, 1f, 1f, dk); g.r(12f, 19f, 1f, 1f, dk)
    }

    private val draws: Map<String, (G) -> Unit> = mapOf(
        "nds" to { g -> ds(g, 0xFFD9DCE3.toInt(), 0xFF9EA3AD.toInt(), false, dk) },
        "3ds" to { g -> ds(g, 0xFFFF4D5E.toInt(), 0xFFA32235.toInt(), true, 0xFFFFFFFF.toInt()) },
        "gba" to { g ->
            g.rr(1f, 7f, 22f, 11f, 4f, 0xFF7D6BFF.toInt()); g.r(7f, 8f, 10f, 8f, dk); g.r(8f, 9f, 8f, 6f, blue); g.r(8f, 9f, 8f, 2f, shine)
            g.r(2f, 12f, 3f, 1f, 0xFF2B2270.toInt()); g.r(3f, 11f, 1f, 3f, 0xFF2B2270.toInt())
            g.r(20f, 10f, 2f, 2f, 0xFFEFEAFF.toInt()); g.r(18f, 12f, 2f, 2f, 0xFFEFEAFF.toInt()) },
        "gb" to { g -> handheld(g, 0xFFCFCEC6.toInt(), 0xFF9BBC0F.toInt(), 0xFFA3195B.toInt()) },
        "gbc" to { g -> handheld(g, 0xFF8A3FD1.toInt(), blue, 0xFF2B2270.toInt()) },
        "nes" to { g ->
            g.r(2f, 8f, 20f, 8f, 0xFFD6D8DE.toInt()); g.r(3f, 10f, 18f, 5f, dk)
            g.r(4f, 12f, 3f, 1f, 0xFFB8BDC7.toInt()); g.r(5f, 11f, 1f, 3f, 0xFFB8BDC7.toInt())
            g.r(9f, 12f, 2f, 1f, 0xFF8A8F9A.toInt()); g.r(12f, 12f, 2f, 1f, 0xFF8A8F9A.toInt())
            g.r(15f, 11f, 2f, 2f, 0xFFE8505F.toInt()); g.r(18f, 11f, 2f, 2f, 0xFFE8505F.toInt()) },
        "snes" to { g ->
            g.rr(2f, 8f, 20f, 9f, 4f, 0xFFE2E4EA.toInt()); g.r(4f, 12f, 5f, 1f, dk); g.r(6f, 10f, 1f, 5f, dk)
            g.r(10f, 13f, 2f, 1f, 0xFF8A8F9A.toInt()); g.r(13f, 13f, 2f, 1f, 0xFF8A8F9A.toInt())
            g.r(17f, 9f, 2f, 2f, 0xFF5C6CFF.toInt()); g.r(19f, 11f, 2f, 2f, 0xFFE8505F.toInt()); g.r(15f, 11f, 2f, 2f, 0xFF3FAE62.toInt()); g.r(17f, 13f, 2f, 2f, 0xFFF2C33A.toInt()) },
        "n64" to { g ->
            val gr = 0xFF8A909B.toInt()
            g.rr(2f, 6f, 20f, 6f, 3f, gr); g.r(3f, 10f, 4f, 7f, gr); g.r(10f, 10f, 4f, 10f, gr); g.r(17f, 10f, 4f, 7f, gr)
            g.r(4f, 8f, 3f, 1f, dk); g.r(5f, 7f, 1f, 3f, dk); g.ci(12f, 12f, 1.5f, dk)
            g.r(16f, 7f, 2f, 2f, 0xFF4F7BF0.toInt()); g.r(18f, 9f, 2f, 2f, 0xFF3FAE62.toInt()); g.dots(0xFFF2C33A.toInt(), 19, 6, 20, 7) },
        "ps1" to { g ->
            val gr = 0xFFD6D8DE.toInt()
            g.rr(2f, 7f, 20f, 7f, 3f, gr); g.rr(3f, 11f, 5f, 8f, 2f, gr); g.rr(16f, 11f, 5f, 8f, 2f, gr)
            g.r(4f, 10f, 3f, 1f, 0xFF6B707B.toInt()); g.r(5f, 9f, 1f, 3f, 0xFF6B707B.toInt()); g.r(10f, 12f, 4f, 1f, 0xFF8A8F9A.toInt())
            g.dots(0xFF3FAE62.toInt(), 18, 8); g.dots(0xFFE8505F.toInt(), 20, 10); g.dots(0xFFE88AD0.toInt(), 16, 10); g.dots(0xFF5C8CFF.toInt(), 18, 12) },
        "psp" to { g ->
            g.rr(1f, 8f, 22f, 9f, 4f, 0xFF3A3E48.toInt()); g.r(6f, 9f, 12f, 7f, blue); g.r(6f, 9f, 12f, 2f, shine)
            g.r(2f, 12f, 3f, 1f, 0xFFB8BDC7.toInt()); g.r(3f, 11f, 1f, 3f, 0xFFB8BDC7.toInt()); g.dots(0xFFB8BDC7.toInt(), 20, 10, 19, 12, 21, 12, 20, 14) },
        "md" to { g ->
            g.rr(2f, 8f, 20f, 9f, 4f, 0xFF33363F.toInt()); g.r(4f, 12f, 5f, 1f, 0xFF9AA0AC.toInt()); g.r(6f, 10f, 1f, 5f, 0xFF9AA0AC.toInt())
            g.r(13f, 12f, 2f, 2f, 0xFFB8BDC7.toInt()); g.r(16f, 11f, 2f, 2f, 0xFFB8BDC7.toInt()); g.r(19f, 10f, 2f, 2f, 0xFFE8505F.toInt()) },
        "arc" to { g ->
            g.r(6f, 2f, 12f, 20f, 0xFFE8505F.toInt()); g.r(7f, 3f, 10f, 3f, 0xFFFFD23F.toInt()); g.r(7f, 7f, 10f, 6f, blue); g.r(7f, 7f, 10f, 2f, shine)
            g.r(5f, 14f, 14f, 3f, dk); g.r(8f, 12f, 1f, 3f, 0xFFB8BDC7.toInt()); g.r(7f, 11f, 3f, 2f, 0xFFFF5C9E.toInt())
            g.dots(0xFFFFD23F.toInt(), 13, 15, 15, 15); g.r(7f, 18f, 10f, 1f, 0xFFB8283B.toInt()) },
        "and" to { g ->
            val gr = 0xFF3DDC84.toInt()
            g.p.color = gr; g.c.drawArc(RectF(5f, 5f, 19f, 19f), 180f, 180f, true, g.p)
            g.r(5f, 13f, 14f, 8f, gr); g.r(2f, 13f, 2f, 6f, gr); g.r(20f, 13f, 2f, 6f, gr)
            g.dots(0xFFFFFFFF.toInt(), 9, 9, 14, 9); g.dots(gr, 7, 4, 16, 4) },
        "rec" to { g ->
            g.ci(12f, 12f, 10f, 0xFFB8BDC7.toInt()); g.ci(12f, 12f, 8f, 0xFFFFFFFF.toInt())
            g.r(11f, 6f, 2f, 7f, dk); g.r(11f, 11f, 5f, 2f, dk); g.r(16f, 2f, 3f, 2f, 0xFF5ED6C6.toInt()) },
        "fav" to { g ->
            val pts = FloatArray(20); for (i in 0 until 10) { val rr = if (i % 2 == 0) 11f else 4.6f; val a = Math.toRadians(-90.0 + i * 36.0)
                pts[i * 2] = 12f + (rr * Math.cos(a)).toFloat(); pts[i * 2 + 1] = 13f + (rr * Math.sin(a)).toFloat() }
            g.poly(0xFFFFC93C.toInt(), *pts); g.dots(dk, 10, 12, 14, 12) },
        "opt" to { g ->
            g.c.save(); g.c.translate(12f, 12f); for (i in 0 until 8) { g.c.save(); g.c.rotate(i * 45f); g.r(-1.5f, -11f, 3f, 5f, 0xFFC9CCD4.toInt()); g.c.restore() }; g.c.restore()
            g.ci(12f, 12f, 7.5f, 0xFFC9CCD4.toInt()); g.hole(12f, 12f, 3f) },
        "lib" to { g ->
            val gold = 0xFFFFC93C.toInt()
            g.rr(6f, 3f, 12f, 9f, 3f, gold); g.r(8f, 11f, 8f, 2f, gold); g.r(11f, 13f, 2f, 4f, gold)
            g.r(3f, 4f, 3f, 5f, gold); g.r(18f, 4f, 3f, 5f, gold); g.hole(4.5f, 6.5f, 0.8f); g.hole(19.5f, 6.5f, 0.8f)
            g.r(7f, 17f, 10f, 2f, 0xFF8A5A2B.toInt()); g.r(6f, 19f, 12f, 2f, 0xFF6B4520.toInt()); g.dots(0xFFFFF1B8.toInt(), 8, 5, 8, 6) },
        "store" to { g ->
            g.r(2f, 4f, 3f, 2f, 0xFFB8BDC7.toInt()); g.poly(0xFF5ED6C6.toInt(), 5f, 6f, 21f, 6f, 19f, 15f, 7f, 15f)
            g.r(8f, 8f, 1f, 5f, 0xFF2E8B83.toInt()); g.r(12f, 8f, 1f, 5f, 0xFF2E8B83.toInt()); g.r(16f, 8f, 1f, 5f, 0xFF2E8B83.toInt())
            g.r(6f, 16f, 13f, 1f, 0xFFB8BDC7.toInt()); g.ci(8f, 19f, 2f, dk); g.ci(17f, 19f, 2f, dk) },
        "all" to { g ->
            g.rr(3f, 6f, 11f, 14f, 2f, 0xFF7D6BFF.toInt()); g.rr(7f, 4f, 11f, 14f, 2f, 0xFF5ED6C6.toInt()); g.rr(11f, 2f, 11f, 14f, 2f, 0xFFFF5C9E.toInt())
            g.r(13f, 4f, 7f, 5f, 0xFFFFFFFF.toInt()) },
        "free" to { g ->
            g.r(3f, 9f, 18f, 12f, 0xFFFF5C9E.toInt()); g.r(2f, 6f, 20f, 4f, 0xFFFF7AB6.toInt()); g.r(11f, 6f, 2f, 15f, 0xFFFFD23F.toInt())
            g.r(7f, 3f, 4f, 3f, 0xFFFFD23F.toInt()); g.r(13f, 3f, 4f, 3f, 0xFFFFD23F.toInt()) },
        // ---- loja ----
        "ports" to { g ->   // disquete: os jogos de PC
            g.rr(3f, 3f, 18f, 18f, 2f, 0xFF3D5AFE.toInt()); g.r(7f, 3f, 10f, 6f, 0xFFC9CCD4.toInt()); g.r(13f, 4f, 2f, 4f, 0xFF3D5AFE.toInt())
            g.r(6f, 12f, 12f, 8f, 0xFFF4F1E8.toInt()); g.r(8f, 14f, 8f, 1f, 0xFFFF5C9E.toInt()); g.r(8f, 17f, 6f, 1f, 0xFFB8BDC7.toInt()); g.r(4f, 18f, 1f, 2f, dk) },
        "dual" to { g ->    // duas telas, como o RG DS
            g.rr(3f, 1f, 18f, 11f, 2f, 0xFF5A6070.toInt()); g.r(5f, 3f, 14f, 7f, blue); g.r(5f, 3f, 14f, 2f, shine)
            g.r(4f, 12f, 16f, 1f, 0xFF3A3F4A.toInt())
            g.rr(3f, 13f, 18f, 10f, 2f, 0xFF6B7180.toInt()); g.r(7f, 15f, 10f, 6f, 0xFFFF7AB8.toInt()); g.r(7f, 15f, 10f, 2f, 0xFFFFB3D6.toInt())
            g.dots(0xFFFFD23F.toInt(), 4, 17, 19, 17) },
        "homebrew" to { g -> // cartucho com coração
            g.r(4f, 2f, 16f, 20f, 0xFF8A93A3.toInt()); g.r(4f, 2f, 16f, 3f, 0xFFB8BDC7.toInt()); g.r(6f, 6f, 12f, 10f, 0xFF2A2D34.toInt())
            g.r(8f, 9f, 3f, 2f, 0xFFFF5C9E.toInt()); g.r(13f, 9f, 3f, 2f, 0xFFFF5C9E.toInt()); g.r(8f, 11f, 8f, 2f, 0xFFFF5C9E.toInt()); g.r(9f, 13f, 6f, 1f, 0xFFFF5C9E.toInt()); g.r(11f, 14f, 2f, 1f, 0xFFFF5C9E.toInt())
            g.r(6f, 18f, 2f, 3f, 0xFFFFD23F.toInt()); g.r(9f, 18f, 2f, 3f, 0xFFFFD23F.toInt()); g.r(12f, 18f, 2f, 3f, 0xFFFFD23F.toInt()); g.r(15f, 18f, 2f, 3f, 0xFFFFD23F.toInt()) },
        "farm" to { g ->    // nabo da horta
            g.r(10f, 2f, 2f, 7f, 0xFF3FB34F.toInt()); g.r(7f, 3f, 3f, 5f, 0xFF52C95F.toInt()); g.r(12f, 3f, 4f, 5f, 0xFF52C95F.toInt())
            g.ci(12f, 14f, 6.5f, 0xFFF4EBD9.toInt()); g.r(9f, 10f, 6f, 3f, 0xFFB57BE0.toInt()); g.r(11f, 19f, 2f, 4f, 0xFFF4EBD9.toInt()); g.dots(0xFFC9B79A.toInt(), 9, 15, 14, 17) },
        "sword" to { g ->
            for (i in 0 until 12) g.r(6f + i, 15f - i, 2f, 2f, if (i % 3 == 0) 0xFFFFFFFF.toInt() else 0xFFC9CCD4.toInt())
            g.r(3f, 15f, 7f, 2f, 0xFFFFD23F.toInt()); g.r(6f, 12f, 2f, 7f, 0xFFFFD23F.toInt()); g.r(3f, 18f, 3f, 3f, 0xFF8A5A2B.toInt()) },
        "atom" to { g ->    // símbolo radioativo
            g.ci(12f, 12f, 10f, 0xFFFFD23F.toInt()); g.p.color = dk
            for (a in intArrayOf(-90, 30, 150)) g.c.drawArc(RectF(4f, 4f, 20f, 20f), a - 30f, 60f, true, g.p)
            g.ci(12f, 12f, 3f, 0xFFFFD23F.toInt()); g.ci(12f, 12f, 1.6f, dk) },
        "castle" to { g ->
            val st = 0xFFB8BDC7.toInt()
            g.r(3f, 8f, 5f, 14f, st); g.r(16f, 8f, 5f, 14f, st); g.r(7f, 11f, 10f, 11f, 0xFFA3A9B5.toInt())
            g.dots(st, 3, 7, 5, 7, 7, 7, 16, 7, 18, 7, 20, 7); g.r(10f, 16f, 4f, 6f, 0xFF6B4520.toInt())
            g.r(11f, 2f, 1f, 9f, dk); g.r(12f, 2f, 5f, 3f, 0xFFE8505F.toInt()) },
        "lambda" to { g ->
            g.ci(12f, 12f, 10.5f, 0xFFF28C1E.toInt()); g.ci(12f, 12f, 8.5f, dk)
            for (i in 0 until 10) g.r(8f + i * 0.8f, 6f + i * 1.2f, 2f, 2f, 0xFFF28C1E.toInt())
            for (i in 0 until 5) g.r(12f - i, 12f + i * 1.3f, 2f, 2f, 0xFFF28C1E.toInt()) },
        "monkey" to { g ->  // balão de fala das aventuras
            g.rr(2f, 4f, 20f, 13f, 4f, 0xFFF4F1E8.toInt()); g.poly(0xFFF4F1E8.toInt(), 6f, 16f, 11f, 16f, 5f, 21f)
            g.r(6f, 10f, 2f, 2f, dk); g.r(11f, 10f, 2f, 2f, dk); g.r(16f, 10f, 2f, 2f, dk) },
        "cave" to { g ->
            g.poly(0xFF8A6A4A.toInt(), 1f, 22f, 8f, 6f, 12f, 10f, 16f, 4f, 23f, 22f); g.poly(0xFFA9835C.toInt(), 8f, 6f, 10f, 8f, 6f, 12f)
            g.rr(9f, 14f, 7f, 8f, 3f, dk); g.dots(0xFFFFD23F.toInt(), 12, 18, 14, 18) },
        // ---- apps ----
        "files" to { g ->   // pasta amarela
            g.rr(2f, 5f, 9f, 4f, 1.5f, 0xFFE09A1E.toInt()); g.rr(2f, 7f, 20f, 13f, 2f, 0xFFFFB800.toInt())
            g.r(3f, 9f, 18f, 1f, 0xFFFFD86B.toInt()); g.r(3f, 18f, 18f, 1f, 0xFFD08A10.toInt()) },
        "apps" to { g ->   // quatro blocos
            g.rr(3f, 3f, 8f, 8f, 2f, 0xFF7B5CFF.toInt()); g.rr(13f, 3f, 8f, 8f, 2f, 0xFF5ED6C6.toInt())
            g.rr(3f, 13f, 8f, 8f, 2f, 0xFFFF5C9E.toInt()); g.rr(13f, 13f, 8f, 8f, 2f, 0xFFFFD23F.toInt())
            g.r(5f, 5f, 3f, 1f, 0x66FFFFFF); g.r(15f, 5f, 3f, 1f, 0x66FFFFFF) },
        "web" to { g ->   // globo
            g.ci(12f, 12f, 9.5f, 0xFF2F8CFF.toInt())
            g.poly(0xFF3FBF6A.toInt(), 6f, 7f, 11f, 5f, 12f, 9f, 9f, 12f, 10f, 16f, 7f, 15f, 5f, 11f)
            g.poly(0xFF3FBF6A.toInt(), 14f, 11f, 18f, 10f, 19f, 14f, 16f, 19f, 14f, 16f)
            g.r(8f, 4f, 5f, 1f, 0x88FFFFFF.toInt()) },
        "music" to { g ->   // nota musical
            g.r(9f, 4f, 2f, 13f, 0xFFF4F1E8.toInt()); g.r(9f, 3f, 11f, 3f, 0xFFF4F1E8.toInt()); g.r(18f, 3f, 2f, 12f, 0xFFF4F1E8.toInt())
            g.ci(7.5f, 17.5f, 3.5f, 0xFFFF5C9E.toInt()); g.ci(16.5f, 15.5f, 3.5f, 0xFFFF5C9E.toInt())
            g.r(6f, 16f, 2f, 1f, 0xFFFFA8CC.toInt()); g.r(15f, 14f, 2f, 1f, 0xFFFFA8CC.toInt()) },
        "chat" to { g ->   // dois balões de conversa
            g.rr(2f, 3f, 14f, 10f, 3f, 0xFF5ED6C6.toInt()); g.poly(0xFF5ED6C6.toInt(), 5f, 12f, 9f, 12f, 4f, 16f)
            g.rr(9f, 9f, 13f, 9f, 3f, 0xFFFFD23F.toInt()); g.poly(0xFFFFD23F.toInt(), 16f, 17f, 20f, 17f, 20f, 21f)
            g.r(5f, 7f, 2f, 2f, dk); g.r(8f, 7f, 2f, 2f, dk); g.r(11f, 7f, 2f, 2f, dk)
            g.r(12f, 13f, 7f, 1f, 0xFF8A6A12.toInt()) },
        "cards" to { g ->   // cartas de baralho
            g.rr(3f, 5f, 12f, 16f, 2f, 0xFFF4F1E8.toInt()); g.rr(9f, 3f, 12f, 16f, 2f, 0xFFFFFFFF.toInt())
            g.r(13f, 7f, 4f, 3f, 0xFFE0434E.toInt()); g.r(12f, 8f, 6f, 3f, 0xFFE0434E.toInt()); g.r(13f, 11f, 4f, 2f, 0xFFE0434E.toInt()); g.r(14f, 13f, 2f, 1f, 0xFFE0434E.toInt())
            g.r(5f, 17f, 2f, 2f, 0xFF2F8CFF.toInt()) },
        "kart" to { g ->
            g.rr(3f, 10f, 18f, 7f, 3f, 0xFFE8505F.toInt()); g.r(8f, 6f, 7f, 5f, 0xFFE8505F.toInt()); g.r(9f, 7f, 5f, 3f, blue)
            g.ci(7f, 18f, 3f, dk); g.ci(17f, 18f, 3f, dk); g.ci(7f, 18f, 1f, 0xFFB8BDC7.toInt()); g.ci(17f, 18f, 1f, 0xFFB8BDC7.toInt()); g.r(19f, 11f, 3f, 2f, 0xFFFFD23F.toInt()) },
    )
}
