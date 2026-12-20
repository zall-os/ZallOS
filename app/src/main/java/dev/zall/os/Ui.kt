package dev.zall.os

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface

/** Cores do tema (claro/escuro), iguais às do protótipo. */
object Pal {
    var dark = false
    /** tema Liso: sem quadriculado, com bolas grandes no fundo */
    var liso = false
    /** visual novo (Hub): escuro, vidro translúcido e seleção verde‑água em todas as telas */
    var hub = false
    private val hd get() = hub && dark
    private val hl get() = hub && !dark
    val bg get() = if (hd) 0xFF121418.toInt() else if (hl) 0xFFF3F4F7.toInt() else if (dark) 0xFF1B1F27.toInt() else 0xFFEEF1F5.toInt()
    val line get() = if (dark) 0x09FFFFFF else 0x0B000000
    val card get() = if (hd) 0xB31E2229.toInt() else if (hl) 0xCCFFFFFF.toInt() else if (dark) 0xFF262C37.toInt() else Color.WHITE
    val text get() = if (hd) Color.WHITE else if (dark) 0xFFE8ECF2.toInt() else 0xFF22293A.toInt()
    val muted get() = if (hd) 0xFFB9C2CC.toInt() else if (hl) 0xFF677285.toInt() else if (dark) 0xFF8D97A8.toInt() else 0xFF7A8494.toInt()
    val track get() = if (hd) 0x33FFFFFF else if (hl) 0x1A000000 else if (dark) 0xFF323946.toInt() else 0xFFE3E8EF.toInt()
    val bar get() = if (hub) 0x00000000 else if (dark) 0xEE20252F.toInt() else 0xEEFFFFFF.toInt()
    /** paleta de cores de destaque: (nome, cor no escuro, cor no claro) */
    val tints = listOf(
        Triple("Verde‑água", 0xFF5ED6C6.toInt(), 0xFF17A394.toInt()), Triple("Roxo Zall", 0xFF9B82FF.toInt(), 0xFF6A4BF2.toInt()),
        Triple("Rosa", 0xFFFF7AB6.toInt(), 0xFFE0458E.toInt()), Triple("Azul", 0xFF62A8FF.toInt(), 0xFF2F7CE8.toInt()),
        Triple("Laranja", 0xFFFFA45C.toInt(), 0xFFE5761F.toInt()), Triple("Vermelho", 0xFFFF6B6B.toInt(), 0xFFD93B3B.toInt()),
        Triple("Amarelo", 0xFFFFD45C.toInt(), 0xFFC99A00.toInt()), Triple("Verde", 0xFF7BE07B.toInt(), 0xFF2E9E46.toInt()))
    var tint = 0
    val accent get() = tints.getOrElse(tint) { tints[0] }.let { if (hd) it.second else if (hl) it.third else 0xFF2F8CFF.toInt() }
    /** degradê do botão JOGAR: a cor de destaque escolhida indo para um tom vizinho mais claro */
    val playFrom get() = tints.getOrElse(tint) { tints[0] }.second.let { shade(it, 0f, .85f) }
    val playTo get() = tints.getOrElse(tint) { tints[0] }.second.let { shade(it, 38f, 1.12f) }
    private fun shade(c: Int, hue: Float, light: Float): Int {
        val h = FloatArray(3); android.graphics.Color.colorToHSV(c, h)
        h[0] = (h[0] + hue + 360f) % 360f; h[2] = (h[2] * light).coerceIn(0f, 1f); if (light < 1f) h[1] = (h[1] * 1.1f).coerceAtMost(1f)
        return android.graphics.Color.HSVToColor(h)
    }
    /** vidro: escuro translúcido no tema escuro, branco leitoso no claro */
    val glass get() = if (dark) 0x66101418 else 0xA6FFFFFF.toInt()
    val edge get() = if (dark) 0x33FFFFFF else 0x1F000000
    /** véu por cima da arte do jogo, para o texto ficar legível */
    val veil get() = if (dark) 0x990C0E12.toInt() else 0xB3F3F4F7.toInt()
    val chipOn get() = (accent and 0x00FFFFFF) or (if (dark) 0x40 shl 24 else 0x2E shl 24)
    const val ink = 0xFF0B0606.toInt()
    const val purple = 0xFF7B5CFF.toInt()
}

/**
 * Desenho em unidades do protótipo: a tela tem 640 de largura e tudo é multiplicado por [u].
 * Assim o layout fica igual em qualquer resolução.
 */
