package org.fossify.phone.extensions

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.Contacts
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.phone.R

/** Always the newest build, the link never changes. */
const val APK_LINK = "https://github.com/dvaosem/phone28/releases/latest/download/phone28.apk"

/** Sends the download link of the APK through any app. */
fun Activity.shareApp() {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Phone28")
        .putExtra(Intent.EXTRA_TEXT, getString(R.string.about_share_text, APK_LINK))
    startActivity(Intent.createChooser(intent, getString(R.string.about_share)))
}

/** Sends a saved contact as a card with everything in it, photo included. */
fun Activity.shareContact(contactId: Long, name: String) = ensureBackgroundThread {
    val key = runCatching {
        contentResolver.query(ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId), arrayOf(Contacts.LOOKUP_KEY), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
    runOnUiThread {
        if (isFinishing || isDestroyed) return@runOnUiThread
        if (key == null) {
            showErrorToast(getString(R.string.unknown_error_occurred))
            return@runOnUiThread
        }
        val intent = Intent(Intent.ACTION_SEND).setType(Contacts.CONTENT_VCARD_TYPE)
            .putExtra(Intent.EXTRA_STREAM, Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, Uri.encode(key)))
            .putExtra(Intent.EXTRA_SUBJECT, name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(intent, name))
    }
}

fun Activity.shareNumber(number: String) =
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, number), number))
