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
        val bg = if (app.mode == App.Mode.LIST || app.mode == App.Mode.MEDIA || app.mode == App.Mode.ACH || app.mode == App.Mode.CFG && app.cfgFrom == App.Mode.LIST) app.game()?.takeIf { it.pkg == null }?.let { Art.backdrop(it) } else null
        if (bg != null) {
            c.drawColor(Pal.bg)
            ui.bitmap(c, bg, 0f, 0f, 640f, height / ui.u, cover = true)
            ui.fill.color = if (Pal.dark) 0x8C1B1F27.toInt() else 0x80EEF1F5.toInt()   // véu leve: a arte aparece e o texto continua legível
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
            App.Mode.EMUS -> bannerOf(c, "Emuladores", "Baixados do GitHub e dos sites oficiais", 0xFF6B7585.toInt(), "opt")
            App.Mode.CFG -> if (app.cfgFrom == App.Mode.LIST) app.game()?.let { game(c, it) } ?: banner(c) else banner(c)
            App.Mode.OPTIONS -> bannerOf(c, "Opções", "Conta · Conexão · Capas · Emuladores · Visual · Sistema", 0xFF6B7585.toInt(), "opt")
            App.Mode.HOME -> banner(c)
        }
        // listras do banner andam devagar (bem leve: 1 quadro a cada 80 ms só na tela inicial)
        if (app.mode == App.Mode.HOME || app.mode == App.Mode.SETUP || app.mode == App.Mode.CFG) postInvalidateDelayed(100)
    }

    private fun banner(c: Canvas) {
        val t = app.tile() ?: return
        val count = if (t.id == "opt") "" else "${app.list(t.id).size} jogos" +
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
            else -> Art.system(context, art)?.let { ui.fit(c, it, 436f, 36f, 190f, 190f) }
        }
        // igual ao protótipo: título 50 px peso 900 (quebra em 2 linhas), subtítulo 15 px peso 800
        ui.wrapUp(c, title, 26f, 178f, 50f, Color.WHITE, 410f, 47.5f)
        ui.txt(c, sub, 26f, 205f, 15f, 0xEEFFFFFF.toInt(), maxW = 410f)
    }

    private fun thumb(c: Canvas, g: Game, x: Float, y: Float, size: Float) {
        val b = if (g.pkg != null) Art.appIcon(context, g.pkg) else Art.media(g, Scraper.Kind.COVER, (size * ui.u).toInt().coerceAtLeast(64))
        if (b != null) ui.bitmap(c, b, x, y, size, size, size * .12f, cover = true)
        else ui.generatedCover(c, g, Catalog.sys(g.sys)?.color ?: Pal.accent, x, y, size)
    }

    private fun game(c: Canvas, g: Game) {
        val s = Catalog.sys(g.sys)
        app.wantBackground(g)
        thumb(c, g, 24f, 54f, 220f)
        val x = 266f
        val logo = if (g.pkg == null) Art.media(g, Scraper.Kind.LOGO, 400) else null
        var y: Float
        if (logo != null) {
            // balanço bem leve: sobe e desce 3 px e inclina um pouco, ciclo de 5 s
            val t = (System.currentTimeMillis() % 5000L) / 5000.0 * 2 * Math.PI
            val dy = (Math.sin(t) * 3).toFloat(); val rot = (-1.6 + Math.sin(t) * .5).toFloat()
            c.save(); c.rotate(rot, ui.s(x + 170f), ui.s(95f))
            ui.fit(c, logo, x, 44f + dy, 340f, 100f)   // logos já vêm sem borda transparente: todas ficam grandes
            c.restore(); y = 156f
            postInvalidateDelayed(50)
        }
        else { ui.inked(c, g.title, x, 88f, if (g.title.length > 18) 24f else 30f, 0xFF7B5CFF.toInt(), 6f); y = 108f }
        // chips
        val chip1 = s?.name ?: ""; val chip2 = if (g.pkg != null) "App Android" else s?.let { Launcher.emuFor(app.store, it)?.name } ?: ""
        val w1 = ui.width(chip1, 12f) + 22f
        ui.round(c, x, y, w1, 26f, 13f, s?.color ?: Pal.accent); ui.txt(c, chip1, x + 11f, y + 17f, 12f, Color.WHITE)
        ui.card(c, x + w1 + 7f, y, ui.width(chip2, 12f) + 22f, 26f, 13f); ui.txt(c, chip2, x + w1 + 18f, y + 17f, 12f, Pal.text)
        y += 38f
        // tempo jogado / última vez
        val ms = app.store.playMs(g.key); val last = app.store.lastPlayed(g.key)
        stat(c, x, y, "TEMPO JOGADO", if (ms <= 0) "—" else String.format(Locale.getDefault(), "%.1f h", ms / 3_600_000.0))
        stat(c, x + 182f, y, "ÚLTIMA VEZ", when {
            last <= 0 -> "nunca"
            else -> TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - last).let { d -> if (d == 0L) "hoje" else if (d == 1L) "ontem" else "há $d dias" }
        })
        y += 66f
        achievements(c, g, x, y)
        if (app.mode == App.Mode.MEDIA) ui.txt(c, "Escolhendo ${listOf("capa", "fundo", "logo")[app.mediaTab]}…", 134f, 300f, 12f, Pal.muted, align = android.graphics.Paint.Align.CENTER)
    }

    /** cartão de conquistas: pontos, barra de progresso e os emblemas em quadradinhos (X abre todas) */
    private fun achievements(c: Canvas, g: Game, x: Float, y: Float) {
        val st = app.store
        val msg = when {
            g.pkg != null -> "Jogo Android: as conquistas ficam dentro do próprio jogo."
            !Cheevos.supports(g) -> "Este sistema não tem conquistas pelo ZallOS."
            !Cheevos.connected(st) -> "Conecte o RetroAchievements em Opções para ver aqui."
            else -> {
                Cheevos.request(st, g)
                // já adianta os vizinhos da lista: ao descer, as conquistas aparecem na hora
                app.tile()?.let { t -> app.list(t.id).let { l -> listOf(app.gi - 1, app.gi + 1).mapNotNull { l.getOrNull(it) }.forEach { n -> Cheevos.request(st, n) } } }
                null
            }
        }
        val p = Cheevos.cached(g)
        val h = if (msg == null && p != null && p.list.isNotEmpty()) 120f else 64f
        ui.card(c, x, y, 352f, h, 16f)
        ui.txt(c, "🏆 Conquistas", x + 12f, y + 24f, 15f, Pal.text)
        when {
            msg != null -> ui.txt(c, msg, x + 12f, y + 46f, 12f, Pal.muted, maxW = 330f, bold = false)
            !Cheevos.known(g) -> ui.txt(c, "Buscando no RetroAchievements…", x + 12f, y + 46f, 12f, Pal.muted, bold = false)
            p == null -> ui.txt(c, "Jogo não encontrado no RetroAchievements (ROM diferente?).", x + 12f, y + 46f, 12f, Pal.muted, maxW = 330f, bold = false)
            p.list.isEmpty() -> ui.txt(c, "Este jogo não tem conquistas.", x + 12f, y + 46f, 12f, Pal.muted, bold = false)
            else -> {
                ui.txt(c, "${p.got}/${p.list.size} · ${p.points}/${p.total} pts", x + 340f, y + 24f, 12f, Pal.muted, align = android.graphics.Paint.Align.RIGHT)
                ui.round(c, x + 12f, y + 34f, 328f, 8f, 4f, Pal.track)
                if (p.got > 0) ui.round(c, x + 12f, y + 34f, 328f * p.got / p.list.size, 8f, 4f, 0xFFFFB800.toInt())
                // até 9 quadradinhos: primeiro as ganhas, depois as que faltam
                val show = (p.list.filter { it.earned } + p.list.filter { !it.earned }).take(9)
                show.forEachIndexed { i, a ->
                    val bx = x + 12f + i * 36.5f; val by = y + 52f
                    val b = Cheevos.badge(a.badge, a.earned)
                    if (b != null) ui.bitmap(c, b, bx, by, 32f, 32f, 7f) else ui.round(c, bx, by, 32f, 32f, 7f, Pal.track)
                    if (a.earned) ui.border(c, bx, by, 32f, 32f, 7f, 0xFFFFB800.toInt(), 2f)
                }
                ui.round(c, x + 12f, y + 94f, 20f, 18f, 9f, 0xFF6B7585.toInt())
                ui.txt(c, "X", x + 22f, y + 107f, 11f, android.graphics.Color.WHITE, align = android.graphics.Paint.Align.CENTER)
                ui.txt(c, "ver todas as conquistas", x + 38f, y + 108f, 12f, Pal.muted, bold = false)
            }
        }
    }

    private fun stat(c: Canvas, x: Float, y: Float, label: String, value: String) {
        ui.card(c, x, y, 170f, 54f, 14f)
        ui.txt(c, label, x + 12f, y + 20f, 10f, Pal.muted)
        ui.txt(c, value, x + 12f, y + 42f, 17f, Pal.text)
    }
}
