package dev.zall.os

import android.os.Environment
import java.io.File

/**
 * Configuração do RetroArch mantida pelo ZallOS (/sdcard/ZallOS/retroarch/retroarch.cfg), passada no CONFIGFILE ao abrir o jogo.
 * Antes de cada jogo o ZallOS reescreve só as chaves abaixo; o resto (login do RetroAchievements, ajustes feitos no menu)
 * o próprio RetroArch guarda no mesmo arquivo ao sair.
 */
object RaConfig {
    fun file(): File = File(Environment.getExternalStorageDirectory(), "ZallOS/retroarch/retroarch.cfg")

    /** nome de cada núcleo como o RetroArch usa na pasta de remapeamento */
    private val CORES = listOf("FinalBurn Neo", "FCEUmm", "Gambatte", "Genesis Plus GX", "gpSP", "MAME 2003-Plus", "melonDS DS", "Mesen", "mGBA",
        "Mupen64Plus-Next", "ParaLLEl N64", "PCSX-ReARMed", "PicoDrive", "PPSSPP", "SameBoy", "Snes9x", "Snes9x 2010", "SwanStation", "Beetle PSX", "Beetle PSX HW")

    private fun remapDir() = File(file().parentFile, "remaps")

    /**
     * Padrão Nintendo sem perder direcional e analógicos: o perfil automático do controle continua ligado
     * (ele mapeia D‑pad e sticks), e cada núcleo ganha um remapeamento que troca A↔B e X↔Y dentro do jogo.
     * O menu do RetroArch troca OK/Cancelar.
     */
    private fun remaps(nintendo: Boolean) {
        val dir = remapDir()
        for (core in CORES) {
            val f = File(File(dir, core), "$core.rmp")
            if (nintendo) { f.parentFile?.mkdirs()
                // N64: o núcleo usa B do RetroPad como A do N64, Y como B, X como C-cima e A como C-baixo.
                // Pelo nome: A → A, B → B, X → C-cima, Y → C-baixo
                val n64 = core == "Mupen64Plus-Next" || core == "ParaLLEl N64"
                val m = if (n64) listOf("a" to 1, "b" to 0, "x" to 8, "y" to 9) else listOf("a" to 0, "b" to 8, "x" to 1, "y" to 9)
                f.writeText("input_libretro_device_p1 = \"1\"\ninput_remap_port_p1 = \"0\"\n" +
                    m.joinToString("") { (k, v) -> "input_player1_btn_$k = \"$v\"\n" })
            } else f.delete()
        }
    }

    /** escreve as chaves do ZallOS e devolve o caminho para o CONFIGFILE */
    fun prepare(store: Store): String? = runCatching {
        val f = file(); f.parentFile?.mkdirs()
        val want = linkedMapOf(
            "network_cmd_enable" to "true", "network_cmd_port" to "55355",   // botões Salvar/Carregar/Fechar da tela de baixo
            "savestate_thumbnail_enable" to "true",                           // fotinho de cada slot
            "config_save_on_exit" to "false",   // o ZallOS cuida da configuração; gravar ao sair + forçar parada podia corromper o arquivo
            "cheevos_enable" to if (store.raUser.isNotEmpty()) "true" else "false",
            "cheevos_hardcore_mode_enable" to "false",
        )
        if (store.raUser.isNotEmpty()) want["cheevos_username"] = store.raUser
        // entra sozinho com o token (sem senha no arquivo)
        if (store.raToken.isNotEmpty()) { want["cheevos_token"] = store.raToken; want["cheevos_password"] = "" }
        // fechar pela tela de baixo: sai na hora, sem pedir confirmação
        want["quit_press_twice"] = "false"; want["confirm_quit"] = "false"; want["quit_on_close_content"] = "1"
        // volta o perfil automático do controle (direcional e analógicos) e troca A/B, X/Y por remapeamento
        want["input_autodetect_enable"] = "true"
        want["input_remapping_directory"] = remapDir().path
        want["auto_remaps_enable"] = "true"; want["remap_save_on_exit"] = "false"
        want["menu_swap_ok_cancel_buttons"] = if (store.raNintendo) "true" else "false"
        want["input_menu_toggle_gamepad_combo"] = "2"
        remaps(store.raNintendo)
        // GBA: moldura do ZallOS nas faixas de cima e de baixo (configuração só dos núcleos de GBA)
        want["rgui_config_directory"] = File(f.parentFile, "config").path
        want["auto_overrides_enable"] = "true"
        runCatching { gbaFrame(f.parentFile!!) }
        // N64 mais leve no RG DS (Mupen64Plus-Next): resolução nativa da tela, recompilador e renderizador em outra thread
        want["global_core_options"] = "true"
        val opt = File(f.parentFile, "retroarch-core-options.cfg"); want["core_options_path"] = opt.path
        merge(opt, mapOf("mupen64plus-rdp-plugin" to "gliden64", "mupen64plus-43screensize" to "640x480", "mupen64plus-cpucore" to "dynamic_recompiler",
            "mupen64plus-ThreadedRenderer" to "True", "mupen64plus-MultiSampling" to "0", "mupen64plus-txFilterMode" to "None"))
        val lines = (if (f.isFile) f.readLines() else emptyList()).filterNot { l ->
            // apaga os botões fixos que a 0.7.2 escreveu (eles anulavam o perfil automático: direcional e analógicos mortos)
            val k = l.substringBefore('=').trim()
            k.startsWith("input_player") && (k.endsWith("_btn") || k.endsWith("_axis") || k.endsWith("_analog_dpad_mode"))
        }.toMutableList()
        val seen = HashSet<String>()
        for (i in lines.indices) {
            val k = lines[i].substringBefore('=').trim()
            want[k]?.let { v -> lines[i] = "$k = \"$v\""; seen += k }
        }
        want.filterKeys { it !in seen }.forEach { (k, v) -> lines += "$k = \"$v\"" }
        f.writeText(lines.joinToString("\n") + "\n")
        f.path
    }.getOrNull()

