package com.gmy.exploremanager.feature.storage

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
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
 * 步骤 18 (Prompt 18) 完整实现：微信与 QQ 专项深度清理可视化面板 (AppCacheCleanerScreen.kt)
 *
 * 核心能力：
 * 1. 定点穿透扫描微信（`Tencent/MicroMsg/Download`、`Pictures/WeiXin`、`Android/media/com.tencent.mm`）与
 *    QQ（`Tencent/QQfile_recv`、`Android/media/com.tencent.mobileqq`）接收的群文件、朋友圈视频缓存、过期表情包与冗余缩略图；
 * 2. 按时间分档展示：「全部」、「一个月前」、「三个月前」、「半年以上」；
 * 3. 支持按分类（群接收文档、朋友圈视频缓存、聊天图片与表情包、冗余缩略图）一键勾选并安全清理释放空间。
 */
enum class CacheAgeTier(val label: String, val minAgeDays: Int) {
    ALL("全部时间", 0),
    OLDER_THAN_1_MONTH("一个月前 (>30天)", 30),
    OLDER_THAN_3_MONTHS("三个月前 (>90天)", 90),
    OLDER_THAN_6_MONTHS("半年以上 (>180天)", 180)
}

enum class SocialCacheType(val title: String, val safeTip: String, val badgeColor: Color) {
    GROUP_DOCS("群接收文档与安装包", "微信/QQ 群内接收的 PDF、Word、ZIP 与 APK", Color(0xFFF59E0B)),
    MOMENTS_VIDEO("朋友圈与短视频缓存", "浏览朋友圈与群视频产生的临时 MP4 缓存", Color(0xFF3186FF)),
    STICKER_THUMB("过期表情包与缩略图", "聊天列表生成的 .thumbnails 与缓存小图（可安全清理）", Color(0xFF22C55E)),
    CHAT_IMAGES("微信/QQ 保存的图片", "保存在本地相册的聊天图片", Color(0xFF8B5CF6))
}

data class ScannedSocialCacheItem(
    val fileItem: FileItem,
    val appSource: String, // "微信" or "QQ"
    val cacheType: SocialCacheType,
    val ageDays: Int
)

