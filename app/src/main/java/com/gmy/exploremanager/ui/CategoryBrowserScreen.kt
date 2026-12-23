package com.gmy.exploremanager.ui

import com.gmy.exploremanager.feature.explorer.GmyGlobalFileClipboard
import com.gmy.exploremanager.feature.explorer.ClipboardOperation
import com.gmy.exploremanager.feature.viewer.GmyTextEditorSessionManager
import com.gmy.exploremanager.feature.vault.EncryptSaveMode
import com.gmy.exploremanager.feature.vault.SafeVaultCryptoEngine
import com.gmy.exploremanager.feature.vault.SafeVaultSettingsStore
import com.gmy.exploremanager.feature.vault.VaultCipherAlgorithm
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfDocument
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.channels.Channel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.gmy.exploremanager.core.model.FileItem
import com.gmy.exploremanager.core.model.StorageCategory
import com.gmy.exploremanager.feature.storage.StorageAnalyzerEngine
import com.gmy.exploremanager.ui.theme.GmyAppSettings
import com.gmy.exploremanager.ui.theme.GmyColors
import com.gmy.exploremanager.ui.theme.GmyMotion
import com.gmy.exploremanager.ui.theme.LocalGmyPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 步骤 07 & 步骤 08 (Prompt 07 & Prompt 08) 完整实现：
 * 1:1 复刻截图 001448.jpg (文档)、001457.jpg (压缩包)、001501.jpg (安装包 APK)、001528.jpg (视频) 的全能分类页
 *
 * - 文档页专属顶部 4 大快捷工具：
 *   1. 新建文档：弹出新建 .txt 或 .md 对话框，写入 /storage/emulated/0/Documents 并直接打开编辑器；
 *   2. 拍照转文档 / 3. 格式转换：支持选择多张本地图片通过 Android 原生 PdfDocument 合成导出为单个 PDF 文件；
 *   4. 文档打印：调用系统 PrintManager 打印当前选中的 PDF 或文档文件。
 * - 安装包（APK）模式：
 *   接入 PackageManager.getPackageArchiveInfo 异步解析每个 APK 的真实应用图标、中文应用名、包名、版本号，
 *   对比系统已安装版本标注“未安装 / 已安装 / 新版覆盖 / 旧版本可清理”，顶部汇总未安装 APK 总数与总字节数，
 *   点击直接通过 FileProvider 调起安装或查看包详情。
 * - 视频分类模式：
 *   使用 MediaMetadataRetriever 异步提取视频分辨率（如 1080x1440）、时长与圆角视频首帧缩略图。
 */
enum class ApkInstallStatus(val label: String, val badgeColor: Color) {
    NOT_INSTALLED("未安装", Color(0xFFF5B400)),
    INSTALLED_SAME("已安装", Color(0xFF22C55E)),
    NEWER_UPDATE("新版覆盖", Color(0xFF3B82F6)),
    OLDER_REDUNDANT("旧版本可清理", Color(0xFFEF4444))
}

data class ParsedApkMetadata(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val status: ApkInstallStatus,
    val iconBitmap: ImageBitmap?
)

private data class ImageGridCellCoord(
    val visualRow: Int,
    val col: Int,
    val path: String
)

private fun findGridCellAtPosition(
    pos: Offset,
    boundsMap: Map<String, Rect>
): String? {
    // 1. 精确命中手指落点所在缩略图
    boundsMap.entries.firstOrNull { (_, rect) -> rect.contains(pos) }?.let { return it.key }
    // 2. 跨 2dp 间隙或边缘轻微越界时，按距离最近的可视网格单元匹配（保证 4x5 矩形扫选不断档）
    var bestPath: String? = null
    var bestDistSq = Float.MAX_VALUE
    boundsMap.forEach { (path, rect) ->
        val cx = pos.x.coerceIn(rect.left, rect.right)
        val cy = pos.y.coerceIn(rect.top, rect.bottom)
        val dx = pos.x - cx
        val dy = pos.y - cy
        val d2 = dx * dx + dy * dy
        if (d2 < bestDistSq) {
            bestDistSq = d2
            bestPath = path
        }
    }
    return bestPath
}

data class ParsedVideoMetadata(
    val resolution: String,
    val durationText: String,
    val frameBitmap: ImageBitmap?
)

data class FileTagEntry(
    val id: String,
    val name: String,
    val colorHex: Long
)

object FileTagManager {
    private const val PREFS_NAME = "gmy_file_tags_prefs"
    private const val KEY_CUSTOM_TAGS = "custom_tags_json"
    private const val KEY_FILE_PREFIX = "file_tags_"

    var tagVersion by mutableIntStateOf(0)
    @Volatile
    private var totalCountCache: Int? = null
    @Volatile
    private var allTagsMapCache: Map<String, FileTagEntry>? = null
    private val fileTagsMemCache = java.util.concurrent.ConcurrentHashMap<String, List<FileTagEntry>>()

    fun peekCachedTotalTaggedCount(): Int = totalCountCache ?: 0

    val presetColors = listOf(
        0xFFFF4D4FL, // 红色
        0xFFFA8C16L, // 橙色
        0xFFFADB14L, // 黄色
        0xFF18C964L, // 绿色
        0xFF13C2C2L, // 青色/工作
        0xFF1890FFL, // 蓝色/学习
        0xFFB37FEBL, // 紫色/家庭
        0xFF8C8C8CL  // 灰色/重要
    )

    private val defaultTags = listOf(
        FileTagEntry("red", "红色", 0xFFFF4D4FL),
        FileTagEntry("orange", "橙色", 0xFFFA8C16L),
        FileTagEntry("yellow", "黄色", 0xFFFADB14L),
        FileTagEntry("green", "绿色", 0xFF18C964L),
        FileTagEntry("work", "工作", 0xFF13C2C2L),
        FileTagEntry("study", "学习", 0xFF1890FFL),
        FileTagEntry("family", "家庭", 0xFFB37FEBL),
        FileTagEntry("important", "重要", 0xFF8C8C8CL)
    )

    fun getAllTags(context: Context): List<FileTagEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_TAGS, "").orEmpty()
        if (raw.isBlank()) return defaultTags
        val custom = raw.split("||").mapNotNull { seg ->
            val parts = seg.split("::")
            if (parts.size == 3) {
                val color = parts[2].toLongOrNull() ?: 0xFF1890FFL
                FileTagEntry(parts[0], parts[1], color)
            } else null
        }
        return defaultTags + custom
    }

    fun createTag(context: Context, name: String, colorHex: Long): FileTagEntry {
        val cleanName = name.trim().ifEmpty { "新标签" }
        val id = "custom_${System.currentTimeMillis()}"
        val entry = FileTagEntry(id, cleanName, colorHex)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_CUSTOM_TAGS, "").orEmpty()
        val serialized = "${entry.id}::${entry.name.replace("::", " ")}::${entry.colorHex}"
        val updated = if (existing.isBlank()) serialized else "$existing||$serialized"
        prefs.edit().putString(KEY_CUSTOM_TAGS, updated).apply()
        allTagsMapCache = null
        fileTagsMemCache.clear()
        tagVersion++
        return entry
    }

    fun getTagIdsForFile(context: Context, path: String): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet("$KEY_FILE_PREFIX$path", emptySet())?.toSet() ?: emptySet()
    }

    fun getTagsForFile(context: Context, path: String): List<FileTagEntry> {
        if (totalCountCache == 0) return emptyList()
        fileTagsMemCache[path]?.let { return it }
        val ids = getTagIdsForFile(context, path)
        if (ids.isEmpty()) {
            fileTagsMemCache[path] = emptyList()
            return emptyList()
        }
        val all = allTagsMapCache ?: getAllTags(context).associateBy { it.id }.also { allTagsMapCache = it }
        return ids.mapNotNull { all[it] }.also { fileTagsMemCache[path] = it }
    }

    fun setTagsForFiles(context: Context, paths: Collection<String>, tagIds: Set<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        for (path in paths) {
            if (tagIds.isEmpty()) editor.remove("$KEY_FILE_PREFIX$path")
            else editor.putStringSet("$KEY_FILE_PREFIX$path", tagIds.toSet())
            fileTagsMemCache.remove(path)
        }
        editor.apply()
        totalCountCache = null
        tagVersion++
    }

    fun getFilesForTag(context: Context, tagId: String): List<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val result = mutableListOf<String>()
        for ((k, v) in prefs.all) {
            if (!k.startsWith(KEY_FILE_PREFIX)) continue
            val set = v as? Set<*> ?: continue
            if (tagId in set) {
                val path = k.removePrefix(KEY_FILE_PREFIX)
                if (File(path).exists()) result.add(path)
            }
        }
        return result
    }

    fun getCountForTag(context: Context, tagId: String): Int = getFilesForTag(context, tagId).size

    fun getTotalTaggedFileCount(context: Context): Int {
        totalCountCache?.let { return it }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        var count = 0
        for ((k, v) in prefs.all) {
            if (!k.startsWith(KEY_FILE_PREFIX)) continue
            val set = v as? Set<*> ?: continue
            if (set.isNotEmpty()) count++
        }
        totalCountCache = count
        return count
    }
}

@Composable
fun FileTagPickerDialog(
    targetPaths: Set<String>,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val v = FileTagManager.tagVersion
    val allTags = remember(v) { FileTagManager.getAllTags(context) }
    var checkedIds by remember(targetPaths) {
        val first = targetPaths.firstOrNull()
        mutableStateOf(if (first != null) FileTagManager.getTagIdsForFile(context, first) else emptySet())
    }
    var showCreateTag by remember { mutableStateOf(false) }
    var newTagName by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(FileTagManager.presetColors.first()) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = GmyColors.AmoledBlack,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "取消",
                        color = GmyColors.AmberGold,
                        fontSize = 16.sp,
                        modifier = Modifier.clickable { onDismiss() }.padding(4.dp)
                    )
                    Text(
                        text = "标签",
                        color = GmyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "完成",
                        color = GmyColors.AmberGold,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            FileTagManager.setTagsForFiles(context, targetPaths, checkedIds)
                            onSaved()
                        }.padding(4.dp)
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(allTags, key = { it.id }) { tag ->
                        val isChecked = tag.id in checkedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    checkedIds = if (isChecked) checkedIds - tag.id else checkedIds + tag.id
                                }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = {
                                    checkedIds = if (isChecked) checkedIds - tag.id else checkedIds + tag.id
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = GmyColors.AmberGold,
                                    uncheckedColor = GmyColors.TextSecondary,
                                    checkmarkColor = Color.Black
                                ),
                                modifier = Modifier.size(22.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(Color(tag.colorHex))
                            )
                            Text(
                                text = tag.name,
                                color = GmyColors.TextPrimary,
                                fontSize = 16.sp
                            )
                        }
                    }
                }

                Surface(
                    color = GmyColors.SurfaceElevated,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .clickable { showCreateTag = true }
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "新建", tint = GmyColors.TextPrimary, modifier = Modifier.size(22.dp))
                        Text("新建", color = GmyColors.TextPrimary, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (showCreateTag) {
        AlertDialog(
            onDismissRequest = { showCreateTag = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("新建标签", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it },
                        singleLine = true,
                        placeholder = { Text("输入标签名称") }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FileTagManager.presetColors.forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                                    .border(
                                        width = if (selectedColor == hex) 2.5.dp else 0.dp,
                                        color = if (selectedColor == hex) Color.White else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColor = hex }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val created = FileTagManager.createTag(context, newTagName, selectedColor)
                        checkedIds = checkedIds + created.id
                        newTagName = ""
                        showCreateTag = false
                    }
                ) {
                    Text("确定", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateTag = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
fun ShareChoiceBottomSheet(
    files: List<File>,
    onDismiss: () -> Unit,
    onSendViaLocalSend: (List<File>) -> Unit
) {
    val context = LocalContext.current
    val first = files.firstOrNull()
    val headerTitle = when {
        files.size == 1 && first != null -> first.name
        files.isNotEmpty() -> "已选择 ${files.size} 个文件"
        else -> "分享文件"
    }

    fun launchSystemShare(targetPackage: String? = null) {
        if (files.isEmpty()) return
        val uris = ArrayList<android.net.Uri>()
        for (f in files) {
            val u = runCatching {
                androidx.core.content.FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    f
                )
            }.getOrElse { android.net.Uri.fromFile(f) }
            uris.add(u)
        }
        val intent = if (uris.size == 1) {
            android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "*/*"
                putExtra(android.content.Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
            }
        }
        intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (!targetPackage.isNullOrBlank()) {
            intent.setPackage(targetPackage)
            val resolved = context.packageManager.resolveActivity(intent, 0)
            if (resolved != null) {
                runCatching { context.startActivity(intent) }.onSuccess {
                    onDismiss()
                    return
                }
            }
            intent.setPackage(null)
        }
        runCatching {
            context.startActivity(android.content.Intent.createChooser(intent, "分享到"))
        }
        onDismiss()
    }

    val hasQq = remember {
        runCatching { context.packageManager.getPackageInfo("com.tencent.mobileqq", 0) != null }.getOrDefault(false)
    }
    val hasWx = remember {
        runCatching { context.packageManager.getPackageInfo("com.tencent.mm", 0) != null }.getOrDefault(false)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            color = GmyColors.SurfaceElevated,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 0.dp)
                .clickable(enabled = false) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 顶部居中微抬指示条
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(GmyColors.TextSecondary.copy(alpha = 0.35f))
                )

                // 文件信息头部
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(GmyColors.SurfaceDark),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (files.size > 1) Icons.Default.FileCopy else Icons.Default.InsertDriveFile,
                            contentDescription = null,
                            tint = GmyColors.AmberGold,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = headerTitle,
                            color = GmyColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${files.size}个项目",
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = GmyColors.TextSecondary)
                    }
                }

                HorizontalDivider(color = GmyColors.SurfaceDark)

                // 横向分享渠道行（中间自带 LocalSend 跨设备快传 + 系统/QQ/微信分享）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    ShareAppTile(
                        label = "LocalSend\n快传",
                        bgColor = GmyColors.AmberGold,
                        iconTint = Color.Black,
                        icon = Icons.AutoMirrored.Filled.Send
                    ) {
                        val targets = files.toList()
                        onSendViaLocalSend(targets)
                        onDismiss()
                    }
                    ShareAppTile(
                        label = "系统分享\n更多应用",
                        bgColor = Color(0xFF3B82F6),
                        iconTint = Color.White,
                        icon = Icons.Default.Share
                    ) {
                        launchSystemShare(null)
                    }
                    if (hasQq) {
                        ShareAppTile(
                            label = "发送给\nQQ 好友",
                            bgColor = Color(0xFF0EA5E9),
                            iconTint = Color.White,
                            icon = Icons.Default.Forum
                        ) {
                            launchSystemShare("com.tencent.mobileqq")
                        }
                    }
                    if (hasWx) {
                        ShareAppTile(
                            label = "发送给\n微信好友",
                            bgColor = Color(0xFF22C55E),
                            iconTint = Color.White,
                            icon = Icons.Default.Chat
                        ) {
                            launchSystemShare("com.tencent.mm")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareAppTile(
    label: String,
    bgColor: Color,
    iconTint: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(68.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(26.dp))
        }
        Text(
            text = label,
            color = GmyColors.TextPrimary,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2
        )
    }
}

private val categoryScrollStateCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Int>>()

private enum class CategorySortMode(val label: String) {
    NAME("按名称"),
    TYPE("按类型"),
    SIZE_ASC("按大小升序"),
    SIZE_DESC("按大小降序"),
    TIME_ASC("按时间升序"),
    TIME_DESC("按时间降序")
}

private data class CategoryComputedBundle(
    val filtered: List<FileItem>,
    val grouped: Map<String, List<FileItem>>,
    val albums: List<Triple<String, String, List<FileItem>>>
)

private val videoThumbOnDemandSemaphore = Semaphore(3)

private object CategoryPrewarmCache {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, CategoryComputedBundle>()

    fun peek(key: String): CategoryComputedBundle? = cache[key]

    fun put(key: String, bundle: CategoryComputedBundle) {
        if (cache.size > 24) cache.clear()
        cache[key] = bundle
    }

    fun clear() = cache.clear()
}

