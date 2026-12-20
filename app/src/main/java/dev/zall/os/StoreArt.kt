package dev.zall.os

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

/** Arte dos itens da loja: foto do homebrew (do Homebrew Hub) ou capa gerada no visual do ZallOS para os ports. */
object StoreArt {
    private val px = Paint().apply { isFilterBitmap = false }

    /** primeira foto do item (homebrew), ou null enquanto carrega / se não tem */
    fun shot(it: Ports.Item, i: Int, redraw: () -> Unit): Bitmap? = it.shots.getOrNull(i)?.let { u -> Art.remote(u, 480, redraw) }

    /** capa quadrada (ou retangular): foto em pixels nítidos, ou fundo em degradê com o ícone pixel e o nome */
    fun art(ui: Ui, c: Canvas, it: Ports.Item, x: Float, y: Float, w: Float, h: Float, rad: Float, redraw: () -> Unit, name: Boolean = true, shotIndex: Int = 0) {
        val b = if (it.shots.isNotEmpty()) shot(it, shotIndex, redraw) else null
        if (b != null) {
            c.save(); val r = android.graphics.RectF(ui.s(x), ui.s(y), ui.s(x + w), ui.s(y + h))
            val path = android.graphics.Path().apply { addRoundRect(r, ui.s(rad), ui.s(rad), android.graphics.Path.Direction.CW) }; c.clipPath(path)
            ui.round(c, x, y, w, h, rad, 0xFF0E0D12.toInt())
            // cobre a caixa sem deformar
            val k = maxOf(r.width() / b.width, r.height() / b.height)
            val bw = b.width * k; val bh = b.height * k
            c.drawBitmap(b, null, android.graphics.RectF(r.centerX() - bw / 2, r.centerY() - bh / 2, r.centerX() + bw / 2, r.centerY() + bh / 2), px)
            c.restore(); return
        }
        // capa gerada
        val c1 = it.color; val c2 = mix(it.color, 0xFF120F1A.toInt(), 0.62f)
        ui.fill.color = -0x1000000
        ui.fill.shader = LinearGradient(ui.s(x), ui.s(y), ui.s(x + w), ui.s(y + h), c1, c2, Shader.TileMode.CLAMP)
        c.drawRoundRect(android.graphics.RectF(ui.s(x), ui.s(y), ui.s(x + w), ui.s(y + h)), ui.s(rad), ui.s(rad), ui.fill)
        ui.fill.shader = null
        val iconPx = (minOf(w, h) * (if (name) 0.5f else 0.56f))
        PixelIcons.sized(it.icon, ui.s(iconPx).toInt())?.let { bm ->
            val cy = if (name) y + h * 0.42f else y + h / 2
            c.drawBitmap(bm, ui.s(x + w / 2) - bm.width / 2f, ui.s(cy) - bm.height / 2f, px)
        }
        if (name) ui.txt(c, it.name, x + w / 2, y + h - h * 0.1f, (h * 0.11f).coerceIn(9f, 16f), 0xFFFFFFFF.toInt(), maxW = w - 10f, align = Paint.Align.CENTER, weight = 900)
    }

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 255) * (1 - t) + ((b shr s) and 255) * t).toInt() shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }
}
