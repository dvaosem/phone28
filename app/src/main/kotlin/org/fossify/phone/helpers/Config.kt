package org.fossify.phone.helpers

import android.content.Context
import android.net.Uri
import android.telecom.PhoneAccountHandle
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Locale
import org.fossify.commons.helpers.BaseConfig
import org.fossify.phone.R
import org.fossify.phone.extensions.getPhoneAccountHandleModel
import org.fossify.phone.extensions.putPhoneAccountHandle
import org.fossify.phone.models.AppFont
import org.fossify.phone.models.QuickAction
import org.fossify.phone.models.Skin
import org.fossify.phone.models.SpeedDial

class Config(context: Context) : BaseConfig(context) {
    companion object {
        fun newInstance(context: Context) = Config(context)
    }

    private val regionHint: String by lazy {
        val telephonyManager = context.getSystemService(TelephonyManager::class.java)
        listOf(
            telephonyManager?.simCountryIso,
            telephonyManager?.networkCountryIso,
            Locale.getDefault().country
        )
            .firstOrNull { !it.isNullOrBlank() }
            ?.uppercase(Locale.US)
            .orEmpty()
    }

    fun getSpeedDialValues(): ArrayList<SpeedDial> {
        val speedDialType = object : TypeToken<List<SpeedDial>>() {}.type
        val speedDialValues = Gson().fromJson<ArrayList<SpeedDial>>(speedDial, speedDialType) ?: ArrayList(1)

        for (i in 1..9) {
            val speedDial = SpeedDial(i, "", "")
            if (speedDialValues.firstOrNull { it.id == i } == null) {
                speedDialValues.add(speedDial)
            }
        }

        return speedDialValues
    }

    fun saveCustomSIM(number: String, handle: PhoneAccountHandle) {
        prefs.edit().putPhoneAccountHandle(
            key = getKeyForCustomSIM(number),
            parcelable = handle
        ).apply()
    }

    fun getCustomSIM(number: String): PhoneAccountHandle? {
        val key = getKeyForCustomSIM(number)
        prefs.getPhoneAccountHandleModel(key, null)?.let {
            return it.toPhoneAccountHandle()
        }

        // fallback for old unstable keys. should be removed in future versions
        val migratedHandle = prefs.all.keys
            .filterIsInstance<String>()
            .filter { it.startsWith(REMEMBER_SIM_PREFIX) }
            .firstOrNull {
                @Suppress("DEPRECATION")
                PhoneNumberUtils.compare(
                    it.removePrefix(REMEMBER_SIM_PREFIX),
                    normalizeCustomSIMNumber(number)
                )
            }?.let { legacyKey ->
                prefs.getPhoneAccountHandleModel(legacyKey, null)?.let {
                    val handle = it.toPhoneAccountHandle()
                    prefs.edit {
                        remove(legacyKey)
                        putPhoneAccountHandle(key, handle)
                    }
                    handle
                }
            }

        return migratedHandle
    }

    fun removeCustomSIM(number: String) {
        prefs.edit().remove(getKeyForCustomSIM(number)).apply()
    }

    private fun getKeyForCustomSIM(number: String): String {
        return REMEMBER_SIM_PREFIX + normalizeCustomSIMNumber(number)
    }

    private fun normalizeCustomSIMNumber(number: String): String {
        val decoded = Uri.decode(number).removePrefix("tel:")
        val formatted = PhoneNumberUtils.formatNumberToE164(decoded, regionHint)
        return formatted ?: PhoneNumberUtils.normalizeNumber(decoded)
    }

    var showTabs: Int
        get() = prefs.getInt(SHOW_TABS, ALL_TABS_MASK)
        set(showTabs) = prefs.edit().putInt(SHOW_TABS, showTabs).apply()

    var groupSubsequentCalls: Boolean
        get() = prefs.getBoolean(GROUP_SUBSEQUENT_CALLS, true)
        set(groupSubsequentCalls) = prefs.edit().putBoolean(GROUP_SUBSEQUENT_CALLS, groupSubsequentCalls).apply()

    var groupCallsByContact: Boolean
        get() = prefs.getBoolean(GROUP_CALLS_BY_CONTACT, true)
        set(groupCallsByContact) = prefs.edit().putBoolean(GROUP_CALLS_BY_CONTACT, groupCallsByContact).apply()

