package dev.zall.os

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.Environment
import java.io.File

/**
 * ZallMusic: toca as suas músicas (MP3, M4A, OGG, FLAC…) das pastas Music, Download e ZallOS/Music.
 * Continua tocando enquanto você mexe no ZallOS ou no ZallWeb; pausa sozinho quando um jogo abre.
 */
object ZallMusic {
    data class Track(val path: String, val title: String, val artist: String, val album: String, val dur: Long)

    @Volatile var tracks: List<Track>? = null; private set
    @Volatile var scanning = false; private set
    var onUpdate: (() -> Unit)? = null

    private var mp: MediaPlayer? = null
    var cur = -1; private set
    var shuffle = false
    var repeatOne = false
    /** fila que está tocando (índices em [tracks]): todas, uma playlist ou um artista */
    var queue: List<Int> = emptyList(); private set

    // ---------- playlists: só a lista de caminhos, num arquivo privado do ZallOS ----------
    data class Playlist(val name: String, val paths: List<String>)
    private var plFile: File? = null
    fun init(ctx: android.content.Context) { if (plFile == null) plFile = File(ctx.filesDir, "playlists.json"); if (coverDir == null) coverDir = File(ctx.filesDir, "music_covers").apply { mkdirs() } }
    private var coverDir: File? = null
    /** buscar capa na internet quando a música não traz uma (Opções › Capas) */
    @Volatile var onlineCovers = true
    fun playlists(): List<Playlist> = runCatching {
        val o = org.json.JSONObject(plFile!!.readText())
        o.keys().asSequence().map { k -> val a = o.getJSONArray(k); Playlist(k, (0 until a.length()).map { a.getString(it) }) }.sortedBy { it.name.lowercase() }.toList()
    }.getOrDefault(emptyList())
    private fun savePl(l: List<Playlist>) { val o = org.json.JSONObject(); l.forEach { o.put(it.name, org.json.JSONArray(it.paths)) }; runCatching { plFile?.writeText(o.toString()) } }
    fun createPlaylist(name: String): Boolean { val n = name.trim().take(30); if (n.isEmpty() || playlists().any { it.name.equals(n, true) }) return false; savePl(playlists() + Playlist(n, emptyList())); return true }
    fun addTo(name: String, path: String) {
        val l = playlists().toMutableList(); val i = l.indexOfFirst { it.name.equals(name.trim(), true) }
        if (i < 0) l += Playlist(name.trim().take(30), listOf(path)) else if (path !in l[i].paths) l[i] = l[i].copy(paths = l[i].paths + path)
        savePl(l)
    }
    fun removeFrom(name: String, path: String) { savePl(playlists().map { if (it.name == name) it.copy(paths = it.paths - path) else it }) }
    fun deletePlaylist(name: String) { savePl(playlists().filter { it.name != name }) }
    fun playlistTracks(name: String): List<Int> { val ts = tracks ?: return emptyList(); val p = playlists().firstOrNull { it.name == name } ?: return emptyList()
        return p.paths.mapNotNull { path -> ts.indexOfFirst { it.path == path }.takeIf { it >= 0 } } }

    /** toca a música [i] dentro da fila [q] */
    fun playQueue(q: List<Int>, i: Int) { queue = q; play(i) }

