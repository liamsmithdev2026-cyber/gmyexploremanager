package com.gmy.exploremanager.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * 代码文件分类语言配置项（默认展示 .c / .cpp / .kt / .java / .html，支持通过右上角 `+` 勾选更多常见语言或自定义扩展名）
 */
data class CodeLanguageEntry(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val extensions: Set<String>,
    val colorHex: Long,
    val isDefault: Boolean = false,
    val isCustom: Boolean = false
)

object CodeLanguageManager {
    private const val PREFS_NAME = "gmy_code_languages_prefs"
    private const val KEY_ENABLED_IDS = "enabled_language_ids"
    private const val KEY_CUSTOM_LANGS = "custom_languages_v1"

    var version by mutableIntStateOf(0)

    /** 默认开启的 5 种语言：.c / .cpp / .kt / .java / .html */
    val defaultLanguageIds: List<String> = listOf("c", "cpp", "kt", "java", "html")

    /** 内置常见编程语言清单（供 `+` 弹窗自由勾选） */
    val presetLanguages: List<CodeLanguageEntry> = listOf(
        CodeLanguageEntry("c", ".c", "C 语言 (.c / .h)", setOf("c", "h"), 0xFF2563EBL, isDefault = true),
        CodeLanguageEntry("cpp", ".cpp", "C++ (.cpp / .cc / .hpp)", setOf("cpp", "cc", "cxx", "hpp", "hxx"), 0xFF0284C7L, isDefault = true),
        CodeLanguageEntry("kt", ".kt", "Kotlin (.kt / .kts)", setOf("kt", "kts"), 0xFF9333EAL, isDefault = true),
        CodeLanguageEntry("java", ".java", "Java (.java)", setOf("java", "jav"), 0xFFEA580CL, isDefault = true),
        CodeLanguageEntry("html", ".html", "HTML (.html / .htm)", setOf("html", "htm"), 0xFFEF4444L, isDefault = true),
        CodeLanguageEntry("py", ".py", "Python (.py / .pyw)", setOf("py", "pyw"), 0xFFCA8A04L),
        CodeLanguageEntry("js", ".js", "JavaScript (.js / .jsx / .mjs)", setOf("js", "mjs", "cjs", "jsx"), 0xFFD97706L),
        CodeLanguageEntry("ts", ".ts", "TypeScript (.ts / .tsx)", setOf("ts", "tsx"), 0xFF0369A1L),
        CodeLanguageEntry("css", ".css", "CSS 样式 (.css / .scss / .less)", setOf("css", "scss", "less"), 0xFF3B82F6L),
        CodeLanguageEntry("json", ".json", "JSON (.json)", setOf("json"), 0xFF10B981L),
        CodeLanguageEntry("xml", ".xml", "XML (.xml)", setOf("xml"), 0xFFF59E0BL),
        CodeLanguageEntry("md", ".md", "Markdown (.md / .markdown)", setOf("md", "markdown"), 0xFF7C3AEDL),
        CodeLanguageEntry("sh", ".sh", "Shell 脚本 (.sh / .bat / .ps1)", setOf("sh", "bash", "zsh", "bat", "ps1"), 0xFF22C55EL),
        CodeLanguageEntry("sql", ".sql", "SQL (.sql)", setOf("sql"), 0xFF06B6D4L),
        CodeLanguageEntry("go", ".go", "Go (.go)", setOf("go"), 0xFF0EA5E9L),
        CodeLanguageEntry("rs", ".rs", "Rust (.rs)", setOf("rs"), 0xFFB45309L),
        CodeLanguageEntry("php", ".php", "PHP (.php)", setOf("php"), 0xFF6366F1L),
        CodeLanguageEntry("cs", ".cs", "C# (.cs)", setOf("cs"), 0xFF16A34AL),
        CodeLanguageEntry("swift", ".swift", "Swift (.swift)", setOf("swift"), 0xFFF97316L),
        CodeLanguageEntry("dart", ".dart", "Dart / Flutter (.dart)", setOf("dart"), 0xFF0284C7L),
        CodeLanguageEntry("vue", ".vue", "Vue (.vue)", setOf("vue"), 0xFF10B981L),
        CodeLanguageEntry("yaml", ".yaml", "YAML / 配置 (.yml / .yaml / .toml / .gradle)", setOf("yml", "yaml", "toml", "ini", "properties", "gradle"), 0xFF64748BL),
        CodeLanguageEntry("rb", ".rb", "Ruby (.rb)", setOf("rb"), 0xFFE11D48L),
        CodeLanguageEntry("lua", ".lua", "Lua (.lua)", setOf("lua"), 0xFF3B82F6L),
        CodeLanguageEntry("asm", ".asm", "汇编 (.asm / .s)", setOf("asm", "s"), 0xFF6B7280L)
    )

