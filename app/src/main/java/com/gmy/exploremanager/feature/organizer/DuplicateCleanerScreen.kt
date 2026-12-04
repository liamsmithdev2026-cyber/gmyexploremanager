package com.gmy.exploremanager.feature.organizer

import android.media.MediaScannerConnection
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.gmy.exploremanager.core.model.DuplicateFileGroup
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.ui.DocumentFormatBadge
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DupScopeFilter(val label: String, val cats: Set<StorageCategory>?) {
    ALL("全盘全部类型", null),
    IMAGES("仅照片/图片", setOf(StorageCategory.IMAGE)),
    VIDEOS("仅视频媒体", setOf(StorageCategory.VIDEO)),
    DOCS("文档/压缩包", setOf(StorageCategory.DOCUMENT, StorageCategory.ARCHIVE, StorageCategory.APK))
}

private enum class DupKeepStrategy(val label: String) {
    KEEP_OLDEST("保留最早原件"),
    KEEP_NEWEST("保留最新版本"),
    KEEP_CAMERA_FIRST("优先保留相册/Camera")
}

/**
 * 完整实装的 SHA-256 重复文件精细去重器（完整适配白天/黑夜主题）：
 * - 支持按范围筛选（全盘 / 图片 / 视频 / 文档压缩包）与体积门槛（≥10KB / ≥64KB / ≥1MB / ≥10MB）；
 * - 实时显示扫描阶段进度（按大小分桶 -> 首尾 16KB 采样 -> 全量 SHA-256 校验）；
 * - 列表内嵌图片真实缩略图或 `DocumentFormatBadge` 清晰图标、文件目录/日期对比；
 * - 支持三种智能保留策略（最早原件 / 最新版本 / 相册优先），确认删除支持「移入回收站」或「彻底删除」。
 */
