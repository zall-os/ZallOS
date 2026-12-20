package dev.zall.os

import android.content.Context
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * ZallArquivos: navegar nas pastas, copiar, mover, apagar e criar pastas.
 * "Acessar pelo PC": um servidorzinho só na rede Wi‑Fi de casa, ligado só enquanto você quer,
 * com um código secreto no endereço. Pelo navegador do PC dá para ver as pastas, baixar e enviar jogos.
 */
object Files {
    data class Root(val name: String, val dir: File)

    fun roots(ctx: Context): List<Root> {
        val vols = ctx.getExternalFilesDirs(null).filterNotNull().map { File(it.absolutePath.substringBefore("/Android/")) }.distinctBy { it.absolutePath }
        return listOf(Root("Pasta do ZallOS", Catalog.userDir())) +
            vols.map { Root(if (it.absolutePath.startsWith("/storage/emulated/")) "Aparelho" else "Cartão SD", it) }
    }

    fun list(d: File): List<File> = (d.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
        .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))

    fun size(b: Long): String = when {
        b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
        b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
        b >= 1024 -> "${b / 1024} KB"
        else -> "$b B"
    }

    /** dentro de algum armazenamento do console (nada de pastas do sistema) */
    fun allowed(ctx: Context, f: File): Boolean {
        val p = runCatching { f.canonicalPath }.getOrNull() ?: return false
        return roots(ctx).any { r -> val rp = r.dir.canonicalPath; p == rp || p.startsWith("$rp/") }
    }

    /** copia (ou move) arquivo ou pasta para [to]; não sobrescreve: põe " (2)" no nome */
    fun paste(src: File, toDir: File, move: Boolean): File {
        var dst = File(toDir, src.name); var n = 2
        while (dst.exists()) { dst = File(toDir, src.nameWithoutExtension + " ($n)" + (if (src.isFile && src.extension.isNotEmpty()) "." + src.extension else "")); n++ }
        if (move && src.renameTo(dst)) return dst
        if (src.isDirectory) src.copyRecursively(dst) else src.copyTo(dst)
        if (move) src.deleteRecursively()
        return dst
    }

    // ---------- acesso pelo PC ----------
    @Volatile var server: ServerSocket? = null
    @Volatile var token = ""
    @Volatile var lastEvent = ""
    /** tentativas com código errado: depois de 10, desliga sozinho (alguém pode estar chutando o código) */
    @Volatile private var bad = 0
    var onEvent: (() -> Unit)? = null

    fun ip(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    fun url(): String? = ip()?.let { "http://$it:${server?.localPort ?: 8080}/$token/" }
    val running get() = server != null

    fun start(ctx: Context) {
        if (server != null) return
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"; val rnd = java.security.SecureRandom()
        token = (1..8).map { chars[rnd.nextInt(chars.length)] }.joinToString(""); bad = 0
        val s = runCatching { ServerSocket(8080) }.getOrElse { ServerSocket(0) }
        server = s
        Thread {
            while (server === s) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                Thread { runCatching { c.use { handle(ctx.applicationContext, it) } } }.start()
            }
        }.start()
    }

    fun stop() { val s = server; server = null; runCatching { s?.close() } }

    private fun handle(ctx: Context, c: Socket) {
        c.soTimeout = 60_000
        // só aceita quem está na mesma rede (endereço local)
        if (!c.inetAddress.isSiteLocalAddress && !c.inetAddress.isLoopbackAddress) return
        val inp = java.io.BufferedInputStream(c.getInputStream()); val out = c.getOutputStream()
        fun line(): String { val sb = StringBuilder(); while (true) { val b = inp.read(); if (b < 0 || b == '\n'.code) break; if (b != '\r'.code) sb.append(b.toChar()) }; return sb.toString() }
        val req = line().split(" "); if (req.size < 2) return
        val method = req[0]; val target = req[1]
        val headers = HashMap<String, String>()
        while (true) { val h = line(); if (h.isEmpty()) break; val i = h.indexOf(':'); if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim() }
        fun send(code: Int, type: String, body: ByteArray) {
            out.write("HTTP/1.1 $code OK\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n".toByteArray()); out.write(body); out.flush()
        }
        val path = target.substringBefore('?'); val query = target.substringAfter('?', "")
        if (!path.startsWith("/$token/") && path != "/$token") {
            if (path != "/favicon.ico" && ++bad >= 10) { stop(); lastEvent = "Acesso pelo PC desligado: muitas tentativas com código errado"; onEvent?.invoke() }
            send(403, "text/plain; charset=utf-8", "Código errado. Veja o endereço na tela de cima do console.".toByteArray()); return }
        val rel = URLDecoder.decode(path.removePrefix("/$token").trimStart('/'), "UTF-8")
        val rootsL = roots(ctx)
        // "/" = lista de armazenamentos; "<n>/caminho" = dentro do armazenamento n
        if (rel.isEmpty()) { send(200, "text/html; charset=utf-8", page("ZallOS", rootsL.mapIndexed { i, r -> Triple(r.name, "$i/", true) }, null).toByteArray()); return }
        val ri = rel.substringBefore('/').toIntOrNull() ?: run { send(404, "text/plain", "?".toByteArray()); return }
        val root = rootsL.getOrNull(ri)?.dir ?: run { send(404, "text/plain", "?".toByteArray()); return }
        val f = File(root, rel.substringAfter('/', ""))
        if (!allowed(ctx, f)) { send(403, "text/plain", "fora das pastas do console".toByteArray()); return }
        val params = query.split('&').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { URLDecoder.decode(p.substring(0, it), "UTF-8") to URLDecoder.decode(p.substring(it + 1), "UTF-8") } }.toMap()
        when {
            method == "PUT" && f.isDirectory -> {
                val name = params["name"]?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() && it != ".." && it != "." } ?: run { send(400, "text/plain", "nome".toByteArray()); return }
                var len = headers["content-length"]?.toLongOrNull() ?: run { send(411, "text/plain", "tamanho".toByteArray()); return }
                // nunca substitui: se já existe, guarda como "nome (2).ext"
                var dst = File(f, name); var k = 2
                while (dst.exists()) { dst = File(f, name.substringBeforeLast('.', name) + " ($k)" + (if ('.' in name) "." + name.substringAfterLast('.') else "")); k++ }
                val tmp = File(f, ".$name.part")
                tmp.outputStream().buffered(1 shl 16).use { o -> val buf = ByteArray(1 shl 16)
                    while (len > 0) { val n = inp.read(buf, 0, minOf(buf.size.toLong(), len).toInt()); if (n < 0) break; o.write(buf, 0, n); len -= n } }
                if (len != 0L) { tmp.delete(); send(400, "text/plain", "envio incompleto".toByteArray()); return }
                tmp.renameTo(dst)
                lastEvent = "Recebido do PC: ${dst.name}"; onEvent?.invoke()
                send(200, "text/plain", "ok".toByteArray())
            }
            method == "POST" && f.isDirectory && params["mkdir"] != null -> {
                val n = params["mkdir"]!!.substringAfterLast('/').takeIf { it.isNotBlank() && it != ".." }
                if (n != null) File(f, n).mkdirs(); send(200, "text/plain", "ok".toByteArray())
            }
            f.isDirectory -> {
                val base = "/$token/$rel".trimEnd('/') + "/"
                val items = list(f).map { Triple(it.name + (if (it.isDirectory) "/" else ""), base + enc(it.name) + (if (it.isDirectory) "/" else ""), it.isDirectory) to it }
                send(200, "text/html; charset=utf-8", page(rootsL[ri].name + "/" + rel.substringAfter('/', ""), items.map { it.first }, items.associate { it.first.second to size(it.second.length()) }, true).toByteArray())
            }
            f.isFile -> {
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${f.length()}\r\n" +
                    "Content-Disposition: attachment; filename=\"${f.name.replace("\"", "")}\"\r\nConnection: close\r\n\r\n").toByteArray())
                f.inputStream().use { it.copyTo(out, 1 shl 16) }; out.flush()
            }
            else -> send(404, "text/plain", "não encontrado".toByteArray())
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun page(title: String, items: List<Triple<String, String, Boolean>>, sizes: Map<String, String>?, canUpload: Boolean = false): String = """<!doctype html><html lang="${if (Tr.en) "en" else "pt-BR"}"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>ZallOS · ${esc(title)}</title><style>
body{margin:0;font:15px system-ui,sans-serif;background:#15171c;color:#eef0f4}
header{padding:18px 22px;background:#1f232b;display:flex;gap:12px;align-items:center;flex-wrap:wrap}
h1{font-size:18px;margin:0;flex:1}a{color:inherit;text-decoration:none}
.btn{background:#7b5cff;color:#fff;border:0;border-radius:10px;padding:9px 14px;font-weight:700;cursor:pointer}
ul{list-style:none;margin:0;padding:10px 14px}li a{display:flex;justify-content:space-between;padding:11px 12px;border-radius:10px}
li a:hover{background:#262b35}.d{font-weight:700}.s{color:#8a90a0;font-size:13px}
#drop{margin:12px 14px;border:2px dashed #3a4050;border-radius:14px;padding:22px;text-align:center;color:#8a90a0}
#drop.on{border-color:#7b5cff;color:#fff}#st{padding:0 22px;color:#3ecf8e}
</style></head><body><header><a class="btn" href="../">↑</a><h1>${esc(title)}</h1>
${if (canUpload) """<button class="btn" onclick="nf()">${Tr.t("Nova pasta")}</button><label class="btn">${Tr.t("Enviar arquivos")}<input id="f" type="file" multiple hidden></label>""" else ""}</header>
${if (canUpload) """<div id="drop">${Tr.t("Arraste jogos e arquivos aqui para mandar para o console")}</div><p id="st"></p>""" else ""}
<ul>${items.joinToString("") { (n, h, d) -> """<li><a href="${esc(h)}"${if (d) "" else " download"}><span class="${if (d) "d" else ""}">${if (d) "📁 " else ""}${esc(n)}</span><span class="s">${if (d) "" else sizes?.get(h) ?: ""}</span></a></li>""" }}</ul>
<script>
const st=document.getElementById('st');
async function up(files){for(const f of files){st.textContent='${Tr.t("Enviando ")}'+f.name+'…';
 const r=await fetch('?name='+encodeURIComponent(f.name),{method:'PUT',body:f});st.textContent=r.ok?'✓ '+f.name+'${Tr.t(" enviado")}':'${Tr.t("Erro ao enviar ")}'+f.name}
 setTimeout(()=>location.reload(),600)}
const fi=document.getElementById('f');if(fi)fi.onchange=()=>up(fi.files);
const d=document.getElementById('drop');if(d){d.ondragover=e=>{e.preventDefault();d.classList.add('on')};d.ondragleave=()=>d.classList.remove('on');
 d.ondrop=e=>{e.preventDefault();d.classList.remove('on');up(e.dataTransfer.files)}}
async function nf(){const n=prompt('${Tr.t("Nome da pasta")}');if(n){await fetch('?mkdir='+encodeURIComponent(n),{method:'POST'});location.reload()}}
</script></body></html>"""
}
