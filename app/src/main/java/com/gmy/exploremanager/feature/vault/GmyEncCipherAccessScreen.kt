package com.gmy.exploremanager.feature.vault

import android.media.MediaScannerConnection
import android.os.Environment
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.ui.GmyUnifiedFileThumbnail
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 全局 .gmyenc 加密文件识别、口令验证与智能处理面板：
 * - 当用户在手机存储/安全库/搜索/最近列表点击任意 .gmyenc 文件时触发；
 * - 读取文件算法头信息并提示用户输入对称密码（若设置中存有默认密码则自动预填）；
 * - 按安全库设置（⋮）中的默认策略执行处理：
 *   1. 「直接预览（不保存还原文件）」-> 流式解密至应用沙盒临时缓存后直接调用内建预览器打开（图片/视频/音频/文档/文件夹树）；
 *   2. 「保留原文件 · 另存一份还原文件」-> 保留 .gmyenc 并按设置目录输出还原件；
 *   3. 「解密还原并移除原 .gmyenc」-> 还原到目录并移除原密文。
 * - 同时界面上保留快捷操作按钮，用户也可针对本次单次覆盖动作。
 */
@Composable
fun GmyEncCipherAccessScreen(
    cipherFileItem: FileItem,
    onBack: () -> Unit,
    onPreviewDecryptedSingleFile: (FileItem) -> Unit,
    renderNestedFileViewer: @Composable (FileItem, () -> Unit) -> Unit = { item, close ->
        LaunchedEffect(item.path) {
            onPreviewDecryptedSingleFile(item)
            close()
        }
    },
    onLocateInFolder: (File) -> Unit,
    onVaultChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cipherFile = remember(cipherFileItem.path) { File(cipherFileItem.path) }
    val vaultConfig = remember(cipherFileItem.path) { SafeVaultSettingsStore.load(context) }
    val headerSummary = remember(cipherFileItem.path) { SafeVaultCryptoEngine.peekHeaderSummary(cipherFile) }
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }

    var passwordInput by remember(cipherFileItem.path) { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }
    var isCheckingSession by remember(cipherFileItem.path) { mutableStateOf(SessionVaultPasswordCache.hasCached()) }
    var progressRatio by remember { mutableFloatStateOf(0f) }
    var stageText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // 若解密出来的是多文件/文件夹归档，直接就地展示带缩略图的加密文件夹预览主页面；点开图片等子文件用内嵌预览器展示，按返回回到预览主页面
    var previewBundleRoot by remember(cipherFileItem.path) { mutableStateOf<File?>(null) }
    var bundleCurrentDir by remember(cipherFileItem.path) { mutableStateOf<File?>(null) }
    var activeBundlePreviewChild by remember(cipherFileItem.path) { mutableStateOf<FileItem?>(null) }
    var isBundleGridMode by remember(cipherFileItem.path) { mutableStateOf(true) }
    var restoredResult by remember(cipherFileItem.path) { mutableStateOf<VaultDecryptResult?>(null) }

    BackHandler(enabled = activeBundlePreviewChild == null) {
        val root = previewBundleRoot
        val cur = bundleCurrentDir
        if (root != null && cur != null && cur.absolutePath != root.absolutePath && cur.parentFile != null) {
            bundleCurrentDir = cur.parentFile
        } else {
            onBack()
        }
    }

    fun executeAction(action: DecryptOpenAction, overrideChars: CharArray? = null) {
        scope.launch {
            val charsToUse = overrideChars ?: if (passwordInput.isNotEmpty()) {
                passwordInput.toCharArray()
            } else {
                SafeVaultCryptoEngine.findMatchingSessionPassword(cipherFile) ?: CharArray(0)
            }
            if (charsToUse.isEmpty()) {
                errorMessage = "请输入解密密码"
                return@launch
            }
            errorMessage = null
            restoredResult = null
            isProcessing = true
            progressRatio = 0f

            try {
                if (action == DecryptOpenAction.PREVIEW_DIRECT) {
                    val res = SafeVaultCryptoEngine.decryptToPreviewCache(
                        context = context,
                        cipherFile = cipherFile,
                        passwordChars = charsToUse,
                        onProgress = { done, total, stage ->
                            progressRatio = (done.toFloat() / total.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                            stageText = stage
                        }
                    )
                    // 校验通过并完成解密后立刻清理输入框中的明文
                    passwordInput = ""
                    if (!res.isDirectoryArchive && res.restoredTarget.isFile) {
                        val f = res.restoredTarget
                        onPreviewDecryptedSingleFile(
                            FileItem(
                                path = f.absolutePath,
                                name = f.name,
                                isDirectory = false,
                                sizeBytes = f.length(),
                                lastModified = f.lastModified(),
                                extension = f.extension.lowercase(Locale.US),
                                category = StorageCategory.classify(f)
                            )
                        )
                    } else {
                        previewBundleRoot = res.restoredTarget
                        bundleCurrentDir = res.restoredTarget
                    }
                } else {
                    val customDir = File(vaultConfig.customDecryptOutDirPath)
                    val res = SafeVaultCryptoEngine.decryptFile(
                        cipherFile = cipherFile,
                        passwordChars = charsToUse,
                        outputMode = vaultConfig.defaultDecryptOutputMode,
                        customOutputDir = customDir,
                        deleteCipherAfterSuccess = (action == DecryptOpenAction.RESTORE_DELETE_CIPHER),
                        onProgress = { done, total, stage ->
                            progressRatio = (done.toFloat() / total.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                            stageText = stage
                        }
                    )
                    passwordInput = ""
                    if (res.restoredTarget.isFile) {
                        MediaScannerConnection.scanFile(context, arrayOf(res.restoredTarget.absolutePath), null, null)
                    }
                    restoredResult = res
                    previewBundleRoot = null
                    bundleCurrentDir = null
                    onVaultChanged()
                }
            } catch (t: Throwable) {
                errorMessage = t.message ?: "解密失败，请检查密码"
            } finally {
                isProcessing = false
            }
        }
    }

    // 同一运行会话内查看多个加密文件：静默尝试本次会话已输对过的解密密码（仅存内存，退出软件即清零）
    LaunchedEffect(cipherFileItem.path) {
        if (SessionVaultPasswordCache.hasCached() && cipherFile.exists()) {
            isCheckingSession = true
            val matched = SafeVaultCryptoEngine.findMatchingSessionPassword(cipherFile)
            isCheckingSession = false
            if (matched != null) {
                executeAction(vaultConfig.defaultDecryptOpenAction, matched)
            }
        } else {
            isCheckingSession = false
        }
    }

    val vaultAccent = Color(0xFF22C55E)

    // 视图 A0：查看加密包内部某张图片/视频/文档时，嵌套挂载预览器，点返回键精准回到下面的预览主页面（视图 A）
    val childToPreview = activeBundlePreviewChild
    if (childToPreview != null) {
        renderNestedFileViewer(childToPreview) {
            activeBundlePreviewChild = null
        }
        return
    }

    // 视图 A：文件夹/多文件加密包预览主页面（含真实照片/视频缩略图网格 & 列表切换）
    val bundleRoot = previewBundleRoot
    val currentBundleDir = bundleCurrentDir
    if (bundleRoot != null && currentBundleDir != null) {
        var dirEntries by remember(currentBundleDir.absolutePath) { mutableStateOf<List<File>>(emptyList()) }
        LaunchedEffect(currentBundleDir.absolutePath) {
            dirEntries = withContext(Dispatchers.IO) {
                currentBundleDir.listFiles().orEmpty()
                    .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.US) })
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(GmyColors.AmoledBlack)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (currentBundleDir.absolutePath != bundleRoot.absolutePath && currentBundleDir.parentFile != null) {
                        bundleCurrentDir = currentBundleDir.parentFile
                    } else {
                        onBack()
                    }
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(currentBundleDir.name, color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("预览主页面（共 ${dirEntries.size} 项 · 退出后自动清理临时解密缓存）", color = vaultAccent, fontSize = 11.sp)
                }
                IconButton(onClick = { isBundleGridMode = !isBundleGridMode }) {
                    Icon(
                        imageVector = if (isBundleGridMode) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                        contentDescription = "切换缩略图网格/列表",
                        tint = GmyColors.TextPrimary
                    )
                }
                TextButton(onClick = { executeAction(DecryptOpenAction.RESTORE_KEEP_CIPHER) }) {
                    Text("另存导出", color = GmyColors.ElectricBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            HorizontalDivider(thickness = 0.6.dp, color = GmyColors.DividerSubtle)

            if (isBundleGridMode) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(dirEntries, key = { it.absolutePath }) { entry ->
                        val fileItem = remember(entry.absolutePath, entry.lastModified(), entry.length()) {
                            FileItem(
                                path = entry.absolutePath,
                                name = entry.name,
                                isDirectory = entry.isDirectory,
                                sizeBytes = if (entry.isDirectory) 0L else entry.length(),
                                lastModified = entry.lastModified(),
                                extension = entry.extension.lowercase(Locale.US),
                                category = StorageCategory.classify(entry)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = GmyColors.SurfaceDark,
                            border = BorderStroke(0.5.dp, GmyColors.DividerSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (entry.isDirectory) {
                                        bundleCurrentDir = entry
                                    } else {
                                        activeBundlePreviewChild = fileItem
                                    }
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(GmyColors.SurfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (entry.isDirectory) {
                                        Icon(Icons.Default.Folder, null, tint = Color(0xFFF5A623), modifier = Modifier.size(44.dp))
                                    } else {
                                        GmyUnifiedFileThumbnail(file = fileItem, modifier = Modifier.fillMaxSize(), size = 96.dp)
                                    }
                                }
                                Text(
                                    text = entry.name,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(dirEntries, key = { it.absolutePath }) { entry ->
                        val fileItem = remember(entry.absolutePath, entry.lastModified(), entry.length()) {
                            FileItem(
                                path = entry.absolutePath,
                                name = entry.name,
                                isDirectory = entry.isDirectory,
                                sizeBytes = if (entry.isDirectory) 0L else entry.length(),
                                lastModified = entry.lastModified(),
                                extension = entry.extension.lowercase(Locale.US),
                                category = StorageCategory.classify(entry)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = GmyColors.SurfaceDark,
                            border = BorderStroke(0.5.dp, GmyColors.DividerSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (entry.isDirectory) {
                                        bundleCurrentDir = entry
                                    } else {
                                        activeBundlePreviewChild = fileItem
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (entry.isDirectory) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(GmyColors.SurfaceElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Folder, null, tint = Color(0xFFF5A623), modifier = Modifier.size(28.dp))
                                    }
                                } else {
                                    GmyUnifiedFileThumbnail(file = fileItem, size = 48.dp)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.name, color = GmyColors.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (entry.isDirectory) "文件夹 · 点击进入浏览" else Formatter.formatShortFileSize(context, entry.length()),
                                        color = GmyColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Default.ChevronRight else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = GmyColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // 视图 B：口令输入与智能处理主屏
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
            }
            Text("安全库加密文件识别", color = GmyColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 密文文件档案卡片
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GmyColors.SurfaceDark,
                border = BorderStroke(0.8.dp, GmyColors.DividerSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(vaultAccent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.EnhancedEncryption, null, tint = vaultAccent, modifier = Modifier.size(28.dp))
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(cipherFile.name, color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "${formatReadableBytes(cipherFile.length())} · ${dateFmt.format(Date(cipherFile.lastModified()))}",
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp
                        )
                        headerSummary?.let { info ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = GmyColors.ElectricBlue.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "${info.algorithm.shortBadge} · ${if (info.kdfMode == VaultKdfMode.PBKDF2_SHA512) "SHA-512" else "SHA-256"}",
                                    color = GmyColors.ElectricBlue,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 密码输入区
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GmyColors.SurfaceDark,
                border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("请输入对称解密密码", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        if (isCheckingSession) {
                            Text("正在匹配本次会话密码...", color = vaultAccent, fontSize = 11.sp)
                        } else if (SessionVaultPasswordCache.hasCached()) {
                            Text(
                                text = "清空会话密码",
                                color = GmyColors.AmberGold,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { SessionVaultPasswordCache.clearAll() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            errorMessage = null
                        },
                        label = { Text("解密密码") },
                        singleLine = true,
                        isError = errorMessage != null,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!isProcessing && passwordInput.isNotEmpty()) {
                                    executeAction(vaultConfig.defaultDecryptOpenAction)
                                }
                            }
                        ),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "显示密码",
                                    tint = GmyColors.TextSecondary
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    errorMessage?.let { err ->
                        Text(err, color = GmyColors.DangerRed, fontSize = 12.sp)
                    }

                    // 当前默认策略指示 + 主确认按钮
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = GmyColors.SurfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "当前默认方式：${vaultConfig.defaultDecryptOpenAction.title}",
                                color = GmyColors.ElectricBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (vaultConfig.defaultDecryptOpenAction == DecryptOpenAction.PREVIEW_DIRECT) {
                                    "可在安全库右上角「⋮ 设置」修改默认选项（保留原文件/本目录另存/直接预览）"
                                } else {
                                    "输出目标：${vaultConfig.defaultDecryptOutputMode.title}（可在安全库右上角 ⋮ 修改）"
                                },
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Button(
                        enabled = !isProcessing && passwordInput.isNotEmpty() && cipherFile.exists(),
                        onClick = { executeAction(vaultConfig.defaultDecryptOpenAction) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (vaultConfig.defaultDecryptOpenAction == DecryptOpenAction.PREVIEW_DIRECT) vaultAccent else GmyColors.ElectricBlue
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = if (vaultConfig.defaultDecryptOpenAction == DecryptOpenAction.PREVIEW_DIRECT) Icons.Default.Visibility else Icons.Default.LockOpen,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when (vaultConfig.defaultDecryptOpenAction) {
                                DecryptOpenAction.PREVIEW_DIRECT -> "验证密码并直接预览"
                                DecryptOpenAction.RESTORE_KEEP_CIPHER -> "保留密文并另存还原一份"
                                DecryptOpenAction.RESTORE_DELETE_CIPHER -> "解密还原并移除原密文"
                            },
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 单次快捷覆盖其他处理方式（无需回设置改默认即可临时单次选择）
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = GmyColors.SurfaceDark,
                border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("或者临时按其他方式处理本次文件：", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (vaultConfig.defaultDecryptOpenAction != DecryptOpenAction.PREVIEW_DIRECT) {
                            OutlinedButton(
                                enabled = !isProcessing && passwordInput.isNotEmpty(),
                                onClick = { executeAction(DecryptOpenAction.PREVIEW_DIRECT) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("直接预览", color = vaultAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (vaultConfig.defaultDecryptOpenAction != DecryptOpenAction.RESTORE_KEEP_CIPHER) {
                            OutlinedButton(
                                enabled = !isProcessing && passwordInput.isNotEmpty(),
                                onClick = { executeAction(DecryptOpenAction.RESTORE_KEEP_CIPHER) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("保留原文件另存一份", color = GmyColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                        if (vaultConfig.defaultDecryptOpenAction != DecryptOpenAction.RESTORE_DELETE_CIPHER) {
                            OutlinedButton(
                                enabled = !isProcessing && passwordInput.isNotEmpty(),
                                onClick = { executeAction(DecryptOpenAction.RESTORE_DELETE_CIPHER) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("恢复并删密文", color = GmyColors.AmberGold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isProcessing) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = GmyColors.SurfaceElevated,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stageText.ifBlank { "正在验证并解密..." }, color = GmyColors.TextPrimary, fontSize = 12.sp)
                        LinearProgressIndicator(
                            progress = { progressRatio.coerceIn(0f, 1f) },
                            color = vaultAccent,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            restoredResult?.let { res ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = GmyColors.ElectricBlue.copy(alpha = 0.14f),
                    border = BorderStroke(0.8.dp, GmyColors.ElectricBlue.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("已保存还原文件 · ${res.restoredTarget.name}", color = GmyColors.ElectricBlue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "包含 ${res.restoredFileCount} 个文件 · 共 ${formatReadableBytes(res.restoredBytes)} · " +
                                if (res.cipherDeleted) "原密文已删除" else "原密文已保留",
                            color = GmyColors.TextPrimary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "路径：${res.restoredTarget.absolutePath.replace("/storage/emulated/0", "手机存储")}",
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (res.restoredTarget.isFile) {
                                Button(
                                    onClick = {
                                        val f = res.restoredTarget
                                        onPreviewDecryptedSingleFile(
                                            FileItem(
                                                path = f.absolutePath,
                                                name = f.name,
                                                isDirectory = false,
                                                sizeBytes = f.length(),
                                                lastModified = f.lastModified(),
                                                extension = f.extension.lowercase(Locale.US),
                                                category = StorageCategory.classify(f)
                                            )
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("打开查看", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    val dir = if (res.restoredTarget.isDirectory) res.restoredTarget
                                    else (res.restoredTarget.parentFile ?: Environment.getExternalStorageDirectory())
                                    onLocateInFolder(dir)
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("在文件列表定位", color = GmyColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