    var tapAction: QuickAction
        get() = getAction("action_tap", QuickAction.MENU)
        set(action) = putAction("action_tap", action)

    var photoAction: QuickAction
        get() = getAction("action_photo", QuickAction.VIEW_CONTACT)
        set(action) = putAction("action_photo", action)

    var swipeRightAction: QuickAction
        get() = getAction("action_swipe_right", QuickAction.CALL_SIM_1)
        set(action) = putAction("action_swipe_right", action)

    var swipeLeftAction: QuickAction
        get() = getAction("action_swipe_left", QuickAction.CALL_SIM_2)
        set(action) = putAction("action_swipe_left", action)

    private fun getAction(key: String, default: QuickAction) = QuickAction.byId(prefs.getInt(key, default.id))

    private fun putAction(key: String, action: QuickAction) = prefs.edit { putInt(key, action.id) }

    var keyGrid: Boolean
        get() = prefs.getBoolean("key_grid", false)
        set(keyGrid) = prefs.edit { putBoolean("key_grid", keyGrid) }

    // look of the call screen, see CallLook
    var callPhoto: Int
        get() = prefs.getInt("call_photo", CallLook.PHOTO_LARGE)
        set(callPhoto) = prefs.edit { putInt("call_photo", callPhoto) }

    var callNameSize: Int
        get() = prefs.getInt("call_name_size", CallLook.MEDIUM)
        set(callNameSize) = prefs.edit { putInt("call_name_size", callNameSize) }

    var callButtonSize: Int
        get() = prefs.getInt("call_button_size", CallLook.MEDIUM)
        set(callButtonSize) = prefs.edit { putInt("call_button_size", callButtonSize) }

    var callSim: Int
        get() = prefs.getInt("call_sim", CallLook.SIM_COLOR)
        set(callSim) = prefs.edit { putInt("call_sim", callSim) }

    var callLabels: Boolean
        get() = prefs.getBoolean("call_labels", true)
        set(callLabels) = prefs.edit { putBoolean("call_labels", callLabels) }

    var callInfo: Boolean
        get() = prefs.getBoolean("call_info", true)
        set(callInfo) = prefs.edit { putBoolean("call_info", callInfo) }

    var callControlsHigher: Boolean
        get() = prefs.getBoolean("call_controls_higher", false)
        set(callControlsHigher) = prefs.edit { putBoolean("call_controls_higher", callControlsHigher) }

    var quickReplies: String
        get() = prefs.getString("quick_replies", null) ?: context.getString(R.string.quick_replies_default)
        set(quickReplies) = prefs.edit { if (quickReplies.isBlank()) remove("quick_replies") else putString("quick_replies", quickReplies) }

    /** Notes that show up when the number calls. */
    fun getCallNote(number: String): String = prefs.getString(callNoteKey(number), null).orEmpty()

    fun setCallNote(number: String, note: String) = prefs.edit {
        if (note.isBlank()) remove(callNoteKey(number)) else putString(callNoteKey(number), note)
    }

    private fun callNoteKey(number: String) = "call_note_" + DialSearch.numberKey(number)

    var keptDuplicates: Set<String>
        get() = prefs.getStringSet("kept_duplicates", null).orEmpty()
        set(keptDuplicates) = prefs.edit { putStringSet("kept_duplicates", keptDuplicates) }

    var defaultSim: Int
        get() = prefs.getInt("default_sim", DEFAULT_SIM_SYSTEM)
        set(defaultSim) = prefs.edit { putInt("default_sim", defaultSim) }

    var checkUpdates: Boolean
        get() = prefs.getBoolean("check_updates", true)
        set(checkUpdates) = prefs.edit { putBoolean("check_updates", checkUpdates) }

    var lastUpdateCheck: Long
        get() = prefs.getLong("last_update_check", 0)
        set(lastUpdateCheck) = prefs.edit { putLong("last_update_check", lastUpdateCheck) }

    var callReminders: String
        get() = prefs.getString("call_reminders", null) ?: "[]"
        set(callReminders) = prefs.edit { putString("call_reminders", callReminders) }

    var offerUnknownNumbers: Boolean
        get() = prefs.getBoolean("offer_unknown_numbers", true)
        set(offerUnknownNumbers) = prefs.edit { putBoolean("offer_unknown_numbers", offerUnknownNumbers) }

