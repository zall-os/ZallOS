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
                f.writeText("input_libretro_device_p1 = \"1\"\ninput_remap_port_p1 = \"0\"\n" +
                    "input_player1_btn_a = \"0\"\ninput_player1_btn_b = \"8\"\ninput_player1_btn_x = \"1\"\ninput_player1_btn_y = \"9\"\n")
            } else f.delete()
        }
    }

    /** escreve as chaves do ZallOS e devolve o caminho para o CONFIGFILE */
    fun prepare(store: Store): String? = runCatching {
        val f = file(); f.parentFile?.mkdirs()
        val want = linkedMapOf(
            "network_cmd_enable" to "true", "network_cmd_port" to "55355",   // botões Salvar/Carregar/Fechar da tela de baixo
            "savestate_thumbnail_enable" to "true",                           // fotinho de cada slot
            "config_save_on_exit" to "true",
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
}
