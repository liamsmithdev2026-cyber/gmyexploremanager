package com.gmy.exploremanager.feature.vault

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.R
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.ui.DocumentFormatBadge
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val privateThumbSemaphore = Semaphore(2)

/**
 * 安全库「⋮」设置页底部新增的【应用加密（下载自动加密隔离）】设置区块。
 */
@Composable
fun AppEncryptionSettingsSection(
    externalReloadTick: Int = 0,
    onPickCustomFolder: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(AppPrivacySettingsStore.load(context)) }
    LaunchedEffect(externalReloadTick) {
        config = AppPrivacySettingsStore.load(context)
    }
    var showPwdSetupDialog by remember { mutableStateOf(false) }
    var showAppPickerDialog by remember { mutableStateOf(false) }
    var isSweepingNow by remember { mutableStateOf(false) }

    val watchedDirCount = remember(config) {
        AppPrivacyVaultEngine.resolveWatchedDirectories(context, config).count { it.first.exists() }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = GmyColors.SurfaceDark,
        border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.AdminPanelSettings,
                        contentDescription = null,
                        tint = Color(0xFF22C55E),
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "应用加密（下载隔离私密空间）",
                            color = GmyColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "自动将 X 等受保护应用下载的媒体加密并伪装后缀 (.loggg 等) 存入 Android/data 私密目录",
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                Switch(
                    checked = config.isEnabled && config.hasPassword,
                    onCheckedChange = { enable ->
                        if (enable && !config.hasPassword) {
                            showPwdSetupDialog = true
                        } else {
                            val next = config.copy(isEnabled = enable)
                            AppPrivacySettingsStore.save(context, next)
                            config = next
                            AppPrivacyDownloadWatcher.refreshWatcher(context)
                            onStatusMessage(if (enable) "已开启应用下载自动加密保护" else "已关闭应用下载自动加密保护")
                        }
                    }
                )
            }

            Surface(
                color = GmyColors.SurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (config.hasPassword) "私密空间密码：已设定（PBKDF2-SHA512 + KeyStore 密封保护）" else "私密空间密码：尚未设置",
                        color = if (config.hasPassword) Color(0xFF22C55E) else GmyColors.AmberGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "私密存放位置：Android/data/${context.packageName}/files/.sys_logs_bin",
                        color = GmyColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "进入方式：在安全库「加密」页长按底部「开始对称加密」按钮并输入密码进入",
                        color = GmyColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showPwdSetupDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Key, null, tint = GmyColors.AmberGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (config.hasPassword) "修改密码" else "设置密码",
                        color = GmyColors.TextPrimary,
                        fontSize = 12.sp
                    )
                }
                OutlinedButton(
                    onClick = { showAppPickerDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Apps, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "受保护应用 (${config.protectedPackages.size})",
                        color = GmyColors.TextPrimary,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }

            if (config.customWatchDirs.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("自定义监听文件夹：", color = GmyColors.TextSecondary, fontSize = 11.sp)
                    config.customWatchDirs.forEach { dirPath ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(GmyColors.SurfaceElevated)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = dirPath.replace("/storage/emulated/0", "手机存储"),
                                color = GmyColors.TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "移除目录",
                                tint = GmyColors.TextSecondary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable {
                                        val next = config.copy(customWatchDirs = config.customWatchDirs - dirPath)
                                        AppPrivacySettingsStore.save(context, next)
                                        config = next
                                        AppPrivacyDownloadWatcher.refreshWatcher(context)
                                    }
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickCustomFolder,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.CreateNewFolder, null, tint = GmyColors.TextPrimary, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("添加监听目录", color = GmyColors.TextPrimary, fontSize = 12.sp)
                }
                Button(
                    onClick = {
                        if (!config.hasPassword) {
                            showPwdSetupDialog = true
                            return@Button
                        }
                        if (isSweepingNow) return@Button
                        isSweepingNow = true
                        scope.launch {
                            val count = AppPrivacyVaultEngine.scanAndIngestWatchedFolders(context)
                            isSweepingNow = false
                            onStatusMessage(
                                if (count > 0) "已加密并伪装移入 $count 个应用下载文件"
                                else "监听目录中暂无新增未加密文件（当前生效目录 $watchedDirCount 个）"
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (isSweepingNow) "扫描加密中..." else "立即扫描加密",
                        color = Color.Black,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (showPwdSetupDialog) {
        AppPrivacyPasswordSetupDialog(
            isModifying = config.hasPassword,
            onDismiss = { showPwdSetupDialog = false },
            onPasswordSaved = { newCfg ->
                config = if (!newCfg.isEnabled) {
                    val autoEnabled = newCfg.copy(isEnabled = true)
                    AppPrivacySettingsStore.save(context, autoEnabled)
                    autoEnabled
                } else {
                    newCfg
                }
                showPwdSetupDialog = false
                AppPrivacyDownloadWatcher.refreshWatcher(context)
                onStatusMessage("私密空间密码已安全设定（绝不存明文），长按「开始对称加密」可随时进入")
            }
        )
    }

    if (showAppPickerDialog) {
        AppProtectionAppPickerDialog(
            selectedPackages = config.protectedPackages,
            onDismiss = { showAppPickerDialog = false },
            onSaveSelection = { chosen ->
                val next = config.copy(
                    protectedPackages = chosen,
                    isEnabled = if (chosen.isNotEmpty() && config.hasPassword) true else config.isEnabled
                )
                AppPrivacySettingsStore.save(context, next)
                config = next
                showAppPickerDialog = false
                AppPrivacyDownloadWatcher.refreshWatcher(context)
                onStatusMessage("已更新受保护应用列表（共 ${chosen.size} 个应用）")
            }
        )
    }
}

@Composable
private fun AppPrivacyPasswordSetupDialog(
    isModifying: Boolean,
    onDismiss: () -> Unit,
    onPasswordSaved: (AppPrivacyVaultConfig) -> Unit
) {
    val context = LocalContext.current
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated,
        title = {
            Text(
                text = if (isModifying) "修改私密空间密码" else "设置应用加密 / 私密空间密码",
                color = GmyColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "密码仅以 PBKDF2-SHA512 校验摘要与硬件 KeyStore 密文保存，绝不以任何明文形式存储。",
                    color = GmyColors.TextSecondary,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = p1,
                    onValueChange = { p1 = it; errMsg = null },
                    label = { Text("输入私密空间密码") },
                    singleLine = true,
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPwd = !showPwd }) {
                            Icon(if (showPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility, null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = p2,
                    onValueChange = { p2 = it; errMsg = null },
                    label = { Text("再次确认密码") },
                    singleLine = true,
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                errMsg?.let { Text(it, color = GmyColors.DangerRed, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        p1.isBlank() -> errMsg = "密码不能为空"
                        p1.length < 4 -> errMsg = "密码长度至少 4 位"
                        p1 != p2 -> errMsg = "两次输入的密码不一致"
                        else -> {
                            val chars = p1.toCharArray()
                            val savedCfg = AppPrivacySettingsStore.setPassword(context, chars)
                            AppPrivacySession.storeUnlockedPassword(chars)
                            java.util.Arrays.fill(chars, '\u0000')
                            p1 = ""
                            p2 = ""
                            onPasswordSaved(savedCfg)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E))
            ) {
                Text("确认锁定", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = GmyColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun AppProtectionAppPickerDialog(
    selectedPackages: Set<String>,
    onDismiss: () -> Unit,
    onSaveSelection: (Set<String>) -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<InstalledProtectableApp>>(emptyList()) }
    var chosen by remember { mutableStateOf(selectedPackages) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            AppPrivacySettingsStore.queryInstalledProtectableApps(context)
        }
    }

    val filtered = remember(apps, search) {
        val q = search.trim()
        if (q.isEmpty()) apps
        else apps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceElevated,
        title = { Text("选择需隔离加密下载的应用", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "勾选后（如 X / Twitter），这些应用保存的图片、视频等会自动 AES-256 加密并伪装成 .loggg 等后缀存入 Android/data 私密目录，同时从公开相册移除。",
                    color = GmyColors.TextSecondary,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("搜索应用名称或包名...", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.packageName }) { app ->
                        val checked = app.packageName in chosen
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (checked) GmyColors.AmberGoldDim else GmyColors.SurfaceDark)
                                .clickable {
                                    chosen = if (checked) chosen - app.packageName else chosen + app.packageName
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    chosen = if (it) chosen + app.packageName else chosen - app.packageName
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = app.label,
                                        color = GmyColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (app.isSuggestedPreset) {
                                        Surface(
                                            color = Color(0xFF22C55E).copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = "推荐",
                                                color = Color(0xFF22C55E),
                                                fontSize = 9.sp,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = app.packageName,
                                    color = GmyColors.TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveSelection(chosen) },
                colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
            ) {
                Text("保存 (${chosen.size})", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = GmyColors.TextSecondary)
            }
        }
    )
}

/**
 * 长按「开始对称加密」后弹出的私密空间密码验证框。
 */
@Composable
fun PrivateSpaceUnlockDialog(
    onDismiss: () -> Unit,
    onGoToSettings: () -> Unit,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val config = remember { AppPrivacySettingsStore.load(context) }

    if (!config.hasPassword) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("尚未开启私密空间", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "请先在安全库右上角「⋮」→「安全库设置」最底部的「应用加密」中设置私密空间密码并选择要保护的应用。",
                    color = GmyColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = onGoToSettings,
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("前往设置", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
        return
    }

    var input by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        delay(60L)
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    fun tryUnlock() {
        if (input.isEmpty() || checking) return
        checking = true
        errMsg = null
        val chars = input.toCharArray()
        scope.launch {
            val (ok, _) = AppPrivacyVaultEngine.unlockAndLoadCatalog(context, chars)
            java.util.Arrays.fill(chars, '\u0000')
            checking = false
            if (ok) {
                input = ""
                keyboardController?.hide()
                onUnlocked()
            } else {
                errMsg = "密码验证失败，请重试"
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!checking) {
                keyboardController?.hide()
                onDismiss()
            }
        },
        containerColor = GmyColors.SurfaceElevated,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.VerifiedUser, null, tint = Color(0xFF22C55E), modifier = Modifier.size(20.dp))
                Text("进入私密空间", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "输入您设定的私密空间密码后可分类浏览受保护数据；只要不清除软件后台，返回主页再进无需重输。",
                    color = GmyColors.TextSecondary,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; errMsg = null },
                    label = { Text("私密空间密码") },
                    singleLine = true,
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { tryUnlock() }),
                    trailingIcon = {
                        IconButton(onClick = { showPwd = !showPwd }) {
                            Icon(if (showPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility, null)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
                if (checking) {
                    LinearProgressIndicator(
                        color = Color(0xFF22C55E),
                        trackColor = GmyColors.SurfaceDark,
                        modifier = Modifier.fillMaxWidth().height(2.dp)
                    )
                }
                errMsg?.let { Text(it, color = GmyColors.DangerRed, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(
                enabled = !checking && input.isNotEmpty(),
                onClick = { tryUnlock() },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E))
            ) {
                Text(if (checking) "校验中..." else "解锁进入", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(enabled = !checking, onClick = {
                keyboardController?.hide()
                onDismiss()
            }) {
                Text("取消", color = GmyColors.TextSecondary)
            }
        }
    )
}

/**
 * 私密空间全屏主界面（主页风格 6 大分类：图片、视频、音频、文档、安装包、压缩包 —— 不含「标签」与「安全库」）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppPrivacyVaultHomeScreen(
    onBack: () -> Unit,
    onOpenDecryptedFile: (FileItem) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var items by remember(AppPrivacySession.catalogVersion) {
        mutableStateOf(AppPrivacySession.currentCatalogSnapshot())
    }
    var activeCategory by remember { mutableStateOf<PrivateSpaceCategory?>(null) }
    var searchKeyword by remember { mutableStateOf("") }
    var isGridMode by remember(activeCategory) {
        mutableStateOf(activeCategory == PrivateSpaceCategory.IMAGE || activeCategory == PrivateSpaceCategory.VIDEO)
    }
    var isSweeping by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var pendingItemActions by remember { mutableStateOf<PrivateVaultItem?>(null) }

    val thumbCache = remember { mutableStateMapOf<String, ImageBitmap>() }

    LaunchedEffect(Unit) {
        items = AppPrivacyVaultEngine.refreshUnlockedCatalog(context)
    }

    BackHandler {
        when {
            pendingItemActions != null -> pendingItemActions = null
            activeCategory != null -> {
                activeCategory = null
                searchKeyword = ""
            }
            else -> onBack()
        }
    }

    fun openEncryptedEntry(entry: PrivateVaultItem) {
        scope.launch {
            statusBanner = "正在内存临时解密 ${entry.originalName}..."
            val decrypted = runCatching { AppPrivacyVaultEngine.decryptEntryForPreview(context, entry) }.getOrNull()
            statusBanner = null
            if (decrypted != null) {
                onOpenDecryptedFile(decrypted)
            } else {
                statusBanner = "解密打开失败，请确认密文未损坏"
            }
        }
    }

    val countsByCat = remember(items) {
        PrivateSpaceCategory.entries.associateWith { cat -> items.count { it.category == cat } }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 顶部栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                if (activeCategory != null) {
                    activeCategory = null
                    searchKeyword = ""
                } else {
                    onBack()
                }
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = activeCategory?.label ?: "私密空间",
                    color = GmyColors.TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (activeCategory == null) {
                        "AES-256 隔离空间 · 共 ${items.size} 项加密数据"
                    } else {
                        "共 ${items.count { it.category == activeCategory }} 项 · 点击即解密预览"
                    },
                    color = Color(0xFF22C55E),
                    fontSize = 11.sp
                )
            }

            if (activeCategory == PrivateSpaceCategory.IMAGE || activeCategory == PrivateSpaceCategory.VIDEO) {
                IconButton(onClick = { isGridMode = !isGridMode }) {
                    Icon(
                        imageVector = if (isGridMode) Icons.AutoMirrored.Filled.FormatListBulleted else Icons.Default.GridView,
                        contentDescription = "切换视图",
                        tint = GmyColors.TextPrimary
                    )
                }
            }

            IconButton(
                onClick = {
                    if (isSweeping) return@IconButton
                    isSweeping = true
                    scope.launch {
                        val added = AppPrivacyVaultEngine.scanAndIngestWatchedFolders(context)
                        items = AppPrivacyVaultEngine.refreshUnlockedCatalog(context)
                        isSweeping = false
                        statusBanner = if (added > 0) "已加密并收纳 $added 个新下载文件" else "受保护目录暂无待加密新文件"
                    }
                }
            ) {
                Icon(Icons.Default.Radar, contentDescription = "立即扫描收纳", tint = GmyColors.AmberGold)
            }

            IconButton(onClick = {
                AppPrivacySession.lock(context)
                onBack()
            }) {
                Icon(Icons.Default.Lock, contentDescription = "立即上锁", tint = GmyColors.TextSecondary)
            }
        }

        statusBanner?.let { msg ->
            Surface(
                color = GmyColors.SurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable { statusBanner = null }
            ) {
                Text(
                    text = msg,
                    color = GmyColors.AmberGold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (activeCategory == null) {
            // 主页模式：仅显示 6 大核心分类（图片、视频、音频、文档、安装包、压缩包）+ 最近收纳
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // 6 宫格分类（严格对标主页图标样式，去掉标签与安全库）
                val iconScaleFactor = (GmyAppSettings.homeIconSizeDp / GmyAppSettings.DEFAULT_HOME_ICON_SIZE_DP)
                    .coerceIn(0.67f, 1.30f)
                val tileBoxDp = (54f * iconScaleFactor).dp
                val cornerDp = (15f * iconScaleFactor).dp

                val tileEntries = listOf(
                    Triple(PrivateSpaceCategory.IMAGE, R.drawable.ic_cat_image, Color(0xFF4A90E2)),
                    Triple(PrivateSpaceCategory.VIDEO, R.drawable.ic_cat_video, Color(0xFFE85D5D)),
                    Triple(PrivateSpaceCategory.AUDIO, R.drawable.ic_cat_audio, Color(0xFF2C2C2E)),
                    Triple(PrivateSpaceCategory.DOCUMENT, R.drawable.ic_cat_document, Color(0xFFF5B400)),
                    Triple(PrivateSpaceCategory.APK, R.drawable.ic_cat_apk, Color(0xFF34C759)),
                    Triple(PrivateSpaceCategory.ARCHIVE, R.drawable.ic_cat_archive, Color(0xFFEAB308))
                )

                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    tileEntries.chunked(3).forEach { rowTiles ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            rowTiles.forEach { (cat, resId, _) ->
                                val count = countsByCat[cat] ?: 0
                                Column(
                                    modifier = Modifier
                                        .width((88f * iconScaleFactor.coerceAtLeast(1f)).dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { activeCategory = cat }
                                        .padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(tileBoxDp)
                                            .clip(RoundedCornerShape(cornerDp))
                                    ) {
                                        Icon(
                                            painter = painterResource(id = resId),
                                            contentDescription = cat.label,
                                            tint = Color.Unspecified,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(7.dp))
                                    Text(
                                        text = cat.label,
                                        color = GmyColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "${count}项",
                                        color = GmyColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // 隔离位置说明与最近隔离项
                Surface(
                    color = GmyColors.SurfaceDark,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "最近加密隔离记录",
                            color = GmyColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (items.isEmpty()) {
                            Text(
                                text = "暂无加密隔离文件。在「安全库设置 → 应用加密」勾选 X 等应用后，下载的图片与视频将自动加密并以乱码后缀存入 Android/data 私密目录。",
                                color = GmyColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        } else {
                            items.take(12).forEach { entry ->
                                PrivateVaultListRow(
                                    entry = entry,
                                    thumbBitmap = thumbCache[entry.cipherPath],
                                    onEnsureThumb = {
                                        if ((entry.category == PrivateSpaceCategory.IMAGE || entry.category == PrivateSpaceCategory.VIDEO) &&
                                            thumbCache[entry.cipherPath] == null
                                        ) {
                                            LaunchedEffect(entry.cipherPath) {
                                                loadEncryptedThumbBitmap(context, entry)?.let { bmp ->
                                                    thumbCache[entry.cipherPath] = bmp
                                                }
                                            }
                                        }
                                    },
                                    onClick = { openEncryptedEntry(entry) },
                                    onLongClick = { pendingItemActions = entry }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // 某一具体分类内部列表 / 4 列网格
            val catItems = remember(items, activeCategory, searchKeyword) {
                val q = searchKeyword.trim()
                items.filter {
                    it.category == activeCategory &&
                        (q.isEmpty() || it.originalName.contains(q, ignoreCase = true) || it.sourceAppLabel.contains(q, ignoreCase = true))
                }
            }

            OutlinedTextField(
                value = searchKeyword,
                onValueChange = { searchKeyword = it },
                placeholder = { Text("在私密${activeCategory!!.label}中搜索...", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )

            if (catItems.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("当前分类暂无加密文件", color = GmyColors.TextSecondary, fontSize = 13.sp)
                }
            } else if ((activeCategory == PrivateSpaceCategory.IMAGE || activeCategory == PrivateSpaceCategory.VIDEO) && isGridMode) {
                val rows = remember(catItems) { catItems.chunked(4) }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(rows.size, key = { "priv_grid_$it" }) { rIdx ->
                        val row = rows[rIdx]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            row.forEach { entry ->
                                val bmp = thumbCache[entry.cipherPath]
                                LaunchedEffect(entry.cipherPath) {
                                    if (thumbCache[entry.cipherPath] == null) {
                                        loadEncryptedThumbBitmap(context, entry)?.let {
                                            thumbCache[entry.cipherPath] = it
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .background(GmyColors.SurfaceElevated)
                                        .combinedClickable(
                                            onClick = { openEncryptedEntry(entry) },
                                            onLongClick = { pendingItemActions = entry }
                                        )
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = entry.originalName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    if (entry.category == PrivateSpaceCategory.VIDEO) {
                                        Icon(
                                            imageVector = Icons.Default.Videocam,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(4.dp)
                                                .size(16.dp)
                                        )
                                    }
                                }
                            }
                            repeat(4 - row.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(catItems, key = { it.cipherPath }) { entry ->
                        PrivateVaultListRow(
                            entry = entry,
                            thumbBitmap = thumbCache[entry.cipherPath],
                            onEnsureThumb = {
                                if ((entry.category == PrivateSpaceCategory.IMAGE || entry.category == PrivateSpaceCategory.VIDEO) &&
                                    thumbCache[entry.cipherPath] == null
                                ) {
                                    LaunchedEffect(entry.cipherPath) {
                                        loadEncryptedThumbBitmap(context, entry)?.let { bmp ->
                                            thumbCache[entry.cipherPath] = bmp
                                        }
                                    }
                                }
                            },
                            onClick = { openEncryptedEntry(entry) },
                            onLongClick = { pendingItemActions = entry }
                        )
                    }
                }
            }
        }
    }

    pendingItemActions?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingItemActions = null },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Text(
                    text = target.originalName,
                    color = GmyColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "伪装文件名：${target.disguisedFileName}\n来源：${target.sourceAppLabel} · ${formatReadableBytes(target.originalBytes)}",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedButton(
                        onClick = {
                            pendingItemActions = null
                            openEncryptedEntry(target)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("内存临时解密预览", color = GmyColors.TextPrimary)
                    }
                    OutlinedButton(
                        onClick = {
                            pendingItemActions = null
                            scope.launch {
                                val exported = AppPrivacyVaultEngine.exportEntryToPublicDownloads(
                                    context = context,
                                    entry = target,
                                    deleteCipherAfterRestore = false
                                )
                                statusBanner = if (exported != null) {
                                    "已导出至 Download/GMY_Restored/${exported.name}"
                                } else {
                                    "导出失败"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("还原导出（保留私密密文）", color = GmyColors.AmberGold)
                    }
                    OutlinedButton(
                        onClick = {
                            pendingItemActions = null
                            scope.launch {
                                val exported = AppPrivacyVaultEngine.exportEntryToPublicDownloads(
                                    context = context,
                                    entry = target,
                                    deleteCipherAfterRestore = true
                                )
                                items = AppPrivacySession.currentCatalogSnapshot()
                                statusBanner = if (exported != null) {
                                    "已还原至 Download/GMY_Restored/${exported.name} 并移除密文"
                                } else {
                                    "还原失败"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("还原并从私密空间移除", color = GmyColors.ElectricBlue)
                    }
                    OutlinedButton(
                        onClick = {
                            pendingItemActions = null
                            scope.launch {
                                val ok = AppPrivacyVaultEngine.deleteEntryPermanently(context, target)
                                thumbCache.remove(target.cipherPath)
                                items = AppPrivacySession.currentCatalogSnapshot()
                                statusBanner = if (ok) "已彻底销毁密文" else "删除失败"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("彻底销毁此文件", color = GmyColors.DangerRed)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingItemActions = null }) {
                    Text("关闭", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PrivateVaultListRow(
    entry: PrivateVaultItem,
    thumbBitmap: ImageBitmap?,
    onEnsureThumb: @Composable () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    onEnsureThumb()
    val dateLabel = remember(entry.createdAtMs) {
        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(entry.createdAtMs.coerceAtLeast(0L)))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(GmyColors.SurfaceElevated.copy(alpha = 0.65f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val boxDp = GmyAppSettings.fileIconSizeDp.dp
        if (thumbBitmap != null) {
            Image(
                bitmap = thumbBitmap,
                contentDescription = entry.originalName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(boxDp)
                    .clip(RoundedCornerShape(8.dp))
            )
        } else {
            DocumentFormatBadge(
                extension = entry.extension.ifBlank { "bin" },
                modifier = Modifier.size(boxDp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.originalName,
                color = GmyColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${entry.sourceAppLabel} · $dateLabel · ${formatReadableBytes(entry.originalBytes)} · 伪装为 ${entry.disguisedFileName}",
                color = GmyColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private suspend fun loadEncryptedThumbBitmap(context: android.content.Context, entry: PrivateVaultItem): ImageBitmap? {
    return withContext(Dispatchers.IO) {
        privateThumbSemaphore.withPermit {
            runCatching {
                val decrypted = AppPrivacyVaultEngine.decryptEntryForPreview(context, entry) ?: return@runCatching null
                val f = File(decrypted.path)
                if (!f.exists()) return@runCatching null
                if (entry.category == PrivateSpaceCategory.IMAGE) {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.absolutePath, opts)
                    val maxDim = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
                    val sample = (maxDim / 240).coerceAtLeast(1)
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeFile(f.absolutePath, decodeOpts)?.asImageBitmap()
                } else if (entry.category == PrivateSpaceCategory.VIDEO) {
                    val mmr = MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(f.absolutePath)
                        val frame: Bitmap? = mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        frame?.asImageBitmap()
                    } finally {
                        runCatching { mmr.release() }
                    }
                } else {
                    null
                }
            }.getOrNull()
        }
    }
}
