package io.github.agaruppa.miniscrm.board

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.agaruppa.miniscrm.App
import io.github.agaruppa.miniscrm.R
import io.github.agaruppa.miniscrm.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

class BoardAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action.orEmpty()
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as App
                val cfg = app.settings.config.first()

                if (action == Intent.ACTION_BOOT_COMPLETED) {
                    if (cfg.boardNotifyEnabled) {
                        BoardNotificationScheduler.scheduleNext(context, cfg.boardNotifyHour, cfg.boardNotifyMinute)
                    }
                    return@launch
                }

                if (cfg.boardNotifyEnabled && cfg.boardUrl.isNotBlank()) {
                    val snap = app.boardClient.fetchAndMatch(cfg.boardUrl, cfg.boardTruck).getOrNull()
                    if (snap != null) {
                        BoardNotificationScheduler.showBoardNotification(context, snap)
                    }
                    BoardNotificationScheduler.scheduleNext(context, cfg.boardNotifyHour, cfg.boardNotifyMinute)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

object BoardNotificationScheduler {
    private const val CHANNEL_ID = "minis_crm_board"
    private const val NOTIFICATION_ID = 8796
    const val ACTION_MORNING_CHECK = "io.github.agaruppa.miniscrm.ACTION_BOARD_MORNING_CHECK"
    const val ACTION_OPEN_BOARD = "io.github.agaruppa.miniscrm.ACTION_OPEN_BOARD"

    fun scheduleNext(context: Context, hour: Int, minute: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context)
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 5_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(alarmPendingIntent(context))
    }

    fun showBoardNotification(context: Context, snap: DispatchBoardSnapshot) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Утренняя доска работ",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Назначенные объекты и номера нарядов для вашего трака"
            }
            nm.createNotificationChannel(ch)
        }

        val my = snap.myAssignment
        val title = buildString {
            append("Трак ").append(snap.targetTruck)
            if (snap.boardDate.isNotBlank()) append(" · ").append(snap.boardDate)
        }
        val body = when {
            my == null -> "Трак ${snap.targetTruck} не найден на доске"
            my.jobs.isEmpty() -> "Заданий на доске нет"
            my.jobs.all { it.isOff } -> my.jobs.joinToString(", ") { it.rawText }
            else -> my.jobs.joinToString("\n") { j ->
                val wo = if (j.workOrder.isNotBlank()) "${j.workOrder} · " else ""
                val crmTag = if (j.matchedObjectName != null) " [в CRM]" else " [новый]"
                "${j.slot}: $wo${j.siteText.ifBlank { j.rawText }}$crmTag"
            }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_BOARD
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notice = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_widget_search)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(NOTIFICATION_ID, notice)
    }

    private fun alarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, BoardAlarmReceiver::class.java).setAction(ACTION_MORNING_CHECK)
        return PendingIntent.getBroadcast(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
