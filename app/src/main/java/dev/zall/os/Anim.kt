package dev.zall.os

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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

    /** estrela de 5 pontas (favorito): preenchimento + contorno */
    fun star5(ui: Ui, c: Canvas, cx: Float, cy: Float, r: Float, fillCol: Int, line: Int) {
        val p = Path()
        for (i in 0 until 10) { val rr = if (i % 2 == 0) r else r * .45f; val a = Math.toRadians(-90.0 + i * 36.0)
            val x = ui.s(cx + (rr * Math.cos(a)).toFloat()); val y = ui.s(cy + (rr * Math.sin(a)).toFloat()); if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
        p.close()
        if (fillCol != 0) { ui.fill.color = fillCol; c.drawPath(p, ui.fill) }
        ui.stroke.color = line; ui.stroke.strokeWidth = ui.s(2f); c.drawPath(p, ui.stroke)
    }

    // ---------- intro colorida: formas 3D flutuando (cruz do direcional e botões), no tema claro ou escuro ----------
    private fun scene(ui: Ui, c: Canvas, w: Int, h: Int, ms: Long, seed: Int) {
        c.drawColor(if (Pal.dark) 0xFF14121C.toInt() else 0xFFFBF8FB.toInt())
        fun glow(x: Float, y: Float, r: Float, col: Int) {
            ui.fill.color = -0x1000000; ui.fill.shader = android.graphics.RadialGradient(ui.s(x), ui.s(y), ui.s(r), col, col and 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(ui.s(x), ui.s(y), ui.s(r), ui.fill); ui.fill.shader = null }
        val al = if (Pal.dark) 0x38 else 0x40
        glow(80f, 80f, 300f, (al shl 24) or 0xFF5C9E); glow(600f, 440f, 320f, (al shl 24) or 0x5C8CFF); glow(560f, 40f, 200f, (al shl 24) or 0x5ED6C6)
        val t = ms / 1000.0
        // (x, y, tamanho, tipo 0=cruz 1=botões, giro, fase)
        val items = if (seed == 0) listOf(
            floatArrayOf(70f, 90f, 58f, 0f, -18f, 0f), floatArrayOf(560f, 70f, 34f, 0f, 22f, 1f), floatArrayOf(590f, 330f, 50f, 1f, 0f, 2f),
            floatArrayOf(60f, 390f, 44f, 1f, 0f, 3f), floatArrayOf(150f, 250f, 24f, 0f, 30f, 4f), floatArrayOf(500f, 420f, 28f, 0f, -25f, 5f),
            floatArrayOf(470f, 180f, 18f, 1f, 0f, 6f), floatArrayOf(250f, 440f, 20f, 0f, 12f, 7f))
        else listOf(
            floatArrayOf(60f, 70f, 44f, 1f, 0f, 1f), floatArrayOf(585f, 90f, 52f, 0f, 20f, 2f), floatArrayOf(560f, 400f, 40f, 1f, 0f, 3f),
            floatArrayOf(80f, 400f, 50f, 0f, -22f, 4f), floatArrayOf(330f, 455f, 22f, 0f, 15f, 5f), floatArrayOf(330f, 30f, 18f, 1f, 0f, 6f))
        for (it in items) {
            val fl = (Math.sin(t * 1.4 + it[5]) * 6).toFloat(); val rot = it[4] + (Math.sin(t * .8 + it[5]) * 6).toFloat()
            val ap = ((ms - 150 - it[5] * 70) / 450f).coerceIn(0f, 1f)
            if (ap <= 0f) continue
            val sc = if (ap < .7f) lerp(0f, 1.12f, ap / .7f) else lerp(1.12f, 1f, (ap - .7f) / .3f)
            c.save(); c.translate(ui.s(it[0]), ui.s(it[1] + fl)); c.rotate(rot); c.scale(sc, sc)
            if (it[3] == 0f) plus3d(ui, c, it[2]) else buttons3d(ui, c, it[2])
            c.restore()
        }
    }

    /** cruz do direcional com volume: sombra, lateral escura e face com degradê rosa→laranja */
    private fun plus3d(ui: Ui, c: Canvas, size: Float) {
        val a = ui.s(size / 2); val b = ui.s(size / 6.2f); val rr = ui.s(size / 14f); val d = ui.s(size / 9f)
        fun cross(dx: Float, dy: Float) = Path().apply {
            addRoundRect(android.graphics.RectF(-a + dx, -b + dy, a + dx, b + dy), rr, rr, Path.Direction.CW)
            addRoundRect(android.graphics.RectF(-b + dx, -a + dy, b + dx, a + dy), rr, rr, Path.Direction.CW) }
        ui.fill.color = 0x26000000; c.drawPath(cross(d * .6f, d * 1.8f), ui.fill)
        ui.fill.color = 0xFFC2335F.toInt(); c.drawPath(cross(0f, d), ui.fill)
        ui.fill.color = -0x1000000; ui.fill.shader = android.graphics.LinearGradient(-a, -a, a, a, 0xFFFF6FA5.toInt(), 0xFFFF8A4C.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawPath(cross(0f, 0f), ui.fill); ui.fill.shader = null
        ui.fill.color = 0x40FFFFFF; c.drawRoundRect(android.graphics.RectF(-b * .7f, -a + b * .3f, b * .7f, -a + b * 1.1f), rr, rr, ui.fill)
    }

    /** quatro botões redondos azuis com brilho */
    private fun buttons3d(ui: Ui, c: Canvas, size: Float) {
        val r = ui.s(size / 4.6f); val o = ui.s(size / 3.1f)
        for ((x, y) in listOf(0f to -o, o to 0f, 0f to o, -o to 0f)) {
            ui.fill.color = 0x22000000; c.drawCircle(x + r * .2f, y + r * .55f, r, ui.fill)
            ui.fill.color = 0xFF3D63D9.toInt(); c.drawCircle(x, y + r * .22f, r, ui.fill)
            ui.fill.color = -0x1000000; ui.fill.shader = android.graphics.RadialGradient(x - r * .35f, y - r * .4f, r * 1.4f, 0xFF8FD8FF.toInt(), 0xFF4F7BF0.toInt(), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, ui.fill); ui.fill.shader = null
            ui.fill.color = 0x66FFFFFF; c.drawCircle(x - r * .35f, y - r * .4f, r * .28f, ui.fill)
        }
    }

    /** símbolo do ZallOS: losango com degradê roxo→rosa, um Z em pixels e um quadradinho verde‑água; respira e brilha de leve */
    fun mark(ui: Ui, c: Canvas, cx: Float, cy: Float, k: Float, ms: Long = 0L) {
        val t = ms / 1000.0
        val tilt = (Math.sin(t * 1.1) * 4).toFloat(); val breathe = 1f + (Math.sin(t * 2.2) * 0.025).toFloat()
        val half = 46f * k * breathe
        c.save(); c.rotate(45f + tilt, ui.s(cx), ui.s(cy))
        val r = RectF(ui.s(cx - half), ui.s(cy - half), ui.s(cx + half), ui.s(cy + half))
        ui.fill.color = 0x33000000; c.drawRoundRect(RectF(r.left + ui.s(4f), r.top + ui.s(6f), r.right + ui.s(4f), r.bottom + ui.s(6f)), ui.s(18f * k), ui.s(18f * k), ui.fill)
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.LinearGradient(r.left, r.top, r.right, r.bottom, 0xFF8B6BFF.toInt(), 0xFFFF5C9E.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(r, ui.s(18f * k), ui.s(18f * k), ui.fill); ui.fill.shader = null
        // faixa de brilho passando a cada 3 s
        val ph = ((t % 3.0) / 1.2).toFloat()
        if (ph < 1f) {
            c.save(); c.clipPath(Path().apply { addRoundRect(r, ui.s(18f * k), ui.s(18f * k), Path.Direction.CW) })
            val sx = r.left + (r.width() + ui.s(60f)) * ph - ui.s(30f)
            ui.fill.color = -0x1000000
            ui.fill.shader = android.graphics.LinearGradient(sx - ui.s(18f), 0f, sx + ui.s(18f), 0f, intArrayOf(0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(sx - ui.s(18f), r.top, sx + ui.s(18f), r.bottom, ui.fill); ui.fill.shader = null
            c.restore()
        }
        c.restore()
        // Z em pixels (sem girar)
        val z = arrayOf("11111", "00011", "00110", "01100", "11000", "11111")
        val p = 8.5f * k * breathe; val zx = cx - 2.5f * p; val zy = cy - 3f * p
        ui.fill.color = Color.WHITE
        z.forEachIndexed { y, row -> row.forEachIndexed { x, v -> if (v == '1') c.drawRect(ui.s(zx + x * p), ui.s(zy + y * p), ui.s(zx + (x + 1) * p), ui.s(zy + (y + 1) * p), ui.fill) } }
        // quadradinho verde‑água que flutua no canto
        val fy = (Math.sin(t * 1.7 + 1) * 3).toFloat()
        ui.round(c, cx + 38f * k, cy + 30f * k + fy, 20f * k, 20f * k, 6f * k, 0xFF5ED6C6.toInt())
    }

    /** tela de cima ao ligar: formas coloridas aparecem, o ícone pula e o nome ZallOS entra embaixo */
    fun bootTop(ui: Ui, c: Canvas, w: Int, h: Int, ms: Long) {
        scene(ui, c, w, h, ms, 0)
        val t = ((ms - 250) / 700f).coerceIn(0f, 1f)
        val k = if (t < .6f) lerp(0f, 1.15f, ease(t / .6f)) else lerp(1.15f, 1f, (t - .6f) / .4f)
        if (k > 0f) mark(ui, c, 320f, 170f, k, ms)
        val a = ((ms - 800) / 450f).coerceIn(0f, 1f)
        if (a > 0f) {
            val size = 64f; val tw = ui.width("ZallOS", size, 1000)
            val dy = lerp(24f, 0f, ease(a))
            ui.txt(c, "Zall", 320f - tw / 2, 330f + dy, size, Color.argb((a * 255).toInt(), 0x7B, 0x5C, 0xFF), weight = 1000)
            ui.txt(c, "OS", 320f - tw / 2 + ui.width("Zall", size, 1000), 330f + dy, size, if (Pal.dark) Color.argb((a * 255).toInt(), 255, 255, 255) else Color.argb((a * 255).toInt(), 0x1C, 0x1A, 0x24), weight = 1000)
            // selo "RG DS" em pílula com degradê
            val pw = 110f; val px = 320f + tw / 2 + 10f - pw / 2 - 30f
            c.save(); c.rotate(-4f, ui.s(px + pw / 2), ui.s(372f))
            ui.fill.color = -0x1000000; ui.fill.shader = android.graphics.LinearGradient(ui.s(px), 0f, ui.s(px + pw), 0f, 0xFFFF5C9E.toInt(), 0xFF7B5CFF.toInt(), android.graphics.Shader.TileMode.CLAMP)
            ui.fill.alpha = (a * 255).toInt()
            c.drawRoundRect(android.graphics.RectF(ui.s(px), ui.s(354f + dy), ui.s(px + pw), ui.s(388f + dy)), ui.s(12f), ui.s(12f), ui.fill)
            ui.fill.shader = null; ui.fill.alpha = 255
            ui.txt(c, "RG DS", px + pw / 2, 378f + dy, 18f, Color.argb((a * 255).toInt(), 255, 255, 255), align = Paint.Align.CENTER, weight = 900)
            c.restore()
        }
    }

    /** tela de baixo ao ligar: consoles pulando um por um e "Aperte A" numa pílula de vidro */
    fun bootBottom(ui: Ui, c: Canvas, ctx: Context, w: Int, h: Int, ms: Long, scanning: Boolean = false) {
        scene(ui, c, w, h, ms, 1)
        // boas-vindas com o nome do perfil, entrando de baixo e flutuando devagar
        val t = ((ms - 300) / 700f).coerceIn(0f, 1f); val e = 1f - (1f - t) * (1f - t) * (1f - t)
        if (t > 0f) {
            val dy = (1f - e) * 30f + (Math.sin(ms / 900.0) * 3).toFloat()
            val a = (e * 255).toInt()
            val tc = if (Pal.dark) 0xFFFFFF else 0x22293A
            val nm = Store(ctx).profileName.trim()
            if (nm.isEmpty()) ui.txt(c, "Bem-vindo!", 320f, 210f + dy, 44f, (a shl 24) or tc, align = Paint.Align.CENTER, weight = 900)
            else {
                ui.txt(c, "Bem-vindo,", 320f, 168f + dy, 22f, ((a * 3 / 4) shl 24) or tc, align = Paint.Align.CENTER, weight = 700)
                ui.txt(c, nm, 320f, 228f + dy, 52f, (a shl 24) or (Pal.accent and 0xFFFFFF), maxW = 560f, align = Paint.Align.CENTER, weight = 900)
            }
        }
        if (ms <= 1400) return
        val msg = if (scanning) "Procurando seus jogos no cartão" + ".".repeat(((ms / 400) % 4).toInt()) else "Aperte  A  para começar"
        val tw = ui.width(msg, 16f, 900) + 48f
        val pulse = if (scanning) 1f else (0.75f + 0.25f * Math.sin(ms / 300.0).toFloat())
        ui.round(c, 320f - tw / 2, 296f, tw, 44f, 22f, Pal.glass); ui.border(c, 320f - tw / 2, 296f, tw, 44f, 22f, Pal.edge, 1f)
        val tc = if (Pal.dark) Color.WHITE else 0xFF22293A.toInt()
        ui.txt(c, msg, 320f, 324f, 16f, (((pulse * 255).toInt()) shl 24) or (tc and 0xFFFFFF), align = Paint.Align.CENTER, weight = 900)
        if (scanning) { val x = 240f; val bw = 160f; val k = ((ms / 900f) % 1f)
            ui.round(c, x, 352f, bw, 5f, 2.5f, Pal.track); ui.round(c, x + (bw - 50f) * k, 352f, 50f, 5f, 2.5f, Pal.accent) }
    }

    /** forma da mídia de cada sistema: largura, altura, cor do corpo, retângulo do rótulo (x, y, l, a) e tipo */
    private class Media(val w: Float, val h: Float, val body: Int, val lx: Float, val ly: Float, val lw: Float, val lh: Float, val kind: Int, val style: String = "")
    private fun mediaFor(sys: String): Media = when (sys) {
        "ps1", "psx", "scd", "segacd", "saturn", "dc", "ps2", "pce-cd" -> Media(300f, 300f, 0xFFC9CCD4.toInt(), 0f, 0f, 0f, 0f, 1)
        "psp" -> Media(260f, 260f, 0xFF2E3138.toInt(), 0f, 0f, 0f, 0f, 1)
        // Super Nintendo: cinza claro, largo, rótulo em cima, recortes nas laterais e frisos embaixo
        "snes", "sfc" -> Media(260f, 200f, 0xFFB9BDC7.toInt(), 40f, 30f, 180f, 104f, 0, "snes")
        "n64" -> Media(230f, 210f, 0xFF4C5059.toInt(), 38f, 40f, 154f, 120f, 2, "n64")
        // NES: alto e cinza, rótulo em cima e a área de frisos com a seta embaixo
        "nes" -> Media(200f, 250f, 0xFF9EA2AC.toInt(), 22f, 22f, 156f, 128f, 0, "nes")
        // Mega Drive: preto, quinas chanfradas em cima, rótulo grande
        "md", "genesis" -> Media(220f, 190f, 0xFF1E2025.toInt(), 22f, 34f, 176f, 118f, 6, "md")
        "gb" -> Media(160f, 180f, 0xFFBDBCB4.toInt(), 20f, 40f, 120f, 100f, 3, "gb")
        "gbc" -> Media(160f, 180f, 0xFF2A2D34.toInt(), 20f, 40f, 120f, 100f, 3, "gb")
        "gba" -> Media(210f, 130f, 0xFF8D8FA6.toInt(), 25f, 26f, 160f, 82f, 0, "gba")
        "nds", "3ds" -> Media(150f, 170f, if (sys == "3ds") 0xFFD9DCE3.toInt() else 0xFF5A5F6A.toInt(), 15f, 30f, 120f, 108f, 4, "nds")
        else -> Media(180f, 240f, 0xFF3A3E48.toInt(), 10f, 10f, 160f, 220f, 5)   // apps e arcade: a capa
    }

    /** abrir um jogo: a mídia do sistema (fita, cartão ou disco) entra, flutua e desce na fenda; depois uma luz na cor do tema. 3 s. */
    fun cart(ui: Ui, c: Canvas, ctx: Context, g: Game, w: Int, h: Int, ms: Long) {
        val p = ms / 3000f
        // fundo: arte do jogo escurecida, senão o fundo do tema
        val bg = if (g.pkg == null) Art.backdrop(g, w, h) else null
        if (bg != null) { c.drawBitmap(bg, 0f, 0f, null); ui.fill.color = Pal.veil; c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), ui.fill) } else ui.background(c, w, h)
        val m = mediaFor(g.sys)
        val cover = if (g.pkg != null) Art.appIcon(ctx, g.pkg) else Art.media(g, Scraper.Kind.COVER, 360)
        val logo = if (g.pkg == null) Art.media(g, Scraper.Kind.LOGO, 480) else null

        // nome do jogo numa pílula de vidro no alto
        val ta = ((ms - 200) / 400f).coerceIn(0f, 1f) * (1f - ((p - .8f) / .1f).coerceIn(0f, 1f))
        if (ta > 0f) {
            val name = if (g.title.length > 34) g.title.take(33) + "…" else g.title
            val tw = ui.width(name, 16f, 900) + 40f
            ui.round(c, 320f - tw / 2, 18f, tw, 38f, 19f, (((Pal.glass ushr 24) * ta).toInt() shl 24) or (Pal.glass and 0xFFFFFF))
            ui.txt(c, name, 320f, 43f, 16f, ((ta * 255).toInt() shl 24) or (Pal.text and 0xFFFFFF), align = Paint.Align.CENTER, weight = 900)
        }

        // fenda brilhando embaixo
        val slotY = 438f
        val sa = ((ms - 300) / 400f).coerceIn(0f, 1f)
        ui.round(c, 170f, slotY, 300f, 10f, 5f, ((0xAA * sa).toInt() shl 24) or 0x0C0E12)
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.RadialGradient(ui.s(320f), ui.s(slotY + 5f), ui.s(170f), (((0x66 * sa).toInt()) shl 24) or (Pal.accent and 0xFFFFFF), Pal.accent and 0xFFFFFF, android.graphics.Shader.TileMode.CLAMP)
        c.drawOval(RectF(ui.s(150f), ui.s(slotY - 30f), ui.s(490f), ui.s(slotY + 40f)), ui.fill); ui.fill.shader = null
        ui.round(c, 180f, slotY + 3f, 280f, 3f, 1.5f, (((0xFF * sa).toInt()) shl 24) or (Pal.accent and 0xFFFFFF))

        // movimento: entra (com quique), flutua, desce na fenda
        val enter = (p / .22f).coerceIn(0f, 1f)
        val back = 1.70158f; val e1 = enter - 1f
        val pop = 1f + (back + 1f) * e1 * e1 * e1 + back * e1 * e1          // ease-out-back
        val bob = (Math.sin(ms / 420.0) * 5).toFloat()
        val ins = ((p - .58f) / .22f).coerceIn(0f, 1f); val insE = ins * ins
        val cy = 232f + bob * (1f - ins) + insE * (slotY + 20f - 232f + m.h * .5f) + (1f - pop) * 160f
        val sc = (0.55f + 0.45f * pop).coerceAtLeast(0.01f)
        val tilt = (1f - enter) * -10f + (Math.sin(ms / 700.0) * 2).toFloat() * (1f - ins)

        // sombra
        ui.fill.color = ((0x40 * (1f - ins)).toInt()) shl 24
        c.drawOval(RectF(ui.s(320f - m.w * .38f * sc), ui.s(410f), ui.s(320f + m.w * .38f * sc), ui.s(424f)), ui.fill)

        c.save()
        if (ins > 0f) c.clipRect(0f, 0f, w.toFloat(), ui.s(slotY + 4f))   // some dentro da fenda
        c.translate(ui.s(320f), ui.s(cy)); c.rotate(tilt); c.scale(sc, sc)
        if (m.kind == 1) disc(ui, c, m, cover, ms, ins) else cartridge(ui, c, m, cover, logo, g)
        c.restore()

        // luz final: o fundo do tema com um brilho na cor de destaque, para a tela do emulador entrar limpa
        val f = ((p - .8f) / .12f).coerceIn(0f, 1f)
        if (f > 0f) {
            ui.fill.color = (((f * 255).toInt()) shl 24) or (Pal.bg and 0xFFFFFF); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), ui.fill)
            ui.fill.color = -0x1000000
            ui.fill.shader = android.graphics.RadialGradient(ui.s(320f), ui.s(slotY), ui.s(360f * f + 1f), (((0x70 * (1f - f)).toInt()) shl 24) or (Pal.accent and 0xFFFFFF), Pal.accent and 0xFFFFFF, android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), ui.fill); ui.fill.shader = null
        }
    }

    /** fita / cartão: corpo com volume, frisos, rótulo com a logo (ou a capa) do jogo, brilho na quina */
    private fun cartridge(ui: Ui, c: Canvas, m: Media, cover: android.graphics.Bitmap?, logo: android.graphics.Bitmap?, g: Game) {
        val x = -m.w / 2; val y = -m.h / 2
        fun R(l: Float, t: Float, r: Float, b: Float) = RectF(ui.s(l), ui.s(t), ui.s(r), ui.s(b))
        val body = Path()
        when (m.kind) {
            2 -> { // N64: topo mais largo, base afunilada
                body.moveTo(ui.s(x), ui.s(y + 14f)); body.quadTo(ui.s(x), ui.s(y), ui.s(x + 14f), ui.s(y))
                body.lineTo(ui.s(x + m.w - 14f), ui.s(y)); body.quadTo(ui.s(x + m.w), ui.s(y), ui.s(x + m.w), ui.s(y + 14f))
                body.lineTo(ui.s(x + m.w - 14f), ui.s(y + m.h)); body.lineTo(ui.s(x + 14f), ui.s(y + m.h)); body.close() }
            3 -> { // Game Boy: quina de cima à direita cortada
                body.moveTo(ui.s(x + 10f), ui.s(y)); body.lineTo(ui.s(x + m.w - 26f), ui.s(y)); body.lineTo(ui.s(x + m.w), ui.s(y + 26f))
                body.lineTo(ui.s(x + m.w), ui.s(y + m.h - 8f)); body.quadTo(ui.s(x + m.w), ui.s(y + m.h), ui.s(x + m.w - 8f), ui.s(y + m.h))
                body.lineTo(ui.s(x + 8f), ui.s(y + m.h)); body.quadTo(ui.s(x), ui.s(y + m.h), ui.s(x), ui.s(y + m.h - 8f))
                body.lineTo(ui.s(x), ui.s(y + 10f)); body.quadTo(ui.s(x), ui.s(y), ui.s(x + 10f), ui.s(y)); body.close() }
            6 -> { // Mega Drive: quinas de cima chanfradas
                body.moveTo(ui.s(x + 22f), ui.s(y)); body.lineTo(ui.s(x + m.w - 22f), ui.s(y)); body.lineTo(ui.s(x + m.w), ui.s(y + 22f))
                body.lineTo(ui.s(x + m.w), ui.s(y + m.h - 10f)); body.quadTo(ui.s(x + m.w), ui.s(y + m.h), ui.s(x + m.w - 10f), ui.s(y + m.h))
                body.lineTo(ui.s(x + 10f), ui.s(y + m.h)); body.quadTo(ui.s(x), ui.s(y + m.h), ui.s(x), ui.s(y + m.h - 10f)); body.lineTo(ui.s(x), ui.s(y + 22f)); body.close() }
            else -> body.addRoundRect(R(x, y, x + m.w, y + m.h), ui.s(if (m.kind == 4) 12f else 16f), ui.s(if (m.kind == 4) 12f else 16f), Path.Direction.CW)
        }
        // GBA: o ressalto no meio do topo
        if (m.style == "gba") body.addRoundRect(R(x + m.w * .3f, y - 10f, x + m.w * .7f, y + 12f), ui.s(8f), ui.s(8f), Path.Direction.CW)
        // lateral (volume) e corpo com degradê
        c.save(); c.translate(0f, ui.s(8f)); ui.fill.color = darker(m.body, .62f); c.drawPath(body, ui.fill); c.restore()
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.LinearGradient(0f, ui.s(y), 0f, ui.s(y + m.h), lighter(m.body, 1.15f), darker(m.body, .85f), android.graphics.Shader.TileMode.CLAMP)
        c.drawPath(body, ui.fill); ui.fill.shader = null
        // detalhes da fita clássica de cada console
        val dk = darker(m.body, .72f); val lt = lighter(m.body, 1.18f)
        when (m.style) {
            "snes" -> {
                // recortes nas laterais e frisos horizontais embaixo do rótulo
                ui.round(c, x - 2f, y + 56f, 14f, 46f, 5f, dk); ui.round(c, x + m.w - 12f, y + 56f, 14f, 46f, 5f, dk)
                for (i in 0 until 4) ui.round(c, x + 46f, y + 148f + i * 10f, m.w - 92f, 4f, 2f, dk)
                ui.round(c, x + 20f, y + 8f, m.w - 40f, 4f, 2f, lt)
            }
            "nes" -> {
                // área de frisos com a seta para baixo
                for (i in 0 until 7) ui.round(c, x + 20f, y + 166f + i * 10f, m.w - 40f, 4f, 2f, dk)
                ui.fill.color = dk; val ax = x + m.w / 2; val ay = y + 156f
                c.drawPath(Path().apply { moveTo(ui.s(ax - 14f), ui.s(ay - 6f)); lineTo(ui.s(ax + 14f), ui.s(ay - 6f)); lineTo(ui.s(ax), ui.s(ay + 6f)); close() }, ui.fill)
            }
            "md" -> {
                // faixas em cima e os dois encaixes embaixo
                ui.round(c, x + 30f, y + 10f, m.w - 60f, 4f, 2f, 0xFF3A3D45.toInt()); ui.round(c, x + 30f, y + 18f, m.w - 60f, 3f, 1.5f, 0xFF33363D.toInt())
                ui.round(c, x + 16f, y + m.h - 22f, 34f, 10f, 4f, 0xFF0E0F12.toInt()); ui.round(c, x + m.w - 50f, y + m.h - 22f, 34f, 10f, 4f, 0xFF0E0F12.toInt())
            }
            "n64" -> for (i in 0 until 6) { ui.round(c, x + 14f, y + 44f + i * 18f, 14f, 6f, 3f, dk); ui.round(c, x + m.w - 28f, y + 44f + i * 18f, 14f, 6f, 3f, dk) }
            "gb" -> {
                // faixa de cima com a seta, como nas fitas de Game Boy
                ui.round(c, x + 14f, y + 10f, m.w - 52f, 18f, 4f, dk)
                ui.fill.color = lt; val ax = x + 26f; val ay = y + 19f
                c.drawPath(Path().apply { moveTo(ui.s(ax - 6f), ui.s(ay - 5f)); lineTo(ui.s(ax + 6f), ui.s(ay - 5f)); lineTo(ui.s(ax), ui.s(ay + 5f)); close() }, ui.fill)
            }
            "gba" -> for (i in 0 until 3) ui.round(c, x + m.w / 2 - 22f + i * 16f, y - 4f, 10f, 3f, 1.5f, dk)
            "nds" -> { ui.round(c, x + m.w - 22f, y + 6f, 14f, 10f, 3f, dk); for (i in 0 until 4) ui.round(c, x + 18f + i * 12f, y + 8f, 8f, 4f, 2f, dk) }
            else -> if (m.kind != 4 && m.kind != 5) for (i in 0 until 5) ui.round(c, x + m.w / 2 - 50f + i * 22f, y + 8f, 12f, 4f, 2f, darker(m.body, .78f))
        }
        // rótulo
        if (m.lw > 0f) {
            val lx = x + m.lx; val ly = y + m.ly
            ui.round(c, lx - 3f, ly - 3f, m.lw + 6f, m.lh + 6f, 10f, darker(m.body, .7f))
            ui.round(c, lx, ly, m.lw, m.lh, 8f, 0xFF15171C.toInt())
            if (cover != null) ui.bitmap(c, cover, lx, ly, m.lw, m.lh, 8f, cover = true)
            else { ui.round(c, lx, ly, m.lw, m.lh, 8f, Catalog.sys(g.sys)?.color ?: Pal.accent); ui.wrapUp(c, g.title, lx + 10f, ly + m.lh - 12f, 14f, Color.WHITE, m.lw - 20f, 16f, lines = 3) }
            // logo do jogo por cima, na faixa de baixo do rótulo
            if (logo != null && m.kind != 5) {
                ui.fill.color = 0x99000000.toInt(); c.drawRoundRect(R(lx, ly + m.lh * .62f, lx + m.lw, ly + m.lh), ui.s(8f), ui.s(8f), ui.fill)
                val k = minOf((m.lw - 16f) / logo.width, (m.lh * .34f) / logo.height)
                val lw = logo.width * k; val lh = logo.height * k
                c.drawBitmap(logo, null, R(lx + (m.lw - lw) / 2, ly + m.lh * .81f - lh / 2, lx + (m.lw + lw) / 2, ly + m.lh * .81f + lh / 2), ui.fill.apply { color = -0x1000000 })
            }
        }
        // brilho na quina de cima
        c.save(); c.clipPath(body)
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.LinearGradient(ui.s(x), ui.s(y), ui.s(x + m.w * .5f), ui.s(y + m.h * .5f), 0x33FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
        c.drawPath(body, ui.fill); ui.fill.shader = null; c.restore()
    }

    /** disco: prateado com reflexo arco‑íris, a capa impressa em anel, furo no meio; gira (mais rápido ao entrar) */
    private fun disc(ui: Ui, c: Canvas, m: Media, cover: android.graphics.Bitmap?, ms: Long, ins: Float) {
        val r = m.w / 2
        c.save(); c.rotate((ms / 1000f) * (90f + ins * 900f))
        ui.fill.color = 0x40000000; c.drawCircle(ui.s(4f), ui.s(8f), ui.s(r), ui.fill)
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.SweepGradient(0f, 0f, intArrayOf(0xFFE6E8EE.toInt(), 0xFFB5E8FF.toInt(), 0xFFF2C6FF.toInt(), 0xFFFFF1B8.toInt(), 0xFFC9CCD4.toInt(), 0xFFE6E8EE.toInt()), null)
        c.drawCircle(0f, 0f, ui.s(r), ui.fill); ui.fill.shader = null
        // capa impressa no disco (anel)
        if (cover != null) {
            c.save()
            val ring = Path().apply { addCircle(0f, 0f, ui.s(r - 8f), Path.Direction.CW); addCircle(0f, 0f, ui.s(r * .3f), Path.Direction.CCW) }
            c.clipPath(ring)
            ui.bitmap(c, cover, -(r - 8f), -(r - 8f), (r - 8f) * 2, (r - 8f) * 2, 0f, cover = true)
            c.restore()
        } else { ui.fill.color = m.body; c.drawCircle(0f, 0f, ui.s(r - 8f), ui.fill) }
        // reflexo
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.LinearGradient(ui.s(-r), ui.s(-r), ui.s(r), ui.s(r), intArrayOf(0x00FFFFFF, 0x40FFFFFF, 0x00FFFFFF), floatArrayOf(.35f, .5f, .65f), android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, ui.s(r - 8f), ui.fill); ui.fill.shader = null
        c.restore()
        // miolo transparente e furo (não giram)
        ui.fill.color = 0xCCD8DCE4.toInt(); c.drawCircle(0f, 0f, ui.s(r * .3f), ui.fill)
        ui.fill.color = 0xFF9AA0AC.toInt(); c.drawCircle(0f, 0f, ui.s(r * .17f), ui.fill)
        ui.fill.color = Pal.bg; c.drawCircle(0f, 0f, ui.s(r * .09f), ui.fill)
    }

    private fun darker(col: Int, k: Float) = Color.rgb((Color.red(col) * k).toInt(), (Color.green(col) * k).toInt(), (Color.blue(col) * k).toInt())
    private fun lighter(col: Int, k: Float) = Color.rgb((Color.red(col) * k).toInt().coerceAtMost(255), (Color.green(col) * k).toInt().coerceAtMost(255), (Color.blue(col) * k).toInt().coerceAtMost(255))
}