    /** tem uma música carregada (tocando ou pausada): a música do menu fica quieta */
    val active get() = mp != null && cur >= 0
    val isPlaying get() = runCatching { mp?.isPlaying == true }.getOrDefault(false)
    val track get() = tracks?.getOrNull(cur)
    fun pos() = runCatching { mp?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
    fun dur() = runCatching { mp?.duration?.toLong()?.takeIf { it > 0 } }.getOrNull() ?: (track?.dur ?: 0L)

    private val EXT = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav")

    fun roots(): List<File> { val sd = Environment.getExternalStorageDirectory()
        return listOf(File(sd, "Music"), File(sd, "Download"), File(sd, "Audio"), File(sd, "ZallOS/Music")) }

    /** procura as músicas (uma vez; [force] procura de novo) */
    fun scan(force: Boolean = false) {
        if (scanning || (tracks != null && !force)) return
        scanning = true
        Thread {
            val out = ArrayList<Track>()
            val seen = HashSet<String>()
            fun walk(d: File, depth: Int) {
                if (depth > 5 || out.size >= 3000) return
                val fs = d.listFiles() ?: return
                for (f in fs) {
                    if (f.name.startsWith(".")) continue
                    if (f.isDirectory) { walk(f, depth + 1); continue }
                    if (f.extension.lowercase() !in EXT || f.length() < 30_000) continue
                    if (!seen.add(f.canonicalPath)) continue
                    out += meta(f)
                }
            }
            roots().forEach { if (it.isDirectory) walk(it, 0) }
            val playing = track?.path
            tracks = out.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.title.lowercase() }))
            if (playing != null) cur = tracks!!.indexOfFirst { it.path == playing }
            scanning = false
            onUpdate?.invoke()
        }.start()
    }

    private fun meta(f: File): Track {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            fun m(k: Int) = r.extractMetadata(k)?.trim()?.takeIf { it.isNotEmpty() }
            Track(f.path, m(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: f.nameWithoutExtension,
                m(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: m(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) ?: "Artista desconhecido",
                m(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: f.parentFile?.name ?: "",
                m(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L)
        } catch (_: Throwable) { Track(f.path, f.nameWithoutExtension, "Artista desconhecido", f.parentFile?.name ?: "", 0L) }
        finally { runCatching { r.release() } }
    }

    fun play(i: Int) {
        val list = tracks ?: return
        val t = list.getOrNull(i) ?: return
        release()
        runCatching {
            mp = MediaPlayer().apply {
                setDataSource(t.path); setVolume(0.9f, 0.9f)
                setOnCompletionListener { if (repeatOne) play(cur) else next() }
                prepare(); start()
            }
            cur = i
        }.onFailure { release(); cur = -1 }
        onUpdate?.invoke()
    }

    /** A na música que já está tocando: pausa / continua */
    fun toggle() {
        val p = mp ?: run { if (cur >= 0) play(cur) else play(0); return }
        runCatching { if (p.isPlaying) p.pause() else p.start() }
        onUpdate?.invoke()
    }

    fun pause() { runCatching { if (mp?.isPlaying == true) mp?.pause() }; onUpdate?.invoke() }

    private fun q(): List<Int> = queue.filter { it in (tracks?.indices ?: IntRange.EMPTY) }.ifEmpty { tracks?.indices?.toList() ?: emptyList() }

    fun next() {
        val q = q(); if (q.isEmpty()) return
        val at = q.indexOf(cur)
        play(if (shuffle && q.size > 1) q.filter { it != cur }.random() else q[(at + 1) % q.size])
    }

    fun prev() {
        val q = q(); if (q.isEmpty()) return
        if (pos() > 4000) { runCatching { mp?.seekTo(0) }; onUpdate?.invoke(); return }
        val at = q.indexOf(cur)
        play(q[if (at <= 0) q.size - 1 else at - 1])
    }

    fun seek(deltaMs: Long) { val p = mp ?: return; runCatching { p.seekTo((pos() + deltaMs).coerceIn(0L, dur()).toInt()) }; onUpdate?.invoke() }

    fun stop() { release(); cur = -1; onUpdate?.invoke() }

    private fun release() { runCatching { mp?.stop() }; runCatching { mp?.release() }; mp = null }

    // ---------- capa embutida no arquivo ----------
    private val covers = object : LinkedHashMap<String, Bitmap?>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Bitmap?>) = size > 40 }
    private val loading = HashSet<String>()

    /** capa da música (null enquanto carrega ou se não tiver); [redraw] é chamado quando ficar pronta */
    fun cover(path: String, redraw: () -> Unit): Bitmap? {
        synchronized(covers) { if (covers.containsKey(path)) return covers[path]; if (!loading.add(path)) return null }
        Thread {
            val bm = runCatching {
                val r = MediaMetadataRetriever(); r.setDataSource(path)
                val b = r.embeddedPicture; r.release()
                b?.let { bytes ->
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    var s = 1; while (o.outWidth / (s * 2) >= 320) s *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
                }
            }.getOrNull() ?: if (onlineCovers) runCatching { online(path) }.getOrNull() else null
            synchronized(covers) { covers[path] = bm; loading.remove(path) }
            if (bm != null) redraw()
        }.start()
        return null
    }

    // ---------- capa pela internet (MusicBrainz + Cover Art Archive, bases abertas) ----------
    private val netLock = Any()
    private var lastNet = 0L
    private fun online(path: String): Bitmap? {
        val t = tracks?.firstOrNull { it.path == path } ?: return null
        val artist = t.artist.takeIf { it != "Artista desconhecido" && !it.equals("ZallOS", true) } ?: return null
        val folder = File(path).parentFile?.name ?: ""
        val album = t.album.takeIf { it.isNotBlank() && it != folder }
        val dir = coverDir ?: return null
        val key = ("v2|" + artist + "|" + (album ?: t.title)).lowercase().hashCode().toUInt().toString(16)
        val jpg = File(dir, "$key.jpg"); val none = File(dir, "$key.none")
        if (jpg.exists()) return decode(jpg.readBytes())
        if (none.exists() && System.currentTimeMillis() - none.lastModified() < 7L * 86_400_000) return null
        var transient = false
        val bytes = synchronized(netLock) {
            // o MusicBrainz pede no máximo 1 busca por segundo
            val wait = 1100 - (System.currentTimeMillis() - lastNet); if (wait > 0) Thread.sleep(wait)
            lastNet = System.currentTimeMillis()
            fun q(s: String) = "\"" + s.replace("\"", "") + "\""
            fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
            val mb = runCatching {
                val rg: String? = if (album != null)
                    org.json.JSONObject(http("https://musicbrainz.org/ws/2/release-group/?fmt=json&limit=1&query=" + enc("releasegroup:${q(album)} AND artist:${q(artist)}")).decodeToString())
                        .optJSONArray("release-groups")?.optJSONObject(0)?.optString("id")
                else org.json.JSONObject(http("https://musicbrainz.org/ws/2/recording/?fmt=json&limit=1&query=" + enc("recording:${q(t.title)} AND artist:${q(artist)}")).decodeToString())
                        .optJSONArray("recordings")?.optJSONObject(0)?.optJSONArray("releases")?.optJSONObject(0)?.optJSONObject("release-group")?.optString("id")
                rg?.takeIf { it.isNotEmpty() }?.let { runCatching { http("https://coverartarchive.org/release-group/$it/front-250") }.getOrNull() }
            }.onFailure { transient = true }.getOrNull()
            // reserva: Deezer (busca pública, sem conta)
            mb ?: runCatching {
                val j = if (album != null) org.json.JSONObject(http("https://api.deezer.com/search/album?limit=1&q=" + enc("artist:${q(artist)} album:${q(album)}")).decodeToString()).optJSONArray("data")?.optJSONObject(0)
                        else org.json.JSONObject(http("https://api.deezer.com/search?limit=1&q=" + enc("artist:${q(artist)} track:${q(t.title)}")).decodeToString()).optJSONArray("data")?.optJSONObject(0)?.optJSONObject("album")
                j?.optString("cover_medium")?.takeIf { it.startsWith("https://") }?.let { http(it) }
            }.onSuccess { transient = false }.onFailure { transient = true }.getOrNull()
        }
        if (bytes == null || bytes.size < 500) { if (!transient) runCatching { none.writeText("") }; return null }
        runCatching { jpg.writeBytes(bytes) }
        return decode(bytes)
    }
    private fun decode(b: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(b, 0, b.size)
    private fun http(url: String): ByteArray {
        var u = url
        repeat(5) {
            val c = (java.net.URL(u).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = 15_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "ZallOS/" + BuildConfig.VERSION_NAME + " ( https://github.com/zall-os/ZallOS )")
                setRequestProperty("Accept", "application/json, image/*") }
            val code = c.responseCode
            if (code in 300..399) { u = java.net.URL(java.net.URL(u), c.getHeaderField("Location")).toString(); c.disconnect(); return@repeat }
            if (code != 200) { c.disconnect(); throw java.io.IOException("HTTP $code") }
            return c.inputStream.use { it.readBytes() }.also { c.disconnect() }
        }
        throw java.io.IOException("redirecionou demais")
    }

    fun time(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }
}
