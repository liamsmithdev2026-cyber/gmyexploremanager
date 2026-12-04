package com.gmy.exploremanager.feature.music

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.gmy.exploremanager.ui.MainActivity

/**
 * 桌面歌词悬浮窗 & 状态栏实时歌词管理器（100% 单机离线）：
 * - 桌面歌词：基于 WindowManager 悬浮可拖动胶囊条，退出应用依然常驻显示当前歌词句
 * - 状态栏歌词：基于低打扰独立通知渠道实时刷新通知栏歌词文本与进度歌名
 */
object GmyMusicLyricsOverlayManager {

    private const val CHANNEL_ID = "gmy_statusbar_lyrics_channel"
    private const val NOTIF_ID = 9402

    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: LinearLayout? = null
    private var lyricTextView: TextView? = null
    private var subTextView: TextView? = null
    private var lastPushedStatusText: String = ""

    fun canDrawOverlay(context: Context): Boolean =
        Settings.canDrawOverlays(context)

    fun openOverlayPermissionSettings(context: Context) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun hasPostNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showOrUpdateDesktopLyrics(context: Context, lineText: String, songSubText: String) {
        if (!canDrawOverlay(context)) return
        mainHandler.post {
            val appCtx = context.applicationContext
            if (overlayView == null) {
                val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val container = LinearLayout(appCtx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(36, 18, 24, 18)
                    background = GradientDrawable().apply {
                        setColor(AndroidColor.parseColor("#CC141418"))
                        cornerRadius = 42f
                        setStroke(2, AndroidColor.parseColor("#38FFFFFF"))
                    }
                }

                val textColumn = LinearLayout(appCtx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                val primaryTv = TextView(appCtx).apply {
                    setTextColor(AndroidColor.WHITE)
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    text = lineText
                }
                val secondaryTv = TextView(appCtx).apply {
                    setTextColor(AndroidColor.parseColor("#B8FFFFFF"))
                    textSize = 11f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    text = songSubText
                }
                textColumn.addView(primaryTv)
                textColumn.addView(secondaryTv)

                val closeBtn = TextView(appCtx).apply {
                    text = "✕"
                    setTextColor(AndroidColor.parseColor("#CCFFFFFF"))
                    textSize = 15f
                    setPadding(22, 6, 8, 6)
                    setOnClickListener {
                        GmyMusicController.desktopLyricsEnabled = false
                        hideDesktopLyrics(appCtx)
                    }
                }

                container.addView(textColumn)
                container.addView(closeBtn)

                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val params = WindowManager.LayoutParams(
                    (appCtx.resources.displayMetrics.widthPixels * 0.86f).toInt(),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = 140
                }

                var initY = 0
                var initTouchY = 0f
                var initX = 0
                var initTouchX = 0f
                container.setOnTouchListener { _, ev ->
                    when (ev.action) {
                        MotionEvent.ACTION_DOWN -> {
                            initX = params.x
                            initY = params.y
                            initTouchX = ev.rawX
                            initTouchY = ev.rawY
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            params.x = initX + (ev.rawX - initTouchX).toInt()
                            params.y = initY + (ev.rawY - initTouchY).toInt()
                            runCatching { wm.updateViewLayout(container, params) }
                            true
                        }
                        else -> false
                    }
                }

                runCatching {
                    wm.addView(container, params)
                    overlayView = container
                    lyricTextView = primaryTv
                    subTextView = secondaryTv
                }
            } else {
                lyricTextView?.text = lineText
                subTextView?.text = songSubText
            }
        }
    }

    fun hideDesktopLyrics(context: Context) {
        mainHandler.post {
            val view = overlayView ?: return@post
            val wm = context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            runCatching { wm.removeView(view) }
            overlayView = null
            lyricTextView = null
            subTextView = null
        }
    }

    fun showOrUpdateStatusBarLyrics(context: Context, lineText: String, songTitle: String) {
        val combined = "$lineText|$songTitle"
        if (combined == lastPushedStatusText) return
        lastPushedStatusText = combined

        val appCtx = context.applicationContext
        if (!hasPostNotificationPermission(appCtx)) return
        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val ch = NotificationChannel(CHANNEL_ID, "GMY 状态栏歌词", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
        val pi = PendingIntent.getActivity(
            appCtx,
            9402,
            Intent(appCtx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(appCtx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(lineText)
            .setContentText("♪ $songTitle")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(NOTIF_ID, notif) }
    }

    fun hideStatusBarLyrics(context: Context) {
        lastPushedStatusText = ""
        val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.cancel(NOTIF_ID) }
    }
}
