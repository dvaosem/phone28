package com.dvaosem.phone28

import org.fossify.phone.helpers.DialSearch
import org.fossify.phone.helpers.T9Matcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class T9MatcherTest {
    @Test fun nameStart() {
        val match = T9Matcher.matchName("Kubko", "58256")!!
        assertEquals(T9Matcher.RANK_NAME_START, match.rank)
        assertEquals(0..4, match.nameRange)
    }

    @Test fun secondWordAndDiacritics() {
        val match = T9Matcher.matchName("Ján Čierny", "24376")!! // cierny
        assertEquals(T9Matcher.RANK_WORD_START, match.rank)
        assertEquals(4..8, match.nameRange)
    }

    @Test fun acrossSpace() = assertEquals(0..5, T9Matcher.matchName("Ján Novák", "52666")!!.nameRange)

    @Test fun shortMatchInsideWordIsIgnored() {
        assertNull(T9Matcher.matchName("Kubko", "56"))
        assertNotNull(T9Matcher.matchName("Kubko", "256"))
    }

    @Test fun symbolsNeverMatchNames() = assertNull(T9Matcher.matchName("Kubko", "*58"))

    @Test fun localAndInternationalNumbers() {
        assertEquals(T9Matcher.RANK_NUMBER_START, T9Matcher.matchNumber("+421 900 123 456", "0900")!!.rank)
        assertEquals(5..7, T9Matcher.matchNumber("+421 900 123 456", "0900")!!.numberRange)
        assertNotNull(T9Matcher.matchNumber("+421 900 123 456", "00421900"))
        assertNotNull(T9Matcher.matchNumber("0900 123 456", "+421900"))
        assertNotNull(T9Matcher.matchNumber("0900 123 456", "00421900"))
        assertNotNull(T9Matcher.matchNumber("0900 123 456", "3456"))
        assertNull(T9Matcher.matchNumber("0900 123 456", "777"))
    }

    @Test fun sameNumberKey() {
        assertEquals(DialSearch.numberKey("0900 123 456"), DialSearch.numberKey("+421900123456"))
        assertEquals("112", DialSearch.numberKey("112"))
    }
}
