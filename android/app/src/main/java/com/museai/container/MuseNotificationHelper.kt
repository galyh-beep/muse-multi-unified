package com.museai.container

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Notifikasi + badge launcher (v2.0.0).
 *
 * Privasi: isi notifikasi generik — tidak memuat cuplikan pesan,
 * email, token, atau isi sensitif lain.
 *
 * Badge launcher memakai jalur standar Android (API 26+): satu
 * notifikasi ringkasan grup berprioritas rendah dengan setNumber()
 * total unread akun yang TIDAK dibisukan; launcher yang mendukung
 * (mis. One UI) menampilkan angka itu di ikon aplikasi. Tanpa
 * dependensi baru (bukan ShortcutBadger / BadgeProvider lama).
 * Konsekuensi: notifikasi ringkasan tampil di shade selama masih
 * ada unread dari akun yang tidak dibisukan.
 */
object MuseNotificationHelper {
    const val EXTRA_ACCOUNT_ID = "extra_account_id"
    private const val CHANNEL_MESSAGES = "muse_incoming_messages"
    private const val CHANNEL_APPROVALS = "muse_approvals"
    private const val CHANNEL_BADGE = "muse_badge"
    private const val GROUP_MESSAGES = "muse_incoming_group"
    private const val BADGE_SUMMARY_ID = 999001

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            "Pesan Masuk Muse",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifikasi balasan atau pesan baru dari akun Muse AI"
        }

        val approvalChannel = NotificationChannel(
            CHANNEL_APPROVALS,
            "Persetujuan Muse",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifikasi permintaan persetujuan (Approvals) yang menunggu tindakan"
        }

        val badgeChannel = NotificationChannel(
            CHANNEL_BADGE,
            "Belum dibaca",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Menjaga badge jumlah belum dibaca di ikon aplikasi"
            setShowBadge(true)
        }

        manager.createNotificationChannel(msgChannel)
        manager.createNotificationChannel(approvalChannel)
        manager.createNotificationChannel(badgeChannel)
    }

    fun showIncomingMessage(
        context: Context,
        accountId: String,
        accountLabel: String
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        // Generik: tidak membocorkan isi pesan.
        val contentText = "Ada pesan baru di akun $accountLabel"
        val pendingIntent = buildAccountPendingIntent(context, accountId, requestCodeOffset = 100)

        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$accountLabel • Pesan Baru")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setGroup(GROUP_MESSAGES)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify(("msg_$accountId").hashCode(), notification)
        }
    }

    fun showApprovalAlert(
        context: Context,
        accountId: String,
        accountLabel: String,
        count: Int
    ) {
        if (count <= 0 || !canPostNotifications(context)) return
        ensureChannels(context)

        val contentText = "$count permintaan persetujuan menunggu di $accountLabel"
        val pendingIntent = buildAccountPendingIntent(context, accountId, requestCodeOffset = 200)

        val notification = NotificationCompat.Builder(context, CHANNEL_APPROVALS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$accountLabel • Approval Dibutuhkan")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify(("appr_$accountId").hashCode(), notification)
        }
    }

    /** Cabut notifikasi pesan/approval milik satu akun (dibuka/dibisukan/dihapus). */
    fun cancelAccountNotifications(context: Context, accountId: String) {
        val manager = NotificationManagerCompat.from(context)
        runCatching { manager.cancel(("msg_$accountId").hashCode()) }
        runCatching { manager.cancel(("appr_$accountId").hashCode()) }
    }

    /**
     * Sinkronkan badge launcher dengan total unread akun yang tidak
     * dibisukan. Total 0 (atau izin notifikasi tidak ada) = cabut
     * notifikasi ringkasan sehingga badge hilang.
     */
    fun syncLauncherBadge(context: Context, totalUnreadUnmuted: Int) {
        val manager = NotificationManagerCompat.from(context)
        if (totalUnreadUnmuted <= 0 || !canPostNotifications(context)) {
            runCatching { manager.cancel(BADGE_SUMMARY_ID) }
            return
        }
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            BADGE_SUMMARY_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_BADGE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Muse Multi")
            .setContentText("$totalUnreadUnmuted pesan belum dibaca")
            .setNumber(totalUnreadUnmuted)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setGroup(GROUP_MESSAGES)
            .setGroupSummary(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pendingIntent)
            .build()
        runCatching { manager.notify(BADGE_SUMMARY_ID, notification) }
    }

    private fun buildAccountPendingIntent(
        context: Context,
        accountId: String,
        requestCodeOffset: Int
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ACCOUNT_ID, accountId)
        }
        return PendingIntent.getActivity(
            context,
            accountId.hashCode() + requestCodeOffset,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}
