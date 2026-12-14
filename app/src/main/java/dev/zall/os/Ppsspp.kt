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
            "SustainedPerformanceMode" to "True",   // CPU estável, sem picos que engasgam
        ),
        "CPU" to linkedMapOf(
            "CPUCore" to "1",                       // JIT
            "FastMemoryAccess" to "True",
            "IOTimingMethod" to "0",
        ),
        "Graphics" to linkedMapOf(
            "GraphicsBackend" to "3 (VULKAN)",
            "InternalResolution" to "2",            // 960×544, reduzido para 640×480: mais nítido que 1× e ainda leve
            "FrameSkip" to "1",                     // só pula quadro quando atrasar (sem engasgo)
            "AutoFrameSkip" to "True",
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
            "SkipBufferEffects" to "False",
            "ShowFPSCounter" to "0",
            "DisplayStretch" to "False",
            "DisplayIntegerScale" to "False",
            "DisplayAspectRatio" to "0.770000",
            "DisplayScale" to "1.000000",
            "DisplayOffsetX" to "0.500000",
            "DisplayOffsetY" to "0.500000",
        ),
        // tela cheia na 4:3 do RG DS: estica de leve (proporção 1,41 em vez de 1,76) e aproxima 6% — sem faixas pretas, quase sem corte
        "DisplayLayout.Landscape" to linkedMapOf(
            "DisplayStretch" to "False",
            "DisplayIntegerScale" to "False",
            "DisplayAspectRatio" to "0.770000",
            "DisplayScale" to "1.000000",
            "DisplayOffsetX" to "0.500000",
            "DisplayOffsetY" to "0.500000",
        ),
        // sem botões de toque por cima do jogo (o RG DS tem controle)
        "Control" to linkedMapOf("ShowTouchControls" to "False"),
        "TouchControls.Landscape" to linkedMapOf("ShowTouchControls" to "False"),
        "Sound" to linkedMapOf(
            "AudioLatency" to "1",
        ),
    )

    /** lugares onde o PPSSPP costuma guardar a configuração (pasta PSP escolhida no primeiro uso) */
    private fun candidates(): List<File> =
        // memória interna e cada cartão (/storage/XXXX-XXXX)
        (listOf(Environment.getExternalStorageDirectory()) + (File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" && it.canRead() } ?: emptyList()))
            .flatMap { candidatesIn(it) }

    private fun candidatesIn(sd: File): List<File> {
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
        runCatching { controls(File(f.parentFile, "controls.ini")) }
        return "PPSSPP otimizado para o RG DS ✓ (feche o PPSSPP antes, se estava aberto)"
    }

    /**
     * Botões no padrão Nintendo pelo nome: A = ○, B = ×, X = △, Y = □ (o RG DS manda A=96, B=97, X=99, Y=100).
     * O PPSSPP apaga o padrão de todo botão quando existe [ControlMapping], então sem arquivo escrevemos o mapa inteiro.
     */
    private val FACE = linkedMapOf("Circle" to 96, "Cross" to 97, "Triangle" to 99, "Square" to 100)
    private fun pad(vararg codes: Int) = codes.joinToString(",") { "10-$it,1-$it" }
    private fun controls(f: File) {
        val full = linkedMapOf(
            "Up" to pad(19), "Down" to pad(20), "Left" to pad(21), "Right" to pad(22),
            "Circle" to pad(96), "Cross" to pad(97), "Triangle" to pad(99), "Square" to pad(100),
            "Start" to pad(108), "Select" to pad(109), "L" to pad(102), "R" to pad(103),
            "An.Up" to "10-4003", "An.Down" to "10-4002", "An.Left" to "10-4001", "An.Right" to "10-4000",
        )
        if (!f.isFile || f.readLines().none { it.trim() == "[ControlMapping]" }) {
            f.writeText("[ControlMapping]\n" + full.entries.joinToString("\n") { "${it.key} = ${it.value}" } + "\n"); return
        }
        val bak = File(f.path + ".zallos-bak"); if (!bak.exists()) f.copyTo(bak)
        f.writeText(f.readLines().joinToString("\n") { l ->
            val k = l.substringBefore('=').trim()
            FACE[k]?.let { "$k = ${pad(it)}" } ?: l
        } + "\n")
    }
}
