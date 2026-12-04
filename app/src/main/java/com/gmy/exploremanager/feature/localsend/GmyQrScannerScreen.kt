package com.gmy.exploremanager.feature.localsend

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.gmy.exploremanager.ui.theme.GmyColors
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.atomic.AtomicBoolean

sealed class ScannedQrAction {
    data class WifiHotspot(val ssid: String, val passphrase: String) : ScannedQrAction()
    data class WebOrLocalSendUrl(val url: String) : ScannedQrAction()
    data class PlainText(val raw: String) : ScannedQrAction()
}

fun parseGmyQrPayload(raw: String): ScannedQrAction {
    val trimmed = raw.trim()
    if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
        val ssid = extractWifiField(trimmed, "S")
        val pass = extractWifiField(trimmed, "P")
        if (ssid.isNotEmpty()) {
            return ScannedQrAction.WifiHotspot(ssid = ssid, passphrase = pass)
        }
    }
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        return ScannedQrAction.WebOrLocalSendUrl(trimmed)
    }
    return ScannedQrAction.PlainText(trimmed)
}

private fun extractWifiField(payload: String, key: String): String {
    val marker = "$key:"
    val startIdx = payload.indexOf(marker, ignoreCase = false).takeIf { it >= 0 } ?: return ""
    val sb = StringBuilder()
    var i = startIdx + marker.length
    var escaped = false
    while (i < payload.length) {
        val ch = payload[i]
        if (escaped) {
            sb.append(ch)
            escaped = false
        } else if (ch == '\\') {
            escaped = true
        } else if (ch == ';') {
            break
        } else {
            sb.append(ch)
        }
        i++
    }
    return sb.toString()
}

/**
 * 内置「扫一扫」扫码页面（基于 Android Camera2 + ZXing MultiFormatReader）：
 * 接收端直接扫描发送方「GMY 快速传递」热点二维码即可一键接入临时热点；
 * 也可扫描「电脑/浏览器互传」网页二维码直达互传页面。
 */
