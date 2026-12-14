package dev.zall.os

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.max
import kotlin.math.min

/** Animações desenhadas no estilo ZallEngine: abertura ao ligar e o cartucho entrando ao abrir um jogo. */
object Anim {
    private fun ease(t: Float) = 1 - (1 - t) * (1 - t)
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t.coerceIn(0f, 1f)

    private fun paper(ui: Ui, c: Canvas, w: Int, h: Int) {
        c.drawColor(0xFFFFFDF7.toInt())
        ui.fill.color = 0x0B000000
        var x = 0f; while (x < w) { c.drawRect(x, 0f, x + ui.s(2f), h.toFloat(), ui.fill); x += ui.s(16f) }
        var y = 0f; while (y < h) { c.drawRect(0f, y, w.toFloat(), y + ui.s(2f), ui.fill); y += ui.s(16f) }
    }

    /** estrela de 4 pontas com contorno de tinta */
    fun star(ui: Ui, c: Canvas, cx: Float, cy: Float, r: Float, scale: Float) {
        if (scale <= 0f) return
        val k = r * scale
        val p = Path().apply {
            moveTo(ui.s(cx), ui.s(cy - k)); lineTo(ui.s(cx + k * .22f), ui.s(cy - k * .22f)); lineTo(ui.s(cx + k), ui.s(cy))
            lineTo(ui.s(cx + k * .22f), ui.s(cy + k * .22f)); lineTo(ui.s(cx), ui.s(cy + k)); lineTo(ui.s(cx - k * .22f), ui.s(cy + k * .22f))
            lineTo(ui.s(cx - k), ui.s(cy)); lineTo(ui.s(cx - k * .22f), ui.s(cy - k * .22f)); close()
        }
        ui.stroke.color = Pal.ink; ui.stroke.strokeWidth = ui.s(4f)
        ui.fill.color = 0xFFFFD23F.toInt()
        c.drawPath(p, ui.fill); c.drawPath(p, ui.stroke)
    }

    /** tela de cima ao ligar: ZallOS cai, amassa e quica; depois a estrelinha */
    fun bootTop(ui: Ui, c: Canvas, w: Int, h: Int, ms: Long) {
        paper(ui, c, w, h)
        val t = ms / 900f
        val y = if (t < .6f) lerp(-260f, 0f, ease(t / .6f)) else 0f
        val sq = when { t < .6f -> 1f; t < .8f -> lerp(.86f, 1.05f, (t - .6f) / .2f); t < 1f -> lerp(1.05f, 1f, (t - .8f) / .2f); else -> 1f }
        val size = 92f
        val tw = ui.width("ZallOS", size)
        c.save()
        c.scale(2f - sq, sq, ui.s(320f), ui.s(250f))
        ui.zallMark(c, 320f - tw / 2, 250f + y, size)
        c.restore()
        val a = ((ms - 900) / 500f).coerceIn(0f, 1f)
        ui.txt(c, "RG DS EDITION", 320f, 290f, 14f, Color.argb((a * 255).toInt(), 122, 132, 148), align = Paint.Align.CENTER)
        val st = ((ms - 700) / 500f).coerceIn(0f, 1f)
        star(ui, c, 320f + tw / 2 + 18f, 160f, 22f, if (st < .5f) st * 2.6f else lerp(1.3f, 1f, (st - .5f) * 2))
    }

    /** tela de baixo ao ligar: consoles desenhados pulando um por um, e "Aperte A" piscando */
    fun bootBottom(ui: Ui, c: Canvas, ctx: Context, w: Int, h: Int, ms: Long, scanning: Boolean = false) {
        paper(ui, c, w, h)
        val ids = listOf("nds", "gba", "snes", "n64", "3ds")
        ids.forEachIndexed { i, id ->
            val t = ((ms - 350 - i * 120) / 450f).coerceIn(0f, 1f)
            if (t <= 0f) return@forEachIndexed
            val s = if (t < .7f) lerp(0f, 1.15f, t / .7f) else lerp(1.15f, 1f, (t - .7f) / .3f)
            val size = 92f * s; val cx = 320f + (i - 2) * 104f; val cy = 210f
            Art.system(ctx, id)?.let { ui.fit(c, it, cx - size / 2, cy - size / 2, size, size) }
        }
        if (ms > 1400 && scanning) {
            // procurando os jogos no cartão: só libera quando terminar
            val dots = ".".repeat(((ms / 400) % 4).toInt())
            ui.txt(c, "Procurando seus jogos no cartão$dots", 320f, 320f, 17f, Pal.ink, align = Paint.Align.CENTER)
            val x = 220f; val bw = 200f; val k = ((ms / 900f) % 1f)
            ui.round(c, x, 340f, bw, 6f, 3f, 0x22000000)
            ui.round(c, x + (bw - 60f) * k, 340f, 60f, 6f, 3f, Pal.accent)
        } else if (ms > 1400 && (ms / 550) % 2 == 0L) ui.txt(c, "Aperte A", 320f, 320f, 17f, Pal.ink, align = Paint.Align.CENTER)
    }

