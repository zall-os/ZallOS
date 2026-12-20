package dev.zall.os

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/**
 * Comunidade no jeito do Discord, na tela de baixo: salas à esquerda, conversa no meio e a caixa de
 * escrever sempre aberta embaixo. Controle: ↑↓ rola · L/R troca de sala · A/X escreve · B sai.
 * Nada da conversa é gravado no aparelho: as mensagens ficam só na memória enquanto o ZallOS está aberto.
 */
class ChatActivity : Activity() {
    private lateinit var list: ListView
    private lateinit var input: EditText
    private lateinit var title: TextView
    private lateinit var status: TextView
    private val roomViews = ArrayList<TextView>()
    private var shown: List<Chat.Msg> = emptyList()
    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    // cores do tema do ZallOS (escuro/claro e a cor de destaque escolhida em Opções)
    private val dark = Pal.dark
    private val accent = Pal.accent
    private val bg = if (dark) StoreArt.mix(0xFF1B1C22.toInt(), accent, 0.06f) else 0xFFF3F4F7.toInt()
    private val side = if (dark) StoreArt.mix(0xFF131419.toInt(), accent, 0.10f) else 0xFFE4E7EE.toInt()
    private val fg = if (dark) 0xFFE6E4EE.toInt() else 0xFF22293A.toInt()
    private val muted = if (dark) 0xFF8E8C99.toInt() else 0xFF677285.toInt()
    private val field = if (dark) 0xFF2B2D33.toInt() else Color.WHITE

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Chat.nick = Store(this).profileName.ifBlank { "Jogador" }.take(20)
        val root = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(bg) }

        // ---- salas ----
        val rooms = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(side); setPadding(px(8), px(10), px(8), px(8)) }
        rooms.addView(TextView(this).apply { this.text = Tr.t("COMUNIDADE"); textSize = 10f; setTextColor(muted); typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.12f; setPadding(px(6), 0, 0, px(8)) })
        Chat.rooms.forEachIndexed { i, r ->
            val v = TextView(this).apply {
                textSize = 13f; typeface = Typeface.DEFAULT_BOLD; setPadding(px(8), px(7), px(8), px(7)); isSingleLine = true
                setOnClickListener { pick(i) }
            }
            roomViews += v
            rooms.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(2) })
        }
        rooms.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        rooms.addView(TextView(this).apply { this.text = Tr.t("L/R troca de sala\nquem está online:\ntela de cima\nB volta"); textSize = 9f; setTextColor(muted); setPadding(px(6), 0, 0, 0) })
        root.addView(rooms, LinearLayout.LayoutParams(px(118), -1))

        // ---- conversa ----
        val main = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(12), px(8), px(12), px(8)) }
        title = TextView(this).apply { textSize = 15f; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD }
        status = TextView(this).apply { textSize = 10f; setTextColor(muted); gravity = Gravity.END }
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f)); head.addView(status)
        main.addView(head)
        main.addView(View(this).apply { setBackgroundColor(0x22000000) }, LinearLayout.LayoutParams(-1, px(1)))
        list = ListView(this).apply {
            divider = null; transcriptMode = ListView.TRANSCRIPT_MODE_NORMAL; isStackFromBottom = true
            setPadding(0, px(4), 0, px(4)); clipToPadding = false; selector = GradientDrawable().apply { setColor(0x14FFFFFF) }
            adapter = Adapter()
        }
        main.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))

        // caixa de escrever: sempre aberta
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(10), px(6), px(10), px(8)) }
        input = EditText(this).apply {
            setOnTouchListener { _, _ -> typing = true; false }   // tocou no campo: está digitando
            textSize = 13f; setTextColor(fg); setHintTextColor(muted); setSingleLine()
            // teclado por cima, sem tela cheia: a conversa continua visível enquanto você digita
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            filters = arrayOf(InputFilter.LengthFilter(Chat.MAX))
            setPadding(px(14), px(8), px(14), px(8))
            background = GradientDrawable().apply { cornerRadius = 10 * dp; setColor(field); setStroke(px(1), (accent and 0xFFFFFF) or 0x55000000) }
            setOnEditorActionListener { _, _, _ -> send(); true }
        }
        bar.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(TextView(this).apply {
            this.text = "➤"; textSize = 16f; setTextColor(0xFF101216.toInt()); gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = 10 * dp; setColor(accent) }
            setOnClickListener { send() }
        }, LinearLayout.LayoutParams(px(40), px(36)).apply { marginStart = px(6) })
        main.addView(bar)
        root.addView(main, LinearLayout.LayoutParams(0, -1, 1f))

        setContentView(root)

        pick(Chat.room)
    }

    override fun onResume() { super.onResume(); Chat.onScreen = { runOnUiThread { refresh() } }; Chat.open(Chat.room) }
    override fun onPause() { Chat.onScreen = null; super.onPause() }
    override fun onDestroy() { Chat.close(); super.onDestroy() }

    private fun pick(i: Int) {
        Chat.room = i; Chat.open(i)
        input.hint = Tr.t("Conversar em #") + Chat.rooms[i].name.lowercase()
        refresh(); list.post { list.setSelection(shown.size - 1) }
        Chat.onAny?.invoke()
    }

    private fun refresh() {
        val i = Chat.room
        roomViews.forEachIndexed { k, v ->
            val n = Chat.list(k)?.size ?: 0
            v.text = "# " + Chat.rooms[k].name.lowercase() + (if (n > 0 && k != i) "  $n" else "")
            v.setTextColor(if (k == i) (if (dark) Color.WHITE else fg) else muted)
            v.background = if (k == i) GradientDrawable().apply { cornerRadius = 6 * dp; setColor((accent and 0xFFFFFF) or 0x40000000) } else null
        }
        title.text = "# " + Chat.rooms[i].name.lowercase()
        val l = Chat.list(i)
        status.text = Tr.t(when { l == null && Chat.error != null -> Chat.error; l == null -> "entrando…"; l.isEmpty() -> "ninguém falou nas últimas 12 h"; else -> "${l.size} mensagens · somem em 12 h" })
        val atEnd = list.lastVisiblePosition >= shown.size - 2
        shown = l ?: emptyList()
        (list.adapter as BaseAdapter).notifyDataSetChanged()
        if (atEnd) list.post { list.setSelection(shown.size - 1) }
    }

    private fun send() {
        val t = input.text.toString().trim(); if (t.isEmpty()) return
        Chat.blocked(t)?.let { status.text = Tr.t(it); status.setTextColor(0xFFFF8C8C.toInt()); return }
        status.setTextColor(muted)
        input.setText("")
        Chat.send(Chat.room, Store(this).profileName.ifBlank { "Jogador" }, t) { err -> runOnUiThread { if (err != null) { status.text = Tr.t(err); input.setText(t) } else refresh() } }
    }

    private fun keys(show: Boolean) {
        val im = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        typing = show
        if (show) { input.requestFocus(); im.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) } else { im.hideSoftInputFromWindow(input.windowToken, 0); list.requestFocus() }
    }

    /** digitando no campo de mensagem (o foco pode ficar no campo mesmo com o teclado fechado) */
    private var typing = false

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode; val down = e.action == KeyEvent.ACTION_DOWN
        if (typing && input.hasFocus() && k != KeyEvent.KEYCODE_BUTTON_B && k != KeyEvent.KEYCODE_BACK && k != KeyEvent.KEYCODE_BUTTON_L1 && k != KeyEvent.KEYCODE_BUTTON_R1
            && k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN) return super.dispatchKeyEvent(e)
        if (!down) return true
        when (k) {
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (typing) keys(false) else finish()
            KeyEvent.KEYCODE_BUTTON_L1 -> pick((Chat.room + Chat.rooms.size - 1) % Chat.rooms.size)
            KeyEvent.KEYCODE_BUTTON_R1 -> pick((Chat.room + 1) % Chat.rooms.size)
            KeyEvent.KEYCODE_DPAD_UP -> list.smoothScrollBy(-px(80), 120)
            KeyEvent.KEYCODE_DPAD_DOWN -> list.smoothScrollBy(px(80), 120)
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_DPAD_CENTER -> keys(true)
            KeyEvent.KEYCODE_BUTTON_START -> send()
            else -> return super.dispatchKeyEvent(e)
        }
        return true
    }

    /** uma mensagem: bolinha com a inicial, apelido colorido, hora e texto (como no Discord) */
    private inner class Adapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, conv: View?, parent: ViewGroup): View {
            val m = shown[i]; val prev = shown.getOrNull(i - 1)
            val grouped = prev != null && prev.nick == m.nick && prev.mine == m.mine && m.time - prev.time < 5 * 60_000
            val row = LinearLayout(this@ChatActivity).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(12), if (grouped) px(1) else px(8), px(12), px(1)) }
            val col = nickColor(m.nick, m.mine)
            row.addView(TextView(this@ChatActivity).apply {
                if (!grouped) { text = m.nick.take(1).uppercase(); textSize = 14f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col) } }
            }, LinearLayout.LayoutParams(px(32), if (grouped) px(1) else px(32)).apply { marginEnd = px(10) })
            val body = LinearLayout(this@ChatActivity).apply { orientation = LinearLayout.VERTICAL }
            if (!grouped) body.addView(LinearLayout(this@ChatActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
                addView(TextView(this@ChatActivity).apply { text = m.nick + if (m.mine) " (você)" else ""; textSize = 13f; setTextColor(col); typeface = Typeface.DEFAULT_BOLD })
                addView(TextView(this@ChatActivity).apply { text = "  " + Trophies.agoMs(m.time); textSize = 10f; setTextColor(muted) })
            })
            body.addView(TextView(this@ChatActivity).apply { text = m.text; textSize = 13f; setTextColor(fg); setLineSpacing(0f, 1.1f) })
            row.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
            return row
        }
    }

    private fun nickColor(n: String, mine: Boolean): Int {
        if (mine) return accent
        val pal = intArrayOf(0xFF7B5CFF.toInt(), 0xFFFF5C9E.toInt(), 0xFFF2843A.toInt(), 0xFF2F8CFF.toInt(), 0xFFE5A50A.toInt(), 0xFF20A4B8.toInt(), 0xFFD04A4A.toInt())
        return pal[(n.hashCode() and 0x7fffffff) % pal.size]
    }
}
