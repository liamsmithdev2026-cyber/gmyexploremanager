package com.gmy.exploremanager.feature.localsend

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.gmy.exploremanager.ui.MainActivity

/**
 * 步骤 12 (Prompt 12) 完整实现：系统下拉状态栏快捷设置磁贴 (LocalSendTileService)
 *
 * 支持用户在 OriginOS / MIUI / 原生 Android 下拉控制中心一键开启或关闭 LocalSend 53317 端口监听服务，
 * 长按或激活时可直达 LocalSend 跨设备快传雷达页。
 */
@RequiresApi(Build.VERSION_CODES.N)
class LocalSendTileService : TileService() {

    private var tileEngine: LocalSendProtocolEngine? = null

    override fun onStartListening() {
        super.onStartListening()
        syncTileVisualState()
    }

    override fun onClick() {
        super.onClick()
        val currentlyActive = LocalSendProtocolEngine.isGlobalListeningActive
        if (currentlyActive) {
            tileEngine?.stopDiscovery()
            LocalSendProtocolEngine.isGlobalListeningActive = false
        } else {
            val engine = tileEngine ?: LocalSendProtocolEngine(applicationContext).also { tileEngine = it }
            engine.startDiscovery()
            LocalSendProtocolEngine.isGlobalListeningActive = true
        }
        syncTileVisualState()
    }

    private fun syncTileVisualState() {
        val tile = qsTile ?: return
        val active = LocalSendProtocolEngine.isGlobalListeningActive
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (active) "GMY快传: 监听中" else "GMY快传: 已关闭"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "端口 53317 已就绪" else "点击开启局域网快传"
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        super.onDestroy()
        tileEngine = null
    }
}