@Composable
fun AppCacheCleanerScreen(
    onBack: () -> Unit,
    onOpenFile: (FileItem) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var isScanning by remember { mutableStateOf(true) }
    var allItems by remember { mutableStateOf<List<ScannedSocialCacheItem>>(emptyList()) }
    var selectedTier by remember { mutableStateOf(CacheAgeTier.ALL) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        isScanning = true
        val scanned = withContext(Dispatchers.IO) {
            scanWeChatAndQqCacheFiles()
        }
        allItems = scanned
        // 默认自动勾选所有“过期表情包与缩略图”及“半年以上”的缓存文件
        selectedPaths = scanned
            .filter { it.cacheType == SocialCacheType.STICKER_THUMB || it.ageDays >= 180 }
            .map { it.fileItem.path }
            .toSet()
        isScanning = false
    }

    val filteredItems = remember(allItems, selectedTier) {
        allItems.filter { it.ageDays >= selectedTier.minAgeDays }
    }

    val groupedByType = remember(filteredItems) {
        filteredItems.groupBy { it.cacheType }
    }

    val selectedBytes = remember(allItems, selectedPaths) {
        allItems.filter { it.fileItem.path in selectedPaths }.sumOf { it.fileItem.sizeBytes }
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        topBar = {
            Column(modifier = Modifier.background(GmyColors.AmoledBlack)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("微信与 QQ 专项深度清理", color = GmyColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "按时间分档精准清理群文件、朋友圈视频缓存与缩略图",
                            color = GmyColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    TextButton(
                        onClick = {
                            selectedPaths = if (selectedPaths.size == filteredItems.size) {
                                emptySet()
                            } else {
                                filteredItems.map { it.fileItem.path }.toSet()
                            }
                        }
                    ) {
                        Text(
                            text = if (selectedPaths.size == filteredItems.size && filteredItems.isNotEmpty()) "取消全选" else "全选当前",
                            color = GmyColors.AmberGold,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // 时间分档筛选条：全部 | 一个月前 | 三个月前 | 半年以上
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CacheAgeTier.entries.forEach { tier ->
                        val selected = selectedTier == tier
                        FilterChip(
                            selected = selected,
                            onClick = { selectedTier = tier },
                            label = {
                                Text(
                                    text = tier.label.substringBefore(' '),
                                    fontSize = 11.sp,
                                    color = if (selected) Color.Black else Color.White
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GmyColors.AmberGold,
                                containerColor = GmyColors.SurfaceDark
                            )
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = GmyColors.SurfaceElevated,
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
                    Column {
                        Text(
                            text = "已勾选 ${selectedPaths.size} 项",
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
                        enabled = selectedPaths.isNotEmpty() && !isScanning,
                        onClick = {
                            val toDelete = selectedPaths.toList()
                            scope.launch {
                                var deletedCount = 0
                                var freed = 0L
                                withContext(Dispatchers.IO) {
                                    toDelete.forEach { path ->
                                        val f = File(path)
                                        val len = f.length()
                                        if (f.exists() && f.delete()) {
                                            deletedCount++
                                            freed += len
                                        }
                                    }
                                }
                                allItems = allItems.filterNot { it.fileItem.path in selectedPaths }
                                selectedPaths = emptySet()
                                statusBanner = "专清完成：已安全删除 $deletedCount 个缓存文件，释放 ${formatReadableBytes(freed)}"
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("一键安全清理", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            statusBanner?.let { msg ->
                item {
                    Surface(
                        color = GmyColors.SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { statusBanner = null }
                    ) {
                        Text(
                            text = msg,
                            color = GmyColors.AmberGold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(14.dp)
                        )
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
                            Text("正在深度扫描微信与 QQ 接收目录及缓存分档...", color = GmyColors.TextPrimary, fontSize = 14.sp)
                        }
                    }
                }
            } else if (filteredItems.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = GmyColors.SurfaceDark
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = GmyColors.EmeraldGreen, modifier = Modifier.size(42.dp))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("当前时间分档 (${selectedTier.label}) 下无冗余微信/QQ缓存", color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("你的微信与 QQ 存储空间非常干净！", color = GmyColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                SocialCacheType.entries.forEach { cacheType ->
                    val typeList = groupedByType[cacheType].orEmpty()
                    if (typeList.isNotEmpty()) {
                        item(key = "header_${cacheType.name}") {
                            val typeBytes = typeList.sumOf { it.fileItem.sizeBytes }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = GmyColors.SurfaceDark
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${cacheType.title} (${typeList.size}项 · ${formatReadableBytes(typeBytes)})",
                                            color = cacheType.badgeColor,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(cacheType.safeTip, color = GmyColors.TextSecondary, fontSize = 11.sp)
                                    }
                                    TextButton(
                                        onClick = {
                                            val paths = typeList.map { it.fileItem.path }.toSet()
                                            val allIn = paths.all { it in selectedPaths }
                                            selectedPaths = if (allIn) selectedPaths - paths else selectedPaths + paths
                                        }
                                    ) {
                                        Text("全选此类", color = GmyColors.AmberGold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        items(typeList.take(40), key = { it.fileItem.path }) { entry ->
                            val checked = entry.fileItem.path in selectedPaths
                            val sdf = remember { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (checked) GmyColors.AmberGoldDim else GmyColors.SurfaceDark.copy(alpha = 0.5f))
                                    .clickable {
                                        selectedPaths = if (checked) selectedPaths - entry.fileItem.path else selectedPaths + entry.fileItem.path
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "[${entry.appSource}]",
                                            color = if (entry.appSource == "微信") Color(0xFF22C55E) else Color(0xFF38BDF8),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = entry.fileItem.name,
                                            color = GmyColors.TextPrimary,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = "${formatReadableBytes(entry.fileItem.sizeBytes)} · ${sdf.format(Date(entry.fileItem.lastModified))} (${entry.ageDays}天前)",
                                        color = GmyColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onOpenFile(entry.fileItem) }) {
                                        Icon(Icons.Default.Visibility, contentDescription = "预览", tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = {
                                            selectedPaths = if (checked) selectedPaths - entry.fileItem.path else selectedPaths + entry.fileItem.path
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
}

private fun scanWeChatAndQqCacheFiles(
    rootDir: File = Environment.getExternalStorageDirectory()
): List<ScannedSocialCacheItem> {
    val now = System.currentTimeMillis()
    val dayMs = 24L * 3600 * 1000L
    val list = mutableListOf<ScannedSocialCacheItem>()

    val candidateDirs = listOf(
        File(rootDir, "Download/WeiXin") to "微信",
        File(rootDir, "Pictures/WeiXin") to "微信",
        File(rootDir, "DCIM/WeiXin") to "微信",
        File(rootDir, "tencent/MicroMsg/Download") to "微信",
        File(rootDir, "Android/media/com.tencent.mm") to "微信",
        File(rootDir, "Tencent/QQfile_recv") to "QQ",
        File(rootDir, "Pictures/QQ") to "QQ",
        File(rootDir, "Android/media/com.tencent.mobileqq") to "QQ",
        File(rootDir, "DCIM/.thumbnails") to "微信"
    )

    fun walkDir(dir: File, appSource: String, depth: Int = 0) {
        if (!dir.exists() || depth > 5) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.isDirectory) {
                walkDir(f, appSource, depth + 1)
            } else {
                val ext = f.extension.lowercase()
                val pathLower = f.absolutePath.lowercase()
                val ageDays = ((now - f.lastModified()).coerceAtLeast(0L) / dayMs).toInt()
                val cType = when {
                    pathLower.contains("thumb") || pathLower.contains("emoji") || pathLower.contains("sticker") ->
                        SocialCacheType.STICKER_THUMB
                    ext in setOf("mp4", "mov", "flv", "mkv") ->
                        SocialCacheType.MOMENTS_VIDEO
                    ext in setOf("jpg", "jpeg", "png", "webp", "gif") ->
                        SocialCacheType.CHAT_IMAGES
                    else ->
                        SocialCacheType.GROUP_DOCS
                }
                list.add(
                    ScannedSocialCacheItem(
                        fileItem = FileItem(
                            path = f.absolutePath,
                            name = f.name,
                            isDirectory = false,
                            sizeBytes = f.length(),
                            lastModified = f.lastModified(),
                            extension = ext,
                            category = StorageCategory.APP_CACHE
                        ),
                        appSource = appSource,
                        cacheType = cType,
                        ageDays = ageDays
                    )
                )
            }
        }
    }

    candidateDirs.forEach { (dir, src) -> walkDir(dir, src) }
    return list.sortedByDescending { it.fileItem.sizeBytes }
}
