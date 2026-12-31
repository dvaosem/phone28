package com.dvaosem.phone28

import org.fossify.phone.helpers.ContactCard
import org.fossify.phone.helpers.ContactDates
import org.fossify.phone.helpers.ContactDuplicates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ContactDuplicatesTest {
    private fun card(id: Long, name: String, vararg numbers: String) = ContactCard(id, name, "", numbers.toList())
    private fun find(vararg cards: ContactCard) = ContactDuplicates.find(cards.toList()).map { group -> group.map { it.id } }

    @Test
    fun sameNumberOrFullName() {
        assertEquals(listOf(listOf(1L, 2L)), find(card(1, "Ján", "+421 900 111 222"), card(2, "Jano", "0900111222"), card(3, "Eva", "0900333444")))
        assertEquals(listOf(listOf(1L, 2L)), find(card(1, "Ján Malý", "0900111222"), card(2, "maly jan", "0900333444")))
        // linked through the one in the middle
        assertEquals(listOf(listOf(1L, 2L, 3L)), find(card(1, "Ján Malý"), card(2, "Ján Malý", "0900111222"), card(3, "Jano", "0900111222")))
    }

    @Test
    fun firstNamesAndShortNumbersAreNotEnough() {
        assertEquals(emptyList<Any>(), find(card(1, "Peter", "0900111222"), card(2, "Peter", "0900333444")))
        assertEquals(emptyList<Any>(), find(card(1, "Taxi", "16111"), card(2, "Rádio Taxi", "16111")))
    }

    @Test
    fun birthdays() {
        val today = LocalDate.of(2026, 12, 30)
        assertEquals(0, ContactDates.daysTo("1986-12-30", today))
        assertEquals(3, ContactDates.daysTo("--01-02", today))
        assertEquals(364, ContactDates.daysTo("1990-12-29", today))
        // 29 February is kept on the 28th in a common year
        assertEquals(60, ContactDates.daysTo("2000-02-29", today))
        assertNull(ContactDates.daysTo("", today))
    }
}
