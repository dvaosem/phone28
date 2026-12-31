package org.fossify.phone.services

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.DisconnectCause
import android.telecom.InCallService
import org.fossify.commons.extensions.canUseFullScreenIntent
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.PERMISSION_POST_NOTIFICATIONS
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.phone.activities.CallActivity
import org.fossify.phone.activities.NumberSheetActivity
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.getStateCompat
import org.fossify.phone.extensions.isOutgoing
import org.fossify.phone.extensions.keyguardManager
import org.fossify.phone.extensions.powerManager
import org.fossify.phone.helpers.CallManager
import org.fossify.phone.helpers.CallNotificationManager
import org.fossify.phone.helpers.FlipToSilence
import org.fossify.phone.helpers.MissedCalls
import org.fossify.phone.helpers.Reminders
import org.fossify.phone.helpers.NoCall
import org.fossify.phone.models.Events
import org.greenrobot.eventbus.EventBus

class CallService : InCallService() {
    private val callNotificationManager by lazy { CallNotificationManager(this) }

    private val flipToSilence by lazy { FlipToSilence(applicationContext) }

    private val callListener = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            if (state != Call.STATE_RINGING) flipToSilence.stop()
            if (state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING) {
                callNotificationManager.cancelNotification()
            } else {
                callNotificationManager.setupNotification()
            }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallManager.onCallAdded(call)
        CallManager.inCallService = this
        call.registerCallback(callListener)

        if (call.getStateCompat() == Call.STATE_RINGING && config.flipToSilence) flipToSilence.start()

        // Incoming/Outgoing (locked): high priority (FSI)
        // Incoming (unlocked): if user opted in, low priority ➜ manual activity start, otherwise high priority (FSI)
        // Outgoing (unlocked): low priority ➜ manual activity start
        val isIncoming = !call.isOutgoing()
        val isDeviceLocked = !powerManager.isInteractive || keyguardManager.isDeviceLocked
        val lowPriority = when {
            isIncoming && isDeviceLocked -> false
            !isIncoming && isDeviceLocked -> false
            isIncoming && !isDeviceLocked -> config.alwaysShowFullscreen
            else -> true
        }

        callNotificationManager.setupNotification(lowPriority)
        if (
            lowPriority
            || !hasPermission(PERMISSION_POST_NOTIFICATIONS)
            || !canUseFullScreenIntent()
        ) {
            try {
                startActivity(CallActivity.getStartIntent(this))
            } catch (_: Exception) {
                // seems like startActivity can throw AndroidRuntimeException and
                // ActivityNotFoundException, not yet sure when and why, lets show a notification
                callNotificationManager.setupNotification()
            }
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callListener)
        flipToSilence.stop()
        val wasPrimaryCall = call == CallManager.getPrimaryCall()
        CallManager.onCallRemoved(call)
        if (CallManager.getPhoneState() == NoCall) {
            CallManager.inCallService = null
            callNotificationManager.cancelNotification()
        } else {
            callNotificationManager.setupNotification()
            if (wasPrimaryCall) {
                startActivity(CallActivity.getStartIntent(this))
            }
        }

        EventBus.getDefault().post(Events.RefreshCallLog)
        // some phones do not tell about a missed call, and one that was called back is not news any more
        val isMissed = call.details?.disconnectCause?.code == DisconnectCause.MISSED
        ensureBackgroundThread {
            if (!isMissed) Thread.sleep(LOG_DELAY_MS)
            runCatching { MissedCalls(applicationContext).update(isExpected = isMissed) }
        }
        afterCall(call)
    }

    private fun afterCall(call: Call) {
        val number = call.details?.handle?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
        val start = call.details?.connectTimeMillis ?: 0L
        if (start <= 0L || number.isEmpty()) return
        val context = applicationContext
        ensureBackgroundThread {
            runCatching { Reminders(context).spoken(number, start) }
            // the end of the call is seen first
            Thread.sleep(LOG_DELAY_MS)
            if (CallManager.getPhoneState() != NoCall) return@ensureBackgroundThread
            runCatching {
                if (!NumberSheetActivity.shouldOffer(context, number)) return@runCatching
                val isAway = !context.powerManager.isInteractive || context.keyguardManager.isKeyguardLocked
                if (isAway) NumberSheetActivity.notify(context, number) else context.startActivity(NumberSheetActivity.getIntent(context, number))
            }
        }
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        if (audioState != null) {
            CallManager.onAudioStateChanged(audioState)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        callNotificationManager.cancelNotification()
    }

    private companion object {
        const val LOG_DELAY_MS = 1500L
    }
}
