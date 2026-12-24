package com.gmy.exploremanager.feature.viewer

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PointF
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.GestureDetector
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 源自 OpenDocument.droid `PageView` + `PinchAnimator` 的原生高保真文档渲染 WebView。
 *
 * 完整支持：
 * - 双指缩放与双击智能缩放动画（[OdrPinchAnimator]）
 * - 单页模式左右点击/滑动翻页（`odr.setPage`）
 * - 阅读位置记忆与无闪烁还原（`odr.getPosition` / `odr.setPosition`）
 * - 夜间护眼暗色适配（`WebSettingsCompat.ALGORITHMIC_DARKENING` + `odr.setColorScheme`）
 * - 全文搜索与命中定位（`odr.search` / `odr.searchNext` / `odr.searchPrevious`）
 * - 字号实时缩放（`odr.getTextScale` / `odr.setTextScale`）
 * - 所见即所得文档/表格/幻灯片编辑与格式控制（`odr.editing.*`）
 * - PPT 全屏放映演示模式（`odr.presentation.*`）
 * - 打印前全页加载就绪（`odr.preparePrint`）
 */
@SuppressLint("SetJavaScriptEnabled")
class OdrPageWebView(context: Context) : WebView(context) {

    interface HostCallbacks {
        fun onPageCommitted() {}
        fun onPageFailed(reason: String) {}
        fun onRendererGone() {}
        fun onSearchChanged(count: Int, current: Int, complete: Boolean) {}
        fun onEditChanged(dirty: Boolean, canUndo: Boolean, canRedo: Boolean) {}
        fun onEditRefused(reason: String) {}
        fun onSelectionStyleChanged(style: JSONObject) {}
        fun onTextScaleKnown(scale: Float?) {}
        fun onSlideShowEnded() {}
        fun onCellsStale(count: Int) {}
        fun onSingleTapToggleChrome() {}
    }

    var hostCallbacks: HostCallbacks? = null

    var textScale: Float? = null
        private set

    var turnsPages: Boolean = false

