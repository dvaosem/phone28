package org.fossify.phone.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.phone.helpers.Reminders

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminders = Reminders(context.applicationContext)
        val number = intent.data?.schemeSpecificPart.orEmpty()
        when (intent.action) {
            ACTION_FIRE -> reminders.fire(number)
            ACTION_SNOOZE -> reminders.set(number, intent.getStringExtra(EXTRA_NAME) ?: number, System.currentTimeMillis() + SNOOZE_MS)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> reminders.restore()
        }
    }

    companion object {
        const val ACTION_FIRE = "com.dvaosem.phone28.REMIND"
        const val ACTION_SNOOZE = "com.dvaosem.phone28.REMIND_LATER"
        const val EXTRA_NAME = "name"
        private const val SNOOZE_MS = 3_600_000L
    }
}
