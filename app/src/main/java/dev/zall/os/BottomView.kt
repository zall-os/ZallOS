package dev.zall.os

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tela de baixo (toque + botões): grade de sistemas, lista de jogos, opções. */
class BottomView(ctx: Context, private val app: App) : View(ctx) {
    private val ui = Ui()
    private val hits = mutableListOf<Pair<RectF, () -> Unit>>()
    private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val H get() = height / ui.u
    private var avatarUser = ""; private var avatarBmp: android.graphics.Bitmap? = null
    private val avatar: android.graphics.Bitmap? get() {
        if (!Cheevos.connected(app.store)) return null
        if (avatarUser != app.store.raUser || avatarBmp == null) { avatarUser = app.store.raUser; avatarBmp = Cheevos.avatar() }
        return avatarBmp
    }

    private fun hit(x: Float, y: Float, w: Float, h: Float, f: () -> Unit) { hits += ui.rect(x, y, w, h) to f }

    override fun onDraw(c: Canvas) {
        ui.u = width / 640f
        hits.clear()
        if (app.mode == App.Mode.BOOT) {
            Anim.bootBottom(ui, c, context, width, height, System.currentTimeMillis() - app.bootAt, app.scanning)
            hit(0f, 0f, 640f, H) { app.endBoot() }
            postInvalidateDelayed(16); return
        }
        ui.background(c, width, height)
        if (transition(c)) { statusBar(c); hints(c); return }
        when (app.mode) {
            App.Mode.HOME -> home(c)
            App.Mode.LIST -> list(c)
            App.Mode.OPTIONS -> options(c)
            App.Mode.CFG -> cfg(c)
            App.Mode.LIB -> library(c)
            App.Mode.LIBGAME -> libVersions(c)
            App.Mode.SETUP -> {
                val st = app.steps[app.step]
                header(c, st.title, "${app.step + 1}/${app.steps.size}", st.color, st.art)
                rows(c, app.setupItems(), app.oi, draw = { o, x, y, _ ->
                    ui.txt(c, o.label, x + 16f, y + 36f, 15f, Pal.text, maxW = 300f)
                    ui.txt(c, o.value, x + 592f, y + 36f, 13f, if (o.value.startsWith("✓")) 0xFF21A35E.toInt() else Pal.muted, maxW = 280f, align = Paint.Align.RIGHT)
                }, tap = app::tapOption)
            }
            App.Mode.PLAY -> play(c)
            App.Mode.ACH -> app.game()?.let { g ->
                header(c, "Conquistas · ${g.title}", "", Catalog.sys(g.sys)?.color, g.sys)
                achList(c, g, 86f)
            }
            App.Mode.LAUNCH -> launching(c)
            App.Mode.BOOT -> {}
            App.Mode.MEDIA -> media(c)
            App.Mode.EMUS -> emus(c)
            App.Mode.STORE -> store(c)
        }
        statusBar(c)
        hints(c)
    }

    private var batt = -1 to false; private var wifi = -1; var statusAt = 0L

