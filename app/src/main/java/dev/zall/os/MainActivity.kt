package dev.zall.os

import android.app.Activity
import android.app.AlertDialog
import android.app.Presentation
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.InputType
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Tela de baixo = esta Activity. Tela de cima = Presentation na outra tela do RG DS.
 * Se só existir uma tela (celular comum, emulador do PC), as duas ficam uma em cima da outra.
 */
class MainActivity : Activity() {
    lateinit var app: App
    private var top: Presentation? = null
    private var installReceiver: android.content.BroadcastReceiver? = null
    private lateinit var topView: TopView
    private lateinit var bottomView: BottomView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLog()
        Launcher.appCtx = applicationContext
        Catalog.load(this)
        Ui.init(this)
        app = App(this)
        Art.onLoaded = { runOnUiThread { app.redraw() } }
        TopHolder.onBack = { runOnUiThread { if (app.mode == App.Mode.PLAY) { app.endPlay(quit = false); app.openPkg = null } else if (app.mode == App.Mode.LAUNCH) TopHolder.close() } }
        Tr.en = app.store.lang == "en"; Pal.dark = app.store.dark; Pal.liso = app.store.bgStyle == "liso"
        Sfx.enabled = app.store.sounds; Sfx.init()
        topView = TopView(this, app)
        bottomView = BottomView(this, app)
        app.views += listOf(topView, bottomView)
        layoutScreens()
        installReceiver = Installer.register(this) { msg -> app.installed(msg) }
        // ligou/tirou da tomada: atualiza a bateria na hora
        runCatching { registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { bottomView.statusAt = 0L; bottomView.invalidate() }
        }, android.content.IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED) }) }
        if (!hasStorage()) askStorage() else rescan()
        // procura atualização uma vez por dia
        if (System.currentTimeMillis() - app.store.lastUpdateCheck > 86_400_000L && online()) app.checkUpdate(manual = false)
        // emuladores: uma vez por dia, só no Wi‑Fi (APKs grandes) e se a opção estiver ligada
        if (app.store.emuAuto && System.currentTimeMillis() - app.store.lastEmuCheck > 86_400_000L && wifiOn()) app.checkEmus(manual = false)
        if (app.mode == App.Mode.BOOT) {
            window.decorView.postDelayed({ Sfx.play(Sfx.S.BOOT) }, 650)   // quando o logo quica
            window.decorView.postDelayed({ app.endBoot() }, 3400)
        }
    }

    // ---------- jogo de uma tela: emulador na tela de cima, ZallOS fica embaixo ----------
    /** id da tela de cima, se o aparelho tiver duas telas. Tira o ZallOS de lá para o emulador entrar. */
    fun topDisplayForGame(): Int? {
        val p = top ?: return null
        val id = p.display.displayId
        p.dismiss(); top = null
        return id
    }

    /**
     * Erro numa tarefa de fundo não derruba mais o ZallOS (fica só anotado). Se o ZallOS fechar por erro,
     * na próxima abertura ele mostra o que foi, para dar para mandar uma foto.
     */
    private fun installCrashLog() {
        val log = java.io.File(filesDir, "crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { log.writeText("${BuildConfig.VERSION_NAME} · ${t.name}\n" + android.util.Log.getStackTraceString(e).lines().take(14).joinToString("\n")) }
            if (t === android.os.Looper.getMainLooper().thread) prev?.uncaughtException(t, e)
        }
        if (log.isFile) {
            val txt = log.readText(); log.delete()
            window.decorView.postDelayed({ runCatching {
                TrDialog(this).setTitle("O ZallOS fechou por um erro").setMessage("Tire uma foto desta tela e mande para corrigir:\n\n$txt")
                    .setPositiveButton("OK", null).show() } }, 1500)
        }
    }

    fun restoreTop() { if (top == null) layoutScreens() }

    private var watcher: Thread? = null

    /** enquanto o jogo roda, a tela de baixo não pega o foco: os botões continuam indo para o jogo */
    fun enterPlay() {
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        val isRa = app.playEmu?.id?.startsWith("ra_") == true
        // aviso imediato pelo serviço do ZallOS quando o emulador fecha (sem esperar a próxima conferida)
        window.decorView.postDelayed({
            val pkg = app.playing?.pkg ?: app.openPkg
            if (app.mode == App.Mode.PLAY && pkg != null) { Closer.watchPkg = pkg
                Closer.onGone = { runOnUiThread { if (app.mode == App.Mode.PLAY) { app.endPlay(quit = false); app.openPkg = null } } } }
        }, 8000)
        watcher = Thread {
            var misses = 0; var lastAch = 0L; var gone = 0
            while (app.mode == App.Mode.PLAY && !Thread.currentThread().isInterrupted) {
                runCatching { Thread.sleep(1500) }.onFailure { return@Thread }
                val g = app.playing ?: break
                if (System.currentTimeMillis() - lastAch > 60_000) { lastAch = System.currentTimeMillis(); runCatching { Cheevos.progress(app.store, g, force = true) }; app.redraw() }
                // o emulador fechou (saiu pelo menu dele)? o serviço do ZallOS vê se ainda tem janela dele em alguma tela
                val pkg = g.pkg ?: app.openPkg
                if (pkg != null && System.currentTimeMillis() - app.playAt > 8_000) {
                    val open = Closer.instance?.hasWindow(pkg)
                    gone = if (open == false) gone + 1 else 0
                    // saiu pelo emulador: só volta para o ZallOS (sem abrir a tela de Forçar parada)
                    if (gone >= 2) { runOnUiThread { app.endPlay(quit = false); app.openPkg = null }; break }
                }
                // RetroArch com comandos de rede ligados responde; se parar de responder, o jogo foi fechado
                if (isRa && System.currentTimeMillis() - app.playAt > 20_000) {
                    misses = if (RaCmd.alive()) 0 else misses + 1
                    if (misses >= 3 && app.store.raCmdSeen) { runOnUiThread { app.endPlay(quit = false) }; break }
                    if (misses == 0) app.store.raCmdSeen = true
                }
                app.redraw()
            }
        }.apply { isDaemon = true; start() }
        bottomView.invalidate()
    }

    /** volta o ZallOS para a frente (depois de fechar o emulador) */
    fun bringFront() { runCatching { startActivity(android.content.Intent(this, MainActivity::class.java)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    /** abre a tela inicial original do aparelho (a que tem a lista de apps abertos) */
    fun androidHome() {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val other = packageManager.queryIntentActivities(i, 0).firstOrNull { it.activityInfo.packageName != packageName }
        if (other == null) { app.say("Não achei outra tela inicial no aparelho"); return }
        runCatching { startActivity(Intent(i).setClassName(other.activityInfo.packageName, other.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { app.say("Não consegui abrir: ${it.message}") }
    }

    /** não achou jogos: pergunta onde estão */
    private fun askGamesFolder() {
        TrDialog(this).setTitle("Não achei seus jogos")
            .setMessage("Procurei na pasta Roms da memória e do cartão. Se o cartão acabou de ligar, tente de novo; ou escolha a pasta onde estão as pastas dos sistemas (gba, nds, psx…).")
            .setPositiveButton("Procurar de novo") { _, _ -> rescan() }
            .setNeutralButton("Escolher a pasta") { _, _ -> runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 7731) } }
            .setNegativeButton("Entrar assim", null).show()
    }

    @Deprecated("API antiga, mas simples aqui")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 7731 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        // content://…/tree/primary:Roms  ou  …/tree/1234-ABCD:roms  →  caminho de arquivo
        val id = android.provider.DocumentsContract.getTreeDocumentId(uri)
        val vol = id.substringBefore(':'); val rel = id.substringAfter(':', "")
        val base = if (vol.equals("primary", true)) "/storage/emulated/0" else "/storage/$vol"
        val dir = java.io.File(base, rel)
        app.store.setRoots(listOf(dir)); app.say("Procurando em ${dir.path}"); rescan()
    }

    fun leavePlay() {
        Closer.watchPkg = null; Closer.onGone = null; TopHolder.close()
        watcher?.interrupt(); watcher = null
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        restoreTop()
    }

    // ---------- atalhos do sistema ----------
    fun online(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
    fun wifiOn(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
    }
    /** bateria: nível 0–100 e se está carregando (lido do aviso fixo do sistema, sem gastar nada) */
    fun battery(): Pair<Int, Boolean> {
        val i = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1 to false
        val lvl = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        val st = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, 0)
        return (if (lvl < 0) -1 else lvl * 100 / maxOf(1, sc)) to (st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL)
    }

    /** Wi‑Fi: -1 desligado, 0–3 risquinhos de sinal */
    fun wifiLevel(): Int {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return -1
        if (!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return -1
        val dbm = caps.signalStrength
        return when { dbm == Int.MIN_VALUE || dbm == 0 -> 3; dbm > -60 -> 3; dbm > -70 -> 2; dbm > -80 -> 1; else -> 0 }
    }

    fun openWifi() {
        runCatching { startActivity(Intent(Settings.Panel.ACTION_WIFI)) }.onFailure { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
    }
    fun isDefaultHome(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    }
    /** "Usar como tela inicial": o Android pergunta qual app de início usar; escolha ZallOS e "Sempre" */
    fun openHomeSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        app.say("Escolha ZallOS como app de início")
    }

    // ---------- telas ----------
    private fun otherDisplay(): Display? {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        @Suppress("DEPRECATION")
        val mine = windowManager.defaultDisplay?.displayId ?: Display.DEFAULT_DISPLAY
        return dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull { it.displayId != mine }
            ?: dm.displays.firstOrNull { it.displayId != mine }
    }

    private fun layoutScreens() {
        top?.dismiss(); top = null
        (topView.parent as? android.view.ViewGroup)?.removeView(topView)
        (bottomView.parent as? android.view.ViewGroup)?.removeView(bottomView)
        val other = otherDisplay()
        if (other != null) {
            val p = Presentation(this, other)
            p.setContentView(topView)
            p.setOnKeyListener { _, code, e -> e.action == KeyEvent.ACTION_DOWN && app.key(code) }
            runCatching { p.show(); top = p }
        }
        if (top != null) setContentView(bottomView)
        else {
            // uma tela só: cima e baixo empilhados, cada um com metade da altura
            setContentView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(topView, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(bottomView, LinearLayout.LayoutParams(-1, 0, 1f))
            })
        }
        immersive()
    }

    /** "Inverter as telas": abre de novo na outra tela. Usado se o RG DS mostrar a lista em cima. */
    fun swapScreens() {
        val other = otherDisplay() ?: run { app.say("Só achei uma tela"); return }
        app.store.swapScreens = !app.store.swapScreens
        val opts = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(other.displayId)
        top?.dismiss(); top = null
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK), opts.toBundle())
        finish()
    }

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.apply {
                hide(WindowInsets.Type.systemBars())
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }

    /**
     * O Android passou a vez para o ZallOS (o emulador da tela de cima fechou, por exemplo).
     * Durante o jogo a janela fica sem foco para os botões irem ao emulador; se o emulador saiu e ela
     * continuasse assim, o Android acusava "não está respondendo" em 5 s. Confere logo (fora da linha da tela)
     * e, se o emulador não está mais aberto, volta ao ZallOS na hora.
     */
    override fun onTopResumedActivityChanged(isTop: Boolean) {
        super.onTopResumedActivityChanged(isTop)
        if (!isTop || app.mode != App.Mode.PLAY || System.currentTimeMillis() - app.playAt < 3000) return
        val pkg = app.playing?.pkg ?: app.openPkg
        Thread {
            // até 3 conferidas (o emulador pode levar um instante para sumir de vez), tudo antes dos 5 s do Android
            repeat(3) { n ->
                val q = java.util.concurrent.Executors.newSingleThreadExecutor()
                val open = runCatching { q.submit<Boolean?> { if (pkg == null) null else Closer.instance?.hasWindow(pkg) }.get(1000, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull()
                q.shutdownNow()
                if (app.mode != App.Mode.PLAY) return@Thread
                if (open != true) { runOnUiThread { if (app.mode == App.Mode.PLAY) { app.endPlay(quit = false); app.openPkg = null } }; return@Thread }
                if (n < 2) runCatching { Thread.sleep(700) }
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        if (app.mode == App.Mode.PLAY) return   // o jogo segue na tela de cima
        app.store.finishSession()   // voltou do jogo: soma o tempo jogado
        // voltou do jogo de duas telas: fecha o emulador (ele já está em segundo plano)
        // (não abre mais a tela de Forçar parada ao voltar: o emulador já saiu pelo menu dele)
        app.openPkg = null
        if (top == null && otherDisplay() != null) layoutScreens()
        app.redraw()
    }

    override fun onDestroy() { Sfx.release(); top?.dismiss(); installReceiver?.let { runCatching { unregisterReceiver(it) } }; super.onDestroy() }

    // ---------- botões ----------
    private var lastRepeatAt = 0L
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount > 0) {
            // segurar o botão: só repete depois de 350 ms e no máximo a cada 110 ms
            // (se a tela engasgar, as repetições acumuladas não fazem pular dois)
            if (e.eventTime - e.downTime < 350 || e.eventTime - lastRepeatAt < 110) return true
            lastRepeatAt = e.eventTime
        }
        if (e.action == KeyEvent.ACTION_DOWN && app.key(e.keyCode)) return true
        // o "voltar" do Android na tela inicial não fecha o ZallOS
        if (e.keyCode == KeyEvent.KEYCODE_BACK) return true
        return super.dispatchKeyEvent(e)
    }

    // ---------- armazenamento e busca ----------
    private fun hasStorage() = Environment.isExternalStorageManager()

    private fun askStorage() {
        TrDialog(this)
            .setTitle("ZallOS precisa ver seus jogos")
            .setMessage("Permita o acesso a todos os arquivos para o ZallOS achar as ROMs na pasta Roms e salvar os botões dos emuladores.")
            .setPositiveButton("Permitir") { _, _ ->
                runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
                    .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                pendingScan = true
            }
            .setNegativeButton("Agora não") { _, _ -> rescan() }
            .show()
    }
    private var pendingScan = false

    override fun onRestart() { super.onRestart(); if (pendingScan && hasStorage()) { pendingScan = false; Catalog.load(this); rescan() } }

    fun rescan(attempt: Int = 0) {
        app.scanning = true; app.redraw()
        val before = app.all().size
        Thread {
            // 0.3: os fundos antigos eram imagens de gameplay; apaga uma vez para usar a arte do jogo
            if (!app.store.flag("bg_v3")) { runCatching { java.io.File(Catalog.userDir(), "media").listFiles()?.forEach { java.io.File(it, "backgrounds").deleteRecursively() } }; app.store.setFlag("bg_v3") }
            val found = runCatching { Scanner.scan(this, app.store.roots(this)) }.getOrDefault(emptyMap())
            runOnUiThread {
                // ao ligar o console o cartão demora a montar: sem jogos, tenta de novo por ~20 s antes de entrar
                val roms = found.keys.any { it != "and" }
                if (!roms && app.mode == App.Mode.BOOT && attempt < 10) { window.decorView.postDelayed({ rescan(attempt + 1) }, 2000); return@runOnUiThread }
                app.games = found; app.scanning = false
                if (!roms && attempt >= 10) askGamesFolder()
                if (app.si >= app.tiles().size) app.si = 0
                // primeira vez com jogos e emuladores faltando: abre a tela de instalar
                if (!app.store.emusOffered && Installer.missing(this, app).isNotEmpty()) {
                    app.store.emusOffered = true; app.mode = App.Mode.EMUS; app.ei = 0
                    app.say("Aperte START para baixar os emuladores que faltam")
                }
                if (app.all().size != before) app.scrapeAll()
                app.redraw()
            }
        }.start()
    }

    // ---------- contas ----------
    private fun accountDialog(title: String, msg: String, userHint: String, passHint: String, user0: String, pass0: String, signup: String, linkLabel: String = "Criar conta", save: (String, String) -> Unit) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val user = EditText(this).apply { hint = userHint; setText(user0); setSingleLine() }
        val pass = EditText(this).apply { hint = passHint; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setText(pass0) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0); addView(user); addView(pass) }
        TrDialog(this).setTitle(title).setMessage(msg).setView(box)
            .setPositiveButton("Entrar") { _, _ -> save(user.text.toString().trim(), pass.text.toString().trim()) }
            .setNeutralButton(linkLabel) { _, _ -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(signup))) } }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    fun askName() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val name = EditText(this).apply { hint = "seu nome"; setText(app.store.profileName); setSingleLine() }
        val box = LinearLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(name, LinearLayout.LayoutParams(-1, -2)) }
        TrDialog(this).setTitle("Nome do perfil").setMessage("Aparece na abertura: \"Bem-vindo, …!\"").setView(box)
            .setPositiveButton("Salvar") { _, _ -> app.store.profileName = name.text.toString().trim().take(20); app.redraw() }
            .setNegativeButton("Cancelar", null).show()
    }

    /** confere a conta antes de salvar e mostra a foto do perfil na barra de baixo */
    fun askRetroAchievements() {
        // "Pegar minha chave" abre direto a página de configurações do RetroAchievements, onde fica a Web API Key
        accountDialog("RetroAchievements", "Seu usuário e a chave da Web API. Toque em \"Pegar minha chave\", entre no site e copie a \"Web API Key\" (seção Keys). A senha não é usada.",
            "usuário", "chave da Web API", app.store.raUser, app.store.raKey, "https://retroachievements.org/settings", "Pegar minha chave") { u, k ->
            if (u.isEmpty()) { Cheevos.logout(app.store); app.say("Conta RetroAchievements removida"); return@accountDialog }
            app.busy = "Entrando no RetroAchievements…"; app.redraw()
            Thread { val err = Cheevos.login(app.store, u, k)
                runOnUiThread { app.busy = null; app.say(err ?: "Conectado como ${app.store.raUser} ✓"); app.redraw() } }.start()
        }
    }

    /** liga as conquistas dentro do RetroArch: pede a senha uma vez, troca por um token e esquece a senha */
    fun askRaGameLogin(then: (() -> Unit)? = null, error: String? = null) {
        if (app.store.raUser.isEmpty()) { askRetroAchievements(); return }
        val pad = (16 * resources.displayMetrics.density).toInt()
        val pw = EditText(this).apply { hint = "senha do RetroAchievements"; setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0); addView(pw, LinearLayout.LayoutParams(-1, -2)) }
        val msg = (if (error != null) "⚠ $error\n\n" else "") +
            "Para o RetroArch desbloquear as conquistas enquanto você joga, entre uma vez como ${app.store.raUser}. A senha não é guardada: o ZallOS só guarda o token de acesso que o RetroAchievements devolve."
        TrDialog(this).setTitle(if (error != null) "Senha não aceita" else "Conquistas dentro do jogo")
            .setMessage(msg).setView(box).setCancelable(false)
            .setPositiveButton("Entrar") { _, _ ->
                val p = pw.text.toString()
                if (p.isEmpty()) { askRaGameLogin(then, "Digite a senha"); return@setPositiveButton }
                app.busy = "Entrando no RetroAchievements…"; app.redraw()
                Thread { val err = Cheevos.gameLogin(app.store, p)
                    runOnUiThread { app.busy = null; app.redraw()
                        // senha errada: pergunta de novo (até acertar ou escolher seguir sem entrar)
                        if (err != null) askRaGameLogin(then, err) else { app.say("Conquistas ligadas no RetroArch ✓"); then?.invoke() } } }.start()
            }
            .setNegativeButton("Seguir sem entrar") { _, _ -> then?.invoke() }
            .show()
    }

    /** busca manual de capas: nome do jogo + site */
    fun askMediaSearch(term: String, sites: List<Scraper.Site>, last: String, go: (String, Scraper.Site) -> Unit) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val text = EditText(this).apply { hint = "nome do jogo (ex.: zelda)"; setText(term); setSingleLine(); selectAll() }
        val group = android.widget.RadioGroup(this).apply { orientation = LinearLayout.VERTICAL }
        sites.forEachIndexed { i, s -> group.addView(android.widget.RadioButton(this).apply { id = 100 + i; this.text = s.name }) }
        group.check(100 + sites.indexOfFirst { it.id == last }.coerceAtLeast(0))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0)
            addView(text, LinearLayout.LayoutParams(-1, -2)); addView(group) }
        TrDialog(this).setTitle("Buscar imagens por nome").setView(box)
            .setPositiveButton("Buscar") { _, _ ->
                val t = text.text.toString().trim()
                if (t.isNotEmpty()) go(t, sites[(group.checkedRadioButtonId - 100).coerceIn(0, sites.size - 1)])
            }
            .setNegativeButton("Cancelar", null).show()
    }

    /** fecha um app que está em segundo plano (o Android só deixa fechar quem não está na frente) */
    fun closeApp(pkg: String) {
        if (android.os.Build.VERSION.SDK_INT < 34) {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            runCatching { am.killBackgroundProcesses(pkg) }
            window.decorView.postDelayed({ runCatching { am.killBackgroundProcesses(pkg) } }, 2500)
            return
        }
        // Android 14: root, ou o atalho de acessibilidade que toca em "Forçar parada"
        Thread {
            if (Closer.root(pkg)) return@Thread
            runOnUiThread {
                if (!Closer.available()) { askClosePower(); return@runOnUiThread }
                Closer.arm(pkg)
                val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                // abre na tela de cima (onde o jogo estava), para a de baixo continuar no ZallOS
                val d = otherDisplay()?.displayId
                runCatching { if (d != null) startActivity(i, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(d).toBundle()) else startActivity(i) }
            }
        }.start()
    }

    /** sem o poder de fechar apps: explica e já leva para a tela de liberar */
    private var askedPowerAt = 0L
    fun askClosePower() {
        if (System.currentTimeMillis() - askedPowerAt < 60_000) return; askedPowerAt = System.currentTimeMillis()
        TrDialog(this).setTitle("O emulador ficou aberto")
            .setMessage("Para o botão Fechar encerrar o emulador de verdade, o Android precisa liberar o serviço \"ZallOS\" em Acessibilidade.\n\n" +
                "1. Toque em Liberar e ligue o ZallOS.\n2. Se o botão estiver cinza (\"configuração restrita\"): Configurações › Apps › ZallOS › ⋮ (canto de cima) › Permitir configurações restritas, e tente de novo.")
            .setPositiveButton("Liberar") { _, _ -> openAccessibility() }
            .setNegativeButton("Agora não", null).show()
    }

    fun openAccessibility() {
        // direto na página do serviço do ZallOS, se o Android deixar
        if (android.os.Build.VERSION.SDK_INT >= 33 && runCatching {
                startActivity(Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .putExtra(Intent.EXTRA_COMPONENT_NAME, android.content.ComponentName(this, Closer::class.java).flattenToString())); true }.getOrDefault(false)) return
        runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }

    /** o emulador ainda está aberto? (pelo uso recente do sistema; se não der para saber, considera aberto) */
    fun isRunning(pkg: String): Boolean = true

    fun askCloseOpen(pkg: String, done: (Boolean) -> Unit) {
        val name = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        TrDialog(this)
            .setTitle("$name ainda está aberto")
            .setMessage("Fechar o $name antes de abrir o outro jogo? O que não foi salvo nele se perde.")
            .setPositiveButton("Fechar e abrir") { _, _ -> done(true) }
            .setNegativeButton("Abrir assim") { _, _ -> done(false) }
            .setOnCancelListener { }
            .show()
    }

    /** excluir um jogo: confirma mostrando o arquivo e o tamanho; o botão já escolhido é "Cancelar" */
    fun askDelete(g: Game) {
        val f = java.io.File(g.path)
        val extra = if (f.extension.equals("cue", true)) runCatching {
            Regex("FILE\\s+\"([^\"]+)\"").findAll(f.readText()).map { java.io.File(f.parentFile, it.groupValues[1]) }.filter { it.isFile }.toList()
        }.getOrDefault(emptyList()) else emptyList()
        val files = listOf(f) + extra
        val mb = files.sumOf { it.length() } / 1_048_576.0
        val d = TrDialog(this)
            .setTitle("Excluir ${g.title}?")
            .setMessage("Apaga do cartão: ${files.joinToString(", ") { it.name }} (${"%.1f".format(mb)} MB).\nSaves e conquistas não são apagados.\n\nNão dá para desfazer.")
            .setPositiveButton("Cancelar", null)
            .setNegativeButton("Excluir") { _, _ ->
                val ok = files.all { !it.exists() || it.delete() }
                app.say(if (ok) "${g.title} excluído" else "Não consegui excluir (cartão só de leitura?)")
                if (ok) { app.mode = App.Mode.LIST; app.gi = 0; rescan() }
            }
            .create()
        d.setOnShowListener { d.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.requestFocus() }
        d.show()
    }

    fun openUrl(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { app.say("Não consegui abrir o navegador") } }

    fun askText(title: String, hint: String, initial: String, done: (String) -> Unit) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val t = EditText(this).apply { this.hint = Tr.t(hint); setText(initial); setSingleLine(); selectAll() }
        val box = LinearLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(t, LinearLayout.LayoutParams(-1, -2)) }
        TrDialog(this).setTitle(title).setView(box)
            .setPositiveButton("OK") { _, _ -> done(t.text.toString().trim()) }
            .setNegativeButton("Cancelar", null).show()
    }

    fun askSgdb() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val key = EditText(this).apply { hint = "chave da API"; setText(app.store.sgdbKey); setSingleLine() }
        val box = LinearLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(key, LinearLayout.LayoutParams(-1, -2)) }
        TrDialog(this).setTitle("SteamGridDB")
            .setMessage("Opcional e grátis: mais capas, logos e artes de fundo para os jogos que faltam. Toque em \"Pegar minha chave\", entre no site e copie a API Key.")
            .setView(box)
            .setPositiveButton("Salvar") { _, _ ->
                val k = key.text.toString().trim()
                if (k.isEmpty()) { app.store.sgdbKey = ""; app.say("Chave removida"); return@setPositiveButton }
                app.busy = "Conferindo a chave…"; app.redraw()
                Thread { val err = Scraper.sgdbCheck(k)
                    runOnUiThread {
                        app.busy = null
                        if (err == null) { app.store.sgdbKey = k; app.say("SteamGridDB conectado ✓ · buscando capas que faltam"); app.scrapeAll(force = true) } else app.say(err)
                        app.redraw()
                    } }.start()
            }
            .setNeutralButton("Pegar minha chave") { _, _ -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.steamgriddb.com/profile/preferences/api"))) } }
            .setNegativeButton("Cancelar", null).show()
    }

    fun askScreenScraper() {
        accountDialog("Conta ScreenScraper", "Opcional. Sem ela as capas vêm do libretro, que não pede login.",
            "usuário", "senha", app.store.ssUser, app.store.ssPass, "https://www.screenscraper.fr/membreinscription.php") { u, p ->
            app.busy = "Conferindo a conta…"; app.redraw()
            Thread { val err = if (u.isEmpty()) null else Scraper.checkAccount(u, p)
                runOnUiThread {
                    app.busy = null
                    if (err == null) { app.store.ssUser = u; app.store.ssPass = p; app.say(if (u.isEmpty()) "Conta removida" else "ScreenScraper conectado ✓") }
                    else app.say(err)
                    app.redraw()
                } }.start()
        }
    }
}
