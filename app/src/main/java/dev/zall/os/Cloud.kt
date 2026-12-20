package dev.zall.os

import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Saves na nuvem sem conta nem chave: junta as pastas de save num .zip e grava num arquivo que a pessoa escolheu
 * pelo seletor do Android (ex.: Google Drive). O ZallOS nunca vê a senha do Google: quem envia é o app do Drive.
 */
object Cloud {
    /** pastas de save conhecidas (relativas ao armazenamento interno); só entram as que existem */
    val DIRS = listOf(
        "RetroArch/saves", "RetroArch/states",
        "PSP/SAVEDATA", "PSP/PPSSPP_STATE",
        "duckstation/memcards", "duckstation/saves", "duckstation/savestates",
        "DraStic/backup", "DraStic/savestates",
        "3DS/sdmc/Nintendo 3DS", "3DS/states",
        "mupen64plus/saves", "yabause/backup", "yabause/states",
        "StardewValley/desktop/Saves",
        "ZallOS/Saves",
    )
    private const val MAX_FILE = 64L * 1024 * 1024

    @Volatile var busy = false; private set

    private fun root() = Environment.getExternalStorageDirectory()

    fun present(): List<String> = DIRS.filter { File(root(), it).isDirectory }

    /** grava todos os saves em [out] como zip; devolve quantos arquivos */
    private fun zipTo(out: java.io.OutputStream): Int {
        var n = 0
        ZipOutputStream(out.buffered()).use { z ->
            z.putNextEntry(ZipEntry("LEIA-ME.txt"))
            z.write(("Backup de saves do ZallOS (${java.text.SimpleDateFormat("dd/MM/yyyy HH:mm").format(java.util.Date())}).\n" +
                "Para voltar: ZallOS › Opções › Saves › Restaurar.\n").toByteArray())
            z.closeEntry()
            for (d in present()) {
                File(root(), d).walkTopDown().maxDepth(8).filter { it.isFile && it.length() <= MAX_FILE }.forEach { f ->
                    val rel = f.relativeTo(root()).invariantSeparatorsPath
                    z.putNextEntry(ZipEntry("saves/$rel").apply { time = f.lastModified() })
                    f.inputStream().use { it.copyTo(z) }
                    z.closeEntry(); n++
                }
            }
        }
        return n
    }

