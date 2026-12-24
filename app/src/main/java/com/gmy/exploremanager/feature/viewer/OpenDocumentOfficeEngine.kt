package com.gmy.exploremanager.feature.viewer

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.getSystemService
import app.opendocument.core.DecodedFile
import app.opendocument.core.Document
import app.opendocument.core.DocumentType
import app.opendocument.core.EncryptionState
import app.opendocument.core.File as CoreFile
import app.opendocument.core.FileType
import app.opendocument.core.Html
import app.opendocument.core.HtmlColorScheme
import app.opendocument.core.HtmlConfig
import app.opendocument.core.HtmlEditingScope
import app.opendocument.core.HtmlPageLayout
import app.opendocument.core.HtmlView
import app.opendocument.core.HttpServer
import app.opendocument.core.Odr
import app.opendocument.core.OdrException
import app.opendocument.core.TableDimensions
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * OpenDocument.droid (`app.opendocument:odr-core-android`) 原生 C++ JNI Office / ODF 渲染与编辑引擎。
 *
 * 职责范围：
 * - 统一承接全部 Microsoft Office（DOC/DOCX/DOCM/DOT/DOTX、XLS/XLSX/XLSM/XLT/XLTX、PPT/PPTX/PPTM/POT/PPSX）、
 *   OpenDocument（ODT/ODS/ODP/ODG/OTT/OTS/OTP/FODT/FODS/FODP）、RTF、Apple iWork（PAGES/NUMBERS/KEY）
 *   以及 CSV 表格模式的高保真排版渲染、加密解密、全文搜索、演示放映与所见即所得编辑回写。
 * - PDF 文件明确交由既有原生矢量 MJ PDF 引擎（PdfiumAndroid + AndroidPdfViewer）处理，互不干扰。
 */
enum class OdrEditingKind {
    NONE,
    DOCUMENT,
    SHEET,
    PRESENTATION,
    ENCRYPTED;

    val isEditable: Boolean
        get() = this != NONE && this != ENCRYPTED
}

data class OdrSheetCut(
    val contentRows: Int,
    val contentColumns: Int,
    val renderedRows: Int,
    val renderedColumns: Int
)

data class OdrHostedView(
    val name: String,
    val url: String,
    val sheetCut: OdrSheetCut?
)

data class OdrLoadedDocument(
    val sourceFile: File,
    val fileType: FileType,
    val documentType: DocumentType,
    val views: List<OdrHostedView>,
    val editingKind: OdrEditingKind,
    val singlePage: Boolean,
    val paging: Boolean,
    val supportsDarkening: Boolean
)

sealed class OdrLoadResult {
    data class Success(val document: OdrLoadedDocument) : OdrLoadResult()
    data class PasswordRequired(val wrongPassword: Boolean = false) : OdrLoadResult()
    data class Undecryptable(val message: String) : OdrLoadResult()
    data class Error(val message: String) : OdrLoadResult()
}

object OpenDocumentOfficeEngine {

    private const val TAG = "OdrOfficeEngine"
    private const val SERVER_BIND_ADDRESS = "127.0.0.1"
    private const val SERVER_URL_HOST = "127.0.0.1"
    private const val PREFERRED_SERVER_PORT = 29665
    private const val ANY_PORT = 0
    private const val SPREADSHEET_MAX_ROWS = 100000
    private const val SPREADSHEET_MAX_COLS = 500
    private const val GIGABYTE = 1024L * 1024L * 1024L

    /** 全部由 OpenDocument.droid 引擎接管的 Office / ODF / RTF / iWork 扩展名（不含 PDF） */
    val OFFICE_EXTENSIONS: Set<String> = setOf(
        // Microsoft Word
        "doc", "docx", "docm", "dot", "dotx", "dotm",
        // Microsoft Excel
        "xls", "xlsx", "xlsm", "xlt", "xltx", "xltm", "xlm",
        // Microsoft PowerPoint
        "ppt", "pptx", "pptm", "pot", "potx", "potm", "pps", "ppsx", "ppsm",
        // OpenDocument (LibreOffice / OpenOffice)
        "odt", "fodt", "ott", "odm", "otm",
        "ods", "fods", "ots",
        "odp", "fodp", "otp",
        "odg", "fodg", "otg",
        // Rich Text & Apple iWork
        "rtf", "pages", "numbers", "key"
    )

