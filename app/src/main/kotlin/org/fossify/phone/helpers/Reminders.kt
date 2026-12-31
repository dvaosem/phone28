package org.fossify.phone.helpers

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.phone.R
import org.fossify.phone.activities.DialerActivity
import org.fossify.phone.extensions.config
import org.fossify.phone.receivers.ReminderReceiver
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalTime

data class Reminder(val number: String, val name: String, val time: Long, val created: Long) {
    val key get() = DialSearch.numberKey(number)
}

/** "Call this person later." One for each number. */
class Reminders(private val context: Context) {
    private val config = context.config
    private val manager = context.notificationManager
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun all(): List<Reminder> = runCatching {
        val rows = JSONArray(config.callReminders)
        List(rows.length()) { index ->
            rows.getJSONObject(index).run { Reminder(getString("number"), getString("name"), getLong("time"), getLong("created")) }
        }.sortedBy { it.time }
    }.getOrDefault(emptyList())

    fun of(number: String) = all().firstOrNull { it.key == DialSearch.numberKey(number) }

    fun set(number: String, name: String, time: Long) = synchronized(LOCK) {
        val reminder = Reminder(number, name, time, System.currentTimeMillis())
        save(all().filter { it.key != reminder.key } + reminder)
        manager.cancel(tagOf(number), ID)
        schedule(reminder)
    }

    fun cancel(number: String) = synchronized(LOCK) {
        manager.cancel(tagOf(number), ID)
        val key = DialSearch.numberKey(number)
        if (all().none { it.key == key }) return@synchronized
        save(all().filter { it.key != key })
        alarms.cancel(alarmIntent(number))
    }

    /** They have spoken, unless the reminder was made only during that call. */
    fun spoken(number: String, callStart: Long) {
        val reminder = of(number)
        if (reminder == null || reminder.created < callStart) cancel(number)
    }

    /** The alarms are gone after a restart of the phone, the ones that were missed come at once. */
    fun restore() = all().forEach { schedule(it) }

    fun fire(number: String) = synchronized(LOCK) {
        val reminder = of(number) ?: return@synchronized
        save(all().filter { it.key != reminder.key })
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH)
        )
        manager.notify(tagOf(number), ID, build(reminder))
    }

    private fun save(reminders: List<Reminder>) {
        config.callReminders = JSONArray(reminders.map {
            JSONObject().put("number", it.number).put("name", it.name).put("time", it.time).put("created", it.created)
        }).toString()
    }

    private fun schedule(reminder: Reminder) {
        val intent = alarmIntent(reminder.number)
        val isExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (isExact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.time, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.time, intent)
        }
    }

    private fun alarmIntent(number: String) = broadcast(ReminderReceiver.ACTION_FIRE, number)

    // the number in the data keeps the intents of different people apart
    private fun broadcast(action: String, number: String, name: String = "") = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java).setAction(action).setData(Uri.fromParts("tel", number, null)).putExtra(ReminderReceiver.EXTRA_NAME, name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun build(reminder: Reminder): Notification {
        val call = PendingIntent.getActivity(
            context, 0,
            Intent(context, DialerActivity::class.java).setAction(Intent.ACTION_CALL).setData(Uri.fromParts("tel", reminder.number, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(context, 0, MissedCalls.historyIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun action(icon: Int, title: Int, intent: PendingIntent) = Notification.Action.Builder(Icon.createWithResource(context, icon), context.getString(title), intent).build()
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_line_bell)
            .setContentTitle(context.getString(R.string.reminder_title, reminder.name))
            .setContentText(context.getString(R.string.reminder_text))
            .setLargeIcon(SimpleContactsHelper(context).getContactLetterIcon(reminder.name))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(action(R.drawable.ic_line_phone, R.string.action_call, call))
            .addAction(action(R.drawable.ic_line_bell, R.string.reminder_snooze, broadcast(ReminderReceiver.ACTION_SNOOZE, reminder.number, reminder.name)))
            .build()
    }

    enum class Moment { QUARTER, HOUR, EVENING, MORNING }

    companion object {
        const val ID = 44
        private const val CHANNEL = "call_reminders"
        private val LOCK = Any()
        private val EVENING = LocalTime.of(18, 0)
        private val MORNING = LocalTime.of(9, 0)

        fun tagOf(number: String) = "reminder " + DialSearch.numberKey(number)

        /** The evening is offered only while it is more than an hour away. After midnight the morning is the same day. */
        fun getMoments(now: LocalDateTime): List<Pair<Moment, LocalDateTime>> {
            val evening = now.toLocalDate().atTime(EVENING)
            val morning = now.toLocalDate().plusDays(if (now.hour < 5) 0 else 1).atTime(MORNING)
            return listOfNotNull(
                Moment.QUARTER to now.plusMinutes(15),
                Moment.HOUR to now.plusHours(1),
                (Moment.EVENING to evening).takeIf { now.plusHours(1) < evening },
                Moment.MORNING to morning
            )
        }

        fun format(context: Context, time: Long): String {
            val day = if (DateUtils.isToday(time)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
            return DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME or day)
        }
    }
}
