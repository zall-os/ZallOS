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

    override fun onDraw(c: Canvas) {
        ui.u = width / 640f
        val now = System.currentTimeMillis()
        // listras pelo relógio (3 px por segundo), não por quadro: outras atualizações da tela não aceleram
        phase = (now % 12_000L) * 36f / 12_000f
        if (app.mode == App.Mode.BOOT) {
            Anim.bootTop(ui, c, width, height, now - app.bootAt)
            // "Bem-vindo, Zaluna!" embaixo do logo
            if (app.store.profileName.isNotEmpty() && now - app.bootAt > 1100)
                ui.txt(c, app.welcome(), 320f, 340f, 22f, Pal.ink, align = android.graphics.Paint.Align.CENTER)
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
            App.Mode.SETUP -> app.stepInfo().let { st ->
                bannerOf(c, st.title, "passo ${app.step + 1} de ${app.steps.size}", st.color, st.art)
                ui.txt(c, st.text, 26f, 268f, 16f, Pal.text, maxW = 590f, bold = false)
                app.steps.indices.forEach { i -> ui.round(c, 26f + i * 26f, 300f, 20f, 8f, 4f, if (i <= app.step) st.color else Pal.track) }
            }
            App.Mode.PLAY, App.Mode.LAUNCH, App.Mode.BOOT -> {}
            App.Mode.LIST, App.Mode.MEDIA, App.Mode.ACH -> app.game()?.let { game(c, it) } ?: banner(c)
            App.Mode.LIB, App.Mode.LIBGAME -> libTop(c)
            App.Mode.STORE -> Ports.list.getOrNull(app.pi).let { p -> bannerOf(c, p?.name ?: "Loja de ports", p?.let { it.genre + " · do F-Droid, grátis e livre" } ?: "", p?.color ?: 0xFF20A4B8.toInt(), "store") }
            App.Mode.EMUS -> bannerOf(c, "Emuladores", "Baixados do GitHub e dos sites oficiais", 0xFF6B7585.toInt(), "opt")
            App.Mode.CFG -> if (app.cfgFrom == App.Mode.LIST) app.game()?.let { game(c, it) } ?: banner(c) else banner(c)
            App.Mode.OPTIONS -> bannerOf(c, "Opções", "Conta · Conexão · Capas · Emuladores · Visual · Sistema", 0xFF6B7585.toInt(), "opt")
            App.Mode.HOME -> banner(c)
        }
        // listras do banner andam devagar (bem leve: 1 quadro a cada 80 ms só na tela inicial)
        if (app.mode == App.Mode.HOME || app.mode == App.Mode.SETUP || app.mode == App.Mode.CFG) postInvalidateDelayed(if (app.moving()) 500 else 100)
    }

    private fun banner(c: Canvas) {
        val t = app.tile() ?: return
        val count = if (t.id == "opt") "" else if (t.id == "lib") "Todos os jogos com conquistas · Tenho · PT‑BR" else if (t.id == "free") "Homebrew com conquistas, de graça dos autores" else ui.games(app.list(t.id).size) +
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
