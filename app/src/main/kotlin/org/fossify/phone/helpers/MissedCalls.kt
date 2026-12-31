package org.fossify.phone.helpers

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract.PhoneLookup
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.getIntValue
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getStringValueOrNull
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.helpers.PERMISSION_READ_CALL_LOG
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.phone.R
import org.fossify.phone.activities.DialerActivity
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.activities.NumberSheetActivity
import org.fossify.phone.extensions.config
import org.fossify.phone.models.CallContact
import org.fossify.phone.receivers.MissedCallReceiver

/** One notification for each person whose call was missed. Without it the phone lets another calling app show them. */
class MissedCalls(private val context: Context) {
    class Missed(val number: String, val cachedName: String, val count: Int, val time: Long)

    private class Person(val name: String, val photoUri: String)

    private val config = context.config
    private val manager = context.notificationManager

    private fun isOurJob() = context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER) && context.hasPermission(PERMISSION_READ_CALL_LOG)

    /** The history is written a moment after a call ends, so with [isExpected] it looks more times. Needs a background thread. */
    fun update(isExpected: Boolean) {
        if (!isOurJob()) return
        repeat(if (isExpected) TRIES else 1) { attempt ->
            if (attempt > 0) Thread.sleep(WAIT_MS)
            if (show() && isExpected) return
        }
    }

    /** The user has seen them, in the list or by swiping the notification away. */
    fun seen() {
        config.missedCallsSeen = System.currentTimeMillis()
        manager.activeNotifications.filter { it.id == ID }.forEach { manager.cancel(it.tag, ID) }
    }

    /** Returns whether there is a call that has not been announced yet. */
    private fun show(): Boolean = synchronized(LOCK) {
        val people = find()
        val isNews = people.any { it.time > config.missedCallsAnnounced }
        val shownTags = manager.activeNotifications.filter { it.id == ID }.mapNotNull { it.tag }.toSet()
        val tags = people.map { tagOf(it) }
        (shownTags - tags.toSet() - SUMMARY).forEach { manager.cancel(it, ID) }
        if (people.isEmpty()) {
            manager.cancel(SUMMARY, ID)
            return false
        }

        createChannel()
        people.forEach { missed ->
            // what is already there stays as it is
            if (missed.time > config.missedCallsAnnounced || tagOf(missed) !in shownTags) manager.notify(tagOf(missed), ID, build(missed))
        }
        if (people.size > 1) manager.notify(SUMMARY, ID, buildSummary(people)) else manager.cancel(SUMMARY, ID)
        config.missedCallsAnnounced = people.maxOf { it.time }
        isNews
    }

    /** People whose last call was missed since the user looked, the newest first. */
    private fun find(): List<Missed> {
        val since = maxOf(config.missedCallsSeen, System.currentTimeMillis() - MAX_AGE_MS)
        val calls = LinkedHashMap<String, ArrayList<Pair<Int, Missed>>>()
        val projection = arrayOf(Calls.NUMBER, Calls.CACHED_NAME, Calls.DATE, Calls.TYPE)
        context.contentResolver.query(Calls.CONTENT_URI, projection, "${Calls.DATE} > ?", arrayOf(since.toString()), "${Calls.DATE} DESC")?.use { cursor ->
            while (cursor.moveToNext()) {
                val number = cursor.getStringValueOrNull(Calls.NUMBER).orEmpty()
                val call = Missed(number, cursor.getStringValueOrNull(Calls.CACHED_NAME).orEmpty(), 1, cursor.getLongValue(Calls.DATE))
                calls.getOrPut(DialSearch.numberKey(number)) { ArrayList() } += cursor.getIntValue(Calls.TYPE) to call
            }
        }
        return calls.values.mapNotNull { rows ->
            // a reminder will come instead
            if (Reminders(context).of(rows.first().second.number) != null) return@mapNotNull null
            // once they have spoken there is nothing to announce
            val missed = rows.takeWhile { it.first == Calls.MISSED_TYPE }.map { it.second }
            missed.firstOrNull()?.let { Missed(it.number, it.cachedName, missed.size, it.time) }
        }.sortedByDescending { it.time }.take(MAX_SHOWN)
    }

    private fun tagOf(missed: Missed) = "missed " + DialSearch.numberKey(missed.number)

    private fun findPerson(missed: Missed): Person {
        if (missed.number.isBlank()) return Person(context.getString(R.string.unknown_caller), "")
        val fallback = missed.cachedName.ifBlank { missed.number.formatPhoneNumber() }
        if (!context.hasPermission(PERMISSION_READ_CONTACTS)) return Person(fallback, "")
        return runCatching {
            val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(missed.number))
            context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_URI), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                Person(cursor.getStringValueOrNull(PhoneLookup.DISPLAY_NAME) ?: fallback, cursor.getStringValueOrNull(PhoneLookup.PHOTO_URI).orEmpty())
            }
        }.getOrNull() ?: Person(fallback, "")
    }

    private fun textOf(count: Int) = if (count == 1) context.getString(R.string.missed_call) else context.getString(R.string.missed_calls, count)

    private fun build(missed: Missed): Notification {
        val person = findPerson(missed)
        val photo = CallContactAvatarHelper(context).getCallContactAvatar(CallContact(person.name, person.photoUri, missed.number, ""))
            ?: SimpleContactsHelper(context).getContactLetterIcon(person.name)
        val builder = newBuilder()
            .setContentTitle(person.name)
            .setContentText(textOf(missed.count))
            .setLargeIcon(photo)
            .setWhen(missed.time)
            .setShowWhen(true)
            .setNumber(missed.count)
        if (missed.number.isNotBlank()) {
            val call = Intent(context, DialerActivity::class.java).setAction(Intent.ACTION_CALL).setData(Uri.fromParts("tel", missed.number, null))
            val message = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", missed.number, null))
            builder.addAction(action(R.drawable.ic_line_phone, R.string.missed_call_back, call))
            builder.addAction(action(R.drawable.ic_line_sms, R.string.call_message, message))
            val remind = NumberSheetActivity.getIntent(context, missed.number, NumberSheetActivity.ACTION_REMIND).putExtra(NumberSheetActivity.EXTRA_NAME, person.name)
            builder.addAction(action(R.drawable.ic_line_bell, R.string.reminder_short, remind))
        }
        return builder.build()
    }

    private fun buildSummary(people: List<Missed>) = newBuilder()
        .setContentTitle(textOf(people.sumOf { it.count }))
        .setGroupSummary(true)
        .build()

    private fun newBuilder() = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_call_missed_vector)
        .setColor(context.getColor(R.color.color_missed_call))
        .setCategory(Notification.CATEGORY_MISSED_CALL)
        .setGroup(CHANNEL)
        .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
        .setAutoCancel(true)
        .setContentIntent(openHistory())
        .setDeleteIntent(
            PendingIntent.getBroadcast(
                context, 0, Intent(context, MissedCallReceiver::class.java).setAction(MissedCallReceiver.ACTION_SEEN), PendingIntent.FLAG_IMMUTABLE
            )
        )

    private fun openHistory() =
        PendingIntent.getActivity(context, 0, historyIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    // the number in the data keeps the intents of different people apart
    private fun action(icon: Int, title: Int, intent: Intent) = Notification.Action.Builder(
        Icon.createWithResource(context, icon), context.getString(title),
        PendingIntent.getActivity(
            context, 0, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    ).build()

    @SuppressLint("WrongConstant")
    private fun createChannel() = manager.createNotificationChannel(
        NotificationChannel(CHANNEL, context.getString(R.string.missed_calls_channel), NotificationManager.IMPORTANCE_DEFAULT)
    )

    companion object {
        fun historyIntent(context: Context): Intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        const val CHANNEL = "missed_calls"
        const val ID = 43
        private const val SUMMARY = "missed calls"
        private const val TRIES = 5
        private const val WAIT_MS = 700L
        private const val MAX_SHOWN = 8
        private const val MAX_AGE_MS = 24 * 3_600_000L
        private val LOCK = Any()
    }
}
