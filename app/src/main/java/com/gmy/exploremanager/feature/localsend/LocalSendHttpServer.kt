package com.gmy.exploremanager.feature.localsend

import android.os.Environment
import android.os.SystemClock
import android.util.Log
import com.google.gson.Gson
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * 步骤 11 (Prompt 11) 完整实现：嵌入式 NanoHTTPD 接收服务端 + 工作线程主动握手 + CompletableDeferred 接收确认弹窗挂起
 *
 * 1. 在 `createClientHandler().run()` 开头主动调用 `socket.startHandshake()` 提取对端证书 SHA-256 指纹。
 * 2. 收到 `/api/localsend/v2/prepare-upload` 时：
 *    - 支持 PIN 码校验（错误超 3 次返回 429）；
 *    - 若开启了接收前确认（`requireUserApprovalProvider() == true`），通过 `CompletableDeferred` 挂起当前请求并在 `LocalSendScreen` 弹出黑金确认框（支持勾选部分文件接收与修改保存目录），用户点击同意后再返回 `sessionId` 与 `token`；
 *    - 支持接收带子目录相对路径（如 `folder/sub/file.txt`）的文件并自动创建父目录。
 * 3. 在 `/api/localsend/v2/upload` 中以 32KB 缓冲流式写入并回调 `onFileReceivedRecord` 写入传输历史。
 */
