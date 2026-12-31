package com.dvaosem.phone28

import org.fossify.phone.helpers.ContactRow
import org.fossify.phone.helpers.VcardReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VcardReaderTest {
    private fun card(vararg lines: String) = VcardReader.read((listOf("BEGIN:VCARD") + lines + "END:VCARD").joinToString("\r\n").toByteArray()).single()
    private fun values(rows: List<ContactRow>, type: String) = rows.filter { it.mimeType == type }.map { it.values.values.toList() }

    @Test fun usualCard() {
        val card = card(
            "VERSION:3.0", "N:Jaseň;Peter;;;", "FN:Peter Jaseň", "ORG:Pekáreň", "TEL;TYPE=WORK,CELL:+421900111222", "item1.TEL;TYPE=HOME;TYPE=VOICE:02 555",
            "EMAIL;TYPE=WORK:peter@example.com", "ADR;TYPE=HOME:;;Hlavná 1;Pezinok;;902 01;Slovensko", "BDAY:19800314", "NOTE:Prvý\\nriadok\\, druhý"
        )
        assertEquals(listOf(listOf("Peter", "Jaseň")), values(card.rows, ContactRow.NAME))
        assertEquals(listOf(listOf("+421900111222", "2", ""), listOf("02 555", "1", "")), values(card.rows, ContactRow.PHONE))
        assertEquals("peter@example.com", values(card.rows, ContactRow.EMAIL)[0][0])
        assertEquals("Pekáreň", values(card.rows, ContactRow.COMPANY)[0][0])
        assertEquals("Hlavná 1\n902 01 Pezinok\nSlovensko", values(card.rows, ContactRow.ADDRESS)[0][0])
        assertEquals("1980-03-14", values(card.rows, ContactRow.EVENT)[0][0])
        assertEquals("Prvý\nriadok, druhý", values(card.rows, ContactRow.NOTE)[0][0])
        assertNull(card.photo)
    }

    @Test fun oldCardWithQuotedPrintable() {
        val card = card("VERSION:2.1", "N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:Jase=C5=", "=88;Peter;;;", "TEL;CELL;PREF:0900111222")
        assertEquals(listOf(listOf("Peter", "Jaseň")), values(card.rows, ContactRow.NAME))
        assertEquals("2", values(card.rows, ContactRow.PHONE)[0][1])
    }

    @Test fun newCardWithPhotoAndFoldedLines() {
        val card = card("VERSION:4.0", "FN:Eva Mária", " \u0020Malá", "TEL;VALUE=uri;TYPE=\"voice,home\":tel:+421-2-555", "BDAY:--0314", "PHOTO:data:image/jpeg;base64,AQID", " BA==")
        assertEquals(listOf(listOf("Eva Mária", "Malá")), values(card.rows, ContactRow.NAME))
        assertEquals(listOf("+421-2-555", "1", ""), values(card.rows, ContactRow.PHONE)[0])
        assertEquals("--03-14", values(card.rows, ContactRow.EVENT)[0][0])
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), card.photo)
    }

    @Test fun nonsenseGivesNothing() {
        assertEquals(0, VcardReader.read("PK\u0003 hello: world".toByteArray()).size)
        assertEquals(0, VcardReader.read("BEGIN:VCARD\nVERSION:3.0\nEND:VCARD".toByteArray()).size)
    }
}