    val WORD_LIKE_EXTENSIONS: Set<String> = setOf(
        "doc", "docx", "docm", "dot", "dotx", "dotm",
        "odt", "fodt", "ott", "odm", "otm", "rtf", "pages"
    )

    val EXCEL_LIKE_EXTENSIONS: Set<String> = setOf(
        "xls", "xlsx", "xlsm", "xlt", "xltx", "xltm", "xlm",
        "ods", "fods", "ots", "csv", "numbers"
    )

    val PPT_LIKE_EXTENSIONS: Set<String> = setOf(
        "ppt", "pptx", "pptm", "pot", "potx", "potm", "pps", "ppsx", "ppsm",
        "odp", "fodp", "otp", "odg", "fodg", "otg", "key"
    )

    fun isOfficeExtension(ext: String): Boolean = ext.lowercase() in OFFICE_EXTENSIONS

    private val renderCounter = AtomicInteger(0)
    private val searchCounter = AtomicInteger(0)

    private val viewerLock = Any()
    private var viewerServer: HttpServer? = null
    @Volatile
    private var viewerServerPort: Int = PREFERRED_SERVER_PORT
    @Volatile
    private var nativeLoaded: Boolean = false
    // 强引用当前活跃的 DecodedFile 与 HtmlService，彻底防止 GC 触发 NativeResource.Destroyer 提前释放 C++ 底层文档！
    @Volatile
    private var activeDecodedFile: DecodedFile? = null
    @Volatile
    private var activeHtmlService: app.opendocument.core.HtmlService? = null

    private val searchLock = Any()
    private var searchServer: HttpServer? = null
    @Volatile
    private var searchServerPort: Int = 0

    /** 搜索纯文本缓存（key = filePath, value = lastModified to plainText） */
    private val plainTextSearchCache = ConcurrentHashMap<String, Pair<Long, String>>()

    /**
     * 强制先触发 app.opendocument.core.Odr 静态初始化器（调用 NativeLibrary.load() 加载 libodr_jni.so），
     * 防止 HttpServer() 构造函数先于 Odr 执行而抛出 UnsatisfiedLinkError: HttpServer.create()。
     */
    private fun ensureNativeLoaded() {
        if (nativeLoaded) return
        synchronized(this) {
            if (nativeLoaded) return
            try {
                val id = Odr.identify()
                Log.i(TAG, "odrcore native loaded: $id")
            } catch (_: UnsatisfiedLinkError) {
                System.loadLibrary("odr_jni")
                Log.i(TAG, "odrcore native loaded via fallback: ${Odr.identify()}")
            }
            nativeLoaded = true
        }
    }

    fun isHostedUri(uri: Uri): Boolean {
        if (uri.scheme != "http") return false
        val auth = uri.authority ?: return false
        val validHost = auth == "127.0.0.1:$viewerServerPort" || auth == "localhost:$viewerServerPort"
        return validHost && uri.path?.startsWith("/file/") == true
    }

    data class HostedHttpResponse(
        val mimeType: String,
        val encoding: String?,
        val statusCode: Int,
        val reasonPhrase: String,
        val headers: Map<String, String>,
        val body: InputStream
    )

