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
        if (app.mode == App.Mode.BOOT) {
            Anim.bootTop(ui, c, width, height, now - app.bootAt)
            // "Bem-vindo, Zaluna!" embaixo do logo
            if (app.store.profileName.isNotEmpty() && now - app.bootAt > 1100)
                ui.txt(c, app.welcome(), 320f, 340f, 22f, Pal.ink, align = android.graphics.Paint.Align.CENTER)
            postInvalidateDelayed(16); return
        }
        if (app.mode == App.Mode.LAUNCH) { app.launching?.let { Anim.cart(ui, c, context, it, width, height, now - app.launchAt) }; postInvalidateDelayed(16); return }
        // com jogo selecionado e arte disponível: fundo com a arte do jogo, sem o quadriculado
        val bg = if (app.mode == App.Mode.LIST || app.mode == App.Mode.MEDIA) app.game()?.takeIf { it.pkg == null }?.let { Art.backdrop(it) } else null
        if (bg != null) {
            c.drawColor(Pal.bg)
            ui.bitmap(c, bg, 0f, 0f, 640f, height / ui.u, cover = true)
            ui.fill.color = if (Pal.dark) 0xB31B1F27.toInt() else 0xA6EEF1F5.toInt()   // véu para o texto continuar legível
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ui.fill)
        } else ui.background(c, width, height)
        when (app.mode) {
            App.Mode.SETUP -> app.stepInfo().let { st ->
                bannerOf(c, st.title, "passo ${app.step + 1} de ${app.steps.size}", st.color, st.art)
                ui.txt(c, st.text, 26f, 268f, 16f, Pal.text, maxW = 590f, bold = false)
                app.steps.indices.forEach { i -> ui.round(c, 26f + i * 26f, 300f, 20f, 8f, 4f, if (i <= app.step) st.color else Pal.track) }
            }
            App.Mode.PLAY, App.Mode.LAUNCH, App.Mode.BOOT -> {}
            App.Mode.LIST, App.Mode.MEDIA -> app.game()?.let { game(c, it) } ?: banner(c)
            App.Mode.EMUS -> bannerOf(c, "Emuladores", "Baixados do GitHub e dos sites oficiais", 0xFF6B7585.toInt(), "opt")
            App.Mode.OPTIONS -> bannerOf(c, "Opções", "Emuladores · Contas · Capas · Sons", 0xFF6B7585.toInt(), "opt")
            App.Mode.HOME -> banner(c)
        }
        // listras do banner andam devagar (bem leve: 1 quadro a cada 80 ms só na tela inicial)
        if (app.mode == App.Mode.HOME || app.mode == App.Mode.SETUP) { phase += 0.35f; postInvalidateDelayed(80) } // bem devagar
    }

    private fun banner(c: Canvas) {
        val t = app.tile() ?: return
        val count = if (t.id == "opt") "" else "${app.list(t.id).size} jogos" +
            (Catalog.sys(t.id)?.let { s -> Launcher.emuFor(app.store, s)?.let { " · ${it.name}" } } ?: "")
        bannerOf(c, t.name, count, t.color, t.id)
        // recentes
        ui.txt(c, "JOGADOS RECENTEMENTE", 22f, 258f, 12f, Pal.muted)
        app.list("rec").take(3).forEachIndexed { i, g ->
            val x = 22f + i * 204f
            ui.card(c, x, 270f, 192f, 68f, 16f)
            thumb(c, g, x + 10f, 280f, 48f)
            ui.txt(c, g.title, x + 68f, 300f, 13f, Pal.text, maxW = 116f)
            ui.txt(c, Catalog.sys(g.sys)?.short ?: "", x + 68f, 318f, 11f, Pal.muted, bold = false)
        }
    }

    private fun bannerOf(c: Canvas, title: String, sub: String, color: Int, art: String) {
        ui.round(c, 0f, 0f, 640f, 230f, 0f, color)
        ui.stripes(c, 0f, 0f, 640f, 230f, 0f, phase)
        Art.system(context, art)?.let { ui.fit(c, it, 436f, 36f, 190f, 190f) }
        ui.txt(c, title, 26f, 190f, 46f, Color.WHITE, maxW = 410f)
        ui.txt(c, sub, 26f, 214f, 15f, 0xEEFFFFFF.toInt(), maxW = 410f)
    }

    private fun thumb(c: Canvas, g: Game, x: Float, y: Float, size: Float) {
        val b = if (g.pkg != null) Art.appIcon(context, g.pkg) else Art.media(g, Scraper.Kind.COVER, (size * ui.u).toInt().coerceAtLeast(64))
        if (b != null) ui.bitmap(c, b, x, y, size, size, size * .12f, cover = true)
        else ui.generatedCover(c, g, Catalog.sys(g.sys)?.color ?: Pal.accent, x, y, size)
    }

    private fun game(c: Canvas, g: Game) {
        val s = Catalog.sys(g.sys)
        // fundo: imagem do jogo bem apagada
        thumb(c, g, 24f, 54f, 220f)
        val x = 266f
        val logo = if (g.pkg == null) Art.media(g, Scraper.Kind.LOGO, 400) else null
        var y: Float
        if (logo != null) { ui.fit(c, logo, x, 50f, 350f, 74f); y = 140f }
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
        // conquistas (RetroAchievements entra na próxima etapa)
        ui.card(c, x, y, 352f, 64f, 16f)
        ui.txt(c, "🏆 Conquistas", x + 12f, y + 24f, 15f, Pal.text)
        ui.txt(c, if (g.pkg != null) "Jogo Android: ficam dentro do próprio jogo." else "RetroAchievements chega na próxima versão.", x + 12f, y + 46f, 12f, Pal.muted, maxW = 330f, bold = false)
        if (app.mode == App.Mode.MEDIA) ui.txt(c, "Escolhendo ${listOf("capa", "fundo", "logo")[app.mediaTab]}…", 134f, 300f, 12f, Pal.muted, align = android.graphics.Paint.Align.CENTER)
    }

    private fun stat(c: Canvas, x: Float, y: Float, label: String, value: String) {
        ui.card(c, x, y, 170f, 54f, 14f)
        ui.txt(c, label, x + 12f, y + 20f, 10f, Pal.muted)
        ui.txt(c, value, x + 12f, y + 42f, 17f, Pal.text)
    }
}
