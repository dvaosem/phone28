package org.fossify.phone.helpers

import android.content.Context
import android.os.SystemClock
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.extensions.config

/**
 * Every tab needs all contacts when the app opens. With a thousand of them each loading takes long,
 * so those who ask at the same time share one.
 */
object LoadedContacts {
    private const val FRESH_MS = 1500L

    private class Loading(val key: Any) {
        val waiting = ArrayList<(ArrayList<Contact>) -> Unit>()
        var result: List<Contact>? = null
        var finishedAt = 0L
    }

    private var current: Loading? = null

    /** The callback comes on a background thread or at once, and gets a list of its own. */
    fun get(context: Context, callback: (ArrayList<Contact>) -> Unit) {
        val key = listOf(Contact.sorting, context.config.startNameWithSurname, context.config.ignoredContactSources)
        var ready: List<Contact>? = null
        var started: Loading? = null
        synchronized(this) {
            val loading = current?.takeIf { it.key == key && (it.result == null || SystemClock.elapsedRealtime() - it.finishedAt < FRESH_MS) }
            when {
                loading == null -> started = Loading(key).also {
                    it.waiting += callback
                    current = it
                }

                loading.result != null -> ready = loading.result
                else -> loading.waiting += callback
            }
        }
        ready?.let { callback(ArrayList(it)) }
        started?.let { load(context.applicationContext, it) }
    }

    private fun load(context: Context, loading: Loading) {
        ContactsHelper(context).getContacts(getAll = true, showOnlyContactsWithNumbers = true) { records ->
            ensureBackgroundThread {
                val contacts = LinkedContacts.join(context, records)
                val waiting = synchronized(this) {
                    loading.result = contacts
                    loading.finishedAt = SystemClock.elapsedRealtime()
                    loading.waiting.toList().also { loading.waiting.clear() }
                }
                waiting.forEach { it(ArrayList(contacts)) }
            }
        }
    }

    /** After a change nobody may get what was loaded before it. */
    fun invalidate() = synchronized(this) { current = null }
}
