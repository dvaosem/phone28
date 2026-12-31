package org.fossify.phone.extensions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.initiateCall
import org.fossify.commons.extensions.isPackageInstalled
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.extensions.launchSendSMSIntent
import org.fossify.commons.extensions.toast
import org.fossify.phone.R
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.dialogs.ContactActionsSheet
import org.fossify.phone.models.ActionTarget
import org.fossify.phone.models.QuickAction

/** With one SIM the "SIM 1 / SIM 2" pair turns into "call / message". */
fun QuickAction.forSimCount(hasTwoSims: Boolean) = when {
    hasTwoSims -> this
    this == QuickAction.CALL_SIM_1 -> QuickAction.CALL
    this == QuickAction.CALL_SIM_2 -> QuickAction.SMS
    else -> this
}

fun SimpleActivity.runQuickAction(action: QuickAction, target: ActionTarget) {
    when (action.forSimCount(areMultipleSIMsAvailable())) {
        QuickAction.NONE -> Unit
        QuickAction.MENU -> ContactActionsSheet(this, target).show()
        QuickAction.CALL -> withNumber(target) { startCallWithConfirmationCheck(it, target.name) }
        QuickAction.CALL_SIM_1 -> withNumber(target) { callContactWithSimWithConfirmationCheck(it, target.name, true) }
        QuickAction.CALL_SIM_2 -> withNumber(target) { callContactWithSimWithConfirmationCheck(it, target.name, false) }
        QuickAction.SMS -> withNumber(target) { launchSendSMSIntent(it) }
        QuickAction.VIEW_CONTACT -> {
            if (target.contact != null) startContactDetailsIntent(target.contact) else target.number?.let { startAddContactIntent(it) }
        }
        QuickAction.HISTORY -> (this as? MainActivity)?.showCallHistory(target)
        QuickAction.EDIT_NUMBER -> withNumber(target) { (this as? MainActivity)?.editNumber(it) }
        QuickAction.COPY -> withNumber(target) { copyToClipboard(it) }
        QuickAction.WHATSAPP -> withNumber(target) { openWhatsApp(it) }
    }
}

private val whatsAppPackages = listOf("com.whatsapp", "com.whatsapp.w4b")

fun Context.hasWhatsApp() = whatsAppPackages.any { isPackageInstalled(it) }

private fun SimpleActivity.openWhatsApp(number: String) {
    val app = whatsAppPackages.firstOrNull { isPackageInstalled(it) }
    if (app == null) {
        toast(R.string.whatsapp_missing)
        return
    }
    val digits = getInternationalNumber(number).filter { it.isDigit() }
    launchActivityIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).setPackage(app))
}

/** Who is calling? People write numbers in both ways, so both are searched. */
fun SimpleActivity.searchNumberOnWeb(number: String) {
    val international = getInternationalNumber(number)
    val national = if (international.startsWith("+421")) "0" + international.drop(4) else number
    val query = listOf(national, international).distinct().joinToString(" OR ") { "\"$it\"" }
    launchActivityIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))
}

/** 0900 123 456 turns into +421900123456, by the country of the SIM and not of the network. */
fun Context.getInternationalNumber(number: String): String {
    return PhoneNumberUtils.formatNumberToE164(number, getSimCountry()) ?: number
}

fun Context.getSimCountry() = getSystemService(TelephonyManager::class.java)?.simCountryIso.orEmpty().ifEmpty { "sk" }.uppercase()

// asks which number to use when a contact has more of them
private fun SimpleActivity.withNumber(target: ActionTarget, callback: (String) -> Unit) {
    when {
        !target.number.isNullOrEmpty() -> callback(target.number)
        target.contact != null -> initiateCall(target.contact, callback)
    }
}