@SuppressLint("MissingPermission")
@Composable
fun GmyQrScannerScreen(
    onQrDecoded: (ScannedQrAction) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var torchOn by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val alreadyHandled = remember { AtomicBoolean(false) }
    val reader = remember {
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.CHARACTER_SET to "UTF-8"
                )
            )
        }
    }

    var cameraDeviceState by remember { mutableStateOf<CameraDevice?>(null) }
    var captureSessionState by remember { mutableStateOf<CameraCaptureSession?>(null) }
    var previewSurfaceState by remember { mutableStateOf<Surface?>(null) }
    var readerSurfaceState by remember { mutableStateOf<Surface?>(null) }
    var imageReaderState by remember { mutableStateOf<ImageReader?>(null) }
    val camThread = remember { HandlerThread("gmy_qr_cam").apply { start() } }
    val camHandler = remember { Handler(camThread.looper) }
    val mainHandler = remember { Handler(android.os.Looper.getMainLooper()) }

    BackHandler(onBack = onBack)

    fun updateRepeatingSession(session: CameraCaptureSession?, dev: CameraDevice?, previewSurf: Surface?, readerSurf: Surface?, torch: Boolean) {
        if (session == null || dev == null || previewSurf == null || readerSurf == null) return
        runCatching {
            val builder = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurf)
                addTarget(readerSurf)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            }
            session.setRepeatingRequest(builder.build(), null, camHandler)
        }
    }

    LaunchedEffect(torchOn) {
        updateRepeatingSession(captureSessionState, cameraDeviceState, previewSurfaceState, readerSurfaceState, torchOn)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { captureSessionState?.close() }
            runCatching { cameraDeviceState?.close() }
            runCatching { imageReaderState?.close() }
            runCatching { previewSurfaceState?.release() }
            runCatching { camThread.quitSafely() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val camMgr = remember { context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager }
        var started by remember { mutableStateOf(false) }

        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                            if (started || camMgr == null) return
                            started = true
                            runCatching {
                                val backId = camMgr.cameraIdList.firstOrNull { id ->
                                    camMgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                                } ?: camMgr.cameraIdList.firstOrNull()
                                    ?: run { cameraError = "未检测到摄像头"; return@runCatching }

                                val map = camMgr.getCameraCharacteristics(backId)
                                    .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                                val previewSize = map?.getOutputSizes(SurfaceTexture::class.java)
                                    ?.filter { it.width <= 1920 && it.height <= 1080 }
                                    ?.maxByOrNull { it.width * it.height }
                                    ?: Size(1280, 720)
                                surface.setDefaultBufferSize(previewSize.width, previewSize.height)
                                val pSurf = Surface(surface)
                                previewSurfaceState = pSurf

                                val analysisSize = map?.getOutputSizes(ImageFormat.YUV_420_888)
                                    ?.firstOrNull { it.width in 640..1280 && it.height in 480..960 }
                                    ?: Size(640, 480)
                                val imgReader = ImageReader.newInstance(analysisSize.width, analysisSize.height, ImageFormat.YUV_420_888, 2)
                                imageReaderState = imgReader
                                val rSurf = imgReader.surface
                                readerSurfaceState = rSurf

                                var lastDecodeMs = 0L
                                imgReader.setOnImageAvailableListener({ r ->
                                    val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                                    try {
                                        val now = System.currentTimeMillis()
                                        if (now - lastDecodeMs < 140L || alreadyHandled.get()) return@setOnImageAvailableListener
                                        lastDecodeMs = now

                                        val yPlane = img.planes[0]
                                        val buf = yPlane.buffer
                                        val rowStride = yPlane.rowStride
                                        val bytes = ByteArray(buf.remaining())
                                        buf.get(bytes)

                                        val source = PlanarYUVLuminanceSource(
                                            bytes,
                                            rowStride,
                                            img.height,
                                            0,
                                            0,
                                            minOf(img.width, rowStride),
                                            img.height,
                                            false
                                        )
                                        var decoded = runCatching {
                                            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
                                        }.getOrNull()
                                        reader.reset()
                                        if (decoded == null) {
                                            // 部分竖屏扫码角度尝试 90° 旋转后的矩阵识别
                                            val srcW = minOf(img.width, rowStride)
                                            val srcH = img.height
                                            val rot = ByteArray(srcW * srcH)
                                            for (y in 0 until srcH) {
                                                val rowBase = y * rowStride
                                                for (x in 0 until srcW) {
                                                    rot[x * srcH + (srcH - 1 - y)] = bytes[rowBase + x]
                                                }
                                            }
                                            val rotSrc = PlanarYUVLuminanceSource(rot, srcH, srcW, 0, 0, srcH, srcW, false)
                                            decoded = runCatching {
                                                reader.decodeWithState(BinaryBitmap(HybridBinarizer(rotSrc)))
                                            }.getOrNull()
                                            reader.reset()
                                        }
                                        if (decoded != null && decoded.text.isNotBlank() && alreadyHandled.compareAndSet(false, true)) {
                                            val action = parseGmyQrPayload(decoded.text)
                                            mainHandler.post { onQrDecoded(action) }
                                        }
                                    } finally {
                                        img.close()
                                    }
                                }, camHandler)

                                camMgr.openCamera(backId, object : CameraDevice.StateCallback() {
                                    override fun onOpened(camera: CameraDevice) {
                                        cameraDeviceState = camera
                                        runCatching {
                                            @Suppress("DEPRECATION")
                                            camera.createCaptureSession(
                                                listOf(pSurf, rSurf),
                                                object : CameraCaptureSession.StateCallback() {
                                                    override fun onConfigured(session: CameraCaptureSession) {
                                                        captureSessionState = session
                                                        updateRepeatingSession(session, camera, pSurf, rSurf, torchOn)
                                                    }

                                                    override fun onConfigureFailed(session: CameraCaptureSession) {
                                                        cameraError = "相机预览初始化失败"
                                                    }
                                                },
                                                camHandler
                                            )
                                        }.onFailure { e ->
                                            cameraError = "相机会话异常: ${e.message}"
                                        }
                                    }

                                    override fun onDisconnected(camera: CameraDevice) {
                                        camera.close()
                                    }

                                    override fun onError(camera: CameraDevice, error: Int) {
                                        camera.close()
                                        cameraError = "相机打开失败 ($error)"
                                    }
                                }, camHandler)
                            }.onFailure { e ->
                                cameraError = "无法启动摄像头: ${e.message}"
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 半透明取景框遮罩（四周绘制 4 块半透明边栏，中间完全透明露出摄像头画面，杜绝 BlendMode.Clear 黑屏问题）
        Canvas(modifier = Modifier.fillMaxSize()) {
            val boxSize = minOf(size.width, size.height) * 0.66f
            val left = (size.width - boxSize) / 2f
            val top = (size.height - boxSize) / 2f - 40f
            val right = left + boxSize
            val bottom = top + boxSize
            val maskColor = Color.Black.copy(alpha = 0.56f)

            // 上、下、左、右四块遮罩，留出中央透明取景窗
            drawRect(maskColor, topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(size.width, top.coerceAtLeast(0f)))
            drawRect(maskColor, topLeft = Offset(0f, bottom), size = androidx.compose.ui.geometry.Size(size.width, (size.height - bottom).coerceAtLeast(0f)))
            drawRect(maskColor, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(left.coerceAtLeast(0f), boxSize))
            drawRect(maskColor, topLeft = Offset(right, top), size = androidx.compose.ui.geometry.Size((size.width - right).coerceAtLeast(0f), boxSize))

            val corner = 46f
            val stroke = 6f
            val gold = Color(0xFFF59E0B)
            val rect = Rect(left, top, right, bottom)
            val path = Path().apply {
                moveTo(rect.left, rect.top + corner); lineTo(rect.left, rect.top); lineTo(rect.left + corner, rect.top)
                moveTo(rect.right - corner, rect.top); lineTo(rect.right, rect.top); lineTo(rect.right, rect.top + corner)
                moveTo(rect.left, rect.bottom - corner); lineTo(rect.left, rect.bottom); lineTo(rect.left + corner, rect.bottom)
                moveTo(rect.right - corner, rect.bottom); lineTo(rect.right, rect.bottom); lineTo(rect.right, rect.bottom - corner)
            }
            drawPath(path, color = gold, style = Stroke(width = stroke))
        }

        // 顶部返回与手电筒
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Text(
                text = "扫一扫连接设备",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            IconButton(
                onClick = { torchOn = !torchOn },
                modifier = Modifier
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape)
            ) {
                Icon(
                    imageVector = if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    contentDescription = "手电筒",
                    tint = if (torchOn) GmyColors.AmberGold else Color.White
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (cameraError != null) {
                Surface(color = GmyColors.DangerRed.copy(alpha = 0.9f), shape = RoundedCornerShape(12.dp)) {
                    Text(
                        text = cameraError!!,
                        color = Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            } else {
                Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(14.dp)) {
                    Text(
                        text = "对准发送方「① 扫码连热点」二维码一键直连；如需网页传送请在对方热点窗切换到 ② 再扫",
                        color = Color.White,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