    /**
     * 通过 Proxy.NO_PROXY 直连本机回环 127.0.0.1，彻底绕开手机端 Clash / VPN (tun0 / Fake-IP DNS) 与系统 HTTP 代理，
     * 防止 WebView 请求本地文档资源被代理劫持、超时或黑屏。
     * 支持 GET / HEAD、透传 Range/Accept 请求头，并在瞬时连接抖动时自动重试一次。
     */
    fun fetchHostedResource(
        uri: Uri,
        method: String = "GET",
        requestHeaders: Map<String, String>? = null
    ): HostedHttpResponse? {
        if (!isHostedUri(uri)) return null
        val safeMethod = if (method.equals("HEAD", ignoreCase = true)) "HEAD" else "GET"
        val pathWithQuery = buildString {
            append(uri.encodedPath ?: "/")
            uri.encodedQuery?.let {
                append('?')
                append(it)
            }
        }
        val directUrl = "http://127.0.0.1:$viewerServerPort$pathWithQuery"
        var lastError: Throwable? = null
        for (attempt in 0 until 2) {
            try {
                val conn = (URL(directUrl).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 30000
                    instanceFollowRedirects = false
                    requestMethod = safeMethod
                    requestHeaders?.forEach { (k, v) ->
                        if (k.equals("Range", ignoreCase = true) ||
                            k.equals("Accept", ignoreCase = true) ||
                            k.equals("If-None-Match", ignoreCase = true) ||
                            k.equals("If-Modified-Since", ignoreCase = true)
                        ) {
                            setRequestProperty(k, v)
                        }
                    }
                }
                val code = conn.responseCode
                val reason = conn.responseMessage?.takeIf { it.isNotBlank() } ?: if (code in 200..299) "OK" else "Error"
                val rawContentType = conn.contentType ?: guessMimeFromPath(uri.path)
                val mimeType = rawContentType.substringBefore(';').trim().ifBlank { "application/octet-stream" }
                val charset = rawContentType.split(';')
                    .drop(1)
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("charset=", ignoreCase = true) }
                    ?.substringAfter('=')
                    ?.trim()
                    ?.removeSurrounding("\"")
                    ?: if (mimeType.startsWith("text/") || mimeType == "application/javascript" || mimeType == "application/json" || mimeType == "image/svg+xml") "UTF-8" else null

                val headers = LinkedHashMap<String, String>()
                headers["Cache-Control"] = "no-store"
                headers["Access-Control-Allow-Origin"] = "*"
                conn.getHeaderField("Accept-Ranges")?.let { headers["Accept-Ranges"] = it }
                conn.getHeaderField("ETag")?.let { headers["ETag"] = it }

                val bytes = if (safeMethod == "HEAD") {
                    ByteArray(0)
                } else {
                    val rawStream = if (code in 200..399) {
                        conn.inputStream
                    } else {
                        conn.errorStream ?: java.io.ByteArrayInputStream(ByteArray(0))
                    }
                    // 读入内存字节流并立即关闭 Socket 连接，防止 C++ 本地 HTTP Server 并发连接阻塞或连接泄露
                    rawStream.use { it.readBytes() }
                }
                if (safeMethod != "HEAD") {
                    headers["Content-Length"] = bytes.size.toString()
                }
                conn.disconnect()

                return HostedHttpResponse(
                    mimeType = mimeType,
                    encoding = charset,
                    statusCode = code,
                    reasonPhrase = reason,
                    headers = headers,
                    body = java.io.ByteArrayInputStream(bytes)
                )
            } catch (t: Throwable) {
                lastError = t
                if (attempt == 0) {
                    runCatching { Thread.sleep(60L) }
                }
            }
        }
        Log.e(TAG, "fetchHostedResource failed for $directUrl", lastError)
        return null
    }

    private fun guessMimeFromPath(path: String?): String {
        val lower = path?.lowercase().orEmpty()
        return when {
            lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html"
            lower.endsWith(".css") -> "text/css"
            lower.endsWith(".js") || lower.endsWith(".mjs") -> "application/javascript"
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".svg") -> "image/svg+xml"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".woff2") -> "font/woff2"
            lower.endsWith(".woff") -> "font/woff"
            lower.endsWith(".ttf") -> "font/ttf"
            else -> "application/octet-stream"
        }
    }

    private fun ensureViewerServer(): HttpServer {
        ensureNativeLoaded()
        synchronized(viewerLock) {
            viewerServer?.let { existing ->
                if (existing.isRunning()) return existing
                Log.w(TAG, "odr viewer http server stopped unexpectedly; recreating instance")
                runCatching { existing.clear() }
                viewerServer = null
            }
            val server = HttpServer()
            val port = bindServer(server, PREFERRED_SERVER_PORT)
            viewerServerPort = port
            viewerServer = server
            startDaemonListenThread(server, "odr-viewer-http")
            // 等待 C++ HttpServer 监听循环真正进入 isRunning 状态，消除冷启动首次打开文档时的竞态黑屏
            val deadline = System.currentTimeMillis() + 800L
            while (!server.isRunning() && System.currentTimeMillis() < deadline) {
                runCatching { Thread.sleep(10L) }
            }
            Log.i(TAG, "odr viewer http server listening on 127.0.0.1:$port running=${server.isRunning()}")
            return server
        }
    }

    private fun ensureSearchServer(): HttpServer {
        ensureNativeLoaded()
        synchronized(searchLock) {
            searchServer?.let { existing ->
                if (existing.isRunning()) return existing
            }
            val server = HttpServer()
            val port = bindServer(server, ANY_PORT)
            searchServerPort = port
            searchServer = server
            startDaemonListenThread(server, "odr-search-http")
            val deadline = System.currentTimeMillis() + 600L
            while (!server.isRunning() && System.currentTimeMillis() < deadline) {
                runCatching { Thread.sleep(10L) }
            }
            return server
        }
    }

    private fun bindServer(server: HttpServer, preferredPort: Int): Int {
        if (preferredPort != ANY_PORT) {
            try {
                return server.bind(SERVER_BIND_ADDRESS, preferredPort)
            } catch (e: OdrException.ServerSocketDenied) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Preferred port $preferredPort busy, falling back to ephemeral port", e)
            }
        }
        return server.bind(SERVER_BIND_ADDRESS, ANY_PORT)
    }

    private fun startDaemonListenThread(server: HttpServer, threadName: String) {
        Thread {
            try {
                server.listen()
            } catch (t: Throwable) {
                Log.e(TAG, "$threadName listen stopped", t)
            }
        }.apply {
            isDaemon = true
            name = threadName
            start()
        }
    }

    fun clearViewerSession() {
        synchronized(viewerLock) {
            runCatching { viewerServer?.clear() }
            activeHtmlService = null
            activeDecodedFile = null
        }
    }

    private fun spreadsheetCellBudget(context: Context): Long {
        val am = context.getSystemService<ActivityManager>()
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalMem = memInfo.totalMem
        val lowRam = am?.isLowRamDevice == true
        return when {
            lowRam || totalMem < 3L * GIGABYTE -> 50000L
            totalMem < 6L * GIGABYTE -> 100000L
            else -> 150000L
        }
    }

    private fun openDecrypted(
        inputPath: String,
        password: String?,
        filename: String?
    ): DecodedFile {
        ensureNativeLoaded()
        val file = CoreFile(inputPath, filename).use { Odr.open(it) }
        if (!file.passwordEncrypted()) {
            return file
        }
        if (!file.capabilities().decrypt) {
            file.close()
            throw UndecryptableFileException(inputPath)
        }
        if (password == null) {
            file.close()
            throw OdrException.FileEncrypted(inputPath)
        }
        return file.decrypt(password)
    }

    private fun documentOf(file: DecodedFile): Document? =
        when {
            file.isDocumentFile -> file.asDocumentFile().document()
            file.isCsvFile -> file.asCsvFile().document()
            else -> null
        }

    private fun resolveEditingKind(file: DecodedFile, document: Document?): OdrEditingKind {
        val capabilities = file.capabilities()
        if (!capabilities.edit || !capabilities.save) {
            return OdrEditingKind.NONE
        }
        if (document == null || !document.isEditable) {
            return OdrEditingKind.NONE
        }
        if (file.encryptionState() == EncryptionState.DECRYPTED) {
            return OdrEditingKind.ENCRYPTED
        }
        if (!document.isSavable) {
            return OdrEditingKind.NONE
        }
        return when (document.documentType()) {
            DocumentType.SPREADSHEET -> OdrEditingKind.SHEET
            DocumentType.PRESENTATION -> OdrEditingKind.PRESENTATION
            else -> OdrEditingKind.DOCUMENT
        }
    }

    private fun selectViews(file: DecodedFile, views: List<HtmlView>): List<HtmlView> {
        val isSpreadsheet =
            file.isDocumentFile && file.asDocumentFile().documentType() == DocumentType.SPREADSHEET
        if (isSpreadsheet) {
            val sheets = views.filter { it.name() != "document" }
            if (sheets.isNotEmpty()) return sheets
        }
        val docViews = views.filter { it.name() == "document" }
        return if (docViews.isNotEmpty()) docViews else views
    }

    /**
     * 使用 OpenDocument.core 将本地 Office / ODF / CSV 文件翻译并托管至本机回环 HTTP 服务。
     */
    fun loadDocument(
        context: Context,
        sourceFile: File,
        password: String? = null,
        paging: Boolean = true,
        singlePage: Boolean = false,
        textScale: Float = 1f
    ): OdrLoadResult {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return OdrLoadResult.Error("文件不存在或无法读取")
        }
        if (sourceFile.length() == 0L) {
            return OdrLoadResult.Error("文档为空文件（0 字节）")
        }

        return synchronized(viewerLock) {
            try {
                val server = ensureViewerServer()
                server.clear()

                val file = openDecrypted(sourceFile.absolutePath, password, sourceFile.name)
                val fileType = file.fileType()
                val documentType = Odr.documentTypeByFileType(fileType) ?: DocumentType.UNKNOWN
                val supportsDarkening = Odr.capabilitiesByFileType(fileType)?.colorScheme ?: true

                val editingKind = documentOf(file).use { doc ->
                    resolveEditingKind(file, doc)
                }

                val htmlConfig = HtmlConfig().apply {
                    embedImages = false
                    embedShippedResources = true
                    relativeResourcePaths = false
                    textDocumentMargin = paging || singlePage
                    textDocumentPagination = paging || singlePage
                    this.textScale = textScale.toDouble()
                    pageLayout = if (singlePage) HtmlPageLayout.SINGLE else HtmlPageLayout.CONTINUOUS
                    pageBorders = !singlePage
                    textDocumentPageBorders = !singlePage
                    editable = editingKind.isEditable
                    // 解锁完整文档级编辑能力（对应 OpenDocument.droid Pro/FOSS）
                    editingScope = HtmlEditingScope.DOCUMENT
                    editingFramePrompt = "编辑内容"
                    hostMessageHandler = OdrPageWebView.HOST_MESSAGE_HANDLER
                    sheetEditOnClick = true
                    colorScheme = HtmlColorScheme.SYSTEM
                    lazyLayout = true
                    lazyLoading = true
                    spreadsheetLimit = TableDimensions(SPREADSHEET_MAX_ROWS, SPREADSHEET_MAX_COLS)
                    spreadsheetCellLimit = spreadsheetCellBudget(context)
                    spreadsheetLimitByContent = true
                }

                val prefix = "odr${renderCounter.incrementAndGet()}"
                val service = Html.translate(file, htmlConfig)
                server.connectService(service, prefix)
                // 保持强引用，防止 GC 提前释放 C++ 端的 HtmlService / DecodedFile
                activeDecodedFile = file
                activeHtmlService = service

                val selectedViews = selectViews(file, service.listViews())
                val hostedViews = selectedViews.map { view ->
                    OdrHostedView(
                        name = view.name().ifBlank { "文档" },
                        url = "http://$SERVER_URL_HOST:$viewerServerPort/file/$prefix/${view.path()}",
                        sheetCut = view.sheetCut()?.let {
                            OdrSheetCut(
                                contentRows = it.content.rows,
                                contentColumns = it.content.columns,
                                renderedRows = it.rendered.rows,
                                renderedColumns = it.rendered.columns
                            )
                        }
                    )
                }

                if (hostedViews.isEmpty()) {
                    OdrLoadResult.Error("未能从该文档解析出可渲染视图")
                } else {
                    OdrLoadResult.Success(
                        OdrLoadedDocument(
                            sourceFile = sourceFile,
                            fileType = fileType,
                            documentType = documentType,
                            views = hostedViews,
                            editingKind = editingKind,
                            singlePage = singlePage,
                            paging = paging,
                            supportsDarkening = supportsDarkening
                        )
                    )
                }
            } catch (_: OdrException.FileEncrypted) {
                OdrLoadResult.PasswordRequired(wrongPassword = password != null)
            } catch (_: UndecryptableFileException) {
                OdrLoadResult.Undecryptable("该旧版加密二进制文档（.doc / .xls / .ppt）暂不支持直接解密打开")
            } catch (e: OdrException) {
                if (password != null) {
                    OdrLoadResult.PasswordRequired(wrongPassword = true)
                } else {
                    Log.e(TAG, "OdrException loading ${sourceFile.name}", e)
                    OdrLoadResult.Error("文档解析失败：${e.message ?: e.javaClass.simpleName}")
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Unexpected error loading ${sourceFile.name}", t)
                OdrLoadResult.Error("打开失败：${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    /**
     * 将 WebView 编辑器返回的 JSON 操作负载应用至原文档，并通过临时备份原子回写至原路径。
     */
    fun saveEdits(
        context: Context,
        sourceFile: File,
        password: String?,
        kind: OdrEditingKind,
        payload: String
    ): Result<Unit> {
        if (!kind.isEditable) {
            return Result.failure(IOException("当前文档格式不支持直接编辑保存"))
        }
        val cacheDir = File(context.cacheDir, "odr_edit_tmp").apply { mkdirs() }
        var tempOutput: File? = null
        var backupFile: File? = null

        return try {
            openDecrypted(sourceFile.absolutePath, password, sourceFile.name).use { decoded ->
                val ext = Odr.fileExtensionByFileType(decoded.fileType()).ifBlank { sourceFile.extension }
                val outFile = File(cacheDir, "edited_${System.currentTimeMillis()}.$ext")
                tempOutput = outFile

                val doc = checkNotNull(documentOf(decoded)) { "无法获取可编辑文档对象" }
                doc.use {
                    it.edit(payload)
                    it.save(outFile.absolutePath)
                }
            }

            val produced = checkNotNull(tempOutput)
            if (!produced.exists() || produced.length() <= 0L) {
                throw IOException("保存生成的文档为空")
            }

            // 原子安全回写：先备份原文件，覆盖失败时自动回滚
            backupFile = File(cacheDir, "backup_${System.currentTimeMillis()}_${sourceFile.name}")
            copyFile(sourceFile, backupFile)

            try {
                copyFile(produced, sourceFile)
            } catch (writeErr: Throwable) {
                runCatching { copyFile(backupFile, sourceFile) }
                throw writeErr
            }

            plainTextSearchCache.remove(sourceFile.absolutePath)
            Result.success(Unit)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to save edits to ${sourceFile.absolutePath}", t)
            Result.failure(t)
        } finally {
            tempOutput?.delete()
            backupFile?.delete()
        }
    }

    /**
     * 通过 OpenDocument.core 提取 Office/ODF 文档纯文本供全盘文档内容搜索使用（不干扰前台阅读器服务）。
     */
    fun extractSearchableText(file: File): String? {
        if (!file.exists() || !file.isFile || file.length() <= 0L || file.length() > 24L * 1024L * 1024L) {
            return null
        }
        val mod = file.lastModified()
        plainTextSearchCache[file.absolutePath]?.let { (cachedMod, cachedText) ->
            if (cachedMod == mod) return cachedText
        }

        return synchronized(searchLock) {
            try {
                val server = ensureSearchServer()
                server.clear()

                val decoded = CoreFile(file.absolutePath, file.name).use { Odr.open(it) }
                if (decoded.passwordEncrypted()) {
                    decoded.close()
                    return@synchronized null
                }

                val cfg = HtmlConfig().apply {
                    embedImages = false
                    embedShippedResources = false
                    relativeResourcePaths = false
                    editable = false
                    lazyLayout = false
                    lazyLoading = false
                    spreadsheetLimit = TableDimensions(2000, 100)
                    spreadsheetCellLimit = 25000L
                    spreadsheetLimitByContent = true
                }

                val prefix = "srch${searchCounter.incrementAndGet()}"
                val service = Html.translate(decoded, cfg)
                server.connectService(service, prefix)

                val views = selectViews(decoded, service.listViews()).take(8)
                val sb = StringBuilder()
                for (view in views) {
                    val url = "http://$SERVER_URL_HOST:$searchServerPort/file/$prefix/${view.path()}"
                    val html = fetchLocalHtml(url) ?: continue
                    val stripped = stripHtmlToPlainText(html)
                    if (stripped.isNotBlank()) {
                        if (sb.isNotEmpty()) sb.append('\n')
                        sb.append(stripped)
                    }
                    if (sb.length >= 200_000) break
                }

                server.clear()
                val result = sb.toString().trim()
                if (result.isNotEmpty()) {
                    plainTextSearchCache[file.absolutePath] = mod to result
                    result
                } else {
                    null
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Search text extraction skipped for ${file.name}: ${t.message}")
                null
            }
        }
    }

    private fun fetchLocalHtml(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection(Proxy.NO_PROXY) as? HttpURLConnection) ?: return null
        return try {
            conn.connectTimeout = 4000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val buf = CharArray(8192)
                    val out = StringBuilder()
                    var n = reader.read(buf)
                    while (n > 0 && out.length < 600_000) {
                        out.append(buf, 0, n)
                        n = reader.read(buf)
                    }
                    out.toString()
                }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private val SCRIPT_STYLE_REGEX = Regex("<(script|style)[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")

    private fun stripHtmlToPlainText(html: String): String {
        val withoutScripts = SCRIPT_STYLE_REGEX.replace(html, " ")
        val withoutTags = HTML_TAG_REGEX.replace(withoutScripts, " ")
        return withoutTags
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .let { WHITESPACE_REGEX.replace(it, " ").trim() }
    }

    private fun copyFile(src: File, dst: File) {
        FileInputStream(src).use { input ->
            FileOutputStream(dst, false).use { output ->
                input.copyTo(output, bufferSize = 32 * 1024)
                output.fd.sync()
            }
        }
    }

    class UndecryptableFileException(path: String) : IOException("Cannot decrypt legacy file: $path")
}