    // the oldest first
    var offeredNumbers: List<String>
        get() = prefs.getString("offered_numbers", null).orEmpty().split('\n').filter { it.isNotEmpty() }
        set(offeredNumbers) = prefs.edit { putString("offered_numbers", offeredNumbers.joinToString("\n")) }

    var flipToSilence: Boolean
        get() = prefs.getBoolean("flip_to_silence", true)
        set(flipToSilence) = prefs.edit { putBoolean("flip_to_silence", flipToSilence) }

    var missedCallsSeen: Long
        get() = prefs.getLong("missed_calls_seen", 0)
        set(missedCallsSeen) = prefs.edit { putLong("missed_calls_seen", missedCallsSeen) }

    var missedCallsAnnounced: Long
        get() = prefs.getLong("missed_calls_announced", 0)
        set(missedCallsAnnounced) = prefs.edit { putLong("missed_calls_announced", missedCallsAnnounced) }

    var skippedUpdate: Int
        get() = prefs.getInt("skipped_update", 0)
        set(skippedUpdate) = prefs.edit { putInt("skipped_update", skippedUpdate) }

    var appFont: AppFont
        get() = AppFont.byId(prefs.getInt("app_font", AppFont.ROBOTO.id))
        set(appFont) = prefs.edit { putInt("app_font", appFont.id) }

    /** Height of one row of the dialpad in dp, the digits grow with it. */
    var keyHeight: Int
        get() = prefs.getInt("key_height", KEY_HEIGHT_DEFAULT).coerceIn(KEY_HEIGHT_MIN, KEY_HEIGHT_MAX)
        set(keyHeight) = prefs.edit { putInt("key_height", keyHeight) }

    var skin: Int
        get() = prefs.getInt("skin", Skin.GRAFIT.id)
        set(skin) = prefs.edit { putInt("skin", skin) }

    var openDialPadAtLaunch: Boolean
        get() = prefs.getBoolean(OPEN_DIAL_PAD_AT_LAUNCH, true)
        set(openDialPad) = prefs.edit().putBoolean(OPEN_DIAL_PAD_AT_LAUNCH, openDialPad).apply()

    var disableProximitySensor: Boolean
        get() = prefs.getBoolean(DISABLE_PROXIMITY_SENSOR, false)
        set(disableProximitySensor) = prefs.edit().putBoolean(DISABLE_PROXIMITY_SENSOR, disableProximitySensor).apply()

    var disableSwipeToAnswer: Boolean
        get() = prefs.getBoolean(DISABLE_SWIPE_TO_ANSWER, false)
        set(disableSwipeToAnswer) = prefs.edit().putBoolean(DISABLE_SWIPE_TO_ANSWER, disableSwipeToAnswer).apply()

    var wasOverlaySnackbarConfirmed: Boolean
        get() = prefs.getBoolean(WAS_OVERLAY_SNACKBAR_CONFIRMED, false)
        set(wasOverlaySnackbarConfirmed) = prefs.edit().putBoolean(WAS_OVERLAY_SNACKBAR_CONFIRMED, wasOverlaySnackbarConfirmed).apply()

    var dialpadVibration: Boolean
        get() = prefs.getBoolean(DIALPAD_VIBRATION, true)
        set(dialpadVibration) = prefs.edit().putBoolean(DIALPAD_VIBRATION, dialpadVibration).apply()

    var hideDialpadNumbers: Boolean
        get() = prefs.getBoolean(HIDE_DIALPAD_NUMBERS, false)
        set(hideDialpadNumbers) = prefs.edit().putBoolean(HIDE_DIALPAD_NUMBERS, hideDialpadNumbers).apply()

    var dialpadBeeps: Boolean
        get() = prefs.getBoolean(DIALPAD_BEEPS, true)
        set(dialpadBeeps) = prefs.edit().putBoolean(DIALPAD_BEEPS, dialpadBeeps).apply()

    var alwaysShowFullscreen: Boolean
        get() = prefs.getBoolean(ALWAYS_SHOW_FULLSCREEN, false)
        set(alwaysShowFullscreen) = prefs.edit().putBoolean(ALWAYS_SHOW_FULLSCREEN, alwaysShowFullscreen).apply()
}
