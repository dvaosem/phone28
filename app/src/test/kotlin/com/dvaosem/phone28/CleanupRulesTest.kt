package com.dvaosem.phone28

import org.fossify.phone.helpers.CleanupRules
import org.fossify.phone.helpers.ContactCard
import org.fossify.phone.helpers.NameProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CleanupRulesTest {
    // stands in for the phone's own number library
    private fun e164(number: String): String? {
        val full = when {
            number.startsWith("+") -> number
            number.startsWith("00") -> "+" + number.drop(2)
            else -> "+421" + number.drop(1)
        }
        return full.takeIf { it.length in 12..14 }
    }

    private fun tidy(number: String) = CleanupRules.tidyNumber(number, ::e164)?.first

    @Test
    fun numbersGetOneFormat() {
        listOf("0900123456", "0900/123 456", "+421 900 123 456", "00421 900 123 456", "421900123456", "900123456", "900 123 456").forEach { assertEquals(it, "+421900123456", tidy(it)) }
        assertEquals("+421255551234", tidy("02/5555 1234"))
        assertEquals("+420602123456", tidy("+420 602 123 456"))
        assertNull(tidy("+421900123456"))
    }

    @Test
    fun uncertainNumbersStay() {
        listOf("112", "*100#", "0850123456,12", "0900 TAXI", "12345", "5551234", "").forEach { assertNull(it, tidy(it)) }
    }

    @Test
    fun guessesAreNotTicked() {
        assertEquals("+420602123456" to false, CleanupRules.tidyNumber("602123456", ::e164))
        assertEquals("+436601234567" to false, CleanupRules.tidyNumber("436601234567", ::e164))
        assertEquals("+421903000363" to true, CleanupRules.tidyNumber("903000363", ::e164))
    }

    @Test
    fun unclearNumbersAreListed() {
        assertEquals(listOf("5551234", "+12345678"), listOf("5551234", "+12345678", "112", "*100#1234567", "+421900123456", "0900 123 456").filter { CleanupRules.isUnclear(it, ::e164) })
    }

    @Test
    fun strayLetterDoesNotBreakTheIndex() {
        val letters = "A A B M M S N N S S T # #".split(" ")
        assertEquals("A A B M M M N N S S T # #".split(" "), org.fossify.phone.helpers.LetterIndex.tidy(letters))
        assertEquals(listOf("C", "B", "A"), org.fossify.phone.helpers.LetterIndex.tidy(listOf("C", "B", "A")))
        assertEquals(emptyList<String>(), org.fossify.phone.helpers.LetterIndex.tidy(emptyList()))
    }

    @Test
    fun namesAreTidied() {
        assertEquals(listOf("Ján", "Malý") to true, CleanupRules.tidyName(listOf(" Ján ", "Malý")))
        assertEquals(listOf("Ján  Peter".replace("  ", " "), "") to true, CleanupRules.tidyName(listOf("Ján  Peter", "")))
        assertEquals(listOf("Eva", "Malá-Veľká") to true, CleanupRules.tidyName(listOf("eva", "malá-veľká")))
        assertEquals(listOf("Ján", "Malý") to false, CleanupRules.tidyName(listOf("JÁN", "MALÝ")))
        listOf(listOf("NDS", "ENF"), listOf("Ján", "Malý"), listOf("ČSOB banka", ""), listOf("112", ""), listOf("jan@example.com", "")).forEach { assertNull(CleanupRules.tidyName(it)) }
    }

    @Test
    fun unclearNamesAreFound() {
        val names = listOf("", "0900 123 456", "Jano 0900123456", "jan@example.com", ".Taxi", "J", "Peter", "peter", "Ján Malý", "Eva", "Alena Srn?íková", "Kto?")
        val found = CleanupRules.findProblems(names.mapIndexed { index, name -> ContactCard(index.toLong(), name, "", emptyList()) }).associate { it.first.id.toInt() to it.second }
        assertEquals(
            mapOf(
                0 to NameProblem.MISSING, 1 to NameProblem.MISSING, 2 to NameProblem.NUMBER, 3 to NameProblem.EMAIL,
                4 to NameProblem.SYMBOL, 5 to NameProblem.SHORT, 6 to NameProblem.SHARED, 7 to NameProblem.SHARED, 10 to NameProblem.BROKEN
            ), found
        )
    }
}
