package com.rkbuy.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rkbuy.R
import com.rkbuy.engine.RunSnapshot
import com.rkbuy.engine.StopReason
import com.rkbuy.engine.UNCONFIRMED_WARNING_MESSAGE
import com.rkbuy.ui.MainActivity

/**
 * Manages the 4 dedicated notification channels required by Sections 3, 12 (Phase 7), and 15:
 * 1. [CHANNEL_PROGRESS] (`rkbuy_progress`): silent ongoing run progress
 * 2. [CHANNEL_PIN_NEEDED] (`rkbuy_pin_needed`): high-importance heads-up alert when user must enter PIN
 * 3. [CHANNEL_STOPPED] (`rkbuy_stopped`): high-importance alert when a run stops early / fails / is UNCONFIRMED
 * 4. [CHANNEL_COMPLETE] (`rkbuy_complete`): completion alert when all N purchases succeed
 */
object NotificationHelper {

    const val CHANNEL_PROGRESS = "rkbuy_progress"
    const val CHANNEL_PIN_NEEDED = "rkbuy_pin_needed"
    const val CHANNEL_STOPPED = "rkbuy_stopped"
    const val CHANNEL_COMPLETE = "rkbuy_complete"

    const val NOTIFICATION_ID_PROGRESS = 710
    const val NOTIFICATION_ID_PIN_NEEDED = 711
    const val NOTIFICATION_ID_STOPPED = 712
    const val NOTIFICATION_ID_COMPLETE = 713

    fun registerChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val channels = listOf(
            NotificationChannel(
                CHANNEL_PROGRESS,
                "Run progress",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Ongoing progress while RK Buy is running a purchase loop or dry run."
                setShowBadge(false)
            },
            NotificationChannel(
                CHANNEL_PIN_NEEDED,
                "PIN needed",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts you when it is your turn to enter your PIN in the system USSD dialog."
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_STOPPED,
                "Run stopped",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts you if a run stops due to failure, menu change, or unconfirmed payment."
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_COMPLETE,
                "Run complete",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifies you when all purchases in a run have been confirmed."
            },
        )
        nm.createNotificationChannels(channels)
    }

    fun canPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    private fun openAppPendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun buildProgressNotification(
        context: Context,
        title: String,
        body: String,
        stopPendingIntent: PendingIntent,
    ): Notification =
        NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_rkbuy)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppPendingIntent(context))
            .addAction(0, "Stop", stopPendingIntent)
            .build()

    fun notifyProgress(
        context: Context,
        title: String,
        body: String,
        stopPendingIntent: PendingIntent,
    ) {
        if (!canPostNotifications(context)) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(
                NOTIFICATION_ID_PROGRESS,
                buildProgressNotification(context, title, body, stopPendingIntent),
            )
        } catch (_: SecurityException) {
        }
    }

    fun notifyPinNeeded(
        context: Context,
        flowTitle: String,
        purchaseIndex: Int,
        targetCount: Int,
    ) {
        if (!canPostNotifications(context)) return
        val title = "Enter your PIN now ($purchaseIndex of $targetCount) · $flowTitle"
        val body =
            "Type your PIN in the phone's USSD dialog and tap Send. RK Buy never reads, stores, or types your PIN."
        val notification = NotificationCompat.Builder(context, CHANNEL_PIN_NEEDED)
            .setSmallIcon(R.drawable.ic_stat_rkbuy)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent(context))
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(NOTIFICATION_ID_PIN_NEEDED, notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelPinNeeded(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.cancel(NOTIFICATION_ID_PIN_NEEDED)
        } catch (_: Exception) {
        }
    }

    fun notifyRunComplete(context: Context, snap: RunSnapshot) {
        cancelPinNeeded(context)
        if (!canPostNotifications(context)) return
        val title = if (snap.dryRun) {
            "Dry run complete · ${snap.flowTitle.orEmpty()}"
        } else {
            "Run complete: ${snap.confirmedCount} of ${snap.targetCount} confirmed"
        }
        val body = snap.statusMessage
        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_rkbuy)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent(context))
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(NOTIFICATION_ID_COMPLETE, notification)
        } catch (_: SecurityException) {
        }
    }

    fun notifyRunStopped(context: Context, snap: RunSnapshot) {
        cancelPinNeeded(context)
        if (!canPostNotifications(context)) return
        val isUnconfirmed = snap.stopReason == StopReason.UNCONFIRMED
        val title = if (isUnconfirmed) {
            "Purchase UNCONFIRMED · Check SMS & balance"
        } else {
            "Run stopped (${snap.stopReason ?: snap.phase}) · ${snap.confirmedCount}/${snap.targetCount} confirmed"
        }
        val body = if (isUnconfirmed) {
            UNCONFIRMED_WARNING_MESSAGE
        } else {
            snap.statusMessage
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_STOPPED)
            .setSmallIcon(R.drawable.ic_stat_rkbuy)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent(context))
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(NOTIFICATION_ID_STOPPED, notification)
        } catch (_: SecurityException) {
        }
    }
}