    // ---------- Google Drive (Entrar com Google; escopo drive.file: o ZallOS só vê o arquivo que ele criou) ----------
    private const val NAME = "zallos-saves.zip"
    private fun api(method: String, url: String, token: String, type: String? = null, body: File? = null, json: String? = null): Pair<Int, ByteArray> {
        val c = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") setRequestProperty("X-HTTP-Method-Override", "PATCH")
            connectTimeout = 15_000; readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            when {
                body != null -> { c.doOutput = true; c.setRequestProperty("Content-Type", type ?: "application/zip"); c.setFixedLengthStreamingMode(body.length())
                    c.outputStream.use { o -> body.inputStream().use { it.copyTo(o) } } }
                json != null -> { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json; charset=UTF-8"); c.outputStream.use { it.write(json.toByteArray()) } }
            }
            val code = c.responseCode
            val b = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            return code to b
        } finally { c.disconnect() }
    }
    private fun findId(token: String): String? {
        val q = java.net.URLEncoder.encode("name='$NAME' and trashed=false", "UTF-8")
        val (code, b) = api("GET", "https://www.googleapis.com/drive/v3/files?q=$q&orderBy=modifiedTime%20desc&fields=files(id)&pageSize=1", token)
        if (code == 401) throw SecurityException("login")
        return org.json.JSONObject(b.decodeToString()).optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotEmpty() }
    }

    /** junta os saves e manda para o Google Drive da pessoa */
    fun driveBackup(ctx: Context, store: Store, token: String, quiet: Boolean = false, done: (String?) -> Unit) {
        if (busy) return done(if (quiet) null else "Já está salvando…")
        busy = true
        Thread {
            val tmp = File(ctx.cacheDir, NAME)
            val msg = runCatching {
                val n = tmp.outputStream().use { zipTo(it) }
                var id = store.driveFileId.ifEmpty { null } ?: findId(token)
                if (id == null) {
                    val (code, b) = api("POST", "https://www.googleapis.com/drive/v3/files?fields=id", token, json = """{"name":"$NAME","mimeType":"application/zip","description":"Saves do ZallOS"}""")
                    if (code == 401) throw SecurityException("login"); if (code >= 300) error("Drive respondeu $code")
                    id = org.json.JSONObject(b.decodeToString()).getString("id")
                }
                var (code, _) = api("PATCH", "https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media", token, body = tmp)
                if (code == 404) {   // o arquivo foi apagado no Drive: cria outro
                    store.driveFileId = ""; val (c2, b2) = api("POST", "https://www.googleapis.com/drive/v3/files?fields=id", token, json = """{"name":"$NAME","mimeType":"application/zip"}""")
                    if (c2 >= 300) error("Drive respondeu $c2"); id = org.json.JSONObject(b2.decodeToString()).getString("id")
                    code = api("PATCH", "https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media", token, body = tmp).first
                }
                if (code == 401) throw SecurityException("login"); if (code >= 300) error("Drive respondeu $code")
                store.driveFileId = id!!; store.cloudLast = System.currentTimeMillis()
                "Saves no Google Drive ✓ ($n arquivos)"
            }.getOrElse { if (it is SecurityException) "Entre de novo na conta Google (Opções › Conta)" else "Não deu para salvar no Drive: ${it.message ?: "sem internet?"}" }
            tmp.delete(); busy = false
            done(if (quiet && msg.endsWith(")")) null else msg)
        }.start()
    }

    /** baixa o último backup do Drive e restaura */
    fun driveRestore(ctx: Context, store: Store, token: String, done: (String) -> Unit) {
        if (busy) return done("Espere terminar o backup")
        Thread {
            val tmp = File(ctx.cacheDir, "restore.zip")
            val err = runCatching {
                val id = findId(token) ?: return@runCatching "Ainda não tem backup no seu Google Drive"
                val c = (java.net.URL("https://www.googleapis.com/drive/v3/files/$id?alt=media").openConnection() as java.net.HttpURLConnection)
                    .apply { setRequestProperty("Authorization", "Bearer $token"); connectTimeout = 15_000; readTimeout = 60_000 }
                if (c.responseCode != 200) error("Drive respondeu ${c.responseCode}")
                c.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }; c.disconnect(); null
            }.getOrElse { "Não deu para baixar do Drive: ${it.message ?: "sem internet?"}" }
            if (err != null) { tmp.delete(); done(err); return@Thread }
            restore(ctx, Uri.fromFile(tmp)) { m -> tmp.delete(); done(m) }
        }.start()
    }

    /**
     * volta os saves de um zip. Antes, guarda os saves atuais em ZallOS/Backups (para desfazer).
     * Só escreve dentro das pastas de save conhecidas.
     */
    fun restore(ctx: Context, from: Uri, done: (String) -> Unit) {
        if (busy) return done("Espere terminar o backup")
        busy = true
        Thread {
            val msg = runCatching {
                val bk = File(root(), "ZallOS/Backups").apply { mkdirs() }
                File(bk, "antes-de-restaurar-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm").format(java.util.Date()) + ".zip")
                    .outputStream().use { zipTo(it) }
                var n = 0
                val base = root().canonicalPath + File.separator
                ctx.contentResolver.openInputStream(from)?.use { ins ->
                    ZipInputStream(ins.buffered()).use { z ->
                        while (true) {
                            val e = z.nextEntry ?: break
                            if (e.isDirectory || !e.name.startsWith("saves/")) continue
                            val rel = e.name.removePrefix("saves/")
                            if (DIRS.none { rel.startsWith("$it/") }) continue
                            val f = File(root(), rel)
                            if (!f.canonicalPath.startsWith(base)) continue          // nada fora do armazenamento
                            f.parentFile?.mkdirs()
                            f.outputStream().use { o -> z.copyTo(o) }
                            if (e.time > 0) f.setLastModified(e.time)
                            n++
                        }
                    }
                } ?: error("não abriu o arquivo")
                if (n == 0) "Esse arquivo não tem saves do ZallOS" else "$n saves restaurados ✓ (os antigos ficaram em ZallOS/Backups)"
            }.getOrElse { "Não deu para restaurar: ${it.message ?: "erro"}" }
            busy = false
            done(msg)
        }.start()
    }
}
