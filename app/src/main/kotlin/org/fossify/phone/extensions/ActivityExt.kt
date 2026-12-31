package org.fossify.phone.extensions

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.adjustForContrast
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.launchViewContactIntent
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.R
import org.fossify.phone.activities.ContactActivity
import org.fossify.phone.activities.EditContactActivity
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.dialogs.SelectContactDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun Activity.launchCreateNewContactIntent(number: String = "") {
    startActivity(Intent(this, EditContactActivity::class.java).putExtra(EditContactActivity.EXTRA_NUMBER, number))
}

fun Activity.startContactDetailsIntent(contact: Contact) {
    startActivity(Intent(this, ContactActivity::class.java).putExtra(ContactActivity.EXTRA_CONTACT_ID, contact.contactId.toLong()))
}

fun Activity.openSystemContact(lookupUri: Uri) = launchViewContactIntent(lookupUri)

/** A new contact with the number, or one more number for a contact that exists. */
fun SimpleActivity.startAddContactIntent(number: String) {
    if (number.isEmpty()) {
        launchCreateNewContactIntent()
        return
    }

    val items = arrayListOf(RadioItem(0, getString(R.string.create_new_contact)), RadioItem(1, getString(R.string.existing_contact)))
    RadioGroupDialog(this, items) {
        if (it == 0) {
            launchCreateNewContactIntent(number)
        } else {
            ContactsHelper(this).getContacts { contacts ->
                runOnUiThread {
                    SelectContactDialog(this, contacts) { contact ->
                        startActivity(
                            Intent(this, EditContactActivity::class.java)
                                .putExtra(EditContactActivity.EXTRA_CONTACT_ID, contact.contactId.toLong())
                                .putExtra(EditContactActivity.EXTRA_NUMBER, number)
                        )
                    }
                }
            }
        }
    }
}

/** Colours of calls keep their meaning in every skin, on light ones they only get darker. */
fun Context.getReadableColor(color: Int) = getColor(color).adjustForContrast(getProperBackgroundColor(), 3.0)

fun Context.getCallColor() = getReadableColor(R.color.call_green)

fun Context.getDayAndTime(timestamp: Long): String {
    val skeleton = if (DateFormat.is24HourFormat(this)) "EEEdMMMHHmm" else "EEEdMMMhmma"
    val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(timestamp))
}
