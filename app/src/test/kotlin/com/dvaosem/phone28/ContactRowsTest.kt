package com.dvaosem.phone28

import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import org.fossify.phone.helpers.ContactChange
import org.fossify.phone.helpers.ContactRow
import org.fossify.phone.helpers.getContactChanges
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactRowsTest {
    private val name = ContactRow(1, ContactRow.NAME, mapOf(StructuredName.GIVEN_NAME to "Ján", StructuredName.FAMILY_NAME to "Novák"))
    private val mobile = ContactRow(2, ContactRow.PHONE, mapOf(Phone.NUMBER to "0900 111 222", Phone.TYPE to "2", Phone.LABEL to ""))
    private val work = ContactRow(3, ContactRow.PHONE, mapOf(Phone.NUMBER to "02 123", Phone.TYPE to "0", Phone.LABEL to "Sklad"))
    private val blankNote = ContactRow(4, ContactRow.NOTE, mapOf(Note.NOTE to ""))
    private val stored = listOf(name, mobile, work, blankNote)

    @Test fun nothingChanged() = assertEquals(emptyList<ContactChange>(), getContactChanges(stored, stored))

    @Test fun onlyTheEditedValueIsWritten() {
        val edited = name.copy(values = name.values + (StructuredName.FAMILY_NAME to "Nový"))
        assertEquals(
            listOf(ContactChange.Update(1, mapOf(StructuredName.FAMILY_NAME to "Nový"))),
            getContactChanges(stored, listOf(edited, mobile, work, blankNote))
        )
    }

    @Test fun removedAndEmptiedNumbersAreDeleted() {
        val emptied = work.copy(values = work.values + (Phone.NUMBER to " "))
        assertEquals(listOf(ContactChange.Delete(2), ContactChange.Delete(3)), getContactChanges(stored, listOf(name, emptied, blankNote)))
    }

    @Test fun newRowsAreInsertedAndBlankOnesSkipped() {
        val added = ContactRow(null, ContactRow.PHONE, mapOf(Phone.NUMBER to "112", Phone.TYPE to "2"))
        val blank = ContactRow(null, ContactRow.PHONE, mapOf(Phone.NUMBER to "", Phone.TYPE to "2"))
        assertEquals(listOf(ContactChange.Insert(added)), getContactChanges(stored, stored + added + blank))
    }
}
