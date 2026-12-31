package org.fossify.phone.helpers

import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal

/** One stored piece of a contact (a number, an e-mail, the name...). New rows have no id yet. */
data class ContactRow(val id: Long?, val mimeType: String, val values: Map<String, String>) {
    /** A row without any of its main values is not worth keeping. */
    val isBlank get() = mainColumns.getValue(mimeType).all { values[it].isNullOrBlank() }

    operator fun get(column: String) = values[column].orEmpty()

    companion object {
        const val NAME = StructuredName.CONTENT_ITEM_TYPE
        const val PHONE = Phone.CONTENT_ITEM_TYPE
        const val EMAIL = Email.CONTENT_ITEM_TYPE
        const val COMPANY = Organization.CONTENT_ITEM_TYPE
        const val ADDRESS = StructuredPostal.CONTENT_ITEM_TYPE
        const val EVENT = Event.CONTENT_ITEM_TYPE
        const val NOTE = Note.CONTENT_ITEM_TYPE

        /** Columns that Phone28 reads and writes. Everything else in the contact stays as it was. */
        val columns = mapOf(
            NAME to listOf(StructuredName.GIVEN_NAME, StructuredName.FAMILY_NAME),
            PHONE to listOf(Phone.NUMBER, Phone.TYPE, Phone.LABEL),
            EMAIL to listOf(Email.ADDRESS, Email.TYPE, Email.LABEL),
            COMPANY to listOf(Organization.COMPANY, Organization.TITLE),
            ADDRESS to listOf(StructuredPostal.FORMATTED_ADDRESS, StructuredPostal.TYPE, StructuredPostal.LABEL),
            EVENT to listOf(Event.START_DATE, Event.TYPE),
            NOTE to listOf(Note.NOTE),
        )

        private val mainColumns = mapOf(
            NAME to columns.getValue(NAME),
            PHONE to listOf(Phone.NUMBER),
            EMAIL to listOf(Email.ADDRESS),
            COMPANY to columns.getValue(COMPANY),
            ADDRESS to listOf(StructuredPostal.FORMATTED_ADDRESS),
            EVENT to listOf(Event.START_DATE),
            NOTE to listOf(Note.NOTE),
        )
    }
}

sealed interface ContactChange {
    data class Insert(val row: ContactRow) : ContactChange
    data class Update(val id: Long, val values: Map<String, String>) : ContactChange
    data class Delete(val id: Long) : ContactChange
}

/** Only what really changed is written, so nothing that the editor does not show can get lost. */
fun getContactChanges(before: List<ContactRow>, after: List<ContactRow>): List<ContactChange> {
    val changes = ArrayList<ContactChange>()
    val kept = after.filter { !it.isBlank }
    val keptIds = kept.mapNotNull { it.id }.toSet()
    // blank rows that other apps left behind are none of our business
    before.forEach { old -> if (old.id != null && !old.isBlank && old.id !in keptIds) changes += ContactChange.Delete(old.id) }
    kept.forEach { row ->
        val old = row.id?.let { id -> before.firstOrNull { it.id == id } }
        if (old == null) {
            changes += ContactChange.Insert(row.copy(id = null))
        } else {
            val changed = row.values.filter { (column, value) -> old[column] != value }
            if (changed.isNotEmpty()) changes += ContactChange.Update(old.id!!, changed)
        }
    }
    return changes
}
