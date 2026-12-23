package com.gmy.exploremanager

import android.app.Application
import android.util.Log

/**
 * GMYExploreManager 全局 Application 入口
 * 包名: com.gmy.exploremanager
 *
 * 负责初始化：
 * 1. NIO.2 文件系统与 Root / Shizuku 桥接器 (承接 MaterialFiles 底座)
 * 2. LocalSend 局域网组播发现守护协程 (承接 localsend-kotlin-main)
 * 3. OpenDocument.droid (odr-core-android) 离线 Office / ODF 渲染与编辑引擎 & MJ PDF 矢量渲染引擎
 */
class GmyExploreApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        Log.i(TAG, "GMYExploreManager initialized: package=$packageName")
    }

    companion object {
        private const val TAG = "GmyExploreApp"
        lateinit var instance: GmyExploreApp
            private set
    }
}
