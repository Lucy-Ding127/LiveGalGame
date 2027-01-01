package com.jstone.livegalgame.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.jstone.livegalgame.MainActivity
import com.jstone.livegalgame.ai.GalSettings
import com.jstone.livegalgame.ai.GalState

/**
 * 远程常驻前台服务（v1.10.5）：绑定 Agent 方案 + 远程开启时常驻，
 * RemoteServer + tsbridge 不再随 Activity 切后台/锁屏被停。
 * 悬浮窗模式已有麦克风前台服务保活时不重复挂通知（合并），
 * 悬浮窗关闭时由 OverlayService 通知本服务补挂前台。
 * START_STICKY：进程被系统杀后自恢复（按保存的方案/开关决定是否真起远程）。
 */
class RemoteService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureRemote()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            GalState.remoteResident.value = false
            RemoteServer.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // ACTION_PROMOTE（悬浮窗关闭后补挂）或普通启动/系统自恢复
        // viaFgs=true 时必须 startForeground，否则系统判超时崩溃
        promote(force = intent?.getBooleanExtra(EXTRA_VIA_FGS, false) == true)
        ensureRemote()
        return START_STICKY
    }

    override fun onDestroy() {
        GalState.remoteResident.value = false
        super.onDestroy()
    }

    // 从最近任务划掉也不停：远程是给绑定 Agent 用的常驻通道
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    private fun ensureRemote() {
        // 互斥兜底：只有 Agent 方案 + 远程开启才真起，系统自恢复时也照此判断
        if (GalSettings.analysisMode(this) == "agent" &&
            GalSettings.remoteEnabled(this)
        ) {
            RemoteServer.start(this)
            GalState.remoteResident.value = true
            GalState.logRemote("远程常驻服务运行中（切后台/锁屏不断）")
        } else {
            GalState.remoteResident.value = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun promote(force: Boolean = false) {
        // 悬浮窗的麦克风前台服务已在保活：合并，不重复挂通知
        if (GalState.overlayActive.value && !force) return
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "远程 Agent 连接", NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION") Notification.Builder(this)
            }
                .setContentTitle("LiveGalGame 远程连接中")
                .setContentText("绑定 Agent 经内置 Tailscale 连接，切后台不断；点通知回应用")
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentIntent(openIntent)
                .setOngoing(true)
                .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, 0)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "gal_remote"
        private const val NOTIFICATION_ID = 2002
        const val ACTION_STOP = "com.jstone.livegalgame.remote.STOP"
        const val ACTION_PROMOTE = "com.jstone.livegalgame.remote.PROMOTE"
        private const val EXTRA_VIA_FGS = "viaFgs"

        fun start(context: Context) {
            val intent = Intent(context, RemoteService::class.java)
            // 悬浮窗前台服务已保活时普通启动即可，避免重复通知；
            // 否则必须 startForegroundService 并在 onCreate 及时 startForeground
            if (GalState.overlayActive.value) {
                context.startService(intent)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent.putExtra(EXTRA_VIA_FGS, true)
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, RemoteService::class.java)
                .setAction(ACTION_STOP)
            // 服务没在跑时 startService 会短暂拉起再自停，可接受；
            // 直接 stopService 则 onDestroy 里远程进程可能没停干净，故走 ACTION_STOP
            runCatching { context.startService(intent) }
                .onFailure {
                    RemoteServer.stop()
                    context.stopService(Intent(context, RemoteService::class.java))
                }
        }

        /** 悬浮窗关闭后调用：远程还开着就补挂前台通知保活。 */
        fun promoteIfNeeded(context: Context) {
            if (GalSettings.analysisMode(context) == "agent" &&
                GalSettings.remoteEnabled(context)
            ) {
                val intent = Intent(context, RemoteService::class.java)
                    .setAction(ACTION_PROMOTE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    intent.putExtra(EXTRA_VIA_FGS, true)
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}
