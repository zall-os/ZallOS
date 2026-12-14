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

    /** botões do controle do RG DS (códigos de tecla do Android) nas posições da Nintendo: A à direita, B embaixo */
    private fun buttons(nintendo: Boolean): Map<String, String> {
        // 96 BUTTON_A, 97 BUTTON_B, 99 BUTTON_X, 100 BUTTON_Y
        val (a, b, x, y) = if (nintendo) listOf("96", "97", "99", "100") else listOf("97", "96", "100", "99")
        return linkedMapOf(
            "input_autodetect_enable" to "false",          // usa os botões abaixo, não o perfil automático (que vinha no padrão Xbox)
            "input_player1_a_btn" to a, "input_player1_b_btn" to b, "input_player1_x_btn" to x, "input_player1_y_btn" to y,
            "input_player1_l_btn" to "102", "input_player1_r_btn" to "103", "input_player1_l2_btn" to "104", "input_player1_r2_btn" to "105",
            "input_player1_l3_btn" to "106", "input_player1_r3_btn" to "107",
            "input_player1_start_btn" to "108", "input_player1_select_btn" to "109",
            "input_player1_up_btn" to "19", "input_player1_down_btn" to "20", "input_player1_left_btn" to "21", "input_player1_right_btn" to "22",
            "input_player1_l_x_plus_axis" to "+0", "input_player1_l_x_minus_axis" to "-0", "input_player1_l_y_plus_axis" to "+1", "input_player1_l_y_minus_axis" to "-1",
            "input_player1_r_x_plus_axis" to "+2", "input_player1_r_x_minus_axis" to "-2", "input_player1_r_y_plus_axis" to "+3", "input_player1_r_y_minus_axis" to "-3",
            "input_player1_analog_dpad_mode" to "0",
            "input_menu_toggle_gamepad_combo" to "2",       // L3 + R3 abre o menu (e o botão Menu na tela de baixo)
            "menu_swap_ok_cancel_buttons" to if (nintendo) "true" else "false",
        )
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
        want.putAll(buttons(store.raNintendo))
        val lines = if (f.isFile) f.readLines().toMutableList() else mutableListOf()
        val seen = HashSet<String>()
        for (i in lines.indices) {
            val k = lines[i].substringBefore('=').trim()
            want[k]?.let { v -> lines[i] = "$k = \"$v\""; seen += k }
        }
        want.filterKeys { it !in seen }.forEach { (k, v) -> lines += "$k = \"$v\"" }
        f.writeText(lines.joinToString("\n") + "\n")
        f.path
    }.getOrNull()
}
