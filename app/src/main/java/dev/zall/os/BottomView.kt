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
            App.Mode.TROPHY -> trophy(c)
            App.Mode.APPS -> appsScreen(c)
            App.Mode.FILES -> filesScreen(c)
            App.Mode.MUSIC -> musicScreen(c)
            App.Mode.CHAT -> chatScreen(c)
        }
        // música tema: só no Hub, com um jogo escolhido
        // durante o jogo (e na abertura dele) o ZallOS fica em silêncio; o ZallMusic também cala a música do menu
        if (app.mode == App.Mode.PLAY || app.mode == App.Mode.LAUNCH || app.playing != null || app.away || ZallMusic.active) Music.want(null) else
        Music.want((if (app.mode == App.Mode.LIST && app.hub()) app.game()?.let { g -> musicMemo.getOrPut(g.key) { Music.fileFor(g)?.path ?: "" } }?.ifEmpty { null } else null) ?: Music.menu(context))
        if (app.mode == App.Mode.LIST && app.hub()) return   // o Hub tem barra própria
        statusBar(c)
        hints(c)
    }

    private var batt = -1 to false; private var wifi = -1; var statusAt = 0L

    /** barra de cima da tela de baixo: logo · Wi‑Fi · bateria · hora · foto do RetroAchievements */
    private fun statusBar(c: Canvas) {
        if (Pal.hub) { miniStatus(c); return }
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
            App.Mode.EMUS -> listOf("A" to (if (app.emuRows().getOrNull(app.ei)?.emu?.install == null) "Abrir" else "Instalar"), "Y" to "Desinstalar", "START" to "Instalar os que faltam", "B" to "Voltar")
            App.Mode.TROPHY -> listOfNotNull(if (app.trophyTab == 2) "A" to "Abrir" else if (app.trophyTab == 1) "A" to "Jogar" else null, "L/R" to "Aba", "B" to "Voltar")
            App.Mode.APPS -> listOf("A" to "Abrir", "B" to "Voltar")
            App.Mode.FILES -> listOf("A" to "Abrir", "Y" to if (app.side == 0) "Copiar →" else "← Copiar", "X" to "Opções", "B" to "Voltar")
            App.Mode.MUSIC -> { val r = app.musicRows().getOrNull(app.mui)
                listOfNotNull("A" to (when (r?.kind) { "track" -> if (r.track == ZallMusic.cur && ZallMusic.isPlaying) "Pausar" else "Tocar"; "new" -> "Criar"; else -> "Abrir" }),
                    when { r?.kind == "track" && app.musicTab == 1 && app.musicOpen != null -> "X" to "Tirar"; r?.kind == "track" -> "X" to "+ Playlist"; r?.kind == "pl" -> "X" to "Apagar"; else -> null },
                    "←→" to "Pular", "L/R" to "Aba", "B" to "Voltar") }
            App.Mode.CHAT -> listOf("A" to "Escrever", "↑↓" to "Rolar", "L/R" to "Sala", "B" to "Voltar")
            App.Mode.STORE -> { val it0 = app.storeItem(); val inst = it0?.let { Ports.installed(context, it) } == true
                if (app.storeInfo) listOfNotNull("A" to (if (inst) "Jogar" else "Instalar"), if (inst) "X" to "Desinstalar" else null, if ((it0?.shots?.size ?: 0) > 1) "◀▶" to "Fotos" else null, "B" to "Voltar")
                else if (it0?.droid != null) listOfNotNull("A" to "Detalhes", if (inst) "X" to "Desinstalar" else null, "Y" to "Filtro", "SELECT" to (if (Ports.droidByGenre) "Por nome" else "Por gênero"), "B" to "Voltar")
                else listOfNotNull("A" to (if (inst) "Jogar" else "Baixar"), "L/R" to "Aba", if (Ports.filters(app.storeTab).size > 1) "Y" to "Filtro" else null, "B" to "Voltar") }
        }
        var x = 14f
        if (Pal.hub && list.isNotEmpty()) {
            // pílula de vidro só do tamanho das dicas
            val tw = list.sumOf { (k, l) -> (maxOf(22f, ui.width(k, 10f) + 10f) + 5f + ui.width(l, 13f) + 16f).toDouble() }.toFloat() + 8f
            ui.round(c, 8f, y + 6f, tw, 34f, 17f, glass); ui.border(c, 8f, y + 6f, tw, 34f, 17f, glassHi, 1f)
            x = 18f
        }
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
            if (i == app.si && !Pal.hub) ui.border(c, x - 3f, y - 3f, size + 6f, size + 6f, size * .2f, Pal.accent, 4f)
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
        val chip = when (t.id) { "opt" -> "Ajustes"; "lib" -> "Conquistas"; "free" -> "Homebrew grátis"; "apps" -> "4 apps"; "store" -> "Loja de jogos grátis"; else -> ui.games(app.list(t.id).size) }
        val cw = ui.width(chip, 12f) + 22f
        ui.round(c, x, y, cw, 26f, 13f, t.color); ui.txt(c, chip, x + 11f, y + 17f, 12f, Color.WHITE)
        y += 50f
        val sub = sys?.let { s -> Launcher.emuFor(app.store, s)?.name?.let { "Abre no $it" } } ?: when (t.id) {
            "rec" -> "Os últimos que você jogou"; "fav" -> "Os que você marcou com Y"; "lib" -> "Últimas conquistas e progresso por jogo"; "free" -> "Baixe direto para o console"; else -> "" }
        ui.txt(c, sub, x, y, 14f, Pal.muted, maxW = w)
        hit(x, top, w, bot - top) { app.tapTile(app.si) }
        if (app.scanning) ui.txt(c, "Procurando jogos…", 440f, H - 56f, 13f, Pal.muted, align = Paint.Align.CENTER)
    }

    /** "capa" do sistema: quadrado na cor dele com o símbolo do emulador/sistema */
    /** símbolo do sistema já reduzido para o tamanho na tela (de 8 em 8 px), para o carrossel não reescalar a cada quadro */
    private val symCache = HashMap<String, android.graphics.Bitmap>()
    private fun symbol(id: String, px: Int): android.graphics.Bitmap? {
        if (PixelIcons.has(id)) return PixelIcons.sized(id, px)   // pixel‑art: ampliado sem filtro, nítido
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
        if (Pal.hub) {
            // visual novo: só o ícone pixelado, com sombra oval embaixo (sem quadrado)
            ui.round(c, x + size * .2f, y + size * .9f, size * .6f, size * .07f, size * .035f, if (Pal.dark) 0x55000000 else 0x22000000)
            symbol(t.id, ui.s(size).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(x + size / 2) - bm.width / 2f, ui.s(y + size / 2) - bm.height / 2f, logoPaint) }
                ?: ui.txt(c, t.short, x + size / 2, y + size * .62f, size * .3f, Pal.text, align = Paint.Align.CENTER, weight = 900)
            return
        }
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
        val car = app.homeStyle() == "carousel" && (app.store.listStyle == "carousel" || app.hub() && app.store.hubCar)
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
        if (app.hub()) { hubHome(c); return }
        if (app.homeStyle() == "carousel") { carousel(c); return }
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

    /** Início no visual novo: quadrados escuros com brilho em cima e o ícone do sistema grande no meio */
    private var homeScroll = 0f
    private var homePos = -1f
    /** Início em carrossel no visual novo: o console escolhido grande no meio, os vizinhos menores e apagados dos lados */
    private fun hubHomeCarousel(c: Canvas) {
        val tiles = app.tiles(); if (tiles.isEmpty()) return
        if (homePos < 0f || kotlin.math.abs(app.si - homePos) > 6f) homePos = app.si.toFloat()
        homePos += (app.si - homePos) * 0.3f
        if (kotlin.math.abs(app.si - homePos) < 0.01f) homePos = app.si.toFloat() else postInvalidateOnAnimation()
        val cy = 230f
        val near = tiles.indices.filter { kotlin.math.abs(it - homePos) <= 3.2f }.sortedByDescending { kotlin.math.abs(it - homePos) }
        for (i in near) {
            val t = tiles[i]; val d = i - homePos; val ad = kotlin.math.abs(d)
            val sz = 176f / (1f + ad * 0.45f)
            val x = 320f + d * 150f * (1f - 0.12f * minOf(ad, 3f)) - sz / 2; val y = cy - sz / 2
            tileSquare(c, x, y, sz, i == app.si)
            symbol(t.id, ui.s(sz * 0.66f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(x + sz / 2) - bm.width / 2f, ui.s(y + sz / 2 + 3f) - bm.height / 2f, logoPaint) }
                ?: ui.txt(c, t.short, x + sz / 2, y + sz / 2 + 14f, 36f, Pal.text, align = Paint.Align.CENTER)
            if (i != app.si) { ui.fill.color = (minOf(ad, 3f) * 45).toInt() shl 24 or (Pal.bg and 0xFFFFFF); c.drawRoundRect(android.graphics.RectF(ui.s(x), ui.s(y), ui.s(x + sz), ui.s(y + sz)), ui.s(18f), ui.s(18f), ui.fill) }
            hit(x, y, sz, sz) { app.tapTile(i) }
        }
        val t = tiles.getOrNull(app.si) ?: return
        ui.txt(c, label(t), 320f, 368f, 22f, Pal.text, align = Paint.Align.CENTER, weight = 900)
        // pontinhos de posição
        val n = tiles.size; var dx = 320f - (n * 10f) / 2
        for (i in 0 until n) { ui.round(c, dx + (if (i == app.si) 0f else 2f), 386f, if (i == app.si) 14f else 6f, 6f, 3f, if (i == app.si) Pal.accent else Pal.track); dx += if (i == app.si) 18f else 10f }
    }

    private fun hubHome(c: Canvas) {
        if (app.homeStyle() == "hcarousel") { hubHomeCarousel(c); return }
        if (app.homeStyle() == "carousel") { carousel(c); return }   // vertical: emenda no carrossel de jogos
        val tiles = app.tiles(); val cols = 5; val sz = 104f; val gap = 12f
        val x0 = (640f - cols * sz - (cols - 1) * gap) / 2; val top = 44f; val bot = H - 50f
        val selRow = app.si / cols
        val rowsVis = ((bot - top + gap) / (sz + gap)).toInt().coerceAtLeast(1)
        val firstRow = (selRow - rowsVis + 1).coerceAtLeast(0).let { if (selRow < homeScroll) selRow else maxOf(it, homeScroll.toInt()) }
        homeScroll = firstRow.toFloat()
        c.save(); c.clipRect(0f, ui.s(top - 6f), width.toFloat(), ui.s(bot))
        tiles.forEachIndexed { i, t ->
            val row = i / cols - firstRow; if (row < 0 || row >= rowsVis + 1) return@forEachIndexed
            val x = x0 + (i % cols) * (sz + gap); val y = top + row * (sz + gap)
            val sel = i == app.si
            tileSquare(c, x, y, sz, sel)
            val ic = sz * 0.66f
            val bm = symbol(t.id, ui.s(ic).toInt())
            if (bm != null) c.drawBitmap(bm, ui.s(x + sz / 2) - bm.width / 2f, ui.s(y + sz / 2 + 3f) - bm.height / 2f, logoPaint)
            else ui.txt(c, t.short, x + sz / 2, y + sz / 2 + 16f, 40f, Pal.text, align = Paint.Align.CENTER)
            hit(x, y, sz, sz) { app.tapTile(i) }
        }
        c.restore()
        if (app.scanning) ui.txt(c, "Procurando jogos…", 320f, top - 8f, 12f, soft, align = Paint.Align.CENTER)
    }

    /** quadrado no visual novo: corpo escuro, faixa de brilho no alto, borda branca quando escolhido */
    private fun tileSquare(c: Canvas, x: Float, y: Float, sz: Float, sel: Boolean) {
        ui.round(c, x, y + 3f, sz, sz, 18f, if (Pal.dark) 0x66000000 else 0x1A000000)                       // sombra
        ui.round(c, x, y, sz, sz, 18f, if (Pal.dark) (if (sel) 0xB33A3E46.toInt() else 0x802A2D33.toInt()) else (if (sel) 0xE6FFFFFF.toInt() else 0x99FFFFFF.toInt()))
        ui.round(c, x + 6f, y + 5f, sz - 12f, sz * 0.32f, 13f, if (Pal.dark) 0x14FFFFFF else 0x99FFFFFF.toInt())    // brilho
        ui.border(c, x, y, sz, sz, 18f, if (sel) Pal.accent else Pal.edge, if (sel) 3.5f else 1f)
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
        if (app.hub()) { hub(c); return }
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

    // ---------- estilo Hub (moderno): vidro escuro sobre a arte do jogo, chips de sistema e capas lado a lado ----------
    private val glass get() = Pal.glass; private val glassHi get() = Pal.edge; private val teal get() = Pal.accent; private val tealBg get() = Pal.chipOn
    private val soft get() = Pal.muted
    private val musicMemo = HashMap<String, String>()
    private val dimPaint = Paint().apply { isFilterBitmap = false; alpha = 150 }
    private var hubPos = -1f; private var hubTile = ""; private var chipOff = 0f; private var hubWarmAt = 0L; private var hubWarmed = ""

    private fun hub(c: Canvas) {
        val t = app.tile() ?: return
        val games = app.list(t.id); val g = games.getOrNull(app.gi)
        // fundo: arte do jogo escolhido, escurecida (sem arte: escuro liso)
        val bg = g?.takeIf { it.pkg == null }?.let { Art.backdrop(it, width, height) }
        if (bg != null) c.drawBitmap(bg, 0f, 0f, null) else c.drawColor(0xFF14161B.toInt())
        ui.fill.color = if (bg != null) Pal.veil else 0x00000000; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill)

        // pílula de cima: sistema, emulador e posição na lista
        val sys = Catalog.sys(t.id)
        ui.round(c, 150f, 10f, 300f, 46f, 23f, glass); ui.border(c, 150f, 10f, 300f, 46f, 23f, glassHi, 1f)
        ui.round(c, 158f, 16f, 34f, 34f, 17f, t.color)
        symbol(t.id, ui.s(26f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(175f) - bm.width / 2f, ui.s(33f) - bm.height / 2f, logoPaint) }
            ?: ui.txt(c, t.short.take(3), 175f, 38f, 11f, Color.WHITE, align = Paint.Align.CENTER, weight = 900)
        ui.txt(c, t.name, 202f, 31f, 13f, Pal.text, maxW = 180f, weight = 900)
        val sub = if (Music.playing) "♫ tocando o tema do jogo" else sys?.let { s -> Launcher.emuFor(app.store, s)?.name?.let { "Abre no $it" } } ?: when (t.id) { "all" -> "Todos os seus jogos"; "rec" -> "Os últimos que você jogou"; else -> "" }
        ui.txt(c, sub, 202f, 46f, 10f, soft, maxW = 180f, bold = false)
        if (games.isNotEmpty()) {
            ui.txt(c, "${app.gi + 1} / ${games.size}", 440f, 37f, 12f, Pal.text, align = Paint.Align.RIGHT, weight = 800)
            ui.round(c, 202f, 51f, 236f, 2f, 1f, 0x33FFFFFF)
            ui.round(c, 202f, 51f, 236f * (app.gi + 1) / games.size, 2f, 1f, teal)
        }
        // pílula da direita: Wi‑Fi, bateria e hora
        hubStatus(c)
        ui.zallMark(c, 16f, 38f, 17f)
        // modo Carrossel: só as capas em arco e o jogo escolhido ao lado, sobre a arte do jogo
        if (app.store.hubCar && games.isNotEmpty()) {
            gameCarousel(c, games)
            ui.txt(c, "A Jogar · ↑↓ Jogos · L/R Sistema · Y Favorito" + (if (games.getOrNull(app.gi)?.pkg != null) " · START Desinstalar" else "") + " · B Menu", 320f, 474f, 10f, soft, align = Paint.Align.CENTER, bold = false)
            return
        }

        // ---- sistemas no alto, em chips com nome e quantidade (L/R ou ↑↓ trocam) ----
        val ch = app.chips()
        val sel = ch.indexOfFirst { it.id == t.id }.coerceAtLeast(0)
        val rowY = 70f; val rowH = 40f
        ui.round(c, 16f, rowY - 4f, 560f, rowH + 8f, 24f, glass); ui.border(c, 16f, rowY - 4f, 560f, rowH + 8f, 24f, glassHi, 1f)
        fun arrow(x: Float, s: String, d: Int) { ui.round(c, x, rowY + 5f, 30f, 30f, 15f, glassHi); ui.txt(c, s, x + 15f, rowY + 26f, 15f, Pal.text, align = Paint.Align.CENTER, weight = 900); hit(x, rowY, 30f, rowH) { app.hubChip(d) } }
        arrow(22f, "‹", -1); arrow(540f, "›", 1)
        val cx0 = 60f; val cx1 = 532f
        val ws = ch.map { ui.width(chipLabel(it), 14f, 700) + ui.width(if (it.id == "store") "" else "${app.list(it.id).size}", 11f, 700) + 36f }
        val selX = ws.take(sel).sum() + sel * 6f
        val target = (selX + ws.getOrElse(sel) { 0f } / 2 - (cx1 - cx0) / 2).coerceIn(0f, maxOf(0f, ws.sum() + ch.size * 6f - (cx1 - cx0)))
        chipOff += (target - chipOff) * 0.35f; if (kotlin.math.abs(target - chipOff) > 0.5f) postInvalidateOnAnimation() else chipOff = target
        c.save()
        var x = cx0 - chipOff
        ch.forEachIndexed { i, tl ->
            val w = ws[i]; val on = i == sel
            if (x >= cx0 - 1f && x + w <= cx1 + 1f) {   // só chips inteiros: nada cortado nos cantos
                if (on) { ui.round(c, x, rowY + 3f, w, rowH - 6f, 17f, teal); glowBorder(c, x - 2f, rowY + 1f, w + 4f, rowH - 2f, 19f, 2f) }
                val lbl = chipLabel(tl)
                ui.txt(c, lbl, x + 15f, rowY + 26f, 14f, if (on) 0xFF101216.toInt() else Pal.text, weight = 700)
                ui.txt(c, if (tl.id == "store") "" else "${app.list(tl.id).size}", x + 21f + ui.width(lbl, 14f, 700), rowY + 26f, 11f, if (on) 0xCC101216.toInt() else soft, weight = 700)
                val hx = maxOf(x, cx0); val hw = minOf(x + w, cx1) - hx
                if (hw > 0) hit(hx, rowY, hw, rowH) { app.pickChip(tl.id) }
            }
            x += w + 6f
        }
        c.restore()
        // botões quadrados: Opções (três pontos) e Loja (carrinho)
        val bs = rowH + 8f
        squareBtn(c, 584f, rowY - 4f, bs) { x0, y0 -> symbol("opt", ui.s(32f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(x0 + bs / 2) - bm.width / 2f, ui.s(y0 + bs / 2) - bm.height / 2f, logoPaint) } }
        hit(584f, rowY - 4f, bs, bs) { app.mode = App.Mode.OPTIONS; app.oi = 0; app.redraw() }
        if (false) squareBtn(c, 584f, rowY - 4f, bs) { x0, y0 -> symbol("store", ui.s(30f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(x0 + bs / 2) - bm.width / 2f, ui.s(y0 + bs / 2) - bm.height / 2f, logoPaint) } }

        // ---- linha do sistema escolhido: nome, jogos e quando jogou o jogo escolhido ----
        if (t.id == "store") {
            // chamada da loja dentro do Hub
            val cw = 420f; val cx = 320f - cw / 2; val cy = 190f
            ui.round(c, cx, cy, cw, 210f, 24f, glass); glowBorder(c, cx, cy, cw, 210f, 24f, 2f)
            symbol("store", ui.s(72f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(320f) - bm.width / 2f, ui.s(cy + 64f) - bm.height / 2f, logoPaint) }
            ui.txt(c, "Loja de jogos grátis", 320f, cy + 132f, 22f, Pal.text, align = Paint.Align.CENTER, weight = 900)
            ui.txt(c, "2 Telas · Ports de PC · Android · Homebrew", 320f, cy + 156f, 12f, soft, align = Paint.Align.CENTER, weight = 600)
            val bw = 150f
            ui.round(c, 320f - bw / 2, cy + 170f, bw, 30f, 15f, teal)
            ui.txt(c, "A  Abrir a loja", 320f, cy + 190f, 13f, 0xFF101216.toInt(), align = Paint.Align.CENTER, weight = 900)
            hit(cx, cy, cw, 210f) { app.openStore() }
        } else if (t.id == "apps") {
            val cw = 420f; val cx = 320f - cw / 2; val cy = 190f
            ui.round(c, cx, cy, cw, 210f, 24f, glass); glowBorder(c, cx, cy, cw, 210f, 24f, 2f)
            listOf("web", "music", "chat").forEachIndexed { i, id -> PixelIcons.sized(id, ui.s(56f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(320f + (i - 1) * 80f) - bm.width / 2f, ui.s(cy + 60f) - bm.height / 2f, logoPaint) } }
            ui.txt(c, "Apps do ZallOS", 320f, cy + 132f, 22f, Pal.text, align = Paint.Align.CENTER, weight = 900)
            ui.txt(c, "ZallWeb · ZallMusic · Comunidade", 320f, cy + 156f, 12f, soft, align = Paint.Align.CENTER, weight = 600)
            val bw = 150f
            ui.round(c, 320f - bw / 2, cy + 170f, bw, 30f, 15f, teal)
            ui.txt(c, "A  Abrir", 320f, cy + 190f, 13f, 0xFF101216.toInt(), align = Paint.Align.CENTER, weight = 900)
            hit(cx, cy, cw, 210f) { app.openApps() }
        } else if (games.isEmpty()) ui.txt(c, if (t.id == "fav") "Aperte Y num jogo para favoritar" else "Nada aqui ainda", 320f, 300f, 16f, soft, align = Paint.Align.CENTER)
        else if (g != null) {
            val last = app.store.lastPlayed(g.key)
            val tag = (if (last <= 0) "nunca jogado" else "jogado " + ui.ago(last)) + if (app.store.isFav(g.key)) "  ★" else ""
            val tw = ui.width(tag, 11f) + 22f
            ui.round(c, 618f - tw, 126f, tw, 24f, 12f, glass); ui.border(c, 618f - tw, 126f, tw, 24f, 12f, glassHi, 1f)
            ui.txt(c, tag, 618f - tw + 11f, 142f, 11f, Pal.text, weight = 800)
        }


        // capas lado a lado: a escolhida maior, na esquerda
        if (games.isEmpty()) return
        val tid = t.id
        if (hubPos < 0f || tid != hubTile || kotlin.math.abs(app.gi - hubPos) > 8f) { hubPos = app.gi.toFloat(); hubTile = tid }
        hubPos += (app.gi - hubPos) * 0.3f
        if (kotlin.math.abs(app.gi - hubPos) < 0.01f) hubPos = app.gi.toFloat() else postInvalidateOnAnimation()
        if (app.store.hubCar) hubCarousel(c, games) else {
        val bigW = 222f; val bigH = 296f; val smW = 158f; val smH = 210f; val gap = 14f; val base = 466f
        // pulinho ao trocar de jogo
        if (app.gi != hubSelGi) { hubSelGi = app.gi; hubSelAt = System.currentTimeMillis() }
        val pt = ((System.currentTimeMillis() - hubSelAt) / 260f).coerceIn(0f, 1f)
        val pop = 1f + 0.07f * kotlin.math.sin(pt * Math.PI.toFloat()) * (1f - pt * .4f)
        val first = maxOf(0, (hubPos - 1.2f).toInt()); val lastI = minOf(games.size - 1, (hubPos + 6f).toInt())
        for (i in first..lastI) {
            val d = i - hubPos
            val k = (1f - kotlin.math.abs(d)).coerceIn(0f, 1f)          // 1 = escolhida
            val w = (smW + (bigW - smW) * k) * (if (i == app.gi) pop else 1f); val h = (smH + (bigH - smH) * k) * (if (i == app.gi) pop else 1f)
            val x = 24f + (if (d <= 0) d * (smW + gap) else d * (smW + gap) + (bigW - smW) * (1f - k).coerceAtMost(1f) * 0f + (bigW - smW) * minOf(1f, d))
            if (x > 640f || x + w < 0f) continue
            val r = coverIn(c, games[i], x, base - h, w, h)
            if (i == app.gi) glowBorder(c, r.left - 4f, r.top - 4f, r.width() + 8f, r.height() + 8f, 11f)
            else dim(c, r, 0x55)
            hit(r.left, r.top, r.width(), r.height()) { app.tapGame(i) }
        }
        }
        hubFooter(c, games, t, ch, sel)
    }

    private fun hubFooter(c: Canvas, games: List<Game>, t: App.Tile, ch: List<App.Tile>, sel: Int) {
        // dica dos botões
        ui.txt(c, "A Jogar · ↑↓ ou L/R Sistema · X Conquistas · Y Favorito · START Ajustes", 320f, 477f, 10f, soft, align = Paint.Align.CENTER, bold = false)
        // logos e capas dos próximos já vão carregando
        for (dd in intArrayOf(1, 2)) games.getOrNull(app.gi + dd)?.takeIf { it.pkg == null }?.let { Art.media(it, Scraper.Kind.COVER, (250 * ui.u).toInt()) }
        // parado: prepara em segundo plano as primeiras capas dos sistemas vizinhos (trocar de chip fica instantâneo)
        if (!app.moving()) {
            if (hubWarmAt == 0L) { hubWarmAt = System.currentTimeMillis(); postInvalidateDelayed(650) }
            else if (System.currentTimeMillis() - hubWarmAt >= 600 && hubWarmed != t.id) {
                hubWarmed = t.id
                for (d in intArrayOf(1, -1)) ch.getOrNull((sel + d + ch.size) % ch.size)?.let { Art.warm(app.list(it.id)) }
            }
        } else { hubWarmAt = 0L; hubWarmed = "" }
    }

    /** Hub em carrossel: a capa escolhida grande no meio, as vizinhas menores e mais escuras dos dois lados */
    private fun hubCarousel(c: Canvas, games: List<Game>) {
        val cyBase = 470f; val bigW = 150f; val bigH = 190f; val step = 112f
        val near = games.indices.filter { kotlin.math.abs(it - hubPos) <= 3.3f }.sortedByDescending { kotlin.math.abs(it - hubPos) }
        for (i in near) {
            val d = i - hubPos; val ad = kotlin.math.abs(d)
            val k = 1f / (1f + ad * 0.32f)
            val w = bigW * k; val h = bigH * k
            val cx = 320f + d * step * (1f - 0.08f * minOf(ad, 3f))
            val r = coverIn(c, games[i], cx - w / 2, cyBase - h, w, h)
            if (i == app.gi) ui.border(c, r.left - 3f, r.top - 3f, r.width() + 6f, r.height() + 6f, 9f, teal, 3.5f)
            else dim(c, r, (minOf(ad, 3f) * 50 + 40).toInt())
            hit(r.left, r.top, r.width(), r.height()) { app.tapGame(i) }
        }
    }

    /** capa no formato de verdade (sem cortar): cabe dentro da caixa, encostada embaixo e centralizada */
    private fun coverIn(c: Canvas, g: Game, x: Float, y: Float, w: Float, h: Float): android.graphics.RectF {
        val cover = if (g.pkg != null) Art.appIcon(context, g.pkg) else Art.media(g, Scraper.Kind.COVER, (250 * ui.u).toInt())
        if (cover == null) {
            ui.round(c, x, y, w, h, 8f, Catalog.sys(g.sys)?.color ?: 0xFF2E3440.toInt())
            ui.wrapUp(c, g.title, x + 8f, y + h - 12f, 12f, Color.WHITE, w - 16f, 14f, lines = 3)
            return android.graphics.RectF(x, y, x + w, y + h)
        }
        val k = minOf(w / cover.width, h / cover.height)
        val cw = cover.width * k; val ch = cover.height * k
        val cx = x + (w - cw) / 2; val cy = y + h - ch
        ui.bitmap(c, cover, cx, cy, cw, ch, 6f)
        return android.graphics.RectF(cx, cy, cx + cw, cy + ch)
    }
    private fun dim(c: Canvas, r: android.graphics.RectF, a: Int) { ui.fill.color = (a.coerceIn(0, 255) shl 24); c.drawRoundRect(android.graphics.RectF(ui.s(r.left), ui.s(r.top), ui.s(r.right), ui.s(r.bottom)), ui.s(6f), ui.s(6f), ui.fill) }
    private var hubSelGi = -1; private var hubSelAt = 0L
    /** contorno animado na cor de destaque: um brilho branco corre em volta e uma aura pulsa por fora */
    private fun glowBorder(c: Canvas, x: Float, y: Float, w: Float, h: Float, rad: Float, width: Float = 3.5f) {
        val now = System.currentTimeMillis()
        val pulse = 0.5f + 0.5f * kotlin.math.sin(now / 420.0).toFloat()
        ui.border(c, x - 3f, y - 3f, w + 6f, h + 6f, rad + 3f, ((0x30 + (0x40 * pulse).toInt()) shl 24) or (Pal.accent and 0xFFFFFF), 4f)
        val cx = ui.s(x + w / 2); val cy = ui.s(y + h / 2)
        val sweep = android.graphics.SweepGradient(cx, cy, intArrayOf(Pal.accent, Pal.accent, 0xFFFFFFFF.toInt(), Pal.accent, Pal.accent), floatArrayOf(0f, .42f, .5f, .58f, 1f))
        val m = android.graphics.Matrix(); m.setRotate((now % 2400L) * 360f / 2400f, cx, cy); sweep.setLocalMatrix(m)
        ui.stroke.shader = sweep; ui.stroke.color = -0x1000000
        ui.border(c, x, y, w, h, rad, -0x1000000, width)
        ui.stroke.shader = null
        if (!app.moving()) postInvalidateDelayed(33) else postInvalidateOnAnimation()
    }

    private fun squareBtn(c: Canvas, x: Float, y: Float, s: Float, icon: (Float, Float) -> Unit) {
        ui.round(c, x, y, s, s, 12f, glass); ui.border(c, x, y, s, s, 12f, glassHi, 1f); icon(x, y)
    }

    private fun chipLabel(t: App.Tile) = when { t.id == "md" -> "Mega Drive"; t.id == "store" -> "Loja"; Catalog.sys(t.id) != null -> t.short; else -> t.name }

    /** barra de cima das outras telas no visual novo: logo à esquerda e uma pílula de vidro com Wi‑Fi, bateria e hora */
    private fun miniStatus(c: Canvas) {
        ui.zallMark(c, 14f, 22f, 16f)
        val now = System.currentTimeMillis()
        if (now - statusAt > 20_000) { statusAt = now; batt = app.act.battery(); wifi = app.act.wifiLevel(); postInvalidateDelayed(20_000) }
        val time = clock.format(Date()); val (lvl, chg) = batt
        val pw = 132f; val px = 632f - pw; val py = 4f; val ph = 26f
        ui.round(c, px, py, pw, ph, 13f, glass); ui.border(c, px, py, pw, ph, 13f, glassHi, 1f)
        ui.txt(c, time, 620f, 22f, 13f, Pal.text, align = Paint.Align.RIGHT, weight = 900)
        var x = 620f - ui.width(time, 13f, 900) - 10f
        if (lvl >= 0) {
            val lbl = "$lvl%"; ui.txt(c, lbl, x, 21f, 10f, Pal.text, align = Paint.Align.RIGHT, weight = 800)
            x -= ui.width(lbl, 10f, 800) + 5f
            val bw = 17f; val bx = x - bw
            ui.border(c, bx, 11f, bw, 11f, 3f, Pal.text, 1.3f); ui.round(c, bx + bw, 14f, 2f, 5f, 1f, Pal.text)
            ui.round(c, bx + 2f, 13f, (bw - 4f) * lvl / 100f, 7f, 1.5f, if (chg) 0xFF21B573.toInt() else if (lvl <= 15) 0xFFE04848.toInt() else Pal.text)
            x = bx - 10f
        }
        val cx = x - 5f; val cy = 22f
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeWidth = ui.s(1.8f) }
        for (i in 1..3) { p.color = if (wifi >= i) Pal.text else 0x55FFFFFF; val r = 3f * i
            c.drawArc(android.graphics.RectF(ui.s(cx - r), ui.s(cy - r), ui.s(cx + r), ui.s(cy + r)), 225f, 90f, false, p) }
        hit(px, 0f, pw, 30f) { app.act.openWifi() }
    }

    private fun hubStatus(c: Canvas) {
        val now = System.currentTimeMillis()
        if (now - statusAt > 20_000) { statusAt = now; batt = app.act.battery(); wifi = app.act.wifiLevel(); postInvalidateDelayed(20_000) }
        val time = clock.format(Date())
        val (lvl, chg) = batt
        val pw = 150f; val px = 624f - pw
        ui.round(c, px, 10f, pw, 46f, 23f, glass); ui.border(c, px, 10f, pw, 46f, 23f, glassHi, 1f)
        ui.txt(c, time, 612f, 39f, 15f, Pal.text, align = Paint.Align.RIGHT, weight = 900)
        var x = 612f - ui.width(time, 15f, 900) - 12f
        if (lvl >= 0) {
            val lbl = "$lvl%"; ui.txt(c, lbl, x, 38f, 11f, Pal.text, align = Paint.Align.RIGHT, weight = 800)
            x -= ui.width(lbl, 11f, 800) + 6f
            val bw = 20f; val bx = x - bw
            ui.border(c, bx, 26f, bw, 13f, 3.5f, Pal.text, 1.5f); ui.round(c, bx + bw, 29.5f, 2.5f, 6f, 1f, Pal.text)
            ui.round(c, bx + 2.5f, 28.5f, (bw - 5f) * lvl / 100f, 8f, 2f, if (chg) 0xFF21B573.toInt() else if (lvl <= 15) 0xFFE04848.toInt() else Pal.text)
            if (chg) bolt(c, bx + bw / 2, 32.5f)
            x = bx - 12f
        }
        val cx = x - 6f; val cy = 39f
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeWidth = ui.s(2f) }
        for (i in 1..3) { p.color = if (wifi >= i) Pal.text else 0x55FFFFFF; val r = 3.6f * i
            c.drawArc(android.graphics.RectF(ui.s(cx - r), ui.s(cy - r), ui.s(cx + r), ui.s(cy + r)), 225f, 90f, false, p) }
        hit(px, 10f, pw, 46f) { app.act.openWifi() }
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
            if (o.label == "Cor de destaque") Pal.tints.forEachIndexed { k, tn -> val dx = x + 250f + k * 22f
                ui.round(c, dx, y + 21f, 16f, 16f, 8f, if (Pal.dark) tn.second else tn.third); if (k == Pal.tint) ui.border(c, dx - 3f, y + 18f, 22f, 22f, 11f, Pal.text, 2f) }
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
            val danger = o.label.startsWith("Desinstalar")
            if (danger) ui.round(c, x, y, 608f, 58f, 16f, if (Pal.dark) 0x40E04A4A else 0x26E04A4A)   // vermelho leve: ação que apaga
            ui.txt(c, o.label, x + 16f, y + 36f, 15f, if (danger) (if (Pal.dark) 0xFFFF9A9A.toInt() else 0xFFC0392B.toInt()) else Pal.text, maxW = 330f)
            if (o.value == "‹ ● ›") {   // amostra da cor
                ui.txt(c, "‹", x + 540f, y + 36f, 15f, Pal.muted); ui.txt(c, "›", x + 584f, y + 36f, 15f, Pal.muted)
                ui.round(c, x + 554f, y + 15f, 26f, 26f, 13f, col)
            } else ui.txt(c, o.value, x + 592f, y + 36f, 13f, Pal.muted, maxW = 260f, align = Paint.Align.RIGHT)
        }, tap = app::tapCfg)
    }

    private fun emus(c: Canvas) {
        header(c, "Emuladores", "instalar · abrir · desinstalar", 0xFF6B7585.toInt(), "opt")
        rows(c, app.emuRows(), app.ei, draw = { r, x, y, _ ->
            ui.txt(c, r.emu.name, x + 16f, y + 26f, 15f, Pal.text, maxW = 330f)
            ui.txt(c, r.systems + (r.emu.install?.github?.let { " · $it" } ?: ""), x + 16f, y + 46f, 11f, Pal.muted, maxW = 400f, bold = false)
            val ok = r.pkg != null
            ui.txt(c, if (ok) "✓ instalado" else "Baixar ›", x + 592f, y + 36f, 13f, if (ok) 0xFF21A35E.toInt() else Pal.accent, align = Paint.Align.RIGHT)
        }, tap = app::tapEmu)
    }

    /** fundo escuro com manchas de cor, como no Hub (Loja e Conquistas) */
    private fun darkBg(c: Canvas) {
        c.drawColor(0xFF121118.toInt())
        ui.fill.shader = android.graphics.RadialGradient(ui.s(90f), ui.s(420f), ui.s(300f), 0x553A2A66, 0x00000000, android.graphics.Shader.TileMode.CLAMP); ui.fill.color = -0x1000000
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill)
        ui.fill.shader = android.graphics.RadialGradient(ui.s(560f), ui.s(40f), ui.s(300f), 0x44173A3A, 0x00000000, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill); ui.fill.shader = null
    }

    /** abas em chips numa barra de vidro, com ícone pixel e contagem */
    private fun tabBar(c: Canvas, labels: List<String>, icons: List<String?>, counts: List<String>, sel: Int, pick: (Int) -> Unit) {
        val rowY = 40f; val rowH = 40f
        ui.round(c, 16f, rowY - 4f, 608f, rowH + 8f, 24f, glass); ui.border(c, 16f, rowY - 4f, 608f, rowH + 8f, 24f, glassHi, 1f)
        val tw = (600f - 8f) / labels.size
        labels.forEachIndexed { i, label ->
            val x = 20f + 4f + i * tw; val on = i == sel
            if (on) { ui.round(c, x, rowY + 2f, tw - 8f, rowH - 4f, 18f, teal); glowBorder(c, x - 2f, rowY, tw - 4f, rowH, 20f, 2f) }
            val n = counts.getOrElse(i) { "" }; val ic = icons.getOrNull(i)
            val lw = ui.width(label, 14f, 800) + (if (ic != null) 26f else 0f) + (if (n.isEmpty()) 0f else ui.width(n, 11f, 700) + 6f)
            val lx = x + (tw - 8f - lw) / 2
            if (ic != null) PixelIcons.sized(ic, ui.s(22f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(lx + 10f) - bm.width / 2f, ui.s(rowY + rowH / 2) - bm.height / 2f, logoPaint) }
            val tx = lx + (if (ic != null) 26f else 0f)
            ui.txt(c, label, tx, rowY + 26f, 14f, if (on) 0xFF101216.toInt() else Pal.text, weight = 800)
            if (n.isNotEmpty()) ui.txt(c, n, tx + 6f + ui.width(label, 14f, 800), rowY + 26f, 11f, if (on) 0xCC101216.toInt() else soft, weight = 700)
            hit(x, rowY, tw - 8f, rowH) { pick(i) }
        }
    }

    // ---------------- Apps ----------------
    private val appInfo = mapOf(
        "web" to Triple("ZallWeb", "Navegador com cursor no controle", 0xFF2F8CFF.toInt()),
        "music" to Triple("ZallMusic", "Suas músicas: MP3, M4A, FLAC…", 0xFFFF5C9E.toInt()),
        "files" to Triple("ZallArquivos", "Pastas, copiar e mandar jogos pelo PC", 0xFFFFB800.toInt()),
        "chat" to Triple("Comunidade", "Converse por idioma com quem usa o ZallOS", 0xFF21B573.toInt()))

    /** ZallArquivos: dois painéis com as setas de copiar e mover no meio */
    private fun filesScreen(c: Canvas) {
        darkBg(c)
        val H = height / ui.u
        val top = 52f; val pw = 262f; val mid = 84f; val xs = floatArrayOf(16f, 16f + pw + mid)
        for (s in 0..1) {
            val x = xs[s]; val on = s == app.side
            val d = app.fdir[s]; val items = app.fileItems(s); val list = app.fileList(s)
            ui.round(c, x, top, pw, 42f, 14f, if (on) Pal.accent else Pal.glass); if (!on) ui.border(c, x, top, pw, 42f, 14f, Pal.edge, 1f)
            PixelIcons.sized(if (d == null) "all" else "files", ui.s(24f).toInt())?.let { b -> c.drawBitmap(b, ui.s(x + 10f), ui.s(top + 9f), logoPaint) }
            ui.txt(c, d?.name ?: "Início", x + 42f, top + 27f, 14f, if (on) Color.WHITE else Pal.text, maxW = pw - 100f, weight = 900)
            if (items.isNotEmpty()) ui.txt(c, "${app.fidx[s] + 1}/${items.size}", x + pw - 10f, top + 27f, 11f, if (on) 0xDDFFFFFF.toInt() else Pal.muted, align = Paint.Align.RIGHT, weight = 800)
            hit(x, top, pw, 42f) { app.side = s; app.redraw() }
            val rowH = 40f; val y0 = top + 52f; val vis = ((H - 66f - y0) / rowH).toInt().coerceAtLeast(1)
            val sel = app.fidx[s]; val first = (sel - vis / 2).coerceIn(0, maxOf(0, items.size - vis))
            if (items.isEmpty()) ui.txt(c, "Pasta vazia", x + pw / 2, y0 + 40f, 13f, Pal.muted, align = Paint.Align.CENTER, weight = 700)
            for (i in first until minOf(items.size, first + vis)) {
                val o = items[i]; val y = y0 + (i - first) * rowH
                if (i == sel) {
                    ui.round(c, x, y, pw, rowH - 4f, 10f, if (on) (Pal.accent and 0x00FFFFFF) or 0x40000000 else if (Pal.dark) 0x18FFFFFF else 0x14000000)
                    if (on) ui.border(c, x, y, pw, rowH - 4f, 10f, Pal.accent, 2f)
                }
                val f = list.getOrNull(i)
                val ic = when { d == null -> if (o.label.startsWith("Cartão")) "gba" else if (o.label.startsWith("Pasta")) "dual" else "all"; f?.isDirectory == true -> "files"; else -> fileIcon(f) }
                PixelIcons.sized(ic, ui.s(22f).toInt())?.let { b -> c.drawBitmap(b, ui.s(x + 8f), ui.s(y + 7f), logoPaint) }
                ui.txt(c, o.label, x + 38f, y + 17f, 12.5f, Pal.text, maxW = pw - 46f, weight = 700)
                ui.txt(c, o.value, x + 38f, y + 31f, 10f, Pal.muted, maxW = pw - 46f, weight = 600)
                hit(x, y, pw, rowH - 4f) { if (app.side == s && app.fidx[s] == i) app.confirm() else { app.side = s; app.fidx[s] = i }; app.redraw() }
            }
        }
        // setas no meio: copiar e mover para a direita e para a esquerda
        val bx = 16f + pw + 10f; val bw = mid - 20f
        val btns = listOf(Triple("→", "copiar", 1 to false), Triple("→", "mover", 1 to true), Triple("←", "copiar", 0 to false), Triple("←", "mover", 0 to true))
        btns.forEachIndexed { i, (arrow, label, act) ->
            val by = 108f + i * 70f + (if (i >= 2) 12f else 0f)
            val towardActive = act.first != app.side
            val col = if (act.second) 0xFFFF8A3D.toInt() else 0xFF21B573.toInt()
            ui.round(c, bx, by, bw, 60f, 14f, if (towardActive) (col and 0x00FFFFFF) or 0x55000000 else if (Pal.dark) 0x14FFFFFF else 0x10000000)
            ui.border(c, bx, by, bw, 60f, 14f, if (towardActive) col else Pal.edge, if (towardActive) 2f else 1f)
            ui.txt(c, arrow, bx + bw / 2, by + 30f, 26f, if (towardActive) Color.WHITE else Pal.muted, align = Paint.Align.CENTER, weight = 900)
            ui.txt(c, label, bx + bw / 2, by + 49f, 10f, if (towardActive) Color.WHITE else Pal.muted, align = Paint.Align.CENTER, weight = 800)
            hit(bx, by, bw, 60f) { app.transfer(move = act.second, toSide = act.first); app.redraw() }
        }
        app.fileBusy?.let { msg ->
            val w = minOf(560f, ui.width(msg, 14f, 800) + 40f)
            ui.round(c, 320f - w / 2, H / 2 - 26f, w, 52f, 16f, 0xEE15171C.toInt()); ui.border(c, 320f - w / 2, H / 2 - 26f, w, 52f, 16f, Pal.accent, 2f)
            ui.txt(c, msg, 320f, H / 2 + 5f, 14f, Color.WHITE, align = Paint.Align.CENTER, maxW = w - 30f, weight = 800)
            postInvalidateDelayed(300)
        }
    }

    private fun fileIcon(f: java.io.File?): String {
        val e = f?.extension?.lowercase() ?: return "all"
        if (e !in setOf("zip", "7z", "rar")) Catalog.systems.firstOrNull { e in it.exts }?.let { return it.id }
        return when (e) { "mp3", "m4a", "ogg", "flac", "wav" -> "music"; "apk" -> "apps"; "png", "jpg", "jpeg", "webp" -> "snes"; "zip", "7z", "rar" -> "all"; else -> "all" }
    }

    private fun appsScreen(c: Canvas) {
        darkBg(c)
        header(c, "Apps", "", 0xFF7B5CFF.toInt(), "apps")
        val na = app.apps.size; val gap = 12f; val cw = minOf(184f, (600f - gap * (na - 1)) / na); val x0 = 320f - (cw * na + gap * (na - 1)) / 2; val y = 120f; val ch = 270f
        app.apps.forEachIndexed { i, id ->
            val (name, sub, col) = appInfo[id]!!
            val on = i == app.ai; val x = x0 + i * (cw + gap)
            val lift = if (on) -6f else 0f
            ui.fill.color = -0x1000000
            ui.fill.shader = android.graphics.LinearGradient(0f, ui.s(y + lift), 0f, ui.s(y + lift + ch), StoreArt.mix(col, 0xFF000000.toInt(), if (on) 0.25f else 0.55f), StoreArt.mix(col, 0xFF000000.toInt(), if (on) 0.65f else 0.8f), android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(ui.rect(x, y + lift, cw, ch), ui.s(22f), ui.s(22f), ui.fill); ui.fill.shader = null
            if (on) glowBorder(c, x, y + lift, cw, ch, 22f, 3f)
            PixelIcons.sized(id, ui.s(if (on) 96f else 80f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(x + cw / 2) - bm.width / 2f, ui.s(y + lift + 96f) - bm.height / 2f, logoPaint) }
            ui.txt(c, name, x + cw / 2, y + lift + 190f, 20f, Color.WHITE, align = Paint.Align.CENTER, weight = 900)
            ui.wrapDown(c, sub, x + 14f, y + lift + 214f, 11f, 0xCCFFFFFF.toInt(), cw - 28f, 15f, 600, 3)
            if (id == "music" && ZallMusic.active) ui.txt(c, if (ZallMusic.isPlaying) "♫ tocando" else "❚❚ pausado", x + cw / 2, y + lift + 30f, 11f, Color.WHITE, align = Paint.Align.CENTER, weight = 800)
            hit(x, y, cw, ch) { app.tapApp(i) }
        }
    }

    private fun musicScreen(c: Canvas) {
        darkBg(c)
        val ts = ZallMusic.tracks
        tabBar(c, app.musicTabs, listOf("music", "lib", "chat"), listOf(ts?.size?.toString() ?: "", ZallMusic.playlists().size.takeIf { it > 0 }?.toString() ?: "", ""), app.musicTab) { app.pickMusicTab(it) }
        if (ts.isNullOrEmpty()) {
            val msg = if (ts == null || ZallMusic.scanning) "Procurando suas músicas…" else "Nenhuma música encontrada.\nCopie seus MP3 para a pasta Music (ou ZallOS/Music) do cartão."
            msg.split("\n").forEachIndexed { i, l -> ui.txt(c, l, 320f, 230f + i * 24f, if (i == 0) 16f else 12f, soft, align = Paint.Align.CENTER, maxW = 580f, weight = 700) }
            if (ZallMusic.scanning) postInvalidateDelayed(400)
            return
        }
        var y0 = 96f
        app.musicOpen?.let { o ->   // dentro de uma playlist ou artista
            ui.txt(c, "‹  " + o, 24f, y0 + 16f, 14f, 0xFFFF8CC0.toInt(), maxW = 500f, weight = 900)
            hit(16f, y0, 300f, 24f) { app.back(); app.redraw() }
            y0 += 28f
        }
        val list = app.musicRows()
        if (list.isEmpty()) { ui.txt(c, if (app.musicTab == 1) "Playlist vazia · na aba Todas, X adiciona músicas" else "Nada aqui", 320f, 260f, 13f, soft, align = Paint.Align.CENTER, weight = 700); return }
        val rowH = 42f; val vis = ((420f - y0) / (rowH + 4f)).toInt()
        val first = (app.mui - vis / 2).coerceIn(0, maxOf(0, list.size - vis))
        for (i in first until minOf(list.size, first + vis)) {
            val r = list[i]; val y = y0 + (i - first) * (rowH + 4f); val on = i == app.mui; val now = r.kind == "track" && r.track == ZallMusic.cur
            ui.round(c, 16f, y, 608f, rowH, 12f, if (on) 0x33FFFFFF else glass)
            if (on) glowBorder(c, 16f, y, 608f, rowH, 12f, 2.5f)
            val ic = when (r.kind) { "new" -> "apps"; "pl" -> "lib"; "artist" -> "chat"; else -> "music" }
            val cov = if (r.kind == "track") ts.getOrNull(r.track)?.let { ZallMusic.cover(it.path) { post { invalidate() } } } else null
            if (cov != null) ui.bitmap(c, cov, 22f, y + 5f, 32f, 32f, 7f)
            else { ui.round(c, 22f, y + 5f, 32f, 32f, 7f, if (r.kind == "new") 0x3321B573 else 0x33FF5C9E); PixelIcons.sized(ic, ui.s(24f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(38f) - bm.width / 2f, ui.s(y + 21f) - bm.height / 2f, logoPaint) } }
            ui.txt(c, (if (r.kind == "new") "+ " else "") + r.title, 66f, y + 19f, 14f, if (now) 0xFFFF8CC0.toInt() else Pal.text, maxW = 450f, weight = 800)
            ui.txt(c, r.sub, 66f, y + 35f, 11f, soft, maxW = 450f, weight = 600)
            val right = when { now -> if (ZallMusic.isPlaying) "♫" else "❚❚"; r.kind == "track" -> ZallMusic.time(ts.getOrNull(r.track)?.dur ?: 0L); r.kind == "new" -> ""; else -> "›" }
            ui.txt(c, right, 610f, y + 27f, 12f, if (now) 0xFFFF8CC0.toInt() else soft, align = Paint.Align.RIGHT, weight = 800)
            hit(16f, y, 608f, rowH) { app.tapTrack(i) }
        }
    }

    private fun chatScreen(c: Canvas) {
        darkBg(c)
        tabBar(c, Chat.rooms.map { it.name }, Chat.rooms.map { null }, Chat.rooms.indices.map { i -> Chat.list(i)?.size?.takeIf { it > 0 }?.toString() ?: "" }, app.chatRoom) { app.pickChatRoom(it) }
        val list = Chat.list(app.chatRoom)
        if (list.isNullOrEmpty()) {
            val msg = when { Chat.loading || list == null && Chat.error == null -> "Entrando na sala…"; Chat.error != null -> Chat.error!!; else -> "Ninguém falou nas últimas 12 horas. Aperte A e diga oi!" }
            ui.txt(c, msg, 320f, 240f, 14f, soft, align = Paint.Align.CENTER, maxW = 580f, weight = 700)
            hit(16f, 96f, 608f, 300f) { app.chatWrite() }
            return
        }
        // de baixo para cima: a mais nova embaixo; ↑ rola para as antigas
        var y = 410f
        val end = list.size - app.chatOff
        var i = end - 1
        while (i >= 0 && y > 100f) {
            val m = list[i]
            val maxW = 470f
            val lines = wrapLines(m.text, 13f, maxW - 24f).take(6)
            val h = 30f + lines.size * 17f
            val w = maxOf(ui.width(m.nick, 11f, 900) + 70f, lines.maxOf { ui.width(it, 13f, 600) } + 24f).coerceAtMost(maxW)
            y -= h
            if (y < 96f) break
            val x = if (m.mine) 624f - w else 16f
            ui.round(c, x, y, w, h - 6f, 14f, if (m.mine) 0x5521B573 else glass)
            ui.txt(c, m.nick, x + 12f, y + 17f, 11f, if (m.mine) 0xFF7FE0A8.toInt() else 0xFFFFC93C.toInt(), weight = 900)
            ui.txt(c, Trophies.agoMs(m.time), x + w - 12f, y + 17f, 10f, soft, align = Paint.Align.RIGHT, weight = 600)
            lines.forEachIndexed { k, l -> ui.txt(c, l, x + 12f, y + 34f + k * 17f, 13f, Pal.text, weight = 600) }
            i--
        }
        hit(16f, 96f, 608f, 320f) { app.chatWrite() }
    }

    private fun wrapLines(s: String, size: Float, maxW: Float): List<String> {
        val out = ArrayList<String>(); var cur = ""
        for (w in s.split(' ')) {
            val t = if (cur.isEmpty()) w else "$cur $w"
            if (ui.width(t, size, 600) <= maxW || cur.isEmpty()) cur = t else { out += cur; cur = w }
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    /** Conquistas: as últimas que você ganhou, o progresso por jogo e a biblioteca do RetroAchievements */
    private fun trophy(c: Canvas) {
        darkBg(c)
        tabBar(c, app.trophyTabs, listOf("rec", "lib", "all"), listOf(Trophies.recent?.size?.toString() ?: "", Trophies.games?.size?.toString() ?: "", ""), app.trophyTab) { app.pickTrophyTab(it) }
        Cheevos.onUpdate = { app.act.runOnUiThread { app.redraw() } }
        val redraw = { post { invalidate() }; Unit }
        if (app.trophyTab == 2) {
            val cw = 440f; val cx = 320f - cw / 2; val cy = 130f
            ui.round(c, cx, cy, cw, 220f, 24f, glass); glowBorder(c, cx, cy, cw, 220f, 24f, 2f)
            symbol("lib", ui.s(72f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(320f) - bm.width / 2f, ui.s(cy + 64f) - bm.height / 2f, logoPaint) }
            ui.txt(c, "Biblioteca do RetroAchievements", 320f, cy + 134f, 20f, Pal.text, align = Paint.Align.CENTER, weight = 900)
            ui.txt(c, "Todos os jogos com conquistas · quais você tem · versões e traduções PT-BR", 320f, cy + 158f, 11f, soft, align = Paint.Align.CENTER, maxW = cw - 30f, weight = 600)
            val bw = 190f; ui.round(c, 320f - bw / 2, cy + 176f, bw, 30f, 15f, teal)
            ui.txt(c, "A  Abrir a biblioteca", 320f, cy + 196f, 13f, 0xFF101216.toInt(), align = Paint.Align.CENTER, weight = 900)
            hit(cx, cy, cw, 220f) { app.openLibrary(free = false); app.redraw() }
            return
        }
        val list0 = if (app.trophyTab == 0) Trophies.recent else Trophies.games
        if (list0.isNullOrEmpty()) {
            val msg = when { !Cheevos.connected(app.store) -> "Conecte o RetroAchievements em Opções › Conta"; Trophies.loading -> "Buscando suas conquistas…"
                Trophies.error != null -> Trophies.error!!; else -> if (app.trophyTab == 0) "Nenhuma conquista ganha no último ano" else "Nenhum jogo com progresso ainda" }
            ui.txt(c, msg, 320f, 240f, 14f, soft, align = Paint.Align.CENTER, maxW = 580f, weight = 700)
            if (Trophies.loading) postInvalidateDelayed(300)
            return
        }
        if (app.trophyTab == 0) {
            val rec = Trophies.recent!!
            val rowH = 54f; val y0 = 96f; val vis = 6
            val first = (app.ti - 2).coerceIn(0, maxOf(0, rec.size - vis))
            for (i in first until minOf(rec.size, first + vis)) {
                val r = rec[i]; val y = y0 + (i - first) * (rowH + 4f); val on = i == app.ti
                ui.round(c, 16f, y, 608f, rowH, 14f, if (on) 0x33FFFFFF else glass)
                if (on) glowBorder(c, 16f, y, 608f, rowH, 14f, 2.5f)
                val b = Cheevos.badge(r.badge, true)
                if (b != null) ui.bitmap(c, b, 24f, y + 6f, 42f, 42f, 8f) else ui.round(c, 24f, y + 6f, 42f, 42f, 8f, 0x22FFFFFF)
                ui.txt(c, r.title, 78f, y + 24f, 14f, Pal.text, maxW = 400f, weight = 800)
                ui.txt(c, r.game + " · " + r.console, 78f, y + 42f, 11f, soft, maxW = 400f, weight = 600)
                val pts = "+${r.points}"
                val pw = ui.width(pts, 12f, 900) + 18f
                ui.round(c, 610f - pw, y + 10f, pw, 22f, 11f, if (r.hardcore) 0xFFE5A50A.toInt() else Pal.accent)
                ui.txt(c, pts, 610f - pw / 2, y + 25f, 12f, 0xFF101216.toInt(), align = Paint.Align.CENTER, weight = 900)
                ui.txt(c, Trophies.ago(r.date), 610f, y + 46f, 10f, soft, align = Paint.Align.RIGHT, weight = 600)
                hit(16f, y, 608f, rowH) { app.tapTrophy(i) }
            }
        } else {
            val gs = Trophies.games!!
            val gx = 30f; val gy = 104f; val cols = 5; val gap = 14f; val cs = 102f
            val row = app.ti / cols; val firstRow = maxOf(0, row - 1)
            c.save(); c.clipRect(0f, ui.s(gy - 8f), width.toFloat(), ui.s(H - 46f))
            for (i in gs.indices) {
                val r = i / cols; if (r < firstRow || r > firstRow + 2) continue
                val x = gx + (i % cols) * (cs + gap); val y = gy + (r - firstRow) * (cs + gap); val g = gs[i]; val on = i == app.ti
                val ic = Trophies.icon(g.icon)?.let { Art.remote(it, 128, redraw) }
                if (ic != null) ui.bitmap(c, ic, x, y, cs, cs, 12f) else { ui.round(c, x, y, cs, cs, 12f, 0xFF2A2638.toInt()); ui.wrapUp(c, g.title, x + 8f, y + cs - 30f, 11f, Pal.text, cs - 16f, 13f, 800, 3) }
                // faixa de progresso embaixo
                val done = g.got >= g.total
                ui.round(c, x, y + cs - 22f, cs, 22f, 0f, 0xB0000000.toInt())
                ui.round(c, x + 6f, y + cs - 8f, cs - 12f, 3f, 1.5f, 0x44FFFFFF)
                ui.round(c, x + 6f, y + cs - 8f, (cs - 12f) * g.got / g.total, 3f, 1.5f, if (done) 0xFFE5A50A.toInt() else Pal.accent)
                ui.txt(c, "${g.got}/${g.total}", x + 6f, y + cs - 11f, 10f, Color.WHITE, weight = 800)
                if (done) ui.txt(c, "★", x + cs - 8f, y + cs - 11f, 11f, 0xFFE5A50A.toInt(), align = Paint.Align.RIGHT, weight = 900)
                if (!on) dim(c, android.graphics.RectF(x, y, x + cs, y + cs), 0x40) else glowBorder(c, x - 4f, y - 4f, cs + 8f, cs + 8f, 15f)
                hit(x, maxOf(y, gy - 8f), cs, cs) { app.tapTrophy(i) }
            }
            c.restore()
        }
        ui.txt(c, "${app.ti + 1} / ${list0.size}", 618f, 92f, 11f, soft, align = Paint.Align.RIGHT, weight = 800)
    }

    private var storeRow = 0f
    /** Loja: abas (2 Telas · 1 Tela · Homebrew) em chips, filtros e uma grade de capas quadradas */
    private fun store(c: Canvas) {
        darkBg(c)
        if (app.storeInfo) { app.storeItem()?.let { storeInfo(c, it); return } }
        val tabs = Ports.Tab.values()
        tabBar(c, tabs.map { it.label }, tabs.map { it.icon }, tabs.map { t -> when (t) { Ports.Tab.HOMEBREW -> Ports.hbTotal(0)?.toString() ?: ""; else -> Ports.list(t).size.toString() } },
            app.storeTab.ordinal) { app.pickStoreTab(tabs[it]) }

        // ---- filtros ----
        val fs = Ports.filters(app.storeTab)
        val fy = 94f
        // filtros que não cabem: a fileira anda para o filtro escolhido ficar à vista
        val ws = fs.map { ui.width(it, 12f, 700) + 24f }
        val selEnd = 16f + ws.take(app.storeFilter + 1).sum() + 6f * app.storeFilter
        var fx = 16f - maxOf(0f, selEnd - 560f)
        if (fs.size > 1) fs.forEachIndexed { i, f ->
            val w = ws[i]
            if (fx < 8f) { fx += w + 6f; return@forEachIndexed }
            if (fx + w > 624f) return@forEachIndexed
            val on = i == app.storeFilter
            ui.round(c, fx, fy, w, 28f, 14f, if (on) Pal.accent else glass); if (!on) ui.border(c, fx, fy, w, 28f, 14f, glassHi, 1f)
            ui.txt(c, f, fx + 12f, fy + 19f, 12f, if (on) 0xFF101216.toInt() else Pal.text, weight = 700)
            hit(fx, fy, w, 28f) { app.pickStoreFilter(i) }
            fx += w + 6f
        } else ui.txt(c, when (app.storeTab) { Ports.Tab.DUAL -> "Jogos que usam as duas telas do RG DS"; else -> "" }, 20f, fy + 19f, 12f, soft, weight = 700)

        // ---- grade de capas ----
        val items = app.storeItems()
        val gx = 30f; val gy = 136f; val cols = 5; val gap = 14f; val cs = 102f
        if (items.isEmpty()) {
            val msg = when { app.storeTab != Ports.Tab.HOMEBREW -> "Nada aqui"; Ports.hbError != null -> Ports.hbError!!; !app.act.online() -> "Sem internet: conecte o Wi-Fi para ver os homebrews"; else -> "Carregando homebrews do Homebrew Hub…" }
            ui.txt(c, msg, 320f, 260f, 14f, soft, align = Paint.Align.CENTER, maxW = 560f, weight = 700)
            if (Ports.hbBusy()) postInvalidateDelayed(300)
            return
        }
        val row = app.pi / cols
        val target = maxOf(0, row - 1).toFloat()
        storeRow += (target - storeRow) * 0.35f; if (kotlin.math.abs(target - storeRow) > 0.01f) postInvalidateOnAnimation() else storeRow = target
        c.save(); c.clipRect(0f, ui.s(gy - 8f), width.toFloat(), ui.s(H - 46f))
        val r0 = maxOf(0, storeRow.toInt() - 1); val r1 = storeRow.toInt() + 3
        for (i in items.indices) {
            val r = i / cols; if (r < r0 || r > r1) continue
            val x = gx + (i % cols) * (cs + gap); val y = gy + (r - storeRow) * (cs + gap)
            val it = items[i]; val on = i == app.pi
            val pop = if (on) 1f + 0.05f * kotlin.math.sin(((System.currentTimeMillis() - storeSelAt) / 240f).coerceIn(0f, 1f) * Math.PI.toFloat()) else 1f
            val w = cs * pop; val ox = x - (w - cs) / 2; val oy = y - (w - cs) / 2
            StoreArt.art(ui, c, it, ox, oy, w, w, 12f, { post { invalidate() } }, name = it.shots.isEmpty())
            if (!on) dim(c, android.graphics.RectF(ox, oy, ox + w, oy + w), 0x40)
            // selos: baixado, PT-BR, precisa do jogo
            if (Ports.installed(context, it)) { ui.round(c, ox + w - 26f, oy + 6f, 20f, 20f, 10f, 0xFF21B573.toInt()); ui.txt(c, "✓", ox + w - 16f, oy + 21f, 12f, Color.WHITE, align = Paint.Align.CENTER, weight = 900) }
            var bx = ox + 6f
            if (it.pt) { ui.round(c, bx, oy + 6f, 26f, 16f, 8f, 0xE6129B4A.toInt()); ui.txt(c, "PT", bx + 13f, oy + 18f, 9f, Color.WHITE, align = Paint.Align.CENTER, weight = 900); bx += 30f }
            if (!it.free && Ports.filesFor(it.id) != null) { ui.round(c, bx, oy + 6f, 30f, 16f, 8f, 0xE621B573.toInt()); ui.txt(c, "✓ " + (if (it.needs?.startsWith("A ROM") == true) "ROM" else "PC"), bx + 15f, oy + 18f, 8f, Color.WHITE, align = Paint.Align.CENTER, weight = 900) }
            else if (!it.free) { val isRom = it.needs?.startsWith("A ROM") == true; ui.round(c, bx, oy + 6f, if (isRom) 32f else 26f, 16f, 8f, if (isRom) 0xE6F28C1E.toInt() else 0xE6E0559E.toInt()); ui.txt(c, if (isRom) "ROM" else "PC", bx + (if (isRom) 16f else 13f), oy + 18f, 9f, Color.WHITE, align = Paint.Align.CENTER, weight = 900) }
            if (on) glowBorder(c, ox - 4f, oy - 4f, w + 8f, w + 8f, 15f)
            hit(ox, maxOf(oy, gy - 8f), w, w) { app.tapPort(i) }
        }
        c.restore()
        if (app.pi != storeSelGi) { storeSelGi = app.pi; storeSelAt = System.currentTimeMillis(); postInvalidateOnAnimation() }
        // posição
        val more = if (app.storeTab == Ports.Tab.HOMEBREW) Ports.hbTotal(app.storeFilter) ?: items.size else items.size
        ui.txt(c, "${app.pi + 1} / $more", 618f, 116f, 11f, soft, align = Paint.Align.RIGHT, weight = 800)
        if (Ports.hbBusy()) postInvalidateDelayed(300)
    }
    private var storeSelGi = -1; private var storeSelAt = 0L

    /** detalhes de um jogo Android: capa, ficha técnica, compatibilidade com o RG DS, origem e licença */
    private fun storeInfo(c: Canvas, it: Ports.Item) {
        val d = it.droid ?: return
        val redraw = { post { invalidate() }; Unit }
        val inst = Ports.installed(context, it)
        // cabeçalho: capa, nome, autor e selos
        StoreArt.art(ui, c, it, 16f, 44f, 112f, 63f, 10f, redraw, name = false, shotIndex = 0)
        ui.txt(c, it.name, 140f, 60f, 18f, Pal.text, maxW = 440f, weight = 900)
        ui.txt(c, "por " + it.by, 140f, 76f, 11f, soft, maxW = 440f, weight = 600)
        var cx = 140f
        fun chip(t: String, col: Int, fg: Int = Color.WHITE) { val w = ui.width(t, 10f, 800) + 16f; if (cx + w > 624f) return
            ui.round(c, cx, 84f, w, 20f, 10f, col); ui.txt(c, t, cx + w / 2, 98f, 10f, fg, align = Paint.Align.CENTER, weight = 800); cx += w + 6f }
        val (st, stc) = when (d.rgds) { "ok" -> "✓ Testado no RG DS" to 0xFF21B573.toInt(); "parcial" -> "Funciona com ressalvas" to 0xFFF28C1E.toInt()
            "nao" -> "Não funciona no RG DS" to 0xFFE0464E.toInt(); else -> "Ainda não testado no RG DS" to 0xFF6B7280.toInt() }
        chip(st, stc)
        if (it.pt) chip("PT-BR", 0xFF129B4A.toInt())
        if (inst) chip("Instalado", Pal.accent, 0xFF101216.toInt())
        // descrição (↑↓ rola)
        ui.round(c, 16f, 114f, 608f, 104f, 12f, glass); ui.border(c, 16f, 114f, 608f, 104f, 12f, glassHi, 1f)
        c.save(); c.clipRect(0f, ui.s(118f), width.toFloat(), ui.s(214f))
        val y0 = 134f - app.descScroll * 16f
        val n = ui.wrapDown(c, it.desc, 30f, y0, 12f, Pal.text, 580f, 16f, 600, 30)
        if (d.note.isNotEmpty()) ui.wrapDown(c, d.note, 30f, y0 + n * 16f + 8f, 11f, soft, 580f, 15f, 600, 30)
        c.restore()
        // ficha técnica em duas colunas
        val pk = Ports.pack(it)
        val mb = pk?.size?.takeIf { s -> s > 0 }?.let { s -> String.format(java.util.Locale.US, "%.1f MB", s / 1e6) }
        val rows = listOf(
            "Versão" to (pk?.version ?: "consultando…") + (if (d.tested.isNotEmpty()) " (testada: ${d.tested})" else ""),
            "Tamanho" to (mb ?: if (pk == null) "consultando…" else "—"),
            "Android" to (if (d.minAndroid.isNotEmpty()) d.minAndroid + " ou mais novo" else "—"),
            "Idiomas" to d.langs.joinToString(", "),
            "Controles" to d.controls,
            "Gênero" to it.genre,
            "Origem" to d.origin + " · " + d.page.removePrefix("https://"),
            "Licença" to it.license + " · código: " + d.source.removePrefix("https://"))
        var ry = 238f
        for ((k, v) in rows) {
            ui.txt(c, k, 20f, ry, 11f, soft, weight = 800)
            ui.txt(c, v, 110f, ry, 11f, Pal.text, maxW = 510f, weight = 600)
            ry += 19f
        }
        app.installing?.let { msg -> ui.txt(c, msg, 320f, H - 58f, 12f, Pal.accent, align = Paint.Align.CENTER, maxW = 600f, weight = 800) }
        if (pk == null) postInvalidateDelayed(500)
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
        // grade de quadrados; a escolhida com contorno animado
        val cols = app.mediaCols; val gap = 12f; val top = if (app.found != null) 104f else 90f
        val cw = (608f - gap * (cols - 1)) / cols; val chh = if (app.mediaTab == 1) cw * 0.62f else cw
        val H = height / ui.u
        val visRows = maxOf(1, ((H - 40f - top + gap) / (chh + gap)).toInt())
        val selRow = app.mi / cols
        val firstRow = (selRow - visRows + 1).coerceAtLeast(0).coerceAtMost(maxOf(0, selRow))
        app.mi = app.mi.coerceIn(0, list.size - 1)
        list.forEachIndexed { i, m ->
            val r = i / cols - firstRow; if (r < 0 || r >= visRows) return@forEachIndexed
            val x = 16f + (i % cols) * (cw + gap); val y = top + r * (chh + gap)
            ui.round(c, x, y, cw, chh, 12f, glass)
            val b = Art.remote(m.url, (cw * ui.u).toInt()) { app.redraw() }
            if (b != null) ui.bitmap(c, b, x + 4f, y + 4f, cw - 8f, chh - 8f, 9f, cover = app.mediaTab != 2)
            else { val k = ((System.currentTimeMillis() / 300) % 3).toInt(); for (d in 0 until 3) ui.round(c, x + cw / 2 - 14f + d * 11f, y + chh / 2 - 3f, 6f, 6f, 3f, if (d == k) teal else soft); postInvalidateDelayed(300) }
            if (i == app.mi) glowBorder(c, x - 3f, y - 3f, cw + 6f, chh + 6f, 14f, 3f)
            hit(x, y, cw, chh) { app.tapMedia(i) }
        }
        val pages = (list.size + cols - 1) / cols
        if (pages > visRows) ui.txt(c, "${selRow + 1}/$pages", 624f, H - 46f, 11f, soft, align = Paint.Align.RIGHT, weight = 800)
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
