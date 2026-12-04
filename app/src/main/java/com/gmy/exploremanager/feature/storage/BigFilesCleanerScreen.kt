package com.gmy.exploremanager.feature.storage

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.ui.DocumentFormatBadge
import com.gmy.exploremanager.ui.formatReadableBytes
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private enum class BigFileFilterType(val label: String) {
    ALL("全部"),
    VIDEO("视频"),
    ARCHIVE("压缩包"),
    DOCUMENT("文档/PDF"),
    APK("安装包"),
    OTHER("其他")
}

/**
 * 独立全屏「大文件清理」页面：
 * - 并发高速列出手机全盘所有超大体积文件，由用户自主勾选删除；
 * - 所有文件格式（PDF / ZIP / RAR / 7Z / APK / MP4 / DOCX 等）统一使用 `DocumentFormatBadge` 清晰图标展示。
 */
@Composable
fun BigFilesCleanerScreen(
    onBack: () -> Unit,
    onOpenFile: (FileItem) -> Unit = {},
    onFilesDeleted: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var minMb by remember { mutableIntStateOf(50) }
    var filterType by remember { mutableStateOf(BigFileFilterType.ALL) }
    var isScanning by remember { mutableStateOf(true) }
    var bigFiles by remember { mutableStateOf<List<CleanerFoundItem>>(emptyList()) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }

    BackHandler { onBack() }

    LaunchedEffect(minMb, reloadTick) {
        isScanning = true
        bigFiles = SdMaidCleanerEngine.scanBigFiles(minBytes = minMb * 1024L * 1024L)
        selectedIds = emptySet()
        isScanning = false
    }

    val filteredFiles = remember(bigFiles, filterType) {
        if (filterType == BigFileFilterType.ALL) bigFiles
        else bigFiles.filter { item ->
            val ext = File(item.path).extension.lowercase(Locale.US)
            when (filterType) {
                BigFileFilterType.VIDEO -> ext in StorageCategory.VIDEO.extensions
                BigFileFilterType.ARCHIVE -> ext in StorageCategory.ARCHIVE.extensions
                BigFileFilterType.DOCUMENT -> ext in StorageCategory.DOCUMENT.extensions
                BigFileFilterType.APK -> ext in StorageCategory.APK.extensions
                BigFileFilterType.OTHER -> ext !in StorageCategory.VIDEO.extensions &&
                    ext !in StorageCategory.ARCHIVE.extensions &&
                    ext !in StorageCategory.DOCUMENT.extensions &&
                    ext !in StorageCategory.APK.extensions
                BigFileFilterType.ALL -> true
            }
        }
    }

    val selectedItems = remember(filteredFiles, selectedIds) {
        filteredFiles.filter { it.id in selectedIds }
    }
    val selectedBytes = remember(selectedItems) {
        selectedItems.sumOf { it.sizeBytes }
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
                        Text("大文件清理", color = GmyColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (isScanning) "正在并发扫描全盘大文件..." else "共发现 ${filteredFiles.size} 个 ≥${minMb}MB 文件",
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = { reloadTick++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "重新扫描", tint = GmyColors.ElectricBlue)
                    }
                    TextButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == filteredFiles.size && filteredFiles.isNotEmpty()) {
                                emptySet()
                            } else {
                                filteredFiles.map { it.id }.toSet()
                            }
                        }
                    ) {
                        Text(
                            text = if (selectedIds.size == filteredFiles.size && filteredFiles.isNotEmpty()) "全不选" else "全选",
                            color = GmyColors.AmberGold,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // 体积门槛选择：10MB / 50MB / 100MB / 500MB
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(10, 50, 100, 500).forEach { mb ->
                        val active = minMb == mb
                        FilterChip(
                            selected = active,
                            onClick = { minMb = mb },
                            label = {
                                Text("≥ ${mb}MB", fontSize = 12.sp, color = if (active) Color.Black else GmyColors.TextPrimary)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GmyColors.AmberGold,
                                containerColor = GmyColors.SurfaceElevated
                            )
                        )
                    }
                }

                // 文件格式过滤条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BigFileFilterType.entries.forEach { ft ->
                        val active = filterType == ft
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) GmyColors.ElectricBlue else GmyColors.SurfaceElevated,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { filterType = ft }
                        ) {
                            Text(
                                text = ft.label,
                                color = if (active) Color.White else GmyColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(color = GmyColors.SurfaceElevated, tonalElevation = 8.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "已挑选 ${selectedItems.size} 个文件",
                            color = GmyColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "预计释放 ${formatReadableBytes(selectedBytes)}",
                            color = GmyColors.AmberGold,
                            fontSize = 12.sp
                        )
                    }
                    Button(
                        enabled = selectedItems.isNotEmpty() && !isScanning,
                        onClick = {
                            scope.launch {
                                val summary = SdMaidCleanerEngine.executeCleanSelected(context, selectedItems)
                                bigFiles = bigFiles.filterNot { it.id in selectedIds }
                                selectedIds = emptySet()
                                statusMsg = "已彻底删除 ${summary.deletedCount} 个大文件，释放 ${formatReadableBytes(summary.freedBytes)}"
                                onFilesDeleted()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GmyColors.DangerRed),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("彻底删除", color = Color.White, fontWeight = FontWeight.Bold)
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
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            statusMsg?.let { msg ->
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = GmyColors.SurfaceElevated,
                        modifier = Modifier.fillMaxWidth().clickable { statusMsg = null }
                    ) {
                        Text(msg, color = GmyColors.AmberGold, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                    }
                }
            }

            if (isScanning) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = GmyColors.AmberGold)
                    }
                }
            } else if (filteredFiles.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = GmyColors.EmeraldGreen, modifier = Modifier.size(44.dp))
                        Text("当前条件下暂无大于 ${minMb}MB 的大文件", color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                items(filteredFiles, key = { it.id }) { item ->
                    val checked = item.id in selectedIds
                    val f = remember(item.path) { File(item.path) }
                    val ext = remember(item.path) { f.extension.lowercase(Locale.US) }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (checked) GmyColors.AmberGoldDim else GmyColors.SurfaceDark)
                            .clickable {
                                onOpenFile(
                                    FileItem(
                                        path = item.path,
                                        name = item.name,
                                        isDirectory = false,
                                        sizeBytes = item.sizeBytes,
                                        lastModified = f.lastModified(),
                                        extension = ext,
                                        category = StorageCategory.classify(f)
                                    )
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 统一使用与 PDF / ZIP 完全一致的清晰文件格式图标组件 DocumentFormatBadge！
                        DocumentFormatBadge(
                            extension = ext,
                            modifier = Modifier.size(40.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                color = GmyColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${formatReadableBytes(item.sizeBytes)} · ${item.path}",
                                color = GmyColors.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { c ->
                                selectedIds = if (c) selectedIds + item.id else selectedIds - item.id
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = GmyColors.AmberGold,
                                checkmarkColor = Color.Black
                            )
                        )
                    }
                }
            }
        }
    }
}
