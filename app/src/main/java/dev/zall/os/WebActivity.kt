package dev.zall.os

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.net.URLEncoder

/**
 * ZallWeb: navegador do ZallOS. Funciona no toque e no controle:
 * direcional/analógico = cursor · A = clicar · B = voltar · L/R = página anterior/seguinte
 * X = digitar endereço · Y = recarregar · START = página inicial · analógico direito ou cursor na borda = rolar
 */
class WebActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var bar: EditText
    private lateinit var prog: ProgressBar
    private lateinit var cursor: CursorView
    private val dirs = HashSet<Int>()
    private var holdAt = 0L
    private var ax = 0f; private var ay = 0f; private var sy = 0f; private var sx = 0f
    private var lastFrame = 0L

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val dp = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF121118.toInt()) }

        // barra: voltar, avançar, recarregar, endereço, início
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt()) }
        fun btn(t: String, f: () -> Unit) = TextView(this).apply {
            text = t; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = 14 * dp; setColor(0x22FFFFFF) }
            layoutParams = LinearLayout.LayoutParams((36 * dp).toInt(), (30 * dp).toInt()).apply { marginEnd = (5 * dp).toInt() }
            setOnClickListener { f() }
        }
        row.addView(btn("◀") { if (web.canGoBack()) web.goBack() })
        row.addView(btn("▶") { if (web.canGoForward()) web.goForward() })
        row.addView(btn("⟳") { web.reload() })
        bar = EditText(this).apply {
            setSingleLine(); textSize = 13f; setTextColor(Color.WHITE); setHintTextColor(0x88FFFFFF.toInt()); hint = Tr.t("Pesquise ou digite um endereço")
            imeOptions = EditorInfo.IME_ACTION_GO; setSelectAllOnFocus(true)
            setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
            background = GradientDrawable().apply { cornerRadius = 15 * dp; setColor(0x22FFFFFF); setStroke(1, 0x33FFFFFF) }
            layoutParams = LinearLayout.LayoutParams(0, (30 * dp).toInt(), 1f).apply { marginEnd = (5 * dp).toInt() }
            setOnEditorActionListener { _, _, _ -> go(text.toString()); true }
        }
        row.addView(bar)
        row.addView(btn("⌂") { home() })
        col.addView(row)
        prog = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; layoutParams = LinearLayout.LayoutParams(-1, (3 * dp).toInt()); progressTintList = android.content.res.ColorStateList.valueOf(0xFF5ED6C6.toInt())
        }
        col.addView(prog)

        web = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.useWideViewPort = true; settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true; settings.displayZoomControls = false
            settings.mediaPlaybackRequiresUserGesture = false
            // privacidade: sem acesso a arquivos do aparelho, sem localização, sem guardar formulários
            settings.allowFileAccess = false; settings.allowContentAccess = false
            settings.setGeolocationEnabled(false); @Suppress("DEPRECATION") settings.saveFormData = false
            settings.safeBrowsingEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(v: WebView, url: String, f: android.graphics.Bitmap?) { if (!bar.hasFocus()) bar.setText(shown(url)) }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(v: WebView, p: Int) { prog.progress = p; prog.visibility = if (p >= 100) View.INVISIBLE else View.VISIBLE }
            }
        }
        col.addView(web)

        val root = FrameLayout(this)
        root.addView(col)
        cursor = CursorView(this)
        root.addView(cursor, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        web.post { cursor.x0 = web.width / 2f; cursor.y0 = web.top + web.height / 2f; cursor.invalidate() }

        val url = intent?.dataString
        if (url != null) web.loadUrl(url) else home()
    }

    override fun onPause() { web.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }
    override fun onDestroy() {
        Choreographer.getInstance().removeFrameCallback(frame)
        // navegação privada: ao fechar o ZallWeb apaga histórico, cache, cookies e dados dos sites
        runCatching { web.clearHistory(); web.clearCache(true); web.clearFormData() }
        runCatching { android.webkit.CookieManager.getInstance().removeAllCookies(null); android.webkit.CookieManager.getInstance().flush() }
        runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
        web.destroy(); super.onDestroy()
    }

    private fun shown(url: String) = if (url.startsWith("data:") || url == HOME_URL) "" else url

    private fun go(q0: String) {
        val q = q0.trim(); if (q.isEmpty()) return
        val url = when {
            Regex("^[a-z]+://", RegexOption.IGNORE_CASE).containsMatchIn(q) -> q
            !q.contains(' ') && Regex("^[\\w-]+(\\.[\\w-]+)+(:\\d+)?(/.*)?$").matches(q) -> "https://$q"
            else -> "https://duckduckgo.com/?q=" + URLEncoder.encode(q, "UTF-8")
        }
        web.loadUrl(url); bar.clearFocus(); hideKeys(); web.requestFocus()
    }

    private fun home() { web.loadDataWithBaseURL(HOME_URL, if (!Tr.en) HOME else HOME.replace("Direcional move o cursor · A clica · X digita o endereço", Tr.t("Direcional move o cursor · A clica · X digita o endereço")).replace(">Detonados<", ">" + Tr.t("Detonados") + "<").replace("placeholder=\"Pesquisar na web\"", "placeholder=\"Search the web\"").replace(">Ir</button>", ">Go</button>").replace("Wikipédia", "Wikipedia").replace("pt.wikipedia.org", "en.wikipedia.org").replace("<html>", "<html lang=\"en\">"), "text/html", "utf-8", null); bar.setText("") }

    private fun hideKeys() { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(bar.windowToken, 0) }
    private fun editUrl() { bar.requestFocus(); bar.selectAll(); (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(bar, InputMethodManager.SHOW_IMPLICIT) }

    // ---------- controle ----------
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        if (bar.hasFocus()) {
            // digitando: B/voltar sai da barra, o resto é do teclado
            if (e.action == KeyEvent.ACTION_DOWN && (k == KeyEvent.KEYCODE_BUTTON_B || k == KeyEvent.KEYCODE_BACK)) { bar.clearFocus(); hideKeys(); web.requestFocus(); return true }
            return super.dispatchKeyEvent(e)
        }
        val down = e.action == KeyEvent.ACTION_DOWN
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down) {
                    if (dirs.isEmpty()) holdAt = SystemClock.uptimeMillis(); dirs += k
                    // toque rápido: um passo fixo (segurar continua acelerando)
                    if (e.repeatCount == 0) { val st = 12 * resources.displayMetrics.density
                        when (k) { KeyEvent.KEYCODE_DPAD_UP -> cursor.y0 -= st; KeyEvent.KEYCODE_DPAD_DOWN -> cursor.y0 += st; KeyEvent.KEYCODE_DPAD_LEFT -> cursor.x0 -= st; else -> cursor.x0 += st }
                        cursor.x0 = cursor.x0.coerceIn(web.left.toFloat(), web.right - 1f); cursor.y0 = cursor.y0.coerceIn(web.top.toFloat(), web.bottom - 1f); cursor.invalidate() }
                } else dirs -= k
                kick(); return true
            }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (down && e.repeatCount == 0) click(); return true }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { if (down && e.repeatCount == 0) { if (web.canGoBack()) web.goBack() else finish() }; return true }
            KeyEvent.KEYCODE_BUTTON_L1 -> { if (down && web.canGoBack()) web.goBack(); return true }
            KeyEvent.KEYCODE_BUTTON_R1 -> { if (down && web.canGoForward()) web.goForward(); return true }
            KeyEvent.KEYCODE_BUTTON_X -> { if (down) editUrl(); return true }
            KeyEvent.KEYCODE_BUTTON_Y -> { if (down) web.reload(); return true }
            KeyEvent.KEYCODE_BUTTON_START -> { if (down) home(); return true }
            KeyEvent.KEYCODE_BUTTON_L2 -> { if (down) wheel(0f, 6f); return true }
            KeyEvent.KEYCODE_BUTTON_R2 -> { if (down) wheel(0f, -6f); return true }
            KeyEvent.KEYCODE_BUTTON_SELECT -> { if (down) finish(); return true }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK && e.action == MotionEvent.ACTION_MOVE) {
            fun dz(v: Float) = if (kotlin.math.abs(v) < 0.15f) 0f else v
            ax = dz(e.getAxisValue(MotionEvent.AXIS_X)); ay = dz(e.getAxisValue(MotionEvent.AXIS_Y))
            sx = dz(e.getAxisValue(MotionEvent.AXIS_Z)); sy = dz(e.getAxisValue(MotionEvent.AXIS_RZ))
            // cruz que chega como eixo (alguns controles)
            val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X); val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
            if (hx != 0f || hy != 0f) { if (ax == 0f) ax = hx; if (ay == 0f) ay = hy }
            kick(); return true
        }
        return super.onGenericMotionEvent(e)
    }

    private var running = false
    private fun kick() { if (!running) { running = true; lastFrame = 0L; Choreographer.getInstance().postFrameCallback(frame) } }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            val now = t / 1_000_000
            val dt = if (lastFrame == 0L) 16f else (now - lastFrame).coerceIn(1, 50).toFloat(); lastFrame = now
            val dp = resources.displayMetrics.density
            var vx = ax; var vy = ay
            if (KeyEvent.KEYCODE_DPAD_LEFT in dirs) vx = -1f; if (KeyEvent.KEYCODE_DPAD_RIGHT in dirs) vx = 1f
            if (KeyEvent.KEYCODE_DPAD_UP in dirs) vy = -1f; if (KeyEvent.KEYCODE_DPAD_DOWN in dirs) vy = 1f
            // direcional acelera enquanto segura; analógico segue a força
            val held = if (dirs.isEmpty()) 0f else ((SystemClock.uptimeMillis() - holdAt) / 600f).coerceAtMost(1.6f)
            val speed = (0.18f + held * 0.32f) * dp * dt
            val l = web.left.toFloat(); val top = web.top.toFloat(); val r = web.right.toFloat() - 1; val bot = web.bottom.toFloat() - 1
            val nx = cursor.x0 + vx * speed; val ny = cursor.y0 + vy * speed
            // encostou na borda: rola a página
            val edgeY = if (ny > bot && vy > 0) -1f else if (ny < top && vy < 0) 1f else 0f
            val edgeX = if (nx > r && vx > 0) -1f else if (nx < l && vx < 0) 1f else 0f
            cursor.x0 = nx.coerceIn(l, r); cursor.y0 = ny.coerceIn(top, bot)
            if (edgeX != 0f || edgeY != 0f) wheel(edgeX * 0.5f * dt / 16f, edgeY * 0.5f * dt / 16f)
            if (sx != 0f || sy != 0f) wheel(-sx * 0.6f * dt / 16f, -sy * 0.6f * dt / 16f)
            cursor.invalidate()
            if (vx != 0f || vy != 0f || sx != 0f || sy != 0f) Choreographer.getInstance().postFrameCallback(this) else running = false
        }
    }

    /** toque de verdade onde o cursor está (funciona em links, botões e campos de texto) */
    private fun click() {
        val x = cursor.x0 - web.left; val y = cursor.y0 - web.top
        val t = SystemClock.uptimeMillis()
        fun ev(a: Int, at: Long) = MotionEvent.obtain(t, at, a, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        web.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, t).also { }).also { }
        web.postDelayed({ val up = ev(MotionEvent.ACTION_UP, SystemClock.uptimeMillis()); web.dispatchTouchEvent(up); up.recycle() }, 40)
        cursor.pulse()
    }

    /** rolagem como a roda do mouse, no ponto do cursor (rola também caixas internas da página) */
    private fun wheel(h: Float, v: Float) {
        val x = cursor.x0 - web.left; val y = cursor.y0 - web.top
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; setAxisValue(MotionEvent.AXIS_VSCROLL, v); setAxisValue(MotionEvent.AXIS_HSCROLL, -h) })
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, MotionEvent.ACTION_SCROLL, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        web.dispatchGenericMotionEvent(e); e.recycle()
    }

    /** a setinha do cursor */
    class CursorView(ctx: Context) : View(ctx) {
        var x0 = 0f; var y0 = 0f
        private var pulseAt = 0L
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF15131B.toInt(); style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5ED6C6.toInt(); style = Paint.Style.STROKE }
        init { isClickable = false; isFocusable = false }
        fun pulse() { pulseAt = SystemClock.uptimeMillis(); invalidate() }
        override fun onTouchEvent(e: MotionEvent) = false
        override fun onDraw(c: Canvas) {
            val d = resources.displayMetrics.density
            val age = SystemClock.uptimeMillis() - pulseAt
            if (age < 300) { ring.strokeWidth = 2.5f * d; ring.alpha = (255 * (1 - age / 300f)).toInt(); c.drawCircle(x0, y0, (6 + age / 18f) * d, ring); postInvalidateOnAnimation() }
            val s = d * 1.1f
            val p = Path().apply { moveTo(x0, y0); lineTo(x0, y0 + 17 * s); lineTo(x0 + 4.5f * s, y0 + 13 * s); lineTo(x0 + 8 * s, y0 + 20 * s)
                lineTo(x0 + 10.5f * s, y0 + 19 * s); lineTo(x0 + 7.2f * s, y0 + 12 * s); lineTo(x0 + 12.5f * s, y0 + 12 * s); close() }
            line.strokeWidth = 2.2f * d
            c.drawPath(p, line); c.drawPath(p, fill)
        }
    }

    companion object {
        const val HOME_URL = "https://zallweb.local/"
        private val HOME = """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>
body{margin:0;background:#121118;color:#F4F1E8;font-family:sans-serif;display:flex;flex-direction:column;align-items:center;justify-content:center;min-height:100vh}
h1{font-size:34px;margin:0 0 4px;letter-spacing:1px}h1 b{color:#5ED6C6}p{margin:0 0 18px;color:#9AA0AC;font-size:13px}
form{display:flex;width:86%;max-width:520px}input{flex:1;border:0;border-radius:22px 0 0 22px;padding:12px 16px;font-size:15px;background:#22212b;color:#fff;outline:none}
button{border:0;border-radius:0 22px 22px 0;padding:0 18px;background:#5ED6C6;color:#101216;font-weight:800;font-size:14px}
.g{display:grid;grid-template-columns:repeat(4,1fr);gap:10px;margin-top:20px;width:86%;max-width:520px}
.g a{display:block;text-align:center;padding:12px 4px;border-radius:14px;background:#1d1c25;color:#F4F1E8;text-decoration:none;font-size:12px;font-weight:700}
.g a span{display:block;font-size:20px;margin-bottom:4px}</style></head><body>
<h1>Zall<b>Web</b></h1><p>Direcional move o cursor · A clica · X digita o endereço</p>
<form action="https://duckduckgo.com/"><input name="q" placeholder="Pesquisar na web"><button>Ir</button></form>
<div class="g"><a href="https://retroachievements.org/"><span>🏆</span>RetroAchievements</a><a href="https://hh.gbdev.io/"><span>🕹️</span>Homebrew Hub</a>
<a href="https://pt.wikipedia.org/"><span>📚</span>Wikipédia</a><a href="https://m.youtube.com/"><span>▶️</span>YouTube</a>
<a href="https://www.gamefaqs.com/"><span>🗺️</span>Detonados</a><a href="https://github.com/zall-os/ZallOS"><span>⭐</span>ZallOS</a>
<a href="https://www.reddit.com/r/SBCGaming/"><span>💬</span>SBCGaming</a><a href="https://archive.org/"><span>🗄️</span>Archive</a></div></body></html>"""
    }
}
