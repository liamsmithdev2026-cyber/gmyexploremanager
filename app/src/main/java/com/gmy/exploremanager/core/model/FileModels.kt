package com.gmy.exploremanager.core.model

import androidx.compose.ui.graphics.Color
import java.io.File

/**
 * 手机存储饼状图 7 大核心分类定义
 */
enum class StorageCategory(
    val displayName: String,
    val colorHex: Long,
    val extensions: Set<String>
) {
    VIDEO(
        displayName = "视频媒体",
        colorHex = 0xFF3186FF,
        extensions = setOf(
            "mp4", "mkv", "avi", "mov", "flv", "wmv", "webm", "ts", "m4v",
            "3gp", "3gpp", "rmvb", "rm", "f4v", "mpg", "mpeg", "vob", "m2ts", "mts", "asf", "ogv", "divx", "m2v"
        )
    ),
    IMAGE(
        displayName = "图片相册",
        colorHex = 0xFF22C55E,
        extensions = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "dng", "svg")
    ),
    DOCUMENT(
        displayName = "文档与资料",
        colorHex = 0xFFF59E0B,
        extensions = setOf(
            "pdf", "doc", "docx", "docm", "dot", "dotx", "dotm",
            "xls", "xlsx", "xlsm", "xlt", "xltx", "xltm", "xlm",
            "ppt", "pptx", "pptm", "pot", "potx", "potm", "pps", "ppsx", "ppsm",
            "odt", "fodt", "ott", "odm", "otm",
            "ods", "fods", "ots",
            "odp", "fodp", "otp",
            "odg", "fodg", "otg",
            "rtf", "pages", "numbers", "key",
            "txt", "md", "epub", "mobi", "csv", "json", "xml"
        )
    ),
    AUDIO(
        displayName = "音频与语音",
        colorHex = 0xFF8B5CF6,
        extensions = setOf("mp3", "m4a", "awb", "amr", "flac", "wav", "aac", "ogg", "opus", "ape", "wma")
    ),
    APK(
        displayName = "安装包 APK",
        colorHex = 0xFFEC4899,
        extensions = setOf("apk", "apks", "xapk")
    ),
    ARCHIVE(
        displayName = "压缩包",
        colorHex = 0xFFD946EF,
        extensions = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz", "cab", "iso", "jar", "z")
    ),
    APPS(
        displayName = "应用与数据",
        colorHex = 0xFF06B6D4,
        extensions = emptySet() // 通过 StorageStatsManager / PackageManager 精准统计已安装应用及数据占用
    ),
    APP_CACHE(
        displayName = "应用缓存",
        colorHex = 0xFF14B8A6,
        extensions = emptySet() // 通过应用缓存 / Android/data / MicroMsg / QQ / 缩略图统计
    ),
    SYSTEM(
        displayName = "系统占用",
        colorHex = 0xFF475569,
        extensions = emptySet() // Android OS 与底层系统分区保留空间
    ),
    OTHER(
        displayName = "其他文件",
        colorHex = 0xFF94A3B8,
        extensions = emptySet() // 共享存储内未归类扩展名的独立文件
    );

    val composeColor: Color
        get() = Color(colorHex)

    companion object {
        fun classify(file: File): StorageCategory {
            val pathLower = file.absolutePath.lowercase()
            val ext = file.extension.lowercase()
            if (pathLower.contains("/.thumbnails") ||
                pathLower.contains("/cache/") ||
                pathLower.contains("/adcache") ||
                pathLower.contains("/splash") ||
                pathLower.contains("/android/data/")
            ) {
                return APP_CACHE
            }
            if (ext in VIDEO.extensions) return VIDEO
            if (ext in IMAGE.extensions) return IMAGE
            if (ext in DOCUMENT.extensions) return DOCUMENT
            if (ext in AUDIO.extensions) return AUDIO
            if (ext in APK.extensions) return APK
            if (ext in ARCHIVE.extensions) return ARCHIVE
            if (pathLower.contains("micromsg") ||
                pathLower.contains("tencent") ||
                pathLower.contains("/android/media/")
            ) {
                return APP_CACHE
            }
            return OTHER
        }
    }
}

/**
 * 统一文件节点模型
 */
data class FileItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val extension: String = name.substringAfterLast('.', "").lowercase(),
    val category: StorageCategory = StorageCategory.OTHER,
    val childCount: Int = 0
)

/**
 * 步骤 05：首页八宫格与快捷访问真实实时文件计数模型
 */
data class DashboardRealtimeCounts(
    val imageCount: Int = 0,
    val videoCount: Int = 0,
    val audioCount: Int = 0,
    val documentCount: Int = 0,
    val apkCount: Int = 0,
    val archiveCount: Int = 0,
    val tagCount: Int = 0,
    val vaultCount: Int = 0,
    val wechatCount: Int = 0,
    val qqCount: Int = 0,
    val screenshotCount: Int = 0,
    val appCollectionCount: Int = 0,
    val recycleBinCount: Int = 0
)

/**
 * 步骤 15：通过 Shizuku / Root 穿透扫描出的单个应用缓存统计项
 */
data class AppCachePackageStat(
    val packageName: String,
    val appLabel: String,
    val cacheBytes: Long,
    val dataPath: String
)

/**
 * 步骤 17：文件夹体积排行榜条目（支持一级与二级目录钻取）
 */
data class FolderSizeEntry(
    val path: String,
    val name: String,
    val parentPath: String,
    val sizeBytes: Long,
    val fileCount: Int,
    val ratioOfUsed: Float
)

/**
 * 存储饼状图与全盘分类聚合分析结果（含步骤 15/16/17 扩展字段）
 */
data class StorageAnalysisReport(
    val totalStorageBytes: Long,
    val usedStorageBytes: Long,
    val freeStorageBytes: Long,
    val categoryStats: List<CategoryStat>,
    val largestFiles: List<FileItem>,
    val categoryTopFiles: Map<StorageCategory, List<FileItem>> = emptyMap(),
    val folderRankings: List<FolderSizeEntry> = emptyList(),
    val appCachePackages: List<AppCachePackageStat> = emptyList(),
    val privilegedScanActive: Boolean = false,
    val allIndexedFiles: List<FileItem> = emptyList(),
    val dashboardCounts: DashboardRealtimeCounts = DashboardRealtimeCounts(),
    val emptyFoldersCount: Int,
    val redundantApkCount: Int,
    val scanDurationMs: Long
)

data class CategoryStat(
    val category: StorageCategory,
    val sizeBytes: Long,
    val fileCount: Int,
    val ratioOfUsed: Float
)

/**
 * 步骤 19：智能整理操作预览项（支持一键撤销并持久化至 organize_undo_log.json）
 */
data class OrganizeMoveAction(
    val sourcePath: String,
    val targetPath: String,
    val fileSize: Long,
    val reasonCategory: String
)

data class OrganizePreviewPlan(
    val targetRootDir: String,
    val actions: List<OrganizeMoveAction>,
    val totalBytesAffected: Long
)

/**
 * 步骤 20：重复文件 SHA-256 分组模型
 */
data class DuplicateFileGroup(
    val sha256: String,
    val singleFileSizeBytes: Long,
    val files: List<FileItem>
) {
    val reclaimableBytes: Long
        get() = if (files.size > 1) singleFileSizeBytes * (files.size - 1) else 0L
}

/**
 * 步骤 21：已安装冗余 APK 扫描与清理结果
 */
data class RedundantApkItem(
    val file: FileItem,
    val appName: String,
    val packageName: String,
    val apkVersionName: String,
    val apkVersionCode: Long,
    val installedVersionCode: Long
)
