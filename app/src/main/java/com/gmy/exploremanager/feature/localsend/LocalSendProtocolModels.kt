package com.gmy.exploremanager.feature.localsend

import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import java.io.File

/**
 * 阶段三（步骤 10 ~ 14）完整协议常量与数据模型：
 * 100% 遵循 LocalSend Protocol v2.2 与 `localsend-kotlin-main`
 */
object LocalSendProtocol {
    const val VERSION = "2.0"
    const val DEFAULT_PORT = 53317
    const val MULTICAST_ADDRESS = "224.0.0.167"
    const val INFO_PATH = "/api/localsend/v2/info"
    const val REGISTER_PATH = "/api/localsend/v2/register"
    const val PREPARE_UPLOAD_PATH = "/api/localsend/v2/prepare-upload"
    const val UPLOAD_PATH = "/api/localsend/v2/upload"
    const val CANCEL_PATH = "/api/localsend/v2/cancel"
    const val PIN_QUERY_PARAMETER = "pin"
}

data class LocalSendDeviceInfo(
    val alias: String,
    val version: String = LocalSendProtocol.VERSION,
    val deviceModel: String? = Build.MODEL,
    val deviceType: String? = "mobile",
    val fingerprint: String,
    val port: Int = LocalSendProtocol.DEFAULT_PORT,
    val protocol: String = "https",
    val download: Boolean = false,
    val announce: Boolean? = null
)

data class LocalSendInfoResponse(
    val alias: String,
    val version: String,
    val deviceModel: String?,
    val deviceType: String?,
    val fingerprint: String,
    val download: Boolean = false
) {
    companion object {
        fun from(device: LocalSendDeviceInfo) = LocalSendInfoResponse(
            alias = device.alias,
            version = device.version,
            deviceModel = device.deviceModel,
            deviceType = device.deviceType,
            fingerprint = device.fingerprint,
            download = device.download
        )
    }
}

data class LocalSendPeerDevice(
    val alias: String,
    val version: String,
    val deviceModel: String?,
    val deviceType: String?,
    val fingerprint: String,
    val ipAddress: String,
    val port: Int,
    val protocol: String,
    val isFavorite: Boolean = false,
    val lastSeenMs: Long = System.currentTimeMillis()
)

/**
 * 步骤 10 (Prompt 10)：信任设备收藏夹模型（支持常用 Windows 电脑 IP 与证书指纹持久化）
 */
data class FavoriteDevice(
    val alias: String,
    val ipAddress: String,
    val port: Int = LocalSendProtocol.DEFAULT_PORT,
    val fingerprint: String = "",
    val protocol: String = "https"
)

data class IncomingFileDto(
    val id: String,
    val fileName: String,
    val size: Long,
    val fileType: String,
    val sha256: String? = null,
    val preview: String? = null
)

data class PrepareUploadRequestDto(
    val info: LocalSendDeviceInfo,
    val files: Map<String, IncomingFileDto>
) {
    fun plainTextMessage(): String? {
        if (files.size != 1) return null
        val single = files.values.first()
        if (!single.fileType.equals("text", true) && !single.fileType.startsWith("text/", true)) {
            return null
        }
        return single.preview
    }
}

data class PrepareUploadResponseDto(
    val sessionId: String,
    val files: Map<String, String>
)

/**
 * 步骤 11 (Prompt 11)：收到外部设备发来 prepare-upload 时的 CompletableDeferred 挂起审批请求与决策
 */
data class IncomingApprovalDecision(
    val accepted: Boolean,
    val selectedFileIds: Set<String>,
    val customSaveDir: File
)

data class IncomingPrepareApprovalRequest(
    val requestId: String,
    val senderInfo: LocalSendDeviceInfo,
    val remoteIp: String,
    val files: Map<String, IncomingFileDto>,
    val defaultSaveDir: File,
    val decisionDeferred: CompletableDeferred<IncomingApprovalDecision>
)

/**
 * 步骤 12 (Prompt 12)：多网卡接口绑定选项（支持 wlan0 / ap0 / tun0 筛选）
 */
data class NetworkInterfaceOption(
    val interfaceName: String,
    val displayLabel: String,
    val ipv4Address: String
)

/**
 * 步骤 13 (Prompt 13)：勾选整个文件夹时的两种发送模式
 */
enum class FolderSendMode(val title: String, val subtitle: String) {
    RECURSIVE_RELATIVE_PATHS(
        title = "模式A：递归保留相对路径",
        subtitle = "将文件夹下所有子文件按 folder/sub/file.ext 加入清单逐个流式直传"
    ),
    AUTO_ZIP_ARCHIVE(
        title = "模式B：自动打包为单个 ZIP",
        subtitle = "在后台流式打包为单个 .zip 归档后再高速上传"
    )
}

/**
 * 步骤 14 (Prompt 14)：传输历史记录条目（支持直接调用 UniversalViewerRouter 预览或定位所在文件夹）
 */
data class TransferHistoryRecord(
    val id: String,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val peerAlias: String,
    val isIncoming: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * 「GMY 快速传递」临时热点共享状态（基于 Android LocalOnlyHotspot）
 */
data class HotspotShareState(
    val isStarting: Boolean = false,
    val isActive: Boolean = false,
    val ssid: String = "",
    val passphrase: String = "",
    val hotspotIp: String = "",
    val portalPort: Int = 53380,
    val portalUrl: String = "",
    val wifiQrPayload: String = "",
    val errorMessage: String? = null
)

data class TransferTaskProgress(
    val sessionId: String,
    val peerAlias: String,
    val isIncoming: Boolean,
    val currentFileName: String,
    val currentFileIndex: Int,
    val totalFileCount: Int,
    val transferredBytes: Long,
    val totalBytes: Long,
    val statusText: String,
    val bytesPerSec: Long = 0L,
    val isCompleted: Boolean = false,
    val isCancelled: Boolean = false,
    val errorMessage: String? = null
)
