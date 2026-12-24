package com.gwaje.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.gwaje.app.domain.Rules
import com.gwaje.app.domain.WarningType
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** 하루 한 번(오전 9시 무렵) 조치·확인 경고를 알린다. 정확한 시각은 휴대폰 절전 정책에 따라 늦어질 수 있다. */
class WarningWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val snapshot = (applicationContext as App).repo.snapshot()
        val warnings = Rules.warnings(snapshot, LocalDate.now())
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (warnings.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return Result.success()
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return Result.success()

        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "이슈 경고", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val action = warnings.count { it.type == WarningType.ACTION }
        val check = warnings.count { it.type == WarningType.CHECK }
        val lines = warnings.take(6).joinToString("\n") { "${it.issue.code} ${it.type.label} ${it.days}일째: ${it.issue.problem}" }
        val open = PendingIntent.getActivity(
            applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(applicationContext, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("이슈 경고 ${warnings.size}건")
                .setContentText("조치 미완료 ${action}건, 확인 미완료 ${check}건")
                .setStyle(NotificationCompat.BigTextStyle().bigText(lines))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "issue_warning"
        private const val NOTIFICATION_ID = 1

        fun schedule(context: Context) {
            val now = LocalDateTime.now()
            var next = now.toLocalDate().atTime(9, 0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val request = PeriodicWorkRequestBuilder<WarningWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("issue_warning", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
