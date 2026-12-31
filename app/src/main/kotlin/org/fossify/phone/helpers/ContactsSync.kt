package org.fossify.phone.helpers

import android.content.ContentResolver
import android.os.Bundle
import android.provider.ContactsContract

/** Asks the phone to fetch the contacts of all its accounts now. The accounts themselves are not read. */
object ContactsSync {
    fun request(): Boolean = runCatching {
        val extras = Bundle().apply {
            // manual also runs when the automatic synchronisation is off
            putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        }
        ContentResolver.requestSync(null, ContactsContract.AUTHORITY, extras)
    }.isSuccess
}