    private val customPalette = listOf(
        0xFF3B82F6L, 0xFF10B981L, 0xFFF59E0BL, 0xFFEF4444L, 0xFF8B5CF6L, 0xFF06B6D4L, 0xFFEC4899L
    )

    fun getCustomLanguages(context: Context): List<CodeLanguageEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_LANGS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split("||").mapNotNull { seg ->
            val parts = seg.split("::")
            if (parts.size >= 3) {
                val ext = parts[0].trim().lowercase().removePrefix(".")
                if (ext.isEmpty()) null
                else {
                    val label = parts[1].ifBlank { ".$ext" }
                    val color = parts[2].toLongOrNull() ?: 0xFF3B82F6L
                    CodeLanguageEntry(
                        id = "custom_$ext",
                        displayName = label,
                        subtitle = "自定义 (.$ext)",
                        extensions = setOf(ext),
                        colorHex = color,
                        isDefault = false,
                        isCustom = true
                    )
                }
            } else null
        }
    }

    fun getAllAvailableLanguages(context: Context): List<CodeLanguageEntry> =
        presetLanguages + getCustomLanguages(context)

    fun getEnabledLanguageIds(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_ENABLED_IDS)) {
            return defaultLanguageIds.toSet()
        }
        val saved = prefs.getStringSet(KEY_ENABLED_IDS, null)
        return if (saved.isNullOrEmpty()) defaultLanguageIds.toSet() else saved.toSet()
    }

    fun getEnabledLanguages(context: Context): List<CodeLanguageEntry> {
        val enabledIds = getEnabledLanguageIds(context)
        return getAllAvailableLanguages(context).filter { it.id in enabledIds }
    }

    fun setEnabledLanguageIds(context: Context, ids: Set<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val safeIds = ids.ifEmpty { defaultLanguageIds.toSet() }
        prefs.edit().putStringSet(KEY_ENABLED_IDS, safeIds).apply()
        version++
    }

    fun resetToDefaults(context: Context) {
        setEnabledLanguageIds(context, defaultLanguageIds.toSet())
    }

    fun addCustomExtension(context: Context, rawExtension: String): CodeLanguageEntry? {
        val ext = rawExtension.trim().lowercase().removePrefix(".").replace(Regex("[^a-z0-9_+-]"), "")
        if (ext.isEmpty()) return null

        // 若已存在于内置列表中，直接启用对应内置项
        presetLanguages.firstOrNull { ext in it.extensions }?.let { existing ->
            val current = getEnabledLanguageIds(context) + existing.id
            setEnabledLanguageIds(context, current)
            return existing
        }

        val existingCustoms = getCustomLanguages(context)
        existingCustoms.firstOrNull { ext in it.extensions }?.let { existing ->
            val current = getEnabledLanguageIds(context) + existing.id
            setEnabledLanguageIds(context, current)
            return existing
        }

        val color = customPalette[existingCustoms.size % customPalette.size]
        val entry = CodeLanguageEntry(
            id = "custom_$ext",
            displayName = ".$ext",
            subtitle = "自定义 (.$ext)",
            extensions = setOf(ext),
            colorHex = color,
            isDefault = false,
            isCustom = true
        )

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_LANGS, "").orEmpty()
        val serialized = "$ext::${entry.displayName}::${entry.colorHex}"
        val updated = if (raw.isBlank()) serialized else "$raw||$serialized"
        val nextEnabled = getEnabledLanguageIds(context) + entry.id
        prefs.edit()
            .putString(KEY_CUSTOM_LANGS, updated)
            .putStringSet(KEY_ENABLED_IDS, nextEnabled)
            .apply()
        version++
        return entry
    }

    fun getEnabledExtensions(context: Context): Set<String> =
        getEnabledLanguages(context).flatMap { it.extensions }.toSet()

    fun getAllScannableExtensions(context: Context): Set<String> =
        getAllAvailableLanguages(context).flatMap { it.extensions }.toSet()
}
