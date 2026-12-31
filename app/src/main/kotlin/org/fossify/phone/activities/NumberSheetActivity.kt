package org.fossify.phone.activities

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.launchSendSMSIntent
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.phone.R
import org.fossify.phone.dialogs.ListSheet
import org.fossify.phone.dialogs.RemindSheet
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.launchCreateNewContactIntent
import org.fossify.phone.extensions.searchNumberOnWeb
import org.fossify.phone.helpers.DialSearch

/** A sheet about one number that comes from outside the app: after a call with a stranger or from a notification. */
class NumberSheetActivity : SimpleActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val number = intent.data?.schemeSpecificPart.orEmpty()
        if (number.isEmpty()) {
            finish()
            return
        }
        if (intent.action == ACTION_REMIND) {
            RemindSheet(this, number, intent.getStringExtra(EXTRA_NAME) ?: number.formatPhoneNumber()) { finish() }.show()
        } else {
            notificationManager.cancel(ID)
            offer(number)
        }
    }

    private fun offer(number: String) {
        ListSheet(this, number.formatPhoneNumber()).apply {
            row(R.drawable.ic_line_person_add, getString(R.string.add_to_contacts)) { launchCreateNewContactIntent(number) }
            row(R.drawable.ic_line_web, getString(R.string.search_on_web)) { searchNumberOnWeb(number) }
            row(R.drawable.ic_line_sms, getString(R.string.call_message)) { launchSendSMSIntent(number) }
            row(R.drawable.ic_line_block, getString(R.string.block_number)) {
                val app = applicationContext
                ensureBackgroundThread { if (app.addBlockedNumber(number)) app.toast(R.string.number_blocked) }
            }
            dialog.setOnDismissListener { finish() }
        }.show()
    }

    companion object {
        const val ACTION_REMIND = "remind"
        const val EXTRA_NAME = "name"
        const val ID = 45
        private const val CHANNEL = "unknown_numbers"
        private const val MIN_DIGITS = 7
        private const val MAX_ASKED = 300

        fun getIntent(context: Context, number: String, action: String = Intent.ACTION_VIEW): Intent =
            Intent(context, NumberSheetActivity::class.java).setAction(action).setData(Uri.fromParts("tel", number, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Only once for each number, the same is always in the menu of the call. Needs a background thread. */
        fun shouldOffer(context: Context, number: String): Boolean {
            val config = context.config
            val key = DialSearch.numberKey(number)
            if (!config.offerUnknownNumbers || number.count { it.isDigit() } < MIN_DIGITS || key in config.offeredNumbers) return false
            if (SimpleContactsHelper(context).existsSync(number) != ContactLookupResult.NotFound) return false
            config.offeredNumbers = (config.offeredNumbers + key).takeLast(MAX_ASKED)
            return true
        }

        /** For a locked phone, where a window would be in the way. */
        fun notify(context: Context, number: String) {
            val manager = context.notificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.unknown_number), NotificationManager.IMPORTANCE_LOW)
            )
            val open = PendingIntent.getActivity(context, 0, getIntent(context, number), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(
                ID, Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_line_person_add)
                    .setContentTitle(number.formatPhoneNumber())
                    .setContentText(context.getString(R.string.unknown_number_offer))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
            )
        }
    }
}
