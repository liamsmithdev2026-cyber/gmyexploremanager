package com.gmy.exploremanager.feature.vault

import android.os.Environment
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.ui.DocumentFormatBadge
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class VaultActionTab(val title: String, val subtitle: String) {
    ENCRYPT("加密", "选择文件/文件夹对称加密"),
    DECRYPT("解密", "全盘扫描 .gmyenc 按时间排序")
}

private enum class VaultPickerMode {
    ENCRYPT_TARGETS,
    DECRYPT_CIPHER_FILE,
    PICK_DESTINATION_DIR
}

/**
 * 安全库主界面：
 * - 右上角「⋮」设置：内置密文不可查看的「密码库」（新增需二次确认，支持多个密码勾选默认且自动取最新者）、“加密文件时都用默认密码”开关、
 *   5 种对称加密算法 & KDF 选择、解密默认处理方式及输出路径、会话缓存清理；
 * - 「加密」面板：默认直接调用密码库当前最新密封默认密码（界面绝不露出明文），也支持单次改用临时手动密码；
 * - 「解密」面板：自动全盘并发扫描手机存储及 `.gmy_vault` 内所有 `.gmyenc` 密文，严格按修改时间倒序排列，点击后进入口令校验与预览/还原。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SafeVaultScreen(
    onBack: () -> Unit,
    onOpenFile: (FileItem) -> Unit = {},
    onOpenFolderInTree: (File) -> Unit = {},
    onVaultStorageChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalGmyPalette.current
    val haptic = LocalHapticFeedback.current

    var vaultConfig by remember { mutableStateOf(SafeVaultSettingsStore.load(context)) }
    var showSettingsPage by remember { mutableStateOf(false) }
    var showPrivateUnlockDialog by remember { mutableStateOf(false) }
    var appPrivacyReloadTick by remember { mutableIntStateOf(0) }

    var activeTab by remember { mutableStateOf(VaultActionTab.ENCRYPT) }
    var scannedCipherFiles by remember { mutableStateOf<List<VaultEncryptedEntry>>(emptyList()) }
    var isScanningCipherFiles by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val activeSealedEntry = remember(vaultConfig) { vaultConfig.activeDefaultPasswordEntry() }
    var useSealedDefaultThisTask by remember(vaultConfig.useVaultDefaultForEncryption, activeSealedEntry?.id) {
        mutableStateOf(vaultConfig.useVaultDefaultForEncryption && activeSealedEntry != null)
    }

    // 加密区状态
    var selectedSources by remember { mutableStateOf<List<File>>(emptyList()) }
    var manualEncryptPassword by remember { mutableStateOf("") }
    var manualEncryptPasswordConfirm by remember { mutableStateOf("") }
    var showManualPwd by remember { mutableStateOf(false) }
    var selectedAlgorithm by remember { mutableStateOf(vaultConfig.defaultAlgorithm) }
    var selectedKdf by remember { mutableStateOf(vaultConfig.defaultKdf) }
    var encryptSaveMode by remember { mutableStateOf(vaultConfig.defaultEncryptSaveMode) }
    var customEncryptOutDir by remember { mutableStateOf(File(vaultConfig.customEncryptOutDirPath)) }
    var deleteSourcePutInVault by remember { mutableStateOf(true) }
    var isEncrypting by remember { mutableStateOf(false) }
    var encryptProgress by remember { mutableFloatStateOf(0f) }
    var encryptStageText by remember { mutableStateOf("") }
    var lastEncryptResult by remember { mutableStateOf<VaultEncryptResult?>(null) }

    var feedbackMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var activePickerMode by remember { mutableStateOf<VaultPickerMode?>(null) }
    var pickerDestForSettingsDecrypt by remember { mutableStateOf(false) }
    var pickerDestForSettingsEncrypt by remember { mutableStateOf(false) }
    var pickerDestForAppPrivacyWatchDir by remember { mutableStateOf(false) }
    var pendingDeleteVaultFile by remember { mutableStateOf<VaultEncryptedEntry?>(null) }

    // 全盘扫描所有 .gmyenc 文件并按最新修改时间排序
    LaunchedEffect(refreshTick, SafeVaultCryptoEngine.vaultVersion, activeTab) {
        isScanningCipherFiles = true
        scannedCipherFiles = SafeVaultCryptoEngine.scanAllEncryptedFiles(context)
        isScanningCipherFiles = false
    }

    fun launchCipherHandler(file: File) {
        onOpenFile(
            FileItem(
                path = file.absolutePath,
                name = file.name,
                isDirectory = false,
                sizeBytes = file.length(),
                lastModified = file.lastModified(),
                extension = file.extension.lowercase(Locale.US),
                category = StorageCategory.OTHER
            )
        )
    }

    BackHandler(enabled = showSettingsPage) {
        showSettingsPage = false
    }

    val vaultAccent = Color(0xFF22C55E)
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }

    if (AppPrivacySession.isUnlocked && AppPrivacySession.showPrivateSpaceUi) {
        AppPrivacyVaultHomeScreen(
            onBack = { AppPrivacySession.showPrivateSpaceUi = false },
            onOpenDecryptedFile = onOpenFile
        )
        return
    }

    if (showSettingsPage) {
        SafeVaultSettingsPage(
            config = vaultConfig,
            appPrivacyReloadTick = appPrivacyReloadTick,
            onUpdateConfig = { updated ->
                val oldAlg = vaultConfig.defaultAlgorithm
                val oldKdf = vaultConfig.defaultKdf
                val oldEncMode = vaultConfig.defaultEncryptSaveMode
                val oldEncDir = vaultConfig.customEncryptOutDirPath
                vaultConfig = updated
                SafeVaultSettingsStore.save(context, updated)

                if (selectedAlgorithm == oldAlg) selectedAlgorithm = updated.defaultAlgorithm
                if (selectedKdf == oldKdf) selectedKdf = updated.defaultKdf
                if (encryptSaveMode == oldEncMode) encryptSaveMode = updated.defaultEncryptSaveMode
                if (customEncryptOutDir.absolutePath == oldEncDir) {
                    customEncryptOutDir = File(updated.customEncryptOutDirPath)
                }
            },
            onConfigReplaced = { newConfig ->
                vaultConfig = newConfig
            },
            onPickCustomEncryptDir = {
                pickerDestForSettingsEncrypt = true
                pickerDestForSettingsDecrypt = false
                pickerDestForAppPrivacyWatchDir = false
                activePickerMode = VaultPickerMode.PICK_DESTINATION_DIR
            },
            onPickCustomDecryptDir = {
                pickerDestForSettingsDecrypt = true
                pickerDestForSettingsEncrypt = false
                pickerDestForAppPrivacyWatchDir = false
                activePickerMode = VaultPickerMode.PICK_DESTINATION_DIR
            },
            onPickAppPrivacyWatchDir = {
                pickerDestForAppPrivacyWatchDir = true
                pickerDestForSettingsDecrypt = false
                pickerDestForSettingsEncrypt = false
                activePickerMode = VaultPickerMode.PICK_DESTINATION_DIR
            },
            onOpenVaultDir = { onOpenFolderInTree(SafeVaultCryptoEngine.getDefaultVaultDir()) },
            onBack = { showSettingsPage = false }
        )

        activePickerMode?.let { mode ->
            VaultFileAndFolderPickerDialog(
                mode = mode,
                initialSelected = emptyList(),
                onDismiss = { activePickerMode = null },
                onConfirmFiles = { files ->
                    val pickedDir = files.firstOrNull()
                    if (mode == VaultPickerMode.PICK_DESTINATION_DIR && pickedDir != null) {
                        if (pickerDestForAppPrivacyWatchDir) {
                            val curAppCfg = AppPrivacySettingsStore.load(context)
                            val nextAppCfg = curAppCfg.copy(
                                customWatchDirs = (curAppCfg.customWatchDirs + pickedDir.absolutePath).distinct()
                            )
                            AppPrivacySettingsStore.save(context, nextAppCfg)
                            AppPrivacyDownloadWatcher.refreshWatcher(context)
                            appPrivacyReloadTick++
                        } else {
                            val updated = if (pickerDestForSettingsDecrypt) {
                                vaultConfig.copy(customDecryptOutDirPath = pickedDir.absolutePath)
                            } else {
                                vaultConfig.copy(customEncryptOutDirPath = pickedDir.absolutePath)
                            }
                            vaultConfig = updated
                            SafeVaultSettingsStore.save(context, updated)
                            if (!pickerDestForSettingsDecrypt) customEncryptOutDir = pickedDir
                        }
                    }
                    activePickerMode = null
                }
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. 顶部栏（右上角三个点 ⋮ 为设置）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("安全库", color = GmyColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = vaultAccent.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = selectedAlgorithm.shortBadge,
                            color = vaultAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "全盘共发现 ${scannedCipherFiles.size} 个加密文件 · 默认解密：${vaultConfig.defaultDecryptOpenAction.title.substringBefore("（")}",
                    color = GmyColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { showSettingsPage = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "安全库设置", tint = GmyColors.TextPrimary)
            }
        }

        // 2. 「加密」 vs 「解密」模式切换
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VaultActionTab.entries.forEach { tab ->
                val isSelected = activeTab == tab
                val tabColor = if (tab == VaultActionTab.ENCRYPT) vaultAccent else GmyColors.ElectricBlue
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) tabColor.copy(alpha = if (palette.isDark) 0.22f else 0.14f) else GmyColors.SurfaceDark,
                    border = BorderStroke(
                        width = if (isSelected) 1.4.dp else 0.6.dp,
                        color = if (isSelected) tabColor else GmyColors.DividerSubtle
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            activeTab = tab
                            feedbackMessage = null
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) tabColor else GmyColors.SurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (tab == VaultActionTab.ENCRYPT) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = tab.title,
                                tint = if (isSelected) Color.White else GmyColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = tab.title,
                                color = if (isSelected) tabColor else GmyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = tab.subtitle,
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

        feedbackMessage?.let { (isErr, msg) ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isErr) GmyColors.DangerRed.copy(alpha = 0.16f) else vaultAccent.copy(alpha = 0.16f),
                border = BorderStroke(0.8.dp, if (isErr) GmyColors.DangerRed.copy(alpha = 0.5f) else vaultAccent.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clickable { feedbackMessage = null }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isErr) Icons.Default.ErrorOutline else Icons.Default.CheckCircleOutline,
                        contentDescription = null,
                        tint = if (isErr) GmyColors.DangerRed else vaultAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = msg,
                        color = if (isErr) GmyColors.DangerRed else GmyColors.TextPrimary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3. 主工作区
        if (activeTab == VaultActionTab.ENCRYPT) {
            val readyWithSealed = useSealedDefaultThisTask && activeSealedEntry != null
            val readyWithManual = !readyWithSealed && manualEncryptPassword.isNotEmpty() && manualEncryptPassword == manualEncryptPasswordConfirm

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 3.1 选择要加密的文件或文件夹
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
                            Text("1. 选择加密目标（文件或文件夹）", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            if (selectedSources.isNotEmpty()) {
                                Text(
                                    text = "清空",
                                    color = GmyColors.DangerRed,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { selectedSources = emptyList() }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { activePickerMode = VaultPickerMode.ENCRYPT_TARGETS },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, vaultAccent.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = vaultAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (selectedSources.isEmpty()) "从手机存储选择文件或文件夹" else "重新选择 / 添加更多（已选 ${selectedSources.size} 项）",
                                color = vaultAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (selectedSources.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                selectedSources.forEach { src ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = GmyColors.SurfaceElevated,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (src.isDirectory) {
                                                Icon(Icons.Default.Folder, null, tint = Color(0xFFF5A623), modifier = Modifier.size(20.dp))
                                            } else {
                                                DocumentFormatBadge(extension = src.extension, modifier = Modifier.size(22.dp))
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(src.name, color = GmyColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    text = if (src.isDirectory) "文件夹 · ${src.absolutePath.replace("/storage/emulated/0", "手机存储")}"
                                                    else "${formatReadableBytes(src.length())} · ${src.parentFile?.name ?: ""}",
                                                    color = GmyColors.TextSecondary,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { selectedSources = selectedSources.filterNot { it.absolutePath == src.absolutePath } },
                                                modifier = Modifier.size(26.dp)
                                            ) {
                                                Icon(Icons.Default.Close, contentDescription = "移除", tint = GmyColors.TextSecondary, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3.2 加密密码（密文密封的密码库默认密码 或 单次手动输入）与算法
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
                            Text("2. 加密密码与算法", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "管理密码库 ⋮",
                                color = GmyColors.ElectricBlue,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showSettingsPage = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VaultCipherAlgorithm.entries.filter { it.isCipherSupported() }.forEach { alg ->
                                FilterChip(
                                    selected = selectedAlgorithm == alg,
                                    onClick = { selectedAlgorithm = alg },
                                    label = { Text(alg.shortBadge, fontSize = 11.sp) }
                                )
                            }
                        }

                        if (activeSealedEntry != null && vaultConfig.useVaultDefaultForEncryption) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (useSealedDefaultThisTask) vaultAccent.copy(alpha = 0.14f) else GmyColors.SurfaceElevated,
                                border = BorderStroke(
                                    0.9.dp,
                                    if (useSealedDefaultThisTask) vaultAccent.copy(alpha = 0.6f) else GmyColors.DividerSubtle
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Default.VerifiedUser,
                                        contentDescription = null,
                                        tint = if (useSealedDefaultThisTask) vaultAccent else GmyColors.TextSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "使用密码库默认密码：${activeSealedEntry.label}（#${activeSealedEntry.shortFingerprint}）",
                                            color = GmyColors.TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "口令以硬件密文密封保存，任何界面不可偷看",
                                            color = GmyColors.TextSecondary,
                                            fontSize = 10.sp
                                        )
                                    }
                                    Switch(
                                        checked = useSealedDefaultThisTask,
                                        onCheckedChange = { useSealedDefaultThisTask = it }
                                    )
                                }
                            }
                        }

                        if (!readyWithSealed) {
                            OutlinedTextField(
                                value = manualEncryptPassword,
                                onValueChange = { manualEncryptPassword = it },
                                label = { Text("输入本次加密密码（解密时需手输此密码）") },
                                singleLine = true,
                                visualTransformation = if (showManualPwd) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(onClick = { showManualPwd = !showManualPwd }) {
                                        Icon(
                                            imageVector = if (showManualPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = "切换可见",
                                            tint = GmyColors.TextSecondary
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = manualEncryptPasswordConfirm,
                                onValueChange = { manualEncryptPasswordConfirm = it },
                                label = { Text("再次确认本次加密密码") },
                                singleLine = true,
                                isError = manualEncryptPasswordConfirm.isNotEmpty() && manualEncryptPasswordConfirm != manualEncryptPassword,
                                visualTransformation = if (showManualPwd) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                supportingText = {
                                    if (manualEncryptPasswordConfirm.isNotEmpty() && manualEncryptPasswordConfirm != manualEncryptPassword) {
                                        Text("两次输入的密码不一致", color = GmyColors.DangerRed, fontSize = 11.sp)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // 3.3 加密后保存方式
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GmyColors.SurfaceDark,
                    border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("3. 选择加密后的保存方式", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

                        EncryptSaveMode.entries.forEach { mode ->
                            val selected = encryptSaveMode == mode
                            val accent = if (mode == EncryptSaveMode.DELETE_SOURCE_KEEP_ENCRYPTED) GmyColors.AmberGold else vaultAccent
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) accent.copy(alpha = 0.12f) else GmyColors.SurfaceElevated,
                                border = BorderStroke(if (selected) 1.1.dp else 0.5.dp, if (selected) accent else GmyColors.DividerSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { encryptSaveMode = mode }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { encryptSaveMode = mode },
                                        colors = RadioButtonDefaults.colors(selectedColor = accent)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(mode.title, color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        Text(mode.desc, color = GmyColors.TextSecondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }

                        if (encryptSaveMode == EncryptSaveMode.KEEP_SOURCE_CUSTOM_DIR) {
                            OutlinedButton(
                                onClick = {
                                    pickerDestForSettingsEncrypt = false
                                    pickerDestForSettingsDecrypt = false
                                    activePickerMode = VaultPickerMode.PICK_DESTINATION_DIR
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Folder, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "另存目录：${customEncryptOutDir.absolutePath.replace("/storage/emulated/0", "手机存储")}",
                                    color = GmyColors.TextPrimary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (encryptSaveMode == EncryptSaveMode.DELETE_SOURCE_KEEP_ENCRYPTED) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { deleteSourcePutInVault = !deleteSourcePutInVault }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = deleteSourcePutInVault, onCheckedChange = { deleteSourcePutInVault = it })
                                Text(
                                    text = "将加密文件存入安全库隐藏目录 (.gmy_vault)（取消则在原目录生成）",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = isEncrypting) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = GmyColors.SurfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(encryptStageText.ifBlank { "正在加密..." }, color = GmyColors.TextPrimary, fontSize = 12.sp)
                            LinearProgressIndicator(
                                progress = { encryptProgress.coerceIn(0f, 1f) },
                                color = vaultAccent,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                lastEncryptResult?.let { res ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = vaultAccent.copy(alpha = 0.12f),
                        border = BorderStroke(0.8.dp, vaultAccent.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("加密成功 · ${res.outputFile.name} (${res.algorithm.shortBadge})", color = vaultAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "密文体积：${formatReadableBytes(res.outputBytes)} · 含 ${res.originalCount} 个文件 · " +
                                    if (res.sourceDeleted) "已安全删除源文件" else "源文件已保留",
                                color = GmyColors.TextPrimary,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "保存位置：${res.outputFile.absolutePath.replace("/storage/emulated/0", "手机存储")}",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { launchCipherHandler(res.outputFile) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("去点开验证/预览", color = GmyColors.TextPrimary, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { onOpenFolderInTree(res.outputFile.parentFile ?: SafeVaultCryptoEngine.getDefaultVaultDir()) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("定位加密文件", color = GmyColors.TextPrimary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                val canRunEncrypt = !isEncrypting && selectedSources.isNotEmpty() && (readyWithSealed || readyWithManual)
                Surface(
                    color = if (canRunEncrypt) vaultAccent else vaultAccent.copy(alpha = 0.36f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .combinedClickable(
                            onClick = {
                                if (!canRunEncrypt) return@combinedClickable
                                feedbackMessage = null
                                lastEncryptResult = null
                                isEncrypting = true
                                encryptProgress = 0f
                                scope.launch {
                                    try {
                                        val res = if (readyWithSealed && activeSealedEntry != null) {
                                            SafeVaultCryptoEngine.encryptWithSealedDefaultPassword(
                                                context = context,
                                                sealedEntry = activeSealedEntry,
                                                sources = selectedSources,
                                                saveMode = encryptSaveMode,
                                                algorithm = selectedAlgorithm,
                                                kdfMode = selectedKdf,
                                                customOutputDir = customEncryptOutDir,
                                                saveToVaultWhenDeleteSource = deleteSourcePutInVault,
                                                onProgress = { done, total, stage ->
                                                    encryptProgress = (done.toFloat() / total.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                                                    encryptStageText = stage
                                                }
                                            )
                                        } else {
                                            SafeVaultCryptoEngine.encryptTargets(
                                                sources = selectedSources,
                                                passwordChars = manualEncryptPassword.toCharArray(),
                                                saveMode = encryptSaveMode,
                                                algorithm = selectedAlgorithm,
                                                kdfMode = selectedKdf,
                                                customOutputDir = customEncryptOutDir,
                                                saveToVaultWhenDeleteSource = deleteSourcePutInVault,
                                                onProgress = { done, total, stage ->
                                                    encryptProgress = (done.toFloat() / total.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                                                    encryptStageText = stage
                                                }
                                            )
                                        }
                                        lastEncryptResult = res
                                        feedbackMessage = false to "加密完成：${res.outputFile.name}"
                                        if (res.sourceDeleted) {
                                            selectedSources = emptyList()
                                        }
                                        manualEncryptPassword = ""
                                        manualEncryptPasswordConfirm = ""
                                        refreshTick++
                                        onVaultStorageChanged()
                                    } catch (t: Throwable) {
                                        feedbackMessage = true to ("加密失败：${t.message ?: t.javaClass.simpleName}")
                                    } finally {
                                        isEncrypting = false
                                    }
                                }
                            },
                            onLongClick = {
                                if (isEncrypting) return@combinedClickable
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (AppPrivacySession.isUnlocked) {
                                    AppPrivacySession.showPrivateSpaceUi = true
                                } else {
                                    showPrivateUnlockDialog = true
                                }
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = if (canRunEncrypt) Color.White else Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "开始对称加密 (${selectedAlgorithm.shortBadge})",
                            color = if (canRunEncrypt) Color.White else Color.White.copy(alpha = 0.65f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        } else {
            // 3B. 解密面板：全盘扫描手机存储与安全库中所有 .gmyenc 文件，按时间倒序排好
            val sessionCount = remember(SessionVaultPasswordCache.sessionVersion) {
                SessionVaultPasswordCache.countCached()
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text("点击任意 .gmyenc 直接处理", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "默认处理：${vaultConfig.defaultDecryptOpenAction.title.substringBefore("（")} · 同软件会话已校验口令自动续用",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            if (sessionCount > 0) {
                                TextButton(onClick = {
                                    SessionVaultPasswordCache.clearAll()
                                    feedbackMessage = false to "已清除本次会话记住的解密密码，下次需要重新输入"
                                }) {
                                    Text("锁定会话", color = GmyColors.AmberGold, fontSize = 12.sp)
                                }
                            }
                        }

                        Button(
                            onClick = { activePickerMode = VaultPickerMode.DECRYPT_CIPHER_FILE },
                            colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.FindInPage, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("手动浏览目录打开 .gmyenc", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isScanningCipherFiles) "正在全盘扫描 .gmyenc 加密文件..." else "手机全部加密文件（按时间最新排序 · ${scannedCipherFiles.size} 项）",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "重新扫描",
                        color = GmyColors.ElectricBlue,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { refreshTick++ }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                if (isScanningCipherFiles && scannedCipherFiles.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(color = GmyColors.ElectricBlue)
                            Text("正在扫描手机存储与安全库里的 .gmyenc 文件...", color = GmyColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                } else if (scannedCipherFiles.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.LockOpen, null, tint = GmyColors.TextSecondary, modifier = Modifier.size(42.dp))
                            Text("手机存储未扫描到 .gmyenc 文件", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("可先去「加密」或在其他分类长按更多加密文件", color = GmyColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 14.dp)
                    ) {
                        items(scannedCipherFiles, key = { it.file.absolutePath }) { entry ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = GmyColors.SurfaceDark,
                                border = BorderStroke(0.5.dp, GmyColors.DividerSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { launchCipherHandler(entry.file) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(vaultAccent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.EnhancedEncryption, null, tint = vaultAccent, modifier = Modifier.size(22.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(entry.name, color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = GmyColors.ElectricBlue.copy(alpha = 0.14f)
                                            ) {
                                                Text(
                                                    text = entry.algorithm.shortBadge,
                                                    color = GmyColors.ElectricBlue,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                            Text(
                                                text = "${formatReadableBytes(entry.sizeBytes)} · ${dateFmt.format(Date(entry.lastModified))}",
                                                color = GmyColors.TextSecondary,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        Text(
                                            text = "位置：${entry.parentDisplay}",
                                            color = GmyColors.TextSecondary.copy(alpha = 0.85f),
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { pendingDeleteVaultFile = entry },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "删除密文", tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activePickerMode?.let { mode ->
        VaultFileAndFolderPickerDialog(
            mode = mode,
            initialSelected = if (mode == VaultPickerMode.ENCRYPT_TARGETS) selectedSources else emptyList(),
            onDismiss = { activePickerMode = null },
            onConfirmFiles = { files ->
                when (mode) {
                    VaultPickerMode.ENCRYPT_TARGETS -> selectedSources = files
                    VaultPickerMode.DECRYPT_CIPHER_FILE -> {
                        files.firstOrNull()?.let { launchCipherHandler(it) }
                    }
                    VaultPickerMode.PICK_DESTINATION_DIR -> {
                        files.firstOrNull()?.let { dir ->
                            customEncryptOutDir = dir
                            val updated = vaultConfig.copy(customEncryptOutDirPath = dir.absolutePath)
                            vaultConfig = updated
                            SafeVaultSettingsStore.save(context, updated)
                        }
                    }
                }
                activePickerMode = null
            }
        )
    }

    pendingDeleteVaultFile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteVaultFile = null },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("确认删除密文", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "确定将加密文件「${target.name}」(${Formatter.formatShortFileSize(context, target.sizeBytes)}) 彻底删除吗？\n删除后将无法解密还原该文件。",
                    color = GmyColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.DangerRed),
                    onClick = {
                        val f = target.file
                        pendingDeleteVaultFile = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { f.delete() }
                            if (ok) {
                                refreshTick++
                                onVaultStorageChanged()
                                feedbackMessage = false to "已删除 ${f.name}"
                            } else {
                                feedbackMessage = true to "删除失败"
                            }
                        }
                    }
                ) {
                    Text("确认删除", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteVaultFile = null }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    if (showPrivateUnlockDialog) {
        PrivateSpaceUnlockDialog(
            onDismiss = { showPrivateUnlockDialog = false },
            onGoToSettings = {
                showPrivateUnlockDialog = false
                showSettingsPage = true
            },
            onUnlocked = {
                showPrivateUnlockDialog = false
                AppPrivacySession.showPrivateSpaceUi = true
            }
        )
    }
}

/**
 * 安全库「⋮」独立完整设置页：
 * 1. 「密码库（只写密文密封 · 不可偷看）」：输入+二次确认方可存入；支持多密码并可切换默认加密密码（若勾选多个则取最新一个）；
 *    附带总开关「加密文件时都用此默认密码」（解密仍须手动输入或使用同一运行会话已输入过的口令）；
 * 2. 默认对称加密算法 & KDF 强度；
 * 3. 点击 .gmyenc 默认处理方式与默认解密输出位置；
 * 4. 默认加密保存策略；
 * 5. 安全库目录打开、会话密码清空与预览缓存清理。
 */
