package dev.zall.os

import android.os.Environment
import java.io.File

/**
 * Ajusta o PPSSPP para o RG DS: tela 640×480, desempenho antes de enfeite.
 * Só mexe nas chaves abaixo; o resto do ppsspp.ini (controles, conta RetroAchievements, pastas) fica como está.
 * Guarda uma cópia em ppsspp.ini.zallos-bak antes da primeira mudança.
 */
object Ppsspp {
    private val TUNE = linkedMapOf(
        "General" to linkedMapOf(
            "CheckForNewVersion" to "False",        // quem atualiza é o ZallOS
            "PauseWhenMinimized" to "True",
        ),
        "CPU" to linkedMapOf(
            "CPUCore" to "1",                       // JIT
            "FastMemoryAccess" to "True",
            "IOTimingMethod" to "0",
        ),
        "Graphics" to linkedMapOf(
            "GraphicsBackend" to "3 (VULKAN)",
            "InternalResolution" to "2",            // 960×544, reduzido para 640×480: mais nítido que 1× e ainda leve
            "FrameSkip" to "0",
            "AutoFrameSkip" to "False",
            "HardwareTransform" to "True",
            "SoftwareSkinning" to "True",
            "HardwareTessellation" to "False",
            "SplineBezierQuality" to "0",
            "TextureFiltering" to "1",
            "AnisotropyLevel" to "0",
            "MultiSampleLevel" to "0",
            "TexScalingLevel" to "1",
            "TexHardwareScaling" to "False",
            "VSync" to "True",
            "DisplayStretch" to "False",           // mantém 16:9 sem esticar
            "DisplayIntegerScale" to "False",
            "SkipBufferEffects" to "False",
            "ShowFPSCounter" to "0",
        ),
        "Sound" to linkedMapOf(
            "AudioLatency" to "1",
        ),
    )

    /** lugares onde o PPSSPP costuma guardar a configuração (pasta PSP escolhida no primeiro uso) */
    private fun candidates(): List<File> {
        val sd = Environment.getExternalStorageDirectory()
        return listOf("PSP", "ppsspp/PSP", "Roms/PSP", "Roms/psp", "Emulation/PSP")
            .map { File(sd, "$it/SYSTEM/ppsspp.ini") } +
            (sd.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" }
                ?.map { File(it, "PSP/SYSTEM/ppsspp.ini") } ?: emptyList())
    }

    fun find(): File? = candidates().firstOrNull { it.isFile }

    /** devolve a mensagem para mostrar */
    fun tune(): String {
        val f = find() ?: return "Abra o PPSSPP uma vez (e escolha a pasta PSP), depois volte aqui"
        val bak = File(f.path + ".zallos-bak"); if (!bak.exists()) f.copyTo(bak)
        val out = mutableListOf<String>(); var sec = ""; val done = mutableSetOf<String>()
        fun flush() { TUNE[sec]?.forEach { (k, v) -> if ("$sec/$k" !in done) { out += "$k = $v"; done += "$sec/$k" } } }
        for (line in f.readLines()) {
            val t = line.trim()
            if (t.startsWith("[") && t.endsWith("]")) {
                // antes de trocar de seção, completa as chaves que faltavam
                while (out.isNotEmpty() && out.last().isBlank()) out.removeAt(out.lastIndex)
                flush(); if (sec.isNotEmpty()) out += ""
                sec = t.substring(1, t.length - 1); out += line; continue
            }
            val k = t.substringBefore('=').trim()
            val v = TUNE[sec]?.get(k)
            if (v != null && '=' in t) { out += "$k = $v"; done += "$sec/$k" } else out += line
        }
        flush()
        for ((s, kv) in TUNE) if (kv.keys.any { "$s/$it" !in done }) { out += ""; out += "[$s]"; kv.forEach { (k, v) -> if ("$s/$k" !in done) out += "$k = $v" } }
        f.writeText(out.joinToString("\n") + "\n")
        return "PPSSPP otimizado para o RG DS ✓ (feche o PPSSPP antes, se estava aberto)"
    }
}
