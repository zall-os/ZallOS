package dev.zall.os

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Tela de cima (só mostra): banner do sistema ou capa, logo, tempo jogado e conquistas do jogo. */
class TopView(ctx: Context, private val app: App) : View(ctx) {
    private val ui = Ui()
    private var phase = 0f
    private var lastBg: android.graphics.Bitmap? = null; private var lastBgAt = 0L

    /** toque na tela de cima: os botões do ZallMusic (aleatório, voltar, tocar/pausar, pular, repetir) */
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (app.mode != App.Mode.MUSIC || ui.u <= 0f) return false
        if (e.actionMasked != android.view.MotionEvent.ACTION_UP) return true
        val x = e.x / ui.u; val y = e.y / ui.u; val cx = 320f; val cy = height / ui.u - 138f
        if (kotlin.math.abs(y - cy) > 42f) return true
        when {
            kotlin.math.abs(x - cx) < 38f -> ZallMusic.toggle()
            kotlin.math.abs(x - (cx - 78f)) < 34f -> ZallMusic.prev()
            kotlin.math.abs(x - (cx + 78f)) < 34f -> ZallMusic.next()
            kotlin.math.abs(x - (cx - 156f)) < 34f -> { ZallMusic.shuffle = !ZallMusic.shuffle; app.say(if (ZallMusic.shuffle) "Aleatório ligado" else "Aleatório desligado") }
            kotlin.math.abs(x - (cx + 156f)) < 34f -> { ZallMusic.repeatOne = !ZallMusic.repeatOne; app.say(if (ZallMusic.repeatOne) "Repetir esta música" else "Repetir desligado") }
            else -> return true
        }
        Sfx.play(Sfx.S.OK); app.redraw(); invalidate(); return true
    }

    override fun onDraw(c: Canvas) {
        ui.u = width / 640f
        val now = System.currentTimeMillis()
        // listras pelo relógio (3 px por segundo), não por quadro: outras atualizações da tela não aceleram
        phase = (now % 12_000L) * 36f / 12_000f
        if (app.mode == App.Mode.BOOT) {
            Anim.bootTop(ui, c, width, height, now - app.bootAt)
            // "Bem-vindo, Ana!" embaixo do logo
            if (app.store.profileName.isNotEmpty() && now - app.bootAt > 1100)
                ui.txt(c, app.welcome(), 320f, 440f, 20f, Pal.text, align = android.graphics.Paint.Align.CENTER, weight = 900)
            postInvalidateDelayed(16); return
        }
        if (app.mode == App.Mode.LAUNCH) { app.launching?.let { Anim.cart(ui, c, context, it, width, height, now - app.launchAt) }; postInvalidateDelayed(16); return }
        // com jogo selecionado e arte disponível: fundo com a arte do jogo, sem o quadriculado
        Art.topW = width; Art.topH = height; Art.unit = ui.u
        val inGame = app.mode == App.Mode.LIST || app.mode == App.Mode.MEDIA || app.mode == App.Mode.ACH || app.mode == App.Mode.CFG && app.cfgFrom == App.Mode.LIST
        val fresh = if (inGame) app.game()?.takeIf { it.pkg == null }?.let { Art.backdrop(it, width, height) } else null
        // passando rápido: enquanto o fundo do jogo novo carrega, segura o último (antes piscava o fundo azul entre um e outro)
        val bg = when {
            fresh != null -> fresh.also { lastBg = it; lastBgAt = now }
            inGame && lastBg != null && (app.moving() || now - lastBgAt < 700) -> lastBg
            else -> null
        }
        if (bg != null) {
            c.drawBitmap(bg, 0f, 0f, null)   // já no tamanho exato da tela: pixel por pixel, nítido
            // véu bem leve só para o texto continuar legível (os cartões têm fundo próprio)
            ui.fill.color = if (Pal.dark) 0x401B1F27 else 0x40EEF1F5
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill)
        } else ui.background(c, width, height)
        when (app.mode) {
            App.Mode.SETUP -> setupTop(c)
            App.Mode.PLAY, App.Mode.LAUNCH, App.Mode.BOOT -> {}
            App.Mode.LIST, App.Mode.MEDIA, App.Mode.ACH -> app.game()?.let { if (app.hub() && app.mode == App.Mode.LIST) { if (app.achTopKey == it.key) achTop(c, it) else hubGame(c, it) } else if (app.hub() && app.mode == App.Mode.ACH) achTop(c, it) else game(c, it) } ?: banner(c)
            App.Mode.LIB, App.Mode.LIBGAME -> libTop(c)
            App.Mode.STORE -> storeTop(c)
            App.Mode.TROPHY -> trophyTop(c)
            App.Mode.APPS -> appsTop(c)
            App.Mode.FILES -> filesTop(c)
            App.Mode.MUSIC -> musicTop(c)
            App.Mode.CHAT -> chatTop(c)
            App.Mode.EMUS -> if (Pal.hub) hubBanner(c, App.Tile("opt", "Emuladores", "⚙", 0xFF6B7585.toInt()), "Baixados do GitHub e dos sites oficiais") else bannerOf(c, "Emuladores", "Baixados do GitHub e dos sites oficiais", 0xFF6B7585.toInt(), "opt")
            App.Mode.CFG -> if (app.cfgFrom == App.Mode.LIST) app.game()?.let { game(c, it) } ?: banner(c) else banner(c)
            App.Mode.OPTIONS -> if (Pal.hub) hubBanner(c, App.Tile("opt", "Opções", "⚙", 0xFF6B7585.toInt()), "Conta · Jogos · Emuladores · Visual · Sistema") else bannerOf(c, "Opções", "Conta · Jogos · Emuladores · Visual · Sistema", 0xFF6B7585.toInt(), "opt")
            App.Mode.HOME -> banner(c)
        }
        // listras do banner andam devagar (bem leve: 1 quadro a cada 80 ms só na tela inicial)
        if (app.mode == App.Mode.HOME || app.mode == App.Mode.SETUP || app.mode == App.Mode.CFG) postInvalidateDelayed(if (app.moving()) 500 else 100)
    }

    /** configuração inicial no visual do ZallOS: grade apagada, título, ícone flutuando, pílula de vidro e o progresso */
    private val previews = HashMap<String, android.graphics.Bitmap?>()
    private fun preview(name: String) = previews.getOrPut(name) { runCatching { context.assets.open("preview/$name.jpg").use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull() }
    /** prévia do Hub desenhada na hora (só com os ícones do ZallOS, sem capas de jogos de terceiros) */
    private fun hubMock(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val k = w / 640f
        ui.round(c, x, y, w, h, 16f, 0xFF16181D.toInt())
        ui.txt(c, "ZallOS", x + 18f * k, y + 30f * k, 22f * k, 0xFFB9A8FF.toInt(), weight = 900)
        // fileira de sistemas
        val chips = listOf("DS", "3DS", "GBA", "SNES", "N64", "PS1")
        ui.round(c, x + 16f * k, y + 64f * k, 608f * k, 48f * k, 24f * k, 0xFF22262E.toInt())
        chips.forEachIndexed { i, t -> val cx = x + (40f + i * 96f) * k
            if (i == 0) ui.round(c, cx - 12f * k, y + 70f * k, 80f * k, 36f * k, 18f * k, Pal.accent)
            ui.txt(c, t, cx + 28f * k, y + 95f * k, 15f * k, android.graphics.Color.WHITE, align = android.graphics.Paint.Align.CENTER, weight = 900) }
        ui.txt(c, "Nintendo DS", x + 300f * k, y + 190f * k, 34f * k, android.graphics.Color.WHITE, weight = 900)
        ui.round(c, x + 300f * k, y + 210f * k, 110f * k, 30f * k, 15f * k, 0xFF2F8CFF.toInt())
        ui.txt(c, "12 jogos", x + 355f * k, y + 231f * k, 13f * k, android.graphics.Color.WHITE, align = android.graphics.Paint.Align.CENTER, weight = 900)
        // capas: cartões coloridos com os ícones pixel do ZallOS
        val cards = listOf("nds" to 0xFF5B6BFF.toInt(), "gba" to 0xFF7B5CFF.toInt(), "snes" to 0xFFE0434E.toInt(), "n64" to 0xFF21B573.toInt(), "psx" to 0xFFFFB800.toInt())
        var cx = x + 18f * k
        cards.forEachIndexed { i, (ic, col) ->
            val big = i == 0; val cw = (if (big) 230f else 150f) * k; val ch = (if (big) 200f else 150f) * k
            val cy = y + h - ch - 14f * k
            if (cx + cw > x + w) return@forEachIndexed
            ui.fill.color = -0x1000000
            ui.fill.shader = android.graphics.LinearGradient(ui.s(cx), ui.s(cy), ui.s(cx + cw), ui.s(cy + ch), col, StoreArt.mix(col, 0xFF120F1A.toInt(), 0.6f), android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(ui.rect(cx, cy, cw, ch), ui.s(12f * k), ui.s(12f * k), ui.fill); ui.fill.shader = null
            if (big) ui.border(c, cx, cy, cw, ch, 12f * k, Pal.accent, 3f)
            PixelIcons.sized(ic, ui.s(cw * 0.55f).toInt())?.let { b -> c.drawBitmap(b, ui.s(cx + cw / 2) - b.width / 2f, ui.s(cy + ch / 2) - b.height / 2f, null) }
            cx += cw + 12f * k
        }
    }

    private fun setupTop(c: Canvas) {
        val st = app.stepInfo(); val H = height / ui.u
        val sz = 104f; val gap = 14f
        for (r in -1..4) for (k in -1..6) ui.round(c, 8f + k * (sz + gap) - 40f, 18f + r * (sz + gap), sz, sz, 20f, if (Pal.dark) 0x0FFFFFFF else 0x0A000000)
        ui.txt(c, if (Tr.en) "STEP ${app.step + 1} OF ${app.steps.size}" else "PASSO ${app.step + 1} DE ${app.steps.size}", 320f, 34f, 12f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 900, spacing = 2f)
        ui.txt(c, st.title.uppercase(), 320f, 72f, 30f, Pal.text, maxW = 600f, align = android.graphics.Paint.Align.CENTER, weight = 900)
        val fl = (Math.sin(System.currentTimeMillis() / 600.0) * 5).toFloat()
        if (app.stepKey() == "visual") {
            // foto de verdade do estilo escolhido
            val name = if (app.store.hubCar) "carrossel" else "hub"
            val pw = 360f; val ph = 270f; val px = 320f - pw / 2; val py = 92f
            ui.round(c, px - 6f, py - 6f, pw + 12f, ph + 12f, 22f, Pal.glass); ui.border(c, px - 6f, py - 6f, pw + 12f, ph + 12f, 22f, Pal.accent, 3f)
            if (name == "hub") hubMock(c, px, py, pw, ph)
            else preview(name)?.let { ui.bitmap(c, it, px, py, pw, ph, 16f, cover = true) }
                ?: ui.txt(c, if (app.store.hubCar) "Carrossel" else "Hub", 320f, py + ph / 2, 30f, Pal.text, align = android.graphics.Paint.Align.CENTER, weight = 900)
        } else if (app.stepKey() == "roms") {
            // o que a procura achou
            val x = 70f; val y = 92f; val w = 500f; val h = 270f
            ui.round(c, x, y, w, h, 22f, Pal.glass); ui.border(c, x, y, w, h, 22f, Pal.edge, 1f)
            val f = app.romFound
            when {
                f == null -> { ui.txt(c, "Procurando seus jogos…", 320f, y + h / 2, 18f, Pal.text, align = android.graphics.Paint.Align.CENTER, weight = 900)
                    ui.txt(c, "no aparelho e no cartão SD", 320f, y + h / 2 + 26f, 13f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 700) }
                f.isEmpty() -> { ui.txt(c, "Não achei jogos", 320f, y + 110f, 20f, Pal.text, align = android.graphics.Paint.Align.CENTER, weight = 900)
                    ui.txt(c, "Aperte A em \"Indicar a pasta dos jogos\" e escolha", 320f, y + 142f, 13f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 700)
                    ui.txt(c, "a pasta que tem as pastas dos consoles (nds, gba, psx…).", 320f, y + 162f, 13f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 700) }
                else -> {
                    ui.txt(c, "✓ Achei ${ui.games(f.sumOf { it.second })}", x + 22f, y + 36f, 16f, Pal.accent, weight = 900)
                    f.take(3).forEachIndexed { i, (d, n) ->
                        val ry = y + 58f + i * 62f
                        ui.round(c, x + 16f, ry, w - 32f, 54f, 14f, if (Pal.dark) 0x14FFFFFF else 0x0F000000)
                        PixelIcons.sized("files", ui.s(36f).toInt())?.let { b -> c.drawBitmap(b, ui.s(x + 28f), ui.s(ry + 9f), null) }
                        ui.txt(c, app.pretty(d), x + 76f, ry + 24f, 14f, Pal.text, weight = 900, maxW = w - 110f)
                        ui.txt(c, ui.games(n), x + 76f, ry + 43f, 12f, Pal.muted, weight = 700, maxW = w - 110f)
                    }
                    if (f.size > 3) ui.txt(c, "e mais ${f.size - 3} pastas", 320f, y + h - 14f, 12f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 700)
                }
            }
        } else if (app.stepKey() == "folder") {
            // o que vai ficar na pasta do ZallOS
            val x = 70f; val y = 92f; val w = 500f; val h = 270f
            ui.round(c, x, y, w, h, 22f, Pal.glass); ui.border(c, x, y, w, h, 22f, Pal.edge, 1f)
            ui.txt(c, "ZallOS/  ·  " + Catalog.userDir().absolutePath.let { if (it.startsWith("/storage/emulated/")) "no aparelho" else "no cartão SD" }, x + 22f, y + 36f, 15f, Pal.accent, weight = 900, maxW = w - 44f)
            val rows = listOf(
                Triple("ports", "Roms", "seus jogos, uma pasta por console (nds, gba, snes…)"),
                Triple("dual", "Steam", "arquivos dos seus jogos de PC, uma pasta por jogo"),
                Triple("snes", "Capas", "imagens baixadas, leves (pode apagar: baixa de novo)"))
            rows.forEachIndexed { i, (ic, name, what) ->
                val ry = y + 58f + i * 62f
                ui.round(c, x + 16f, ry, w - 32f, 54f, 14f, if (Pal.dark) 0x14FFFFFF else 0x0F000000)
                PixelIcons.sized(ic, ui.s(36f).toInt())?.let { b -> c.drawBitmap(b, ui.s(x + 28f), ui.s(ry + 9f), null) }
                ui.txt(c, name, x + 76f, ry + 24f, 16f, Pal.text, weight = 900)
                ui.txt(c, what, x + 76f, ry + 43f, 12f, Pal.muted, weight = 700, maxW = w - 110f)
            }
            ui.txt(c, "Nada é apagado. Os saves e jogos que você já tem continuam onde estão.", 320f, y + h - 14f, 12f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 700, maxW = w - 30f)
        } else {
            ui.round(c, 250f, 318f, 140f, 14f, 7f, if (Pal.dark) 0x55000000 else 0x22000000)
            PixelIcons.sized(st.art, ui.s(200f).toInt())?.let { b -> c.drawBitmap(b, ui.s(320f) - b.width / 2f, ui.s(208f + fl) - b.height / 2f, null) }
        }
        val info = st.text
        if (info.isNotEmpty()) {
            val iw = minOf(600f, ui.width(info, 14f, 800) + 36f)
            ui.round(c, 320f - iw / 2, 378f, iw, 36f, 18f, Pal.glass); ui.border(c, 320f - iw / 2, 378f, iw, 36f, 18f, Pal.edge, 1f)
            ui.round(c, 320f - iw / 2 + 12f, 392f, 8f, 8f, 4f, Pal.accent)
            ui.txt(c, info, 320f - iw / 2 + 26f, 401f, 14f, Pal.text, maxW = iw - 34f, weight = 800)
        }
        // progresso: bolinhas, a atual vira uma barrinha na cor de destaque
        val n = app.steps.size; var x = 320f - (n * 14f + 18f) / 2
        for (i in 0 until n) { val w = if (i == app.step) 30f else 10f
            ui.round(c, x, H - 34f, w, 10f, 5f, if (i <= app.step) Pal.accent else Pal.track); x += w + 6f }
        postInvalidateDelayed(50)
    }

    private fun banner(c: Canvas) {
        val t = app.tile() ?: return
        if (Pal.hub) { hubBanner(c, t); return }
        val count = if (t.id == "opt") "" else if (t.id == "lib") "Últimas conquistas · Por jogo · Biblioteca" else if (t.id == "free") "Homebrew com conquistas, de graça dos autores" else ui.games(app.list(t.id).size) +
            (Catalog.sys(t.id)?.let { s -> Launcher.emuFor(app.store, s)?.let { " · ${it.name}" } } ?: "")
        bannerOf(c, t.name, count, t.color, t.id, Catalog.sys(t.id) != null)
        // recentes
        ui.txt(c, "JOGADOS RECENTEMENTE", 22f, 258f, 12f, Pal.muted, weight = 900, spacing = 1.5f)
        app.list("rec").take(3).forEachIndexed { i, g ->
            val x = 22f + i * 204f
            ui.card(c, x, 270f, 192f, 68f, 16f)
            thumb(c, g, x + 10f, 280f, 48f)
            ui.txt(c, g.title, x + 68f, 300f, 13f, Pal.text, maxW = 116f, weight = 700)
            ui.txt(c, Catalog.sys(g.sys)?.short ?: "", x + 68f, 318f, 11f, Pal.muted, weight = 700)
        }
    }

    private fun bannerOf(c: Canvas, title: String, sub: String, color: Int, art: String, custom: Boolean = false) {
        if (Pal.hub) {
            // visual novo: título no alto, o ícone pixelado flutuando no meio e a descrição numa pílula de vidro (cabe até y≈260)
            ui.txt(c, title.uppercase(), 320f, 56f, 28f, Pal.text, maxW = 600f, align = android.graphics.Paint.Align.CENTER, weight = 900)
            val fl = if (app.moving()) 0f else (Math.sin(System.currentTimeMillis() / 600.0) * 4).toFloat()
            ui.round(c, 270f, 210f, 100f, 10f, 5f, if (Pal.dark) 0x55000000 else 0x22000000)
            if (PixelIcons.has(art)) PixelIcons.sized(art, ui.s(144f).toInt())?.let { b -> c.drawBitmap(b, ui.s(320f) - b.width / 2f, ui.s(140f + fl) - b.height / 2f, null) }
            else Art.system(context, art)?.let { ui.fit(c, it, 250f, 76f + fl, 140f, 130f) }
            if (sub.isNotEmpty()) {
                val iw = minOf(600f, ui.width(sub, 13f, 800) + 36f)
                ui.round(c, 320f - iw / 2, 226f, iw, 32f, 16f, Pal.glass); ui.border(c, 320f - iw / 2, 226f, iw, 32f, 16f, Pal.edge, 1f)
                ui.round(c, 320f - iw / 2 + 12f, 238f, 8f, 8f, 4f, Pal.accent)
                ui.txt(c, sub, 320f - iw / 2 + 26f, 247f, 13f, Pal.text, maxW = iw - 34f, weight = 800)
            }
            postInvalidateDelayed(if (app.moving()) 500 else 50)
            return
        }
        val st = app.store
        ui.round(c, 0f, 0f, 640f, 230f, 0f, color)
        if (!custom || st.sysStripes(art)) ui.stripes(c, 0f, 0f, 640f, 230f, 0f, phase)
        when (if (custom) st.sysArt(art) else "sys") {
            "none" -> {}
            "game" -> app.list("rec").firstOrNull { it.sys == art }?.let { g ->
                Art.media(g, Scraper.Kind.COVER, (170 * ui.u).toInt())?.let { b ->
                    ui.bitmap(c, b, 446f, 30f, 170f, 170f, 20f, cover = true); ui.border(c, 446f, 30f, 170f, 170f, 20f, Pal.ink, 3f) }
            } ?: Art.system(context, art)?.let { ui.fit(c, it, 436f, 36f, 190f, 190f) }
            else -> sysArt(art)?.let { b -> c.drawBitmap(b, ui.s(436f + (190f - b.width / ui.u) / 2), ui.s(36f + (190f - b.height / ui.u) / 2), logoPaint) }
        }
        // igual ao protótipo: título 50 px peso 900 (quebra em 2 linhas), subtítulo 15 px peso 800
        ui.wrapUp(c, title, 26f, 178f, 50f, Color.WHITE, 410f, 47.5f)
        ui.txt(c, sub, 26f, 205f, 15f, 0xEEFFFFFF.toInt(), maxW = 410f)
    }

    /** símbolo do sistema no banner já no tamanho da tela (reduzir a cada quadro custava caro) */
    private val sysArtCache = HashMap<String, android.graphics.Bitmap>()
    private fun sysArt(id: String): android.graphics.Bitmap? {
        val px = ui.s(190f).toInt(); val key = "$id:$px"
        sysArtCache[key]?.let { return it }
        if (PixelIcons.has(id)) return PixelIcons.sized(id, px)
        val b = Art.system(context, id) ?: return null
        val k = minOf(px.toFloat() / b.width, px.toFloat() / b.height)
        return smoothScale(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt())).also { if (sysArtCache.size > 40) sysArtCache.clear(); sysArtCache[key] = it }
    }

    private fun thumb(c: Canvas, g: Game, x: Float, y: Float, size: Float) {
        val b = if (g.pkg != null) Art.appIcon(context, g.pkg) else Art.media(g, Scraper.Kind.COVER, (size * ui.u).toInt().coerceAtLeast(64))
        if (b != null) { if (g.pkg != null) ui.bitmap(c, b, x, y, size, size, size * .12f, cover = true) else ui.boxArt(c, b, x, y, size, size, size * .06f, center = size < 100f) }
        else ui.generatedCover(c, g, Catalog.sys(g.sys)?.color ?: Pal.accent, x, y, size)
    }

    /**
     * Layout do jogo: capa grande à esquerda; ao lado o nome (logo) grande, sistema/emulador e tempos;
     * embaixo, de ponta a ponta até o fim da tela, as conquistas.
     */
    private var logoFit: android.graphics.Bitmap? = null; private var logoSrc: android.graphics.Bitmap? = null
    private val logoPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)

    /** reduz em etapas de no máximo metade (sem serrilhado), até o tamanho final */
    private fun smoothScale(b: android.graphics.Bitmap, w: Int, h: Int): android.graphics.Bitmap {
        var cur = b
        while (cur.width / 2 >= w && cur.height / 2 >= h) cur = android.graphics.Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
        return android.graphics.Bitmap.createScaledBitmap(cur, w, h, true)
    }

    /** Início no visual novo: nome no alto, o ícone grande flutuando no meio e uma pílula com jogos e emulador */
    private fun hubBanner(c: Canvas, t: App.Tile, pill: String? = null) {
        // grade de quadrados apagados ao fundo, como na tela de baixo
        val sz = 104f; val gap = 14f
        for (r in -1..4) for (k in -1..6) {
            val x = 8f + k * (sz + gap) - 40f; val y = 18f + r * (sz + gap)
            ui.round(c, x, y, sz, sz, 20f, if (Pal.dark) 0x0FFFFFFF else 0x0A000000)
        }
        val now = System.currentTimeMillis()
        ui.txt(c, t.name.uppercase(), 320f, 76f, 34f, Pal.text, maxW = 600f, align = android.graphics.Paint.Align.CENTER, weight = 900)
        val fl = if (app.moving()) 0f else (Math.sin(now / 600.0) * 5).toFloat()
        // sombra oval embaixo do ícone
        ui.round(c, 250f, 330f, 140f, 14f, 7f, if (Pal.dark) 0x55000000 else 0x22000000)
        (if (PixelIcons.has(t.id)) PixelIcons.sized(t.id, ui.s(216f).toInt())?.let { b -> c.drawBitmap(b, ui.s(320f) - b.width / 2f, ui.s(225f + fl) - b.height / 2f, null); Unit }
            else Art.system(context, t.id)?.let { ui.fit(c, it, 210f, 120f + fl, 220f, 200f) })
            ?: ui.txt(c, t.short, 320f, 250f + fl, 90f, Pal.text, align = android.graphics.Paint.Align.CENTER)
        val n = app.list(t.id).size
        val info = pill ?: when (t.id) { "opt" -> "Ajustes do ZallOS"; "lib" -> "Últimas conquistas e progresso por jogo"; "store" -> "2 Telas · Ports de PC · Android · Homebrew"
            else -> ui.games(n) + (Catalog.sys(t.id)?.let { s -> Launcher.emuFor(app.store, s)?.let { " · ${it.name}" } } ?: "") }
        val iw = ui.width(info, 14f, 800) + 36f
        ui.round(c, 320f - iw / 2, 376f, iw, 36f, 18f, Pal.glass); ui.border(c, 320f - iw / 2, 376f, iw, 36f, 18f, Pal.edge, 1f)
        ui.round(c, 320f - iw / 2 + 12f, 390f, 8f, 8f, 4f, Pal.accent)
        ui.txt(c, info, 320f - iw / 2 + 26f, 399f, 14f, Pal.text, weight = 800)
        postInvalidateDelayed(if (app.moving()) 500 else 50)
    }

    /** Hub, tela de cima: arte do jogo, quadro lateral com as conquistas, logo, resumo e os botões (favorito, ajustes, jogar) */
    private fun hubGame(c: Canvas, g: Game) {
        app.wantBackground(g)
        val H = height / ui.u
        // véu: mais forte na esquerda (atrás do quadro) e embaixo (atrás do texto)
        ui.fill.color = -0x1000000; ui.fill.shader = android.graphics.LinearGradient(0f, 0f, ui.s(640f), 0f, Pal.veil, Pal.veil and 0x00FFFFFF or (0x40 shl 24), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill)
        ui.fill.color = -0x1000000; ui.fill.shader = android.graphics.LinearGradient(0f, ui.s(250f), 0f, ui.s(H), Pal.veil and 0x00FFFFFF, Pal.veil, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, ui.s(250f), width.toFloat(), height.toFloat(), ui.fill); ui.fill.shader = null
        app.tile()?.let { t -> val l = app.list(t.id)
            for (n in listOf(app.gi + 1, app.gi - 1)) l.getOrNull(n)?.takeIf { it.pkg == null }?.let { Art.backdrop(it, width, height); Art.media(it, Scraper.Kind.LOGO, 720) } }
        val glass = Pal.glass; val edge = Pal.edge
        val s = Catalog.sys(g.sys)

        // ---- logo grande, quase a tela toda ----
        val logo = if (g.pkg == null) Art.media(g, Scraper.Kind.LOGO, 900)?.takeIf { it.width >= 240 || it.height >= 120 } else null
        val boxX = 30f; val boxW = 580f; val boxH = 330f; val cxL = 320f
        // leve movimento: a logo flutua devagar e "respira" um pouquinho
        val tNow = System.currentTimeMillis() / 1000.0
        val boxY = 20f + if (app.moving()) 0f else (Math.sin(tNow * 1.6) * 5).toFloat()
        val breathe = 1f
        if (logo != null) {
            val k = minOf(ui.s(boxW) / logo.width, ui.s(boxH) / logo.height)
            val tw = maxOf(1, (logo.width * k).toInt()); val th = maxOf(1, (logo.height * k).toInt())
            val lx = ui.s(cxL) - tw / 2f; val ly = ui.s(boxY) + (ui.s(boxH) - th) / 2
            c.save(); c.scale(breathe, breathe, ui.s(cxL), ui.s(boxY + boxH / 2))
            val f = Art.fitted(logo, tw, th)
            if (f != null) c.drawBitmap(f, lx, ly, logoPaint) else c.drawBitmap(logo, null, android.graphics.RectF(lx, ly, lx + tw, ly + th), logoPaint)
            c.restore()
        } else {
            // sem logo: a imagem do app/sistema grande, flutuando junto com o nome (mesmo movimento da logo)
            val img = if (g.pkg != null) Art.appIcon(context, g.pkg) else null
            val pix = if (img == null && PixelIcons.has(g.sys)) PixelIcons.sized(g.sys, ui.s(120f).toInt()) else null
            if (img != null) ui.bitmap(c, img, cxL - 70f, boxY + 30f, 140f, 140f, 28f)
            else pix?.let { b -> c.drawBitmap(b, ui.s(cxL) - b.width / 2f, ui.s(boxY + 100f) - b.height / 2f, null) }
            val shift = if (img != null || pix != null) 90f else 0f
            var size = if (shift > 0f) 40f else 56f; val w = boxW
            fun lines(sz: Float): List<String> { val out = mutableListOf(""); for (wd in g.title.split(' ')) { val tt = if (out.last().isEmpty()) wd else out.last() + " " + wd
                if (ui.width(tt, sz, 900) <= w || out.last().isEmpty()) out[out.lastIndex] = tt else out += wd }; return out }
            while (size > 24f && (lines(size).size > 3 || lines(size).any { ui.width(it, size, 900) > w })) size -= 2f
            val ls = lines(size).take(3)
            var y = boxY + boxH / 2 - ls.size * size * 1.08f / 2 + size * .82f + shift
            for (l in ls) { ui.txt(c, l, cxL, y, size, Pal.text, maxW = w, align = android.graphics.Paint.Align.CENTER, weight = 900); y += size * 1.08f }
        }

        // ---- canto de baixo à esquerda: sistema e conquistas, mínimo ----
        minimalCheevos(c, g, s?.name ?: "Android", 22f, H - 34f, 340f)
        // "X Detalhes" no mesmo estilo do "Y Favoritar", acima das conquistas
        if (g.pkg == null && Cheevos.supports(g) && Cheevos.connected(app.store)) {
            val ry = H - 18f - 54f - 20f
            keyRound(c, 33f, ry, "X", 0xFF3B82F6.toInt())
            ui.txt(c, "Detalhes", 50f, ry + 4.5f, 12f, Pal.text, weight = 700)
        }

        // ---- canto de baixo à direita: Favoritar e Ajustes discretos, JOGAR grande ----
        val fav = app.store.isFav(g.key)
        optionB(c, fav)
    }

    /** JOGAR com a cara do ZallOS: losango roxo→rosa com um "play" em pixels, texto ao lado e contorno na cor de destaque que brilha */
    private fun playButton(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val now = System.currentTimeMillis()
        ui.round(c, x, y + 3f, w, h, 18f, 0x40000000)
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.LinearGradient(ui.s(x), 0f, ui.s(x + w), 0f, Pal.playFrom, Pal.playTo, android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(android.graphics.RectF(ui.s(x), ui.s(y), ui.s(x + w), ui.s(y + h)), ui.s(18f), ui.s(18f), ui.fill); ui.fill.shader = null
        // losango branco com o "play" em pixels roxo
        val d = minOf(h - 14f, 52f); val cx = x + 14f + d / 2; val cy = y + h / 2
        c.save(); c.rotate(45f + (Math.sin(now / 800.0) * 4).toFloat(), ui.s(cx), ui.s(cy))
        val hh = d * .36f; ui.fill.color = Color.WHITE
        c.drawRoundRect(android.graphics.RectF(ui.s(cx - hh), ui.s(cy - hh), ui.s(cx + hh), ui.s(cy + hh)), ui.s(hh * .35f), ui.s(hh * .35f), ui.fill)
        c.restore()
        val tri = arrayOf("1000", "1100", "1110", "1111", "1110", "1100", "1000"); val p = d * .075f
        ui.fill.color = Pal.playFrom
        tri.forEachIndexed { yy, row -> row.forEachIndexed { xx, v -> if (v == '1') { val px = cx - 1.6f * p + xx * p; val py = cy - 3.5f * p + yy * p; c.drawRect(ui.s(px), ui.s(py), ui.s(px + p), ui.s(py + p), ui.fill) } } }
        val tx = x + 24f + d
        ui.txt(c, "JOGAR", tx, cy + 3f, 22f, Color.WHITE, weight = 900)
        ui.txt(c, "botão A", tx, cy + 20f, 11f, 0xCCFFFFFF.toInt(), weight = 700)
        postInvalidateDelayed(if (app.moving()) 500 else 40)
    }

    /** conquistas resumidas: troféu, contador, barra e os emblemas que couberem */
    private fun miniAchievements(c: Canvas, g: Game, x: Float, y: Float, w: Float, h: Float) {
        val st = app.store
        val msg = when {
            g.pkg != null -> "Conquistas dentro do próprio jogo."
            !Cheevos.supports(g) -> "Sistema sem conquistas."
            !Cheevos.connected(st) -> "Entre no RetroAchievements em Opções."
            else -> { Cheevos.request(st, g); null }
        }
        val p = Cheevos.cached(g)
        val note = when { msg != null -> msg; !Cheevos.known(g) -> "Buscando conquistas…"; p == null -> "Sem conquistas para esta ROM."; p.list.isEmpty() -> "Este jogo não tem conquistas."; else -> null }
        if (note != null || p == null) { ui.txt(c, "🏆  " + (note ?: ""), x, y + 18f, 12f, Pal.muted, maxW = w, weight = 700); return }
        ui.txt(c, "🏆 ${p.got}/${p.list.size}", x, y + 16f, 15f, Pal.text, weight = 900)
        ui.txt(c, "${p.points}/${p.total} pts", x + w, y + 15f, 11f, Pal.muted, align = android.graphics.Paint.Align.RIGHT, weight = 700)
        ui.round(c, x, y + 24f, w, 6f, 3f, Pal.track)
        if (p.got > 0) ui.round(c, x, y + 24f, w * p.got / p.list.size, 6f, 3f, Pal.accent)
        val bs = 34f; val gap = 6f; val n = ((w + gap) / (bs + gap)).toInt()
        if (h < 70f) return
        val order = p.list.filter { it.earned } + p.list.filter { !it.earned }
        order.take(n).forEachIndexed { i, a ->
            val bx = x + i * (bs + gap); val byy = y + 38f
            val b = Cheevos.badge(a.badge, a.earned)
            if (b != null) ui.bitmap(c, b, bx, byy, bs, bs, 7f) else ui.round(c, bx, byy, bs, bs, 7f, Pal.track)
            if (a.earned) ui.border(c, bx, byy, bs, bs, 7f, Pal.accent, 2f)
        }
    }

    /** detalhe das conquistas na tela de cima: anel grande, números, a última ganha e todos os emblemas */
    private fun achTop(c: Canvas, g: Game) {
        val H = height / ui.u
        ui.background(c, width, height)
        val p = Cheevos.cached(g)
        ui.txt(c, "CONQUISTAS", 24f, 40f, 13f, Pal.accent, weight = 900, spacing = 2f)
        ui.txt(c, g.title, 24f, 68f, 22f, Pal.text, maxW = 590f, weight = 900)
        if (p == null || p.list.isEmpty()) { ui.txt(c, if (p == null && !Cheevos.known(g)) "Buscando conquistas…" else if (p == null) "Jogo não encontrado no RetroAchievements" else "Este jogo não tem conquistas", 320f, 240f, 16f, Pal.muted, align = android.graphics.Paint.Align.CENTER); postInvalidateDelayed(400); return }
        // anel grande
        val pct = p.got.toFloat() / p.list.size
        val rcx = 92f; val rcy = 160f; val rr = 56f
        ui.stroke.shader = null; ui.stroke.color = Pal.track; ui.stroke.strokeWidth = ui.s(10f)
        c.drawCircle(ui.s(rcx), ui.s(rcy), ui.s(rr), ui.stroke)
        if (pct > 0f) { ui.stroke.color = Pal.accent; ui.stroke.strokeCap = android.graphics.Paint.Cap.ROUND
            c.drawArc(android.graphics.RectF(ui.s(rcx - rr), ui.s(rcy - rr), ui.s(rcx + rr), ui.s(rcy + rr)), -90f, 360f * pct, false, ui.stroke)
            ui.stroke.strokeCap = android.graphics.Paint.Cap.BUTT }
        ui.txt(c, "${(pct * 100).toInt()}%", rcx, rcy + 9f, 26f, Pal.text, align = android.graphics.Paint.Align.CENTER, weight = 900)
        // números
        fun stat(x: Float, big: String, small: String) { ui.txt(c, big, x, 150f, 24f, Pal.text, weight = 900); ui.txt(c, small, x, 172f, 11f, Pal.muted, weight = 700) }
        stat(176f, "${p.got}/${p.list.size}", "ganhas")
        stat(296f, "${p.points}", "de ${p.total} pts")
        stat(416f, "${p.list.count { it.earned && it.hardcore }}", "no hardcore")
        // última ganha
        val last = p.list.lastOrNull { it.earned }
        ui.round(c, 176f, 188f, 440f, 46f, 14f, Pal.glass); ui.border(c, 176f, 188f, 440f, 46f, 14f, Pal.edge, 1f)
        if (last != null) {
            Cheevos.badge(last.badge, true)?.let { ui.bitmap(c, it, 184f, 194f, 34f, 34f, 7f) }
            ui.txt(c, last.title, 226f, 208f, 13f, Pal.text, maxW = 380f, weight = 800)
            ui.txt(c, last.desc, 226f, 225f, 10.5f, Pal.muted, maxW = 380f, weight = 600)
        } else ui.txt(c, "Nenhuma ainda — a primeira está te esperando!", 192f, 216f, 12f, Pal.muted, weight = 700)
        // todos os emblemas: ganhos coloridos com contorno, os outros apagados
        val bs = 30f; val gap = 6f; val x0 = 24f; val y0 = 254f
        val cols = ((592f + gap) / (bs + gap)).toInt(); val rows = ((H - 14f - y0 + gap) / (bs + gap)).toInt()
        val order = p.list.filter { it.earned } + p.list.filter { !it.earned }
        order.take(cols * rows).forEachIndexed { i, a ->
            val bx = x0 + (i % cols) * (bs + gap); val by = y0 + (i / cols) * (bs + gap)
            val b = Cheevos.badge(a.badge, a.earned)
            if (b != null) ui.bitmap(c, b, bx, by, bs, bs, 6f) else ui.round(c, bx, by, bs, bs, 6f, Pal.track)
            if (a.earned) ui.border(c, bx, by, bs, bs, 6f, Pal.accent, 1.5f)
        }
        // B volta
        run { val bw = ui.width("Voltar", 11f, 700) + 34f; val bx = 616f - bw
            ui.round(c, bx, 22f, bw, 22f, 11f, Pal.glass); ui.border(c, bx, 22f, bw, 22f, 11f, Pal.edge, 1f)
            ui.round(c, bx + 3f, 25f, 16f, 16f, 8f, 0xFFE5A50A.toInt())
            ui.txt(c, "B", bx + 11f, 37f, 9.5f, Color.WHITE, align = android.graphics.Paint.Align.CENTER, weight = 900)
            ui.txt(c, "Voltar", bx + 24f, 37.5f, 11f, Pal.text, weight = 700) }
        if (order.size > cols * rows) ui.txt(c, "+${order.size - cols * rows}", 616f, H - 18f, 11f, Pal.muted, align = android.graphics.Paint.Align.RIGHT, weight = 800)
        postInvalidateDelayed(500)
    }

    /** opção B: Y Favoritar · START Ajustes pequenos numa linha, e o JOGAR grande embaixo, alinhados à direita */
    private fun optionB(c: Canvas, fav: Boolean) {
        val H = height / ui.u
        val ph = 54f; val py = H - 18f - ph
        // linha discreta acima
        val ry = py - 20f
        val ajW = ui.width("Ajustes", 12f, 700); val stW = ui.width("START", 8.5f, 900) + 14f
        var x = 640f - 18f - ajW
        ui.txt(c, "Ajustes", x, ry + 4.5f, 12f, Pal.text, weight = 700)
        x -= stW + 6f
        ui.round(c, x, ry - 9f, stW, 18f, 9f, 0xFF5A6478.toInt())
        ui.txt(c, "START", x + stW / 2, ry + 3.5f, 8.5f, Color.WHITE, align = android.graphics.Paint.Align.CENTER, weight = 900)
        val fvT = if (fav) "Favorito" else "Favoritar"
        x -= 20f + ui.width(fvT, 12f, 700)
        ui.txt(c, fvT, x, ry + 4.5f, 12f, if (fav) 0xFFFFC93C.toInt() else Pal.text, weight = 700)
        x -= 28f
        keyRound(c, x + 11f, ry, "Y", 0xFF1FA463.toInt())
        // JOGAR com a mesma largura da linha de cima (do Y até o fim de "Ajustes")
        val px = x; val pw = 622f - x
        // JOGAR
        ui.round(c, px, py + 3f, pw, ph, ph / 2, 0x40000000)
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.LinearGradient(ui.s(px), 0f, ui.s(px + pw), 0f, Pal.playFrom, Pal.playTo, android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(android.graphics.RectF(ui.s(px), ui.s(py), ui.s(px + pw), ui.s(py + ph)), ui.s(ph / 2), ui.s(ph / 2), ui.fill); ui.fill.shader = null
        ui.round(c, px + 10f, py + ph / 2 - 15f, 30f, 30f, 15f, Color.WHITE)
        ui.txt(c, "A", px + 25f, py + ph / 2 + 6f, 15f, Pal.playFrom, align = android.graphics.Paint.Align.CENTER, weight = 900)
        ui.txt(c, "JOGAR", px + 52f, py + ph / 2 + 8f, 21f, Color.WHITE, weight = 900)
        val tri = arrayOf("1000", "1100", "1110", "1111", "1110", "1100", "1000"); val p = 3.5f
        ui.fill.color = Color.WHITE
        tri.forEachIndexed { yy, row -> row.forEachIndexed { xx, v -> if (v == '1') { val qx = px + pw - 34f + xx * p; val qy = py + ph / 2 - 12.25f + yy * p; c.drawRect(ui.s(qx), ui.s(qy), ui.s(qx + p), ui.s(qy + p), ui.fill) } } }
        postInvalidateDelayed(if (app.moving()) 500 else 40)
    }

    /** Conquistas na tela de cima: a conquista escolhida em destaque, ou o jogo com todas as conquistas dele */
    private fun glowBg(c: Canvas, col: Int) {
        c.drawColor(0xFF121118.toInt()); ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.RadialGradient(ui.s(160f), ui.s(150f), ui.s(560f), StoreArt.mix(col, 0xFF121118.toInt(), 0.62f), 0xFF121118.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill); ui.fill.shader = null
    }

    /** ZallArquivos em cima: onde você está, espaço livre, o que está copiado e o endereço para o PC */
    private fun filesTop(c: Canvas) {
        val H = height / ui.u
        glowBg(c, 0xFFFFB800.toInt())
        ui.txt(c, "ZALLARQUIVOS", 24f, 36f, 12f, 0xFFFFE08A.toInt(), weight = 900, spacing = 2f)
        for (s in 0..1) {
            val d = app.fdir[s]; val on = s == app.side
            val y = 66f + s * 40f
            ui.txt(c, if (s == 0) "ESQUERDA" else "DIREITA", 24f, y, 10f, if (on) 0xFFFFE08A.toInt() else 0x99FFFFFF.toInt(), weight = 900, spacing = 1.5f)
            ui.txt(c, d?.let { app.pretty(it) } ?: "Início", 24f, y + 20f, 15f, if (on) Color.WHITE else 0xBBFFFFFF.toInt(), maxW = 592f, weight = 900)
        }
        val x = 24f; val y = 150f; val w = 592f; val h = H - y - 20f
        ui.round(c, x, y, w, h, 20f, Pal.glass); ui.border(c, x, y, w, h, 20f, Pal.edge, 1f)
        PixelIcons.sized("web", ui.s(56f).toInt())?.let { b -> c.drawBitmap(b, ui.s(x + 22f), ui.s(y + 22f), null) }
        ui.txt(c, "Acessar pelo PC", x + 96f, y + 46f, 20f, Color.WHITE, weight = 900)
        val u = Files.url()
        if (Files.running && u != null) {
            ui.txt(c, "No navegador do PC (mesmo Wi‑Fi), digite:", x + 96f, y + 70f, 12f, 0xCCFFFFFF.toInt(), weight = 700)
            ui.round(c, x + 22f, y + 96f, w - 44f, 56f, 14f, 0x33000000)
            ui.txt(c, u, x + w / 2, y + 133f, 24f, 0xFFFFE08A.toInt(), align = android.graphics.Paint.Align.CENTER, maxW = w - 60f, weight = 900)
            ui.txt(c, "Arraste os jogos para a página e eles vêm para o console.", x + 22f, y + 182f, 12f, 0xCCFFFFFF.toInt(), maxW = w - 44f, weight = 700)
            ui.txt(c, "O código no fim do endereço é secreto e muda toda vez. Desligue em X quando terminar.", x + 22f, y + 204f, 11f, 0x99FFFFFF.toInt(), maxW = w - 44f, weight = 600)
        } else {
            ui.txt(c, "Aperte X › Acessar pelo PC (Wi‑Fi)", x + 96f, y + 70f, 12f, 0xCCFFFFFF.toInt(), weight = 700)
            ui.txt(c, "Pelo navegador do PC você vê as pastas do console e manda jogos arrastando.", x + 22f, y + 112f, 12f, 0xCCFFFFFF.toInt(), maxW = w - 44f, weight = 700)
            ui.txt(c, "Ou pelo cabo USB: no aviso do Android escolha \"Transferência de arquivos\".", x + 22f, y + 136f, 12f, 0xCCFFFFFF.toInt(), maxW = w - 44f, weight = 700)
        }
        postInvalidateDelayed(500)
    }

    /** Apps: o app escolhido, grande, balançando como o logo dos jogos */
    private fun appsTop(c: Canvas) {
        val W = 640f; val H = height / ui.u
        val id = app.apps.getOrNull(app.ai) ?: return
        val (name, col, lines) = when (id) {
            "web" -> Triple("ZallWeb", 0xFF2F8CFF.toInt(), listOf("Direcional ou analógico move o cursor", "A clica · B volta · L/R página anterior/seguinte", "X digita o endereço · Y recarrega · START início", "Analógico direito ou cursor na borda rola a página"))
            "music" -> Triple("ZallMusic", 0xFFFF5C9E.toInt(), listOf("Toca MP3, M4A, OGG e FLAC do cartão", "Pastas: Music, Download e ZallOS/Music", "Continua tocando no menu e no ZallWeb", "Pausa sozinho quando você abre um jogo"))
            "files" -> Triple("ZallArquivos", 0xFFFFB800.toInt(), listOf("Duas pastas lado a lado: ← → troca de lado", "Setas do meio copiam e movem de um lado pro outro", "Acessar pelo PC: mande jogos pelo Wi‑Fi", "Só as pastas de jogos e arquivos, nada do sistema"))
            else -> Triple("Comunidade", 0xFF21B573.toInt(), listOf("Salas por idioma: Português, English, Español…", "Seu apelido é o nome do seu perfil", "Mensagens públicas, somem em 12 horas", "Seja gentil: todo mundo aqui gosta de jogar"))
        }
        glowBg(c, col)
        ui.txt(c, "APPS DO ZALLOS", 24f, 36f, 12f, StoreArt.mix(col, 0xFFFFFFFF.toInt(), 0.4f), weight = 900, spacing = 2f)
        val bob = if (app.moving()) 0f else (kotlin.math.sin(System.currentTimeMillis() / 1000.0 * 1.6) * 5).toFloat()
        PixelIcons.sized(id, ui.s(168f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(150f) - bm.width / 2f, ui.s(H / 2 + bob) - bm.height / 2f, null) }
        ui.txt(c, name, 290f, 150f, 34f, Color.WHITE, weight = 900)
        lines.forEachIndexed { i, l -> ui.txt(c, "•  $l", 292f, 196f + i * 30f, 13f, 0xFFD9D6E3.toInt(), maxW = W - 316f, weight = 600) }
        postInvalidateDelayed(50)
    }

    /** ZallMusic: tocando agora, com capa, tempo e barra */
    private fun musicTop(c: Canvas) {
        val W = 640f; val H = height / ui.u
        val t = ZallMusic.track ?: ZallMusic.tracks?.getOrNull(app.mui)
        val redraw = { post { invalidate() }; Unit }
        val cov = t?.let { ZallMusic.cover(it.path, redraw) }
        if (cov != null) {
            // fundo: a própria capa, bem escura
            ui.fill.color = -0x1000000; c.drawColor(0xFF121118.toInt())
            val p = android.graphics.Paint().apply { alpha = 70; isFilterBitmap = true }
            c.drawBitmap(cov, null, android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), p)
            c.drawColor(0x99121118.toInt())
        } else glowBg(c, 0xFFFF5C9E.toInt())
        ui.txt(c, if (ZallMusic.active) (if (ZallMusic.isPlaying) "ZALLMUSIC · TOCANDO" else "ZALLMUSIC · PAUSADO") else "ZALLMUSIC", 24f, 36f, 12f, 0xFFFF8CC0.toInt(), weight = 900, spacing = 2f)
        if (t == null) { ui.txt(c, if (ZallMusic.scanning) "Procurando suas músicas…" else "Coloque MP3 na pasta Music do cartão", W / 2, H / 2, 16f, Pal.muted, align = android.graphics.Paint.Align.CENTER); return }
        val playing = ZallMusic.isPlaying
        val bob = if (playing) (kotlin.math.sin(System.currentTimeMillis() / 1000.0 * 2.2) * 4).toFloat() else 0f
        val cs = 176f; val cx = 36f; val cy = 56f + bob
        if (cov != null) ui.bitmap(c, cov, cx, cy, cs, cs, 22f)
        else { ui.round(c, cx, cy, cs, cs, 22f, 0xFF2A2638.toInt()); PixelIcons.sized("music", ui.s(120f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(cx + cs / 2) - bm.width / 2f, ui.s(cy + cs / 2) - bm.height / 2f, null) } }
        val rx = 240f; val rw = W - 24f - rx
        val nl = ui.wrapDown(c, t.title, rx, 96f, 24f, Color.WHITE, rw, 28f, 900, 2)
        var ty = 96f + (nl - 1) * 28f + 30f
        ui.txt(c, t.artist, rx, ty, 15f, 0xFFFF8CC0.toInt(), maxW = rw, weight = 800); ty += 22f
        if (t.album.isNotEmpty()) ui.txt(c, t.album, rx, ty, 12f, Pal.muted, maxW = rw, weight = 600)
        // controles: aleatório · voltar · tocar/pausar · pular · repetir (acima da barra)
        musicControls(c, W / 2, H - 138f, playing)
        // tempo e barra
        if (ZallMusic.active && t == ZallMusic.track) {
            val pos = ZallMusic.pos(); val d = ZallMusic.dur().coerceAtLeast(1)
            val by = H - 92f; val bx = 36f; val bw = W - 72f
            ui.round(c, bx, by, bw, 8f, 4f, 0x33FFFFFF)
            ui.round(c, bx, by, maxOf(8f, bw * pos / d), 8f, 4f, 0xFFFF5C9E.toInt())
            ui.txt(c, ZallMusic.time(pos), bx, by + 28f, 12f, Pal.text, weight = 800)
            ui.txt(c, ZallMusic.time(d), bx + bw, by + 28f, 12f, Pal.muted, align = android.graphics.Paint.Align.RIGHT, weight = 800)
            val st = listOfNotNull(if (ZallMusic.shuffle) "Aleatório" else null, "${ZallMusic.cur + 1} de ${ZallMusic.tracks?.size ?: 0}").joinToString(" · ")
            ui.txt(c, st, W / 2, by + 28f, 12f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 700)
        } else ui.txt(c, "A para tocar", rx, H - 64f, 14f, Pal.muted, weight = 700)
        if (playing) postInvalidateDelayed(250)
    }

    private fun musicControls(c: Canvas, cx: Float, cy: Float, playing: Boolean) {
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val on = 0xFFFF8CC0.toInt(); val off = 0x99FFFFFF.toInt(); val wh = Color.WHITE
        fun path(col: Int, vararg xy: Float) { p.color = col; p.style = android.graphics.Paint.Style.FILL
            val pa = android.graphics.Path(); pa.moveTo(ui.s(xy[0]), ui.s(xy[1])); var i = 2; while (i < xy.size) { pa.lineTo(ui.s(xy[i]), ui.s(xy[i + 1])); i += 2 }; pa.close(); c.drawPath(pa, p) }
        fun bar(col: Int, x: Float, y: Float, w: Float, h: Float) = ui.round(c, x, y, w, h, 1.5f, col)
        // voltar |◀◀
        val px = cx - 78f
        bar(wh, px - 15f, cy - 10f, 3.5f, 20f); path(wh, px - 10f, cy, px + 2f, cy - 10f, px + 2f, cy + 10f); path(wh, px + 2f, cy, px + 14f, cy - 10f, px + 14f, cy + 10f)
        // tocar / pausar (círculo grande)
        ui.round(c, cx - 30f, cy - 30f, 60f, 60f, 30f, on)
        if (playing) { bar(0xFF1A1420.toInt(), cx - 10f, cy - 12f, 7f, 24f); bar(0xFF1A1420.toInt(), cx + 3f, cy - 12f, 7f, 24f) }
        else path(0xFF1A1420.toInt(), cx - 8f, cy - 13f, cx + 14f, cy, cx - 8f, cy + 13f)
        // pular ▶▶|
        val nx = cx + 78f
        path(wh, nx - 14f, cy - 10f, nx - 2f, cy, nx - 14f, cy + 10f); path(wh, nx - 2f, cy - 10f, nx + 10f, cy, nx - 2f, cy + 10f); bar(wh, nx + 11.5f, cy - 10f, 3.5f, 20f)
        // aleatório (setas cruzadas)
        val sx = cx - 156f; val sc = if (ZallMusic.shuffle) on else off
        p.color = sc; p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = ui.s(3f); p.strokeCap = android.graphics.Paint.Cap.ROUND
        c.drawLine(ui.s(sx - 12f), ui.s(cy - 7f), ui.s(sx + 8f), ui.s(cy + 7f), p); c.drawLine(ui.s(sx - 12f), ui.s(cy + 7f), ui.s(sx + 8f), ui.s(cy - 7f), p)
        path(sc, sx + 6f, cy - 12f, sx + 14f, cy - 7f, sx + 6f, cy - 2f); path(sc, sx + 6f, cy + 2f, sx + 14f, cy + 7f, sx + 6f, cy + 12f)
        // repetir (laço)
        val rx = cx + 156f; val rc = if (ZallMusic.repeatOne) on else off
        p.color = rc; p.style = android.graphics.Paint.Style.STROKE
        c.drawRoundRect(android.graphics.RectF(ui.s(rx - 13f), ui.s(cy - 8f), ui.s(rx + 13f), ui.s(cy + 8f)), ui.s(7f), ui.s(7f), p)
        path(rc, rx - 2f, cy - 13f, rx + 6f, cy - 8f, rx - 2f, cy - 3f)
        if (ZallMusic.repeatOne) ui.txt(c, "1", rx, cy + 4f, 10f, rc, align = android.graphics.Paint.Align.CENTER, weight = 900)
        // legenda dos botões
        ui.txt(c, "Y", sx, cy + 30f, 9f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 800)
        ui.txt(c, "←", px, cy + 30f, 9f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 800)
        ui.txt(c, "START", cx, cy + 46f, 9f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 800)
        ui.txt(c, "→", nx, cy + 30f, 9f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 800)
        ui.txt(c, "SELECT", rx, cy + 30f, 9f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 800)
    }

    /** Comunidade: quem está online (com o ícone e o nome do perfil) e a sala, nas cores do tema */
    private fun chatTop(c: Canvas) {
        val W = 640f; val H = height / ui.u
        val acc = Pal.accent
        glowBg(c, acc)
        val room = Chat.rooms[app.chatRoom]
        ui.txt(c, "COMUNIDADE · #" + room.name.lowercase(), 24f, 36f, 12f, StoreArt.mix(acc, Color.WHITE, 0.3f), weight = 900, spacing = 2f)
        val n = Chat.list(app.chatRoom)?.size ?: 0
        ui.txt(c, if (n > 0) "$n mensagens · 12 h" else "sem mensagens hoje", W - 24f, 36f, 11f, Pal.muted, align = android.graphics.Paint.Align.RIGHT, weight = 700)
        // ---- online: a maior parte da tela ----
        val on = Chat.online(app.chatRoom)
        val px0 = 24f; val py0 = 56f; val pw = W - 48f; val ph = H * 0.62f
        ui.round(c, px0, py0, pw, ph, 20f, 0x26000000); ui.border(c, px0, py0, pw, ph, 20f, 0x22FFFFFF, 1f)
        ui.round(c, px0 + 18f, py0 + 18f, 10f, 10f, 5f, 0xFF3FBF6A.toInt())
        ui.txt(c, "ONLINE AGORA — ${on.size}", px0 + 36f, py0 + 28f, 12f, Color.WHITE, weight = 900, spacing = 1.5f)
        val cols = 4; val cw = (pw - 24f) / cols; val ch = 74f
        val bob = (System.currentTimeMillis() / 1000.0 * 1.6)
        on.take(cols * ((ph - 48f) / ch).toInt()).forEachIndexed { i, (nick, ic) ->
            val x = px0 + 12f + (i % cols) * cw; val y = py0 + 44f + (i / cols) * ch
            val me = i == 0
            ui.round(c, x + 4f, y, cw - 8f, ch - 8f, 14f, if (me) (acc and 0xFFFFFF) or 0x40000000 else 0x1FFFFFFF)
            val dy = (kotlin.math.sin(bob + i * 0.7) * 2).toFloat()
            PixelIcons.sized(ic, ui.s(40f).toInt())?.let { bm -> c.drawBitmap(bm, ui.s(x + 30f) - bm.width / 2f, ui.s(y + 33f + dy) - bm.height / 2f, null) }
            ui.round(c, x + 42f, y + 44f, 10f, 10f, 5f, 0xFF3FBF6A.toInt())
            ui.txt(c, nick, x + 58f, y + 30f, 13f, Color.WHITE, maxW = cw - 66f, weight = 900)
            ui.txt(c, if (me) "você" else (Catalog.sys(ic)?.short ?: "online"), x + 58f, y + 47f, 10f, Pal.muted, maxW = cw - 66f, weight = 700)
        }
        if (on.size <= 1) ui.txt(c, "Só você por aqui agora. Chame os amigos!", W / 2, py0 + ph - 18f, 12f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 700)
        // ---- última mensagem e dicas ----
        val last = Chat.list(app.chatRoom)?.lastOrNull()
        val ly = py0 + ph + 14f
        if (last != null) {
            ui.txt(c, last.nick, 28f, ly + 16f, 12f, StoreArt.mix(acc, Color.WHITE, 0.3f), maxW = 160f, weight = 900)
            ui.txt(c, last.text, 28f, ly + 34f, 13f, Pal.text, maxW = W - 56f, weight = 600)
        }
        ui.txt(c, "Seja gentil · não mande dados pessoais · mensagens somem em 12 h", W / 2, H - 14f, 10f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 600)
        postInvalidateDelayed(80)
    }

    private fun trophyTop(c: Canvas) {
        val W = 640f; val H = height / ui.u
        val redraw = { post { invalidate() }; Unit }
        if (app.trophyTab == 2) { bannerOf(c, "Biblioteca", "Todos os jogos com conquistas · versões · traduções PT‑BR", 0xFFF2843A.toInt(), "lib"); return }
        c.drawColor(0xFF121118.toInt())
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.RadialGradient(ui.s(140f), ui.s(140f), ui.s(520f), 0xFF3A2A12.toInt(), 0xFF121118.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill); ui.fill.shader = null
        ui.txt(c, "CONQUISTAS · " + app.trophyTabs[app.trophyTab].uppercase(), 24f, 36f, 12f, 0xFFFFC93C.toInt(), weight = 900, spacing = 2f)
        if (Cheevos.connected(app.store)) {
            val u = app.store.raUser; val uw = ui.width(u, 12f, 800)
            Cheevos.avatar()?.let { ui.bitmap(c, it, W - 24f - uw - 34f, 18f, 26f, 26f, 13f) }
            ui.txt(c, u, W - 24f, 36f, 12f, Pal.text, align = android.graphics.Paint.Align.RIGHT, weight = 800)
        }
        val bob = if (app.moving()) 0f else (kotlin.math.sin(System.currentTimeMillis() / 1000.0 * 1.6) * 4).toFloat()
        if (app.trophyTab == 0) {
            val r = Trophies.recent?.getOrNull(app.ti)
            if (r == null) { ui.txt(c, if (Trophies.loading) "Buscando suas conquistas…" else (Trophies.error ?: "Nenhuma conquista recente"), W / 2, H / 2, 16f, Pal.muted, align = android.graphics.Paint.Align.CENTER, maxW = 560f); return }
            // emblema grande
            val bs = 150f; val bx = 40f; val by = 80f + bob
            ui.round(c, bx - 8f, by - 8f, bs + 16f, bs + 16f, 26f, if (r.hardcore) 0xFFE5A50A.toInt() else Pal.accent)
            val b = Cheevos.badge(r.badge, true)
            if (b != null) ui.bitmap(c, b, bx, by, bs, bs, 20f) else ui.round(c, bx, by, bs, bs, 20f, 0xFF2A2638.toInt())
            val rx = 230f; val rw = W - 24f - rx
            val nl = ui.wrapDown(c, r.title, rx, 98f, 24f, Color.WHITE, rw, 27f, 900, 2)
            var ty = 98f + (nl - 1) * 27f + 30f
            ty += ui.wrapDown(c, r.desc, rx, ty, 13f, 0xFFD9D6E3.toInt(), rw, 18f, 600, 4) * 18f + 10f
            var cx = rx
            for ((t, col) in listOfNotNull("+${r.points} pts" to Pal.accent, if (r.hardcore) "Hardcore" to 0xFFE5A50A.toInt() else null, Trophies.ago(r.date) to 0x33FFFFFF)) {
                val w = ui.width(t, 12f, 800) + 20f
                ui.round(c, cx, ty, w, 26f, 13f, col); ui.txt(c, t, cx + w / 2, ty + 18f, 12f, if (col == 0x33FFFFFF) Pal.text else 0xFF101216.toInt(), align = android.graphics.Paint.Align.CENTER, weight = 800); cx += w + 8f
            }
            // jogo
            val gy = H - 92f
            ui.round(c, 24f, gy, W - 48f, 68f, 16f, 0x1FFFFFFF); ui.border(c, 24f, gy, W - 48f, 68f, 16f, 0x22FFFFFF, 1f)
            Trophies.icon(r.gameIcon)?.let { Art.remote(it, 128, redraw) }?.let { ui.bitmap(c, it, 34f, gy + 8f, 52f, 52f, 10f) }
            ui.txt(c, r.game, 98f, gy + 30f, 16f, Pal.text, maxW = 480f, weight = 900)
            ui.txt(c, r.console, 98f, gy + 50f, 12f, Pal.muted, maxW = 480f, weight = 600)
        } else {
            val gp = Trophies.games?.getOrNull(app.ti) ?: return
            val d = Trophies.detail(app.store, gp.id, redraw)
            val ic = Trophies.icon(gp.icon)?.let { Art.remote(it, 160, redraw) }
            val iy = 62f + bob
            if (ic != null) ui.bitmap(c, ic, 24f, iy, 96f, 96f, 16f) else ui.round(c, 24f, iy, 96f, 96f, 16f, 0xFF2A2638.toInt())
            ui.wrapDown(c, gp.title, 136f, 88f, 22f, Color.WHITE, 330f, 25f, 900, 2)
            ui.txt(c, gp.console, 136f, 148f, 12f, Pal.muted, maxW = 330f, weight = 600)
            // anel de progresso
            val pct = if (gp.total > 0) gp.got.toFloat() / gp.total else 0f
            val cx = W - 80f; val cy = 112f; val rr = 46f
            val sp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = ui.s(9f); strokeCap = android.graphics.Paint.Cap.ROUND }
            sp.color = 0x33FFFFFF; c.drawCircle(ui.s(cx), ui.s(cy), ui.s(rr), sp)
            sp.color = if (gp.got >= gp.total) 0xFFE5A50A.toInt() else Pal.accent
            c.drawArc(android.graphics.RectF(ui.s(cx - rr), ui.s(cy - rr), ui.s(cx + rr), ui.s(cy + rr)), -90f, 360f * pct, false, sp)
            ui.txt(c, "${(pct * 100).toInt()}%", cx, cy + 4f, 20f, Color.WHITE, align = android.graphics.Paint.Align.CENTER, weight = 900)
            ui.txt(c, "${gp.got}/${gp.total}", cx, cy + 22f, 11f, Pal.muted, align = android.graphics.Paint.Align.CENTER, weight = 700)
            // emblemas: ganhas coloridas primeiro
            val gy = 184f
            if (d == null) { ui.txt(c, "Carregando as conquistas do jogo…", W / 2, gy + 60f, 14f, Pal.muted, align = android.graphics.Paint.Align.CENTER); return }
            ui.txt(c, "${d.got} de ${d.list.size} conquistas · ${d.points} de ${d.total} pontos", 24f, gy, 13f, Pal.text, weight = 800)
            val bs = 40f; val gap = 8f; val cols = ((W - 48f + gap) / (bs + gap)).toInt()
            val rows = ((H - 24f - gy - 14f) / (bs + gap)).toInt()
            d.list.take(cols * rows).forEachIndexed { i, a ->
                val x = 24f + (i % cols) * (bs + gap); val y = gy + 14f + (i / cols) * (bs + gap)
                val b = Cheevos.badge(a.badge, a.earned)
                if (b != null) ui.bitmap(c, b, x, y, bs, bs, 8f) else ui.round(c, x, y, bs, bs, 8f, 0x22FFFFFF)
                if (a.hardcore) ui.border(c, x - 1.5f, y - 1.5f, bs + 3f, bs + 3f, 9f, 0xFFE5A50A.toInt(), 2f)
            }
            if (d.list.size > cols * rows) ui.txt(c, "+${d.list.size - cols * rows}", W - 24f, H - 12f, 11f, Pal.muted, align = android.graphics.Paint.Align.RIGHT, weight = 800)
        }
        postInvalidateDelayed(if (app.moving()) 300 else 50)
    }

    /** Loja na tela de cima: foto grande (ou capa gerada), nome, autor, etiquetas, descrição / passo a passo e o botão BAIXAR */
    private var shotI = 0; private var shotAt = 0L; private var shotItem = ""

    /** detalhes de um jogo Android: a foto escolhida em tela cheia, sem cortar, com o nome e a posição */
    private fun storeGallery(c: Canvas, it: Ports.Item) {
        val W = 640f; val H = height / ui.u
        val redraw = { post { invalidate() }; Unit }
        val i = app.shotSel.coerceIn(0, it.shots.size - 1)
        val b = StoreArt.shot(it, i, redraw)
        if (b != null) {
            val k = minOf(width.toFloat() / b.width, (height - ui.s(40f)) / b.height)
            val bw = b.width * k; val bh = b.height * k; val x0 = (width - bw) / 2; val y0 = ui.s(36f) + (height - ui.s(40f) - bh) / 2
            c.drawBitmap(b, null, android.graphics.RectF(x0, y0, x0 + bw, y0 + bh), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        } else { ui.txt(c, "carregando a foto…", W / 2, H / 2, 13f, 0xFFBDB9C9.toInt(), align = android.graphics.Paint.Align.CENTER, weight = 700); postInvalidateDelayed(300) }
        ui.txt(c, it.name.uppercase(), 24f, 26f, 12f, 0xFFFF7AB8.toInt(), weight = 900, spacing = 2f, maxW = 440f)
        ui.txt(c, "${i + 1} / ${it.shots.size}", W - 24f, 26f, 12f, 0xFFBDB9C9.toInt(), align = android.graphics.Paint.Align.RIGHT, weight = 800)
        postInvalidateDelayed(200)
    }
    private fun storeTop(c: Canvas) {
        val W = 640f; val H = height / ui.u
        val it = app.storeItem()
        c.drawColor(0xFF121118.toInt())
        if (it == null) { bannerOf(c, "Loja", if (app.storeTab == Ports.Tab.HOMEBREW) "Carregando o Homebrew Hub…" else "", 0xFF20A4B8.toInt(), "store"); return }
        if (app.storeInfo && it.shots.isNotEmpty()) { storeGallery(c, it); return }
        if (it.id != shotItem) { shotItem = it.id; shotI = 0; shotAt = System.currentTimeMillis() }
        if (it.shots.size > 1 && System.currentTimeMillis() - shotAt > 3500) { shotI = (shotI + 1) % it.shots.size; shotAt = System.currentTimeMillis() }
        val redraw = { post { invalidate() }; Unit }
        // fundo: a foto desfocada e escura, ou o degradê da cor do jogo
        val bg = StoreArt.shot(it, shotI, redraw)
        if (bg != null) {
            val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { alpha = 70 }
            val k = maxOf(width.toFloat() / bg.width, height.toFloat() / bg.height)
            c.drawBitmap(bg, null, android.graphics.RectF(0f, 0f, bg.width * k, bg.height * k), p)
        } else {
            ui.fill.color = -0x1000000
            ui.fill.shader = android.graphics.RadialGradient(ui.s(120f), ui.s(120f), ui.s(520f), StoreArt.mix(it.color, 0xFF121118.toInt(), 0.55f), 0xFF121118.toInt(), android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill); ui.fill.shader = null
        }
        ui.fill.color = 0x66000000; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill)

        // cabeçalho
        val head = "LOJA · " + when (app.storeTab) { Ports.Tab.DUAL -> "2 TELAS"; Ports.Tab.SINGLE -> if (it.free) "JOGOS LIVRES" else "PORTS DE PC"; Ports.Tab.HOMEBREW -> "HOMEBREW HUB"; Ports.Tab.ANDROID -> "JOGOS ANDROID" }
        ui.txt(c, head, 24f, 36f, 12f, 0xFFFF7AB8.toInt(), weight = 900, spacing = 2f)
        val tag = when { it.src is Ports.Src.Rom -> "grátis e liberado pelo autor"; it.free -> "grátis e de código aberto"; else -> "usa os arquivos do seu jogo" }
        val tgw = ui.width(tag, 11f, 700) + 18f
        ui.round(c, W - 24f - tgw, 21f, tgw, 22f, 11f, 0x22FFFFFF); ui.txt(c, tag, W - 24f - tgw / 2, 36f, 11f, Pal.text, align = android.graphics.Paint.Align.CENTER, weight = 700)

        // imagem grande à esquerda (sobe e desce de leve, como a logo dos jogos)
        val bob = if (app.moving()) 0f else (kotlin.math.sin(System.currentTimeMillis() / 1000.0 * 1.6) * 3).toFloat()
        val ix = 24f; val iy = 58f + bob; val iw = 330f; val ih = if (it.steps.isEmpty()) 248f else 168f
        ui.round(c, ix + 4f, iy + 8f, iw, ih, 14f, 0x66000000)
        StoreArt.art(ui, c, it, ix, iy, iw, ih, 14f, redraw, name = false, shotIndex = shotI)
        if (it.shots.size > 1) { var dx = ix; it.shots.indices.take(8).forEach { k -> val w = if (k == shotI) 22f else 8f; ui.round(c, dx, iy + ih + 10f, w, 5f, 2.5f, if (k == shotI) 0xFFFF7AB8.toInt() else 0x55FFFFFF); dx += w + 6f } }

        // passo a passo (ports que precisam dos arquivos)
        if (it.steps.isNotEmpty()) {
            val sy = 58f + 168f + 12f; val sh = H - 84f - sy
            ui.round(c, ix, sy, iw, sh, 12f, 0x1FFFFFFF); ui.border(c, ix, sy, iw, sh, 12f, 0x22FFFFFF, 1f)
            val mine = Ports.filesFor(it.id)
            if (mine != null) ui.txt(c, "✓ SEUS ARQUIVOS: " + mine.path.replace(Regex("^/storage/emulated/0"), "aparelho").replace(Regex("^/storage/[0-9A-F]{4}-[0-9A-F]{4}"), "cartão"), ix + 12f, sy + 18f, 10f, 0xFF3DDC84.toInt(), maxW = iw - 24f, weight = 900)
            else ui.txt(c, "COMO FAZER · pasta ZallOS/Steam/" + (it.folder ?: ""), ix + 12f, sy + 18f, 10f, 0xFFFF7AB8.toInt(), maxW = iw - 24f, weight = 900)
            var yy = sy + 36f
            for ((n, st) in it.steps.withIndex()) {
                if (yy > sy + sh - 8f) break
                ui.txt(c, "${n + 1}", ix + 18f, yy, 10f, Pal.accent, align = android.graphics.Paint.Align.CENTER, weight = 900)
                yy += ui.wrapDown(c, st, ix + 30f, yy, 10f, 0xFFD9D6E3.toInt(), iw - 42f, 13f, 600, 2) * 13f + 4f
            }
        }

        // texto à direita
        val rx = 372f; val rw = W - 24f - rx
        val nl = ui.wrapDown(c, it.name, rx, 84f, 24f, Color.WHITE, rw, 26f, 900, 2)
        var ty = 84f + (nl - 1) * 26f + 22f
        ui.txt(c, (if (it.by.isNotEmpty()) "por " + it.by else it.genre), rx, ty, 12f, 0xFFBDB9C9.toInt(), maxW = rw, weight = 600); ty += 14f
        var cx = rx
        for (t in (listOf(it.genre.substringAfter(" · ").takeIf { it.isNotEmpty() && it != it.uppercase() } ?: it.genre.substringBefore(" · ")) + it.tags).distinct().take(3)) {
            val w = ui.width(t, 11f, 700) + 18f; if (cx + w > W - 24f) break
            ui.round(c, cx, ty, w, 22f, 11f, 0x22FFFFFF); ui.txt(c, t, cx + 9f, ty + 15f, 11f, Pal.text, weight = 700); cx += w + 6f
        }
        if (it.pt) { val w = 46f; if (cx + w <= W - 24f) { ui.round(c, cx, ty, w, 22f, 11f, 0xFF129B4A.toInt()); ui.txt(c, "PT-BR", cx + w / 2, ty + 15f, 10f, Color.WHITE, align = android.graphics.Paint.Align.CENTER, weight = 900) } }
        ty += 44f
        val maxLines = ((H - 96f - ty) / 16f).toInt().coerceIn(2, 14)
        ui.wrapDown(c, it.desc, rx, ty, 12f, 0xFFD9D6E3.toInt(), rw, 16f, 600, maxLines)

        // rodapé: o que precisa / licença e o botão
        val installed = Ports.installed(context, it)
        val info = when {
            it.src is Ports.Src.Rom -> (it.license.takeIf { l -> l.isNotEmpty() }?.let { l -> "Licença $l · " } ?: "") + "fica em ${Catalog.sys((it.src as Ports.Src.Rom).sys)?.short ?: ""} no Hub"
            !it.free -> "Precisa: " + it.needs
            else -> (it.license.takeIf { l -> l.isNotEmpty() }?.let { l -> "Licença $l · " } ?: "") + "aparece em Android no Hub"
        }
        val py = H - 70f; val pw = 220f; val ph = 50f; val px = W - 24f - pw
        ui.wrapDown(c, info, 24f, py + 20f, 11f, 0xFFBDB9C9.toInt(), px - 40f, 14f, 600, 2)
        ui.round(c, px, py + 3f, pw, ph, ph / 2, 0x40000000)
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.LinearGradient(ui.s(px), 0f, ui.s(px + pw), 0f, if (installed) Pal.playFrom else 0xFF7B5CFF.toInt(), if (installed) Pal.playTo else 0xFFE0559E.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(android.graphics.RectF(ui.s(px), ui.s(py), ui.s(px + pw), ui.s(py + ph)), ui.s(ph / 2), ui.s(ph / 2), ui.fill); ui.fill.shader = null
        ui.round(c, px + 10f, py + ph / 2 - 15f, 30f, 30f, 15f, Color.WHITE)
        ui.txt(c, "A", px + 25f, py + ph / 2 + 6f, 15f, if (installed) Pal.playFrom else 0xFF7B5CFF.toInt(), align = android.graphics.Paint.Align.CENTER, weight = 900)
        ui.txt(c, if (installed) "JOGAR" else "BAIXAR", px + 52f, py + ph / 2 + 8f, 20f, Color.WHITE, weight = 900)
        app.installing?.let { msg -> ui.txt(c, msg, W - 24f, py - 10f, 11f, Pal.text, maxW = 400f, align = android.graphics.Paint.Align.RIGHT, weight = 700) }
        postInvalidateDelayed(if (app.moving()) 300 else 40)
    }

    /** conquistas mínimas: "🏆 12/40 · 120 pts" e uma barra fina na cor de destaque */
    private fun minimalCheevos(c: Canvas, g: Game, name: String, x: Float, cy: Float, w: Float) {
        val st = app.store
        val msg = when {
            g.pkg != null -> "Conquistas dentro do próprio jogo"
            !Cheevos.supports(g) -> "Sem conquistas neste sistema"
            !Cheevos.connected(st) -> "Entre no RetroAchievements em Opções"
            else -> { Cheevos.request(st, g); null }
        }
        val p = Cheevos.cached(g)
        val note = when { msg != null -> msg; !Cheevos.known(g) -> "Buscando conquistas…"; p == null -> "Sem conquistas para esta ROM"; p.list.isEmpty() -> "Este jogo não tem conquistas"; else -> null }
        val tx = x + 44f
        ui.txt(c, name, tx, cy - 3f, 15f, Pal.text, maxW = w - 44f, weight = 800)
        if (note != null || p == null) {
            val fl = if (app.moving()) 0f else (Math.sin(System.currentTimeMillis() / 1000.0 * 1.6) * 2.5).toFloat()
            PixelIcons.sized(g.sys, ui.s(32f).toInt())?.let { b -> c.drawBitmap(b, ui.s(x + 16f) - b.width / 2f, ui.s(cy + fl) - b.height / 2f, null) }
            ui.txt(c, note ?: "", tx, cy + 15f, 11f, Pal.muted, maxW = w - 44f, weight = 600); return
        }
        // anel de progresso
        val pct = p.got.toFloat() / p.list.size
        val rcx = x + 16f; val rr = 15f
        ui.stroke.shader = null; ui.stroke.color = Pal.track; ui.stroke.strokeWidth = ui.s(4f)
        c.drawCircle(ui.s(rcx), ui.s(cy), ui.s(rr), ui.stroke)
        if (pct > 0f) { ui.stroke.color = Pal.accent; ui.stroke.strokeCap = android.graphics.Paint.Cap.ROUND
            c.drawArc(android.graphics.RectF(ui.s(rcx - rr), ui.s(cy - rr), ui.s(rcx + rr), ui.s(cy + rr)), -90f, 360f * pct, false, ui.stroke)
            ui.stroke.strokeCap = android.graphics.Paint.Cap.BUTT }
        ui.txt(c, "${(pct * 100).toInt()}%", rcx, cy + 3.5f, 9f, Pal.text, align = android.graphics.Paint.Align.CENTER, weight = 900)
        val line = "${p.got}/${p.list.size} conquistas · ${p.points} pts"
        ui.txt(c, line, tx, cy + 15f, 11f, Pal.muted, weight = 700)
        // últimos emblemas ganhos, ao lado
        val bx0 = tx + ui.width(line, 11f, 700) + 10f
        p.list.filter { it.earned }.takeLast(5).forEachIndexed { i, ac ->
            val bx = bx0 + i * 19f; if (bx + 16f > x + w) return@forEachIndexed
            Cheevos.badge(ac.badge, true)?.let { ui.bitmap(c, it, bx, cy + 3f, 16f, 16f, 4f) } ?: ui.round(c, bx, cy + 3f, 16f, 16f, 4f, Pal.track)
        }
    }

    /**
     * barra de ações de vidro: [Y ★ Favoritar] [START ⚙ Ajustes] [A JOGAR].
     * Cada tecla é desenhada como o botão do controle; o JOGAR é o segmento em destaque, com o degradê do ZallOS.
     */
    private fun actionBar(c: Canvas, x: Float, y: Float, w: Float, h: Float, fav: Boolean) {
        ui.round(c, x, y + 3f, w, h, h / 2, 0x40000000)
        ui.round(c, x, y, w, h, h / 2, (0xD9 shl 24) or (if (Pal.dark) 0x15171D else 0xFFFFFF)); ui.border(c, x, y, w, h, h / 2, Pal.edge, 1f)
        val playW = 200f
        val segW = (w - playW - 8f) / 2
        // Favoritar
        var sx = x + 12f
        keyRound(c, sx + 12f, y + h / 2, "Y", 0xFF1FA463.toInt())
        Anim.star5(ui, c, sx + 38f, y + h / 2 - 1f, 8f, if (fav) 0xFFFFC93C.toInt() else 0x00000000, if (fav) 0xFFFFC93C.toInt() else Pal.text)
        ui.txt(c, if (fav) "Favorito" else "Favoritar", sx + 50f, y + h / 2 + 5f, 13f, Pal.text, maxW = segW - 54f, weight = 700)
        // separador
        sx = x + segW; ui.round(c, sx, y + 12f, 1f, h - 24f, 0f, Pal.edge)
        // Ajustes
        sx += 10f
        val kw = ui.width("START", 8.5f, 900) + 14f
        ui.round(c, sx, y + h / 2 - 9f, kw, 18f, 9f, 0xFF5A6478.toInt())
        ui.txt(c, "START", sx + kw / 2, y + h / 2 + 3.5f, 8.5f, Color.WHITE, align = android.graphics.Paint.Align.CENTER, weight = 900)
        gear(c, sx + kw + 13f, y + h / 2, 6.5f, Pal.text, (0xFF shl 24) or (if (Pal.dark) 0x15171D else 0xFFFFFF))
        ui.txt(c, "Ajustes", sx + kw + 25f, y + h / 2 + 5f, 13f, Pal.text, maxW = segW - kw - 30f, weight = 700)
        // JOGAR (segmento em destaque)
        val px = x + w - playW - 5f; val py = y + 5f; val ph = h - 10f
        ui.fill.color = -0x1000000
        ui.fill.shader = android.graphics.LinearGradient(ui.s(px), 0f, ui.s(px + playW), 0f, Pal.playFrom, Pal.playTo, android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(android.graphics.RectF(ui.s(px), ui.s(py), ui.s(px + playW), ui.s(py + ph)), ui.s(ph / 2), ui.s(ph / 2), ui.fill); ui.fill.shader = null
        // brilho que passa de vez em quando
        val t = (System.currentTimeMillis() % 3200L) / 1100f
        if (t < 1f) { c.save(); c.clipRect(ui.s(px), ui.s(py), ui.s(px + playW), ui.s(py + ph))
            val gx = px - 30f + (playW + 60f) * t
            ui.fill.color = -0x1000000
            ui.fill.shader = android.graphics.LinearGradient(ui.s(gx - 20f), 0f, ui.s(gx + 20f), 0f, intArrayOf(0x00FFFFFF, 0x50FFFFFF, 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(ui.s(gx - 20f), ui.s(py), ui.s(gx + 20f), ui.s(py + ph), ui.fill); ui.fill.shader = null; c.restore() }
        keyRound(c, px + 22f, py + ph / 2, "A", Color.WHITE, Pal.playFrom)
        ui.txt(c, "JOGAR", px + 42f, py + ph / 2 + 7f, 19f, Color.WHITE, weight = 900)
        // "play" em pixels no fim do botão
        val tri = arrayOf("1000", "1100", "1110", "1111", "1110", "1100", "1000"); val p = 3f
        ui.fill.color = Color.WHITE
        tri.forEachIndexed { yy, row -> row.forEachIndexed { xx, v -> if (v == '1') { val qx = px + playW - 30f + xx * p; val qy = py + ph / 2 - 10.5f + yy * p; c.drawRect(ui.s(qx), ui.s(qy), ui.s(qx + p), ui.s(qy + p), ui.fill) } } }
        postInvalidateDelayed(if (app.moving()) 500 else 40)
    }

    /** tecla redonda do controle: círculo cheio com a letra, sombra curta embaixo */
    private fun keyRound(c: Canvas, cx: Float, cy: Float, k: String, col: Int, ink: Int = Color.WHITE) {
        ui.round(c, cx - 11f, cy - 9f, 22f, 22f, 11f, 0x40000000)
        ui.round(c, cx - 11f, cy - 11f, 22f, 22f, 11f, col)
        ui.txt(c, k, cx, cy + 4.5f, 12f, ink, align = android.graphics.Paint.Align.CENTER, weight = 900)
    }

    /** botão minimalista de cor sólida: ícone branco em cima, "tecla · nome" embaixo */
    private fun pillBtn(c: Canvas, x: Float, y: Float, w: Float, h: Float, label: String, key: String, col: Int, icon: (Float, Float) -> Unit) {
        ui.round(c, x, y + 3f, w, h, 16f, 0x40000000)
        ui.round(c, x, y, w, h, 16f, col)
        icon(x + w / 2, y + 22f)
        ui.txt(c, label, x + w / 2, y + h - 10f, 12f, Color.WHITE, maxW = w - 8f, align = android.graphics.Paint.Align.CENTER, weight = 800)
    }

    private fun roundBtn(c: Canvas, x: Float, y: Float, d: Float, key: String, icon: (Float, Float) -> Unit) {
        ui.round(c, x, y, d, d, d / 2, (0xE6 shl 24) or (if (Pal.dark) 0x1B1730 else 0xFFFFFF))
        ui.round(c, x, y, d, d, d / 2, Pal.chipOn)
        ui.border(c, x, y, d, d, d / 2, Pal.accent, 2.5f)
        icon(x + d / 2, y + d / 2 - 3f)
        ui.txt(c, key, x + d / 2, y + d - 7f, 9f, Pal.accent, align = android.graphics.Paint.Align.CENTER, weight = 900)
    }

    /** engrenagem simples: oito dentes e um furo */
    private fun gear(c: Canvas, cx: Float, cy: Float, r: Float, col: Int = Pal.text, hole: Int = Pal.glass or (0xFF shl 24)) {
        ui.fill.color = col
        for (i in 0 until 8) { c.save(); c.rotate(i * 45f, ui.s(cx), ui.s(cy)); c.drawRoundRect(android.graphics.RectF(ui.s(cx - 2.6f), ui.s(cy - r - 3f), ui.s(cx + 2.6f), ui.s(cy - r + 4f)), ui.s(1f), ui.s(1f), ui.fill); c.restore() }
        c.drawCircle(ui.s(cx), ui.s(cy), ui.s(r), ui.fill)
        ui.fill.color = hole; c.drawCircle(ui.s(cx), ui.s(cy), ui.s(r * .42f), ui.fill)
    }

    /** conquistas no quadro lateral: contador, barra e emblemas em grade */
    private fun sideAchievements(c: Canvas, g: Game, x: Float, y: Float, w: Float, h: Float) {
        val st = app.store
        ui.txt(c, "🏆 Conquistas", x, y + 18f, 14f, Pal.text, weight = 900)
        val msg = when {
            g.pkg != null -> "Jogo Android: as conquistas ficam dentro do próprio jogo."
            !Cheevos.supports(g) -> "Este sistema não tem conquistas."
            !Cheevos.connected(st) -> "Entre no RetroAchievements em Opções › Conta."
            else -> { Cheevos.request(st, g)
                app.tile()?.let { t -> app.list(t.id).let { l -> listOf(app.gi - 1, app.gi + 1).mapNotNull { l.getOrNull(it) }.forEach { n -> Cheevos.request(st, n) } } }
                null }
        }
        val p = Cheevos.cached(g)
        val note = when { msg != null -> msg; !Cheevos.known(g) -> "Buscando…"; p == null -> "Jogo não encontrado no RetroAchievements."; p.list.isEmpty() -> "Este jogo não tem conquistas."; else -> null }
        if (note != null || p == null) { paragraph(c, note ?: "", x, y + 44f, w, 80f, 12f, Pal.muted); return }
        ui.txt(c, "${p.got}/${p.list.size}", x, y + 50f, 26f, Pal.text, weight = 900)
        ui.txt(c, "${p.points}/${p.total} pts", x + w, y + 48f, 11f, Pal.muted, align = android.graphics.Paint.Align.RIGHT, weight = 800)
        ui.round(c, x, y + 60f, w, 7f, 3.5f, Pal.track)
        if (p.got > 0) ui.round(c, x, y + 60f, w * p.got / p.list.size, 7f, 3.5f, 0xFFFFB800.toInt())
        val cols = 4; val gap = 7f; val bs = (w - gap * (cols - 1)) / cols
        val rows = ((h - 80f + gap) / (bs + gap)).toInt().coerceAtLeast(1)
        val order = p.list.filter { it.earned } + p.list.filter { !it.earned }
        order.take(cols * rows).forEachIndexed { i, a ->
            val bx = x + (i % cols) * (bs + gap); val by = y + 80f + (i / cols) * (bs + gap)
            val b = Cheevos.badge(a.badge, a.earned)
            if (b != null) ui.bitmap(c, b, bx, by, bs, bs, 8f) else ui.round(c, bx, by, bs, bs, 8f, Pal.track)
            if (a.earned) ui.border(c, bx, by, bs, bs, 8f, 0xFFFFB800.toInt(), 2f)
        }
    }

    /** texto corrido em várias linhas; o que não couber termina em "…" */
    private fun paragraph(c: Canvas, str: String, x: Float, y: Float, w: Float, h: Float, size: Float, color: Int) {
        val lh = size * 1.42f; val max = maxOf(1, ((h + lh * .3f) / lh).toInt())
        val out = mutableListOf<String>(); var cur = ""
        for (wd in str.split(' ')) { val t = if (cur.isEmpty()) wd else "$cur $wd"
            if (cur.isNotEmpty() && ui.width(t, size, 500) > w) { out += cur; cur = wd; if (out.size == max) break } else cur = t }
        if (out.size < max && cur.isNotEmpty()) out += cur
        if (out.size == max && out.joinToString(" ").length < str.length - 2) { var l = out.last(); while (l.isNotEmpty() && ui.width("$l…", size, 500) > w) l = l.dropLast(1); out[out.lastIndex] = l.trimEnd(' ', ',', '.', ';') + "…" }
        out.forEachIndexed { i, l -> ui.txt(c, l, x, y + i * lh, size, color, maxW = w + 4f, weight = 500) }
    }

    private fun game(c: Canvas, g: Game) {
        val s = Catalog.sys(g.sys)
        app.wantBackground(g)
        val H = height / ui.u
        thumb(c, g, 22f, 20f, 250f)
        // já deixa carregando o jogo de cima e o de baixo na lista: ao passar, aparecem na hora
        if (app.mode == App.Mode.LIST) app.tile()?.let { t -> val l = app.list(t.id)
            for (n in listOf(app.gi + 1, app.gi - 1)) l.getOrNull(n)?.takeIf { it.pkg == null }?.let { Art.media(it, Scraper.Kind.COVER, (250 * ui.u).toInt()); Art.backdrop(it, width, height) } }
        val x = 294f; val w = 324f
        // logo pequena demais (ampliada fica serrilhada): usa o nome escrito, que sai sempre nítido
        val logo = if (g.pkg == null) Art.media(g, Scraper.Kind.LOGO, 720)?.takeIf { it.width >= 240 || it.height >= 120 } else null
        if (logo != null) {
            // balanço leve: só sobe e desce 3 px (ciclo de 5 s). Sem girar: girar a imagem deixava as bordas serrilhadas.
            // A logo é reduzida uma vez, com qualidade, já no tamanho da tela; depois só é deslocada.
            val t = (System.currentTimeMillis() % 5000L) / 5000.0 * 2 * Math.PI
            val dy = (Math.sin(t) * 3).toFloat()
            val k = minOf(ui.s(w) / logo.width, ui.s(148f) / logo.height)
            val tw = maxOf(1, (logo.width * k).toInt()); val th = maxOf(1, (logo.height * k).toInt())
            val lx = ui.s(x) + (ui.s(w) - tw) / 2; val ly = ui.s(18f + dy) + (ui.s(148f) - th) / 2
            val fitted = Art.fitted(logo, tw, th)
            if (fitted != null) c.drawBitmap(fitted, lx, ly, logoPaint)
            else c.drawBitmap(logo, null, android.graphics.RectF(lx, ly, lx + tw, ly + th), logoPaint)   // enquanto a reduzida fica pronta
            postInvalidateDelayed(if (app.moving()) 500 else 66)   // logo balançando a ~15 quadros/s; parada enquanto você navega
        } else {
            // sem logo: o nome o maior possível ocupando o espaço ao lado da capa (até 2 linhas)
            fun split(size: Float): Pair<String, String> {
                var l1 = ""; var l2 = ""
                for (wd in g.title.split(' ')) { val t = if (l1.isEmpty()) wd else "$l1 $wd"; if (l2.isEmpty() && ui.width(t, size, 900) <= w) l1 = t else l2 = if (l2.isEmpty()) wd else "$l2 $wd" }
                return l1 to l2
            }
            var size = 64f
            while (size > 24f) { val (a1, a2) = split(size); if (ui.width(a1, size, 900) <= w && ui.width(a2, size, 900) <= w && (a2.isEmpty() || size * 2.05f <= 148f)) break; size -= 2f }
            val (l1, l2) = split(size)
            if (l2.isEmpty()) ui.inked(c, l1, x, 92f + size * .36f, size, 0xFF7B5CFF.toInt(), size * .16f)
            else { ui.inked(c, l1, x, 26f + size * .82f, size, 0xFF7B5CFF.toInt(), size * .16f); ui.inked(c, l2, x, 26f + size * 1.84f, size, Color.WHITE, size * .16f) }
        }
        var y = 178f   // chips e tempos descem: os tempos terminam na linha de baixo da capa (y 270)
        // chips: sistema e emulador
        val chip1 = s?.name ?: ""; val chip2 = if (g.pkg != null) "App Android" else s?.let { Launcher.emuFor(app.store, it)?.name } ?: ""
        val w1 = ui.width(chip1, 12f) + 22f
        ui.round(c, x, y, w1, 26f, 13f, s?.color ?: Pal.accent); ui.txt(c, chip1, x + 11f, y + 17f, 12f, Color.WHITE)
        ui.card(c, x + w1 + 7f, y, ui.width(chip2, 12f) + 22f, 26f, 13f); ui.txt(c, chip2, x + w1 + 18f, y + 17f, 12f, Pal.text, maxW = w - w1 - 30f)
        y += 38f
        // tempo jogado / última vez
        val ms = app.store.playMs(g.key); val last = app.store.lastPlayed(g.key)
        stat(c, x, y, (w - 10f) / 2, "TEMPO JOGADO", if (ms <= 0) "—" else String.format(Locale.getDefault(), "%.1f h", ms / 3_600_000.0))
        stat(c, x + (w + 10f) / 2, y, (w - 10f) / 2, "ÚLTIMA VEZ", when {
            last <= 0 -> "nunca"
            else -> TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - last).let { d -> if (d == 0L) "hoje" else if (d == 1L) "ontem" else "há $d dias" }
        })
        // conquistas: embaixo, ocupando a largura toda até o fim da tela
        achievements(c, g, 22f, 286f, 596f, H - 286f - 16f)
        if (app.mode == App.Mode.MEDIA) ui.txt(c, "Escolhendo ${listOf("capa", "fundo", "logo")[app.mediaTab]}…", 147f, 262f, 12f, Pal.muted, align = android.graphics.Paint.Align.CENTER)
    }

    /** cartão de conquistas: pontos, barra de progresso e os emblemas em quadradinhos (X abre todas) */
    private fun achievements(c: Canvas, g: Game, x: Float, y: Float, w: Float, h: Float) {
        val st = app.store
        val msg = when {
            g.pkg != null -> "Jogo Android: as conquistas ficam dentro do próprio jogo."
            !Cheevos.supports(g) -> "Este sistema não tem conquistas pelo ZallOS."
            !Cheevos.connected(st) -> "Conecte o RetroAchievements em Opções › Conta para ver o progresso aqui."
            else -> {
                Cheevos.request(st, g)
                // já adianta os vizinhos da lista: ao descer, as conquistas aparecem na hora
                app.tile()?.let { t -> app.list(t.id).let { l -> listOf(app.gi - 1, app.gi + 1).mapNotNull { l.getOrNull(it) }.forEach { n -> Cheevos.request(st, n) } } }
                null
            }
        }
        val p = Cheevos.cached(g)
        // cartão meio transparente: a arte do fundo aparece por trás; os emblemas ficam sólidos
        ui.card(c, x, y, w, h, 18f, (Pal.card and 0x00FFFFFF) or (0x99 shl 24))
        ui.txt(c, "🏆 Conquistas", x + 14f, y + 28f, 16f, Pal.text, weight = 900)
        // selo no canto: conquistas ligadas (conta conectada e jogo com suporte), em qualquer emulador
        if (g.pkg == null && Cheevos.supports(g)) {
            val on = Cheevos.connected(st)
            val lbl = if (on) "● Ligado · ${st.raUser}" else "○ Desligado"
            val lw = ui.width(lbl, 12f, 800) + 20f
            ui.round(c, x + w - 14f - lw, y + 11f, lw, 24f, 12f, if (on) 0xFF21A35E.toInt() else 0xFF6B7585.toInt())
            ui.txt(c, lbl, x + w - 14f - lw / 2, y + 28f, 12f, Color.WHITE, align = android.graphics.Paint.Align.CENTER, weight = 800)
        }
        when {
            msg != null -> ui.txt(c, msg, x + 14f, y + 54f, 13f, Pal.muted, maxW = w - 28f, weight = 700)
            !Cheevos.known(g) -> ui.txt(c, "Buscando no RetroAchievements…", x + 14f, y + 54f, 13f, Pal.muted, weight = 700)
            p == null -> ui.txt(c, "Jogo não encontrado no RetroAchievements (ROM diferente?).", x + 14f, y + 54f, 13f, Pal.muted, maxW = w - 28f, weight = 700)
            p.list.isEmpty() -> ui.txt(c, "Este jogo não tem conquistas.", x + 14f, y + 54f, 13f, Pal.muted, weight = 700)
            else -> {
                val pct = p.got * 100 / p.list.size
                ui.txt(c, "${p.got}/${p.list.size}", x + 140f, y + 28f, 16f, Pal.text, weight = 900)
                ui.txt(c, "${p.points}/${p.total} pts · $pct%", x + 148f + ui.width("${p.got}/${p.list.size}", 16f, 900), y + 28f, 12f, Pal.muted, weight = 700)
                ui.round(c, x + 14f, y + 40f, w - 28f, 9f, 4.5f, Pal.track)
                if (p.got > 0) ui.round(c, x + 14f, y + 40f, (w - 28f) * p.got / p.list.size, 9f, 4.5f, 0xFFFFB800.toInt())
                // emblemas em grade: ganhas primeiro, quantas couberem até o fim do cartão
                val bs = 40f; val gap = 8f
                val cols = ((w - 28f + gap) / (bs + gap)).toInt()
                val rows = ((h - 60f - 34f + gap) / (bs + gap)).toInt().coerceAtLeast(1)
                val order = p.list.filter { it.earned } + p.list.filter { !it.earned }
                order.take(cols * rows).forEachIndexed { i, a ->
                    val bx = x + 14f + (i % cols) * (bs + gap); val by = y + 60f + (i / cols) * (bs + gap)
                    val b = Cheevos.badge(a.badge, a.earned)
                    ui.round(c, bx, by, bs, bs, 8f, Pal.card)   // base sólida, sem transparência
                    if (b != null) ui.bitmap(c, b, bx, by, bs, bs, 8f) else ui.round(c, bx, by, bs, bs, 8f, Pal.track)
                    if (a.earned) ui.border(c, bx, by, bs, bs, 8f, 0xFFFFB800.toInt(), 2.5f)
                }
                val left = order.size - cols * rows
                ui.round(c, x + 14f, y + h - 28f, 20f, 18f, 9f, 0xFF6B7585.toInt())
                ui.txt(c, "X", x + 24f, y + h - 15f, 11f, Color.WHITE, align = android.graphics.Paint.Align.CENTER)
                ui.txt(c, if (left > 0) "ver todas (+$left)" else "ver todas as conquistas", x + 40f, y + h - 14f, 12f, Pal.muted, weight = 700)
            }
        }
    }

    /** tela de cima da Biblioteca: o jogo selecionado, se você tem, e as traduções */
    private fun libTop(c: Canvas) {
        val g = app.libGame()
        val s = app.libSysNow()
        if (g == null) {
            bannerOf(c, "Biblioteca", s?.let { "Jogos com conquistas · ${it.name}" } ?: "", 0xFFF2843A.toInt(), s?.id ?: "rec")
            ui.txt(c, app.libScan ?: app.libLoading ?: "Use os seus próprios jogos: o ZallOS confere quais são aceitos e aplica traduções PT‑BR.", 26f, 268f, 14f, Pal.text, maxW = 590f, weight = 700)
            return
        }
        val icon = Art.remote("https://media.retroachievements.org" + g.icon, (180 * ui.u).toInt()) { postInvalidate() }
        if (icon != null) ui.bitmap(c, icon, 22f, 20f, 170f, 170f, 22f) else ui.round(c, 22f, 20f, 170f, 170f, 22f, Pal.track)
        ui.border(c, 22f, 20f, 170f, 170f, 22f, Pal.ink, 3f)
        val x = 214f; val w = 404f
        ui.wrapUp(c, g.title, x, if (ui.width(g.title, 30f, 900) > w) 78f else 62f, 30f, Pal.text, w, 34f)
        val vs = Library.cachedVersions(g.id)
        val owns = app.ownsGame(g)
        var y = 100f
        fun chip(t: String, col: Int, fg: Int = Color.WHITE) { val cw = ui.width(t, 12f) + 22f; ui.round(c, x + chipX, y, cw, 26f, 13f, col); ui.txt(c, t, x + chipX + 11f, y + 17f, 12f, fg); chipX += cw + 7f }
        chipX = 0f
        chip("🏆 ${g.achs} · ${g.points} pts", 0xFFFFB800.toInt(), 0xFF3A2A00.toInt())
        if (owns) chip("✓ você tem", 0xFF21A35E.toInt())
        if (g.homebrew) chip("GRÁTIS", 0xFFFA5C5C.toInt())
        if (vs?.any { it.ptbr } == true) chip("PT‑BR", 0xFF2F8CFF.toInt())
        y = 140f
        ui.card(c, x, y, w, 50f, 14f)
        ui.txt(c, "VERSÕES ACEITAS", x + 12f, y + 19f, 10f, Pal.muted, spacing = 1f)
        ui.txt(c, vs?.let { "${it.size} · ${it.count { v -> v.patch != null }} com patch · ${it.count { v -> v.ptbr }} PT‑BR" } ?: "aperte A para ver", x + 12f, y + 39f, 14f, Pal.text, maxW = w - 24f)
        // embaixo: o que significa e o que dá para fazer
        ui.card(c, 22f, 210f, 596f, (height / ui.u) - 226f, 18f)
        val lines = buildList {
            if (owns) add("✓ Você tem este jogo numa versão aceita: as conquistas vão funcionar.")
            else if (g.homebrew) { add("Jogo grátis (homebrew): o autor distribui de graça."); add("A › Baixar para o console: baixa da página do autor e já põe na sua lista.") }
            else add("Você ainda não tem este jogo (ou tem uma versão que o RetroAchievements não aceita).")
            if (vs?.any { it.ptbr && it.patch != null } == true) add("Tem tradução PT‑BR com patch: em Versões, escolha a PT‑BR e o ZallOS aplica na sua ROM.")
            else if (vs?.any { it.ptbr } == true) add("Tem versão PT‑BR aceita (sem patch no RetroAchievements).")
            if (!g.homebrew) add("O ZallOS não baixa jogos: use os seus próprios arquivos.")
        }
        lines.forEachIndexed { i, l -> ui.txt(c, l, 38f, 244f + i * 30f, 14f, if (i == 0 && owns) 0xFF21A35E.toInt() else Pal.text, maxW = 566f, weight = 700) }
        app.libLoading?.let { ui.txt(c, it, 38f, (height / ui.u) - 34f, 13f, Pal.muted, weight = 700) }
    }
    private var chipX = 0f

    private fun stat(c: Canvas, x: Float, y: Float, w: Float, label: String, value: String) {
        ui.card(c, x, y, w, 54f, 14f)
        ui.txt(c, label, x + 12f, y + 20f, 10f, Pal.muted, spacing = 1f)
        ui.txt(c, value, x + 12f, y + 42f, 17f, Pal.text)
    }
}