@Composable
private fun SafeVaultSettingsPage(
    config: SafeVaultConfig,
    appPrivacyReloadTick: Int = 0,
    onUpdateConfig: (SafeVaultConfig) -> Unit,
    onConfigReplaced: (SafeVaultConfig) -> Unit,
    onPickCustomEncryptDir: () -> Unit,
    onPickCustomDecryptDir: () -> Unit,
    onPickAppPrivacyWatchDir: () -> Unit = {},
    onOpenVaultDir: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }
    var showAddPasswordDialog by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val activeDefaultEntry = remember(config) { config.activeDefaultPasswordEntry() }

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
            Text("安全库设置", color = GmyColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onOpenVaultDir) {
                Icon(Icons.Default.FolderOpen, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("安全库目录", color = GmyColors.ElectricBlue, fontSize = 12.sp)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            statusBanner?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF22C55E).copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { statusBanner = null }
                ) {
                    Text(msg, color = Color(0xFF22C55E), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }

            // 一、不可查看密文密码库（专供加密默认使用）
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GmyColors.SurfaceDark,
                border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("密码库（密文密封 · 不可查看）", color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "密码需二次确认并经 KeyStore 密封存入，任何界面均无法偷看；忘记密码将无法解密。若勾选多个，自动取最新者生效。",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        FilledTonalButton(
                            onClick = { showAddPasswordDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("添加密码", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (config.passwordLibrary.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = GmyColors.SurfaceElevated,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "密码库为空。点击右上「添加密码」存入后，可一键设为加密默认密码（绝不展示明文）。",
                                color = GmyColors.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            config.passwordLibrary.forEach { entry ->
                                val isActiveWinner = activeDefaultEntry?.id == entry.id
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isActiveWinner) Color(0xFF22C55E).copy(alpha = 0.14f) else GmyColors.SurfaceElevated,
                                    border = BorderStroke(
                                        if (isActiveWinner) 1.1.dp else 0.5.dp,
                                        if (isActiveWinner) Color(0xFF22C55E) else GmyColors.DividerSubtle
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Checkbox(
                                            checked = entry.isSelectedForDefault,
                                            onCheckedChange = { checked ->
                                                val nextCfg = SafeVaultSettingsStore.togglePasswordDefault(context, entry.id, checked)
                                                onConfigReplaced(nextCfg)
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = entry.label,
                                                    color = GmyColors.TextPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                if (isActiveWinner) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = Color(0xFF22C55E).copy(alpha = 0.22f)
                                                    ) {
                                                        Text(
                                                            text = "当前生效（最新）",
                                                            color = Color(0xFF22C55E),
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                } else if (entry.isSelectedForDefault) {
                                                    Text("已勾选（被更新者接管）", color = GmyColors.TextSecondary, fontSize = 9.5.sp)
                                                }
                                            }
                                            Text(
                                                text = "密文指纹 #${entry.shortFingerprint} · •••••••• · ${dateFmt.format(Date(entry.createdAtMs))}",
                                                color = GmyColors.TextSecondary,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                val nextCfg = SafeVaultSettingsStore.deletePasswordEntry(context, entry.id)
                                                onConfigReplaced(nextCfg)
                                                statusBanner = "已从密码库移除「${entry.label}」"
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "移除", tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.6.dp, color = GmyColors.DividerSubtle)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("加密文件时都用此默认密码", color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = "开启后加密页面与分类加密直接调用上述生效密码（解密仍须输入密码以保安全）",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = config.useVaultDefaultForEncryption,
                            onCheckedChange = { onUpdateConfig(config.copy(useVaultDefaultForEncryption = it)) }
                        )
                    }
                }
            }

            // 二、默认对称加密算法选择
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GmyColors.SurfaceDark,
                border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("默认对称加密算法", color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("加密头自带算法标识，解密时将自动识别匹配，不同算法均可跨版本正常解密", color = GmyColors.TextSecondary, fontSize = 11.sp)

                    VaultCipherAlgorithm.entries.forEach { alg ->
                        val supported = alg.isCipherSupported()
                        val selected = config.defaultAlgorithm == alg
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) Color(0xFF22C55E).copy(alpha = 0.12f) else GmyColors.SurfaceElevated,
                            border = BorderStroke(if (selected) 1.1.dp else 0.5.dp, if (selected) Color(0xFF22C55E) else GmyColors.DividerSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = supported) {
                                    onUpdateConfig(config.copy(defaultAlgorithm = alg))
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioButton(
                                    selected = selected,
                                    enabled = supported,
                                    onClick = { if (supported) onUpdateConfig(config.copy(defaultAlgorithm = alg)) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (supported) alg.displayName else "${alg.displayName}（当前系统不支持）",
                                        color = if (supported) GmyColors.TextPrimary else GmyColors.TextSecondary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(alg.description, color = GmyColors.TextSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text("密钥派生强度 (KDF)", color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    VaultKdfMode.entries.forEach { kdf ->
                        val selected = config.defaultKdf == kdf
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onUpdateConfig(config.copy(defaultKdf = kdf)) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = { onUpdateConfig(config.copy(defaultKdf = kdf)) })
                            Text(kdf.displayName, color = GmyColors.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }

            // 三、点击 .gmyenc 文件与解密默认行为 + 输出位置
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GmyColors.SurfaceDark,
                border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("点击 .gmyenc 与解密默认行为", color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("验证解密密码（或本次软件会话已输对同密码）后的默认处理方式", color = GmyColors.TextSecondary, fontSize = 11.sp)

                    DecryptOpenAction.entries.forEach { action ->
                        val selected = config.defaultDecryptOpenAction == action
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) GmyColors.ElectricBlue.copy(alpha = 0.12f) else GmyColors.SurfaceElevated,
                            border = BorderStroke(if (selected) 1.1.dp else 0.5.dp, if (selected) GmyColors.ElectricBlue else GmyColors.DividerSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onUpdateConfig(config.copy(defaultDecryptOpenAction = action)) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioButton(selected = selected, onClick = { onUpdateConfig(config.copy(defaultDecryptOpenAction = action)) })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(action.title, color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(action.desc, color = GmyColors.TextSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.6.dp, color = GmyColors.DividerSubtle, modifier = Modifier.padding(vertical = 4.dp))
                    Text("默认解密保存输出位置（选择还原/另存时生效）", color = GmyColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

                    DecryptOutputMode.entries.forEach { outMode ->
                        val selected = config.defaultDecryptOutputMode == outMode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onUpdateConfig(config.copy(defaultDecryptOutputMode = outMode)) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = { onUpdateConfig(config.copy(defaultDecryptOutputMode = outMode)) })
                            Column(modifier = Modifier.weight(1f)) {
                                Text(outMode.title, color = GmyColors.TextPrimary, fontSize = 13.sp)
                                Text(outMode.desc, color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }

                    if (config.defaultDecryptOutputMode == DecryptOutputMode.CUSTOM_DIR) {
                        OutlinedButton(onClick = onPickCustomDecryptDir, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Folder, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "解密目录：${config.customDecryptOutDirPath.replace("/storage/emulated/0", "手机存储")}",
                                color = GmyColors.TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 四、默认加密保存策略
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GmyColors.SurfaceDark,
                border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("默认加密保存方式", color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    EncryptSaveMode.entries.forEach { mode ->
                        val selected = config.defaultEncryptSaveMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onUpdateConfig(config.copy(defaultEncryptSaveMode = mode)) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = selected, onClick = { onUpdateConfig(config.copy(defaultEncryptSaveMode = mode)) })
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mode.title, color = GmyColors.TextPrimary, fontSize = 13.sp)
                                Text(mode.desc, color = GmyColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                    if (config.defaultEncryptSaveMode == EncryptSaveMode.KEEP_SOURCE_CUSTOM_DIR) {
                        OutlinedButton(onClick = onPickCustomEncryptDir, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Folder, null, tint = Color(0xFF22C55E), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "加密输出目录：${config.customEncryptOutDirPath.replace("/storage/emulated/0", "手机存储")}",
                                color = GmyColors.TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 五、会话密码清空 & 预览缓存清理
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        SessionVaultPasswordCache.clearAll()
                        statusBanner = "已清空本次会话记忆的解密口令，下次开启加密文件须重输"
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("清空会话口令", color = GmyColors.TextPrimary, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        val freed = SafeVaultCryptoEngine.clearPreviewCache(context)
                        statusBanner = if (freed > 0L) "已清理临时预览缓存 (${formatReadableBytes(freed)})" else "预览缓存已为空"
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("清理预览缓存", color = GmyColors.TextPrimary, fontSize = 12.sp)
                }
            }

            // 六、应用加密（设置最底部新增：X/受保护应用下载自动加密移入私密空间）
            AppEncryptionSettingsSection(
                externalReloadTick = appPrivacyReloadTick,
                onPickCustomFolder = onPickAppPrivacyWatchDir,
                onStatusMessage = { msg -> statusBanner = msg }
            )

            Spacer(Modifier.height(16.dp))
        }
    }

    // 添加密码到密封密码库对话框（强制两次确认，绝不提供查看明文入口）
    if (showAddPasswordDialog) {
        var labelInput by remember { mutableStateOf("密码 ${config.passwordLibrary.size + 1}") }
        var p1 by remember { mutableStateOf("") }
        var p2 by remember { mutableStateOf("") }
        var setDefault by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { showAddPasswordDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("存入密码库（密封不可看）", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "确认存入后该密码将被永久密封为密文，软件内任何位置都无法再次查看明文，请务必牢记。",
                        color = GmyColors.AmberGold,
                        fontSize = 11.5.sp
                    )
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        label = { Text("密码名称（仅标识，如 密码 1）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = p1,
                        onValueChange = { p1 = it },
                        label = { Text("输入要密封存入的密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = p2,
                        onValueChange = { p2 = it },
                        label = { Text("再次确认密码") },
                        singleLine = true,
                        isError = p2.isNotEmpty() && p1 != p2,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        supportingText = {
                            if (p2.isNotEmpty() && p1 != p2) {
                                Text("两次输入的密码不一致", color = GmyColors.DangerRed, fontSize = 11.sp)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { setDefault = !setDefault }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = setDefault, onCheckedChange = { setDefault = it })
                        Text("存入后立即作为默认加密密码", color = GmyColors.TextPrimary, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = p1.isNotEmpty() && p1 == p2,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
                    onClick = {
                        val updated = SafeVaultSettingsStore.addSealedPassword(
                            context = context,
                            labelInput = labelInput,
                            passwordChars = p1.toCharArray(),
                            enableAsDefault = setDefault
                        )
                        p1 = ""
                        p2 = ""
                        onConfigReplaced(updated)
                        showAddPasswordDialog = false
                        statusBanner = "已密封存入密码库：${updated.passwordLibrary.firstOrNull()?.label ?: ""}"
                    }
                ) {
                    Text("确认存入", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    p1 = ""
                    p2 = ""
                    showAddPasswordDialog = false
                }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

/**
 * 通用全盘文件与文件夹选择器
 */
@Composable
private fun VaultFileAndFolderPickerDialog(
    mode: VaultPickerMode,
    initialSelected: List<File>,
    onDismiss: () -> Unit,
    onConfirmFiles: (List<File>) -> Unit
) {
    val context = LocalContext.current
    val rootDir = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember { mutableStateOf(rootDir) }
    var entries by remember { mutableStateOf<List<File>>(emptyList()) }
    var checkedPaths by remember(mode) {
        mutableStateOf(initialSelected.map { it.absolutePath }.toSet())
    }
    var showHidden by remember { mutableStateOf(GmyAppSettings.showHiddenFiles || mode == VaultPickerMode.DECRYPT_CIPHER_FILE) }

    LaunchedEffect(currentDir, showHidden, mode) {
        entries = withContext(Dispatchers.IO) {
            currentDir.listFiles().orEmpty()
                .filter { f ->
                    if (!showHidden && f.name.startsWith(".")) return@filter false
                    when (mode) {
                        VaultPickerMode.PICK_DESTINATION_DIR -> f.isDirectory
                        VaultPickerMode.DECRYPT_CIPHER_FILE -> {
                            f.isDirectory || f.extension.equals(SafeVaultCryptoEngine.VAULT_EXTENSION, ignoreCase = true)
                        }
                        VaultPickerMode.ENCRYPT_TARGETS -> true
                    }
                }
                .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.US) })
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = GmyColors.SurfaceDark,
            border = BorderStroke(0.8.dp, GmyColors.DividerSubtle),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.82f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when (mode) {
                                VaultPickerMode.ENCRYPT_TARGETS -> "勾选要加密的文件或文件夹"
                                VaultPickerMode.DECRYPT_CIPHER_FILE -> "选择 .gmyenc 密文文件"
                                VaultPickerMode.PICK_DESTINATION_DIR -> "选择输出目标目录"
                            },
                            color = GmyColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = currentDir.absolutePath.replace("/storage/emulated/0", "手机存储"),
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = { showHidden = !showHidden }) {
                        Text(if (showHidden) "隐藏暗目录" else "显示隐藏目录", fontSize = 11.sp)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val quickDirs = listOfNotNull(
                        "手机存储" to rootDir,
                        "安全库" to SafeVaultCryptoEngine.getDefaultVaultDir(),
                        "下载" to File(rootDir, "Download"),
                        "文档" to File(rootDir, "Documents"),
                        "相册" to File(rootDir, "DCIM")
                    ).filter { it.second.exists() }
                    quickDirs.forEach { (label, dir) ->
                        FilterChip(
                            selected = currentDir.absolutePath == dir.absolutePath,
                            onClick = { currentDir = dir },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }

                if (currentDir.absolutePath != rootDir.absolutePath && currentDir.parentFile != null) {
                    Surface(
                        color = GmyColors.SurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { currentDir = currentDir.parentFile!! }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.ArrowUpward, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(18.dp))
                            Text("返回上一级目录 (..)", color = GmyColors.ElectricBlue, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                HorizontalDivider(thickness = 0.6.dp, color = GmyColors.DividerSubtle)

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(entries, key = { it.absolutePath }) { f ->
                        val isChecked = f.absolutePath in checkedPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    when (mode) {
                                        VaultPickerMode.PICK_DESTINATION_DIR -> {
                                            if (f.isDirectory) currentDir = f
                                        }
                                        VaultPickerMode.DECRYPT_CIPHER_FILE -> {
                                            if (f.isDirectory) currentDir = f else onConfirmFiles(listOf(f))
                                        }
                                        VaultPickerMode.ENCRYPT_TARGETS -> {
                                            if (f.isDirectory) {
                                                currentDir = f
                                            } else {
                                                checkedPaths = if (isChecked) checkedPaths - f.absolutePath else checkedPaths + f.absolutePath
                                            }
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (mode == VaultPickerMode.ENCRYPT_TARGETS) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = {
                                        checkedPaths = if (isChecked) checkedPaths - f.absolutePath else checkedPaths + f.absolutePath
                                    }
                                )
                            }
                            if (f.isDirectory) {
                                Icon(Icons.Default.Folder, null, tint = Color(0xFFF5A623), modifier = Modifier.size(22.dp))
                            } else if (f.extension.equals(SafeVaultCryptoEngine.VAULT_EXTENSION, ignoreCase = true)) {
                                Icon(Icons.Default.EnhancedEncryption, null, tint = Color(0xFF22C55E), modifier = Modifier.size(22.dp))
                            } else {
                                DocumentFormatBadge(extension = f.extension, modifier = Modifier.size(22.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(f.name, color = GmyColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = if (f.isDirectory) "点击进入 · 勾选左侧选框可选中整文件夹"
                                    else Formatter.formatShortFileSize(context, f.length()),
                                    color = GmyColors.TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            if (f.isDirectory) {
                                Icon(Icons.Default.ChevronRight, null, tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 0.6.dp, color = GmyColors.DividerSubtle)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消", color = GmyColors.TextSecondary)
                    }
                    Spacer(Modifier.weight(1f))
                    if (mode == VaultPickerMode.ENCRYPT_TARGETS && currentDir.absolutePath != rootDir.absolutePath) {
                        OutlinedButton(
                            onClick = { checkedPaths = checkedPaths + currentDir.absolutePath },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("选中本目录", fontSize = 12.sp)
                        }
                    }
                    if (mode == VaultPickerMode.PICK_DESTINATION_DIR) {
                        Button(
                            onClick = { onConfirmFiles(listOf(currentDir)) },
                            colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("使用当前目录", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    } else if (mode == VaultPickerMode.ENCRYPT_TARGETS) {
                        Button(
                            enabled = checkedPaths.isNotEmpty(),
                            onClick = {
                                val files = checkedPaths.map { File(it) }.filter { it.exists() }
                                onConfirmFiles(files)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("确认选择 (${checkedPaths.size})", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
