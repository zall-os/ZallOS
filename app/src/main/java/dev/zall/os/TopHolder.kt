package dev.zall.os

import android.app.Activity
import android.os.Bundle
import android.view.View

/**
 * Tela de espera na tela de cima, aberta logo antes do emulador (fica por baixo dele).
 * Quando o emulador fecha, o Android volta para ela: é o aviso de que o jogo acabou, para qualquer emulador
 * e sem precisar do serviço de Acessibilidade. Então avisa o ZallOS e se fecha.
 */
class TopHolder : Activity() {
    companion object {
        @Volatile var onBack: (() -> Unit)? = null
        @Volatile var current: TopHolder? = null
        fun close() { current?.let { a -> a.runOnUiThread { a.finish() } } }
    }
    private var covered = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        current?.finish(); current = this
        setContentView(View(this).apply { setBackgroundColor(0xFF1B1F27.toInt()) })
    }
    override fun onPause() { super.onPause(); covered = true }
    override fun onResume() {
        super.onResume()
        if (covered) { covered = false; runCatching { onBack?.invoke() }; finish(); overridePendingTransition(0, 0) }
    }
    override fun onDestroy() { if (current === this) current = null; super.onDestroy() }
}