    var presenting: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyDarkening()
            if (value) {
                cancelZoom()
                startSlideShow()
            } else {
                evaluateJavascript(
                    "window.odr && odr.presentation && void odr.presentation.stop()",
                    null
                )
            }
        }

    var place: String? = null
        private set

    var isDarkeningAllowed: Boolean = false
        private set

    private var editingKind: OdrEditingKind = OdrEditingKind.NONE
    private var isEditing: Boolean = false
    private var darkeningSuspensions: Int = 0
    private var onPrintReady: (() -> Unit)? = null
    private val printTimeout = Runnable { finishPrintPreparation() }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var wasCommitCalled = false
    private var commitRetryCount = 0
    private var blankDomRetryCount = 0
    private var loadedUrl: String? = null
    private var isAwaitingNewPage = false
    private var isBridgeAttached = false
    private var destroyed = false

    private var placeToRestore: String? = null
    private var pageLoads = 0
    private val placeRequest = Runnable { askForPlace() }

    private var secondTap: PointF? = null
    private val pinch = OdrPinchAnimator(context) { event -> super.onTouchEvent(event) }
    private var zoomScroll: Runnable? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                secondTap = PointF(e.x, e.y)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isEditing || presenting) return false
                if (canTurnPages) {
                    when {
                        e.x < width / 3f -> {
                            turnPage(-1)
                            return true
                        }
                        e.x > width * 2 / 3f -> {
                            turnPage(1)
                            return true
                        }
                    }
                }
                hostCallbacks?.onSingleTapToggleChrome()
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (!canTurnPages || abs(velocityX) < abs(velocityY) * 2f) return false
                val by = if (velocityX < 0) 1 else -1
                if (isEditing) turnPageUnlessMarking(by) else turnPage(by)
                return true
            }
        }
    )

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(0xFFEBEEF2.toInt())

        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportZoom(true)
        settings.defaultTextEncodingName = "UTF-8"
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.minimumFontSize = 1
        settings.minimumLogicalFontSize = 1
        settings.textZoom = 100

        attachBridge(true)
        keepScreenOn = true

        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                Log.d(
                    TAG,
                    "JS [${consoleMessage.messageLevel()}] ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})"
                )
                return true
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val uri = request.url
                if (OpenDocumentOfficeEngine.isHostedUri(uri)) {
                    val fetched = OpenDocumentOfficeEngine.fetchHostedResource(
                        uri = uri,
                        method = request.method ?: "GET",
                        requestHeaders = request.requestHeaders
                    )
                    if (fetched != null) {
                        return WebResourceResponse(
                            fetched.mimeType,
                            fetched.encoding,
                            fetched.statusCode,
                            fetched.reasonPhrase,
                            fetched.headers,
                            fetched.body
                        )
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (destroyed || isAwaitingNewPage || (loadedUrl != null && !isLoaded(url))) {
                    return
                }
                hostCallbacks?.onPageCommitted()
                applyPlaceToRestore()
                if (isOwnContent(url) && presenting) {
                    startSlideShow()
                }
                if (onPrintReady != null) {
                    requestPrintPreparation()
                }
                if (isOwnContent(url) && isEditing) {
                    applyEditing()
                }
                if (isOwnContent(url)) {
                    applyColorScheme()
                    askForTextScale()
                    // 轻量 DOM 健康自检：防止极端情况下 WebView 渲染出空白文档却无提示
                    val checkLoads = pageLoads
                    mainHandler.postDelayed({
                        if (destroyed || checkLoads != pageLoads || !isLoaded(url)) return@postDelayed
                        evaluateJavascript(
                            "(function(){var b=document.body;if(!b)return 'empty';" +
                                "var hasText=(b.innerText||'').trim().length>0;" +
                                "var hasEl=!!b.querySelector('img,svg,canvas,table,.odr-page,.odr-page-outer,x-p,tr,td,p,div');" +
                                "return (hasText||hasEl)?'ok':'empty';})()"
                        ) { status ->
                            if (destroyed || checkLoads != pageLoads) return@evaluateJavascript
                            if (status == "\"empty\"" && blankDomRetryCount < 1) {
                                blankDomRetryCount++
                                Log.w(TAG, "Detected empty rendered DOM, reloading once url=$url")
                                clearCache(false)
                                loadUrl(url)
                            }
                        }
                    }, 700L)
                }
                mainHandler.postDelayed({
                    if (!destroyed && !wasCommitCalled && commitRetryCount < MAX_COMMIT_RETRIES && isLoaded(url)) {
                        commitRetryCount++
                        Log.w(TAG, "WebView commit was not called (retry=$commitRetryCount), retrying url=$url")
                        restorePlace(place)
                        loadUrl(url)
                    }
                }, 2500L)
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (isLoaded(url)) {
                    wasCommitCalled = true
                    hostCallbacks?.onPageCommitted()
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (!request.isForMainFrame) return
                failPage(request.url, "加载失败：${error.errorCode} ${error.description}")
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (!request.isForMainFrame) return
                failPage(
                    request.url,
                    "本地渲染服务错误：HTTP ${errorResponse.statusCode} ${errorResponse.reasonPhrase}"
                )
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail
            ): Boolean {
                Log.e(TAG, "WebView renderer exited; crashed=${detail.didCrash()}")
                (parent as? ViewGroup)?.removeView(this@OdrPageWebView)
                destroy()
                hostCallbacks?.onRendererGone()
                return true
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean = !request.isForMainFrame || openExternal(request.url)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resumeFromLifecycle()
    }

    /** 切回前台或锁屏解锁后主动唤醒 WebView 渲染管线并重绘，杜绝后台切回 GPU 纹理丢失黑屏 */
    fun resumeFromLifecycle(expectedUrl: String? = null) {
        if (destroyed) return
        runCatching {
            onResume()
            resumeTimers()
            invalidate()
        }
        if (!expectedUrl.isNullOrBlank() && loadedUrl != null && url.isNullOrBlank()) {
            Log.w(TAG, "WebView URL lost after resume, reloading $expectedUrl")
            loadUrl(expectedUrl)
        }
    }

    fun pauseFromLifecycle() {
        if (destroyed) return
        runCatching { onPause() }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (presenting) {
            return super.onTouchEvent(event)
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            secondTap = null
            cancelZoom()
        }
        gestureDetector.onTouchEvent(event)

        val tap = secondTap
        if (tap == null || isEditing) {
            return super.onTouchEvent(event)
        }

        if (
            hypot(event.x - tap.x, event.y - tap.y) > touchSlop ||
            event.pointerCount > 1 ||
            event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
        ) {
            secondTap = null
        } else if (event.actionMasked == MotionEvent.ACTION_UP) {
            secondTap = null
            event.action = MotionEvent.ACTION_CANCEL
            super.onTouchEvent(event)
            toggleZoom(tap.x, tap.y)
            return true
        }
        return super.onTouchEvent(event)
    }

    @Suppress("DEPRECATION")
    private fun toggleZoom(x: Float, y: Float) {
        if (canZoomOut()) {
            val scrollW = computeHorizontalScrollRange().coerceAtLeast(1)
            zoomAround(x, y, width.toFloat() / scrollW)
        } else if (canZoomIn()) {
            zoomAround(x, y, DOUBLE_TAP_ZOOM)
        }
    }

    private fun zoomAround(x: Float, y: Float, factor: Float) {
        if (ValueAnimator.areAnimatorsEnabled()) {
            pinch.start(x, y, factor)
            return
        }
        val range = computeHorizontalScrollRange().coerceAtLeast(1)
        val pageX = scrollX + x
        val pageY = scrollY + y
        zoomBy(factor.coerceIn(0.01f, 100f))
        afterZoom(range, ZOOM_FRAMES) {
            val zoomed = computeHorizontalScrollRange().toFloat() / range
            val right = max(0, computeHorizontalScrollRange() - width)
            val bottom = max(0, computeVerticalScrollRange() - height)
            scrollTo(
                (pageX * zoomed - x).roundToInt().coerceIn(0, right),
                (pageY * zoomed - y).roundToInt().coerceIn(0, bottom)
            )
        }
    }

    private fun afterZoom(range: Int, frames: Int, scroll: () -> Unit) {
        val next = Runnable {
            zoomScroll = null
            if (computeHorizontalScrollRange() != range) {
                scroll()
            } else if (frames > 0) {
                afterZoom(range, frames - 1, scroll)
            }
        }
        zoomScroll = next
        postOnAnimation(next)
    }

    private fun cancelZoom() {
        pinch.cancel()
        zoomScroll?.let { removeCallbacks(it) }
        zoomScroll = null
    }

    @Suppress("DEPRECATION")
    private val canTurnPages: Boolean
        get() = turnsPages && !canZoomOut()

    private fun turnPageUnlessMarking(by: Int) {
        evaluateJavascript(
            "(function(){if(!window.odr||!odr.setPage||!getSelection().isCollapsed)return;" +
                "odr.setPage(odr.getPage()+($by))})()",
            null
        )
    }

    fun turnPage(by: Int) {
        if (presenting) {
            val step = if (by > 0) "next" else "previous"
            evaluateJavascript("window.odr && odr.presentation && odr.presentation.$step()", null)
            return
        }
        evaluateJavascript("window.odr && odr.setPage && odr.setPage(odr.getPage() + $by)", null)
    }

    private fun startSlideShow() {
        evaluateJavascript(FIRST_SLIDE_SHOWN) { from ->
            if (destroyed || !presenting) return@evaluateJavascript
            requestFocus()
            zoomBy(0.02f)
            val idx = from?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            evaluateJavascript(
                "(function () { if (!window.odr || !odr.presentation) return null;" +
                    "try { return odr.presentation.start($idx); }" +
                    "catch (e) { console.error(e); return false; } })()"
            ) {
                if (it == "false" && presenting) {
                    hostCallbacks?.onSlideShowEnded()
                }
            }
        }
    }

    private fun openExternal(uri: Uri): Boolean {
        if (uri.scheme in setOf("file", "content", "javascript")) return true
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return true
    }

    fun restorePlace(place: String?) {
        this.place = place
        placeToRestore = place
    }

    private fun applyPlaceToRestore() {
        val p = placeToRestore
        placeToRestore = null
        if (p == null) {
            requestPlace()
            return
        }
        evaluateJavascript("void (window.odr && odr.setPosition && odr.setPosition($p))", null)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        requestPlace()
    }

    private fun requestPlace() {
        removeCallbacks(placeRequest)
        postDelayed(placeRequest, PLACE_DELAY_MS)
    }

    private fun askForPlace() {
        if (destroyed || isAwaitingNewPage || placeToRestore != null) return
        val asked = pageLoads
        evaluateJavascript("window.odr && odr.getPosition ? odr.getPosition() : null") {
            if (asked == pageLoads && it != null && it != "null") {
                place = it
            }
        }
    }

    private var hasAppliedDarkeningOnce = false

    fun setDarkeningAllowed(allowed: Boolean) {
        if (hasAppliedDarkeningOnce && isDarkeningAllowed == allowed) return
        hasAppliedDarkeningOnce = true
        isDarkeningAllowed = allowed
        applyDarkening()
    }

    private val darkens: Boolean
        get() = isDarkeningAllowed && darkeningSuspensions == 0 && !presenting

    @Suppress("DEPRECATION")
    private fun applyDarkening() {
        val darken = darkens
        setBackgroundColor(if (darken) 0xFF121418.toInt() else 0xFFEBEEF2.toInt())
        applyColorScheme()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isForceDarkAllowed = darken
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, darken)
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK_STRATEGY)) {
                WebSettingsCompat.setForceDarkStrategy(
                    settings,
                    WebSettingsCompat.DARK_STRATEGY_USER_AGENT_DARKENING_ONLY
                )
            }
            val inNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            WebSettingsCompat.setForceDark(
                settings,
                if (darken && inNight) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
            )
        }
    }

    private fun applyColorScheme() {
        val scheme = if (darkens) "'dark'" else "'light'"
        evaluateJavascript("window.odr && odr.setColorScheme && odr.setColorScheme($scheme)", null)
    }

    fun expectNewPage() {
        isAwaitingNewPage = true
        stopLoading()
        mainHandler.removeCallbacksAndMessages(null)
    }

    fun isCurrentlyShowing(url: String): Boolean = loadedUrl == url

    override fun loadUrl(url: String) {
        if (!url.startsWith(JAVASCRIPT_SCHEME)) {
            val isSameUrl = isLoaded(url)
            wasCommitCalled = false
            if (!isSameUrl) {
                commitRetryCount = 0
                blankDomRetryCount = 0
            }
            attachBridge(isOwnContent(url))
            cancelZoom()
            mainHandler.removeCallbacksAndMessages(null)
            loadedUrl = url
            isAwaitingNewPage = false
            place = placeToRestore
            pageLoads++
            textScale = null
        }
        super.loadUrl(url)
    }

    override fun destroy() {
        if (destroyed) return
        mainHandler.removeCallbacksAndMessages(null)
        cancelZoom()
        removeCallbacks(placeRequest)
        removeCallbacks(printTimeout)
        onPrintReady = null
        hostCallbacks = null
        destroyed = true
        super.destroy()
    }

    private fun failPage(url: Uri, description: String) {
        if (!isOwnContent(url.toString())) return
        if (loadedUrl != null && !isLoaded(url.toString())) return
        if (isAwaitingNewPage) return
        hostCallbacks?.onPageFailed(description)
    }

    private fun isLoaded(url: String): Boolean =
        url.substringBefore('#') == loadedUrl?.substringBefore('#')

    private fun isOwnContent(url: String): Boolean =
        OpenDocumentOfficeEngine.isHostedUri(Uri.parse(url))

    private fun attachBridge(attach: Boolean) {
        if (attach == isBridgeAttached) return
        if (attach) {
            addJavascriptInterface(this, BRIDGE_NAME)
        } else {
            removeJavascriptInterface(BRIDGE_NAME)
        }
        isBridgeAttached = attach
    }

    fun preparePrint(then: (finished: () -> Unit) -> Unit) {
        if (destroyed || onPrintReady != null) return
        darkeningSuspensions++
        applyDarkening()
        onPrintReady = {
            then {
                if (!destroyed && darkeningSuspensions > 0) {
                    darkeningSuspensions--
                    applyDarkening()
                }
            }
        }
        postDelayed(printTimeout, PRINT_TIMEOUT_MS)
        requestPrintPreparation()
    }

    private fun requestPrintPreparation() {
        evaluateJavascript(
            "!!(window.odr && odr.preparePrint && odr.preparePrint({timeout: $PRINT_TIMEOUT_MS}))"
        ) {
            if (it != "true") {
                finishPrintPreparation()
            }
        }
    }

    private fun finishPrintPreparation() {
        removeCallbacks(printTimeout)
        val then = onPrintReady ?: return
        onPrintReady = null
        if (!destroyed) then()
    }

    private fun askForTextScale() {
        val loads = pageLoads
        evaluateJavascript("window.odr && odr.getTextScale ? odr.getTextScale() : null") {
            if (destroyed || loads != pageLoads) return@evaluateJavascript
            textScale = it?.toFloatOrNull()
            hostCallbacks?.onTextScaleKnown(textScale)
        }
    }

    fun setTextScale(scale: Float) {
        textScale = scale
        evaluateJavascript("window.odr && odr.setTextScale && odr.setTextScale($scale)", null)
    }

    fun setEditing(kind: OdrEditingKind, editing: Boolean) {
        editingKind = kind
        isEditing = editing
        applyEditing()
    }

    private fun applyEditing() {
        evaluateJavascript(
            if (isEditing && editingKind.isEditable) {
                "window.odr && odr.editing && odr.editing.enable()"
            } else {
                "window.odr && odr.editing && odr.editing.disable()"
            },
            null
        )
    }

    fun undo() {
        evaluateJavascript("window.odr && odr.editing && odr.editing.undo()", null)
    }

    fun redo() {
        evaluateJavascript("window.odr && odr.editing && odr.editing.redo()", null)
    }

    fun toggleStyle(property: String) {
        evaluateJavascript("window.odr && odr.editing && odr.editing.toggle(${JSONObject.quote(property)})", null)
    }

    fun formatStyle(style: JSONObject) {
        evaluateJavascript("window.odr && odr.editing && odr.editing.format($style)", null)
    }

    fun editStructure(function: String, where: String?) {
        val arg = where?.let { JSONObject.quote(it) } ?: ""
        evaluateJavascript("window.odr && odr.editing && odr.editing.$function($arg)", null)
    }

    fun slideLayouts(callback: (List<String>) -> Unit) {
        evaluateJavascript(
            "window.odr && odr.editing && odr.editing.slideLayouts ? odr.editing.slideLayouts() : []"
        ) { result ->
            val names = runCatching {
                val arr = JSONArray(result ?: "[]")
                (0 until arr.length()).map { arr.optString(it) }
            }.getOrDefault(emptyList())
            callback(names)
        }
    }

    fun insertSlide(layout: Int) {
        evaluateSlideEdit("if (i < 0) return false; return odr.editing.insertSlide({layout: $layout, index: i + 1});")
    }

    fun removeSlide(callback: (Boolean) -> Unit) {
        evaluateSlideEdit(
            "if (i < 0) return false; if (all.length < 2) return 'only'; return odr.editing.removeSlide({page: i});"
        ) { callback(it != "\"only\"") }
    }

    fun moveSlide(by: Int) {
        evaluateSlideEdit(
            "var to = i + ($by); if (i < 0 || to < 0 || to >= all.length) return false;" +
                "var moved = odr.editing.moveSlide({page: i, index: to});" +
                "p.scrollIntoView({block: 'nearest'}); return moved;"
        )
    }

    fun insertTextBox() {
        requestFocus()
        evaluateSlideEdit(
            "if (i < 0 || !odr.editing.insertTextBox({page: i})) return false;" +
                "document.body.focus({preventScroll: true}); return true;"
        ) {
            if (it == "true") {
                context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, 0)
            }
        }
    }

    private fun evaluateSlideEdit(body: String, callback: ((String?) -> Unit)? = null) {
        evaluateJavascript(
            "(function () { if (!(window.odr && odr.editing)) return false; $CURRENT_SLIDE $body })()",
            callback
        )
    }

    fun search(text: String) {
        evaluateJavascript("window.odr && odr.search && odr.search(${JSONObject.quote(text)})", null)
    }

    fun searchNext(text: String, forward: Boolean) {
        val fn = if (forward) "searchNext" else "searchPrevious"
        evaluateJavascript("window.odr && odr.$fn && odr.$fn(${JSONObject.quote(text)})", null)
    }

    fun resetSearch() {
        evaluateJavascript("window.odr && odr.resetSearch && odr.resetSearch()", null)
    }

    fun requestEditPayload(callback: (String?) -> Unit) {
        evaluateJavascript(
            "(function(){return window.odr && odr.editing ? odr.editing.getOperations() : null;})()"
        ) {
            val decoded = runCatching { JSONTokener(it ?: "null").nextValue() as? String }.getOrNull()
            callback(decoded)
        }
    }

    @JavascriptInterface
    @Keep
    fun postMessage(json: String) {
        val message = runCatching { JSONObject(json) }.getOrNull() ?: return
        val detail = message.optJSONObject("detail") ?: JSONObject()
        post {
            when (message.optString("type")) {
                "searchChange" -> hostCallbacks?.onSearchChanged(
                    detail.optInt("count"),
                    detail.optInt("current", -1),
                    detail.optBoolean("complete")
                )
                "pageChange", "paginationChange" -> requestPlace()
                "printReady" -> finishPrintPreparation()
                "editChange" -> hostCallbacks?.onEditChanged(
                    detail.optBoolean("dirty"),
                    detail.optBoolean("canUndo"),
                    detail.optBoolean("canRedo")
                )
                "editRefused" -> hostCallbacks?.onEditRefused(detail.optString("reason"))
                "selectionChange" -> hostCallbacks?.onSelectionStyleChanged(detail)
                "textScaleChange" -> {
                    textScale = message.optDouble("detail").toFloat().takeIf { !it.isNaN() }
                    hostCallbacks?.onTextScaleKnown(textScale)
                }
                "presentationChange" -> if (!detail.optBoolean("running") && presenting) {
                    hostCallbacks?.onSlideShowEnded()
                }
                "cellsStale" -> hostCallbacks?.onCellsStale(detail.optJSONArray("cells")?.length() ?: 0)
            }
        }
    }

    companion object {
        private const val TAG = "OdrPageWebView"
        private const val BRIDGE_NAME = "odrHost"
        const val HOST_MESSAGE_HANDLER = "$BRIDGE_NAME.postMessage"
        private const val JAVASCRIPT_SCHEME = "javascript:"
        private const val PLACE_DELAY_MS = 150L
        private const val DOUBLE_TAP_ZOOM = 2.5f
        private const val ZOOM_FRAMES = 30
        private const val PRINT_TIMEOUT_MS = 30000L
        private const val MAX_COMMIT_RETRIES = 2

        private const val CURRENT_SLIDE =
            "var all = Array.prototype.slice.call(" +
                "document.querySelectorAll('.odr-pages > [data-odr-page]'));" +
                "var v = window.visualViewport;" +
                "var top = v ? v.offsetTop : 0, height = v ? v.height : innerHeight;" +
                "function shown(e) { var r = e.getBoundingClientRect();" +
                " return r.bottom > top && r.top < top + height; }" +
                "var s = getSelection(), p = null;" +
                "if (s && s.rangeCount) { var n = s.getRangeAt(0).startContainer;" +
                " var e = n.nodeType === 1 ? n : n.parentElement;" +
                " p = e && e.closest('[data-odr-page]'); }" +
                "if (!p || all.indexOf(p) < 0 || !shown(p)) {" +
                " var middle = top + height / 2;" +
                " p = all.filter(function (e) { var r = e.getBoundingClientRect();" +
                "  return r.top <= middle && r.bottom >= middle; })[0]" +
                "  || all.filter(shown)[0] || null; }" +
                "var i = all.indexOf(p);"

        private const val FIRST_SLIDE_SHOWN =
            "(function () { var v = window.visualViewport;" +
                "var top = v ? v.offsetTop : 0, height = v ? v.height : innerHeight;" +
                "var slides = Array.prototype.map.call(" +
                "document.querySelectorAll('.odr-pages > [data-odr-page]')," +
                " function (e) { return e.getBoundingClientRect(); });" +
                "var i = slides.findIndex(function (r) { var middle = (r.top + r.bottom) / 2;" +
                " return middle >= top && middle <= top + height; });" +
                "return i >= 0 ? i : slides.findIndex(function (r) {" +
                " return r.bottom >= top + height / 2; }); })()"
    }
}

