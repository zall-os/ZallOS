package dev.zall.os

import android.content.Context
import java.io.File

/** Tudo que o ZallOS guarda: favoritos, recentes, tempo jogado, emulador por sistema, botões e preferências. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("zallos", Context.MODE_PRIVATE)
    /** muda a cada preferência gravada: as listas guardadas na memória sabem quando refazer */
    @Volatile var rev = 0; private set
    private val onChange = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> rev++ }
    init { p.registerOnSharedPreferenceChangeListener(onChange) }

    fun isFav(k: String) = p.getStringSet("favs", emptySet())!!.contains(k)
    fun toggleFav(k: String) {
        val s = HashSet(p.getStringSet("favs", emptySet())!!)
        if (!s.add(k)) s.remove(k)
        p.edit().putStringSet("favs", s).apply()
    }

    fun recent(): List<String> = p.getString("recent", "")!!.split('\n').filter { it.isNotEmpty() }

    /** Chamado ao abrir um jogo: entra nos recentes e começa a contar o tempo. */
    fun markLaunch(k: String) {
        val now = System.currentTimeMillis()
        val r = (listOf(k) + recent().filter { it != k }).take(30)
        p.edit().putString("recent", r.joinToString("\n")).putString("playing", k)
            .putLong("playStart", now).putLong("last_$k", now).apply()
    }

    /** Chamado quando o ZallOS volta para a frente: soma o tempo da última sessão. */
    fun finishSession() {
        val k = p.getString("playing", null) ?: return
        val dt = System.currentTimeMillis() - p.getLong("playStart", 0)
        val e = p.edit().remove("playing")
        if (dt in 5_000L..12 * 3_600_000L) e.putLong("time_$k", playMs(k) + dt)
        e.apply()
    }

    fun playMs(k: String) = p.getLong("time_$k", 0)
    fun lastPlayed(k: String) = p.getLong("last_$k", 0)

    /** pacote do emulador descoberto ao instalar (ex.: Pocket Native) */
    fun pkg(emu: String): String? = p.getString("pkg_$emu", null)
    fun setPackage(emu: String, pkg: String) = p.edit().putString("pkg_$emu", pkg).apply()

    fun emuFor(sys: String): String? = p.getString("emu_$sys", null)
    fun setEmu(sys: String, id: String) = p.edit().putString("emu_$sys", id).apply()

    /** troca A e B só na navegação do ZallOS */
    var swapAB: Boolean
        get() = p.getBoolean("swap_ab", false)
        set(v) = p.edit().putBoolean("swap_ab", v).apply()

    var closeEmu: Boolean get() = p.getBoolean("close_emu", true); set(v) = p.edit().putBoolean("close_emu", v).apply()
    /** visual do Início: "grid" (blocos) ou "carousel" (carrossel vertical) */
    /** visual da lista de jogos: "list" (linhas) ou "carousel" (capas em carrossel, nome do lado) */
    /** quantos slots de save aparecem para o jogo (começa com 4) */
    fun slotCount(k: String) = p.getInt("slots_$k", 4)
    fun setSlotCount(k: String, n: Int) = p.edit().putInt("slots_$k", n).apply()
    /** RetroArch com a configuração do ZallOS (botões Nintendo, comandos de rede) */
    /** token de jogo do RetroAchievements (vem do login com senha; a senha não é guardada) */
    var raToken: String get() = secret("ra_token"); set(v) = p.edit().putString("ra_token", Secure.seal(v)).apply()
    var raManaged: Boolean get() = p.getBoolean("ra_managed", true); set(v) = p.edit().putBoolean("ra_managed", v).apply()
    var raNintendo: Boolean get() = p.getBoolean("ra_nintendo", true); set(v) = p.edit().putBoolean("ra_nintendo", v).apply()
    /** no carrossel de capas: mostrar a logo do jogo (quando houver) no lugar do nome escrito */
    /** fundo: "grid" (quadriculado) ou "liso" (cor lisa com bolas grandes e discretas; tela de baixo minimalista) */
    /** idioma: "pt" ou "en" (padrão: o do aparelho; português se for pt) */
    var lang: String get() = p.getString("lang", null) ?: if (java.util.Locale.getDefault().language == "pt") "pt" else "en"
        set(v) = p.edit().putString("lang", v).apply()
    var bgStyle: String get() = p.getString("bg_style", "grid") ?: "grid"; set(v) = p.edit().putString("bg_style", v).apply()
    /** Hub: capas em fileira (false) ou em carrossel centralizado (true) */
    var tint: Int get() = p.getInt("tint", 0); set(v) = p.edit().putInt("tint", v).apply()
    var hubCar: Boolean get() = p.getBoolean("hub_car", false); set(v) = p.edit().putBoolean("hub_car", v).apply()
    /** passa todo mundo para o visual novo (Hub, escuro e liso) uma única vez */
    fun migrateHub() { if (p.getBoolean("hub_v1", false)) return
        p.edit().putBoolean("hub_v1", true).putString("list_style", "hub").apply(); dark = true; bgStyle = "liso" }
    var listLogo: Boolean get() = p.getBoolean("list_logo", true); set(v) = p.edit().putBoolean("list_logo", v).apply()
    var listStyle: String get() = p.getString("list_style", "list") ?: "list"; set(v) = p.edit().putString("list_style", v).apply()
    var homeStyle: String get() = p.getString("home_style", "grid") ?: "grid"; set(v) = p.edit().putString("home_style", v).apply()
    var emuAuto: Boolean get() = p.getBoolean("emu_auto", true); set(v) = p.edit().putBoolean("emu_auto", v).apply()
    var lastEmuCheck: Long get() = p.getLong("emu_check", 0L); set(v) = p.edit().putLong("emu_check", v).apply()
    /** versão (tag do GitHub) que o ZallOS instalou de cada emulador */
    fun emuTag(emu: String): String? = p.getString("emutag_$emu", null)
    fun setEmuTag(emu: String, tag: String) = p.edit().putString("emutag_$emu", tag).apply()
    fun flag(k: String) = p.getBoolean("flag_$k", false)
    /** pasta de jogos de DS da última vez que o SeedlessDS abriu um jogo (para avisar quando mudar) */
    var seedlessDir: String? get() = p.getString("seedless_dir3", null); set(v) { p.edit().putString("seedless_dir3", v).apply() }
    fun setFlag(k: String) = p.edit().putBoolean("flag_$k", true).apply()

    /** chave grátis da API do SteamGridDB (opcional): mais capas, logos e artes de fundo */
    var sgdbKey: String
        get() = secret("sgdb_key")
        set(v) = p.edit().putString("sgdb_key", Secure.seal(v)).apply()

    // visual por sistema (cada pasta pode ter o seu)
    fun sysColor(id: String, def: Int) = p.getInt("sys_color_$id", def)
    fun setSysColor(id: String, c: Int?) = p.edit().apply { if (c == null) remove("sys_color_$id") else putInt("sys_color_$id", c) }.apply()
    /** arte do banner: "sys" (desenho do sistema), "game" (capa do último jogo) ou "none" */
    fun sysArt(id: String) = p.getString("sys_art_$id", "sys")!!
    fun setSysArt(id: String, v: String) = p.edit().putString("sys_art_$id", v).apply()
    fun sysStripes(id: String) = p.getBoolean("sys_stripes_$id", true)
    fun setSysStripes(id: String, v: Boolean) = p.edit().putBoolean("sys_stripes_$id", v).apply()
    fun resetSys(id: String) = p.edit().remove("sys_color_$id").remove("sys_art_$id").remove("sys_stripes_$id").apply()

    var sounds: Boolean
        get() = p.getBoolean("sounds", true)
        set(v) = p.edit().putBoolean("sounds", v).apply()

    var bootSplash: Boolean
        get() = p.getBoolean("boot_splash", true)
        set(v) = p.edit().putBoolean("boot_splash", v).apply()

    var lastUpdateCheck: Long
        get() = p.getLong("update_check", 0)
        set(v) = p.edit().putLong("update_check", v).apply()

    /** o RetroArch já respondeu aos comandos de rede alguma vez (sem isso não dá para saber se o jogo fechou) */
    var raCmdSeen: Boolean
        get() = p.getBoolean("ra_cmd_seen", false)
        set(v) = p.edit().putBoolean("ra_cmd_seen", v).apply()

    /** nome do perfil ("Bem-vindo, Ana!") e se a configuração inicial já foi feita */
    var profileName: String
        get() = p.getString("profile", "")!!
        set(v) = p.edit().putString("profile", v).apply()
    var setupDone: Boolean
        get() = p.getBoolean("setup_done", false)
        set(v) = p.edit().putBoolean("setup_done", v).apply()

    var raUser: String
        get() = p.getString("ra_user", "")!!
        set(v) = p.edit().putString("ra_user", v).apply()
    var raKey: String
        get() = secret("ra_key")
        set(v) = p.edit().putString("ra_key", Secure.seal(v)).apply()

    /** segredo guardado criptografado; um valor antigo em texto puro é criptografado na primeira leitura */
    private fun secret(k: String): String {
        val v = p.getString(k, "") ?: ""
        synchronized(openCache) { openCache[k]?.let { (sealed, plain) -> if (sealed == v) return plain } }
        if (v.isNotEmpty() && !Secure.isSealed(v)) { p.edit().putString(k, Secure.seal(v)).apply(); return v }
        return Secure.open(v).also { synchronized(openCache) { openCache[k] = v to it } }
    }
    private companion object { val openCache = HashMap<String, Pair<String, String>>() }

    init {
        // versão 0.1 tinha "Configurar botões": apaga os códigos aprendidos, que podiam estar errados
        if (p.getBoolean("learned", false) || p.contains("key_RIGHT")) {
            val e = p.edit(); p.all.keys.filter { it.startsWith("key_") || it == "learned" || it == "xbox" }.forEach { e.remove(it) }; e.apply()
        }
    }

    var dark: Boolean
        get() = p.getBoolean("dark", false)
        set(v) = p.edit().putBoolean("dark", v).apply()

    /** conta do ScreenScraper do usuário (fica só no aparelho) */
    var ssUser: String
        get() = p.getString("ss_user", "")!!
        set(v) = p.edit().putString("ss_user", v).apply()
    var ssPass: String
        get() = secret("ss_pass")
        set(v) = p.edit().putString("ss_pass", Secure.seal(v)).apply()
    /** baixar capas sozinho quando achar jogo novo */
    /** arquivo .zip escolhido no Google Drive (permissão do seletor do Android, sem senha) */
    var cloudUri: String
        get() = p.getString("cloud_uri", "") ?: ""
        set(v) = p.edit().putString("cloud_uri", v).apply()
    /** jogos/emuladores que o ZallOS abriu desde que o aparelho ligou: "pacote\tnome" por linha */
    var openApps: String
        get() = p.getString("open_apps", "") ?: ""
        set(v) = p.edit().putString("open_apps", v).apply()
    var openBoot: Long
        get() = p.getLong("open_boot", 0L)
        set(v) = p.edit().putLong("open_boot", v).apply()
    /** entrou com a conta Google para os saves (o token fica com o Google Play Services, não aqui) */
    var driveOn: Boolean
        get() = p.getBoolean("drive_on", false)
        set(v) = p.edit().putBoolean("drive_on", v).apply()
    var driveFileId: String
        get() = p.getString("drive_file", "") ?: ""
        set(v) = p.edit().putString("drive_file", v).apply()
    var cloudAuto: Boolean
        get() = p.getBoolean("cloud_auto", true)
        set(v) = p.edit().putBoolean("cloud_auto", v).apply()
    var cloudLast: Long
        get() = p.getLong("cloud_last", 0L)
        set(v) = p.edit().putLong("cloud_last", v).apply()
    var musicCovers: Boolean
        get() = p.getBoolean("music_covers", true)
        set(v) = p.edit().putBoolean("music_covers", v).apply()
    var autoScrape: Boolean
        get() = p.getBoolean("auto_scrape", true)
        set(v) = p.edit().putBoolean("auto_scrape", v).apply()

    var emusOffered: Boolean
        get() = p.getBoolean("emus_offered", false)
        set(v) = p.edit().putBoolean("emus_offered", v).apply()

    var swapScreens: Boolean
        get() = p.getBoolean("swap", false)
        set(v) = p.edit().putBoolean("swap", v).apply()

    fun setRoots(list: List<File>) = p.edit().putString("roots", list.joinToString("\n") { it.path }).apply()

    /** Pastas "Roms" na memória interna e em cada cartão. */
    /** saiu para o Android: o botão Início não abre o ZallOS até tocar no ícone dele */
    var androidMode: Boolean get() = p.getBoolean("android_mode", false); set(v) = p.edit().putBoolean("android_mode", v).apply()

    /** pasta do ZallOS (vazia = ZallOS no armazenamento interno) */
    var baseDir: String
        get() = p.getString("base_dir", "") ?: ""
        set(v) = p.edit().putString("base_dir", v).apply()

    /** pastas de ROMs que o ZallOS procura sozinho (ZallOS/Roms e Roms de cada armazenamento) */
    fun autoRoots(ctx: Context): List<File> = (listOf(File(Catalog.userDir(), "Roms")) + ctx.getExternalFilesDirs(null).filterNotNull()
        .flatMap { val v = it.absolutePath.substringBefore("/Android/"); listOf(File(v, "ZallOS/Roms"), File(v, "Roms")) })
        .distinctBy { it.absolutePath }

    /** pastas de ROMs que a pessoa indicou (somam com as automáticas) */
    var extraRoots: List<File>
        get() = (p.getString("roots_extra", "") ?: "").split('\n').filter { it.isNotBlank() }.map(::File)
        set(v) = p.edit().putString("roots_extra", v.joinToString("\n") { it.path }).apply()

    fun addRoot(f: File) { extraRoots = (extraRoots + f).distinctBy { it.absolutePath } }

    fun roots(ctx: Context): List<File> {
        // versões antigas: uma pasta só, que trocava as automáticas → vira pasta extra
        p.getString("roots", null)?.takeIf { it.isNotBlank() }?.let { old -> extraRoots = extraRoots + old.split('\n').map(::File); p.edit().remove("roots").apply() }
        return (autoRoots(ctx) + extraRoots).distinctBy { it.absolutePath }
    }

    /** pacote Android de um jogo da loja, lido do APK na hora de instalar */
    fun portPkg(id: String): String? = p.getString("portpkg_$id", null)
    fun setPortPkg(id: String, pkg: String) = p.edit().putString("portpkg_$id", pkg).apply()
}