    /** grava chaves num arquivo no formato do RetroArch, mantendo as outras */
    private fun merge(f: File, want: Map<String, String>) {
        val lines = if (f.isFile) f.readLines().toMutableList() else mutableListOf()
        val seen = HashSet<String>()
        for (i in lines.indices) { val k = lines[i].substringBefore('=').trim(); want[k]?.let { v -> lines[i] = "$k = \"$v\""; seen += k } }
        want.filterKeys { it !in seen }.forEach { (k, v) -> lines += "$k = \"$v\"" }
        f.writeText(lines.joinToString("\n") + "\n")
    }

    /** desenha a moldura (640×480, com o miolo 3:2 transparente) e liga ela nos núcleos de GBA */
    private fun gbaFrame(base: File) {
        val dir = File(base, "overlays").apply { mkdirs() }
        val png = File(dir, "zallos-gba-v1.png")
        if (!png.isFile) {
            val w = 640; val h = 480; val gh = 427; val top = (h - gh) / 2   // 26 px em cima e embaixo
            val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            fun band(y0: Float, y1: Float, down: Boolean) {
                p.shader = android.graphics.LinearGradient(0f, y0, 0f, y1, if (down) 0xFF2A2350.toInt() else 0xFF141128.toInt(),
                    if (down) 0xFF141128.toInt() else 0xFF2A2350.toInt(), android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, y0, w.toFloat(), y1, p); p.shader = null
                // listras diagonais bem suaves
                p.color = 0x12FFFFFF; p.strokeWidth = 6f
                var x = -40f; while (x < w + 40) { c.drawLine(x, y1, x + (y1 - y0), y0, p); x += 22f }
            }
            band(0f, top.toFloat(), false); band((top + gh).toFloat(), h.toFloat(), true)
            // fio roxo encostado na imagem do jogo
            p.color = 0xFF7B5CFF.toInt(); p.strokeWidth = 2f
            c.drawLine(0f, top - 1f, w.toFloat(), top - 1f, p); c.drawLine(0f, (top + gh) + 1f, w.toFloat(), (top + gh) + 1f, p)
            // marca "ZallOS" embaixo à esquerda e três pontinhos à direita
            p.textSize = 15f; p.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            val by = h - 8f
            p.color = 0xFF7B5CFF.toInt(); c.drawText("Zall", 14f, by, p)
            val zw = p.measureText("Zall"); p.color = 0xFFFFFFFF.toInt(); c.drawText("OS", 14f + zw, by, p)
            val dots = intArrayOf(0xFFFA5C5C.toInt(), 0xFF21A35E.toInt(), 0xFF3B82F6.toInt())
            for (i in dots.indices) { p.color = dots[i]; c.drawCircle(w - 18f - i * 14f, h - 13f, 4f, p) }
            png.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
        val ov = File(dir, "zallos-gba.cfg")
        ov.writeText("overlays = 1\noverlay0_overlay = \"${png.name}\"\noverlay0_full_screen = true\noverlay0_normalized = true\noverlay0_descs = 0\n")
        for (core in listOf("mGBA", "gpSP", "VBA-M", "VBA Next")) {
            val o = File(File(File(base, "config"), core), "$core.cfg"); o.parentFile?.mkdirs()
            merge(o, mapOf("input_overlay_enable" to "true", "input_overlay" to ov.path, "input_overlay_opacity" to "1.000000",
                "input_overlay_hide_in_menu" to "true", "input_overlay_show_inputs" to "0", "input_overlay_auto_scale" to "false",
                "video_scale_integer" to "false"))
        }
    }
}