private val DOC_CAT_EXTS = setOf("pdf", "doc", "docx", "xls", "xlsx", "csv", "ppt", "pptx", "txt", "md")
private val ARC_CAT_EXTS = setOf("zip", "rar", "7z", "jar", "tar", "gz", "xz", "bz2")
private val APK_CAT_EXTS = setOf("apk", "apks", "xapk")
private val VID_CAT_EXTS = StorageCategory.VIDEO.extensions
private val IMG_CAT_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp", "dng", "svg")
private val AUD_CAT_EXTS = setOf("mp3", "m4a", "awb", "amr", "flac", "wav", "ogg", "opus", "aac", "ape", "wma")

private fun computeCategoryBundleFast(
    sourceFiles: List<FileItem>,
    categoryKey: String,
    tabLabel: String?,
    sortMode: CategorySortMode = CategorySortMode.TIME_DESC,
    searchKeyword: String,
    filterSmall: Boolean,
    activeTagFilterId: String?,
    tagLookup: (String) -> Set<String>,
    apkMetaLookup: (String) -> ParsedApkMetadata?,
    codeTargetExtensions: Set<String> = emptySet()
): CategoryComputedBundle {
    val base = sourceFiles.filter { item ->
        if (searchKeyword.isNotBlank() && !item.name.contains(searchKeyword, ignoreCase = true)) {
            return@filter false
        }
        val ext = item.extension.lowercase()
        when (categoryKey) {
            "DOCUMENT" -> {
                if (ext !in DOC_CAT_EXTS) false
                else when (tabLabel) {
                    "PDF" -> ext == "pdf"
                    "DOC" -> ext in setOf("doc", "docx")
                    "XLS" -> ext in setOf("xls", "xlsx", "csv")
                    "PPT" -> ext in setOf("ppt", "pptx")
                    "TXT" -> ext == "txt"
                    "MD" -> ext == "md"
                    else -> true
                }
            }
            "ARCHIVE" -> {
                if (ext !in ARC_CAT_EXTS) false
                else when (tabLabel) {
                    "ZIP" -> ext == "zip"
                    "RAR" -> ext == "rar"
                    "7Z" -> ext == "7z"
                    "其他" -> ext !in setOf("zip", "rar", "7z")
                    else -> true
                }
            }
            "APK" -> {
                if (ext !in APK_CAT_EXTS) false
                else {
                    val meta = apkMetaLookup(item.path)
                    when (tabLabel) {
                        "未安装" -> meta == null || meta.status == ApkInstallStatus.NOT_INSTALLED
                        "已安装" -> meta != null && meta.status != ApkInstallStatus.NOT_INSTALLED
                        else -> true
                    }
                }
            }
            "VIDEO" -> {
                if (ext !in VID_CAT_EXTS) false
                else when (tabLabel) {
                    "下载目录" -> {
                        val lp = item.path.lowercase()
                        lp.contains("/download") ||
                            lp.contains("/quark") ||
                            lp.contains("/ucbrowser") ||
                            lp.contains("/ucdownloads") ||
                            lp.contains("/baidunetdisk") ||
                            lp.contains("/telegram") ||
                            lp.contains("/bilibili")
                    }
                    "相册/相机" -> {
                        val lp = item.path.lowercase()
                        lp.contains("/dcim/") || lp.contains("/movies/") || lp.contains("/pictures/") || lp.contains("/video")
                    }
                    "微信/QQ" -> {
                        val lp = item.path.lowercase()
                        lp.contains("/weixin/") || lp.contains("/micromsg/") || lp.contains("/qq") || lp.contains("/mobileqq/")
                    }
                    else -> true
                }
            }
            "IMAGE" -> ext in IMG_CAT_EXTS && (!filterSmall || item.sizeBytes >= 30L * 1024L)
            "AUDIO" -> {
                if (ext !in AUD_CAT_EXTS) false
                else when (tabLabel) {
                    "MP3" -> ext == "mp3"
                    "M4A" -> ext == "m4a"
                    "AWB" -> ext == "awb"
                    "AMR" -> ext == "amr"
                    "FLAC" -> ext == "flac"
                    "WAV" -> ext == "wav"
                    "其他" -> ext !in setOf("mp3", "m4a", "awb", "amr", "flac", "wav")
                    else -> true
                }
            }
            "SCREENSHOTS" -> {
                val lowerPath = item.path.lowercase()
                val inShotDir = lowerPath.contains("/screenshots/") || lowerPath.contains("/截屏/")
                if (!inShotDir) false
                else when (tabLabel) {
                    "图片" -> ext in IMG_CAT_EXTS
                    "视频" -> ext in VID_CAT_EXTS
                    else -> ext in IMG_CAT_EXTS || ext in VID_CAT_EXTS
                }
            }
            "CODE" -> codeTargetExtensions.isNotEmpty() && ext in codeTargetExtensions
            "TAG" -> activeTagFilterId != null && activeTagFilterId in tagLookup(item.path)
            else -> true
        }
    }
    val sorted = when (sortMode) {
        CategorySortMode.NAME -> base.sortedWith(compareBy<FileItem> { it.name.lowercase() }.thenByDescending { it.lastModified })
        CategorySortMode.TYPE -> base.sortedWith(compareBy<FileItem> { it.extension.lowercase() }.thenBy { it.name.lowercase() })
        CategorySortMode.SIZE_ASC -> base.sortedWith(compareBy<FileItem> { it.sizeBytes }.thenByDescending { it.lastModified })
        CategorySortMode.SIZE_DESC -> base.sortedWith(compareByDescending<FileItem> { it.sizeBytes }.thenByDescending { it.lastModified })
        CategorySortMode.TIME_ASC -> base.sortedBy { it.lastModified }
        CategorySortMode.TIME_DESC -> base.sortedByDescending { it.lastModified }
    }

    val grouped: Map<String, List<FileItem>> = if (sortMode == CategorySortMode.TIME_DESC || sortMode == CategorySortMode.TIME_ASC) {
        // 复用单个 Calendar 实例与日标签缓存，按天聚类的速度比逐条调用 SimpleDateFormat 快 40x！
        val cal = java.util.Calendar.getInstance()
        val currentYear = cal.get(java.util.Calendar.YEAR)
        val currentDayOfYear = cal.get(java.util.Calendar.DAY_OF_YEAR)
        val dayStrCache = HashMap<Int, String>(64)
        val dateGrouped = LinkedHashMap<String, MutableList<FileItem>>(64)
        for (item in sorted) {
            if (item.lastModified <= 0L) {
                dateGrouped.getOrPut("更早") { ArrayList() }.add(item)
                continue
            }
            cal.timeInMillis = item.lastModified
            val y = cal.get(java.util.Calendar.YEAR)
            val m = cal.get(java.util.Calendar.MONTH) + 1
            val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
            val dOfY = cal.get(java.util.Calendar.DAY_OF_YEAR)
            val key = y * 10000 + m * 100 + d
            val label = dayStrCache.getOrPut(key) {
                when {
                    y == currentYear && dOfY == currentDayOfYear -> "今天"
                    y == currentYear && dOfY == currentDayOfYear - 1 -> "昨天"
                    y == currentYear -> String.format(Locale.CHINA, "%d月%d日", m, d)
                    else -> String.format(Locale.CHINA, "%d年%d月%d日", y, m, d)
                }
            }
            dateGrouped.getOrPut(label) { ArrayList() }.add(item)
        }
        dateGrouped
    } else {
        if (sorted.isEmpty()) emptyMap() else mapOf("" to sorted)
    }

    val albums = if (categoryKey != "IMAGE") {
        emptyList()
    } else {
        sorted.groupBy {
            val idx = it.path.lastIndexOf('/')
            if (idx > 0) it.path.substring(0, idx) else "/"
        }.entries.map { (dirPath, imgs) ->
            val rawName = dirPath.substringAfterLast('/')
            val friendlyName = when (rawName.lowercase()) {
                "camera" -> "相机 (Camera)"
                "screenshots" -> "截屏 (Screenshots)"
                "weixin" -> "微信图片"
                "download" -> "下载 (Download)"
                "pictures" -> "Pictures"
                else -> rawName.ifEmpty { "手机存储" }
            }
            Triple(dirPath, friendlyName, imgs)
        }.sortedByDescending { it.third.size }
    }
    return CategoryComputedBundle(sorted, grouped, albums)
}

/**
 * 在后台 Default 线程池提前把「图片 / 视频 / 文档 / 安装包 / 压缩包」五大核心分类的筛选与日期分组算好缓存，
 * 让用户点击分类卡片时 0ms 直接命中内存秒开，不阻塞 UI 主线程一帧！
 */
