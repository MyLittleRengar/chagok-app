package com.project.autoledger

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import java.util.concurrent.TimeUnit

object Health {
    private const val CHANNEL = "health"
    private const val NOTI_ID = 1001
    private const val WARN_GAP_MS = 12L * 60 * 60 * 1000

    fun accessOn(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun batteryOk(ctx: Context): Boolean =
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(ctx.packageName)

    fun notifOk(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

    fun clearIfOn(ctx: Context) {
        if (accessOn(ctx)) NotificationManagerCompat.from(ctx).cancel(NOTI_ID)
    }

    /** 알림 접근이 꺼져 있으면 경고 알림을 보냄 (12시간에 한 번) */
    fun warnIfOff(ctx: Context) {
        if (accessOn(ctx)) {
            clearIfOn(ctx)
            return
        }
        val prefs = ctx.getSharedPreferences("chagok_health", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("lastWarn", 0L) < WARN_GAP_MS) return
        if (!notifOk(ctx)) return

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "수집 상태 알림", NotificationManager.IMPORTANCE_DEFAULT)
        )

        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(
            ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val noti = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("결제 알림 수집이 꺼져 있어요")
            .setContentText("눌러서 알림 접근을 다시 켜 주세요. 그 전에는 결제가 자동으로 기록되지 않아요.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("눌러서 알림 접근을 다시 켜 주세요. 그 전에는 결제가 자동으로 기록되지 않아요.")
            )
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(NOTI_ID, noti)
            prefs.edit().putLong("lastWarn", now).apply()
        } catch (e: SecurityException) {
            // 알림 권한이 없으면 건너뜀
        }
    }
}

class HealthWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Health.warnIfOff(applicationContext)
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "health",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<HealthWorker>(6, TimeUnit.HOURS).build()
            )
        }
    }
}