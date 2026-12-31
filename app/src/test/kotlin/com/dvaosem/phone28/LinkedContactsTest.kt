package com.dvaosem.phone28

import org.fossify.commons.helpers.SMT_PRIVATE
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.models.contacts.Organization
import org.fossify.phone.helpers.LinkedContacts
import org.junit.Assert.assertEquals
import org.junit.Test

class LinkedContactsTest {
    private fun record(id: Int, contactId: Int, first: String, vararg numbers: Pair<String, String>, source: String = "google", company: String = "") = Contact(
        id = id, firstName = first, contactId = contactId, source = source, organization = Organization(company, ""),
        phoneNumbers = ArrayList(numbers.map { PhoneNumber(it.first, 2, "", it.second) })
    )

    @Test
    fun linkedRecordsAreOneRow() {
        val rows = LinkedContacts.join(
            listOf(
                record(1, 10, "Adam", "+421900000066" to "+421900000066", "0900000077" to ""),
                record(2, 10, "Adam Vzor", "+421900000077" to "+421900000077", source = "whatsapp", company = "Firma"),
                record(3, 11, "Eva", "+421900111222" to "+421900111222")
            ), mapOf(10 to 2)
        )
        assertEquals(listOf("Adam Vzor", "Eva"), rows.map { it.getNameToDisplay() })
        assertEquals("Firma", rows[0].organization.company)
        // each number once, in the form that is recognised everywhere
        assertEquals(setOf("+421900000066", "+421900000077"), rows[0].phoneNumbers.map { it.value }.toSet())
        assertEquals(2, rows[0].phoneNumbers.size)
    }

    @Test
    fun othersStayApart() {
        val rows = listOf(record(1, 0, "A"), record(2, 0, "B"), record(5, 5, "C", source = SMT_PRIVATE), record(6, 5, "D"))
        assertEquals(4, LinkedContacts.join(rows, emptyMap()).size)
    }
}
