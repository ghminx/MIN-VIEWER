package org.minviewer.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.webkit.*
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.concurrent.Executors

class TextActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var web: WebView
    private lateinit var controls: ViewerControls
    private lateinit var ai: DocumentAi
    private val name by lazy { requireNotNull(intent.getStringExtra("name")) }
    private val markdown by lazy { !name.endsWith(".txt", true) }
    private var formatted = false
    private var dark = false
    private var source: String? = null
    private var headings = emptyArray<String>()
    private lateinit var selectionBar: LinearLayout
    private var ready = false
    private var restoreY = 0

    override fun onCreate(state: Bundle?) {
        ThemePreferences.apply(this)
        super.onCreate(state)
        dark = state?.getBoolean("dark") ?: ThemePreferences.isDark(this)
        formatted = markdown && (state?.getBoolean("formatted") ?: (intent.getStringExtra("restore_encoding") != "raw"))
        restoreY = state?.getInt("y") ?: intent.getIntExtra("restore_y", 0)
        val actions = buildList<Pair<String, () -> Unit>> {
            if (markdown) {
                add("원문 보기" to { switchMode(false) })
                add("Markdown 보기" to { switchMode(true) })
            }
            add("다크 모드" to {
                dark = !dark
                web.evaluateJavascript("document.body.classList.toggle('dark', $dark)", null)
            })
            add("오픈소스 고지" to {
                AlertDialog.Builder(this@TextActivity).setTitle("오픈소스 고지")
                    .setMessage(assets.open("text/LICENSES.txt").bufferedReader().use { it.readText() })
                    .setPositiveButton("닫기", null).show()
            })
        }
        controls = ViewerControls(this, name, { finish() }, null, { outline() }, actions,
            enabledMenuItem = { ready }, selectedMenuItem = {
                when (it) {
                    "다크 모드" -> dark
                    "원문 보기" -> !formatted
                    "Markdown 보기" -> formatted
                    else -> false
                }
            })
        controls.listButton.contentDescription = "목차"
        controls.listButton.visibility = View.GONE
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.allowContentAccess = false
            settings.allowFileAccess = false
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            addJavascriptInterface(object {
                @JavascriptInterface fun selection(active: Boolean) = runOnUiThread {
                    if (!isDestroyed) selectionBar.visibility = if (active) View.VISIBLE else View.GONE
                }
                @JavascriptInterface fun copy(value: String) = runOnUiThread {
                    if (!hasWindowFocus()) return@runOnUiThread
                    if (value.length > 200000) return@runOnUiThread message("복사할 코드가 너무 깁니다.")
                    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("코드", value))
                    message("코드를 복사했습니다.")
                }
            }, "Reader")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val file = request.url.lastPathSegment
                    if (request.url.host != "reader.invalid" || file !in listOf("index.html", "vendor.js", "reader.js"))
                        return WebResourceResponse("text/plain", "UTF-8", null)
                    return WebResourceResponse(if (file == "index.html") "text/html" else "application/javascript",
                        "UTF-8", assets.open("text/$file"))
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (!isDestroyed && !isFinishing) render()
                }
            }
        }
        ai = DocumentAi(this, controls, web, { receive ->
            val y = web.scrollY
            web.evaluateJavascript("visibleText()") { value ->
                receive(runCatching {
                    val text = JSONTokener(value).nextValue() as? String
                    if (text.isNullOrBlank()) throw IOException("화면에 읽을 글이 없습니다.")
                    AiSource(y, text)
                })
            }
        }, { y -> web.post { web.scrollTo(0, y) } }, {}, lastNonConfigurationInstance,
            currentPage = { web.scrollY }, continuousText = true)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnApplyWindowInsetsListener { view, insets ->
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
            addView(controls)
            selectionBar = buildSelectionBar()
            addView(selectionBar)
            addView(ai.view, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        worker.execute {
            val result = runCatching { readText() }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                result.onSuccess {
                    source = it
                    web.loadUrl("https://reader.invalid/index.html")
                }.onFailure { controls.status.text = "열기 실패 · " + it.message }
            }
        }
    }

    private fun readText(): String {
        val limit = if (markdown) 1024 * 1024 else 4 * 1024 * 1024
        val bytes = (contentResolver.openInputStream(requireNotNull(intent.data)) ?: throw IOException("파일 접근 불가")).use {
            val buffer = ByteArray(limit + 1)
            var count = 0
            while (count < buffer.size) {
                val n = it.read(buffer, count, buffer.size - count)
                if (n < 0) break
                count += n
            }
            require(count <= limit) { "최대 ${limit / 1048576} MiB까지 지원합니다." }
            ByteBuffer.wrap(buffer, 0, count)
        }
        val bom = if (bytes.remaining() >= 2) bytes.getShort(0).toInt() and 65535 else 0
        val text = try {
            (if (bom == 0xfffe || bom == 0xfeff) Charsets.UTF_16 else Charsets.UTF_8)
                .newDecoder().decode(bytes).toString()
        } catch (e: CharacterCodingException) {
            if (bom == 0xfffe || bom == 0xfeff) throw IOException("잘못된 UTF-16 문서", e)
            charset("MS949").newDecoder().decode(bytes.rewind() as ByteBuffer).toString()
        }
        require('\u0000' !in text) { "바이너리 파일은 지원하지 않습니다." }
        return text.removePrefix("\uFEFF")
    }

    private fun switchMode(next: Boolean) {
        if (next == formatted) return
        ai.reset()
        restoreY = web.scrollY
        formatted = next
        render()
    }

    private fun render() {
        ready = false
        web.evaluateJavascript("show(${JSONObject.quote(source!!)},$formatted,$dark)") { json ->
            if (isDestroyed || isFinishing) return@evaluateJavascript
            if (!json.startsWith("[")) {
                controls.status.text = "표시 실패 · 문서를 확인해 주세요."
                return@evaluateJavascript
            }
            val titles = JSONArray(json)
            headings = Array(titles.length()) { titles.getString(it) }
            controls.listButton.visibility = if (headings.isEmpty()) View.GONE else View.VISIBLE
            controls.status.text = when {
                source.isNullOrEmpty() -> "빈 문서"
                formatted -> "Markdown"
                markdown -> "원문"
                else -> "TXT"
            }
            ready = true
            web.post { web.scrollTo(0, restoreY) }
            RecentDocuments(this).add(requireNotNull(intent.data), name)
            setResult(RESULT_OK, Intent().setData(intent.data).putExtra("name", name))
            ai.documentReady()
        }
    }

    private fun outline() {
        AlertDialog.Builder(this).setTitle("목차").setItems(headings) { _, index ->
            web.evaluateJavascript("jump($index)", null)
        }.show()
    }

    private fun buildSelectionBar() = LinearLayout(this).apply {
        visibility = View.GONE
        val ui = UiStyle(this@TextActivity)
        for ((label, task) in listOf("AI 요약" to "summary", "AI 설명" to "explain", "AI 번역" to "translate")) {
            val button = ui.button(label) {
                web.evaluateJavascript("getSelection().toString()") { value ->
                    val text = JSONTokener(value).nextValue() as? String
                    if (!text.isNullOrBlank()) {
                        web.evaluateJavascript("getSelection().removeAllRanges()", null)
                        ai.selected(text, web.scrollY, task)
                    }
                }
            }
            addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("dark", dark)
        out.putBoolean("formatted", formatted)
        out.putInt("y", web.scrollY)
    }

    override fun onPause() {
        if (ready) RecentDocuments(this).updateView(requireNotNull(intent.data), 0,
            if (formatted) "markdown" else "raw", 1f, y = web.scrollY)
        super.onPause()
    }

    @Deprecated("AI 패널 우선 닫기")
    override fun onBackPressed() {
        if (!ai.hide()) finish()
    }

    override fun onRetainNonConfigurationInstance() = ai.retain()
    override fun onDestroy() {
        worker.shutdownNow()
        ai.close(isChangingConfigurations)
        web.destroy()
        super.onDestroy()
    }
}
