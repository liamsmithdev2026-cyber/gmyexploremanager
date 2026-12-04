package com.gmy.exploremanager.feature.storage

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.gmy.exploremanager.ui.theme.GmyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 标准 JSON 导入弹窗（规则工坊 & 规则管理共用）：
 * 支持粘贴单条 JSON / JSON 数组、从剪贴板一键粘贴、或从本地 .json 文件选取导入。
 */
@Composable
fun JsonRuleUploadDialog(
    title: String = "上传 / 导入 JSON 规则",
    onDismiss: () -> Unit,
    onConfirmImport: (List<ExternalCleanerRuleJson>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rawJson by remember { mutableStateOf("") }

    val jsonFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                withContext(Dispatchers.Main) {
                    if (text.isNotBlank()) {
                        rawJson = text
                    } else {
                        Toast.makeText(context, "无法读取所选 JSON 文件", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val parseResult = remember(rawJson) {
        if (rawJson.isBlank()) null else CleanerRuleCodec.parseExternalJsonRules(rawJson)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceDark,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DataObject, null, tint = GmyColors.ElectricBlue)
                Spacer(Modifier.width(8.dp))
                Text(title, color = GmyColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "支持单条规则 {...} 或数组 [{...}]，标准字段：Name / Description / Paths / PackName / App / Regexes / Notice",
                    color = GmyColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clip.isNotBlank()) {
                                rawJson = clip
                            } else {
                                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.ContentPaste, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("粘贴剪贴板", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { jsonFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("选 .json 文件", fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it },
                    placeholder = {
                        Text(
                            """{"Description":"下载的程序包","App":true,"Name":"腾讯QQ 小程序包","Notice":0,"PackName":"com.tencent.mobileqq","Paths":["/storage/emulated/0/android/data/com.tencent.mobileqq/Tencent/wxminiapp"],"Regexes":[]}""",
                            fontSize = 11.sp
                        )
                    },
                    minLines = 5,
                    maxLines = 9,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                when {
                    parseResult == null -> Unit
                    parseResult.isSuccess -> {
                        val list = parseResult.getOrDefault(emptyList())
                        Surface(
                            color = Color(0xFF10B981).copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    "校验通过 · 解析到 ${list.size} 条规则",
                                    color = Color(0xFF34D399),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                list.take(3).forEach { item ->
                                    Text(
                                        "• ${item.Name} (${item.Paths.size}条路径, ${item.Regexes.size}条正则, 提醒=${item.Notice})",
                                        color = GmyColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    parseResult.isFailure -> {
                        Text(
                            "JSON 解析失败：${parseResult.exceptionOrNull()?.message ?: "格式错误"}",
                            color = Color(0xFFF87171),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val items = parseResult?.getOrNull() ?: return@Button
                    onConfirmImport(items)
                },
                enabled = parseResult?.isSuccess == true,
                colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue)
            ) {
                Text("确认上传导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 富交互「添加任务 / 编辑任务」全屏编辑器（严格对照用户截图与 JSON 字段结构）：
 * 任务名称 (Name) · 一些介绍 (Description) · 任务执行的路径 (Paths + 选取/分析) ·
 * 应用包名 (PackName + App开关 + 选取) · 正则匹配 (Regexes) · 提醒等级 (Notice 0..3) · 导入/导出 JSON
 */
@Composable
fun CleanerRuleTaskEditorScreen(
    pageTitle: String,
    initialRule: ExternalCleanerRuleJson,
    canDelete: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (ExternalCleanerRuleJson) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember(initialRule) { mutableStateOf(initialRule.Name) }
    var description by remember(initialRule) { mutableStateOf(initialRule.Description) }
    var pathsText by remember(initialRule) { mutableStateOf(initialRule.Paths.joinToString(",\n")) }
    var isAppRule by remember(initialRule) { mutableStateOf(initialRule.App) }
    var packageName by remember(initialRule) { mutableStateOf(initialRule.PackName) }
    var regexesText by remember(initialRule) { mutableStateOf(initialRule.Regexes.joinToString("\n")) }
    var noticeLevel by remember(initialRule) { mutableStateOf(initialRule.Notice.coerceIn(0, 3)) }

    var showJsonImportDialog by remember { mutableStateOf(false) }
    var showDirPicker by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var analyzing by remember { mutableStateOf(false) }
    var analysisResult by remember { mutableStateOf<PathAnalysisResult?>(null) }

    BackHandler(onBack = onDismiss)

    fun buildCurrentJsonRule(): ExternalCleanerRuleJson {
        val parsedPaths = CleanerRuleCodec.parseCommaOrNewlinePaths(pathsText)
        val parsedRegexes = CleanerRuleCodec.parseRegexLines(regexesText)
        return ExternalCleanerRuleJson(
            Description = description.trim(),
            App = isAppRule || packageName.isNotBlank(),
            Name = name.trim(),
            Notice = noticeLevel.coerceIn(0, 3),
            PackName = if (isAppRule) packageName.trim() else "",
            Paths = parsedPaths,
            Regexes = parsedRegexes
        )
    }

    Scaffold(
        containerColor = GmyColors.AmoledBlack,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = GmyColors.SurfaceDark,
                    modifier = Modifier.size(40.dp).clickable(onClick = onDismiss)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = GmyColors.TextPrimary)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    pageTitle,
                    color = GmyColors.TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = GmyColors.SurfaceDark,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable {
                            val json = CleanerRuleCodec.toExternalJson(buildCurrentJsonRule())
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("cleaner_rule_json", json))
                            Toast.makeText(context, "已复制当前规则 JSON 到剪贴板", Toast.LENGTH_SHORT).show()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.ContentCopy, "复制 JSON", tint = GmyColors.TextSecondary, modifier = Modifier.size(19.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = CircleShape,
                    color = GmyColors.SurfaceDark,
                    modifier = Modifier.size(40.dp).clickable { showJsonImportDialog = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Download, "导入 JSON", tint = GmyColors.TextPrimary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        },
        floatingActionButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (canDelete && onDelete != null) {
                    FloatingActionButton(
                        onClick = onDelete,
                        containerColor = Color(0xFF332024),
                        contentColor = Color(0xFFF87171)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "删除规则")
                    }
                }
                FloatingActionButton(
                    onClick = {
                        val built = buildCurrentJsonRule()
                        if (built.Name.isBlank()) {
                            Toast.makeText(context, "请填写任务名称", Toast.LENGTH_SHORT).show()
                            return@FloatingActionButton
                        }
                        if (built.Paths.isEmpty()) {
                            Toast.makeText(context, "请至少填写或选取一条执行路径", Toast.LENGTH_SHORT).show()
                            return@FloatingActionButton
                        }
                        onSave(built)
                    },
                    containerColor = GmyColors.SurfaceDark,
                    contentColor = GmyColors.TextPrimary
                ) {
                    Icon(Icons.Default.Save, contentDescription = "保存规则")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. 任务名称
            TaskSectionCard(
                icon = Icons.Default.Title,
                iconColor = Color(0xFF2962FF),
                title = "任务名称"
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("任务名称") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 2. 一些介绍
            TaskSectionCard(
                icon = Icons.Default.CreditCard,
                iconColor = Color(0xFFE53935),
                title = "一些介绍"
            ) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("规则详细") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 3. 任务执行的路径（多路径 + 选取 + 分析）
            TaskSectionCard(
                icon = Icons.Default.ViewList,
                iconColor = Color(0xFF2962FF),
                title = "任务执行的路径"
            ) {
                OutlinedTextField(
                    value = pathsText,
                    onValueChange = {
                        pathsText = it
                        analysisResult = null
                    },
                    label = { Text("任务执行的路径（多条用换行或英文逗号分隔）") },
                    minLines = 3,
                    maxLines = 7,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showDirPicker = true }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PlayArrow, null, tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("选取", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !analyzing) {
                                val pList = CleanerRuleCodec.parseCommaOrNewlinePaths(pathsText)
                                val rList = CleanerRuleCodec.parseRegexLines(regexesText)
                                if (pList.isEmpty()) {
                                    Toast.makeText(context, "请先填写路径再分析", Toast.LENGTH_SHORT).show()
                                    return@clickable
                                }
                                analyzing = true
                                scope.launch {
                                    analysisResult = CleanerRuleCodec.analyzePathsAndRegex(context, pList, rList)
                                    analyzing = false
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (analyzing) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = GmyColors.ElectricBlue)
                        } else {
                            Icon(Icons.Default.DonutSmall, null, tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(if (analyzing) "分析中..." else "分析", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    }
                }

                analysisResult?.let { res ->
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        color = GmyColors.AmoledBlack,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "实测命中 ${res.existingCount}/${res.normalizedPaths.size} 条路径 · 匹配 ${res.matchedFileCount} 项 · 约 ${android.text.format.Formatter.formatShortFileSize(context, res.estimatedBytes)}" +
                                    if (res.safUsed) "（含 SAF 穿透）" else "",
                                color = if (res.existingCount > 0) Color(0xFF34D399) else GmyColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (res.sampleMatches.isNotEmpty()) {
                                Text(
                                    "样本：${res.sampleMatches.joinToString(", ")}",
                                    color = GmyColors.TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (res.suggestedRegexes.isNotEmpty()) {
                                Text("自动归纳可用正则（点击填入）：", color = GmyColors.ElectricBlue, fontSize = 11.sp)
                                res.suggestedRegexes.forEach { rx ->
                                    Surface(
                                        color = GmyColors.ElectricBlue.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .clickable {
                                                val current = CleanerRuleCodec.parseRegexLines(regexesText)
                                                if (rx !in current) {
                                                    regexesText = (current + rx).joinToString("\n")
                                                }
                                            }
                                            .padding(vertical = 2.dp)
                                    ) {
                                        Text(
                                            "+ $rx",
                                            color = GmyColors.ElectricBlue,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. 应用包名
            TaskSectionCard(
                icon = Icons.Default.Apps,
                iconColor = Color(0xFFFF5722),
                title = "应用包名",
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("关联App", color = GmyColors.TextSecondary, fontSize = 11.sp)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = isAppRule, onCheckedChange = { isAppRule = it })
                    }
                }
            ) {
                OutlinedTextField(
                    value = packageName,
                    onValueChange = {
                        packageName = it
                        if (it.isNotBlank()) isAppRule = true
                    },
                    label = { Text("应用包名（如 com.tencent.mobileqq）") },
                    singleLine = true,
                    enabled = isAppRule,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showAppPicker = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.PlayArrow, null, tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("选取", color = GmyColors.TextSecondary, fontSize = 13.sp)
                }
            }

            // 5. 正则匹配
            TaskSectionCard(
                icon = Icons.Default.FormatQuote,
                iconColor = Color(0xFF4CAF50),
                title = "正则匹配"
            ) {
                OutlinedTextField(
                    value = regexesText,
                    onValueChange = { regexesText = it },
                    label = { Text("正则匹配（每行一条 Regex，留空则清理整个目录）") },
                    minLines = 2,
                    maxLines = 5,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                val badLine = remember(regexesText) {
                    regexesText.lines().firstOrNull { line ->
                        line.isNotBlank() && runCatching { Regex(line.trim()) }.isFailure
                    }
                }
                if (badLine != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("存在语法有误的正则：$badLine", color = Color(0xFFF87171), fontSize = 11.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "日志" to "^.*\\.(log|xlog)$",
                        "临时文件" to "^.*\\.(tmp|temp|bak)$",
                        "缩略图" to "^(thumb_|tmp_).*"
                    ).forEach { (label, rx) ->
                        AssistChip(
                            onClick = {
                                val current = CleanerRuleCodec.parseRegexLines(regexesText)
                                if (rx !in current) regexesText = (current + rx).joinToString("\n")
                            },
                            label = { Text("+ $label", fontSize = 11.sp) }
                        )
                    }
                }
            }

            // 6. 提醒等级 (Notice 0..3)
            TaskSectionCard(
                icon = Icons.Default.PriorityHigh,
                iconColor = Color(0xFF8E24AA),
                title = "提醒等级"
            ) {
                val noticeSummary = when (noticeLevel) {
                    0 -> "等级 0 · 安全缓存（默认自动勾选清理）"
                    1 -> "等级 1 · 常规提醒（扫描列出但需手动勾选）"
                    2 -> "等级 2 · 谨慎清理（显示风险提示）"
                    else -> "等级 3 · 高风险拦截提醒（强警示保护）"
                }
                Text(noticeSummary, color = GmyColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Slider(
                    value = noticeLevel.toFloat(),
                    onValueChange = { noticeLevel = it.roundToInt().coerceIn(0, 3) },
                    valueRange = 0f..3f,
                    steps = 2,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color(0xFF8E24AA),
                        inactiveTrackColor = GmyColors.DividerSubtle
                    )
                )
            }

            Spacer(Modifier.height(80.dp))
        }
    }

    if (showJsonImportDialog) {
        JsonRuleUploadDialog(
            title = "粘贴或导入 JSON 到当前表单",
            onDismiss = { showJsonImportDialog = false },
            onConfirmImport = { parsed ->
                val first = parsed.first()
                name = first.Name
                description = first.Description
                pathsText = first.Paths.joinToString(",\n")
                isAppRule = first.App || first.PackName.isNotBlank()
                packageName = first.PackName
                regexesText = first.Regexes.joinToString("\n")
                noticeLevel = first.Notice.coerceIn(0, 3)
                analysisResult = null
                showJsonImportDialog = false
                if (parsed.size > 1) {
                    Toast.makeText(context, "表单已填入第 1 条（若需批量导入 ${parsed.size} 条请从列表右上角上传）", Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    if (showDirPicker) {
        DirectoryPathPickerDialog(
            onDismiss = { showDirPicker = false },
            onSelectPath = { pickedPath ->
                val current = CleanerRuleCodec.parseCommaOrNewlinePaths(pathsText)
                pathsText = (current + pickedPath).distinct().joinToString(",\n")
                analysisResult = null
                showDirPicker = false
            }
        )
    }

    if (showAppPicker) {
        InstalledAppPickerDialog(
            onDismiss = { showAppPicker = false },
            onSelectApp = { pkg, label ->
                packageName = pkg
                isAppRule = true
                if (name.isBlank()) name = "$label 自定义清理"
                if (pathsText.isBlank()) {
                    pathsText = "/storage/emulated/0/android/data/$pkg/cache"
                }
                showAppPicker = false
            }
        )
    }
}

@Composable
private fun TaskSectionCard(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = GmyColors.SurfaceDark,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = iconColor, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    title,
                    color = GmyColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                trailing?.invoke()
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun DirectoryPathPickerDialog(
    onDismiss: () -> Unit,
    onSelectPath: (String) -> Unit
) {
    val rootDir = remember { Environment.getExternalStorageDirectory() }
    var currentDir by remember { mutableStateOf(rootDir) }
    val subDirs = remember(currentDir) {
        runCatching {
            currentDir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name.lowercase(Locale.US) }.orEmpty()
        }.getOrDefault(emptyList())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceDark,
        title = { Text("选取目录路径", color = GmyColors.TextPrimary, fontSize = 17.sp) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(360.dp)) {
                Text(
                    currentDir.absolutePath,
                    color = GmyColors.ElectricBlue,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                if (currentDir.absolutePath != rootDir.absolutePath) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                currentDir.parentFile?.let { currentDir = it }
                            }
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ArrowUpward, null, tint = GmyColors.TextSecondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(".. 返回上级目录", color = GmyColors.TextSecondary, fontSize = 13.sp)
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(subDirs, key = { it.absolutePath }) { dir ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { currentDir = dir }
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Folder, null, tint = Color(0xFFF59E0B), modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(dir.name, color = GmyColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            TextButton(
                                onClick = { onSelectPath(dir.absolutePath) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("选用", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelectPath(currentDir.absolutePath) },
                colors = ButtonDefaults.buttonColors(containerColor = GmyColors.ElectricBlue)
            ) {
                Text("选择当前目录")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private data class PickableAppEntry(
    val packageName: String,
    val label: String,
    val iconBitmap: ImageBitmap?
)

@Suppress("DEPRECATION")
@Composable
private fun InstalledAppPickerDialog(
    onDismiss: () -> Unit,
    onSelectApp: (String, String) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<PickableAppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val pkgs = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
                } else {
                    pm.getInstalledPackages(0)
                }
            }.getOrDefault(emptyList())
            pkgs.mapNotNull { info ->
                val ai = info.applicationInfo ?: return@mapNotNull null
                val isSys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                if (isSys) return@mapNotNull null
                val lbl = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(info.packageName)
                val bmp = runCatching { ai.loadIcon(pm).toBitmap(64, 64).asImageBitmap() }.getOrNull()
                PickableAppEntry(info.packageName, lbl, bmp)
            }.sortedBy { it.label.lowercase(Locale.US) }
        }
        loading = false
    }

    val filtered = remember(apps, query) {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) apps else apps.filter {
            it.label.lowercase(Locale.US).contains(q) || it.packageName.lowercase(Locale.US).contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GmyColors.SurfaceDark,
        title = { Text("选取已安装应用", color = GmyColors.TextPrimary, fontSize = 17.sp) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(380.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索应用名或包名", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (loading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(filtered, key = { it.packageName }) { app ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectApp(app.packageName, app.label) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (app.iconBitmap != null) {
                                    Image(
                                        bitmap = app.iconBitmap,
                                        contentDescription = app.label,
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                                    )
                                } else {
                                    Icon(Icons.Default.Android, null, tint = GmyColors.ElectricBlue, modifier = Modifier.size(34.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(app.label, color = GmyColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(app.packageName, color = GmyColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