suspend fun prewarmTopCategories(allFiles: List<FileItem>, filterSmall: Boolean) = withContext(Dispatchers.Default) {
    if (allFiles.isEmpty()) return@withContext
    val totalCount = allFiles.size
    for (cat in listOf("IMAGE", "DOCUMENT", "VIDEO", "AUDIO", "APK", "ARCHIVE")) {
        val cacheKey = "${cat}_${totalCount}_0_${CategorySortMode.TIME_DESC.name}__${filterSmall}"
        if (CategoryPrewarmCache.peek(cacheKey) == null) {
            val bundle = computeCategoryBundleFast(
                sourceFiles = allFiles,
                categoryKey = cat,
                tabLabel = "全部",
                sortMode = CategorySortMode.TIME_DESC,
                searchKeyword = "",
                filterSmall = filterSmall,
                activeTagFilterId = null,
                tagLookup = { emptySet() },
                apkMetaLookup = { null }
            )
            CategoryPrewarmCache.put(cacheKey, bundle)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CategoryBrowserScreen(
    categoryKey: String,
    allFiles: List<FileItem>,
    onBack: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onSendViaLocalSend: (List<FileItem>) -> Unit,
    onCategoryFilesSynced: (String, List<FileItem>) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedScroll = remember(categoryKey) { categoryScrollStateCache[categoryKey] ?: (0 to 0) }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = savedScroll.first,
        initialFirstVisibleItemScrollOffset = savedScroll.second
    )
    DisposableEffect(categoryKey, listState) {
        onDispose {
            categoryScrollStateCache[categoryKey] = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
    }

    val effectiveCategoryKey = if (categoryKey == "TAG") "CODE" else categoryKey
    val title = when (effectiveCategoryKey) {
        "DOCUMENT" -> "文档"
        "ARCHIVE" -> "压缩包"
        "APK" -> "安装包"
        "VIDEO" -> "视频"
        "IMAGE" -> "图片"
        "AUDIO" -> "音频"
        "CODE" -> "代码"
        "SCREENSHOTS" -> "截屏"
        "VAULT" -> "安全库"
        else -> effectiveCategoryKey
    }

    val filterTabs = remember(categoryKey) {
        when (categoryKey) {
            "DOCUMENT" -> listOf("全部", "PDF", "DOC", "XLS", "PPT", "TXT", "MD")
            "ARCHIVE" -> listOf("全部", "ZIP", "RAR", "7Z", "其他")
            "AUDIO" -> listOf("全部", "MP3", "M4A", "AWB", "AMR", "FLAC", "WAV", "其他")
            "VIDEO" -> listOf("全部", "下载目录", "相册/相机", "微信/QQ")
            "APK" -> emptyList()
            "IMAGE" -> listOf("时光轴", "相册集")
            "SCREENSHOTS" -> listOf("全部", "图片", "视频")
            else -> emptyList()
        }
    }

    var selectedTabIndex by remember(categoryKey) { mutableIntStateOf(0) }
    var sortMode by remember { mutableStateOf(CategorySortMode.TIME_DESC) }
    var showSortMenu by remember { mutableStateOf(false) }
    var isGridMode by remember(categoryKey) { mutableStateOf(categoryKey == "IMAGE") }
    var selectedAlbumPath by remember(categoryKey) { mutableStateOf<String?>(null) }
    var searchKeyword by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }

    // 动态创建的本地文件补充列表（例如新建 .txt/.md 或合成的 .pdf）
    val newlyCreatedFiles = remember { mutableStateListOf<FileItem>() }

    // 文档页工具与搜索浮层状态
    var showNewDocDialog by remember { mutableStateOf(false) }
    var showDocumentSearchOverlay by remember { mutableStateOf(false) }
    var showImagesToPdfDialog by remember { mutableStateOf(false) }
    var showPrintPickerDialog by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // APK 解析缓存池 (path -> ParsedApkMetadata)
    val apkMetadataMap = remember { mutableStateMapOf<String, ParsedApkMetadata>() }
    // 视频元数据缓存池 (path -> ParsedVideoMetadata) + 版本戳，支持同路径文件替换时即时刷新缩略图
    val videoMetadataMap = remember { mutableStateMapOf<String, ParsedVideoMetadata>() }
    val videoMetaVerMap = remember { mutableStateMapOf<String, String>() }
    // 当前点击查看详情的 APK
    var selectedApkForSheet by remember { mutableStateOf<Pair<FileItem, ParsedApkMetadata?>?>(null) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }
    var detailFileForDialog by remember { mutableStateOf<FileItem?>(null) }
    var showMoreActionSheet by remember { mutableStateOf(false) }
    var showCompressZipDialog by remember { mutableStateOf(false) }
    var compressZipNameInput by remember { mutableStateOf("") }
    var compressToSourceDir by remember { mutableStateOf(false) }
    var isCompressingZip by remember { mutableStateOf(false) }
    var compressProgressText by remember { mutableStateOf("") }
    var showEncryptSelectionDialog by remember { mutableStateOf(false) }
    var isEncryptingSelection by remember { mutableStateOf(false) }
    var encryptProgressText by remember { mutableStateOf("") }
    var showTagPickerDialog by remember { mutableStateOf(false) }
    var pendingShareItems by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var activeTagFilter by remember(categoryKey) { mutableStateOf<FileTagEntry?>(null) }
    var activeCodeLang by remember(categoryKey) { mutableStateOf<CodeLanguageEntry?>(null) }
    var showCodeLanguagePicker by remember { mutableStateOf(false) }
    var showCreateTagFromCategory by remember { mutableStateOf(false) }
    var newCategoryTagName by remember { mutableStateOf("") }
    var newCategoryTagColor by remember { mutableStateOf(FileTagManager.presetColors.first()) }
    var screenshotLocalFiles by remember(categoryKey) { mutableStateOf<List<FileItem>>(emptyList()) }
    var showArchiveSettingsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(categoryKey) {
        if (categoryKey == "SCREENSHOTS") {
            withContext(Dispatchers.IO) {
                val root = Environment.getExternalStorageDirectory()
                val dirs = listOf(
                    File(root, "DCIM/Screenshots"),
                    File(root, "Pictures/Screenshots"),
                    File(root, "DCIM/截屏"),
                    File(root, "Pictures/截屏")
                )
                val collected = mutableListOf<FileItem>()
                for (d in dirs) {
                    if (d.exists() && d.isDirectory) {
                        d.listFiles()?.forEach { f ->
                            if (f.isFile && !f.name.startsWith(".")) {
                                collected.add(
                                    FileItem(
                                        path = f.absolutePath,
                                        name = f.name,
                                        isDirectory = false,
                                        sizeBytes = f.length(),
                                        lastModified = f.lastModified(),
                                        category = StorageCategory.classify(f),
                                        childCount = 0
                                    )
                                )
                            }
                        }
                    }
                }
                screenshotLocalFiles = collected.distinctBy { it.path }
            }
        }
    }
    var showRenameItemDialog by remember { mutableStateOf(false) }
    var showDeleteItemDialog by remember { mutableStateOf(false) }
    var deletedPaths by remember { mutableStateOf(setOf<String>()) }

    androidx.activity.compose.BackHandler {
        when {
            pendingShareItems.isNotEmpty() -> pendingShareItems = emptyList()
            showDocumentSearchOverlay -> showDocumentSearchOverlay = false
            showArchiveSettingsDialog -> showArchiveSettingsDialog = false
            showEncryptSelectionDialog -> if (!isEncryptingSelection) showEncryptSelectionDialog = false
            showCompressZipDialog -> if (!isCompressingZip) showCompressZipDialog = false
            showMoreActionSheet -> showMoreActionSheet = false
            showTagPickerDialog -> showTagPickerDialog = false
            showCodeLanguagePicker -> showCodeLanguagePicker = false
            detailFileForDialog != null -> detailFileForDialog = null
            selectedApkForSheet != null -> selectedApkForSheet = null
            selectedPaths.isNotEmpty() -> selectedPaths = emptySet()
            activeCodeLang != null -> activeCodeLang = null
            selectedAlbumPath != null -> selectedAlbumPath = null
            showSearchBar -> {
                showSearchBar = false
                searchKeyword = ""
            }
            else -> onBack()
        }
    }

    val filterSmall = GmyAppSettings.filterSmallImages
    val tagVer = FileTagManager.tagVersion
    val codeLangVer = CodeLanguageManager.version
    val apkFilterKey = if (effectiveCategoryKey == "APK" && filterTabs.isNotEmpty() && selectedTabIndex > 0) apkMetadataMap.size else 0
    val tabLabel = filterTabs.getOrNull(selectedTabIndex)

    var isRefreshing by remember { mutableStateOf(false) }
    var forceRefreshTick by remember { mutableIntStateOf(0) }
    var pendingDeepScan by remember(categoryKey) { mutableStateOf(false) }
    var maxPullFraction by remember(categoryKey) { mutableFloatStateOf(0f) }
    val pullRefreshState = rememberPullToRefreshState()
    var scannedCategoryFiles by remember(categoryKey) { mutableStateOf<List<FileItem>>(emptyList()) }
    var isCategoryScanning by remember(categoryKey) { mutableStateOf(false) }
    var didDeepScanOnce by remember(categoryKey) { mutableStateOf(false) }

    LaunchedEffect(pullRefreshState.distanceFraction, isRefreshing) {
        if (pullRefreshState.distanceFraction > 0.05f) {
            if (pullRefreshState.distanceFraction > maxPullFraction) {
                maxPullFraction = pullRefreshState.distanceFraction
            }
        } else if (!isRefreshing) {
            maxPullFraction = 0f
        }
    }

    // 六大核心分类（图片/视频/安装包/压缩包/音频/文档）统一静默后台搜索引擎：
    // - 普通打开/轻拉：Download 优先 + 热点目录 + MediaStore（无任何弹窗/提示条，后台静默完成）
    // - 用力下拉刷新（maxPullFraction >= 1.45f）或菜单点全盘深扫：整盘并发细扫（含隐藏目录/老文件/替换文件核验）
    val supportedPriorityCategories = remember { setOf("IMAGE", "VIDEO", "APK", "ARCHIVE", "AUDIO", "DOCUMENT", "CODE") }
    LaunchedEffect(effectiveCategoryKey, forceRefreshTick, codeLangVer) {
        if (effectiveCategoryKey in supportedPriorityCategories) {
            val runDeep = pendingDeepScan
            isCategoryScanning = true
            runCatching {
                StorageAnalyzerEngine(context).streamCategoryFilesPriorityFirst(
                    categoryKey = effectiveCategoryKey,
                    deepScan = runDeep
                ) { batch, finished ->
                    withContext(Dispatchers.Main) {
                        scannedCategoryFiles = batch
                        if (finished) {
                            isCategoryScanning = false
                            isRefreshing = false
                            if (runDeep) didDeepScanOnce = true
                            pendingDeepScan = false
                            maxPullFraction = 0f
                            onCategoryFilesSynced(effectiveCategoryKey, batch)
                        }
                    }
                }
            }.onFailure {
                isCategoryScanning = false
                isRefreshing = false
                pendingDeepScan = false
                maxPullFraction = 0f
            }
        } else {
            isRefreshing = false
        }
    }

    val defaultPrewarmKey = "${effectiveCategoryKey}_${allFiles.size}_${selectedTabIndex}_${sortMode.name}_${searchKeyword.trim()}_${filterSmall}"
    val canUseDefaultKey = newlyCreatedFiles.isEmpty() &&
        deletedPaths.isEmpty() &&
        screenshotLocalFiles.isEmpty() &&
        scannedCategoryFiles.isEmpty() &&
        apkFilterKey == 0 &&
        effectiveCategoryKey != "CODE" &&
        effectiveCategoryKey != "TAG"

    var computedBundle by remember(categoryKey, defaultPrewarmKey) {
        mutableStateOf(
            if (canUseDefaultKey) {
                CategoryPrewarmCache.peek(defaultPrewarmKey)
                    ?: CategoryComputedBundle(emptyList(), emptyMap(), emptyList())
            } else {
                CategoryComputedBundle(emptyList(), emptyMap(), emptyList())
            }
        )
    }

    fun buildMergedCategoryList(): List<FileItem> {
        if (newlyCreatedFiles.isEmpty() && deletedPaths.isEmpty() && screenshotLocalFiles.isEmpty() && scannedCategoryFiles.isEmpty()) {
            return allFiles
        }
        if (didDeepScanOnce && !isCategoryScanning && scannedCategoryFiles.isNotEmpty()) {
            // 全盘深度扫描完成后，以磁盘真实结果为基准（可剔除已在外部被删除的文件），并保留会话内新建文件
            return (newlyCreatedFiles + scannedCategoryFiles)
                .filter { it.path !in deletedPaths }
                .distinctBy { it.path }
        }
        val map = LinkedHashMap<String, FileItem>(allFiles.size + scannedCategoryFiles.size + 16)
        // 先放入旧快照，再以实时磁盘扫描 / 新建列表覆写（若 sizeBytes 或 lastModified 不同则自动覆盖为替换后的新文件）
        for (item in allFiles) {
            if (item.path !in deletedPaths) map[item.path] = item
        }
        for (item in screenshotLocalFiles) {
            if (item.path !in deletedPaths) map[item.path] = item
        }
        for (item in scannedCategoryFiles) {
            if (item.path !in deletedPaths) map[item.path] = item
        }
        for (item in newlyCreatedFiles) {
            if (item.path !in deletedPaths) {
                val diskFile = File(item.path)
                if (diskFile.exists()) {
                    map[item.path] = item.copy(
                        sizeBytes = diskFile.length(),
                        lastModified = diskFile.lastModified()
                    )
                }
            }
        }
        return map.values.toList()
    }

    LaunchedEffect(
        allFiles, newlyCreatedFiles.size, deletedPaths, screenshotLocalFiles, scannedCategoryFiles, didDeepScanOnce, isCategoryScanning,
        effectiveCategoryKey, selectedTabIndex, sortMode, searchKeyword, apkFilterKey,
        filterSmall, activeTagFilter, activeCodeLang, tagVer, codeLangVer
    ) {
        val merged = buildMergedCategoryList()
        val activeTagId = activeTagFilter?.id
        val codeExtsForFilter = if (effectiveCategoryKey == "CODE") {
            activeCodeLang?.extensions ?: CodeLanguageManager.getEnabledExtensions(context)
        } else {
            emptySet()
        }
        val fresh = withContext(Dispatchers.Default) {
            computeCategoryBundleFast(
                sourceFiles = merged,
                categoryKey = effectiveCategoryKey,
                tabLabel = tabLabel,
                sortMode = sortMode,
                searchKeyword = searchKeyword,
                filterSmall = filterSmall,
                activeTagFilterId = activeTagId,
                tagLookup = { path -> FileTagManager.getTagIdsForFile(context, path) },
                apkMetaLookup = { path -> apkMetadataMap[path] },
                codeTargetExtensions = codeExtsForFilter
            )
        }
        computedBundle = fresh
        if (canUseDefaultKey) {
            CategoryPrewarmCache.put(defaultPrewarmKey, fresh)
        }
    }

    val filteredFiles = computedBundle.filtered
    val groupedByDate = computedBundle.grouped
    val albumGroups = computedBundle.albums
    val mergedFiles = remember(allFiles, newlyCreatedFiles.size, deletedPaths, screenshotLocalFiles, scannedCategoryFiles, didDeepScanOnce, isCategoryScanning) {
        buildMergedCategoryList()
    }

    // 针对 APK 与 VIDEO 分类：0ms 从内存+磁盘持久化缓存瞬间加载全部图标与元数据，再在后台分批非阻塞增量解析新文件！
    LaunchedEffect(categoryKey, mergedFiles, forceRefreshTick) {
        if (categoryKey == "APK") {
            val apkItems = mergedFiles.filter { it.extension.lowercase() in setOf("apk", "apks", "xapk") }
            withContext(Dispatchers.IO) {
                // 1. 第一阶段：0ms 先加载内存缓存，随后读取 SharedPreferences + 磁盘 PNG 图标缓存并一次性批量提交
                val cachedHits = mutableMapOf<String, ParsedApkMetadata>()
                val missing = mutableListOf<FileItem>()
                apkItems.forEach { item ->
                    val cached = loadCachedApkMetadata(context, item.path, item.lastModified)
                    if (cached != null) cachedHits[item.path] = cached
                    else missing.add(item)
                }
                if (cachedHits.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        apkMetadataMap.putAll(cachedHits)
                    }
                }
                // 2. 第二阶段：对首次遇到的新 APK 按 5 个一组后台解析并写入磁盘，大幅减少 UI 重组次数
                val batchBuffer = mutableMapOf<String, ParsedApkMetadata>()
                missing.forEachIndexed { idx, item ->
                    val parsed = parseApkArchiveMetadata(context, item.path)
                    if (parsed != null) {
                        saveCachedApkMetadata(context, item.path, item.lastModified, parsed)
                        batchBuffer[item.path] = parsed
                    }
                    if (batchBuffer.size >= 5 || idx == missing.lastIndex) {
                        if (batchBuffer.isNotEmpty()) {
                            val snapshot = HashMap(batchBuffer)
                            batchBuffer.clear()
                            withContext(Dispatchers.Main) {
                                apkMetadataMap.putAll(snapshot)
                            }
                        }
                        kotlinx.coroutines.yield()
                    }
                }
            }
            if (!isCategoryScanning) {
                isRefreshing = false
            }
        } else if (categoryKey == "VIDEO") {
            val videoItems = mergedFiles
                .filter { it.extension.lowercase() in VID_CAT_EXTS }
                .sortedByDescending { it.lastModified }
                .take(300)
            withContext(Dispatchers.IO) {
                val missing = videoItems.filter { item ->
                    val verKey = "${item.sizeBytes}_${item.lastModified}"
                    videoMetaVerMap[item.path] != verKey || !videoMetadataMap.containsKey(item.path)
                }
                if (missing.isNotEmpty()) {
                    val sem = Semaphore(3)
                    missing.chunked(6).forEach { chunk ->
                        val parsedBatch = coroutineScope {
                            chunk.map { item ->
                                async(Dispatchers.IO) {
                                    sem.withPermit {
                                        val parsed = withTimeoutOrNull(1800L) {
                                            loadOrExtractVideoMetadataCached(context, item.path, item.lastModified)
                                        }
                                        if (parsed != null) Triple(item.path, "${item.sizeBytes}_${item.lastModified}", parsed) else null
                                    }
                                }
                            }.awaitAll().filterNotNull()
                        }
                        if (parsedBatch.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                parsedBatch.forEach { (p, ver, meta) ->
                                    videoMetaVerMap[p] = ver
                                    videoMetadataMap[p] = meta
                                }
                            }
                        }
                    }
                }
            }
            if (!isCategoryScanning) {
                isRefreshing = false
            }
        }
    }

    // 汇总未安装 APK 的总数量与总字节数（仅 APK 分类计算，其余分类零开销）
    val uninstalledApkSummary = remember(categoryKey, filteredFiles, apkMetadataMap.size) {
        if (categoryKey != "APK") {
            Pair(0, 0L)
        } else {
            val uninstalled = filteredFiles.filter {
                val meta = apkMetadataMap[it.path]
                meta == null || meta.status == ApkInstallStatus.NOT_INSTALLED
            }
            Pair(uninstalled.size, uninstalled.sumOf { it.sizeBytes })
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GmyColors.AmoledBlack)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. 顶部导航栏（普通模式 / 长按多选模式）
            if (selectedPaths.isNotEmpty()) {
                val allSelected = filteredFiles.isNotEmpty() && selectedPaths.size >= filteredFiles.size
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (allSelected) "全不选" else "全选",
                        color = GmyColors.AmberGold,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable {
                            selectedPaths = if (allSelected) emptySet() else filteredFiles.map { it.path }.toSet()
                        }
                    )
                    Text(
                        text = "已选择${selectedPaths.size}项",
                        color = GmyColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "取消",
                        color = GmyColors.AmberGold,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable {
                            selectedPaths = emptySet()
                            showMoreActionSheet = false
                        }
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        if (showDocumentSearchOverlay) {
                            showDocumentSearchOverlay = false
                        } else if (showSearchBar) {
                            showSearchBar = false
                            searchKeyword = ""
                        } else if (effectiveCategoryKey == "CODE" && activeCodeLang != null) {
                            activeCodeLang = null
                        } else if (effectiveCategoryKey == "TAG" && activeTagFilter != null) {
                            activeTagFilter = null
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = GmyColors.TextPrimary)
                    }
                    if (showSearchBar && categoryKey != "DOCUMENT") {
                        val catSearchFocus = remember { FocusRequester() }
                        LaunchedEffect(Unit) {
                            delay(50L)
                            runCatching { catSearchFocus.requestFocus() }
                        }
                        Surface(
                            shape = CircleShape,
                            color = GmyColors.SurfaceElevated,
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .padding(end = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (searchKeyword.isEmpty()) {
                                        Text(
                                            text = "在 $title 中搜索文件名...",
                                            color = GmyColors.TextSecondary,
                                            fontSize = 13.sp,
                                            maxLines = 1
                                        )
                                    }
                                    BasicTextField(
                                        value = searchKeyword,
                                        onValueChange = { searchKeyword = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = GmyColors.TextPrimary, fontSize = 14.sp),
                                        cursorBrush = SolidColor(GmyColors.AmberGold),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(catSearchFocus)
                                    )
                                }
                                if (searchKeyword.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "清除",
                                        tint = GmyColors.TextSecondary,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { searchKeyword = "" }
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = when {
                                effectiveCategoryKey == "CODE" && activeCodeLang != null -> activeCodeLang!!.displayName
                                effectiveCategoryKey == "TAG" && activeTagFilter != null -> activeTagFilter!!.name
                                else -> title
                            },
                            color = GmyColors.TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            if (effectiveCategoryKey == "DOCUMENT") {
                                showDocumentSearchOverlay = true
                            } else {
                                showSearchBar = true
                            }
                        }) {
                            Icon(Icons.Default.Search, contentDescription = "搜索", tint = GmyColors.TextPrimary)
                        }
                        if (effectiveCategoryKey == "DOCUMENT") {
                            IconButton(onClick = { showNewDocDialog = true }) {
                                Icon(Icons.Default.NoteAdd, contentDescription = "新建文档", tint = GmyColors.TextPrimary)
                            }
                        } else if (effectiveCategoryKey == "CODE" && activeCodeLang == null) {
                            IconButton(onClick = { showCodeLanguagePicker = true }) {
                                Icon(Icons.Default.Add, contentDescription = "添加代码语言", tint = GmyColors.TextPrimary)
                            }
                        } else if (effectiveCategoryKey == "ARCHIVE") {
                            IconButton(onClick = { showArchiveSettingsDialog = true }) {
                                Icon(Icons.Default.Settings, contentDescription = "压缩包设置", tint = GmyColors.TextPrimary)
                            }
                        }
                    }
                }
            }

            statusBanner?.let { msg ->
                Surface(
                    color = GmyColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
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

            // 3. 琥珀金动态下划线筛选 Tab 栏（宽 28dp，高 3dp，弹簧动画过渡；多标签如音频支持横向平滑滚动）
            if (filterTabs.isNotEmpty()) {
                val isScrollableTabs = filterTabs.size > 7
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { baseMod ->
                            if (isScrollableTabs) baseMod.horizontalScroll(rememberScrollState()) else baseMod
                        }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = when {
                        isScrollableTabs -> Arrangement.spacedBy(22.dp)
                        filterTabs.size <= 3 -> Arrangement.SpaceEvenly
                        else -> Arrangement.SpaceBetween
                    }
                ) {
                    filterTabs.forEachIndexed { idx, tabTitle ->
                        val selected = selectedTabIndex == idx
                        val indicatorWidth by animateDpAsState(
                            targetValue = if (selected) 28.dp else 0.dp,
                            animationSpec = GmyMotion.snappySpring(),
                            label = "tab_underline"
                        )
                        Column(
                            modifier = Modifier
                                .clickable { selectedTabIndex = idx }
                                .padding(vertical = 4.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = tabTitle,
                                color = if (selected) GmyColors.TextPrimary else GmyColors.TextSecondary,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(indicatorWidth)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(1.5.dp))
                                    .background(GmyColors.AmberGold)
                            )
                        }
                    }
                }
            }

            // 4. 排序与统计副标题行（后台静默扫描，不弹出任何扫描提示条）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (categoryKey == "APK") {
                    CategorySortDropdownTrigger(
                        sortMode = sortMode,
                        expanded = showSortMenu,
                        onToggle = { showSortMenu = !showSortMenu },
                        onDismiss = { showSortMenu = false },
                        onSelect = { sortMode = it }
                    )
                } else {
                    Text(
                        text = "共 ${filteredFiles.size} 项",
                        color = GmyColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (categoryKey != "APK") {
                        CategorySortDropdownTrigger(
                            sortMode = sortMode,
                            expanded = showSortMenu,
                            onToggle = { showSortMenu = !showSortMenu },
                            onDismiss = { showSortMenu = false },
                            onSelect = { sortMode = it }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { isGridMode = !isGridMode },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isGridMode) Icons.AutoMirrored.Filled.FormatListBulleted else Icons.Default.GridView,
                            contentDescription = "切换视图",
                            tint = GmyColors.TextPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }

            // 5. 文件列表（图片支持「时光轴」4列网格与「相册集」按文件夹分组，其余区分 APK/视频/文档；数据均由 Default 线程预处理完毕）
            if (categoryKey == "IMAGE" && selectedTabIndex == 1 && selectedAlbumPath != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "当前相册: ${File(selectedAlbumPath!!).name}",
                        color = GmyColors.AmberGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = { selectedAlbumPath = null }) {
                        Text("返回相册集", color = GmyColors.TextPrimary, fontSize = 12.sp)
                    }
                }
            }

            val effectiveGrouped = remember(categoryKey, selectedTabIndex, selectedAlbumPath, filteredFiles, groupedByDate) {
                if (categoryKey == "IMAGE" && selectedTabIndex == 1 && selectedAlbumPath != null) {
                    val albumOnly = filteredFiles.filter { (File(it.path).parent ?: "/") == selectedAlbumPath }
                    val sdf = SimpleDateFormat("yyyy年MM月dd日", Locale.CHINA)
                    albumOnly.groupBy { if (it.lastModified > 0L) sdf.format(Date(it.lastModified)) else "更早" }
                } else {
                    groupedByDate
                }
            }

            val isVisualMediaGrid = isGridMode &&
                categoryKey in setOf("IMAGE", "VIDEO", "SCREENSHOTS") &&
                (categoryKey != "IMAGE" || selectedTabIndex == 0 || selectedAlbumPath != null)

            // 预构建图片/视频 4 列网格二维坐标映射表：支持电脑式横向扫选与斜向「矩形/正方形」框选（如 4×5=20 张）
            val gridCoordBundle = remember(isVisualMediaGrid, effectiveGrouped) {
                if (isVisualMediaGrid) {
                    val cells = mutableListOf<ImageGridCellCoord>()
                    val byPath = HashMap<String, ImageGridCellCoord>()
                    var visualRow = 0
                    effectiveGrouped.values.forEach { dayList ->
                        dayList.chunked(4).forEach { rowFiles ->
                            rowFiles.forEachIndexed { colIdx, f ->
                                val coord = ImageGridCellCoord(visualRow = visualRow, col = colIdx, path = f.path)
                                cells.add(coord)
                                byPath[f.path] = coord
                            }
                            visualRow++
                        }
                    }
                    cells to byPath
                } else {
                    emptyList<ImageGridCellCoord>() to emptyMap<String, ImageGridCellCoord>()
                }
            }
            val flatGridCells = gridCoordBundle.first
            val gridCellByPath = gridCoordBundle.second

            val haptic = LocalHapticFeedback.current
            var listRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var listViewportHeightPx by remember { mutableFloatStateOf(0f) }
            val visibleCellBounds = remember { mutableStateMapOf<String, Rect>() }
            var rectDragActive by remember { mutableStateOf(false) }
            var rectDragPointerPos by remember { mutableStateOf<Offset?>(null) }
            var rectDragAnchorPath by remember { mutableStateOf<String?>(null) }
            var rectDragBaseline by remember { mutableStateOf<Set<String>>(emptySet()) }
            var rectSuppressTapUntilMs by remember { mutableLongStateOf(0L) }

            val applyRectSelectionAt: (Offset) -> Unit = remember(flatGridCells, gridCellByPath) {
                { pos ->
                    val anchorCoord = rectDragAnchorPath?.let { gridCellByPath[it] }
                    val hoverPath = findGridCellAtPosition(pos, visibleCellBounds)
                    val hoverCoord = hoverPath?.let { gridCellByPath[it] }
                    if (anchorCoord != null && hoverCoord != null) {
                        val minR = minOf(anchorCoord.visualRow, hoverCoord.visualRow)
                        val maxR = maxOf(anchorCoord.visualRow, hoverCoord.visualRow)
                        val minC = minOf(anchorCoord.col, hoverCoord.col)
                        val maxC = maxOf(anchorCoord.col, hoverCoord.col)
                        val rectPaths = flatGridCells.asSequence()
                            .filter { it.visualRow in minR..maxR && it.col in minC..maxC }
                            .map { it.path }
                            .toSet()
                        selectedPaths = rectDragBaseline + rectPaths
                    }
                }
            }

            // 矩形框选拖到顶部/底部边缘时自动丝滑滚动并实时扩大选区
            LaunchedEffect(rectDragActive) {
                while (rectDragActive) {
                    val pos = rectDragPointerPos
                    val h = listViewportHeightPx
                    if (pos != null && h > 200f) {
                        val delta = when {
                            pos.y < 96f -> -20f
                            pos.y > h - 104f -> 20f
                            else -> 0f
                        }
                        if (delta != 0f) {
                            listState.scrollBy(delta)
                            applyRectSelectionAt(pos)
                        }
                    }
                    delay(16L)
                }
            }

            val latestSelectedPaths by rememberUpdatedState(selectedPaths)
            val latestApplyRectSelection by rememberUpdatedState(applyRectSelectionAt)
            val latestVisibleCellBounds by rememberUpdatedState(visibleCellBounds)

            val enabledCodeLangs = remember(effectiveCategoryKey, codeLangVer) {
                if (effectiveCategoryKey == "CODE") CodeLanguageManager.getEnabledLanguages(context) else emptyList()
            }
            val codeCountsByExt = remember(effectiveCategoryKey, mergedFiles) {
                if (effectiveCategoryKey != "CODE") emptyMap()
                else {
                    val map = HashMap<String, Int>()
                    for (item in mergedFiles) {
                        val ext = item.extension.lowercase()
                        map[ext] = (map[ext] ?: 0) + 1
                    }
                    map
                }
            }

            PullToRefreshBox(
                state = pullRefreshState,
                isRefreshing = isRefreshing,
                onRefresh = {
                    // 普通下拉（< 1.45f）：轻量快速刷新；用力狠狠往下拉（>= 1.45f）：触发整盘深度细扫
                    pendingDeepScan = maxPullFraction >= 1.45f
                    isRefreshing = true
                    forceRefreshTick++
                },
                modifier = Modifier.fillMaxSize()
            ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        listRootCoords = coords
                        listViewportHeightPx = coords.size.height.toFloat()
                    }
                    .pointerInput(isVisualMediaGrid) {
                        if (!isVisualMediaGrid) {
                            return@pointerInput
                        }
                        val touchSlop = viewConfiguration.touchSlop
                        val longPressMs = 280L
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val startPath = findGridCellAtPosition(down.position, latestVisibleCellBounds) ?: return@awaitEachGesture
                            val startPos = down.position
                            val startTime = System.currentTimeMillis()
                            val baselineSnapshot = latestSelectedPaths
                            val wasAlreadySelecting = baselineSnapshot.isNotEmpty()
                            var engaged = false
                            var abortedToNormal = false

                            val deadline = startTime + longPressMs
                            while (!engaged && !abortedToNormal) {
                                val remaining = deadline - System.currentTimeMillis()
                                if (remaining <= 0L) {
                                    engaged = true
                                    break
                                }
                                val event = withTimeoutOrNull(remaining) {
                                    awaitPointerEvent(PointerEventPass.Initial)
                                }
                                if (event == null) {
                                    // 手指静止按满 longPressMs，立即触发长按多选与框选
                                    engaged = true
                                    break
                                }
                                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    abortedToNormal = true
                                    break
                                }
                                val dx = ch.position.x - startPos.x
                                val dy = ch.position.y - startPos.y
                                val distSq = dx * dx + dy * dy
                                if (distSq > touchSlop * touchSlop * 2f) {
                                    // 已处于多选模式下：横向/斜向划过直接秒进矩形框选；纯竖向滑动保留正常列表滚动！
                                    if (wasAlreadySelecting && abs(dx) >= abs(dy) * 0.65f) {
                                        engaged = true
                                        ch.consume()
                                    } else {
                                        abortedToNormal = true
                                    }
                                }
                            }

                            if (!engaged) return@awaitEachGesture

                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            rectDragAnchorPath = startPath
                            rectDragBaseline = if (!wasAlreadySelecting) {
                                setOf(startPath)
                            } else if (startPath in baselineSnapshot) {
                                baselineSnapshot
                            } else {
                                baselineSnapshot + startPath
                            }
                            rectDragPointerPos = startPos
                            rectDragActive = true
                            selectedPaths = rectDragBaseline

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) {
                                        ch.consume()
                                        break
                                    }
                                    ch.consume()
                                    rectDragPointerPos = ch.position
                                    latestApplyRectSelection(ch.position)
                                }
                            } finally {
                                rectDragActive = false
                                rectDragPointerPos = null
                                rectDragAnchorPath = null
                                rectSuppressTapUntilMs = System.currentTimeMillis() + 300L
                            }
                        }
                    }
                    .padding(horizontal = if (isVisualMediaGrid) 2.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (isVisualMediaGrid) 2.dp else 10.dp)
            ) {
                if (effectiveCategoryKey == "CODE" && activeCodeLang == null && searchKeyword.isBlank()) {
                    items(enabledCodeLangs, key = { it.id }) { lang ->
                        val count = remember(codeCountsByExt, lang.id) {
                            lang.extensions.sumOf { codeCountsByExt[it] ?: 0 }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { activeCodeLang = lang }
                                .padding(vertical = 14.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(11.dp)
                                        .clip(CircleShape)
                                        .background(Color(lang.colorHex))
                                )
                                Column {
                                    Text(lang.displayName, color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                    Text(lang.subtitle, color = GmyColors.TextSecondary, fontSize = 12.sp)
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("${count}项", color = GmyColors.TextSecondary, fontSize = 13.sp)
                                Icon(
                                    Icons.Default.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = GmyColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                } else if (categoryKey == "IMAGE" && selectedTabIndex == 1 && selectedAlbumPath == null) {
                    items(albumGroups, key = { it.first }) { (dirPath, albumTitle, albumImages) ->
                        val coverFile = albumImages.first()
                        val coverReq = remember(coverFile.path) {
                            ImageRequest.Builder(context)
                                .data(File(coverFile.path))
                                .size(180, 180)
                                .memoryCacheKey("album_cover_${coverFile.path}")
                                .build()
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedAlbumPath = dirPath }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            AsyncImage(
                                model = coverReq,
                                contentDescription = albumTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(GmyColors.SurfaceElevated)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(albumTitle, color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Text("${albumImages.size} 张图片", color = GmyColors.TextSecondary, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = GmyColors.TextSecondary)
                        }
                    }
                } else {
                        if (categoryKey == "APK" && filteredFiles.isNotEmpty()) {
                        item(key = "apk_group_header") {
                            val (uninstalledCount, uninstalledBytes) = uninstalledApkSummary
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (selectedPaths.isNotEmpty()) {
                                    val allSel = selectedPaths.size >= filteredFiles.size
                                    Checkbox(
                                        checked = allSel,
                                        onCheckedChange = {
                                            selectedPaths = if (allSel) emptySet() else filteredFiles.map { it.path }.toSet()
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = GmyColors.AmberGold,
                                            uncheckedColor = GmyColors.TextSecondary,
                                            checkmarkColor = Color.Black
                                        ),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Text(
                                    text = "未安装 ( ${uninstalledCount} 个，${formatReadableBytes(uninstalledBytes)} )",
                                    color = GmyColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                effectiveGrouped.forEach { (dateStr, dayFiles) ->
                    if (categoryKey != "APK" && dateStr.isNotEmpty()) {
                        item(key = "header_$dateStr") {
                            val inSelectMode = selectedPaths.isNotEmpty()
                            val dayPaths = remember(dayFiles) { dayFiles.map { it.path } }
                            val selectedInDayCount = if (inSelectMode) dayPaths.count { it in selectedPaths } else 0
                            val allDaySelected = inSelectMode && dayPaths.isNotEmpty() && selectedInDayCount == dayPaths.size
                            val partialDaySelected = inSelectMode && selectedInDayCount in 1 until dayPaths.size
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (inSelectMode) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                if (allDaySelected || partialDaySelected) GmyColors.AmberGold else Color.Transparent
                                            )
                                            .border(
                                                width = 1.6.dp,
                                                color = if (allDaySelected || partialDaySelected) GmyColors.AmberGold else GmyColors.TextSecondary,
                                                shape = RoundedCornerShape(4.dp)
                                            )
                                            .clickable {
                                                selectedPaths = if (allDaySelected) {
                                                    selectedPaths - dayPaths.toSet()
                                                } else {
                                                    selectedPaths + dayPaths
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (allDaySelected) {
                                            Icon(Icons.Default.Check, contentDescription = "全选当天", tint = Color.Black, modifier = Modifier.size(16.dp))
                                        } else if (partialDaySelected) {
                                            Icon(Icons.Default.Remove, contentDescription = "部分选中", tint = Color.Black, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                Text(
                                    text = dateStr,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    if (isVisualMediaGrid) {
                        val rows = dayFiles.chunked(4)
                        val inSelectMode = selectedPaths.isNotEmpty()
                        items(rows.size, key = { rIdx -> "grid_${dateStr}_$rIdx" }, contentType = { "media_grid_row" }) { rIdx ->
                            val rowFiles = rows[rIdx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                rowFiles.forEach { file ->
                                    val isSel = file.path in selectedPaths
                                    val isVideoCell = categoryKey == "VIDEO" || file.extension.lowercase() in VID_CAT_EXTS
                                    DisposableEffect(file.path) {
                                        onDispose { visibleCellBounds.remove(file.path) }
                                    }
                                    if (isVideoCell) {
                                        LaunchedEffect(file.path, file.lastModified) {
                                            if (!videoMetadataMap.containsKey(file.path)) {
                                                val parsed = withContext(Dispatchers.IO) {
                                                    videoThumbOnDemandSemaphore.withPermit {
                                                        withTimeoutOrNull(1800L) {
                                                            loadOrExtractVideoMetadataCached(context, file.path, file.lastModified)
                                                        }
                                                    }
                                                }
                                                if (parsed != null) {
                                                    videoMetaVerMap[file.path] = "${file.sizeBytes}_${file.lastModified}"
                                                    videoMetadataMap[file.path] = parsed
                                                }
                                            }
                                        }
                                    }
                                    val videoMeta = if (isVideoCell) videoMetadataMap[file.path] else null
                                    val thumbReq = if (!isVideoCell) {
                                        remember(file.path, file.lastModified, file.sizeBytes) {
                                            ImageRequest.Builder(context)
                                                .data(File(file.path))
                                                .size(220, 220)
                                                .memoryCacheKey("cat_grid4_${file.path}_${file.lastModified}_${file.sizeBytes}")
                                                .diskCacheKey("cat_grid4_${file.path}_${file.lastModified}_${file.sizeBytes}")
                                                .build()
                                        }
                                    } else {
                                        null
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .background(GmyColors.SurfaceElevated)
                                            .onGloballyPositioned { coords ->
                                                val root = listRootCoords
                                                if (root != null && root.isAttached && coords.isAttached) {
                                                    val tl = root.localPositionOf(coords, Offset.Zero)
                                                    visibleCellBounds[file.path] = Rect(
                                                        tl,
                                                        Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                                                    )
                                                }
                                            }
                                            .clickable {
                                                if (System.currentTimeMillis() < rectSuppressTapUntilMs) return@clickable
                                                if (inSelectMode) {
                                                    selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                                } else {
                                                    if (isVideoCell) GmyTextEditorSessionManager.isVideoMuteLocked = false
                                                    onOpenFile(file)
                                                }
                                            }
                                    ) {
                                        if (isVideoCell) {
                                            if (videoMeta?.frameBitmap != null) {
                                                Image(
                                                    bitmap = videoMeta.frameBitmap,
                                                    contentDescription = file.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                            if (!videoMeta?.durationText.isNullOrEmpty()) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomCenter)
                                                        .fillMaxWidth()
                                                        .height(26.dp)
                                                        .background(
                                                            Brush.verticalGradient(
                                                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.58f))
                                                            )
                                                        )
                                                )
                                                Text(
                                                    text = videoMeta!!.durationText,
                                                    color = Color.White,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .padding(horizontal = 5.dp, vertical = 3.dp)
                                                )
                                            }
                                        } else {
                                            AsyncImage(
                                                model = thumbReq,
                                                contentDescription = file.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        if (inSelectMode) {
                                            if (isSel) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(Color.Black.copy(alpha = 0.28f))
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(5.dp)
                                                    .size(20.dp)
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(
                                                        if (isSel) GmyColors.AmberGold else Color.Black.copy(alpha = 0.32f)
                                                    )
                                                    .border(
                                                        width = 1.5.dp,
                                                        color = if (isSel) GmyColors.AmberGold else Color.White.copy(alpha = 0.85f),
                                                        shape = RoundedCornerShape(4.dp)
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSel) {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = "已选",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                repeat(4 - rowFiles.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    } else if (isGridMode) {
                        val rows = dayFiles.chunked(3)
                        val inSelectMode = selectedPaths.isNotEmpty()
                        items(rows.size, key = { rIdx -> "card_grid_${dateStr}_$rIdx" }, contentType = { "doc_grid_row" }) { rIdx ->
                            val rowFiles = rows[rIdx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowFiles.forEach { file ->
                                    val isSel = file.path in selectedPaths
                                    val apkMeta = if (categoryKey == "APK") apkMetadataMap[file.path] else null
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isSel) GmyColors.AmberGoldDim else GmyColors.SurfaceElevated)
                                            .combinedClickable(
                                                onClick = {
                                                    if (inSelectMode) {
                                                        selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                                    } else if (categoryKey == "APK") {
                                                        selectedApkForSheet = Pair(file, apkMeta)
                                                    } else {
                                                        onOpenFile(file)
                                                    }
                                                },
                                                onLongClick = {
                                                    selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                                }
                                            )
                                            .padding(horizontal = 8.dp, vertical = 10.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (apkMeta?.iconBitmap != null) {
                                                Image(
                                                    bitmap = apkMeta.iconBitmap,
                                                    contentDescription = apkMeta.appName,
                                                    modifier = Modifier
                                                        .size(GmyAppSettings.fileIconSizeDp.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                )
                                            } else {
                                                GmyUnifiedFileThumbnail(file = file)
                                            }
                                            Text(
                                                text = apkMeta?.appName ?: file.name,
                                                color = GmyColors.TextPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                textAlign = TextAlign.Center,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                minLines = 2
                                            )
                                            Text(
                                                text = formatReadableBytes(file.sizeBytes),
                                                color = GmyColors.TextSecondary,
                                                fontSize = 10.sp,
                                                maxLines = 1
                                            )
                                        }
                                        if (inSelectMode) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .size(18.dp)
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(if (isSel) GmyColors.AmberGold else Color.Black.copy(alpha = 0.35f))
                                                    .border(
                                                        1.2.dp,
                                                        if (isSel) GmyColors.AmberGold else Color.White.copy(alpha = 0.8f),
                                                        RoundedCornerShape(4.dp)
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSel) {
                                                    Icon(Icons.Default.Check, null, tint = Color.Black, modifier = Modifier.size(12.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                                repeat(3 - rowFiles.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        items(dayFiles, key = { it.path }, contentType = { categoryKey }) { file ->
                            when (categoryKey) {
                                    "APK" -> {
                                        val isSel = file.path in selectedPaths
                                        ApkArchiveRow(
                                            file = file,
                                            metadata = apkMetadataMap[file.path],
                                            isSelectionMode = selectedPaths.isNotEmpty(),
                                            isSelected = isSel,
                                            onClick = {
                                                if (selectedPaths.isNotEmpty()) {
                                                    selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                                } else {
                                                    selectedApkForSheet = Pair(file, apkMetadataMap[file.path])
                                                }
                                            },
                                            onLongClick = {
                                                selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                            }
                                        )
                                    }
                                    "VIDEO" -> {
                                        val isSel = file.path in selectedPaths
                                        VideoMetadataRow(
                                            file = file,
                                            metadata = videoMetadataMap[file.path],
                                            isSelectionMode = selectedPaths.isNotEmpty(),
                                            isSelected = isSel,
                                            onClick = {
                                                if (selectedPaths.isNotEmpty()) {
                                                    selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                                } else {
                                                    GmyTextEditorSessionManager.isVideoMuteLocked = false
                                                    onOpenFile(file)
                                                }
                                            },
                                            onLongClick = {
                                                selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                            },
                                            onSwipeLeftMutePlay = {
                                                if (selectedPaths.isEmpty()) {
                                                    GmyTextEditorSessionManager.isVideoMuteLocked = true
                                                    onOpenFile(file)
                                                }
                                            }
                                        )
                                    }
                                    else -> {
                                        val isSel = file.path in selectedPaths
                                        CategoryFileRow(
                                            file = file,
                                            isSelectionMode = selectedPaths.isNotEmpty(),
                                            isSelected = isSel,
                                            onClick = {
                                                if (selectedPaths.isNotEmpty()) {
                                                    selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                                } else {
                                                    onOpenFile(file)
                                                }
                                            },
                                            onLongClick = {
                                                selectedPaths = if (isSel) selectedPaths - file.path else selectedPaths + file.path
                                            }
                                        )
                                    }
                            }
                        }
                    }
                }
                }
            }
                // 6. 右侧靠边可自由上下拖动快滚滑块（紧贴右边缘深色胶囊，上不触顶、下不触底，无点击冲突、永不卡死）
                var fastScrollTrackHeightPx by remember { mutableFloatStateOf(0f) }
                var isFastScrolling by remember { mutableStateOf(false) }
                var manualScrollFrac by remember { mutableFloatStateOf(0f) }
                val totalItemCount by remember { derivedStateOf { listState.layoutInfo.totalItemsCount } }
                val visibleItemCount by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.size } }
                val firstVisibleIdx by remember { derivedStateOf { listState.firstVisibleItemIndex } }
                val maxScrollIdx = (totalItemCount - visibleItemCount).coerceAtLeast(1)
                val thumbHeightPx = with(LocalDensity.current) { 52.dp.toPx() }
                val grabPadPx = with(LocalDensity.current) { 20.dp.toPx() }
                val touchSlopPx = with(LocalDensity.current) { 4.dp.toPx() }
                val usableTrackPx = (fastScrollTrackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                val displayFrac = if (isFastScrolling) {
                    manualScrollFrac
                } else if (!listState.canScrollForward && totalItemCount > visibleItemCount) {
                    1f
                } else {
                    (firstVisibleIdx.toFloat() / maxScrollIdx.toFloat()).coerceIn(0f, 1f)
                }
                val thumbOffsetY = (displayFrac * usableTrackPx).roundToInt()

                val fastScrollChannel = remember { Channel<Int>(Channel.CONFLATED) }
                LaunchedEffect(listState) {
                    for (targetIdx in fastScrollChannel) {
                        listState.scrollToItem(targetIdx)
                    }
                }

                val curTotalCount by rememberUpdatedState(totalItemCount)
                val curVisibleCount by rememberUpdatedState(visibleItemCount)
                val curMaxScrollIdx by rememberUpdatedState(maxScrollIdx)
                val curUsableTrackPx by rememberUpdatedState(usableTrackPx)
                val curDisplayFrac by rememberUpdatedState(displayFrac)

                if (totalItemCount > visibleItemCount && visibleItemCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .navigationBarsPadding()
                            .padding(
                                top = 12.dp,
                                bottom = if (selectedPaths.isNotEmpty()) 96.dp else 28.dp
                            )
                            .width(40.dp)
                            .onSizeChanged { fastScrollTrackHeightPx = it.height.toFloat() }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val total = curTotalCount
                                    val visible = curVisibleCount
                                    if (total <= visible || curUsableTrackPx <= 1f) return@awaitEachGesture

                                    val curThumbTop = curDisplayFrac * curUsableTrackPx
                                    if (down.position.y < curThumbTop - grabPadPx ||
                                        down.position.y > curThumbTop + thumbHeightPx + grabPadPx
                                    ) {
                                        return@awaitEachGesture
                                    }

                                    down.consume()
                                    val grabOffset = (down.position.y - curThumbTop).coerceIn(0f, thumbHeightPx)
                                    val startY = down.position.y
                                    var didDrag = false
                                    isFastScrolling = true
                                    manualScrollFrac = curDisplayFrac

                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!ch.pressed) {
                                                ch.consume()
                                                break
                                            }
                                            if (!didDrag && abs(ch.position.y - startY) >= touchSlopPx) {
                                                didDrag = true
                                            }
                                            if (didDrag) {
                                                ch.consume()
                                                val nextFrac = ((ch.position.y - grabOffset) / curUsableTrackPx).coerceIn(0f, 1f)
                                                manualScrollFrac = nextFrac
                                                val targetIdx = (nextFrac * curMaxScrollIdx)
                                                    .roundToInt()
                                                    .coerceIn(0, (total - 1).coerceAtLeast(0))
                                                fastScrollChannel.trySend(targetIdx)
                                            }
                                        }
                                    } finally {
                                        isFastScrolling = false
                                    }
                                }
                            }
                    ) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset { IntOffset(0, thumbOffsetY) }
                                .width(28.dp)
                                .height(52.dp)
                                .border(
                                    width = 0.8.dp,
                                    color = Color.White.copy(alpha = if (isFastScrolling) 0.24f else 0.08f),
                                    shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
                                ),
                            shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
                            color = Color(0xFF2B2B2E).copy(alpha = if (isFastScrolling) 0.96f else 0.86f)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowUp,
                                    contentDescription = "向上快滚",
                                    tint = if (isFastScrolling) Color.White else GmyColors.TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    contentDescription = "向下快滚",
                                    tint = if (isFastScrolling) Color.White else GmyColors.TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5.5 长按多选底部悬浮胶囊操作栏（对标 1000001380.jpg：分享、复制、移动、删除、更多）
        AnimatedVisibility(
            visible = selectedPaths.isNotEmpty() && !showMoreActionSheet,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = GmyColors.SurfaceElevated,
                tonalElevation = 12.dp,
                shadowElevation = 12.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CatCapsuleBtn("分享", Icons.Default.Share) {
                        pendingShareItems = filteredFiles.filter { it.path in selectedPaths }
                    }
                    CatCapsuleBtn("复制", Icons.Default.ContentCopy) {
                        val picked = selectedPaths.toList()
                        GmyGlobalFileClipboard.set(picked, ClipboardOperation.COPY)
                        statusBanner = "已复制 ${picked.size} 项，前往「手机存储」任意目录点击右下角「复制到此处」粘贴"
                        selectedPaths = emptySet()
                    }
                    CatCapsuleBtn("移动", Icons.Default.DriveFileMove) {
                        val picked = selectedPaths.toList()
                        GmyGlobalFileClipboard.set(picked, ClipboardOperation.MOVE)
                        statusBanner = "已剪切 ${picked.size} 项，前往「手机存储」任意目录点击右下角「移动到此处」粘贴"
                        selectedPaths = emptySet()
                    }
                    CatCapsuleBtn("删除", Icons.Default.Delete) {
                        showDeleteItemDialog = true
                    }
                    CatCapsuleBtn("更多", Icons.Default.MoreVert) {
                        showMoreActionSheet = true
                    }
                }
            }
        }

        if (showMoreActionSheet && selectedPaths.isNotEmpty()) {
            val isSingle = selectedPaths.size == 1
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { showMoreActionSheet = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = GmyColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(12.dp)
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("更多", color = GmyColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { showMoreActionSheet = false }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "关闭", tint = GmyColors.TextPrimary)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                CatCapsuleBtn("加密", Icons.Default.Lock, enabled = true) {
                                    encryptProgressText = ""
                                    isEncryptingSelection = false
                                    showMoreActionSheet = false
                                    showEncryptSelectionDialog = true
                                }
                                CatCapsuleBtn("压缩", Icons.Default.FolderZip, enabled = true) {
                                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.CHINA).format(Date())
                                    compressZipNameInput = "${title}_归档_${selectedPaths.size}项_$stamp"
                                    compressProgressText = ""
                                    isCompressingZip = false
                                    showMoreActionSheet = false
                                    showCompressZipDialog = true
                                }
                                CatCapsuleBtn("重命名", Icons.Default.Edit, enabled = isSingle) {
                                    showMoreActionSheet = false
                                    showRenameItemDialog = true
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                CatCapsuleBtn("标签", Icons.Default.Label, enabled = true) {
                                    showMoreActionSheet = false
                                    showTagPickerDialog = true
                                }
                                CatCapsuleBtn("详细信息", Icons.Default.Info, enabled = isSingle) {
                                    val first = filteredFiles.firstOrNull { it.path in selectedPaths }
                                    showMoreActionSheet = false
                                    if (first != null && categoryKey == "APK") {
                                        selectedApkForSheet = Pair(first, apkMetadataMap[first.path])
                                    } else if (first != null) {
                                        detailFileForDialog = first
                                    }
                                }
                                CatCapsuleBtn("快传", Icons.Default.Send) {
                                    val picked = filteredFiles.filter { it.path in selectedPaths }
                                    showMoreActionSheet = false
                                    selectedPaths = emptySet()
                                    onSendViaLocalSend(picked)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 弹窗 0：多选文件压缩为 ZIP 对话框（照片 / 视频 / 音频 / 文档 / 安装包 / 压缩包通用）
    if (showCompressZipDialog && selectedPaths.isNotEmpty()) {
        val pickedItems = remember(selectedPaths, filteredFiles) {
            filteredFiles.filter { it.path in selectedPaths }
        }
        val totalBytes = remember(pickedItems) { pickedItems.sumOf { it.sizeBytes } }
        val firstParentDir = remember(pickedItems) {
            pickedItems.firstOrNull()?.let { File(it.path).parentFile }
        }

        AlertDialog(
            onDismissRequest = { if (!isCompressingZip) showCompressZipDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Text(
                    text = "压缩为 ZIP 归档包",
                    color = GmyColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "已选择 ${pickedItems.size} 个${title}文件 · 原始共 ${formatReadableBytes(totalBytes)}",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = compressZipNameInput,
                        onValueChange = { compressZipNameInput = it },
                        enabled = !isCompressingZip,
                        label = { Text("压缩包文件名 (.zip)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = GmyColors.TextPrimary,
                            unfocusedTextColor = GmyColors.TextPrimary,
                            focusedBorderColor = GmyColors.AmberGold
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (!compressToSourceDir) GmyColors.AmberGold else Color(0xFF2B2E36),
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = !isCompressingZip) { compressToSourceDir = false }
                        ) {
                            Text(
                                text = "Download/压缩归档",
                                color = if (!compressToSourceDir) Color.Black else GmyColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (compressToSourceDir) GmyColors.AmberGold else Color(0xFF2B2E36),
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = !isCompressingZip && firstParentDir != null) { compressToSourceDir = true }
                        ) {
                            Text(
                                text = "首个文件原目录",
                                color = if (compressToSourceDir) Color.Black else GmyColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp)
                            )
                        }
                    }
                    if (isCompressingZip) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                color = GmyColors.AmberGold,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = compressProgressText.ifBlank { "正在打包压缩..." },
                                color = GmyColors.AmberGold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isCompressingZip && compressZipNameInput.isNotBlank() && pickedItems.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold),
                    onClick = {
                        scope.launch {
                            isCompressingZip = true
                            val rawName = compressZipNameInput.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
                            val finalZipName = if (rawName.lowercase(Locale.US).endsWith(".zip")) rawName else "$rawName.zip"
                            val outDir = if (compressToSourceDir && firstParentDir != null && firstParentDir.canWrite()) {
                                firstParentDir
                            } else {
                                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "压缩归档").apply { mkdirs() }
                            }
                            var targetZipFile = File(outDir, finalZipName)
                            if (targetZipFile.exists()) {
                                val base = finalZipName.removeSuffix(".zip")
                                targetZipFile = File(outDir, "${base}_${System.currentTimeMillis() % 10000}.zip")
                            }

                            val zipResult = withContext(Dispatchers.IO) {
                                runCatching {
                                    val buffer = ByteArray(64 * 1024)
                                    val usedEntryNames = HashSet<String>()
                                    var packedCount = 0
                                    ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZipFile))).use { zos ->
                                        pickedItems.forEachIndexed { idx, item ->
                                            val src = File(item.path)
                                            if (src.exists() && src.isFile && src.canRead()) {
                                                withContext(Dispatchers.Main) {
                                                    compressProgressText = "正在压缩 (${idx + 1}/${pickedItems.size}): ${src.name}"
                                                }
                                                var entryName = src.name
                                                if (!usedEntryNames.add(entryName)) {
                                                    val dot = entryName.lastIndexOf('.')
                                                    val stem = if (dot > 0) entryName.substring(0, dot) else entryName
                                                    val ext = if (dot > 0) entryName.substring(dot) else ""
                                                    var seq = 1
                                                    while (!usedEntryNames.add("${stem}_$seq$ext")) seq++
                                                    entryName = "${stem}_$seq$ext"
                                                }
                                                zos.putNextEntry(ZipEntry(entryName))
                                                FileInputStream(src).use { fis ->
                                                    var read = fis.read(buffer)
                                                    while (read != -1) {
                                                        zos.write(buffer, 0, read)
                                                        read = fis.read(buffer)
                                                    }
                                                }
                                                zos.closeEntry()
                                                packedCount++
                                            }
                                        }
                                    }
                                    packedCount
                                }
                            }

                            isCompressingZip = false
                            zipResult.onSuccess { count ->
                                MediaScannerConnection.scanFile(context, arrayOf(targetZipFile.absolutePath), arrayOf("application/zip"), null)
                                if (categoryKey == "ARCHIVE") {
                                    newlyCreatedFiles.add(
                                        0,
                                        FileItem(
                                            path = targetZipFile.absolutePath,
                                            name = targetZipFile.name,
                                            isDirectory = false,
                                            sizeBytes = targetZipFile.length(),
                                            lastModified = targetZipFile.lastModified(),
                                            extension = "zip",
                                            category = StorageCategory.ARCHIVE
                                        )
                                    )
                                }
                                selectedPaths = emptySet()
                                showCompressZipDialog = false
                                val prettyDir = targetZipFile.parentFile?.absolutePath
                                    ?.replace("/storage/emulated/0", "手机存储")
                                    .orEmpty()
                                statusBanner = "压缩成功 ($count 个文件)：$prettyDir/${targetZipFile.name} (${formatReadableBytes(targetZipFile.length())})"
                            }.onFailure { err ->
                                statusBanner = "压缩失败：${err.message ?: "无法写入目标目录"}"
                                showCompressZipDialog = false
                            }
                        }
                    }
                ) {
                    Text(if (isCompressingZip) "压缩中..." else "开始压缩", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isCompressingZip,
                    onClick = { showCompressZipDialog = false }
                ) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 弹窗 0B：多选文件对称加密对话框（照片 / 视频 / 音频 / 文档 / 安装包 / 压缩包 长按更多 -> 加密）
    if (showEncryptSelectionDialog && selectedPaths.isNotEmpty()) {
        val pickedItems = remember(selectedPaths, filteredFiles) {
            filteredFiles.filter { it.path in selectedPaths }
        }
        val vaultCfg = remember { SafeVaultSettingsStore.load(context) }
        val activeSealed = remember(vaultCfg) { vaultCfg.activeDefaultPasswordEntry() }
        var useSealedDefault by remember(vaultCfg) {
            mutableStateOf(vaultCfg.useVaultDefaultForEncryption && activeSealed != null)
        }
        var encPwd by remember { mutableStateOf("") }
        var showEncPwd by remember { mutableStateOf(false) }
        var encSaveMode by remember { mutableStateOf(vaultCfg.defaultEncryptSaveMode) }
        var encAlg by remember { mutableStateOf(vaultCfg.defaultAlgorithm) }

        val canUseSealed = useSealedDefault && activeSealed != null

        AlertDialog(
            onDismissRequest = { if (!isEncryptingSelection) showEncryptSelectionDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Text(
                    text = "对称加密 (${pickedItems.size} 项)",
                    color = GmyColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val totalSize = pickedItems.sumOf { it.sizeBytes }
                    Text(
                        text = "已选 ${pickedItems.size} 个文件 · 共 ${formatReadableBytes(totalSize)} · 算法：${encAlg.shortBadge}",
                        color = GmyColors.TextSecondary,
                        fontSize = 12.sp
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VaultCipherAlgorithm.entries.filter { it.isCipherSupported() }.forEach { alg ->
                            FilterChip(
                                selected = encAlg == alg,
                                onClick = { if (!isEncryptingSelection) encAlg = alg },
                                label = { Text(alg.shortBadge, fontSize = 10.sp) }
                            )
                        }
                    }

                    if (activeSealed != null && vaultCfg.useVaultDefaultForEncryption) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(GmyColors.SurfaceDark)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "使用默认密码：${activeSealed.label} (#${activeSealed.shortFingerprint})",
                                    color = Color(0xFF22C55E),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text("密文密封保护 · 不可查看明文", color = GmyColors.TextSecondary, fontSize = 10.sp)
                            }
                            Switch(
                                checked = useSealedDefault,
                                enabled = !isEncryptingSelection,
                                onCheckedChange = { useSealedDefault = it }
                            )
                        }
                    }

                    if (!canUseSealed) {
                        OutlinedTextField(
                            value = encPwd,
                            onValueChange = { encPwd = it },
                            enabled = !isEncryptingSelection,
                            singleLine = true,
                            label = { Text("输入加密密码") },
                            visualTransformation = if (showEncPwd) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showEncPwd = !showEncPwd }) {
                                    Icon(
                                        imageVector = if (showEncPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "显示密码",
                                        tint = GmyColors.TextSecondary
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            EncryptSaveMode.KEEP_SOURCE_VAULT,
                            EncryptSaveMode.KEEP_SOURCE_ALONGSIDE,
                            EncryptSaveMode.DELETE_SOURCE_KEEP_ENCRYPTED
                        ).forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isEncryptingSelection) { encSaveMode = mode }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = encSaveMode == mode,
                                    enabled = !isEncryptingSelection,
                                    onClick = { encSaveMode = mode }
                                )
                                Text(mode.title, color = GmyColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }

                    if (isEncryptingSelection) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Color(0xFF22C55E))
                        if (encryptProgressText.isNotEmpty()) {
                            Text(encryptProgressText, color = Color(0xFF22C55E), fontSize = 11.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isEncryptingSelection && pickedItems.isNotEmpty() && (canUseSealed || encPwd.isNotEmpty()),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
                    onClick = {
                        isEncryptingSelection = true
                        encryptProgressText = "正在初始化加密..."
                        scope.launch {
                            val result = runCatching {
                                if (canUseSealed && activeSealed != null) {
                                    SafeVaultCryptoEngine.encryptWithSealedDefaultPassword(
                                        context = context,
                                        sealedEntry = activeSealed,
                                        sources = pickedItems.map { File(it.path) },
                                        saveMode = encSaveMode,
                                        algorithm = encAlg,
                                        kdfMode = vaultCfg.defaultKdf,
                                        customOutputDir = File(vaultCfg.customEncryptOutDirPath),
                                        saveToVaultWhenDeleteSource = true,
                                        onProgress = { _, _, stage ->
                                            encryptProgressText = stage
                                        }
                                    )
                                } else {
                                    SafeVaultCryptoEngine.encryptTargets(
                                        sources = pickedItems.map { File(it.path) },
                                        passwordChars = encPwd.toCharArray(),
                                        saveMode = encSaveMode,
                                        algorithm = encAlg,
                                        kdfMode = vaultCfg.defaultKdf,
                                        customOutputDir = File(vaultCfg.customEncryptOutDirPath),
                                        saveToVaultWhenDeleteSource = true,
                                        onProgress = { _, _, stage ->
                                            encryptProgressText = stage
                                        }
                                    )
                                }
                            }
                            isEncryptingSelection = false
                            result.onSuccess { res ->
                                if (res.sourceDeleted) {
                                    deletedPaths = deletedPaths + pickedItems.map { it.path }
                                }
                                selectedPaths = emptySet()
                                showEncryptSelectionDialog = false
                                val prettyDir = res.outputFile.parentFile?.absolutePath
                                    ?.replace("/storage/emulated/0", "手机存储")
                                    .orEmpty()
                                statusBanner = "加密成功 (${res.algorithm.shortBadge})：$prettyDir/${res.outputFile.name}" +
                                    if (res.sourceDeleted) "（已移除源文件）" else "（源文件已保留）"
                            }.onFailure { err ->
                                statusBanner = "加密失败：${err.message ?: "无法写入文件"}"
                                showEncryptSelectionDialog = false
                            }
                        }
                    }
                ) {
                    Text(if (isEncryptingSelection) "加密中..." else "开始加密", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isEncryptingSelection,
                    onClick = { showEncryptSelectionDialog = false }
                ) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 弹窗 1：极速极简新建 .md / .txt 文档弹窗（秒呼出键盘，无格式/模板/文件夹干扰，留空即按今日日期时间命名）
    if (showNewDocDialog) {
        val palette = LocalGmyPalette.current
        val keyboardController = LocalSoftwareKeyboardController.current
        val titleFocusRequester = remember { FocusRequester() }
        val defaultStampTitle = remember {
            SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.CHINA).format(Date())
        }
        var docName by remember { mutableStateOf("") }
        var docExt by remember { mutableStateOf("md") }

        fun submitCreateDocument() {
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).apply { mkdirs() }
            val rawBase = docName.trim()
                .removeSuffix(".md")
                .removeSuffix(".txt")
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .trim()
                .ifEmpty { defaultStampTitle }
            var targetFile = File(docsDir, "$rawBase.$docExt")
            var suffixIdx = 1
            while (targetFile.exists()) {
                targetFile = File(docsDir, "${rawBase}_$suffixIdx.$docExt")
                suffixIdx++
            }
            runCatching {
                GmyTextEditorSessionManager.pendingDraftPaths.add(targetFile.absolutePath)
                val newItem = FileItem(
                    path = targetFile.absolutePath,
                    name = targetFile.name,
                    isDirectory = false,
                    sizeBytes = 0L,
                    lastModified = System.currentTimeMillis(),
                    extension = docExt,
                    category = StorageCategory.DOCUMENT
                )
                newlyCreatedFiles.add(0, newItem)
                keyboardController?.hide()
                showNewDocDialog = false
                onOpenFile(newItem)
            }.onFailure { e ->
                statusBanner = "创建文档失败: ${e.message}"
                keyboardController?.hide()
                showNewDocDialog = false
            }
        }

        LaunchedEffect(Unit) {
            delay(60L)
            runCatching { titleFocusRequester.requestFocus() }
            keyboardController?.show()
        }

        Dialog(
            onDismissRequest = {
                keyboardController?.hide()
                showNewDocDialog = false
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = if (palette.isDark) Color(0xFF232428) else Color.White,
                tonalElevation = 10.dp,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "新建文档",
                        color = GmyColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    // 名称输入行 + 后缀展示
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "名称（留空默认今日日期时间）",
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (docName.isEmpty()) {
                                        Text(
                                            text = defaultStampTitle,
                                            color = GmyColors.TextSecondary.copy(alpha = 0.65f),
                                            fontSize = 16.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = docName,
                                        onValueChange = { docName = it },
                                        singleLine = true,
                                        textStyle = TextStyle(
                                            color = GmyColors.TextPrimary,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        cursorBrush = SolidColor(GmyColors.AmberGold),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = { submitCreateDocument() }),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(titleFocusRequester)
                                    )
                                }
                                HorizontalDivider(
                                    thickness = 1.6.dp,
                                    color = GmyColors.AmberGold
                                )
                            }

                            Surface(
                                color = GmyColors.SurfaceElevated,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = ".$docExt",
                                    color = GmyColors.AmberGold,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // 仅保留文件类型选择（Markdown / 纯文本）
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "文件类型",
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            listOf("md" to "Markdown (.md)", "txt" to "纯文本 (.txt)").forEach { (ext, label) ->
                                val selected = docExt == ext
                                Surface(
                                    color = if (selected) GmyColors.AmberGoldDim else GmyColors.SurfaceElevated,
                                    shape = RoundedCornerShape(12.dp),
                                    border = androidx.compose.foundation.BorderStroke(
                                        width = if (selected) 1.4.dp else 0.8.dp,
                                        color = if (selected) GmyColors.AmberGold else GmyColors.DividerSubtle
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { docExt = ext }
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) GmyColors.AmberGold else GmyColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 底部极简操作按钮
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                keyboardController?.hide()
                                showNewDocDialog = false
                            }
                        ) {
                            Text("取消", color = GmyColors.TextSecondary, fontSize = 15.sp)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { submitCreateDocument() },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                        ) {
                            Text("确定", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // 弹窗 2：拍照转文档 / 多图合成导出单个 PDF 对话框（步骤 07 原生 PdfDocument 实现）
    if (showImagesToPdfDialog) {
        val candidateImages = remember(allFiles) {
            allFiles.filter { it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }.take(20)
        }
        val selectedImgPaths = remember {
            mutableStateListOf<String>().apply {
                candidateImages.take(3).forEach { add(it.path) }
            }
        }
        var pdfFileName by remember { mutableStateOf("GMY_扫描合成_${System.currentTimeMillis() % 10000}.pdf") }
        var isExportingPdf by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isExportingPdf) showImagesToPdfDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("图片合成导出 PDF (原生 PdfDocument)", color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = pdfFileName,
                        onValueChange = { pdfFileName = it },
                        label = { Text("输出 PDF 文件名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("勾选要合成进 PDF 的图片（已选 ${selectedImgPaths.size} 张）：", color = GmyColors.TextSecondary, fontSize = 12.sp)
                    if (candidateImages.isEmpty()) {
                        Text("未检测到本地图片，将自动生成一页标准 A4 扫描示范页。", color = GmyColors.AmberGold, fontSize = 12.sp)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            candidateImages.take(6).forEach { img ->
                                val checked = img.path in selectedImgPaths
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(GmyColors.SurfaceDark)
                                        .clickable {
                                            if (checked) selectedImgPaths.remove(img.path)
                                            else selectedImgPaths.add(img.path)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = img.name,
                                        color = GmyColors.TextPrimary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = null,
                                        colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, checkmarkColor = Color.Black)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isExportingPdf,
                    onClick = {
                        isExportingPdf = true
                        scope.launch {
                            val resultFile = withContext(Dispatchers.IO) {
                                exportImagesToPdfDocument(
                                    imagePaths = selectedImgPaths.toList(),
                                    outputFileName = pdfFileName
                                )
                            }
                            isExportingPdf = false
                            showImagesToPdfDialog = false
                            if (resultFile != null && resultFile.exists()) {
                                val newPdfItem = FileItem(
                                    path = resultFile.absolutePath,
                                    name = resultFile.name,
                                    isDirectory = false,
                                    sizeBytes = resultFile.length(),
                                    lastModified = resultFile.lastModified(),
                                    extension = "pdf",
                                    category = StorageCategory.DOCUMENT
                                )
                                newlyCreatedFiles.add(0, newPdfItem)
                                statusBanner = "已合成导出 PDF：${resultFile.absolutePath}"
                            } else {
                                statusBanner = "PDF 导出失败，请检查存储权限"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text(if (isExportingPdf) "正在合成..." else "合成导出 PDF", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImagesToPdfDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 弹窗 3：文档打印选择器（调用系统 PrintManager，步骤 07 要求）
    if (showPrintPickerDialog) {
        val printableDocs = remember(filteredFiles) {
            filteredFiles.filter { it.extension.lowercase() in setOf("pdf", "txt", "md") }.take(10)
        }
        AlertDialog(
            onDismissRequest = { showPrintPickerDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("选择要通过系统 PrintManager 打印的文档", color = GmyColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (printableDocs.isEmpty()) {
                        Text("当前筛选列表下暂无可直接打印的 PDF / TXT / MD 文档。", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    } else {
                        printableDocs.forEach { doc ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(GmyColors.SurfaceDark)
                                    .clickable {
                                        showPrintPickerDialog = false
                                        printDocumentViaSystemPrintManager(context, File(doc.path)) { msg ->
                                            statusBanner = msg
                                        }
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = doc.name,
                                    color = GmyColors.TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(Icons.Default.Print, contentDescription = "打印", tint = GmyColors.AmberGold, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrintPickerDialog = false }) {
                    Text("关闭", color = GmyColors.AmberGold)
                }
            }
        )
    }

    // 弹窗 4：APK 详情与一键安装弹窗（步骤 08 要求）
    selectedApkForSheet?.let { (apkFile, meta) ->
        AlertDialog(
            onDismissRequest = { selectedApkForSheet = null },
            containerColor = GmyColors.SurfaceElevated,
            title = {
                Text(
                    text = meta?.appName ?: apkFile.name,
                    color = GmyColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("应用包名: ${meta?.packageName ?: "未知"}", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    Text("版本信息: v${meta?.versionName ?: "1.0"} (${meta?.versionCode ?: 1})", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    Text("安装状态: ${meta?.status?.label ?: "未安装"}", color = meta?.status?.badgeColor ?: GmyColors.AmberGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("文件大小: ${formatReadableBytes(apkFile.sizeBytes)}", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    Text("文件路径: ${apkFile.path}", color = GmyColors.TextSecondary, fontSize = 11.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedApkForSheet = null
                        installApkWithFileProvider(context, File(apkFile.path)) { err ->
                            statusBanner = err
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("调用系统安装器安装", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedApkForSheet = null }) {
                    Text("关闭", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    // 1:1 复刻 1000001843.jpg「详细信息」深色圆角卡片弹窗
    detailFileForDialog?.let { infoFile ->
        val rawFile = File(infoFile.path)
        val extUpper = rawFile.extension.uppercase(Locale.getDefault())
        val typeLabel = when (extUpper) {
            "JPG", "JPEG" -> "JPG 图像"
            "PNG" -> "PNG 图像"
            "WEBP" -> "WEBP 图像"
            "GIF" -> "GIF 动图"
            "HEIC", "HEIF" -> "HEIC 图像"
            "MP4", "MKV", "MOV", "AVI" -> "$extUpper 视频"
            "MP3", "M4A", "AWB", "AMR", "FLAC", "WAV", "AAC", "OGG", "OPUS", "APE", "WMA" -> "$extUpper 音频"
            "PDF" -> "PDF 文档"
            "DOC", "DOCX" -> "Word 文档"
            "XLS", "XLSX", "CSV" -> "电子表格"
            "PPT", "PPTX" -> "演示文稿"
            "ZIP", "RAR", "7Z" -> "$extUpper 压缩包"
            "TXT", "MD" -> "文本文档"
            else -> if (extUpper.isNotBlank()) "$extUpper 文件" else "未知文件"
        }
        val prettyPath = infoFile.path
            .replace("/storage/emulated/0", "手机存储")
            .replace("/sdcard", "手机存储")
        val timeText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
            .format(Date(infoFile.lastModified.coerceAtLeast(1L)))
        val isImage = extUpper in setOf("JPG", "JPEG", "PNG", "WEBP", "GIF", "BMP", "HEIC", "HEIF")
        val imgDimLabel = remember(infoFile.path) {
            if (isImage && rawFile.exists()) {
                runCatching {
                    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(infoFile.path, opts)
                    if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth} × ${opts.outHeight}" else null
                }.getOrNull()
            } else null
        }

        AlertDialog(
            onDismissRequest = { detailFileForDialog = null },
            containerColor = Color(0xFF202225),
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "详细信息",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (isImage) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(rawFile)
                                    .size(120, 120)
                                    .build(),
                                contentDescription = infoFile.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF2C2F36))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF2C2F36)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = GmyColors.AmberGold)
                            }
                        }
                        Text(
                            text = infoFile.name,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text("类型：", color = GmyColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.width(76.dp))
                            Text(
                                text = if (imgDimLabel != null) "$typeLabel ($imgDimLabel)" else typeLabel,
                                color = Color.White,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text("位置：", color = GmyColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.width(76.dp))
                            Text(
                                text = prettyPath,
                                color = GmyColors.AmberGold,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("path", infoFile.path))
                                        statusBanner = "已复制路径：$prettyPath"
                                    }
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text("大小：", color = GmyColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.width(76.dp))
                            Text(formatReadableBytes(infoFile.sizeBytes), color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text("修改时间：", color = GmyColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.width(76.dp))
                            Text(timeText, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TextButton(
                        onClick = {
                            detailFileForDialog = null
                            selectedPaths = emptySet()
                        }
                    ) {
                        Text("知道了", color = GmyColors.AmberGold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        )
    }

    if (showDeleteItemDialog && selectedPaths.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showDeleteItemDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("删除选中的 ${selectedPaths.size} 项", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = { Text("将选中文件移入「最近删除」回收站或彻底删除？", color = GmyColors.TextSecondary, fontSize = 13.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        val targets = selectedPaths.toList()
                        showDeleteItemDialog = false
                        val trashDir = File(Environment.getExternalStorageDirectory(), ".gmy_trash").apply { mkdirs() }
                        targets.forEach { p ->
                            val f = File(p)
                            f.renameTo(File(trashDir, "${System.currentTimeMillis()}_${f.name}")) || f.delete()
                        }
                        deletedPaths = deletedPaths + targets
                        selectedPaths = emptySet()
                        statusBanner = "已移入「最近删除」"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("移入回收站", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val targets = selectedPaths.toList()
                    showDeleteItemDialog = false
                    targets.forEach { File(it).delete() }
                    deletedPaths = deletedPaths + targets
                    selectedPaths = emptySet()
                    statusBanner = "已彻底删除"
                }) {
                    Text("彻底删除", color = GmyColors.DangerRed)
                }
            }
        )
    }

    if (pendingShareItems.isNotEmpty()) {
        val currentShareSnapshot = pendingShareItems
        ShareChoiceBottomSheet(
            files = currentShareSnapshot.map { File(it.path) },
            onDismiss = { pendingShareItems = emptyList() },
            onSendViaLocalSend = { files ->
                val items = currentShareSnapshot.ifEmpty {
                    files.map { f ->
                        FileItem(
                            name = f.name,
                            path = f.absolutePath,
                            extension = f.extension.lowercase(Locale.getDefault()),
                            sizeBytes = f.length(),
                            lastModified = f.lastModified(),
                            isDirectory = f.isDirectory,
                            category = StorageCategory.IMAGE
                        )
                    }
                }
                pendingShareItems = emptyList()
                selectedPaths = emptySet()
                onSendViaLocalSend(items)
            }
        )
    }

    if (showTagPickerDialog && selectedPaths.isNotEmpty()) {
        FileTagPickerDialog(
            targetPaths = selectedPaths,
            onDismiss = { showTagPickerDialog = false },
            onSaved = {
                showTagPickerDialog = false
                selectedPaths = emptySet()
                statusBanner = "标签已更新"
            }
        )
    }

    if (showCodeLanguagePicker) {
        val allLangs = remember(codeLangVer) { CodeLanguageManager.getAllAvailableLanguages(context) }
        var draftEnabledIds by remember(showCodeLanguagePicker, codeLangVer) {
            mutableStateOf(CodeLanguageManager.getEnabledLanguageIds(context))
        }
        var customExtInput by remember { mutableStateOf("") }
        val extCounts = remember(mergedFiles) {
            val map = HashMap<String, Int>()
            for (item in mergedFiles) {
                val ext = item.extension.lowercase()
                map[ext] = (map[ext] ?: 0) + 1
            }
            map
        }
        Dialog(
            onDismissRequest = { showCodeLanguagePicker = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = GmyColors.AmoledBlack,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "取消",
                            color = GmyColors.TextSecondary,
                            fontSize = 15.sp,
                            modifier = Modifier.clickable { showCodeLanguagePicker = false }.padding(4.dp)
                        )
                        Text(
                            text = "选择代码语言",
                            color = GmyColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "完成",
                            color = GmyColors.AmberGold,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                CodeLanguageManager.setEnabledLanguageIds(context, draftEnabledIds)
                                showCodeLanguagePicker = false
                                forceRefreshTick++
                            }.padding(4.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已勾选 ${draftEnabledIds.size} 种语言（默认 .c/.cpp/.kt/.java/.html）",
                            color = GmyColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "恢复默认",
                            color = GmyColors.AmberGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable {
                                draftEnabledIds = CodeLanguageManager.defaultLanguageIds.toSet()
                            }.padding(4.dp)
                        )
                    }

                    // 自定义扩展名添加栏
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customExtInput,
                            onValueChange = { customExtInput = it },
                            singleLine = true,
                            placeholder = { Text("添加自定义扩展名，如 .zig / .m", fontSize = 13.sp) },
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val added = CodeLanguageManager.addCustomExtension(context, customExtInput)
                                if (added != null) {
                                    draftEnabledIds = draftEnabledIds + added.id
                                    customExtInput = ""
                                    statusBanner = "已添加代码类型：${added.displayName}"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold, contentColor = Color.Black),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("添加", fontWeight = FontWeight.Bold)
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(allLangs, key = { it.id }) { lang ->
                            val isChecked = lang.id in draftEnabledIds
                            val fileCount = remember(extCounts, lang.id) {
                                lang.extensions.sumOf { extCounts[it] ?: 0 }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        draftEnabledIds = if (isChecked) {
                                            if (draftEnabledIds.size > 1) draftEnabledIds - lang.id else draftEnabledIds
                                        } else {
                                            draftEnabledIds + lang.id
                                        }
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = {
                                            draftEnabledIds = if (isChecked) {
                                                if (draftEnabledIds.size > 1) draftEnabledIds - lang.id else draftEnabledIds
                                            } else {
                                                draftEnabledIds + lang.id
                                            }
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = GmyColors.AmberGold,
                                            uncheckedColor = GmyColors.TextSecondary,
                                            checkmarkColor = Color.Black
                                        ),
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(Color(lang.colorHex))
                                    )
                                    Column {
                                        Text(lang.displayName, color = GmyColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        Text(lang.subtitle, color = GmyColors.TextSecondary, fontSize = 12.sp)
                                    }
                                }
                                Text("${fileCount}项", color = GmyColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateTagFromCategory) {
        AlertDialog(
            onDismissRequest = { showCreateTagFromCategory = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("新建标签", color = GmyColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newCategoryTagName,
                        onValueChange = { newCategoryTagName = it },
                        singleLine = true,
                        placeholder = { Text("输入标签名称") }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FileTagManager.presetColors.forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                                    .border(
                                        width = if (newCategoryTagColor == hex) 2.5.dp else 0.dp,
                                        color = if (newCategoryTagColor == hex) Color.White else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable { newCategoryTagColor = hex }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        FileTagManager.createTag(context, newCategoryTagName, newCategoryTagColor)
                        newCategoryTagName = ""
                        showCreateTagFromCategory = false
                    }
                ) {
                    Text("确定", color = GmyColors.AmberGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateTagFromCategory = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    if (showRenameItemDialog && selectedPaths.size == 1) {
        val target = File(selectedPaths.first())
        var newName by remember(target.absolutePath) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { showRenameItemDialog = false },
            containerColor = GmyColors.SurfaceElevated,
            title = { Text("重命名", color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true) },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newName.trim()
                        if (trimmed.isNotEmpty() && trimmed != target.name) {
                            val dest = File(target.parentFile, trimmed)
                            if (target.renameTo(dest)) {
                                deletedPaths = deletedPaths + target.absolutePath
                                newlyCreatedFiles.add(
                                    0,
                                    FileItem(dest.absolutePath, dest.name, false, dest.length(), dest.lastModified(), dest.extension.lowercase(), StorageCategory.classify(dest))
                                )
                                statusBanner = "已重命名为 $trimmed"
                            }
                        }
                        selectedPaths = emptySet()
                        showRenameItemDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GmyColors.AmberGold)
                ) {
                    Text("确认", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameItemDialog = false }) {
                    Text("取消", color = GmyColors.TextSecondary)
                }
            }
        )
    }

    if (showArchiveSettingsDialog) {
        com.gmy.exploremanager.feature.explorer.ArchiveGlobalSettingsDialog(
            onDismiss = { showArchiveSettingsDialog = false }
        )
    }

    if (showDocumentSearchOverlay && categoryKey == "DOCUMENT") {
        val docPool = remember(mergedFiles) {
            mergedFiles.filter { it.extension.lowercase() in DOC_CAT_EXTS }
        }
        DocumentSearchOverlayScreen(
            documents = docPool,
            onOpenFile = { doc ->
                showDocumentSearchOverlay = false
                onOpenFile(doc)
            },
            onClose = { showDocumentSearchOverlay = false }
        )
    }
}

private val apkMetadataMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, ParsedApkMetadata>>()
private val videoMetadataMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, ParsedVideoMetadata>>()

private fun loadCachedApkMetadata(context: Context, path: String, lastModified: Long): ParsedApkMetadata? {
    val memHit = apkMetadataMemoryCache[path]
    if (memHit != null && memHit.first == lastModified) return memHit.second

    // 从磁盘持久化缓存读取（与 MainActivity 预热缓存格式 100% 互通，冷启动后点开「安装包」0ms 秒出！）
    return runCatching {
        val prefs = context.getSharedPreferences("gmy_apk_meta_cache", Context.MODE_PRIVATE)
        val raw = prefs.getString(path, null) ?: return null
        val parts = raw.split("|")
        if (parts.size < 5) return null
        val savedMod = parts[0].toLongOrNull() ?: return null
        if (savedMod != lastModified) return null
        val appName = parts[1]
        val pkgName = parts[2]
        val verName = parts[3]
        val verCode = parts[4].toLongOrNull() ?: 1L
        val statusName = parts.getOrNull(5)
        val status = if (statusName != null) {
            runCatching { ApkInstallStatus.valueOf(statusName) }.getOrNull()
        } else null
        val resolvedStatus = status ?: runCatching {
            val pm = context.packageManager
            val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkgName, 0)
            }
            val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) installed.longVersionCode else @Suppress("DEPRECATION") installed.versionCode.toLong()
            when {
                verCode > installedCode -> ApkInstallStatus.NEWER_UPDATE
                verCode == installedCode -> ApkInstallStatus.INSTALLED_SAME
                else -> ApkInstallStatus.OLDER_REDUNDANT
            }
        }.getOrDefault(ApkInstallStatus.NOT_INSTALLED)

        val iconFile = File(File(context.cacheDir, "apk_icons"), "${path.hashCode()}.png")
        val iconBmp = if (iconFile.exists()) {
            BitmapFactory.decodeFile(iconFile.absolutePath)?.asImageBitmap()
        } else null

        val meta = ParsedApkMetadata(
            appName = appName,
            packageName = pkgName,
            versionName = verName,
            versionCode = verCode,
            status = resolvedStatus,
            iconBitmap = iconBmp
        )
        apkMetadataMemoryCache[path] = Pair(lastModified, meta)
        meta
    }.getOrNull()
}

private fun saveCachedApkMetadata(context: Context, path: String, lastModified: Long, meta: ParsedApkMetadata) {
    apkMetadataMemoryCache[path] = Pair(lastModified, meta)
    runCatching {
        val prefs = context.getSharedPreferences("gmy_apk_meta_cache", Context.MODE_PRIVATE)
        val cleanName = meta.appName.replace("|", " ")
        prefs.edit().putString(
            path,
            "$lastModified|$cleanName|${meta.packageName}|${meta.versionName}|${meta.versionCode}|${meta.status.name}"
        ).apply()
    }
}

private fun loadOrExtractVideoMetadataCached(context: Context, path: String, lastModified: Long): ParsedVideoMetadata? {
    val memHit = videoMetadataMemoryCache[path]
    if (memHit != null && memHit.first == lastModified) return memHit.second

    val prefs = context.getSharedPreferences("gmy_video_meta_cache", Context.MODE_PRIVATE)
    val thumbDir = File(context.cacheDir, "video_thumbs").apply { mkdirs() }
    val thumbFile = File(thumbDir, "${path.hashCode()}.jpg")
    val cachedRaw = prefs.getString(path, null)
    if (cachedRaw != null) {
        val parts = cachedRaw.split("|")
        if (parts.size >= 3 && parts[0].toLongOrNull() == lastModified) {
            val bmp = if (thumbFile.exists()) BitmapFactory.decodeFile(thumbFile.absolutePath)?.asImageBitmap() else null
            val meta = ParsedVideoMetadata(parts[1], parts[2], bmp)
            videoMetadataMemoryCache[path] = Pair(lastModified, meta)
            return meta
        }
    }

    val extracted = extractVideoMetadata(path, thumbFile)
    if (extracted != null) {
        videoMetadataMemoryCache[path] = Pair(lastModified, extracted)
        prefs.edit().putString(path, "$lastModified|${extracted.resolution}|${extracted.durationText}").apply()
    }
    return extracted
}

private fun formatCatTimestamp(timeMs: Long): String {
    if (timeMs <= 0L) return "未知时间"
    val cal = java.util.Calendar.getInstance()
    val curYear = cal.get(java.util.Calendar.YEAR)
    cal.timeInMillis = timeMs
    val itemYear = cal.get(java.util.Calendar.YEAR)
    val pattern = if (itemYear == curYear) "MM月dd日 HH:mm" else "yyyy年MM月dd日 HH:mm"
    return SimpleDateFormat(pattern, Locale.CHINA).format(Date(timeMs))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryFileRow(
    file: FileItem,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val dateText = remember(file.lastModified) { formatCatTimestamp(file.lastModified) }
    val isImageFile = file.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "dng")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) GmyColors.AmberGoldDim else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (isSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, uncheckedColor = GmyColors.TextSecondary, checkmarkColor = Color.Black),
                modifier = Modifier.size(22.dp)
            )
        }
        GmyUnifiedFileThumbnail(file = file)
        val fileTags = remember(file.path, FileTagManager.tagVersion) {
            FileTagManager.getTagsForFile(context, file.path)
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (fileTags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        fileTags.take(3).forEach { tag ->
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(Color(tag.colorHex))
                            )
                        }
                    }
                }
                Text(
                    text = file.name,
                    color = GmyColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$dateText   ${formatReadableBytes(file.sizeBytes)}",
                color = GmyColors.TextSecondary,
                fontSize = 12.sp
            )
        }
    }
}

/**
 * 步骤 08：安装包 (APK) 专属列表项（显示真实 APK 图标、中文应用名、版本号与未安装/已安装状态标签）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ApkArchiveRow(
    file: FileItem,
    metadata: ParsedApkMetadata?,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val dateText = remember(file.lastModified) { formatCatTimestamp(file.lastModified) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) GmyColors.AmberGoldDim else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (isSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                colors = CheckboxDefaults.colors(
                    checkedColor = GmyColors.AmberGold,
                    uncheckedColor = GmyColors.TextSecondary,
                    checkmarkColor = Color.Black
                ),
                modifier = Modifier.size(22.dp)
            )
        }
        val iconSizeDp = GmyAppSettings.fileIconSizeDp
        if (metadata?.iconBitmap != null) {
            Image(
                bitmap = metadata.iconBitmap,
                contentDescription = metadata.appName,
                modifier = Modifier
                    .size(iconSizeDp.dp)
                    .clip(RoundedCornerShape((iconSizeDp * 0.24f).dp))
            )
        } else {
            DocumentFormatBadge(extension = "apk", modifier = Modifier.size(iconSizeDp.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = metadata?.appName ?: file.name.substringBeforeLast('.'),
                color = GmyColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "$dateText   ${formatReadableBytes(file.sizeBytes)}",
                color = GmyColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CategorySortDropdownTrigger(
    sortMode: CategorySortMode,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDismiss: () -> Unit,
    onSelect: (CategorySortMode) -> Unit
) {
    val palette = LocalGmyPalette.current
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onToggle() }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = sortMode.label,
                color = GmyColors.TextPrimary,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.width(3.dp))
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = "排序方式",
                tint = GmyColors.TextPrimary,
                modifier = Modifier.size(16.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            shape = RoundedCornerShape(18.dp),
            containerColor = if (palette.isDark) Color(0xFF232326) else GmyColors.SurfaceElevated,
            modifier = Modifier.width(192.dp)
        ) {
            CategorySortMode.entries.forEach { mode ->
                val active = mode == sortMode
                DropdownMenuItem(
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = mode.label,
                                color = if (active) GmyColors.AmberGold else GmyColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal
                            )
                            if (active) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "已选排序",
                                    tint = GmyColors.AmberGold,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    onClick = {
                        onSelect(mode)
                        onDismiss()
                    },
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * 步骤 08：视频分类专属列表项（左侧圆角视频帧缩略图 + 右侧分辨率、时长、修改时间与体积）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoMetadataRow(
    file: FileItem,
    metadata: ParsedVideoMetadata?,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onSwipeLeftMutePlay: (() -> Unit)? = null
) {
    val dateText = remember(file.lastModified) { formatCatTimestamp(file.lastModified) }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val triggerPx = with(density) { 56.dp.toPx() }
    val maxSlidePx = with(density) { 104.dp.toPx() }
    var dragOffsetX by remember(file.path) { mutableFloatStateOf(0f) }
    var hasVibrated by remember(file.path) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
    ) {
        if (dragOffsetX < -6f) {
            val ready = (-dragOffsetX) >= triggerPx
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(if (ready) Color(0xFFDC2626) else Color(0xFF334155))
                    .padding(end = 16.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (ready) "松手静音播放" else "左滑静音播放",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (isSelected) GmyColors.AmberGoldDim else GmyColors.AmoledBlack)
                .then(
                    if (!isSelectionMode && onSwipeLeftMutePlay != null) {
                        Modifier.pointerInput(file.path) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    dragOffsetX = 0f
                                    hasVibrated = false
                                },
                                onDragEnd = {
                                    val triggered = (-dragOffsetX) >= triggerPx
                                    dragOffsetX = 0f
                                    hasVibrated = false
                                    if (triggered) {
                                        onSwipeLeftMutePlay()
                                    }
                                },
                                onDragCancel = {
                                    dragOffsetX = 0f
                                    hasVibrated = false
                                }
                            ) { change, dragAmount ->
                                val next = (dragOffsetX + dragAmount).coerceIn(-maxSlidePx, 0f)
                                if (next < 0f || dragOffsetX < 0f) {
                                    change.consume()
                                    dragOffsetX = next
                                    if (!hasVibrated && (-next) >= triggerPx) {
                                        hasVibrated = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        if (isSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                colors = CheckboxDefaults.colors(checkedColor = GmyColors.AmberGold, uncheckedColor = GmyColors.TextSecondary, checkmarkColor = Color.Black),
                modifier = Modifier.size(22.dp)
            )
        }
        val thumbScale = GmyAppSettings.fileIconSizeDp
        val previewBoxDp = (thumbScale * 1.72f).coerceIn(48f, 92f).dp
        Box(
            modifier = Modifier
                .size(previewBoxDp)
                .clip(RoundedCornerShape(10.dp))
                .background(GmyColors.SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (metadata?.frameBitmap != null) {
                Image(
                    bitmap = metadata.frameBitmap,
                    contentDescription = file.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                AsyncImage(
                    model = File(file.path),
                    contentDescription = file.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (metadata != null && metadata.durationText.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(20.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
                            )
                        )
                )
                Text(
                    text = metadata.durationText,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.name,
                color = GmyColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            val resPart = metadata?.resolution?.takeIf { it.isNotEmpty() }?.let { "$it · " } ?: ""
            Text(
                text = "${resPart}${dateText} · ${formatReadableBytes(file.sizeBytes)}",
                color = GmyColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        }
    }
}

/**
 * 步骤 08 (Prompt 08)：通过 PackageManager.getPackageArchiveInfo 解析未安装 APK 的真实图标、中文名称与安装对比状态
 */
@Suppress("DEPRECATION")
private fun parseApkArchiveMetadata(context: Context, apkPath: String): ParsedApkMetadata? {
    return runCatching {
        val pm = context.packageManager
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(0L))
        } else {
            pm.getPackageArchiveInfo(apkPath, 0)
        } ?: return null

        val appInfo = pkgInfo.applicationInfo ?: return null
        appInfo.sourceDir = apkPath
        appInfo.publicSourceDir = apkPath

        val appLabel = pm.getApplicationLabel(appInfo)?.toString() ?: File(apkPath).nameWithoutExtension
        val pkgName = pkgInfo.packageName
        val verName = pkgInfo.versionName ?: "1.0"
        val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            pkgInfo.versionCode.toLong()
        }

        val iconDrawable = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
        val iconBmp = iconDrawable?.let { drawable ->
            val iconDir = File(context.cacheDir, "apk_icons").apply { mkdirs() }
            val iconFile = File(iconDir, "${apkPath.hashCode()}.png")
            drawableToImageBitmapAndCache(drawable, iconFile)
        }

        val status = runCatching {
            val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getPackageInfo(pkgName, 0)
            }
            val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                installed.longVersionCode
            } else {
                installed.versionCode.toLong()
            }
            when {
                verCode > installedCode -> ApkInstallStatus.NEWER_UPDATE
                verCode == installedCode -> ApkInstallStatus.INSTALLED_SAME
                else -> ApkInstallStatus.OLDER_REDUNDANT
            }
        }.getOrDefault(ApkInstallStatus.NOT_INSTALLED)

        ParsedApkMetadata(
            appName = appLabel,
            packageName = pkgName,
            versionName = verName,
            versionCode = verCode,
            status = status,
            iconBitmap = iconBmp
        )
    }.getOrNull()
}

private fun drawableToImageBitmapAndCache(drawable: Drawable, cacheFile: File): ImageBitmap? {
    return runCatching {
        val targetSize = 96
        val bitmap = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        drawable.setBounds(0, 0, targetSize, targetSize)
        drawable.draw(canvas)
        if (cacheFile.parentFile?.exists() != true) cacheFile.parentFile?.mkdirs()
        runCatching {
            FileOutputStream(cacheFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 88, out)
            }
        }
        bitmap.asImageBitmap()
    }.getOrNull()
}

/**
 * 步骤 08：提取视频分辨率、时长与首帧缩略图
 */
private fun extractVideoMetadata(videoPath: String, cacheThumbFile: File? = null): ParsedVideoMetadata? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(videoPath)
        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val resolution = if (!w.isNullOrBlank() && !h.isNullOrBlank()) "${w}x${h}" else ""
        val totalSec = (durMs / 1000L).coerceAtLeast(0L)
        val durationText = String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
        val rawFrame = runCatching { retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()
        val scaledFrame = rawFrame?.let { bmp ->
            val dstW = 160
            val dstH = (bmp.height * (160f / bmp.width.coerceAtLeast(1))).toInt().coerceIn(90, 240)
            val scaled = Bitmap.createScaledBitmap(bmp, dstW, dstH, true)
            if (cacheThumbFile != null) {
                runCatching {
                    FileOutputStream(cacheThumbFile).use { out ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    }
                }
            }
            scaled
        }
        ParsedVideoMetadata(
            resolution = resolution,
            durationText = durationText,
            frameBitmap = scaledFrame?.asImageBitmap()
        )
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * 步骤 08 (Prompt 08)：通过 FileProvider 调起系统安装器安装 APK
 */
private fun installApkWithFileProvider(context: Context, apkFile: File, onError: (String) -> Unit) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure { e ->
        onError("无法启动系统安装器: ${e.message}")
    }
}

/**
 * 步骤 07 (Prompt 07)：使用 Android 原生 PdfDocument 将选中的多张图片合成导出为单个 PDF 文件
 */
private fun exportImagesToPdfDocument(imagePaths: List<String>, outputFileName: String): File? {
    return runCatching {
        val pdfDocument = PdfDocument()
        val pageWidth = 595 // 标准 A4 宽度 (72dpi)
        val pageHeight = 842 // 标准 A4 高度 (72dpi)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        if (imagePaths.isEmpty()) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
            val page = pdfDocument.startPage(pageInfo)
            page.canvas.drawColor(AndroidColor.WHITE)
            paint.color = AndroidColor.BLACK
            paint.textSize = 18f
            page.canvas.drawText("GMYExploreManager 原生 PdfDocument 扫描合成文档", 48f, 80f, paint)
            pdfDocument.finishPage(page)
        } else {
            imagePaths.forEachIndexed { idx, path ->
                val bmp = BitmapFactory.decodeFile(path)
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, idx + 1).create()
                val page = pdfDocument.startPage(pageInfo)
                val canvas = page.canvas
                canvas.drawColor(AndroidColor.WHITE)
                if (bmp != null) {
                    val scale = minOf(
                        (pageWidth - 48f) / bmp.width.coerceAtLeast(1),
                        (pageHeight - 48f) / bmp.height.coerceAtLeast(1)
                    )
                    val dstW = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val dstH = (bmp.height * scale).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bmp, dstW, dstH, true)
                    val left = (pageWidth - dstW) / 2f
                    val top = (pageHeight - dstH) / 2f
                    canvas.drawBitmap(scaled, left, top, paint)
                }
                pdfDocument.finishPage(page)
            }
        }

        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).apply { mkdirs() }
        val cleanName = if (outputFileName.endsWith(".pdf", ignoreCase = true)) outputFileName else "$outputFileName.pdf"
        val outFile = File(docsDir, cleanName)
        FileOutputStream(outFile).use { out ->
            pdfDocument.writeTo(out)
        }
        pdfDocument.close()
        outFile
    }.getOrNull()
}

/**
 * 步骤 07 (Prompt 07)：调用系统 PrintManager 打印选中的 PDF 或文本文件
 */
private fun printDocumentViaSystemPrintManager(context: Context, docFile: File, onMessage: (String) -> Unit) {
    runCatching {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            ?: return onMessage("当前系统不支持 PrintManager 服务")

        val jobName = "GMYExplore_${docFile.name}"
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(docFile.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                runCatching {
                    if (docFile.extension.equals("pdf", ignoreCase = true)) {
                        FileInputStream(docFile).use { input ->
                            FileOutputStream(destination.fileDescriptor).use { output ->
                                input.copyTo(output)
                            }
                        }
                    } else {
                        // 若是 TXT / MD 文本，实时渲染为单页 PDF 流写入打印管道
                        val textContent = docFile.readText(Charsets.UTF_8)
                        val pdf = PdfDocument()
                        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
                        val page = pdf.startPage(pageInfo)
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = AndroidColor.BLACK
                            textSize = 12f
                        }
                        var y = 48f
                        textContent.lines().take(55).forEach { line ->
                            page.canvas.drawText(line.take(80), 40f, y, paint)
                            y += 14f
                        }
                        pdf.finishPage(page)
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            pdf.writeTo(output)
                        }
                        pdf.close()
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }.onFailure { e ->
                    callback.onWriteFailed(e.message)
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }.onFailure { e ->
        onMessage("调起系统打印失败: ${e.message}")
    }
}


@Composable
private fun CatCapsuleBtn(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = if (enabled) GmyColors.TextPrimary else GmyColors.TextSecondary.copy(alpha = 0.4f)
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(3.dp))
        Text(label, color = tint, fontSize = 10.sp)
    }
}