class Ui {
    var u = 1f
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font(800) }

    companion object {
        /** Nunito (fonte livre, a mesma do protótipo), com o peso escolhido: 600 texto, 800 normal, 900 títulos */
        private var assets: android.content.res.AssetManager? = null
        private val faces = HashMap<Int, Typeface>()
        fun init(ctx: android.content.Context) { assets = ctx.assets }
        fun font(weight: Int): Typeface {
            faces[weight]?.let { return it }
            // peso 1000 = fonte da marca (Audiowide, licença OFL), usada só no nome ZallOS
            if (weight == 1000) assets?.let { a -> runCatching { Typeface.createFromAsset(a, "fonts/audiowide.ttf") }.getOrNull() }?.let { faces[weight] = it; return it }
            // visual novo: Roboto do próprio Android, no peso pedido (mais moderna que a Nunito arredondada)
            if (Pal.hub) return Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), weight.coerceIn(100, 900).let { if (it >= 850) 800 else it }, false).also { faces[weight] = it }
            val f = assets?.let { a -> runCatching { Typeface.Builder(a, "fonts/nunito.ttf").setFontVariationSettings("'wght' $weight").build() }.getOrNull() }
                ?: return Typeface.create(Typeface.DEFAULT, if (weight >= 700) Typeface.BOLD else Typeface.NORMAL)
            faces[weight] = f; return f
        }
    }
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val r = RectF()

    fun s(v: Float) = v * u

    fun background(c: Canvas, w: Int, h: Int) {
        c.drawColor(Pal.bg)
        if (Pal.hub) {
            // luzes suaves (verde‑água e roxo) no fundo escuro, como a arte desfocada da biblioteca
            fun glow(x: Float, y: Float, r: Float, col: Int) {
                fill.color = -0x1000000; fill.shader = android.graphics.RadialGradient(s(x), s(y), s(r), col, col and 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
                c.drawCircle(s(x), s(y), s(r), fill); fill.shader = null }
            val k = if (Pal.dark) 1f else 0.7f
            fun a(col: Int, al: Int) = ((al * k).toInt() shl 24) or (col and 0xFFFFFF)
            glow(520f, 80f, 330f, a(0x5ED6C6, 0x2E)); glow(90f, 430f, 300f, a(0x7B5CFF, 0x2A)); glow(330f, 520f, 200f, a(0x5ED6C6, 0x1A))
            return
        }
        if (Pal.liso) {
            // bolas grandes, chapadas e bem discretas (posições fixas, em unidades de 640×480)
            val a = if (Pal.dark) 0x0BFFFFFF else 0x0F7B5CFF
            val b = if (Pal.dark) 0x07FFFFFF else 0x0A2B3340
            fun ball(x: Float, y: Float, r: Float, col: Int) { fill.color = col; c.drawCircle(s(x), s(y), s(r), fill) }
            ball(560f, 430f, 210f, a); ball(70f, 370f, 140f, b); ball(600f, 60f, 90f, b)
            ball(250f, 470f, 70f, a); ball(330f, 40f, 46f, a); ball(20f, 90f, 60f, a)
            return
        }
        fill.color = Pal.line
        val step = s(16f); var x = 0f
        while (x < w) { c.drawRect(x, 0f, x + s(2f), h.toFloat(), fill); x += step }
        var y = 0f
        while (y < h) { c.drawRect(0f, y, w.toFloat(), y + s(2f), fill); y += step }
    }

    fun rect(x: Float, y: Float, w: Float, h: Float): RectF = RectF(s(x), s(y), s(x + w), s(y + h))

    fun round(c: Canvas, x: Float, y: Float, w: Float, h: Float, rad: Float, color: Int) {
        fill.color = color; r.set(s(x), s(y), s(x + w), s(y + h)); c.drawRoundRect(r, s(rad), s(rad), fill)
    }

    /** cartão com a sombra de "degrau" do protótipo */
    fun card(c: Canvas, x: Float, y: Float, w: Float, h: Float, rad: Float, color: Int = Pal.card) {
        if (Pal.hub) { round(c, x, y, w, h, rad, color); border(c, x, y, w, h, rad, Pal.edge, 1f); return }   // vidro com borda fina
        round(c, x, y + 3f, w, h, rad, if (Pal.dark) 0x59000000 else 0x14000000)
        round(c, x, y, w, h, rad, color)
    }

    fun border(c: Canvas, x: Float, y: Float, w: Float, h: Float, rad: Float, color: Int, width: Float = 3f) {
        stroke.color = color; stroke.strokeWidth = s(width); r.set(s(x), s(y), s(x + w), s(y + h)); c.drawRoundRect(r, s(rad), s(rad), stroke)
    }

    /** listras diagonais (banners e capas geradas) */
    fun stripes(c: Canvas, x: Float, y: Float, w: Float, h: Float, rad: Float, phase: Float = 0f) {
        c.save()
        r.set(s(x), s(y), s(x + w), s(y + h))
        val p = android.graphics.Path().apply { addRoundRect(r, s(rad), s(rad), android.graphics.Path.Direction.CW) }
        c.clipPath(p)
        fill.color = 0x1AFFFFFF
        stroke.color = 0x1AFFFFFF; stroke.strokeWidth = s(18f)
        var k = -h - 36f + (phase % 36f)
        while (k < w + h) { c.drawLine(s(x + k), s(y + h), s(x + k + h), s(y), stroke); k += 36f }
        c.restore()
    }

    fun txt(c: Canvas, str0: String, x: Float, y: Float, size: Float, color: Int, maxW: Float = 0f, align: Paint.Align = Paint.Align.LEFT, bold: Boolean = true,
            weight: Int = if (bold) 800 else 600, spacing: Float = 0f) {
        val str = Tr.t(str0)
        text.textSize = s(size); text.color = color; text.textAlign = align
        text.typeface = font(weight); text.letterSpacing = spacing / size
        var t = str
        if (maxW > 0) {
            val n = text.breakText(t, true, s(maxW), null)
            if (n < t.length) t = t.substring(0, maxOf(0, n - 1)) + "…"
        }
        c.drawText(t, s(x), s(y), text)
        text.letterSpacing = 0f
    }

    /** texto em até [lines] linhas quebrando nas palavras; devolve quantas linhas usou. y é a base da ÚLTIMA linha (texto cresce para cima, como no banner) */
    fun wrapUp(c: Canvas, str0: String, x: Float, y: Float, size: Float, color: Int, maxW: Float, lineH: Float, weight: Int = 900, lines: Int = 2): Int {
        val str = Tr.t(str0)
        text.textSize = s(size); text.typeface = font(weight); text.textAlign = Paint.Align.LEFT
        val out = mutableListOf<String>(); var cur = ""
        for (w in str.split(' ')) {
            val t = if (cur.isEmpty()) w else "$cur $w"
            if (cur.isNotEmpty() && text.measureText(t) > s(maxW)) { out += cur; cur = w } else cur = t
        }
        if (cur.isNotEmpty()) out += cur
        val shown = if (out.size > lines) out.take(lines - 1) + out.drop(lines - 1).joinToString(" ") else out
        shown.forEachIndexed { i, l -> txt(c, l, x, y - (shown.size - 1 - i) * lineH, size, color, maxW = maxW, weight = weight) }
        return shown.size
    }

    /** texto quebrado nas palavras, de cima para baixo: y é a base da PRIMEIRA linha; devolve quantas linhas usou */
    fun wrapDown(c: Canvas, str0: String, x: Float, y: Float, size: Float, color: Int, maxW: Float, lineH: Float, weight: Int = 600, lines: Int = 4): Int {
        val str = Tr.t(str0)
        text.textSize = s(size); text.typeface = font(weight); text.textAlign = Paint.Align.LEFT
        val out = mutableListOf<String>(); var cur = ""
        for (w in str.split(' ')) {
            val t = if (cur.isEmpty()) w else "$cur $w"
            if (cur.isNotEmpty() && text.measureText(t) > s(maxW)) { out += cur; cur = w } else cur = t
        }
        if (cur.isNotEmpty()) out += cur
        val shown = if (out.size > lines) out.take(lines - 1) + (out[lines - 1] + " " + out.drop(lines).joinToString(" ")) else out
        shown.forEachIndexed { i, l -> txt(c, l, x, y + i * lineH, size, color, maxW = maxW, weight = weight) }
        return shown.size
    }

    /** texto com contorno escuro (logos/títulos no estilo da ZallEngine) */
    fun inked(c: Canvas, str: String, x: Float, y: Float, size: Float, color: Int, outline: Float = 5f) {
        text.textSize = s(size); text.textAlign = Paint.Align.LEFT
        text.typeface = font(900)
        text.style = Paint.Style.STROKE; text.strokeWidth = s(outline); text.strokeJoin = Paint.Join.ROUND; text.color = Pal.ink
        c.drawText(str, s(x), s(y), text)
        text.style = Paint.Style.FILL; text.color = color
        c.drawText(str, s(x), s(y), text)
    }

    fun width(str: String, size: Float, weight: Int = 800): Float { text.textSize = s(size); text.typeface = font(weight); return text.measureText(Tr.t(str)) / u }

    /** "1 jogo" / "5 jogos" */
    fun games(n: Int) = if (n == 1) "1 jogo" else "$n jogos"

    /** "há 5 min", "há 2 h", "ontem", "há 3 dias" (no idioma do ZallOS, não no do aparelho) */
    fun ago(t: Long): String {
        val m = ((System.currentTimeMillis() - t) / 60_000).coerceAtLeast(0)
        if (Tr.en) return when {
            m < 1 -> "just now"; m < 60 -> "$m min ago"; m < 24 * 60 -> "${m / 60} h ago"; m < 48 * 60 -> "yesterday"; else -> "${m / (24 * 60)} days ago"
        }
        return when {
            m < 1 -> "agora há pouco"
            m < 60 -> "há $m min"
            m < 24 * 60 -> "há ${m / 60} h"
            m < 48 * 60 -> "ontem"
            else -> "há ${m / (24 * 60)} dias"
        }
    }

    fun bitmap(c: Canvas, b: Bitmap, x: Float, y: Float, w: Float, h: Float, rad: Float = 0f, cover: Boolean = false) {
        val dst = RectF(s(x), s(y), s(x + w), s(y + h))
        val src = if (cover) {
            // recorta para preencher (como object-fit: cover)
            val sr = w / h; val br = b.width.toFloat() / b.height
            if (br > sr) { val cw = (b.height * sr).toInt(); Rect((b.width - cw) / 2, 0, (b.width + cw) / 2, b.height) }
            else { val ch = (b.width / sr).toInt(); Rect(0, (b.height - ch) / 2, b.width, (b.height + ch) / 2) }
        } else null
        if (rad > 0) {
            c.save()
            c.clipPath(android.graphics.Path().apply { addRoundRect(dst, s(rad), s(rad), android.graphics.Path.Direction.CW) })
            c.drawBitmap(b, src, dst, bmp); c.restore()
        } else c.drawBitmap(b, src, dst, bmp)
    }

    /** encaixa mantendo a proporção dentro da caixa */
    /**
     * capa no formato dela (cada console tem um: DS quase quadrada, SNES deitada, GBA em pé...):
     * cabe inteira na área, sem cortar, encostada embaixo (como a caixa em pé numa prateleira)
     */
    fun boxArt(c: Canvas, b: Bitmap, x: Float, y: Float, w: Float, h: Float, rad: Float, center: Boolean = false): RectF {
        val k = minOf(w / b.width, h / b.height)
        val bw = b.width * k; val bh = b.height * k
        val bx = x + (w - bw) / 2; val by = if (center) y + (h - bh) / 2 else y + h - bh
        bitmap(c, b, bx, by, bw, bh, rad)
        return RectF(bx, by, bx + bw, by + bh)
    }

    fun fit(c: Canvas, b: Bitmap, x: Float, y: Float, w: Float, h: Float, alpha: Int = 255) {
        val k = minOf(w / b.width, h / b.height)
        val bw = b.width * k; val bh = b.height * k
        bmp.alpha = alpha
        c.drawBitmap(b, null, RectF(s(x + (w - bw) / 2), s(y + (h - bh) / 2), s(x + (w + bw) / 2), s(y + (h + bh) / 2)), bmp)
        bmp.alpha = 255
    }

    fun initials(t: String) = t.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }

    /** capa gerada quando o jogo ainda não tem imagem */
    fun generatedCover(c: Canvas, g: Game, color: Int, x: Float, y: Float, size: Float) {
        round(c, x, y, size, size, size * .12f, color)
        stripes(c, x, y, size, size, size * .12f)
        txt(c, initials(g.title), x + size / 2, y + size * .62f, size * .32f, Color.WHITE, align = Paint.Align.CENTER)
    }

    /** marca "ZallOS": Zall roxo, OS branco, com contorno */
    fun zallMark(c: Canvas, x: Float, y: Float, size: Float) {
        if (Pal.hub) {
            // logo novo: losango roxo→rosa com Z em pixels, e "ZallOS" sem contorno
            val d = size * 1.15f; val cx = x + d / 2; val cy = y - size * .36f
            c.save(); c.rotate(45f, s(cx), s(cy))
            fill.color = -0x1000000
            fill.shader = android.graphics.LinearGradient(s(cx - d / 2), s(cy - d / 2), s(cx + d / 2), s(cy + d / 2), 0xFF8B6BFF.toInt(), 0xFFFF5C9E.toInt(), android.graphics.Shader.TileMode.CLAMP)
            val h = d * .36f; r.set(s(cx - h), s(cy - h), s(cx + h), s(cy + h)); c.drawRoundRect(r, s(h * .35f), s(h * .35f), fill); fill.shader = null
            c.restore()
            val z = arrayOf("111", "011", "110", "111"); val p = d * .1f
            fill.color = Color.WHITE
            z.forEachIndexed { yy, row -> row.forEachIndexed { xx, v -> if (v == '1') c.drawRect(s(cx - 1.5f * p + xx * p), s(cy - 2f * p + yy * p), s(cx - 1.5f * p + (xx + 1) * p), s(cy - 2f * p + (yy + 1) * p), fill) } }
            val tx = x + d + size * .2f
            txt(c, "Zall", tx, y, size, Pal.purple, weight = 1000)
            txt(c, "OS", tx + width("Zall", size, 1000), y, size, Pal.text, weight = 1000)
            return
        }
        inked(c, "Zall", x, y, size, Pal.purple, size * .28f)
        inked(c, "OS", x + width("Zall", size), y, size, Color.WHITE, size * .28f)
    }
}