class LocalSendHttpServer(
    private val gson: Gson,
    tlsIdentity: LocalSendTlsIdentity,
    private val localDeviceProvider: () -> LocalSendDeviceInfo,
    private val onPeerRegistered: (LocalSendDeviceInfo, String) -> Unit,
    private val onProgressUpdate: (TransferTaskProgress) -> Unit,
    private val onTextMessageReceived: (String, String) -> Unit,
    private val onFileReceivedRecord: (TransferHistoryRecord) -> Unit = {},
    private val receivePinProvider: () -> String? = { null },
    private val saveDirProvider: () -> File = {
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "GMYExplore")
    },
    private val requireUserApprovalProvider: () -> Boolean = { true },
    private val onApprovalRequest: (IncomingPrepareApprovalRequest) -> Unit = {},
    private val onTransferActiveChanged: (Boolean) -> Unit = {},
    private val encryptionEnabled: Boolean = true,
    bindAddress: String? = null,
    port: Int = LocalSendProtocol.DEFAULT_PORT
) : NanoHTTPD(bindAddress, port) {

    private val clientFingerprint = ThreadLocal<String?>()
    private val failedPinAttempts = ConcurrentHashMap<String, Int>()
    private val activeSessions = ConcurrentHashMap<String, IncomingSession>()
    private val cancelledSessions = ConcurrentHashMap<String, Boolean>()

    data class IncomingSession(
        val sessionId: String,
        val peerInfo: LocalSendDeviceInfo,
        val remoteIp: String,
        val targets: Map<String, IncomingTarget>,
        val totalSessionBytes: Long = targets.values.sumOf { it.meta.size },
        val sessionReceivedBytes: AtomicLong = AtomicLong(0L),
        val startElapsedMs: Long = SystemClock.elapsedRealtime(),
        val lastUiNotifyMs: AtomicLong = AtomicLong(0L)
    )

    data class IncomingTarget(
        val fileId: String,
        val token: String,
        val meta: IncomingFileDto,
        val destFile: File,
        @Volatile var completed: Boolean = false,
        @Volatile var cancelled: Boolean = false
    )

    init {
        if (encryptionEnabled) {
            val sslFactory = tlsIdentity.createSslContext().serverSocketFactory
            setServerSocketFactory(object : ServerSocketFactory {
                override fun create(): ServerSocket =
                    (sslFactory.createServerSocket() as SSLServerSocket).apply {
                        reuseAddress = true
                        receiveBufferSize = SOCKET_BUF_BYTES
                        // 使用 wantClientAuth 而非强制 needClientAuth，兼容官方 Windows/macOS LocalSend 桌面端
                        wantClientAuth = true
                    }
            })
        } else {
            setServerSocketFactory(object : ServerSocketFactory {
                override fun create(): ServerSocket =
                    ServerSocket().apply {
                        reuseAddress = true
                        receiveBufferSize = SOCKET_BUF_BYTES
                    }
            })
        }
    }

    override fun createClientHandler(socket: Socket, inputStream: InputStream): ClientHandler {
        return object : ClientHandler(inputStream, socket) {
            override fun run() {
                try {
                    runCatching {
                        socket.tcpNoDelay = true
                        socket.receiveBufferSize = SOCKET_BUF_BYTES
                        socket.sendBufferSize = SOCKET_BUF_BYTES
                        socket.soTimeout = 300_000
                    }
                    if (socket is SSLSocket) {
                        socket.startHandshake()
                        val peerCert = socket.session.peerCertificates.firstOrNull()
                            ?: throw IllegalStateException("Peer did not present client certificate")
                        clientFingerprint.set(LocalSendTlsIdentity.certificateFingerprint(peerCert))
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "TLS handshake warning: ${e.message}")
                }
                try {
                    super.run()
                } finally {
                    clientFingerprint.remove()
                }
            }
        }
    }

    override fun serve(session: IHTTPSession): Response {
        return try {
            if (session.method == Method.GET && session.uri == LocalSendProtocol.INFO_PATH) {
                val info = LocalSendInfoResponse.from(localDeviceProvider())
                return newFixedLengthResponse(Response.Status.OK, MIME_JSON, gson.toJson(info))
            }
            if (session.method != Method.POST) {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
            }
            when (session.uri) {
                LocalSendProtocol.REGISTER_PATH -> handleRegister(session)
                LocalSendProtocol.PREPARE_UPLOAD_PATH -> handlePrepareUpload(session)
                LocalSendProtocol.UPLOAD_PATH -> handleReceiveFile(session)
                LocalSendProtocol.CANCEL_PATH -> handleCancel(session)
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Serve error on ${session.uri}", e)
            newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, e.message ?: "Bad request")
        }
    }

    private fun handleRegister(session: IHTTPSession): Response {
        val peer = gson.fromJson(readUtf8Body(session), LocalSendDeviceInfo::class.java)
            ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Invalid JSON")
        if (!isValidIdentity(peer)) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Invalid certificate fingerprint")
        }
        onPeerRegistered(peer, session.remoteIpAddress)
        return newFixedLengthResponse(Response.Status.OK, MIME_JSON, gson.toJson(localDeviceProvider()))
    }

    private fun handlePrepareUpload(session: IHTTPSession): Response {
        checkPinIfRequired(session)?.let { return it }
        val req = gson.fromJson(readUtf8Body(session), PrepareUploadRequestDto::class.java)
            ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Invalid JSON")
        if (!isValidIdentity(req.info)) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Invalid certificate")
        }

        // 若是纯文本消息（如剪贴板快传），直接通知 UI 展示并返回 204 No Content
        req.plainTextMessage()?.let { textMsg ->
            onTextMessageReceived(req.info.alias, textMsg)
            return newFixedLengthResponse(Response.Status.NO_CONTENT, MIME_PLAINTEXT, "")
        }
        if (req.files.isEmpty()) {
            return newFixedLengthResponse(Response.Status.NO_CONTENT, MIME_PLAINTEXT, "")
        }

        val defaultDir = saveDirProvider().apply { mkdirs() }
        var targetSaveDir = defaultDir
        var acceptedFileMap = req.files
        val previewTotalBytes = req.files.values.sumOf { it.size }
        val firstFileName = req.files.values.firstOrNull()?.fileName ?: "未知文件"

        // 先行立刻通知接收端横幅，不等大文件写入或确认耗时才出现提示
        onProgressUpdate(
            TransferTaskProgress(
                sessionId = "incoming_prep_${System.currentTimeMillis()}",
                peerAlias = req.info.alias,
                isIncoming = true,
                currentFileName = firstFileName,
                currentFileIndex = 1,
                totalFileCount = req.files.size,
                transferredBytes = 0L,
                totalBytes = previewTotalBytes,
                statusText = if (requireUserApprovalProvider()) {
                    "收到来自 ${req.info.alias} 的 ${req.files.size} 个文件，请在弹窗确认接收..."
                } else {
                    "即将高速接收来自 ${req.info.alias} 的 ${req.files.size} 个文件..."
                }
            )
        )

        // 步骤 11 (Prompt 11)：若开启了接收确认弹窗，通过 CompletableDeferred 挂起等待用户在 Compose 界面确认
        if (requireUserApprovalProvider()) {
            val deferred = CompletableDeferred<IncomingApprovalDecision>()
            val approvalReq = IncomingPrepareApprovalRequest(
                requestId = UUID.randomUUID().toString(),
                senderInfo = req.info,
                remoteIp = session.remoteIpAddress,
                files = req.files,
                defaultSaveDir = defaultDir,
                decisionDeferred = deferred
            )
            onApprovalRequest(approvalReq)
            val decision = runBlocking {
                withTimeoutOrNull(120_000L) {
                    deferred.await()
                }
            }
            if (decision == null || !decision.accepted || decision.selectedFileIds.isEmpty()) {
                return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Rejected by user")
            }
            targetSaveDir = decision.customSaveDir.apply { mkdirs() }
            acceptedFileMap = req.files.filterKeys { it in decision.selectedFileIds }
        }

        val sessionId = UUID.randomUUID().toString()
        val reservedPaths = HashSet<String>()
        val targets = acceptedFileMap.mapValues { (fileId, dto) ->
            val dest = resolveRelativeOrUniqueFile(targetSaveDir, dto.fileName, fileId, reservedPaths)
            IncomingTarget(
                fileId = fileId,
                token = UUID.randomUUID().toString(),
                meta = dto,
                destFile = dest
            )
        }
        activeSessions[sessionId] = IncomingSession(sessionId, req.info, session.remoteIpAddress, targets)
        onTransferActiveChanged(true)
        val resp = PrepareUploadResponseDto(
            sessionId = sessionId,
            files = targets.mapValues { it.value.token }
        )
        return newFixedLengthResponse(Response.Status.OK, MIME_JSON, gson.toJson(resp)).apply {
            closeConnection(true)
        }
    }

    private fun handleReceiveFile(session: IHTTPSession): Response {
        val sessionId = session.parms["sessionId"]
            ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing sessionId").apply { closeConnection(true) }
        val fileId = session.parms["fileId"]
            ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing fileId").apply { closeConnection(true) }
        val token = session.parms["token"]
            ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing token").apply { closeConnection(true) }

        val incomingSession = activeSessions[sessionId]
        val target = incomingSession?.targets?.get(fileId)
            ?: return if (cancelledSessions.remove(sessionId) == true) {
                newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Transfer cancelled").apply { closeConnection(true) }
            } else {
                newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Unknown session or fileId").apply { closeConnection(true) }
            }

        if (target.token != token) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Token mismatch").apply { closeConnection(true) }
        }
        if (target.completed) {
            return newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "").apply { closeConnection(true) }
        }

        val isChunked = isChunkedTransfer(session)
        val contentLength = headerValueIgnoreCase(session, "content-length")?.toLongOrNull()
        if (!isChunked && contentLength != null && contentLength != target.meta.size) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Content-Length mismatch").apply { closeConnection(true) }
        }

        val totalSessionBytes = incomingSession.totalSessionBytes
        val fileIndex = incomingSession.targets.keys.indexOf(fileId).coerceAtLeast(0) + 1
        val totalFiles = incomingSession.targets.size
        val expectedSha = target.meta.sha256?.takeIf { it.isNotBlank() }
        val digest = if (expectedSha != null) MessageDigest.getInstance("SHA-256") else null
        val sourceStream: InputStream = if (isChunked) ChunkedHttpInputStream(session.inputStream) else session.inputStream
        val parentDir = (target.destFile.parentFile ?: saveDirProvider()).apply { mkdirs() }
        val partFile = File(parentDir, ".${target.destFile.name}.${UUID.randomUUID().toString().take(8)}.gmy_part")

        return try {
            var received = 0L
            BufferedOutputStream(FileOutputStream(partFile), FILE_WRITE_BUF_BYTES).use { bos ->
                val buffer = ByteArray(BUFFER_SIZE)
                // chunked 传输需一直读到末尾 0\r\n\r\n 结束块；定长传输精确读满 target.meta.size 字节
                while (isChunked || received < target.meta.size) {
                    if (target.cancelled || !activeSessions.containsKey(sessionId)) {
                        runCatching { partFile.delete() }
                        onTransferActiveChanged(activeSessions.isNotEmpty())
                        return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Cancelled").apply { closeConnection(true) }
                    }
                    val toRead = if (isChunked) {
                        buffer.size
                    } else {
                        minOf(buffer.size.toLong(), target.meta.size - received).toInt()
                    }
                    val count = sourceStream.read(buffer, 0, toRead)
                    if (count < 0) break
                    if (isChunked && received + count > target.meta.size) {
                        runCatching { partFile.delete() }
                        return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Payload exceeds declared size").apply { closeConnection(true) }
                    }
                    bos.write(buffer, 0, count)
                    digest?.update(buffer, 0, count)
                    received += count
                    val sessionTotalDone = incomingSession.sessionReceivedBytes.addAndGet(count.toLong())

                    val now = SystemClock.elapsedRealtime()
                    val prevNotify = incomingSession.lastUiNotifyMs.get()
                    if (now - prevNotify >= UI_PROGRESS_INTERVAL_MS && incomingSession.lastUiNotifyMs.compareAndSet(prevNotify, now)) {
                        val elapsedMs = (now - incomingSession.startElapsedMs).coerceAtLeast(1L)
                        val speedBps = (sessionTotalDone * 1000L) / elapsedMs
                        onProgressUpdate(
                            TransferTaskProgress(
                                sessionId = sessionId,
                                peerAlias = incomingSession.peerInfo.alias,
                                isIncoming = true,
                                currentFileName = target.meta.fileName,
                                currentFileIndex = fileIndex,
                                totalFileCount = totalFiles,
                                transferredBytes = sessionTotalDone,
                                totalBytes = totalSessionBytes,
                                bytesPerSec = speedBps,
                                statusText = "正在高速接收 ${target.meta.fileName}"
                            )
                        )
                    }
                }
                bos.flush()
            }
            if (received != target.meta.size) {
                runCatching { partFile.delete() }
                return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Truncated body").apply { closeConnection(true) }
            }
            if (expectedSha != null && digest != null) {
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!expectedSha.equals(actualSha, ignoreCase = true)) {
                    runCatching { partFile.delete() }
                    return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "SHA-256 mismatch").apply { closeConnection(true) }
                }
            }
            val finalDest = if (target.destFile.exists()) {
                resolveRelativeOrUniqueFile(parentDir, target.destFile.name, fileId)
            } else {
                target.destFile
            }
            if (!partFile.renameTo(finalDest)) {
                partFile.copyTo(finalDest, overwrite = true)
                runCatching { partFile.delete() }
            }
            target.completed = true
            onFileReceivedRecord(
                TransferHistoryRecord(
                    id = "${sessionId}_$fileId",
                    fileName = finalDest.name,
                    filePath = finalDest.absolutePath,
                    sizeBytes = finalDest.length(),
                    peerAlias = incomingSession.peerInfo.alias,
                    isIncoming = true
                )
            )
            val allDone = incomingSession.targets.values.all { it.completed || it.cancelled }
            if (allDone) {
                activeSessions.remove(sessionId)
                onTransferActiveChanged(activeSessions.isNotEmpty())
                val elapsedMs = (SystemClock.elapsedRealtime() - incomingSession.startElapsedMs).coerceAtLeast(1L)
                val finalTotal = incomingSession.sessionReceivedBytes.get().coerceAtLeast(totalSessionBytes)
                val avgBps = (finalTotal * 1000L) / elapsedMs
                onProgressUpdate(
                    TransferTaskProgress(
                        sessionId = sessionId,
                        peerAlias = incomingSession.peerInfo.alias,
                        isIncoming = true,
                        currentFileName = finalDest.name,
                        currentFileIndex = totalFiles,
                        totalFileCount = totalFiles,
                        transferredBytes = totalSessionBytes,
                        totalBytes = totalSessionBytes,
                        bytesPerSec = avgBps,
                        statusText = "接收完成，已保存至 ${finalDest.parentFile?.name ?: "GMYExplore"}",
                        isCompleted = true
                    )
                )
            }
            newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "").apply { closeConnection(true) }
        } catch (e: Exception) {
            runCatching { partFile.delete() }
            onTransferActiveChanged(activeSessions.isNotEmpty())
            newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Receive interrupted").apply { closeConnection(true) }
        }
    }

    private fun handleCancel(session: IHTTPSession): Response {
        val sessionId = session.parms["sessionId"]
            ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing sessionId")
        cancelSession(sessionId)
        return newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "")
    }

    fun cancelSession(sessionId: String) {
        cancelledSessions[sessionId] = true
        activeSessions.remove(sessionId)?.targets?.values?.forEach { target ->
            if (!target.completed) {
                target.cancelled = true
                target.destFile.delete()
            }
        }
    }

    private fun checkPinIfRequired(session: IHTTPSession): Response? {
        val remoteIp = session.remoteIpAddress
        val supplied = session.parms[LocalSendProtocol.PIN_QUERY_PARAMETER]
        val attempts = failedPinAttempts[remoteIp] ?: 0
        return when (LocalSendPinAuthenticator.check(receivePinProvider(), supplied, attempts)) {
            LocalSendPinAuthenticator.Result.NOT_REQUIRED -> null
            LocalSendPinAuthenticator.Result.ACCEPTED -> {
                failedPinAttempts.remove(remoteIp)
                null
            }
            LocalSendPinAuthenticator.Result.INVALID -> {
                if (supplied != null) failedPinAttempts[remoteIp] = attempts + 1
                newFixedLengthResponse(Response.Status.UNAUTHORIZED, MIME_PLAINTEXT, "PIN required or invalid").apply {
                    closeConnection(true)
                }
            }
            LocalSendPinAuthenticator.Result.TOO_MANY_ATTEMPTS ->
                newFixedLengthResponse(Response.Status.TOO_MANY_REQUESTS, MIME_PLAINTEXT, "Too many PIN attempts").apply {
                    closeConnection(true)
                }
        }
    }

    private fun isValidIdentity(device: LocalSendDeviceInfo): Boolean {
        val peerCertFp = clientFingerprint.get()
        return device.fingerprint.isNotBlank() &&
            device.port in 1..65535 &&
            (!encryptionEnabled || peerCertFp.isNullOrBlank() || LocalSendTlsIdentity.fingerprintsMatch(device.fingerprint, peerCertFp))
    }

    private fun headerValueIgnoreCase(session: IHTTPSession, name: String): String? {
        return session.headers[name.lowercase()]
            ?: session.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }

    private fun isChunkedTransfer(session: IHTTPSession): Boolean {
        return headerValueIgnoreCase(session, "transfer-encoding")
            ?.split(',')
            ?.any { it.trim().equals("chunked", ignoreCase = true) } == true
    }

    private fun readUtf8Body(session: IHTTPSession): String {
        if (isChunkedTransfer(session)) {
            val chunked = ChunkedHttpInputStream(session.inputStream)
            val baos = java.io.ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (true) {
                val n = chunked.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_JSON_BODY_BYTES) throw IOException("Body out of bounds")
                baos.write(buf, 0, n)
            }
            return String(baos.toByteArray(), StandardCharsets.UTF_8).trim()
        }
        val length = headerValueIgnoreCase(session, "content-length")?.toIntOrNull()
            ?: throw IOException("Missing content-length")
        if (length < 0 || length > MAX_JSON_BODY_BYTES) throw IOException("Body out of bounds")
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = session.inputStream.read(bytes, offset, length - offset)
            if (read < 0) throw IOException("Premature EOF")
            offset += read
        }
        return String(bytes, StandardCharsets.UTF_8).trim()
    }

    /**
     * 解码 HTTP/1.1 `Transfer-Encoding: chunked` 请求体，兼容官方 Windows/macOS LocalSend 桌面端流式上传。
     */
    private class ChunkedHttpInputStream(private val source: InputStream) : InputStream() {
        private var remainingInChunk = 0L
        private var finished = false

        override fun read(): Int {
            val single = ByteArray(1)
            return if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 0xff
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (finished) return -1
            if (remainingInChunk == 0L) readNextChunk()
            if (finished) return -1

            val count = source.read(buffer, offset, minOf(length.toLong(), remainingInChunk).toInt())
            if (count < 0) throw IOException("Unexpected end of chunked body")
            remainingInChunk -= count
            if (remainingInChunk == 0L) consumeCrlf()
            return count
        }

        private fun readNextChunk() {
            val sizeLine = readAsciiLine()
            val hexSize = sizeLine.substringBefore(';').trim()
            remainingInChunk = hexSize.toLongOrNull(16) ?: throw IOException("Invalid chunk size: $hexSize")
            if (remainingInChunk < 0L) throw IOException("Negative chunk size")
            if (remainingInChunk == 0L) {
                while (readAsciiLine().isNotEmpty()) Unit
                finished = true
            }
        }

        private fun consumeCrlf() {
            if (source.read() != '\r'.code || source.read() != '\n'.code) {
                throw IOException("Invalid chunk terminator")
            }
        }

        private fun readAsciiLine(): String {
            val output = StringBuilder()
            while (output.length < MAX_CHUNK_LINE_BYTES) {
                val next = source.read()
                if (next < 0) throw IOException("Unexpected end of chunked body")
                if (next == '\r'.code) {
                    if (source.read() != '\n'.code) throw IOException("Invalid chunk line terminator")
                    return output.toString()
                }
                output.append(next.toChar())
            }
            throw IOException("Chunk line is too long")
        }

        private companion object {
            const val MAX_CHUNK_LINE_BYTES = 8 * 1024
        }
    }

    /**
     * 支持接收相对子路径（如 `folder/sub/file.txt`）并自动防止路径穿越与重名覆盖
     */
    private fun resolveRelativeOrUniqueFile(
        baseDir: File,
        rawFileName: String,
        fallbackId: String,
        reservedPaths: MutableSet<String> = mutableSetOf()
    ): File {
        val normalized = rawFileName.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/")
            .ifBlank { "received_$fallbackId" }

        val target = File(baseDir, normalized)
        val parent = target.parentFile ?: baseDir
        parent.mkdirs()
        if (!target.exists() && reservedPaths.add(target.absolutePath.lowercase())) {
            return target
        }

        val name = target.name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        var candidate = File(parent, "${stem}_($counter)$ext")
        while (candidate.exists() || !reservedPaths.add(candidate.absolutePath.lowercase())) {
            counter++
            candidate = File(parent, "${stem}_($counter)$ext")
        }
        return candidate
    }

    companion object {
        private const val TAG = "LocalSendHttpServer"
        private const val MIME_JSON = "application/json; charset=utf-8"
        private const val BUFFER_SIZE = 256 * 1024
        private const val FILE_WRITE_BUF_BYTES = 512 * 1024
        private const val SOCKET_BUF_BYTES = 512 * 1024
        private const val UI_PROGRESS_INTERVAL_MS = 150L
        private const val MAX_JSON_BODY_BYTES = 256 * 1024
    }
}