private class OdrPinchAnimator(
    context: Context,
    private val send: (MotionEvent) -> Unit
) {
    private val closest = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_MM,
        30f,
        context.resources.displayMetrics
    )
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2 + 1f
    private var animator: ValueAnimator? = null

    fun start(x: Float, y: Float, factor: Float) {
        cancel()
        val from = closest * max(1f, 1f / factor)
        val rest = if (factor > 1f) from - slop else from + slop
        val downTime = SystemClock.uptimeMillis()

        fun touch(action: Int, span: Float, pointers: Int = 2) =
            sendEvent(downTime, action, x, y, span, pointers)

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DURATION_MS
            addUpdateListener {
                touch(MotionEvent.ACTION_MOVE, from * factor.pow(it.animatedValue as Float))
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    touch(MotionEvent.ACTION_DOWN, rest, pointers = 1)
                    touch(SECOND_DOWN, rest)
                    touch(MotionEvent.ACTION_MOVE, from)
                }

                override fun onAnimationEnd(animation: Animator) {
                    animator = null
                    touch(MotionEvent.ACTION_CANCEL, from)
                }
            })
            start()
        }
    }

    fun cancel() {
        animator?.cancel()
    }

    private fun sendEvent(
        downTime: Long,
        action: Int,
        x: Float,
        y: Float,
        span: Float,
        pointers: Int
    ) {
        val event = MotionEvent.obtain(
            downTime,
            SystemClock.uptimeMillis(),
            action,
            pointers,
            Array(pointers) {
                MotionEvent.PointerProperties().apply {
                    id = it
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            },
            Array(pointers) {
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = if (it == 0) y - span / 2f else y + span / 2f
                    pressure = 1f
                    size = 1f
                }
            },
            0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
        send(event)
        event.recycle()
    }

    private companion object {
        const val DURATION_MS = 250L
        const val SECOND_DOWN =
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    }
}