@Composable
fun DuplicateCleanerScreen(
    organizer: SmartFileOrganizer,
    onBack: () -> Unit,
    onOpenFile: (FileItem) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var scopeFilter by remember { mutableStateOf(DupScopeFilter.ALL) }
    var minSizeKb by remember { mutableIntStateOf(64) }
    var keepStrategy by remember { mutableStateOf(DupKeepStrategy.KEEP_OLDEST) }

    var isScanning by remember { mutableStateOf(true) }
    var scanPhaseText by remember { mutableStateOf("正在准备扫描全盘...") }
    var examinedCount by remember { mutableIntStateOf(0) }
    var groups by remember { mutableStateOf<List<DuplicateFileGroup>>(emptyList()) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }
    var bannerText by remember { mutableStateOf<String?>(null) }
    var showCleanConfirmDialog by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }

    BackHandler { onBack() }

    fun applySmartSelect(targetGroups: List<DuplicateFileGroup>, strategy: DupKeepStrategy): Set<String> {
        return targetGroups.flatMap { g ->
            val files = g.files
            if (files.size <= 1) return@flatMap emptyList()
            val keeper = when (strategy) {
                DupKeepStrategy.KEEP_OLDEST -> files.minByOrNull { it.lastModified } ?: files.first()
                DupKeepStrategy.KEEP_NEWEST -> files.maxByOrNull { it.lastModified } ?: files.last()
                DupKeepStrategy.KEEP_CAMERA_FIRST -> {
                    files.firstOrNull {
                        val lower = it.path.lowercase(Locale.US)
                        lower.contains("/dcim/camera") || lower.contains("/pictures/")
                    } ?: files.minByOrNull { it.lastModified } ?: files.first()
                }
            }
            files.filter { it.path != keeper.path }.map { it.path }
        }.toSet()
    }

    LaunchedEffect(scopeFilter, minSizeKb, reloadTick) {
        isScanning = true
        examinedCount = 0
        scanPhaseText = "正在扫描目录建立大小指纹索引..."
        val found = organizer.findDuplicateFileGroups(
            rootDir = Environment.getExternalStorageDirectory(),
            minSizeBytes = minSizeKb * 1024L,
            allowedCategories = scopeFilter.cats,
            onProgress = { phase, examined, _ ->
                scanPhaseText = phase
                examinedCount = examined
            }
        )
        groups = found
        selectedPaths = applySmartSelect(found, keepStrategy)
        isScanning = false
    }

    val totalDuplicateBytes = remember(groups) {
        groups.sumOf { it.reclaimableBytes }
    }
    val selectedReclaimableBytes = remember(groups, selectedPaths) {
        groups.flatMap { it.files }
            .filter { it.path in selectedPaths }
            .sumOf { it.sizeBytes }
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GmyColors.AmoledBlack)
                    .statusBarsPadding()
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SHA-256 重复文件扫描", color = GmyColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (isScanning) scanPhaseText
                            else "共 ${groups.size} 组重复 · 可释放 ${formatReadableBytes(totalDuplicateBytes)}",
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { reloadTick++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "重新扫描", tint = GmyColors.ElectricBlue)
                    }
                    TextButton(
                        onClick = {
                            val allCopies = applySmartSelect(groups, keepStrategy)
                            selectedPaths = if (selectedPaths == allCopies && selectedPaths.isNotEmpty()) emptySet() else allCopies
                        }
                    ) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = GmyColors.AmberGold, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("智能勾选", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                // 范围过滤 + 最小文件体积门槛 + 保留策略栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DupScopeFilter.entries.forEach { sf ->
                        val active = scopeFilter == sf
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) GmyColors.ElectricBlue else GmyColors.SurfaceElevated,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isScanning) { scopeFilter = sf }
                        ) {
                            Text(
                                text = sf.label,
                                color = if (active) Color.White else GmyColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    listOf(10 to "≥10KB", 64 to "≥64KB", 1024 to "≥1MB", 10240 to "≥10MB").forEach { (kb, label) ->
                        val active = minSizeKb == kb
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) GmyColors.AmberGold else GmyColors.SurfaceElevated,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isScanning) { minSizeKb = kb }
                        ) {
                            Text(
                                text = label,
                                color = if (active) Color.Black else GmyColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // 智能保留策略条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("保留策略:", color = GmyColors.TextSecondary, fontSize = 11.sp)
                    DupKeepStrategy.entries.forEach { st ->
                        val active = keepStrategy == st
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) GmyColors.EmeraldGreen.copy(alpha = 0.18f) else Color.Transparent,
                            border = BorderStroke(
                                0.8.dp,
                                if (active) GmyColors.EmeraldGreen else GmyColors.DividerSubtle
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    keepStrategy = st
                                    selectedPaths = applySmartSelect(groups, st)
                                }
                        ) {
                            Text(
                                text = st.label,
                                color = if (active) GmyColors.EmeraldGreen else GmyColors.TextSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = GmyColors.SurfaceElevated,
                border = BorderStroke(0.6.dp, GmyColors.DividerSubtle),
                tonalElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "已选 ${selectedPaths.size} 个冗余副本",
                            color = GmyColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${keepStrategy.label} · 可释放 ${formatReadableBytes(selectedReclaimableBytes)}",
                            color = GmyColors.AmberGold,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        enabled = selectedPaths.isNotEmpty() && !isScanning,
                        onClick = { showCleanConfirmDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("清理副本", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 20.dp)
        ) {
            bannerText?.let { msg ->
                item {
                    Surface(
                        color = GmyColors.SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { bannerText = null }
                    ) {
                        Text(msg, color = GmyColors.AmberGold, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                    }
                }
            }

            if (isScanning) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = GmyColors.SurfaceDark
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(color = GmyColors.AmberGold)
                            Column {
                                Text("正在执行三级 SHA-256 极速查重...", color = GmyColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(3.dp))
                                Text("$scanPhaseText (已检验 $examinedCount 项)", color = GmyColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            } else if (groups.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = GmyColors.SurfaceDark
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = GmyColors.EmeraldGreen, modifier = Modifier.size(44.dp))
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("当前条件下未发现重复文件", color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("所有 ≥${minSizeKb}KB 文件均具备唯一 SHA-256 内容指纹", color = GmyColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                items(groups, key = { it.sha256 }) { group ->
                    val sdf = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA) }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = GmyColors.SurfaceDark,
                        border = BorderStroke(0.6.dp, GmyColors.DividerSubtle)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "指纹 ${group.sha256.take(10)}... · ${group.files.size} 份完全一致",
                                    color = GmyColors.AmberGold,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "单份 ${formatReadableBytes(group.singleFileSizeBytes)}",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }

                            group.files.forEachIndexed { idx, fileItem ->
                                val checked = fileItem.path in selectedPaths
                                val isKeep = !checked
                                val ext = fileItem.extension.ifBlank { File(fileItem.path).extension }.lowercase(Locale.US)
                                val isImg = ext in StorageCategory.IMAGE.extensions

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (checked) GmyColors.AmberGoldDim else GmyColors.SurfaceElevated.copy(alpha = 0.65f))
                                        .clickable {
                                            selectedPaths = if (checked) selectedPaths - fileItem.path else selectedPaths + fileItem.path
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (isImg) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(File(fileItem.path))
                                                .size(96, 96)
                                                .build(),
                                            contentDescription = fileItem.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(GmyColors.SurfaceCard)
                                        )
                                    } else {
                                        DocumentFormatBadge(extension = ext, modifier = Modifier.size(36.dp))
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = if (isKeep) GmyColors.EmeraldGreen.copy(alpha = 0.18f) else GmyColors.CoralRed.copy(alpha = 0.18f)
                                            ) {
                                                Text(
                                                    text = if (isKeep) "保留原件" else "清理副本 #${idx + 1}",
                                                    color = if (isKeep) GmyColors.EmeraldGreen else GmyColors.CoralRed,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                            Text(
                                                text = fileItem.name,
                                                color = GmyColors.TextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "${sdf.format(Date(fileItem.lastModified))} · ${fileItem.path.replace("/storage/emulated/0", "手机存储")}",
                                            color = GmyColors.TextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onOpenFile(fileItem) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Visibility, contentDescription = "预览", tint = GmyColors.TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = {
                                            selectedPaths = if (checked) selectedPaths - fileItem.path else selectedPaths + fileItem.path
                                        },
                                        colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, checkmarkColor = Color.Black)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCleanConfirmDialog && selectedPaths.isNotEmpty()) {
        fun performClean(permanentDelete: Boolean) {
            val toDelete = selectedPaths.toList()
            showCleanConfirmDialog = false
            scope.launch {
                var cleaned = 0
                var freed = 0L
                val removedPaths = mutableListOf<String>()
                withContext(Dispatchers.IO) {
                    val trashDir = File(Environment.getExternalStorageDirectory(), ".gmy_trash").apply { mkdirs() }
                    toDelete.forEach { p ->
                        val f = File(p)
                        val len = f.length()
                        val ok = if (permanentDelete) {
                            f.exists() && f.delete()
                        } else {
                            f.exists() && f.renameTo(File(trashDir, "${System.currentTimeMillis()}_${f.name}"))
                        }
                        if (ok) {
                            cleaned++
                            freed += len
                            removedPaths.add(p)
                        }
                    }
                }
                if (removedPaths.isNotEmpty()) {
                    MediaScannerConnection.scanFile(context, removedPaths.toTypedArray(), null, null)
                }
                groups = groups.mapNotNull { g ->
                    val remain = g.files.filterNot { it.path in removedPaths }
                    if (remain.size > 1) g.copy(files = remain) else null
                }
                selectedPaths = applySmartSelect(groups, keepStrategy)
                bannerText = if (permanentDelete) {
                    "彻底清理完成：删除 $cleaned 个重复副本，释放 ${formatReadableBytes(freed)}"
                } else {
                    "已将 $cleaned 个重复副本移入「最近删除」，腾出 ${formatReadableBytes(freed)}"
                }
            }
        }

        AlertDialog(
            onDismissRequest = { showCleanConfirmDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("确认清理 ${selectedPaths.size} 个重复文件", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "预计释放 ${formatReadableBytes(selectedReclaimableBytes)}。\n建议优先移入「最近删除」，确认无需恢复后再彻底清理。",
                    color = GmyColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { performClean(permanentDelete = false) },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("移入回收站", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showCleanConfirmDialog = false }) {
                        Text("取消", color = GmyColors.TextSecondary)
                    }
                    TextButton(onClick = { performClean(permanentDelete = true) }) {
                        Text("彻底删除", color = GmyColors.DangerRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        )
    }
}
