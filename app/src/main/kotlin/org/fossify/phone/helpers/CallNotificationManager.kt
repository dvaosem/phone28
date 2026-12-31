package org.fossify.phone.helpers

import org.fossify.phone.extensions.getAvailableSIMCardLabels
import org.fossify.commons.helpers.SimpleContactsHelper
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager.IMPORTANCE_DEFAULT
import android.app.NotificationManager.IMPORTANCE_HIGH
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.telecom.Call
import android.widget.RemoteViews
import androidx.annotation.LayoutRes
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.setText
import org.fossify.commons.extensions.setVisibleIf
import org.fossify.phone.R
import org.fossify.phone.activities.CallActivity
import org.fossify.phone.receivers.CallActionReceiver

class CallNotificationManager(private val context: Context) {
    companion object {
        private const val CALL_NOTIFICATION_ID = 42
        private const val ACCEPT_CALL_CODE = 0
        private const val DECLINE_CALL_CODE = 1
        private const val REPLY_CODE = 2
    }

    private val notificationManager = context.notificationManager
    private val callContactAvatarHelper = CallContactAvatarHelper(context)

    @SuppressLint("NewApi")
    fun setupNotification(lowPriority: Boolean = false) {
        getCallContact(context.applicationContext, CallManager.getPrimaryCall()) { callContact ->
            val callContactAvatar = callContactAvatarHelper.getCallContactAvatar(callContact)
            val callState = CallManager.getState()
            val isHighPriority = callState == Call.STATE_RINGING && !lowPriority
            val channelId =
                if (isHighPriority) "simple_dialer_call_high_priority" else "simple_dialer_call"
            createNotificationChannel(isHighPriority, channelId)

            val openAppIntent = CallActivity.getStartIntent(context)
            val openAppPendingIntent =
                PendingIntent.getActivity(context, 0, openAppIntent, PendingIntent.FLAG_MUTABLE)

            val acceptCallIntent = Intent(context, CallActionReceiver::class.java)
            acceptCallIntent.action = ACCEPT_CALL
            val acceptPendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    ACCEPT_CALL_CODE,
                    acceptCallIntent,
                    PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE
                )

            val declineCallIntent = Intent(context, CallActionReceiver::class.java)
            declineCallIntent.action = DECLINE_CALL
            val declinePendingIntent =
                PendingIntent.getBroadcast(
                    context,
                    DECLINE_CALL_CODE,
                    declineCallIntent,
                    PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE
                )

            // choosing the message needs a screen, so this one opens the call
            val replyPendingIntent = PendingIntent.getActivity(
                context, REPLY_CODE, CallActivity.getStartIntent(context).putExtra(CallActivity.EXTRA_REPLY, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val callerName = callContact.name.ifEmpty { context.getString(R.string.unknown_caller) }

            val contentTextId = when (callState) {
                Call.STATE_RINGING -> R.string.is_calling
                Call.STATE_DIALING -> R.string.dialing
                Call.STATE_DISCONNECTED -> R.string.call_ended
                Call.STATE_DISCONNECTING -> R.string.call_ending
                else -> R.string.ongoing_call
            }

            // both layouts use the same ids, what a layout does not have is skipped
            fun buildView(@LayoutRes layout: Int) = RemoteViews(context.packageName, layout).apply {
                setText(R.id.notification_caller_name, callerName)
                setText(R.id.notification_call_status, context.getString(contentTextId))
                val sims = context.getAvailableSIMCardLabels().sortedBy { it.id }
                val sim = sims.firstOrNull { it.handle == CallManager.getPrimaryCall()?.details?.accountHandle }
                setVisibleIf(R.id.notification_sim, sims.size > 1 && sim != null)
                if (sim != null) {
                    setText(R.id.notification_sim, "SIM ${sim.id}")
                    setTextColor(R.id.notification_sim, sim.color)
                }
                val canReply = CallManager.canReplyWithMessage()
                setVisibleIf(R.id.notification_reply, canReply)
                if (canReply) setOnClickPendingIntent(R.id.notification_reply, replyPendingIntent)
                setVisibleIf(R.id.notification_accept_call, callState == Call.STATE_RINGING)

                if (layout == R.layout.call_notification_big && callState != Call.STATE_RINGING) {
                    setText(R.id.notification_decline_call, context.getString(R.string.end_call))
                }
                setOnClickPendingIntent(R.id.notification_decline_call, declinePendingIntent)
                setOnClickPendingIntent(R.id.notification_accept_call, acceptPendingIntent)
                // a tap on the name or on the arrows opens the whole call screen
                setOnClickPendingIntent(R.id.notification_holder, openAppPendingIntent)
                setOnClickPendingIntent(R.id.notification_full_screen, openAppPendingIntent)

                if (callContactAvatar != null) {
                    setImageViewBitmap(
                        R.id.notification_thumbnail,
                        callContactAvatarHelper.getCircularBitmap(callContactAvatar)
                    )
                } else {
                    setImageViewBitmap(R.id.notification_thumbnail, SimpleContactsHelper(context).getContactLetterIcon(callContact.name))
                }
            }

            val builder = Notification.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_line_phone)
                .setContentIntent(openAppPendingIntent)
                .setCategory(Notification.CATEGORY_CALL)
                // read out loud and shown by watches and other places that do not use our layout
                .setContentTitle(callerName)
                .setContentText(context.getString(contentTextId))
                .setCustomContentView(buildView(R.layout.call_notification))
                .setCustomHeadsUpContentView(buildView(R.layout.call_notification))
                .setCustomBigContentView(buildView(R.layout.call_notification_big))
                .setOngoing(true)
                .setUsesChronometer(callState == Call.STATE_ACTIVE)
                .setChannelId(channelId)
                .setStyle(Notification.DecoratedCustomViewStyle())

            if (isHighPriority) {
                builder.setFullScreenIntent(openAppPendingIntent, true)
            }

            val notification = builder.build()
            // it's rare but possible for the call state to change by now
            if (CallManager.getState() == callState) {
                notificationManager.notify(CALL_NOTIFICATION_ID, notification)
            }
        }
    }

    fun createNotificationChannel(isHighPriority: Boolean, channelId: String) {
        val name = if (isHighPriority) {
            context.getString(R.string.call_notification_channel_high_priority)
        } else {
            context.getString(R.string.call_notification_channel)
        }

        val importance = if (isHighPriority) IMPORTANCE_HIGH else IMPORTANCE_DEFAULT
        NotificationChannel(channelId, name, importance).apply {
            setSound(null, null)
            notificationManager.createNotificationChannel(this)
        }
    }

    fun cancelNotification() {
        notificationManager.cancel(CALL_NOTIFICATION_ID)
    }
}
