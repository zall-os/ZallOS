package dev.zall.os

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Comandos de rede do RetroArch (UDP 55355, ligados pelo ZallOS na config: network_cmd_enable).
 * Usados pelos botões da tela de baixo enquanto o jogo roda na de cima.
 */
object RaCmd {
    private const val PORT = 55355

    fun send(cmd: String) = Thread {
        runCatching { DatagramSocket().use { s -> val b = cmd.toByteArray(); s.send(DatagramPacket(b, b.size, InetAddress.getLoopbackAddress(), PORT)) } }
    }.start()

    /** true se o RetroArch respondeu (jogo ainda aberto). Bloqueia até 600 ms: chamar fora da thread da tela. */
    fun alive(): Boolean = runCatching {
        DatagramSocket().use { s ->
            s.soTimeout = 600
            val b = "GET_STATUS".toByteArray()
            s.send(DatagramPacket(b, b.size, InetAddress.getLoopbackAddress(), PORT))
            val r = DatagramPacket(ByteArray(512), 512); s.receive(r)
            !String(r.data, 0, r.length).contains("CONTENTLESS")
        }
    }.getOrDefault(false)
}
