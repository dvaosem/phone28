package org.fossify.phone.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.phone.extensions.clearMissedCalls
import org.fossify.phone.helpers.MissedCalls

/** The phone leaves the notification to the default calling app only when it has this receiver. */
class MissedCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_SEEN -> context.clearMissedCalls()
            TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION -> {
                val count = intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0)
                val pending = goAsync()
                ensureBackgroundThread {
                    // zero means that they were seen somewhere else, on a watch for example
                    runCatching { MissedCalls(context.applicationContext).run { if (count > 0) update(isExpected = true) else seen() } }
                    pending?.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_SEEN = "com.dvaosem.phone28.MISSED_CALLS_SEEN"
    }
}
