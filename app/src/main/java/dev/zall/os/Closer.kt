package dev.zall.os

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.TimeUnit

/**
 * Fecha o emulador quando o jogo termina. No Android 14 um app não pode mais encerrar outro
 * (killBackgroundProcesses só vale para o próprio app), então:
 *  1. com root: "am force-stop";
 *  2. sem root: este serviço de acessibilidade (o usuário liga uma vez) abre "Informações do app" do emulador
 *     e toca em "Forçar parada" + "OK". Só age enquanto o ZallOS pediu, por no máximo 7 s, e só na tela de Configurações.
 */
class Closer : AccessibilityService() {
    companion object {
        @Volatile var instance: Closer? = null
        @Volatile private var target: String? = null
        @Volatile private var until = 0L
        @Volatile private var step = 0

        private val OK = listOf("OK", "Aceptar", "Confirmar")
        private val FORCE = listOf("Forçar parada", "Forçar interrupção", "Forçar paragem", "Forçar fechamento", "Force stop", "Forzar detención", "Forzar cierre")

        fun available() = instance != null

        /** jogo em andamento: avisa assim que o emulador sumir de todas as telas */
        @Volatile var watchPkg: String? = null
        @Volatile var onGone: (() -> Unit)? = null

        /** tenta root; devolve true se fechou */
        fun root(pkg: String): Boolean = runCatching {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "am force-stop $pkg"))
            p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false)

        @Volatile private var armedAt = 0L
        fun arm(pkg: String) { target = pkg; step = 0; armedAt = System.currentTimeMillis(); until = armedAt + 7000 }
    }

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        // jogo aberto: quando as janelas mudam, confere logo se o emulador ainda está em alguma tela
        if (watchPkg != null && (e?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED || e?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)) checkSoon()
        if (target == null) return
        if (System.currentTimeMillis() > until) { finish(); return }
        // a tela de Configurações abre na tela de cima: procura a janela dela em todas as telas, não só na que tem o foco
        // Configurações abre em mais de uma janela (uma de passagem, vazia): procura em todas
        val roots = settingsRoots()
        if (roots.isEmpty()) return
        if (step == 0) {
            val btn = roots.asSequence().mapNotNull { findText(it, FORCE, exact = false) }.firstOrNull() ?: return
            // ao abrir, o botão fica desativado um instante (o Android confere se o app roda): espera ativar;
            // só desiste depois de 3 s (aí o app já estava parado)
            if (!btn.isEnabled || !clickableEnabled(btn)) { if (System.currentTimeMillis() - armedAt > 3000) finish(); return }
            if (click(btn)) step = 1
        } else {
            // Android 14: a confirmação é feita em Compose, sem o id android:id/button1 — procura o botão pelo texto
            val ok = roots.asSequence().mapNotNull { root -> root.findAccessibilityNodeInfosByViewId("android:id/button1").firstOrNull()
                ?: findText(root, OK, exact = true) }
                .firstOrNull() ?: return
            if (click(ok)) { step = 2; roots.first().postDelayedFinish() }
        }
    }

    private fun settingsRoots(): List<AccessibilityNodeInfo> {
        val wins = if (android.os.Build.VERSION.SDK_INT >= 30) runCatching { getWindowsOnAllDisplays().let { m -> (0 until m.size()).flatMap { m.valueAt(it) } } }.getOrDefault(windows) else windows
        val all = listOfNotNull(rootInActiveWindow) + wins.mapNotNull { runCatching { it.root }.getOrNull() }
        return all.filter { it.packageName?.toString() == "com.android.settings" }
    }

    private fun settingsRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.takeIf { it.packageName?.toString() == "com.android.settings" }?.let { return it }
        val wins = if (android.os.Build.VERSION.SDK_INT >= 30) runCatching { getWindowsOnAllDisplays().let { m -> (0 until m.size()).flatMap { m.valueAt(it) } } }.getOrDefault(windows) else windows
        return wins.mapNotNull { runCatching { it.root }.getOrNull() }.firstOrNull { it.packageName?.toString() == "com.android.settings" }
    }

    // a conferida roda numa linha própria: perguntar as janelas de um app que está fechando pode demorar
    // segundos, e na linha da tela isso travava o ZallOS (erro "não está respondendo")
    private val h by lazy { android.os.Handler(android.os.HandlerThread("zallos-watch").apply { start() }.looper) }
    private var checking = false
    private fun checkSoon() {
        if (checking) return; checking = true
        h.postDelayed({
            checking = false
            val p = watchPkg ?: return@postDelayed
            if (hasWindow(p) != false) return@postDelayed
            // confirma de novo um instante depois (troca de tela do próprio emulador some por um momento)
            h.postDelayed({ val q = watchPkg; if (q == p && hasWindow(p) == false) { watchPkg = null; runCatching { onGone?.invoke() } } }, 350)
        }, 250)
    }

    /** o app [pkg] ainda tem janela aberta em alguma tela? (null = não dá para saber) */
    fun hasWindow(pkg: String): Boolean? = runCatching {
        val wins = if (android.os.Build.VERSION.SDK_INT >= 30) getWindowsOnAllDisplays().let { m -> (0 until m.size()).flatMap { m.valueAt(it) } } else windows
        wins.any { w -> runCatching { w.root?.packageName?.toString() == pkg }.getOrDefault(false) }
    }.getOrNull()

    private fun AccessibilityNodeInfo.postDelayedFinish() { android.os.Handler(mainLooper).postDelayed({ finish() }, 350) }

    /** procura um texto percorrendo a tela toda (a busca do Android não acha nada nas telas novas feitas em Compose) */
    private fun findText(n: AccessibilityNodeInfo?, texts: List<String>, exact: Boolean, depth: Int = 0): AccessibilityNodeInfo? {
        if (n == null || depth > 40) return null
        val t = n.text?.toString()?.trim()
        if (t != null && texts.any { if (exact) t.equals(it, true) else t.contains(it, true) }) return n
        for (i in 0 until n.childCount) findText(runCatching { n.getChild(i) }.getOrNull(), texts, exact, depth + 1)?.let { return it }
        return null
    }

    private fun clickableEnabled(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        while (x != null && !x.isClickable) x = x.parent
        return x?.isEnabled == true
    }

    private fun click(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        while (x != null && !x.isClickable) x = x.parent
        return x?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    /** sai da tela de Configurações e volta para o ZallOS */
    private fun finish() {
        if (target == null) return
        target = null
        performGlobalAction(GLOBAL_ACTION_BACK)
    }
}
