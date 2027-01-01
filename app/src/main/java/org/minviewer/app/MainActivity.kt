package org.minviewer.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.AbsListView
import android.view.ViewGroup
import android.graphics.Bitmap
import android.util.LruCache
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var container: LinearLayout
    private lateinit var home: HomeScreen
    private lateinit var recent: RecentDocuments
    private var openingRecent = false
    private lateinit var content: FrameLayout
    private lateinit var listPanel: LinearLayout
    private lateinit var list: ListView
    private var browser: WebView? = null
    private lateinit var emptyMessage: TextView
    private lateinit var indicator: TextView
    private var hwpCanSearch = false
    private var hwpCanNext = false
    private lateinit var viewerControls: ViewerControls
    private var documentAi: DocumentAi? = null
    private var documentUri: Uri? = null
    private var pageCount = 0
    private var pageIndex = 0
    private var listVisible = false
    private val hwpThumbnails=object:LruCache<Int,Bitmap>(4*1024*1024){override fun sizeOf(key:Int,value:Bitmap)=value.allocationByteCount}
    private val pendingThumbnails=mutableSetOf<Int>()
    private val failedThumbnails=mutableSetOf<Int>()
    private var ready = false
    private var browserGeneration = 0
    private var pendingWebDocument = false
    private var selectedName = ""
    private var resumeAfterOffice = false
    private var autoOpenOffice = false
    private var incomingMimeType: String? = null
    private var loadGeneration = 0
    private var hwpMode = "single"
    private var hwpViewing = PageViewing()
    private var hwpZoom = 1f
    private var hwpInkSnapshot:HwpPdfSnapshot?=null
    private var hwpInkPreparing=false
    private var hwpEncrypted=false
    private var hwpInkError:String?=null
    private var hwpSearchMessage = ""
    private var hwpSearchQuery = ""
    private var pendingHwpZoomRestore = false
    private var swipeX = 0f
    private var swipeY = 0f
    private var swipeDocument = false
    private var swipeMultiTouch = false
    private var hwpDragging = false
    private var hwpTextSelecting = false
    private var hwpVelocity: android.view.VelocityTracker? = null
    private var panelGeneration = 0
    private var panelChanging = false
    private val tapDetector by lazy {
        android.view.GestureDetector(this,object:android.view.GestureDetector.SimpleOnGestureListener(){
            override fun onSingleTapConfirmed(event:MotionEvent):Boolean {
                val view=browser?:return false
                if(hwpViewing.scrolling||hwpZoom>1.01f||pageCount==0)return false
                val location=IntArray(2);view.getLocationOnScreen(location)
                val x=event.rawX-location[0]
                val direction=ViewerControls.pageTapDirection(x,view.width)
                if(direction!=0)movePage(direction)
                return true
            }
        })
    }
    @Volatile private var documentSource: DocumentSource? = null

    private data class DocumentSource(val token: String, val uri: Uri)

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePreferences.apply(this)
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (ThemePreferences.isDark(this)) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        documentUri = savedInstanceState?.getString("uri")?.let(Uri::parse)
        selectedName = savedInstanceState?.getString("name") ?: ""
        resumeAfterOffice = savedInstanceState?.getBoolean("resumeAfterOffice") ?: false
        pageIndex = if (savedInstanceState?.getBoolean("mobileWord") == true) savedInstanceState.getInt("originalWordPage")
            else savedInstanceState?.getInt("page") ?: 0
        listVisible = savedInstanceState?.getBoolean("list") ?: false
        hwpMode = savedInstanceState?.getString("hwpMode")?.takeIf { it in listOf("continuous", "single", "spread") } ?: "single"
        hwpZoom = 1f
        recent = RecentDocuments(this)
        buildScreen()
        home.restoreState(savedInstanceState)
        if (savedInstanceState == null) receiveDocument(intent)
        else if (!resumeAfterOffice) loadDocument()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveDocument(intent)
    }

    private fun receiveDocument(incoming: Intent) {
        documentAi?.reset()
        viewerControls.closeSearch()
        val uri = when (incoming.action) {
            Intent.ACTION_VIEW -> incoming.data
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val stream = if (android.os.Build.VERSION.SDK_INT >= 33) incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else incoming.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri
                stream ?: incoming.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
            }
            else -> return
        }
        loadGeneration++
        pendingWebDocument = false
        documentSource = null
        pageCount = 0
        list.adapter = null
        hwpCanSearch = false
        hwpCanNext = false
        if (ready) browser?.evaluateJavascript("window.resetDocument()", null)
        if (uri?.scheme != "content") {
            documentUri = null
            indicator.text = "공유된 파일을 열 수 없습니다"
            Toast.makeText(this, "공유된 파일을 열 수 없습니다", Toast.LENGTH_LONG).show()
            return
        }
        documentUri = uri
        openingRecent = false
        releaseBrowser()
        incomingMimeType = incoming.type
        pageIndex = 0
        hwpMode = "single"
        hwpZoom = 1f
        resumeAfterOffice = false
        autoOpenOffice = true
        loadDocument()
    }

    private fun buildScreen() {
        container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        viewerControls = ViewerControls(this, "문서", { showHome() }, { if (hwpCanSearch) searchHwp() },
            { documentAi?.hide();listVisible = !listVisible; updateLayout() },
            listOf("한쪽 보기" to { changeHwpMode("single") }, "두쪽 보기" to { changeHwpMode("spread") },
                "페이지 넘김" to { changeHwpViewing(hwpViewing.copy(scrolling=false)) }, "세로 스크롤" to { changeHwpViewing(hwpViewing.copy(scrolling=true)) }, "첫 페이지를 표지로 보기" to { changeHwpViewing(hwpViewing.copy(cover=!hwpViewing.cover)) },
                "다음 검색 결과" to { nextHwpSearchResult() },
                "다른 파일 열기" to { pickDocument() }),
            selectedMenuItem={name->when(name){"한쪽 보기"->hwpColumns()==1;"두쪽 보기"->hwpColumns()==2;"페이지 넘김"->!hwpViewing.scrolling;"세로 스크롤"->hwpViewing.scrolling;"첫 페이지를 표지로 보기"->hwpViewing.cover;else->false}},
            enabledMenuItem={name->when(name){"두쪽 보기"->pageCount>0&&resources.configuration.screenWidthDp>resources.configuration.screenHeightDp;"다음 검색 결과"->hwpCanNext;else->pageCount>0}},onFit={resetHwpZoom();showPage(pageIndex)})
        indicator = viewerControls.status
        viewerControls.setLocationAction {viewerControls.showPageJump(pageIndex,pageCount)}
        container.addView(viewerControls)
        content = FrameLayout(this)
        list = ListView(this).apply {
            setOnItemClickListener { _, _, position, _ ->
                pageIndex = position
                showPage(position)
                if (!UiStyle(this@MainActivity).useSidePanel()) { listVisible = false; updateLayout() }
            }
        }
        listPanel=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;visibility=View.GONE;setBackgroundColor(UiStyle(this@MainActivity).background);addView(list,LinearLayout.LayoutParams(-1,0,1f))}
        viewerControls.setListNavigation {documentAi?.hide();listVisible=true;updateLayout()}
        content.addView(listPanel)
        emptyMessage = TextView(this).apply { text = "파일을 선택해 주세요."; setPadding(24, 24, 24, 24) }
        content.addView(emptyMessage, FrameLayout.LayoutParams(-1, -1))
        documentAi=DocumentAi(this,viewerControls,content,{receive->
            val view=browser
            val generation=loadGeneration
            val index=pageIndex
            if(view==null||pageCount==0)receive(Result.failure(java.io.IOException("문서를 먼저 열어 주세요.")))
            else view.evaluateJavascript("window.readAiPage($index)") {value->
                if(generation==loadGeneration&&!isDestroyed&&!isFinishing)receive(runCatching {
                    val source=JSONObject(value)
                    if(source.has("error"))throw java.io.IOException(source.getString("error"))
                    AiSource(source.getInt("page"),source.getString("text"))
                })
            }
        },{page->showPage(page)},{listVisible=false;listPanel.visibility=View.GONE;updateLayout()},lastNonConfigurationInstance,currentPage={pageIndex})
        container.addView(documentAi!!.view, LinearLayout.LayoutParams(-1, 0, 1f))
        home = HomeScreen(this, recent, { pickDocument() }, { noteId -> startActivityForResult(Intent(this, PdfNotesActivity::class.java).putExtra("note_id",noteId), 4) }, { id -> startActivityForResult(Intent(this, ImportedDocumentManageActivity::class.java).putExtra("import_id",id),4) }) { item ->
            openingRecent = true
            documentUri = item.uri
            incomingMimeType = null
            pageIndex = if (item.mode == "mobile-word") item.x else item.page
            hwpMode = item.mode.takeIf { it in listOf("continuous", "single", "spread") } ?: "single"
            hwpZoom = item.zoom
            autoOpenOffice = true
            loadDocument()
        }
        setContentView(FrameLayout(this).apply {
            addView(container)
            addView(home)
        })
        if (documentUri != null || resumeAfterOffice) home.visibility = View.GONE
        else container.visibility = View.GONE
        updateLayout()
    }

    private fun hwpColumns()=hwpViewing.columns(resources.configuration.screenWidthDp,resources.configuration.screenHeightDp)

    private fun applyHwpViewing() {
        hwpMode=if(hwpColumns()==2)"spread"else if(hwpViewing.scrolling)"continuous"else"single"
        browser?.evaluateJavascript("window.setHwpMode(${JSONObject.quote(hwpMode)},$pageIndex,${hwpViewing.cover},${!hwpViewing.scrolling})",null)
    }

    private fun changeHwpMode(value: String) = changeHwpViewing(hwpViewing.copy(landscapePages=if(value=="spread")2 else 1))

    private fun changeHwpViewing(value: PageViewing) {
        if(pageCount<=0)return
        hwpViewing=value
        documentUri?.let {value.save(this,it)}
        resetHwpZoom()
        applyHwpViewing()
    }

    private fun resetHwpZoom() {
        if(hwpZoom!=1f)browser?.zoomBy(1f/hwpZoom)
        hwpZoom=1f
        showHwpPosition()
    }

    private fun showHome() {
        documentAi?.reset()
        hwpInkSnapshot?.let {it.close();PdfInkStore.io.execute{it.directory.deleteRecursively()}};hwpInkSnapshot=null
        hwpInkPreparing=false
        viewerControls.closeSearch()
        loadGeneration++
        viewerControls.setDocumentNotice("")
        documentUri = null
        documentSource = null
        resumeAfterOffice = false
        releaseBrowser()
        home.refresh()
        home.visibility = View.VISIBLE
        container.visibility = View.GONE
    }

    @Deprecated("Android 뒤로 이동 처리")
    override fun onBackPressed() {
        if(documentAi?.hide()==true)return
        if(home.visibility!=View.VISIBLE&&viewerControls.searchIsOpen)viewerControls.closeSearch()
        else if (home.visibility == View.VISIBLE) super.onBackPressed() else showHome()
    }

    private fun createBrowser() {
        if (browser != null) return
        val generation = ++browserGeneration
        pendingHwpZoomRestore = kotlin.math.abs(hwpZoom - 1f) > 0.005f
        browser = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.domStorageEnabled = false
            addJavascriptInterface(EngineBridge(generation), "Android")
            webViewClient = object : WebViewClient() {
                override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
                    if (generation != browserGeneration || pageCount == 0 || pendingHwpZoomRestore ||
                        !(selectedName.endsWith(".hwp", true) || selectedName.endsWith(".hwpx", true))) return
                    hwpZoom = newScale / resources.displayMetrics.density
                    showHwpPosition()
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val uri = request.url
                    if (uri.scheme != "https" || uri.host != "appassets.androidplatform.net" || uri.path?.contains("..") == true) {
                        return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                    }
                    val path = uri.path?.removePrefix("/") ?: ""
                    if (path.startsWith("document/")) {
                        val source = documentSource
                        if (source == null || path != "document/${source.token}") {
                            return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                        }
                        return try {
                            val stream = contentResolver.openInputStream(source.uri) ?: throw java.io.FileNotFoundException()
                            WebResourceResponse("application/octet-stream", null, 200, "OK", mapOf("Cache-Control" to "no-store"), stream)
                        } catch (_: java.io.IOException) {
                            WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                        } catch (_: SecurityException) {
                            // URI 재전달 오류는 비동기 UI 콜백 내부에서 처리
                            WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                        }
                    }
                    val mime = when (path.substringAfterLast('.', "")) {
                        "html" -> "text/html"
                        "js", "mjs" -> "text/javascript"
                        "wasm" -> "application/wasm"
                        else -> "application/octet-stream"
                    }
                    return try {
                        WebResourceResponse(mime, null, assets.open(path))
                    } catch (_: java.io.IOException) {
                        WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                    }
                }
            }
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if ((right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) &&
                    ready && pageCount > 0 && !panelChanging) {
                    post { if (generation == browserGeneration && !isDestroyed && !panelChanging) {resetHwpZoom();applyHwpViewing()} }
                }
            }
        }
        emptyMessage.visibility = View.GONE
        browser?.let { content.addView(it,0,FrameLayout.LayoutParams(-1,-1)) }
        updateLayout()
        browser?.loadUrl("https://appassets.androidplatform.net/index.html")
    }

    private fun releaseBrowser() {
        panelGeneration++
        panelChanging=false
        hwpVelocity?.recycle();hwpVelocity=null
        pendingWebDocument = false
        ready = false
        browserGeneration++
        browser?.let {
            content.removeView(it)
            it.removeJavascriptInterface("Android")
            it.destroy()
        }
        browser = null
        emptyMessage.visibility = View.VISIBLE
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if(documentAi?.ownsTouch(event)==true)return super.dispatchTouchEvent(event)
        if (hwpTextSelecting) return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeX = event.rawX
                swipeY = event.rawY
                swipeMultiTouch = false
                hwpDragging = false
                hwpVelocity?.recycle()
                hwpVelocity = android.view.VelocityTracker.obtain()
                val view = browser
                val location = IntArray(2)
                view?.getLocationOnScreen(location)
                swipeDocument = !(listVisible && !UiStyle(this).useSidePanel()) && view != null && view.visibility == View.VISIBLE &&
                    swipeX >= location[0] && swipeX < location[0] + view.width &&
                    swipeY >= location[1] && swipeY < location[1] + view.height
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                swipeMultiTouch = true
                if(hwpDragging)browser?.evaluateJavascript("window.cancelHwpPageDrag()",null)
                hwpDragging=false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx=event.rawX-swipeX;val dy=event.rawY-swipeY
                if(swipeDocument&&!swipeMultiTouch&&!hwpViewing.scrolling&&hwpZoom<=1.01f&&
                    event.getToolType(0)==MotionEvent.TOOL_TYPE_FINGER&&
                    (hwpDragging||kotlin.math.abs(dx)>android.view.ViewConfiguration.get(this).scaledTouchSlop&&kotlin.math.abs(dx)>kotlin.math.abs(dy)*1.25f)) {
                    if(!hwpDragging){
                        val cancel=MotionEvent.obtain(event);cancel.action=MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel);tapDetector.onTouchEvent(cancel);cancel.recycle()
                    }
                    hwpDragging=true
                    browser?.evaluateJavascript("window.dragHwpPage(${dx/resources.displayMetrics.density})",null)
                }
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.rawX - swipeX
                if(hwpDragging){
                    hwpVelocity?.addMovement(event);hwpVelocity?.computeCurrentVelocity(1000)
                    val speed=hwpVelocity?.xVelocity?:0f
                    val commit=kotlin.math.abs(dx)>((browser?.width?:1)*.18f)||
                        kotlin.math.abs(dx)>48*resources.displayMetrics.density&&kotlin.math.abs(speed)>600*resources.displayMetrics.density&&speed*dx>0
                    val width=(browser?.width?:1).toFloat()
                    val duration=(((width-kotlin.math.abs(dx)).coerceAtLeast(0f)/maxOf(kotlin.math.abs(speed),width*4f))*1000).toLong().coerceIn(100,260)
                    if(commit)movePage(if(dx<0)1 else -1,duration)else browser?.evaluateJavascript("window.cancelHwpPageDrag()",null)
                    hwpDragging=false;hwpVelocity?.recycle();hwpVelocity=null
                    return true
                }
                hwpVelocity?.recycle();hwpVelocity=null
            }
            MotionEvent.ACTION_CANCEL -> {if(hwpDragging)browser?.evaluateJavascript("window.cancelHwpPageDrag()",null);hwpDragging=false;hwpVelocity?.recycle();hwpVelocity=null}
        }
        hwpVelocity?.addMovement(event)
        if(hwpDragging)return true
        if(swipeDocument&&event.getToolType(0)==MotionEvent.TOOL_TYPE_FINGER)tapDetector.onTouchEvent(event)
        return super.dispatchTouchEvent(event)
    }

    private fun windowWidthDp() = resources.configuration.screenWidthDp

    private fun updateLayout() {
        val wide = UiStyle(this).useSidePanel()
        if(listVisible&&listPanel.visibility!=View.VISIBLE)viewerControls.attachListNavigation(listPanel,pageIndex,pageCount){showPage(it)}
        val width=((if(wide)200f else windowWidthDp().toFloat())*resources.displayMetrics.density).toInt()
        val wasVisible=listPanel.visibility==View.VISIBLE
        listPanel.animate().cancel()
        listPanel.layoutParams=FrameLayout.LayoutParams(width,-1)
        if(listVisible){if(!wasVisible)listPanel.translationX=-width.toFloat();listPanel.visibility=View.VISIBLE}
        val generation=++panelGeneration
        val view=browser
        val oldLocation=IntArray(2);view?.getLocationOnScreen(oldLocation)
        val applyLayout={
            if(generation==panelGeneration){
                panelChanging=true
                view?.layoutParams=FrameLayout.LayoutParams(-1,-1).apply{leftMargin=if(wide&&listVisible)width else 0}
                listPanel.animate().translationX(if(listVisible)0f else -width.toFloat()).setDuration(280)
                    .withEndAction{if(generation==panelGeneration&&!listVisible)listPanel.visibility=View.GONE}.start()
                if(view!=null&&ready&&pageCount>0){
                    val observer=object:android.view.ViewTreeObserver.OnPreDrawListener {
                        var dispatched=false
                        var complete=false
                        override fun onPreDraw():Boolean {
                            if(generation!=panelGeneration||browser!==view){view.viewTreeObserver.removeOnPreDrawListener(this);return true}
                            if(complete){view.viewTreeObserver.removeOnPreDrawListener(this);panelChanging=false;return true}
                            if(!dispatched){
                                dispatched=true
                                val next=IntArray(2);view.getLocationOnScreen(next)
                                val scale=resources.displayMetrics.density*hwpZoom
                                view.evaluateJavascript("window.resizeHwpPages($pageIndex,${(oldLocation[0]-next[0])/scale},${(oldLocation[1]-next[1])/scale},true)") {
                                    complete=true;view.invalidate()
                                }
                            }
                            return false
                        }
                    }
                    view.viewTreeObserver.addOnPreDrawListener(observer)
                    view.requestLayout()
                }else panelChanging=false
            }
        }
        if(view!=null&&ready&&pageCount>0)view.evaluateJavascript("window.beginHwpViewportChange()"){applyLayout()}
        else applyLayout()
    }

    private fun pickDocument() {
        viewerControls.closeSearch()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, 1)
    }

    @Deprecated("Android 파일 선택 결과 처리")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if(requestCode==42) {
            val uri=if(resultCode==RESULT_OK)data?.data else null
            if(uri!=null) {
                documentUri?.let(recent::remove)
                documentUri=uri
                recent.add(uri,data?.getStringExtra("name") ?: selectedName)
                incomingMimeType=null
                autoOpenOffice=true
                loadDocument()
            }
            return
        }
        if (requestCode == 4) { home.refresh(); return }
        if (requestCode == 2 || requestCode == 3) {
            if (requestCode == 3 && data?.getBooleanExtra("password_cancelled", false) == true) {
                openingRecent = false
                resumeAfterOffice = false
                showHome()
                return
            }
            if (resultCode == RESULT_OK) data?.data?.let {
                if(requestCode==3&&it.authority in listOf("$packageName.pdfnotes","$packageName.imports")) {
                    documentUri?.takeIf {previous->previous!=it}?.let(recent::remove)
                }
                recent.add(it, data.getStringExtra("name") ?: selectedName)
                if (data.hasExtra("view_page")) recent.updateView(it, data.getIntExtra("view_page", 0),
                    data.getStringExtra("view_mode") ?: "", data.getFloatExtra("view_zoom", 1f),
                    data.getIntExtra("view_x", 0), data.getIntExtra("view_y", 0))
            }
            val failedRecent = openingRecent && resultCode != RESULT_OK
            openingRecent = false
            if (requestCode == 3) resumeAfterOffice = false
            showHome()
            if (failedRecent) {
                AlertDialog.Builder(this).setMessage("문서를 열 수 없습니다. 파일을 다시 선택해 주세요.")
                    .setNegativeButton("취소", null).setPositiveButton("다시 선택") { _, _ -> showHome(); pickDocument() }.show()
            }
            return
        }
        if (requestCode != 1 || resultCode != RESULT_OK) return
        releaseBrowser()
        documentUri = data?.data ?: return
        val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (data.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0 && flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
            try { contentResolver.takePersistableUriPermission(documentUri!!, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) { }
        }
        openingRecent = false
        incomingMimeType = null
        pageIndex = 0
        hwpMode = "single"
        hwpZoom = 1f
        autoOpenOffice = true
        loadDocument()
    }

    private fun loadDocument() {
        val uri = documentUri ?: return
        hwpThumbnails.evictAll();pendingThumbnails.clear();failedThumbnails.clear()
        viewerControls.setDocumentNotice("")
        hwpSearchMessage = ""
        home.visibility = View.GONE
        container.visibility = View.VISIBLE
        pendingWebDocument = false
        val launchOffice = autoOpenOffice
        autoOpenOffice = false
        hwpInkSnapshot?.let {it.close();PdfInkStore.io.execute {it.directory.deleteRecursively()}};hwpInkSnapshot=null
        hwpInkPreparing=false;hwpEncrypted=false;hwpInkError=null
        documentUri?.let {hwpViewing=PageViewing.load(this,it)}
        val generation = ++loadGeneration
        val requestMimeType = incomingMimeType
        val source = DocumentSource(UUID.randomUUID().toString(), uri)
        documentSource = source
        pageCount = 0
        list.adapter = null
        indicator.text = "불러오는 중"
        hwpCanSearch = false
        hwpCanNext = false
        if (ready) browser?.evaluateJavascript("window.resetDocument()", null)
        worker.execute {
            try {
                val displayName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
                val mimeType = requestMimeType ?: contentResolver.getType(uri)
                val extensionFromMime = when (mimeType?.lowercase()) {
                    "text/markdown", "text/x-markdown" -> if (DocumentAi.enabled) "md" else null
                    "text/plain" -> if (DocumentAi.enabled) "txt" else null
                    "application/pdf" -> "pdf"
                    "text/csv", "text/comma-separated-values", "application/csv", "application/x-csv" -> "csv"
                    "application/x-hwp", "application/haansofthwp", "application/vnd.hancom.hwp" -> "hwp"
                    "application/vnd.hancom.hwpx", "application/hwp+zip" -> "hwpx"
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
                    else -> null
                }
                val name = if (!displayName.isNullOrBlank() && '.' in displayName) displayName
                    else if (extensionFromMime != null) "${displayName ?: "document"}.$extensionFromMime"
                    else displayName ?: "document"
                runOnUiThread {
                    if (generation == loadGeneration && !isDestroyed && !isFinishing) {
                        try {
                            selectedName = name
                            viewerControls.setTitle(name)
                            val saved = if (openingRecent) recent.all().firstOrNull { it.uri == uri } else null
                            val extension = name.substringAfterLast('.', "").lowercase()
                            val hwpPreview=extension in listOf("hwp","hwpx") && uri.authority!="$packageName.imports"
                            if(hwpPreview) {
                                hwpViewing=PageViewing(scrolling=true)
                                viewerControls.setPreview {
                                    startDocumentImport(this,uri,name)
                                }
                            } else viewerControls.clearPreview()
                            val isOffice = extension in listOf("docx", "xlsx", "pptx")
                            val textFile = DocumentAi.enabled && extension in listOf("md", "markdown", "txt")
                            if ((extension == "csv" || textFile) && launchOffice) {
                                releaseBrowser()
                                documentSource = null
                                documentUri = null
                                indicator.text = if (textFile) "텍스트 보기" else "CSV 보기"
                                val reader = if (textFile) Intent().setClassName(this, "org.minviewer.app.TextActivity")
                                    else Intent(this, CsvActivity::class.java)
                                @Suppress("DEPRECATION")
                                startActivityForResult(reader.setData(uri).putExtra("restore_y", saved?.y ?: 0).putExtra("name", name)
                                    .putExtra("restore_page", saved?.page ?: 0).putExtra("restore_encoding", saved?.mode ?: "")
                                    .putExtra("restore_zoom", saved?.zoom ?: 1f)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), 2)
                            } else if ((extension == "pdf" && launchOffice) || uri.authority == "$packageName.pdfnotes") {
                                releaseBrowser()
                                documentSource = null
                                documentUri = null
                                indicator.text = "PDF 보기"
                                @Suppress("DEPRECATION")
                                startActivityForResult(Intent(this, PdfActivity::class.java).setData(uri).putExtra("name", name)
                                    .putExtra("restore_page", saved?.page ?: 0).putExtra("restore_mode", saved?.mode?.toIntOrNull() ?: 1)
                                    .putExtra("restore_zoom", saved?.zoom ?: 1f).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), 2)
                            } else if (isOffice && (launchOffice || extension == "docx")) {
                                releaseBrowser()
                                documentSource = null
                                indicator.text = "문서를 불러오는 중"
                                resumeAfterOffice = true
                                @Suppress("DEPRECATION")
                                startActivityForResult(Intent(this, OfficeActivity::class.java).setData(uri).putExtra("name", name)
                                    .putExtra("restore_page", if (saved?.mode == "mobile-word") saved.x else saved?.page ?: pageIndex)
                                    .putExtra("restore_zoom", if (saved?.mode == "mobile-word") 1f else saved?.zoom ?: 1f)
                                    .putExtra("restore_x", if (saved?.mode == "mobile-word") 0 else saved?.x ?: 0)
                                    .putExtra("restore_y", if (saved?.mode == "mobile-word") 0 else saved?.y ?: 0)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), 3)
                            } else {
                                if (!ready) {
                                    pendingWebDocument = true
                                    createBrowser()
                                } else {
                                    val url = "/document/${source.token}"
                                    browser?.evaluateJavascript("window.openDocument(${JSONObject.quote(url)},${JSONObject.quote(name)},$generation)", null)
                                }
                            }
                        } catch (_: SecurityException) {
                            resumeAfterOffice=false
                            indicator.text="파일 접근 권한이 없습니다"
                            showFileAccessError(force=true)
                        }
                    }
                }
            } catch (error: java.io.IOException) {
                runOnUiThread {
                    if (generation == loadGeneration && !isDestroyed && !isFinishing) {
                        indicator.text = "파일을 읽을 수 없습니다"
                        showFileAccessError()
                        if (ready) browser?.evaluateJavascript("window.showOpenError()", null)
                    }
                }
            } catch (error: SecurityException) {
                runOnUiThread {
                    if (generation == loadGeneration && !isDestroyed && !isFinishing) {
                        indicator.text = "파일 접근 권한이 없습니다"
                        showFileAccessError()
                        if (ready) browser?.evaluateJavascript("window.showOpenError()", null)
                    }
                }
            } catch (error: IllegalArgumentException) {
                runOnUiThread {
                    if (generation == loadGeneration && !isDestroyed && !isFinishing) {
                        indicator.text = "파일 정보를 읽을 수 없습니다"
                        if (ready) browser?.evaluateJavascript("window.showOpenError()", null)
                    }
                }
            }
        }
    }

    private fun showFileAccessError(force:Boolean=false) {
        if (!openingRecent&&!force) return
        openingRecent = false
        AlertDialog.Builder(this).setMessage("문서를 열 수 없습니다. 파일을 다시 선택해 주세요.")
            .setNegativeButton("취소") { _, _ -> showHome() }
            .setPositiveButton("다시 선택") { _, _ -> showHome(); pickDocument() }.show()
    }

    private fun showPage(index: Int, animate: Boolean = false, duration:Long = 220) {
        if (index !in 0 until pageCount) return
        // 키보드·창 크기 변경 시 렌더 완료 전에도 요청 페이지 유지
        pageIndex = index
        browser?.evaluateJavascript("window.showPage($index,$animate,$duration)", null)
    }

    private fun movePage(direction: Int, duration:Long = 220) {
        val columns=hwpColumns()
        val row=hwpViewing.row(pageIndex,columns)+direction
        if(row in 0 until hwpViewing.rows(pageCount,columns))showPage(hwpViewing.first(row,columns),true,duration)
        else browser?.evaluateJavascript("window.cancelHwpPageDrag()",null)
    }

    private fun beginHwpInk() {
        if(pageCount<=0||hwpInkPreparing)return
        if(hwpEncrypted){viewerControls.setDocumentNotice("암호 한글 문서의 필기는 아직 지원하지 않습니다.");return}
        val originalUri=documentUri?:return
        val generation=loadGeneration
        val selected=pageIndex
        val count=pageCount
        val name=selectedName
        hwpInkPreparing=true;hwpInkError=null
        viewerControls.setReadingAction(false,false){beginHwpInk()}
        indicator.text="불러오는 중 · 한글 필기 배경 준비"
        val snapshot=HwpPdfSnapshot(this,count,{index,receive->
            if(generation==loadGeneration&&!isDestroyed)browser?.evaluateJavascript("window.annotationPage($index,$generation)",receive)
        }) {result->
            val job=hwpInkSnapshot
            hwpInkSnapshot=null
            result.fold(onSuccess={background->
                PdfInkStore.io.execute {
                    var source:java.io.File?=null
                    try {
                        if(generation!=loadGeneration||isDestroyed)throw java.io.InterruptedIOException()
                        source=java.io.File.createTempFile("hwp-source-",".${name.substringAfterLast('.')}",cacheDir)
                        val digest=java.security.MessageDigest.getInstance("SHA-256")
                        (contentResolver.openInputStream(originalUri)?:throw java.io.IOException("한글 원본을 읽을 수 없습니다.")).use {input->source.outputStream().use {output->
                            val buffer=ByteArray(65536);var size=0L
                            while(true){
                                if(generation!=loadGeneration||isDestroyed)throw java.io.InterruptedIOException()
                                val bytes=input.read(buffer);if(bytes<0)break
                                size+=bytes;require(size<=512L*1024*1024){"원본 문서의 크기 제한을 초과했습니다."}
                                digest.update(buffer,0,bytes);output.write(buffer,0,bytes)
                            }
                            output.fd.sync()
                        }}
                        require(digest.digest().joinToString(""){"%02x".format(it)}==job?.sourceDigest){"읽은 뒤 원본 파일이 변경되었습니다. 문서를 다시 열어 주세요."}
                        val engine=java.security.MessageDigest.getInstance("SHA-256")
                        assets.open("rhwp/rhwp_bg.wasm").use {input->val buffer=ByteArray(65536);while(true){val size=input.read(buffer);if(size<0)break;engine.update(buffer,0,size)}}
                        val profile="rhwp/${engine.digest().joinToString(""){"%02x".format(it)}}/AndroidSVG/1.4/AndroidPdf/${android.os.Build.VERSION.SDK_INT}"
                        val noteStore=PdfInkStore(java.io.File(filesDir,"pdf-notes"))
                        val note=noteStore.createDocument(source,background,name,count,profile){generation!=loadGeneration||isDestroyed}
                        if(originalUri.authority=="$packageName.imports") {
                            try { ImportedDocumentStore(java.io.File(filesDir,"imported-documents")).attachNote(originalUri.lastPathSegment,note.id) }
                            catch(error:Exception) { noteStore.delete(note.id);throw error }
                        }
                        runOnUiThread {
                            if(generation==loadGeneration&&!isDestroyed){
                                val uri=Uri.parse("content://$packageName.pdfnotes/${note.id}")
                                hwpViewing.save(this@MainActivity,uri)
                                recent.remove(originalUri);recent.add(uri,name);recent.updateView(uri,selected,"1",1f)
                                hwpInkPreparing=false
                                startActivity(Intent(this,PdfActivity::class.java).setData(uri).putExtra("name",name).putExtra("restore_page",selected).putExtra("restore_mode",1).putExtra("start_ink",true),android.app.ActivityOptions.makeCustomAnimation(this,0,0).toBundle())
                                showHome()
                            }
                        }
                    }catch(error:Exception){runOnUiThread {if(generation==loadGeneration&&!isDestroyed){hwpInkPreparing=false;hwpInkError="한글 필기 준비 실패: ${error.message}";indicator.text=hwpInkError;viewerControls.setReadingAction(false,true){beginHwpInk()}}}}
                    finally{source?.delete();background.parentFile?.deleteRecursively()}
                }
            },onFailure={error->
                hwpInkPreparing=false;hwpInkError="한글 필기 준비 실패: ${error.message}";indicator.text=hwpInkError
                viewerControls.setReadingAction(false,true){beginHwpInk()}
                job?.let {PdfInkStore.io.execute {it.directory.deleteRecursively()}}
            })
        }
        hwpInkSnapshot=snapshot;snapshot.start()
    }

    private fun nextHwpSearchResult() {
        if (!hwpCanNext) return
        val generation = loadGeneration
        browser?.evaluateJavascript("window.nextHwpResult()") { value -> showHwpSearchResult(value, generation) }
    }

    private fun searchHwp() {
        viewerControls.showSearch(hwpSearchQuery,context="한글 문서 검색",next={nextHwpSearchResult()},closed={
            hwpSearchMessage="";hwpCanNext=false
            browser?.evaluateJavascript("window.clearHwpSearch()",null);showHwpPosition()
        }) {query->
            hwpSearchQuery=query
            val generation=loadGeneration
            browser?.evaluateJavascript("window.searchHwp(${JSONObject.quote(query)})") {value->
                if(viewerControls.searchIsOpen)showHwpSearchResult(value,generation)
            }
        }
    }

    private fun showHwpSearchResult(value: String?, generation: Int) {
        if (generation != loadGeneration || isDestroyed || isFinishing) return
        try {
            val result = JSONObject(value ?: throw org.json.JSONException("검색 결과가 없습니다."))
            if (result.getBoolean("found")) {
                val number = result.getInt("number")
                val total = result.getInt("total")
                val canNext = result.getBoolean("canNext")
                hwpSearchMessage = " · 검색 $number/$total"
                hwpCanNext = canNext
                viewerControls.setSearchResult("$number / $total",canNext)
                val target = result.getInt("page")
                if (target !in 0 until pageCount) throw org.json.JSONException("검색 결과 페이지가 범위를 벗어났습니다.")
                pageIndex = target
                browser?.evaluateJavascript("window.showHwpSearchResult($target)", null)
                showHwpPosition()
                val message = when {
                    !result.optBoolean("highlighted") -> "검색 결과 위치를 강조할 수 없습니다."
                    total > 5000 && !canNext -> "검색 결과가 많아 다음 결과 이동을 지원하지 않습니다."
                    else -> "검색 결과 $number / $total"
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            } else {
                viewerControls.setSearchResult("검색 결과 없음")
                hwpSearchMessage = ""
                hwpCanNext = false
                showHwpPosition()
                Toast.makeText(this, "검색 결과가 없습니다.", Toast.LENGTH_LONG).show()
            }
        } catch (error: org.json.JSONException) {
            viewerControls.setSearchResult("검색 결과를 확인할 수 없습니다")
            hwpCanNext = false
            Toast.makeText(this, "검색 결과를 확인할 수 없습니다.", Toast.LENGTH_LONG).show()
        }
    }

    inner class EngineBridge(private val generation: Int) {
        @JavascriptInterface fun aiSelection(text:String,page:Int,task:String,documentGeneration:Int)=runOnUiThread {
            if(!DocumentAi.enabled||generation!=browserGeneration||documentGeneration!=loadGeneration||isDestroyed||isFinishing)return@runOnUiThread
            if(page !in 0 until pageCount||text.isBlank()||task !in listOf("summary","explain","translate"))return@runOnUiThread
            documentAi?.selected(text,page,task)
        }
        @JavascriptInterface fun onTextSelectionActive(active: Boolean, documentGeneration: Int) = runOnUiThread {
            if (generation != browserGeneration || documentGeneration != loadGeneration || isDestroyed || isFinishing) return@runOnUiThread
            hwpTextSelecting = active
            browser?.parent?.requestDisallowInterceptTouchEvent(active)
            if (active) {
                val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                tapDetector.onTouchEvent(cancel)
                cancel.recycle()
            }
        }

        @JavascriptInterface fun copySelectedText(text: String, documentGeneration: Int) = runOnUiThread {
            if (generation != browserGeneration || documentGeneration != loadGeneration || isDestroyed || isFinishing || text.isEmpty()) return@runOnUiThread
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("문서 텍스트", text))
            Toast.makeText(this@MainActivity, "복사했습니다", Toast.LENGTH_SHORT).show()
        }

        @JavascriptInterface fun onReady() = runOnUiThread {
            if (generation == browserGeneration && !isDestroyed && !isFinishing) {
                if(DocumentAi.enabled)browser?.evaluateJavascript("window.documentAiEnabled=true",null)
                ready = true
                if (pendingWebDocument) loadDocument()
            }
        }
        @JavascriptInterface fun onOpened(count: Int, generation: Int) = runOnUiThread {
            if (this.generation != browserGeneration || generation != loadGeneration || isDestroyed || isFinishing) return@runOnUiThread
            pageCount = count
            documentUri?.let { recent.add(it, selectedName) }
            openingRecent = false
            val isHwp = selectedName.endsWith(".hwp", true) || selectedName.endsWith(".hwpx", true)
            if(isHwp)viewerControls.setReadingAction(false,true){beginHwpInk()}
            hwpCanSearch = isHwp
            list.adapter = HwpPageAdapter()
            val selected = pageIndex.coerceIn(0, count - 1)
            if (isHwp) {pageIndex=selected;applyHwpViewing()}
            else showPage(selected)
            documentAi?.documentReady()
            if (isHwp && pendingHwpZoomRestore) {
                val zoomToRestore = hwpZoom
                browser?.post {
                    if (this.generation == browserGeneration && generation == loadGeneration && !isDestroyed && !isFinishing) {
                        pendingHwpZoomRestore = false
                        browser?.zoomBy(zoomToRestore)
                    }
                }
            }
        }
        @JavascriptInterface fun onPageShown(index: Int, generation: Int) = runOnUiThread {
            if (this.generation != browserGeneration || generation != loadGeneration || isDestroyed || isFinishing) return@runOnUiThread
            pageIndex = index
            showHwpPosition()
        }
        private fun currentThumbnail(index:Int,generation:Int)=this.generation==browserGeneration&&generation==loadGeneration&&!isDestroyed&&index in 0 until pageCount
        @JavascriptInterface fun onThumbnailError(index:Int,generation:Int)=runOnUiThread {
            if(currentThumbnail(index,generation)){
                pendingThumbnails.remove(index);failedThumbnails.add(index)
                (list.adapter as? BaseAdapter)?.notifyDataSetChanged()
            }
        }
        @JavascriptInterface fun onThumbnail(encoded: String, index:Int,generation: Int) = runOnUiThread {
            if(!currentThumbnail(index,generation))return@runOnUiThread
            if(encoded.length>512*1024){onThumbnailError(index,generation);return@runOnUiThread}
            val uri=documentUri?:return@runOnUiThread
            PdfInkStore.io.execute {
                val bytes=try{android.util.Base64.decode(encoded,android.util.Base64.DEFAULT)}catch(_:IllegalArgumentException){onThumbnailError(index,generation);return@execute}
                val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
                if(bounds.outWidth !in 1..180||bounds.outHeight !in 1..480){onThumbnailError(index,generation);return@execute}
                val bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                if(bitmap==null){onThumbnailError(index,generation);return@execute}
                if(index==0)DocumentPreviewCache.record(applicationContext,uri,bitmap)
                runOnUiThread {if(currentThumbnail(index,generation)){
                    hwpThumbnails.put(index,bitmap);pendingThumbnails.remove(index)
                    (list.adapter as? BaseAdapter)?.notifyDataSetChanged()
                }}
            }
        }
        @JavascriptInterface fun onHwpPasswordRequired(generation: Int, retry: Boolean) = runOnUiThread {
            val source = documentSource
            if (this.generation != browserGeneration || generation != loadGeneration || source == null || isDestroyed || isFinishing) return@runOnUiThread
            hwpEncrypted=true
            UiStyle(this@MainActivity).passwordDialog("한글 비밀번호",if(retry)"비밀번호가 맞지 않거나 암호 데이터가 손상되었습니다."else null,cancel={showHome()}) {password->
                    if (this.generation == browserGeneration && generation == loadGeneration && documentSource == source) {
                        val url = "/document/${source.token}"
                        browser?.evaluateJavascript("window.openDocument(${JSONObject.quote(url)},${JSONObject.quote(selectedName)},$generation,${JSONObject.quote(password)})", null)
                    }
            }
        }
        @JavascriptInterface fun onError(generation: Int) = runOnUiThread {
            if (this.generation == browserGeneration && generation == loadGeneration && !isDestroyed && !isFinishing) {
                indicator.text = "열기 실패"
                hwpCanSearch = false
                hwpCanNext = false
                showFileAccessError()
            }
        }
    }

    private fun showHwpPosition() {
        indicator.text = if(hwpInkPreparing)"불러오는 중 · 한글 필기 배경 준비"else hwpInkError?:"${pageIndex + 1}/$pageCount · ${(hwpZoom * 100).toInt()}%$hwpSearchMessage"
        indicator.contentDescription = "${pageIndex + 1} / $pageCount · ${(hwpZoom * 100).toInt()}%$hwpSearchMessage"
        documentUri?.let { recent.updateView(it, pageIndex, hwpMode, hwpZoom) }
        (list.adapter as? BaseAdapter)?.notifyDataSetChanged()
    }

    private inner class HwpPageAdapter:BaseAdapter(){
        override fun getCount()=pageCount
        override fun getItem(position:Int)=position
        override fun getItemId(position:Int)=position.toLong()
        override fun getView(position:Int,recycled:View?,parent:ViewGroup):View {
            val ui=UiStyle(this@MainActivity)
            val item=LinearLayout(this@MainActivity).apply {
                orientation=LinearLayout.VERTICAL;isSelected=position==pageIndex
                contentDescription="미리보기 ${position+1}쪽"+if(position==pageIndex)", 선택됨"else"";layoutParams=AbsListView.LayoutParams(-1,ui.dp(190))
                setPadding(ui.dp(8),ui.dp(8),ui.dp(8),ui.dp(4))
                background=ui.rounded(if(position==pageIndex)ui.selected else ui.background,6,if(position==pageIndex)ui.text else ui.line)
            }
            val bitmap=hwpThumbnails.get(position)
            val image=ImageView(this@MainActivity).apply {scaleType=ImageView.ScaleType.FIT_CENTER;setImageBitmap(bitmap);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO}
            item.addView(image,LinearLayout.LayoutParams(-1,0,1f))
            item.addView(ui.label(if(position in failedThumbnails)"미리보기 없음 · ${position+1}쪽"else"${position+1}쪽"+if(position==pageIndex)" · 현재"else"",12f,position==pageIndex).apply {
                gravity=android.view.Gravity.CENTER;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },LinearLayout.LayoutParams(-1,ui.dp(32)))
            if(bitmap==null&&position !in pendingThumbnails&&position !in failedThumbnails&&pendingThumbnails.size<3){
                pendingThumbnails.add(position)
                browser?.evaluateJavascript("window.renderHwpThumbnail($position,$loadGeneration)",null)
            }
            return item
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        home.saveState(outState)
        outState.putString("uri", documentUri?.toString())
        outState.putString("name", selectedName)
        outState.putInt("page", pageIndex)
        outState.putBoolean("list", listVisible)
        outState.putBoolean("resumeAfterOffice", resumeAfterOffice)
        outState.putString("hwpMode", hwpMode)
        outState.putFloat("hwpZoom", hwpZoom)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Android 구성 변경 중 AI 세션 유지")
    override fun onRetainNonConfigurationInstance():Any? = documentAi?.retain()

    override fun onDestroy() {
        documentAi?.close(isChangingConfigurations)
        hwpInkSnapshot?.let {it.close();PdfInkStore.io.execute{it.directory.deleteRecursively()}};hwpInkSnapshot=null
        loadGeneration++
        documentSource = null
        worker.shutdownNow()
        releaseBrowser()
        hwpThumbnails.evictAll()
        super.onDestroy()
    }
}