    /** barra de cima da tela de baixo: logo · Wi‑Fi · bateria · hora · foto do RetroAchievements */
    private fun statusBar(c: Canvas) {
        ui.round(c, 0f, 0f, 640f, 30f, 0f, Pal.bar)
        ui.zallMark(c, 14f, 22f, 17f)
        val now = System.currentTimeMillis()
        if (now - statusAt > 20_000) { statusAt = now; batt = app.act.battery(); wifi = app.act.wifiLevel(); postInvalidateDelayed(20_000) }
        // bateria ao lado do logo: corpo arredondado, pontinha, nível colorido e %
        val (lvl, chg) = batt
        if (lvl >= 0) {
            val bx = 14f + ui.width("Zall", 17f) + ui.width("OS", 17f) + 16f; val bw = 26f
            ui.round(c, bx + bw, 11f, 3f, 8f, 1.5f, Pal.text)
            ui.border(c, bx, 7f, bw, 16f, 4.5f, Pal.text, 1.8f)
            val col = when { chg -> 0xFF21B573.toInt(); lvl <= 15 -> 0xFFE04848.toInt(); lvl <= 30 -> 0xFFF2B316.toInt(); else -> 0xFF21B573.toInt() }
            ui.round(c, bx + 3f, 10f, (bw - 6f) * lvl / 100f, 10f, 2.5f, col)
            if (chg) bolt(c, bx + bw / 2, 15f)
            ui.txt(c, "$lvl%", bx + bw + 8f, 20f, 12f, Pal.muted, weight = 800)
        }
        var x = 626f
        // foto do perfil, maior, encostada na direita (passa um pouco da barra, como um selo)
        avatar?.let {
            x -= 34f
            ui.round(c, x - 2f, 0f, 36f, 36f, 10f, 0xFF21B573.toInt())
            ui.bitmap(c, it, x, 2f, 32f, 32f, 8f)
            x -= 10f
        }
        val time = clock.format(Date())
        ui.txt(c, time, x, 21f, 15f, Pal.text, align = Paint.Align.RIGHT, weight = 900)
        x -= ui.width(time, 15f, 900) + 14f
        // Wi‑Fi: três arcos + ponto; apagados conforme o sinal, riscado se desligado
        val cx = x - 11f; val cy = 22f
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeWidth = ui.s(2.4f) }
        for (i in 1..3) {
            p.color = if (wifi >= i) Pal.text else (Pal.text and 0x00FFFFFF) or 0x40000000
            val r = 4.5f * i
            c.drawArc(android.graphics.RectF(ui.s(cx - r), ui.s(cy - r), ui.s(cx + r), ui.s(cy + r)), 225f, 90f, false, p)
        }
        ui.round(c, cx - 1.8f, cy - 1.8f, 3.6f, 3.6f, 1.8f, if (wifi >= 0) Pal.text else Pal.muted)
        if (wifi < 0) { p.color = 0xFFE04848.toInt(); c.drawLine(ui.s(cx - 10f), ui.s(cy - 12f), ui.s(cx + 10f), ui.s(cy + 2f), p) }
        hit(cx - 14f, 0f, 28f, 30f) { app.act.openWifi() }
    }

    private fun hints(c: Canvas) {
        val y = H - 46f
        ui.round(c, 0f, y, 640f, 46f, 0f, Pal.bar)
        // capas baixando em segundo plano: faixa fina acima da barra, para não confundir com o download dos emuladores
        app.covers?.let { cv ->
            ui.round(c, 0f, y - 24f, 640f, 24f, 0f, if (Pal.dark) 0xEE2A3140.toInt() else 0xEEE6ECF5.toInt())
            ui.txt(c, "🖼  Baixando capas em segundo plano · $cv", 16f, y - 7f, 12f, Pal.muted, bold = false)
        }
        val msg = app.busy ?: app.installing ?: app.toast
        if (msg != null) { ui.txt(c, msg, 16f, y + 29f, 14f, Pal.text, maxW = 600f); return }
        val list = when (app.mode) {
            App.Mode.HOME -> listOfNotNull("A" to "Abrir", if (Catalog.sys(app.tile()?.id ?: "") != null) "X" to "Pasta" else null, "START" to "Opções")
            App.Mode.LIST -> listOf("A" to "Jogar", "X" to "Conquistas", "Y" to "Favorito", "START" to "Configurações")
            App.Mode.ACH -> listOf("B" to "Voltar", "▲▼" to "Página")
            App.Mode.PLAY, App.Mode.LAUNCH, App.Mode.BOOT -> emptyList()
            App.Mode.OPTIONS -> listOf("A" to "Selecionar", "L/R" to "Aba", "B" to "Voltar")
            App.Mode.CFG -> listOf("A" to "Selecionar", "◀▶" to "Mudar", "B" to "Voltar")
            App.Mode.LIB -> listOf("A" to "Versões", "Y" to "Filtro", "X" to "Procurar", "L/R" to "Sistema")
            App.Mode.LIBGAME -> listOf("A" to "Usar / traduzir", "B" to "Voltar")
            App.Mode.MEDIA -> listOf("A" to "Usar", "X" to "Buscar nome", "L/R" to "Aba", "B" to "Voltar")
            App.Mode.SETUP -> listOf("A" to "Selecionar", "B" to "Voltar")
            App.Mode.EMUS -> listOf("A" to "Instalar", "START" to "Instalar os que faltam", "B" to "Voltar")
            App.Mode.STORE -> listOf("A" to (if (Ports.list.getOrNull(app.pi)?.let { Ports.installed(context, it.pkg) } == true) "Jogar" else "Baixar"), "B" to "Voltar")
        }
        var x = 14f
        for ((k, label) in list) {
            val col = when (k) { "A" -> 0xFFE04848.toInt(); "B" -> 0xFFF2B316.toInt(); "Y" -> 0xFF21B573.toInt(); else -> 0xFF6B7585.toInt() }
            val kw = maxOf(22f, ui.width(k, 10f) + 10f)
            ui.round(c, x, y + 12f, kw, 22f, 11f, col)
            ui.txt(c, k, x + kw / 2, y + 27f, 10f, Color.WHITE, align = Paint.Align.CENTER)
            ui.txt(c, label, x + kw + 5f, y + 28f, 13f, Pal.muted)
            x += kw + 5f + ui.width(label, 13f) + 16f
        }
    }

    private fun label(t: App.Tile) = if (t.id == "md") "Mega Drive" else t.short.takeIf { t.id !in setOf("rec", "fav", "opt", "and", "arc", "lib", "free") } ?: t.name.removePrefix("Jogos ")

    // ---------- Início em carrossel: o mesmo desenho do carrossel de capas (arco na esquerda, nome do lado) ----------
    private var carPos = -1f
    private var warmAt = 0L; private var warmedSi = -1
    private fun carousel(c: Canvas) {
        val tiles = app.tiles(); if (tiles.isEmpty()) return
        val si = app.si.toFloat()
        if (carPos < 0f || kotlin.math.abs(si - carPos) > 8f) carPos = si
        carPos += (si - carPos) * 0.3f
        if (kotlin.math.abs(si - carPos) < 0.01f) carPos = si else postInvalidateOnAnimation()
        // faixa de cima no mesmo lugar do cabeçalho da pasta (assim a passagem para os jogos fica contínua)
        ui.txt(c, "Início", 22f, 63f, 19f, Pal.text, weight = 900)
        ui.txt(c, "${app.si + 1}/${tiles.size}", 624f, 62f, 13f, Pal.muted, align = Paint.Align.RIGHT)
        val top = 84f; val bot = H - 46f; val cy = (top + bot) / 2
        c.save(); c.clipRect(0f, ui.s(top), width.toFloat(), ui.s(bot))
        // minimalista (tema Liso): só o escolhido e um de cada lado
        val reach = if (Pal.liso) 1.3f else 3.2f
        for (i in tiles.indices.filter { kotlin.math.abs(it - carPos) <= reach }.sortedByDescending { kotlin.math.abs(it - carPos) }) {
            val t = tiles[i]; val d = i - carPos; val ad = kotlin.math.abs(d)
            val size = 196f / (1f + ad * 0.55f)
            val y = cy + d * 104f * (1f - 0.1f * minOf(ad, 3f)) - size / 2
            val x = 34f + d * d * 16f + (196f - size) / 2
            sysSquare(c, t, x, y, size, selected = i == app.si)
            if (i == app.si) ui.border(c, x - 3f, y - 3f, size + 6f, size + 6f, size * .2f, Pal.accent, 4f)
            else ui.round(c, x, y, size, size, size * .18f, ((minOf(ad, 3f) * (if (Pal.liso) 120 else 45)).toInt().coerceAtMost(200) shl 24) or (Pal.bg and 0xFFFFFF))
            val hy = maxOf(y, top); val hb = minOf(y + size, bot)
            if (hb > hy) hit(x, hy, size, hb - hy) { app.tapTile(i) }
        }
        c.restore()
        // parado num sistema: já prepara as imagens dos primeiros jogos dele (e dos sistemas vizinhos) em segundo plano
        if (!app.moving() && carPos == si) {
            if (warmAt == 0L) { warmAt = System.currentTimeMillis(); postInvalidateDelayed(650) }
            else if (System.currentTimeMillis() - warmAt >= 600 && warmedSi != app.si) {
                warmedSi = app.si
                for (d in intArrayOf(0)) tiles.getOrNull(app.si + d)?.let { tt -> if (Catalog.sys(tt.id) != null) Art.warm(app.list(tt.id)) }
            }
        } else { warmAt = 0L; warmedSi = -1 }
        // lado direito: o sistema escolhido, igual ao painel do jogo
        val t = tiles.getOrNull(app.si) ?: return
        val x = 262f; val w = 362f
        val name = if (t.id == "md") "Mega Drive" else t.name
        var size = 34f
        fun lines(sz: Float): List<String> { val out = mutableListOf(""); for (wd in name.split(' ')) { val tt = if (out.last().isEmpty()) wd else out.last() + " " + wd
            if (ui.width(tt, sz, 900) <= w || out.last().isEmpty()) out[out.lastIndex] = tt else out += wd }; return out }
        while (size > 18f && (lines(size).size > 2 || lines(size).any { ui.width(it, size, 900) > w })) size -= 1f
        val ls = lines(size)
        var y = cy - (ls.size * size * 1.15f + 70f) / 2 + size
        for (l in ls) { ui.txt(c, l, x, y, size, Pal.text, maxW = w, weight = 900); y += size * 1.15f }
        val sys = Catalog.sys(t.id)
        val chip = when (t.id) { "opt" -> "Ajustes"; "lib" -> "Conquistas"; "free" -> "Homebrew grátis"; else -> ui.games(app.list(t.id).size) }
        val cw = ui.width(chip, 12f) + 22f
        ui.round(c, x, y, cw, 26f, 13f, t.color); ui.txt(c, chip, x + 11f, y + 17f, 12f, Color.WHITE)
        y += 50f
        val sub = sys?.let { s -> Launcher.emuFor(app.store, s)?.name?.let { "Abre no $it" } } ?: when (t.id) {
            "rec" -> "Os últimos que você jogou"; "fav" -> "Os que você marcou com Y"; "lib" -> "Todos os jogos com conquistas"; "free" -> "Baixe direto para o console"; else -> "" }
        ui.txt(c, sub, x, y, 14f, Pal.muted, maxW = w)
        hit(x, top, w, bot - top) { app.tapTile(app.si) }
        if (app.scanning) ui.txt(c, "Procurando jogos…", 440f, H - 56f, 13f, Pal.muted, align = Paint.Align.CENTER)
    }

    /** "capa" do sistema: quadrado na cor dele com o símbolo do emulador/sistema */
    /** símbolo do sistema já reduzido para o tamanho na tela (de 8 em 8 px), para o carrossel não reescalar a cada quadro */
    private val symCache = HashMap<String, android.graphics.Bitmap>()
    private fun symbol(id: String, px: Int): android.graphics.Bitmap? {
        val b = Art.system(context, id) ?: return null
        val sz = ((px + 7) / 8 * 8).coerceAtLeast(8)
        val key = "$id:$sz"
        symCache[key]?.let { return it }
        val k = minOf(sz.toFloat() / b.width, sz.toFloat() / b.height)
        val out = smoothScale(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1))
        if (symCache.size > 120) symCache.clear()
        symCache[key] = out; return out
    }

    /** raio de carregando, desenhado (o emoji nem sempre aparece): amarelo com contorno escuro */
    private val boltPath = android.graphics.Path()
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun bolt(c: Canvas, cx: Float, cy: Float) {
        val pts = floatArrayOf(1.5f, -8f, -5f, 1f, -0.5f, 1f, -1.5f, 8f, 5f, -1f, 0.5f, -1f)
        boltPath.reset()
        for (i in pts.indices step 2) { val x = ui.s(cx + pts[i]); val y = ui.s(cy + pts[i + 1]); if (i == 0) boltPath.moveTo(x, y) else boltPath.lineTo(x, y) }
        boltPath.close()
        boltPaint.style = Paint.Style.STROKE; boltPaint.strokeWidth = ui.s(2.2f); boltPaint.strokeJoin = Paint.Join.ROUND; boltPaint.color = 0xFF1B1F27.toInt()
        c.drawPath(boltPath, boltPaint)
        boltPaint.style = Paint.Style.FILL; boltPaint.color = 0xFFFFD23F.toInt()
        c.drawPath(boltPath, boltPaint)
    }

    private fun sysSquare(c: Canvas, t: App.Tile, x: Float, y: Float, size: Float, selected: Boolean = true) {
        ui.round(c, x, y, size, size, size * .18f, t.color)
        if (selected && !Pal.liso) ui.stripes(c, x, y, size, size, size * .18f, carPhase())
        symbol(t.id, ui.s(size * .8f).toInt())?.let { bm ->
            val bw = bm.width / ui.u; val bh = bm.height / ui.u
            c.drawBitmap(bm, ui.s(x + (size - bw) / 2), ui.s(y + (size - bh) / 2), logoPaint) }
            ?: ui.txt(c, t.short, x + size / 2, y + size * .62f, size * .3f, Color.WHITE, align = Paint.Align.CENTER, weight = 900)
    }

    // ---------- passagem Início ⇄ pasta: uma animação só (a tela desliza e o quadrado do sistema vira o ícone do cabeçalho) ----------
    private var lastMode: App.Mode? = null; private var transAt = 0L; private var transIn = true
    private fun transition(c: Canvas): Boolean {
        val m = app.mode
        val car = app.store.homeStyle == "carousel" && app.store.listStyle == "carousel"
        if (m != lastMode) {
            if (car && ((lastMode == App.Mode.HOME && m == App.Mode.LIST) || (lastMode == App.Mode.LIST && m == App.Mode.HOME))) { transAt = System.currentTimeMillis(); transIn = m == App.Mode.LIST }
            lastMode = m
        }
        val t = (System.currentTimeMillis() - transAt) / 380f
        if (!car || t >= 1f || (m != App.Mode.HOME && m != App.Mode.LIST)) return false
        val e = if (t < .5f) 2 * t * t else 1 - (-2 * t + 2).let { it * it } / 2      // suave no começo e no fim
        val dir = if (transIn) 1f else -1f
        // tela que sai
        c.save(); c.translate(ui.s(-dir * 640f * e), 0f)
        val n = hits.size
        if (transIn) home(c) else list(c)
        while (hits.size > n) hits.removeAt(hits.size - 1)
        c.restore()
        // tela que entra
        c.save(); c.translate(ui.s(dir * 640f * (1 - e)), 0f)
        if (transIn) list(c) else home(c)
        c.restore()
        // o quadrado do sistema voa até o ícone do cabeçalho (ou volta)
        app.tile()?.let { tile ->
            val k = if (transIn) e else 1 - e
            val cy = (84f + H - 46f) / 2
            val x = 34f + (66f - 34f) * k; val y = (cy - 98f) + (38f - (cy - 98f)) * k; val sz = 196f + (36f - 196f) * k
            sysSquare(c, tile, x, y, sz)
        }
        postInvalidateOnAnimation()
        return true
    }

    private fun carPhase() = (System.currentTimeMillis() % 12_000L) * 36f / 12_000f

    private fun home(c: Canvas) {
        if (app.store.homeStyle == "carousel") { carousel(c); return }
        val tiles = app.tiles()
        val cols = 6; val gap = 10f; val top = 44f
        val rows = maxOf(3, (tiles.size + cols - 1) / cols)
        val tw = (640f - 28f - gap * (cols - 1)) / cols
        val th = minOf(118f, (H - 30f - 46f - 28f - gap * (rows - 1)) / rows)
        tiles.forEachIndexed { i, t ->
            val x = 14f + (i % cols) * (tw + gap); val y = top + (i / cols) * (th + gap)
            val sel = i == app.si
            ui.card(c, x, y, tw, th, 18f)
            val ic = 64f; val ix = x + (tw - ic) / 2; val iy = y + (th - ic) / 2 - 10f
            ui.round(c, ix, iy, ic, ic, 18f, t.color)
            Art.system(context, t.id)?.let { ui.fit(c, it, ix + 3f, iy + 3f, ic - 6f, ic - 6f) }
                ?: ui.txt(c, t.short, ix + ic / 2, iy + ic * .62f, 18f, Color.WHITE, align = Paint.Align.CENTER)
            ui.txt(c, label(t),
                x + tw / 2, y + th - 12f, 12f, Pal.text, maxW = tw - 8f, align = Paint.Align.CENTER, weight = 900)
            if (sel) ui.border(c, x, y, tw, th, 18f, Pal.accent)
            hit(x, y, tw, th) { app.tapTile(i) }
        }
        if (app.scanning) ui.txt(c, "Procurando jogos…", 320f, H - 60f, 13f, Pal.muted, align = Paint.Align.CENTER)
    }

    private fun header(c: Canvas, title: String, right: String = "", color: Int? = null, icon: String? = null) {
        ui.card(c, 16f, 37f, 38f, 38f, 12f); ui.txt(c, "‹", 35f, 63f, 22f, Pal.text, align = Paint.Align.CENTER)
        hit(16f, 37f, 38f, 38f) { app.back(); app.redraw() }
        var x = 66f
        if (color != null) {
            ui.round(c, x, 38f, 36f, 36f, 10f, color)
            icon?.let { id -> Art.system(context, id)?.let { ui.fit(c, it, x + 2f, 40f, 32f, 32f) } }
            x += 46f
        }
        ui.txt(c, title, x, 63f, 19f, Pal.text, maxW = 380f)
        ui.txt(c, right, 624f, 62f, 13f, Pal.muted, align = Paint.Align.RIGHT)
    }

    /** lista rolável com o item selecionado sempre visível */
    // ---------- arrastar com o dedo: a lista rola livre até apertar um botão ----------
    private var scrollY: Float? = null; private var scrollSel = -1; private var scrollMode: App.Mode? = null
    private var lastOff = 0f; private var lastMax = 0f; private var lastSel = 0
    private var downY = 0f; private var lastY = 0f; private var dragging = false; private var velocity = 0f

    private fun <T> rows(c: Canvas, items: List<T>, sel: Int, rowH: Float = 58f, top: Float = 86f, draw: (T, Float, Float, Boolean) -> Unit, tap: (Int) -> Unit) {
        val step = rowH + 8f
        val visible = ((H - 46f - top) / step).toInt().coerceAtLeast(1)
        val first = (sel - visible / 2).coerceIn(0, maxOf(0, items.size - visible))
        // se mexeu pelos botões (ou trocou de tela), volta a seguir a seleção
        if (scrollY != null && (sel != scrollSel || app.mode != scrollMode)) scrollY = null
        val maxOff = maxOf(0f, items.size * step - 8f - (H - 46f - top))
        val off = (scrollY ?: first * step).coerceIn(0f, maxOff)
        lastOff = off; lastMax = maxOff; lastSel = sel
        c.save(); c.clipRect(0f, ui.s(top - 4f), width.toFloat(), ui.s(H - 46f))
        for (i in items.indices) {
            val y = top + i * step - off
            if (y + rowH < top - 4f || y > H - 46f) continue
            val on = i == sel
            val x = if (on) 20f else 16f
            ui.card(c, x, y, 608f, rowH, 16f)
            draw(items[i], x, y, on)
            if (on) ui.border(c, x, y, 608f, rowH, 16f, Pal.accent)
            val hy = maxOf(y, top - 4f); val hb = minOf(y + rowH, H - 46f)
            if (hb > hy) hit(x, hy, 608f, hb - hy) { tap(i) }
        }
        c.restore()
        // embalo depois de soltar o dedo
        if (!dragging && scrollY != null && kotlin.math.abs(velocity) > 0.5f) {
            scrollY = (scrollY!! + velocity).coerceIn(0f, lastMax); velocity *= 0.9f; postInvalidateOnAnimation()
        }
    }

    private fun list(c: Canvas) {
        val t = app.tile() ?: return
        val games = app.list(t.id)
        header(c, t.name, if (games.isEmpty()) "" else "${app.gi + 1}/${games.size}", t.color, t.id)
        if (games.isEmpty()) { ui.txt(c, if (t.id == "fav") "Aperte Y num jogo para favoritar" else "Nada aqui ainda", 320f, 200f, 16f, Pal.muted, align = Paint.Align.CENTER); return }
        if (app.store.listStyle == "carousel") { gameCarousel(c, games); return }
        rows(c, games, app.gi, draw = { g, x, y, _ ->
            val s = Catalog.sys(g.sys)
            val cover = if (g.pkg != null) Art.appIcon(context, g.pkg) else Art.media(g, Scraper.Kind.COVER, 96)
            if (cover != null) ui.boxArt(c, cover, x + 12f, y + 10f, 38f, 38f, 5f, center = true)
            else ui.generatedCover(c, g, s?.color ?: Pal.accent, x + 12f, y + 10f, 38f)
            ui.txt(c, g.title, x + 62f, y + 36f, 15f, Pal.text, maxW = 480f)
            if (app.store.isFav(g.key)) ui.txt(c, "★", x + 590f, y + 37f, 18f, 0xFFFFB800.toInt(), align = Paint.Align.RIGHT)
        }, tap = app::tapGame)
    }

    // ---------- lista de jogos em carrossel: capas em arco na esquerda, nome e dados do escolhido na direita ----------
    private var gamePos = -1f; private var gameTile = ""
    private var logoFit: android.graphics.Bitmap? = null; private var logoSrc: android.graphics.Bitmap? = null
    private val logoPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var trimSrc: android.graphics.Bitmap? = null; private var trimOut: android.graphics.Bitmap? = null
    /** corta a borda transparente da logo (muitas vêm com muito espaço vazio e ficam pequenas) */
    private fun trimmed(b: android.graphics.Bitmap): android.graphics.Bitmap {
        if (trimSrc === b) return trimOut ?: b
        val out = runCatching {
            val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
            var l = w; var r = -1; var t = h; var bt = -1
            for (y in 0 until h) { val o = y * w; for (x in 0 until w) if ((px[o + x] ushr 24) > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > bt) bt = y } }
            if (r < l || bt < t || (r - l + 1 == w && bt - t + 1 == h)) b
            else android.graphics.Bitmap.createBitmap(b, l, t, r - l + 1, bt - t + 1)
        }.getOrDefault(b)
        trimSrc = b; trimOut = out; return out
    }

    private fun smoothScale(b: android.graphics.Bitmap, w: Int, h: Int): android.graphics.Bitmap {
        var cur = b
        while (cur.width / 2 >= w && cur.height / 2 >= h) cur = android.graphics.Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
        return android.graphics.Bitmap.createScaledBitmap(cur, w, h, true)
    }

    private fun gameCarousel(c: Canvas, games: List<Game>) {
        val tid = app.tile()?.id ?: ""
        val gi = app.gi.toFloat()
        if (gamePos < 0f || tid != gameTile || kotlin.math.abs(gi - gamePos) > 8f) { gamePos = gi; gameTile = tid }
        gamePos += (gi - gamePos) * 0.3f
        if (kotlin.math.abs(gi - gamePos) < 0.01f) gamePos = gi else postInvalidateOnAnimation()
        val top = 84f; val bot = H - 46f; val cy = (top + bot) / 2
        c.save(); c.clipRect(0f, ui.s(top), width.toFloat(), ui.s(bot))
        val near = games.indices.filter { kotlin.math.abs(it - gamePos) <= 3.2f }.sortedByDescending { kotlin.math.abs(it - gamePos) }
        for (i in near) {
            val g = games[i]; val d = i - gamePos; val ad = kotlin.math.abs(d)
            val size = 196f / (1f + ad * 0.55f)
            val y = cy + d * 104f * (1f - 0.1f * minOf(ad, 3f)) - size / 2
            val x = 34f + d * d * 16f + (196f - size) / 2
            val cover = if (g.pkg != null) Art.appIcon(context, g.pkg) else Art.media(g, Scraper.Kind.COVER, (250 * ui.u).toInt())
            val r = if (cover != null) ui.boxArt(c, cover, x, y, size, size, size * .06f, center = true)
                else { ui.generatedCover(c, g, Catalog.sys(g.sys)?.color ?: Pal.accent, x, y, size); android.graphics.RectF(x, y, x + size, y + size) }
            if (i == app.gi) ui.border(c, r.left - 3f, r.top - 3f, r.width() + 6f, r.height() + 6f, size * .07f, Pal.accent, 4f)
            else ui.round(c, r.left, r.top, r.width(), r.height(), size * .06f, ((minOf(ad, 3f) * 45).toInt() shl 24) or (Pal.bg and 0xFFFFFF))
            val hy = maxOf(r.top, top); val hb = minOf(r.bottom, bot)
            if (hb > hy) hit(r.left, hy, r.width(), hb - hy) { app.tapGame(i) }
        }
        c.restore()
        // lado direito: o jogo escolhido
        val g = games.getOrNull(app.gi) ?: return
        val x = 262f; val w = 362f
        var size = 30f; fun lines(sz: Float): List<String> {
            val out = mutableListOf(""); for (wd in g.title.split(' ')) { val t = if (out.last().isEmpty()) wd else out.last() + " " + wd
                if (ui.width(t, sz, 900) <= w || out.last().isEmpty()) out[out.lastIndex] = t else out += wd }; return out }
        while (size > 17f && (lines(size).size > 3 || lines(size).any { ui.width(it, size, 900) > w })) size -= 1f
        val ls = lines(size).take(3)
        // logo personalizada do jogo (opção), senão o nome escrito
        // logos dos vizinhos já vão sendo carregadas (pedidas antes: a do jogo atual, pedida por último, sai primeiro)
        if (app.store.listLogo) for (d in intArrayOf(1, -1)) games.getOrNull(app.gi + d)?.takeIf { it.pkg == null }?.let { Art.media(it, Scraper.Kind.LOGO, 720) }
        val logo = if (app.store.listLogo && g.pkg == null) Art.media(g, Scraper.Kind.LOGO, 720)?.takeIf { it.width >= 240 || it.height >= 120 } else null
        var y: Float
        if (logo != null) {
            // logo grande, ocupando o lado direito; reduzida em etapas para o tamanho exato dos pixels (sem serrilhado)
            // larga: usa a largura toda; alta/quadrada: até 230 de altura
            val k = minOf(w / logo.width, 230f / logo.height)
            val lw = logo.width * k; val lh = logo.height * k
            y = cy - (lh + 90f) / 2
            val pw = ui.s(lw).toInt().coerceAtLeast(1); val ph = ui.s(lh).toInt().coerceAtLeast(1)
            val fitted = Art.fitted(logo, pw, ph)
            val lx = ui.s(x + (w - lw) / 2); val ly = ui.s(y)
            if (fitted != null) c.drawBitmap(fitted, lx, ly, logoPaint)
            else c.drawBitmap(logo, null, android.graphics.RectF(lx, ly, lx + pw, ly + ph), logoPaint)
            y += lh + 22f
        } else {
            y = cy - (ls.size * size * 1.15f + 70f) / 2 + size
            for (l in ls) { ui.txt(c, l, x, y, size, Pal.text, maxW = w, weight = 900); y += size * 1.15f }
        }
        val s = Catalog.sys(g.sys)
        val chip = s?.name ?: "App Android"
        val cw = ui.width(chip, 12f) + 22f
        ui.round(c, x, y, cw, 26f, 13f, s?.let { app.store.sysColor(it.id, it.color) } ?: Pal.accent); ui.txt(c, chip, x + 11f, y + 17f, 12f, Color.WHITE)
        if (app.store.isFav(g.key)) ui.txt(c, "★", x + cw + 10f, y + 20f, 20f, 0xFFFFB800.toInt())
        y += 50f
        val last = app.store.lastPlayed(g.key)
        ui.txt(c, if (last <= 0) "Nunca jogado" else "Jogado " + ui.ago(last), x, y, 14f, Pal.muted, maxW = w)
        hit(x, top, w, bot - top) { app.tapGame(app.gi) }
    }

    private fun options(c: Canvas) {
        header(c, "Opções", "L/R troca de aba", 0xFF6B7585.toInt(), "opt")
        // abas por assunto
        var tx = 16f
        app.optTabs.forEachIndexed { i, t ->
            val w = ui.width(t, 13f) + 24f; val on = i == app.optTab
            if (on) ui.round(c, tx, 84f, w, 30f, 15f, Pal.accent) else ui.card(c, tx, 84f, w, 30f, 15f)
            ui.txt(c, t, tx + w / 2, 104f, 13f, if (on) Color.WHITE else Pal.text, align = Paint.Align.CENTER)
            hit(tx, 84f, w, 30f) { app.tapOptTab(i) }
            tx += w + 6f
        }
        rows(c, app.options(), app.oi, top = 124f, draw = { o, x, y, _ ->
            ui.txt(c, o.label, x + 16f, y + 36f, 15f, Pal.text, maxW = 300f)
            ui.txt(c, o.value, x + 592f, y + 36f, 13f, if (o.value.startsWith("✓")) 0xFF21A35E.toInt() else Pal.muted, maxW = 280f, align = Paint.Align.RIGHT)
        }, tap = app::tapOption)
    }

    // ---------- Biblioteca ----------
    private fun library(c: Canvas) {
        val s = app.libSysNow()
        if (app.libFree) {
            // faixa vermelha de presente: deixa claro que é a pasta dos jogos grátis
            ui.round(c, 0f, 30f, 640f, 50f, 0f, 0xFFFA5C5C.toInt()); ui.stripes(c, 0f, 30f, 640f, 50f, 0f, carPhase())
            ui.card(c, 16f, 37f, 38f, 38f, 12f); ui.txt(c, "‹", 35f, 63f, 22f, Pal.text, align = Paint.Align.CENTER)
            hit(16f, 37f, 38f, 38f) { app.back(); app.redraw() }
            Art.system(context, "free")?.let { ui.fit(c, it, 64f, 34f, 44f, 44f) }
            ui.txt(c, "Jogos grátis" + (s?.let { " · ${it.short}" } ?: ""), 114f, 63f, 19f, Color.WHITE, maxW = 360f, weight = 900)
            ui.txt(c, "L/R sistema", 624f, 62f, 13f, 0xDDFFFFFF.toInt(), align = Paint.Align.RIGHT)
        } else header(c, "Biblioteca" + (s?.let { " · ${it.short}" } ?: ""), "L/R sistema", s?.let { app.store.sysColor(it.id, it.color) }, s?.id)
        // filtros + busca
        var tx = 16f
        app.filters().forEachIndexed { i, t ->
            val w = ui.width(t, 13f) + 24f; val on = i == app.libFilter
            if (on) ui.round(c, tx, 84f, w, 30f, 15f, Pal.accent) else ui.card(c, tx, 84f, w, 30f, 15f)
            ui.txt(c, t, tx + w / 2, 104f, 13f, if (on) Color.WHITE else Pal.text, align = Paint.Align.CENTER)
            hit(tx, 84f, w, 30f) { app.tapLibFilter(i) }
            tx += w + 6f
        }
        val q = if (app.libQuery.isEmpty()) "X procurar" else "“${app.libQuery}”  ✕"
        val qw = ui.width(q, 13f) + 24f
        ui.card(c, 624f - qw, 84f, qw, 30f, 15f); ui.txt(c, q, 624f - qw / 2, 104f, 13f, Pal.muted, align = Paint.Align.CENTER)
        hit(624f - qw, 84f, qw, 30f) { if (app.libQuery.isEmpty()) app.act.askText("Procurar na biblioteca", "nome do jogo (ex.: zelda)", "") { app.libQuery = it; app.li = 0; app.redraw() } else { app.libQuery = ""; app.li = 0 } }
        val list = app.libList()
        if (list.isEmpty()) {
            ui.txt(c, app.libLoading ?: app.libScan ?: when { app.libFree && app.libFilter == 0 -> "Nenhum jogo grátis com conquistas para este sistema · L/R troca"; app.libFilter == 1 -> "Nenhum jogo seu com conquistas aqui"; app.libFilter == 2 -> "Nenhuma tradução PT‑BR encontrada"; else -> "Nada encontrado" },
                320f, 220f, 15f, Pal.muted, align = Paint.Align.CENTER, maxW = 600f)
            return
        }
        rows(c, list, app.li, top = 124f, draw = { g, x, y, _ ->
            val icon = Art.remote("https://media.retroachievements.org" + g.icon, (44 * ui.u).toInt()) { app.redraw() }
            if (icon != null) ui.bitmap(c, icon, x + 10f, y + 8f, 42f, 42f, 9f) else ui.round(c, x + 10f, y + 8f, 42f, 42f, 9f, Pal.track)
            var right = 592f
            val owns = app.ownsGame(g)
            val pt = Library.cachedVersions(g.id)?.any { it.ptbr } == true
            if (owns) { val w = ui.width("✓ tenho", 11f) + 16f; right -= w; ui.round(c, x + right, y + 18f, w, 22f, 11f, 0xFF21A35E.toInt()); ui.txt(c, "✓ tenho", x + right + w / 2, y + 33f, 11f, Color.WHITE, align = Paint.Align.CENTER); right -= 6f }
            if (pt) { val w = ui.width("PT‑BR", 11f) + 16f; right -= w; ui.round(c, x + right, y + 18f, w, 22f, 11f, 0xFF2F8CFF.toInt()); ui.txt(c, "PT‑BR", x + right + w / 2, y + 33f, 11f, Color.WHITE, align = Paint.Align.CENTER) }
            ui.txt(c, g.title, x + 64f, y + 26f, 15f, Pal.text, maxW = right - 76f)
            ui.txt(c, "${g.achs} conquistas · ${g.points} pts", x + 64f, y + 46f, 11f, Pal.muted, weight = 700)
        }, tap = app::tapLib)
    }

    private fun libVersions(c: Canvas) {
        val g = app.libGame() ?: return
        header(c, g.title, "versões aceitas", null, null)
        val all = app.libRows()
        if (all.isEmpty()) { ui.txt(c, app.libLoading ?: "Nenhuma versão listada", 320f, 200f, 15f, Pal.muted, align = Paint.Align.CENTER); return }
        val mine = app.owned(app.libSysNow()?.id ?: "")
        rows(c, all, app.vi, rowH = 62f, draw = { r, x, y, _ ->
            if (r is String) {   // ações do jogo grátis
                val col = when { r.startsWith("Baixar") -> 0xFFFA5C5C.toInt(); r.startsWith("Já") -> 0xFF21A35E.toInt(); r.startsWith("Abrir") -> 0xFF6B7585.toInt(); else -> 0xFFF2843A.toInt() }
                ui.round(c, x + 12f, y + 13f, 36f, 36f, 10f, col)
                ui.txt(c, if (r.startsWith("Já") || r.startsWith("Baixar")) "⇩" else "↗", x + 30f, y + 38f, 18f, Color.WHITE, align = Paint.Align.CENTER)
                ui.txt(c, r, x + 60f, y + 37f, 15f, Pal.text, maxW = 520f)
                return@rows
            }
            val v = r as Library.Version
            val tag = when { v.md5 in mine -> "✓ sua ROM" to 0xFF21A35E.toInt(); v.patch != null && v.ptbr -> "Traduzir ›" to 0xFF2F8CFF.toInt(); v.patch != null -> "Patch ›" to 0xFF6B7585.toInt(); else -> null }
            var right = 592f
            tag?.let { (t, col) -> val w = ui.width(t, 12f) + 18f; right -= w; ui.round(c, x + right, y + 19f, w, 24f, 12f, col); ui.txt(c, t, x + right + w / 2, y + 35f, 12f, Color.WHITE, align = Paint.Align.CENTER) }
            ui.txt(c, v.name.ifEmpty { v.md5 }, x + 14f, y + 27f, 14f, if (v.ptbr) 0xFF2F8CFF.toInt() else Pal.text, maxW = right - 24f)
            ui.txt(c, (v.labels + listOfNotNull(if (v.ptbr) "português (BR)" else null)).joinToString(" · ").ifEmpty { v.md5.take(12) + "…" }, x + 14f, y + 47f, 11f, Pal.muted, maxW = right - 24f, weight = 700)
        }, tap = app::tapVersion)
    }

    private fun siteOf(type: String) = when {
        type.startsWith("Named_") -> "libretro · " + type.removePrefix("Named_")
        type.startsWith("sgdb-") -> "SteamGridDB · " + type.removePrefix("sgdb-")
        else -> "ScreenScraper · $type"
    }

    private fun cfg(c: Canvas) {
        val s = app.cfgSys()
        val g = if (app.cfgFrom == App.Mode.LIST) app.game() else null
        header(c, "Configurações", g?.title ?: s?.name ?: "", s?.let { app.store.sysColor(it.id, it.color) }, s?.id)
        val col = s?.let { app.store.sysColor(it.id, it.color) } ?: 0
        rows(c, app.cfgItems(), app.ci, draw = { o, x, y, _ ->
            ui.txt(c, o.label, x + 16f, y + 36f, 15f, Pal.text, maxW = 330f)
            if (o.value == "‹ ● ›") {   // amostra da cor
                ui.txt(c, "‹", x + 540f, y + 36f, 15f, Pal.muted); ui.txt(c, "›", x + 584f, y + 36f, 15f, Pal.muted)
                ui.round(c, x + 554f, y + 15f, 26f, 26f, 13f, col)
            } else ui.txt(c, o.value, x + 592f, y + 36f, 13f, Pal.muted, maxW = 260f, align = Paint.Align.RIGHT)
        }, tap = app::tapCfg)
    }

    private fun emus(c: Canvas) {
        header(c, "Instalar emuladores", "fontes oficiais", 0xFF6B7585.toInt(), "opt")
        rows(c, app.emuRows(), app.ei, draw = { r, x, y, _ ->
            ui.txt(c, r.emu.name, x + 16f, y + 26f, 15f, Pal.text, maxW = 330f)
            ui.txt(c, r.systems + " · " + r.emu.install!!.github, x + 16f, y + 46f, 11f, Pal.muted, maxW = 400f, bold = false)
            val ok = r.pkg != null
            ui.txt(c, if (ok) "✓ instalado" else "Baixar ›", x + 592f, y + 36f, 13f, if (ok) 0xFF21A35E.toInt() else Pal.accent, align = Paint.Align.RIGHT)
        }, tap = app::tapEmu)
    }

    private fun store(c: Canvas) {
        header(c, "Loja de ports", "F-Droid · jogos livres", 0xFF20A4B8.toInt(), null)
        rows(c, Ports.list, app.pi, rowH = 62f, draw = { p, x, y, _ ->
            ui.round(c, x + 12f, y + 11f, 40f, 40f, 12f, p.color)
            ui.txt(c, p.name.take(1), x + 32f, y + 39f, 20f, android.graphics.Color.WHITE, align = Paint.Align.CENTER, weight = 900)
            ui.txt(c, p.name, x + 64f, y + 27f, 15f, Pal.text, maxW = 380f)
            ui.txt(c, p.genre + " · " + p.desc, x + 64f, y + 47f, 11f, Pal.muted, maxW = 420f, bold = false)
            val ok = Ports.installed(context, p.pkg)
            ui.txt(c, if (ok) "Jogar ›" else "Baixar ›", x + 592f, y + 38f, 13f, if (ok) 0xFF21A35E.toInt() else Pal.accent, align = Paint.Align.RIGHT)
        }, tap = app::tapPort)
    }

    /** durante o jogo na tela de cima: tempo, salvar/carregar estado (RetroArch) e conquistas */
    private fun play(c: Canvas) {
        val g = app.playing ?: return
        val isRa = app.playEmu?.id?.startsWith("ra_") == true
        // perfil do RetroAchievements em destaque: foto grande, nome e se está conectado
        val connected = Cheevos.connected(app.store)
        val on = connected && (!isRa || app.store.raToken.isNotEmpty())
        ui.card(c, 16f, 40f, 608f, 100f, 16f)
        val ring = if (on) 0xFF21B573.toInt() else 0xFF8A93A3.toInt()
        ui.round(c, 26f, 48f, 84f, 84f, 20f, ring)
        val av = avatar
        if (av != null && connected) ui.bitmap(c, av, 29f, 51f, 78f, 78f, 18f)
        else { ui.round(c, 29f, 51f, 78f, 78f, 18f, Pal.card); ui.txt(c, "🏆", 68f, 104f, 34f, Pal.text, align = Paint.Align.CENTER) }
        val nx = 124f
        ui.txt(c, if (connected) app.store.raUser else "RetroAchievements", nx, 74f, 21f, Pal.text, maxW = 300f, weight = 900)
        val status = when {
            !connected -> "○ Não conectado · toque para entrar"
            isRa && app.store.raToken.isEmpty() -> "○ RetroArch sem login · toque para entrar"
            else -> "● Conectado"
        }
        ui.txt(c, status, nx, 100f, 14f, if (on) 0xFF21A35E.toInt() else 0xFFF2843A.toInt(), maxW = 300f, weight = 800)
        val min = (System.currentTimeMillis() - app.playAt) / 60_000
        ui.txt(c, "jogando há $min min · ${app.playEmu?.name ?: "app"}", nx, 124f, 12f, Pal.muted, maxW = 300f, bold = false)
        hit(16f, 40f, 420f, 100f) {
            when { !connected -> app.act.askRetroAchievements(); isRa && app.store.raToken.isEmpty() -> app.raLoginFromPlay()
                else -> app.say("Conectado como ${app.store.raUser} ✓") }
        }
        // capa e nome do jogo, pequenos, à direita
        val cover = if (g.pkg != null) Art.appIcon(context, g.pkg) else Art.media(g, Scraper.Kind.COVER, 160)
        if (cover != null) ui.boxArt(c, cover, 548f, 50f, 64f, 80f, 6f, center = true) else ui.generatedCover(c, g, Catalog.sys(g.sys)?.color ?: Pal.accent, 548f, 58f, 64f)
        ui.txt(c, g.title, 540f, 96f, 13f, Pal.text, maxW = 100f, align = Paint.Align.RIGHT, weight = 800)
        achList(c, g, 152f)
    }

    // ---------- grade de slots com a fotinho de onde o jogo foi salvo ----------
    private val thumbs = HashMap<String, android.graphics.Bitmap?>()
    private fun thumb(f: java.io.File): android.graphics.Bitmap? {
        val k = f.path + ":" + f.lastModified()
        if (thumbs.containsKey(k)) return thumbs[k]
        thumbs[k] = null
        Thread { val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
            val b = runCatching { android.graphics.BitmapFactory.decodeFile(f.path, o) }.getOrNull()
            post { thumbs[k] = b; invalidate() } }.start()
        return null
    }

    private fun slotsGrid(c: Canvas, g: Game, y0: Float) {
        val slots = app.slots
        val cols = 4; val gap = 8f; val cw = (608f - gap * (cols - 1)) / cols
        val ch = minOf(118f, (H - 46f - y0 - 6f - gap) / 2)
        val ih = ch - 28f
        val cards = slots.size + 1
        for (i in 0 until minOf(cards, 8)) {
            val x = 16f + (i % cols) * (cw + gap); val y = y0 + (i / cols) * (ch + gap)
            if (i == slots.size) {   // + novo slot
                ui.card(c, x, y, cw, ch, 14f); ui.txt(c, "+", x + cw / 2, y + ch / 2 + 4f, 30f, Pal.muted, align = Paint.Align.CENTER)
                ui.txt(c, "Novo slot", x + cw / 2, y + ch - 10f, 12f, Pal.muted, align = Paint.Align.CENTER)
                hit(x, y, cw, ch) { app.addSlot() }
                continue
            }
            val s = slots[i]; val sel = s.n == app.slot
            ui.card(c, x, y, cw, ch, 14f)
            val b = s.thumb?.let { thumb(it) }
            if (b != null) ui.bitmap(c, b, x + 4f, y + 4f, cw - 8f, ih, 10f, cover = true)
            else { ui.round(c, x + 4f, y + 4f, cw - 8f, ih, 10f, Pal.track)
                ui.txt(c, if (s.state != null) "sem foto" else "vazio", x + cw / 2, y + 4f + ih / 2 + 5f, 12f, Pal.muted, align = Paint.Align.CENTER) }
            val label = "Slot ${s.n}" + if (s.time > 0) " · " + ui.ago(s.time) else ""
            ui.txt(c, label, x + 8f, y + ch - 9f, 11f, Pal.text, maxW = cw - 14f, weight = 800)
            if (sel) ui.border(c, x, y, cw, ch, 14f, Pal.accent, 3f)
            hit(x, y, cw, ch) { app.pickSlot(s.n) }
        }
        if (slots.isEmpty()) ui.txt(c, "Lendo os saves…", 320f, y0 + 60f, 13f, Pal.muted, align = Paint.Align.CENTER)
    }

    /** lista de conquistas com emblemas e páginas (usada no painel de jogo e no X da lista) */
    private fun achList(c: Canvas, g: Game, y0: Float) {
        val p = Cheevos.cached(g)
        when {
            !Cheevos.connected(app.store) -> ui.txt(c, "Conecte o RetroAchievements em Opções para ver as conquistas aqui.", 320f, y0 + 60f, 13f, Pal.muted, align = Paint.Align.CENTER)
            !Cheevos.supports(g) -> ui.txt(c, "Este sistema não tem conquistas pelo ZallOS.", 320f, y0 + 60f, 13f, Pal.muted, align = Paint.Align.CENTER)
            p == null -> ui.txt(c, "Procurando conquistas deste jogo…", 320f, y0 + 60f, 13f, Pal.muted, align = Paint.Align.CENTER)
            p.list.isEmpty() -> ui.txt(c, "Este jogo não tem conquistas no RetroAchievements.", 320f, y0 + 60f, 13f, Pal.muted, align = Paint.Align.CENTER)
            else -> {
                ui.txt(c, "🏆 ${p.got}/${p.list.size} conquistas · ${p.points}/${p.total} pts", 16f, y0 + 14f, 14f, Pal.text)
                ui.round(c, 16f, y0 + 22f, 608f, 8f, 4f, Pal.track)
                ui.round(c, 16f, y0 + 22f, 608f * p.got / p.list.size, 8f, 4f, 0xFFFFB800.toInt())
                val per = ((H - 46f - (y0 + 40f)) / 52f).toInt().coerceAtLeast(1)
                val pages = (p.list.size + per - 1) / per
                app.achPage = app.achPage.coerceIn(0, pages - 1)
                p.list.drop(app.achPage * per).take(per).forEachIndexed { i, a ->
                    val y = y0 + 40f + i * 52f
                    ui.card(c, 16f, y, 560f, 46f, 12f)
                    Cheevos.badge(a.badge, a.earned)?.let { ui.bitmap(c, it, 22f, y + 5f, 36f, 36f, 6f) }
                    ui.txt(c, a.title, 66f, y + 20f, 13f, if (a.earned) Pal.text else Pal.muted, maxW = 420f)
                    ui.txt(c, a.desc, 66f, y + 37f, 11f, Pal.muted, maxW = 430f, bold = false)
                    ui.txt(c, "${a.points}", 566f, y + 28f, 13f, if (a.earned) 0xFFFFB800.toInt() else Pal.muted, align = Paint.Align.RIGHT)
                }
                if (pages > 1) {
                    ui.card(c, 584f, y0 + 40f, 40f, 40f, 12f); ui.txt(c, "▲", 604f, y0 + 66f, 14f, Pal.text, align = Paint.Align.CENTER)
                    hit(584f, y0 + 40f, 40f, 40f) { app.achPage--; app.redraw() }
                    ui.card(c, 584f, y0 + 88f, 40f, 40f, 12f); ui.txt(c, "▼", 604f, y0 + 114f, 14f, Pal.text, align = Paint.Align.CENTER)
                    hit(584f, y0 + 88f, 40f, 40f) { app.achPage++; app.redraw() }
                    ui.txt(c, "${app.achPage + 1}/$pages", 604f, y0 + 150f, 11f, Pal.muted, align = Paint.Align.CENTER)
                }
            }
        }
    }

    private fun launching(c: Canvas) {
        val g = app.launching ?: return
        val e = app.playEmu
        ui.txt(c, if (g.pkg != null) "Abrindo ${g.title}…" else "Iniciando ${e?.name ?: "emulador"}…", 320f, 190f, 20f, Pal.text, maxW = 600f, align = Paint.Align.CENTER)
        val p = ((System.currentTimeMillis() - app.launchAt) / 2500f).coerceIn(0f, 1f)
        ui.round(c, 170f, 210f, 300f, 12f, 6f, Pal.track)
        ui.round(c, 170f, 210f, 300f * p, 12f, 6f, Catalog.sys(g.sys)?.color ?: Pal.accent)
        val where = if (app.dualScreen(g)) "O jogo usa as duas telas." else "O jogo abre na tela de cima. Aqui embaixo ficam salvar estado e conquistas."
        ui.txt(c, where, 320f, 260f, 13f, Pal.muted, maxW = 600f, align = Paint.Align.CENTER, bold = false)
        postInvalidateDelayed(33)
    }

    private fun media(c: Canvas) {
        val g = app.game() ?: return
        ui.card(c, 16f, 37f, 38f, 38f, 12f); ui.txt(c, "‹", 35f, 63f, 22f, Pal.text, align = Paint.Align.CENTER)
        hit(16f, 37f, 38f, 38f) { app.back(); app.redraw() }
        val tabs = listOf("Capa", "Fundo", "Logo")
        ui.round(c, 66f, 38f, 246f, 36f, 14f, Pal.track)
        tabs.forEachIndexed { i, t ->
            val x = 70f + i * 80f
            if (i == app.mediaTab) ui.card(c, x, 42f, 78f, 28f, 10f)
            ui.txt(c, t, x + 39f, 61f, 14f, if (i == app.mediaTab) Pal.text else Pal.muted, align = Paint.Align.CENTER)
            hit(x, 42f, 78f, 28f) { app.tapTab(i) }
        }
        // botão de busca por nome (X)
        ui.card(c, 486f, 38f, 138f, 36f, 14f)
        ui.round(c, 494f, 46f, 20f, 20f, 10f, 0xFF6B7585.toInt())
        ui.txt(c, "X", 504f, 60f, 11f, Color.WHITE, align = Paint.Align.CENTER)
        ui.txt(c, "Buscar nome", 520f, 61f, 13f, Pal.text)
        hit(486f, 38f, 138f, 36f) { app.askSearch() }
        val list = app.mediaList()
        if (app.found != null) ui.txt(c, "Resultados: ${app.foundLabel}  ·  B volta", 320f, 92f, 12f, Pal.muted, align = Paint.Align.CENTER, maxW = 600f)
        if (list.isEmpty()) {
            ui.txt(c, when { app.busy != null -> "Buscando imagens…"; app.found != null -> "Nada encontrado"; else -> "Nenhuma imagem deste tipo" }, 320f, 190f, 16f, Pal.muted, align = Paint.Align.CENTER)
            if (app.busy == null) ui.txt(c, "Aperte X para procurar pelo nome do jogo (ex.: zelda)", 320f, 216f, 13f, Pal.muted, align = Paint.Align.CENTER, bold = false)
            return
        }
        rows(c, list, app.mi, rowH = 64f, top = if (app.found != null) 100f else 86f, draw = { m, x, y, _ ->
            val b = Art.remote(m.url, (56 * ui.u).toInt()) { app.redraw() }
            if (b != null) ui.bitmap(c, b, x + 8f, y + 6f, 52f, 52f, 8f, cover = app.mediaTab != 2) else ui.round(c, x + 8f, y + 6f, 52f, 52f, 8f, Pal.track)
            ui.txt(c, m.name.ifEmpty { m.type }, x + 72f, y + 28f, 14f, Pal.text, maxW = 510f)
            ui.txt(c, listOf(siteOf(m.type), m.region.uppercase()).filter { it.isNotEmpty() }.joinToString(" · "), x + 72f, y + 48f, 11f, Pal.muted, bold = false, maxW = 510f)
        }, tap = app::tapMedia)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.y; lastY = e.y; dragging = false; velocity = 0f }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && kotlin.math.abs(e.y - downY) > 10f * ui.u) {
                    dragging = true; scrollY = lastOff; scrollSel = lastSel; scrollMode = app.mode
                }
                if (dragging) {
                    val d = (e.y - lastY) / ui.u
                    scrollY = ((scrollY ?: lastOff) - d).coerceIn(0f, lastMax); velocity = -d
                    lastY = e.y; invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) hits.lastOrNull { it.first.contains(e.x, e.y) }?.let { Sfx.play(Sfx.S.MOVE); it.second.invoke() }
                dragging = false
                app.redraw()
            }
            MotionEvent.ACTION_CANCEL -> { dragging = false; velocity = 0f }
        }
        return true
    }
}