    /**
     * cartucho ao abrir um jogo: cai, quica, espera um instante e desce para dentro do slot; no fim um clarão branco.
     * Duração total: 3 s (o emulador abre aos 2,5 s).
     */
    fun cart(ui: Ui, c: Canvas, ctx: Context, g: Game, w: Int, h: Int, ms: Long) {
        val sys = Catalog.sys(g.sys); val col = sys?.color ?: Pal.accent
        c.drawColor(col)
        ui.fill.color = 0x33FFFFFF; c.drawCircle(ui.s(320f), ui.s(190f), ui.s(300f), ui.fill)
        val p = ms / 3000f
        val ty = when {
            p < .22f -> lerp(-420f, 0f, ease(p / .22f))
            p < .30f -> lerp(0f, -10f, (p - .22f) / .08f)
            p < .38f -> lerp(-10f, 0f, (p - .30f) / .08f)
            p < .58f -> 0f
            p < .64f -> lerp(0f, -18f, (p - .58f) / .06f)
            else -> lerp(-18f, 330f, (p - .64f) / .22f)
        }
        val rot = if (p < .22f) lerp(-8f, 2f, p / .22f) else if (p < .30f) lerp(2f, -1f, (p - .22f) / .08f) else if (p < .38f) lerp(-1f, 0f, (p - .30f) / .08f) else 0f
        val x0 = 205f; val y0 = 40f + ty
        c.save(); c.rotate(rot, ui.s(320f), ui.s(y0 + 150f))
        val body = Path().apply {
            moveTo(ui.s(x0 + 18), ui.s(y0 + 8)); lineTo(ui.s(x0 + 190), ui.s(y0 + 8)); lineTo(ui.s(x0 + 222), ui.s(y0 + 40))
            lineTo(ui.s(x0 + 222), ui.s(y0 + 286)); quadTo(ui.s(x0 + 222), ui.s(y0 + 294), ui.s(x0 + 214), ui.s(y0 + 294))
            lineTo(ui.s(x0 + 16), ui.s(y0 + 294)); quadTo(ui.s(x0 + 8), ui.s(y0 + 294), ui.s(x0 + 8), ui.s(y0 + 286))
            lineTo(ui.s(x0 + 8), ui.s(y0 + 18)); quadTo(ui.s(x0 + 8), ui.s(y0 + 8), ui.s(x0 + 18), ui.s(y0 + 8)); close()
        }
        ui.fill.color = col; c.drawPath(body, ui.fill)
        // sombra do lado direito (como o shadeR da ZallEngine)
        c.save(); c.clipPath(body); ui.fill.color = 0x30000000; c.drawRect(ui.s(x0 + 150), ui.s(y0), ui.s(x0 + 230), ui.s(y0 + 300), ui.fill); c.restore()
        ui.stroke.color = Pal.ink; ui.stroke.strokeWidth = ui.s(7f); c.drawPath(body, ui.stroke)
        ui.stroke.strokeWidth = ui.s(5f); ui.stroke.strokeCap = Paint.Cap.ROUND
        for (i in 0..4) c.drawLine(ui.s(x0 + 40 + i * 22), ui.s(y0 + 24), ui.s(x0 + 40 + i * 22), ui.s(y0 + 46), ui.stroke)
        ui.round(c, x0 + 18, y0 + 58, 194f, 226f, 14f, 0xFFFFFDF7.toInt())
        ui.border(c, x0 + 18, y0 + 58, 194f, 226f, 14f, Pal.ink, 7f)
        val cover = if (g.pkg != null) Art.appIcon(ctx, g.pkg) else Art.media(g, Scraper.Kind.COVER, 360)
        if (cover != null) ui.boxArt(c, cover, x0 + 26, y0 + 66, 178f, 178f, 6f, center = true) else ui.generatedCover(c, g, col, x0 + 26, y0 + 66, 178f)
        ui.border(c, x0 + 26, y0 + 66, 178f, 178f, 8f, Pal.ink, 4f)
        val name = if (g.title.length > 22) g.title.take(21) + "…" else g.title
        ui.inked(c, name, x0 + 115 - ui.width(name, 15f) / 2, y0 + 270, 15f, Color.WHITE, 4f)
        c.restore()
        // slot onde o cartucho entra
        ui.round(c, 150f, 446f, 340f, 40f, 14f, Pal.ink)
        ui.round(c, 160f, 452f, 320f, 6f, 3f, 0xFF2B2F38.toInt())
        // clarão
        val f = when { p < .82f -> 0f; p < .9f -> (p - .82f) / .08f; else -> max(0f, 1 - (p - .9f) / .1f) }
        if (f > 0f) { ui.fill.color = Color.argb((min(1f, f) * 255).toInt(), 255, 255, 255); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), ui.fill) }
    }
}
