package org.fossify.phone.helpers

import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import java.nio.charset.Charset
import java.util.Base64

class Vcard(val rows: List<ContactRow>, val photo: ByteArray?)

/** Reads vCard files of versions 2.1 to 4.0 into the parts of a contact that Phone28 can edit. */
object VcardReader {
    private class Line(val name: String, val params: List<Pair<String, String>>, val value: String) {
        /** TYPE=WORK,CELL and the old way without TYPE= */
        val types = params.filter { it.first == "TYPE" || it.first.isEmpty() }.flatMap { it.second.uppercase().split(',') }.toSet()
        val parts by lazy { split(value, ';').map(::unescape) }
        val text get() = unescape(value).trim()
        fun param(name: String) = params.firstOrNull { it.first == name }?.second
    }

    fun read(bytes: ByteArray): List<Vcard> {
        val cards = ArrayList<Vcard>()
        var lines: ArrayList<Line>? = null
        unfold(bytes).forEach { raw ->
            val line = parse(raw) ?: return@forEach
            when {
                line.name == "BEGIN" && line.value.trim().equals("VCARD", true) -> lines = ArrayList()
                line.name == "END" && line.value.trim().equals("VCARD", true) -> {
                    lines?.let(::toCard)?.takeIf { card -> card.rows.any { !it.isBlank } }?.let { cards += it }
                    lines = null
                }

                else -> lines?.add(line)
            }
        }
        return cards
    }

    /** Every byte stays one character here, because each line can have a charset of its own. */
    private fun unfold(bytes: ByteArray): List<String> {
        val result = ArrayList<StringBuilder>()
        String(bytes, Charsets.ISO_8859_1).split("\r\n", "\n", "\r").forEach { line ->
            val last = result.lastOrNull()
            when {
                last != null && last.endsWith("=") && last.contains("QUOTED-PRINTABLE", true) -> last.deleteCharAt(last.length - 1).append(line)
                last != null && (line.startsWith(" ") || line.startsWith("\t")) -> last.append(line, 1, line.length)
                else -> result += StringBuilder(line)
            }
        }
        return result.map { it.toString() }
    }

    private fun parse(raw: String): Line? {
        var isQuoted = false
        val colon = raw.indices.firstOrNull { index ->
            if (raw[index] == '"') isQuoted = !isQuoted
            raw[index] == ':' && !isQuoted
        } ?: return null
        val head = raw.substring(0, colon).split(';')
        val params = head.drop(1).map { param ->
            val equals = param.indexOf('=')
            if (equals < 0) "" to param.trim() else param.substring(0, equals).trim().uppercase() to param.substring(equals + 1).trim().replace("\"", "")
        }
        val isEncoded = params.any { it.second.equals("QUOTED-PRINTABLE", true) }
        val value = raw.substring(colon + 1).let { if (isEncoded) decodeQuoted(it) else it }
        val charset = params.firstOrNull { it.first == "CHARSET" }?.let { runCatching { Charset.forName(it.second) }.getOrNull() } ?: Charsets.UTF_8
        return Line(
            name = head[0].substringAfterLast('.').trim().uppercase(),
            params = params.map { (name, text) -> name to String(text.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) },
            value = String(value.toByteArray(Charsets.ISO_8859_1), charset)
        )
    }

    private fun decodeQuoted(text: String) = Regex("=([0-9A-Fa-f]{2})").replace(text) { it.groupValues[1].toInt(16).toChar().toString() }

    private fun split(value: String, separator: Char): List<String> {
        val parts = arrayListOf(StringBuilder())
        var index = 0
        while (index < value.length) {
            val char = value[index]
            when {
                char == '\\' && index + 1 < value.length -> parts.last().append(char).append(value[++index])
                char == separator -> parts += StringBuilder()
                else -> parts.last().append(char)
            }
            index++
        }
        return parts.map { it.toString() }
    }

    private fun unescape(value: String): String = Regex("\\\\(.)", RegexOption.DOT_MATCHES_ALL).replace(value) {
        when (val char = it.groupValues[1]) {
            "n", "N" -> "\n"
            else -> char
        }
    }

    private fun toCard(lines: List<Line>): Vcard {
        val rows = ArrayList<ContactRow>()
        rows += readName(lines)

        val company = lines.firstOrNull { it.name == "ORG" }?.parts?.map { it.trim() }?.filter { it.isNotEmpty() }?.joinToString(", ").orEmpty()
        val job = lines.firstOrNull { it.name == "TITLE" }?.text.orEmpty()
        rows += row(ContactRow.COMPANY, Organization.COMPANY to company, Organization.TITLE to job)

        lines.filter { it.name == "TEL" }.forEach { line ->
            val custom = customLabel(line)
            val type = when {
                "FAX" in line.types -> if ("HOME" in line.types) Phone.TYPE_FAX_HOME else Phone.TYPE_FAX_WORK
                "CELL" in line.types -> Phone.TYPE_MOBILE
                "WORK" in line.types -> Phone.TYPE_WORK
                "HOME" in line.types -> Phone.TYPE_HOME
                "MAIN" in line.types -> Phone.TYPE_MAIN
                custom.isNotEmpty() -> Phone.TYPE_CUSTOM
                line.types.isEmpty() || "VOICE" in line.types -> Phone.TYPE_MOBILE
                else -> Phone.TYPE_OTHER
            }
            val number = line.text.removePrefix("tel:").substringBefore(";ext=")
            rows += row(ContactRow.PHONE, Phone.NUMBER to number, Phone.TYPE to "$type", Phone.LABEL to if (type == Phone.TYPE_CUSTOM) custom else "")
        }
        lines.filter { it.name == "EMAIL" }.forEach { line ->
            val type = if ("WORK" in line.types) Email.TYPE_WORK else if ("HOME" in line.types) Email.TYPE_HOME else Email.TYPE_OTHER
            rows += row(ContactRow.EMAIL, Email.ADDRESS to line.text.removePrefix("mailto:"), Email.TYPE to "$type")
        }
        lines.filter { it.name == "ADR" }.forEach { line ->
            val type = if ("WORK" in line.types) StructuredPostal.TYPE_WORK else StructuredPostal.TYPE_HOME
            rows += row(ContactRow.ADDRESS, StructuredPostal.FORMATTED_ADDRESS to readAddress(line.parts), StructuredPostal.TYPE to "$type")
        }
        lines.firstOrNull { it.name == "BDAY" }?.let { line ->
            rows += row(ContactRow.EVENT, Event.START_DATE to readDate(line.text), Event.TYPE to "${Event.TYPE_BIRTHDAY}")
        }
        // web pages have no field of their own, so they are at least not lost
        val note = lines.filter { it.name == "NOTE" || it.name == "URL" }.map { it.text }.filter { it.isNotEmpty() }.joinToString("\n")
        rows += row(ContactRow.NOTE, Note.NOTE to note)
        return Vcard(rows.filter { !it.isBlank }.distinct(), readPhoto(lines))
    }

    /** A name of the number that somebody made up. */
    private fun customLabel(line: Line) = line.types.firstOrNull { it.startsWith("X-") && it != "X-OTHER" }?.removePrefix("X-")?.lowercase().orEmpty()

    private fun readName(lines: List<Line>): ContactRow {
        val parts = lines.firstOrNull { it.name == "N" }?.parts.orEmpty().map { it.trim() }
        fun part(index: Int) = parts.getOrNull(index).orEmpty()
        val given = listOf(part(3), part(1), part(2)).filter { it.isNotEmpty() }.joinToString(" ")
        val family = listOf(part(0), part(4)).filter { it.isNotEmpty() }.joinToString(", ")
        if (given.isNotEmpty() || family.isNotEmpty()) return row(ContactRow.NAME, StructuredName.GIVEN_NAME to given, StructuredName.FAMILY_NAME to family)
        val full = lines.firstOrNull { it.name == "FN" }?.text.orEmpty()
        val company = lines.firstOrNull { it.name == "ORG" }?.parts?.firstOrNull()?.trim()
        if (full == company) return row(ContactRow.NAME)
        return row(ContactRow.NAME, StructuredName.GIVEN_NAME to full.substringBeforeLast(' '), StructuredName.FAMILY_NAME to full.substringAfterLast(' ', ""))
    }

    private fun readAddress(parts: List<String>): String {
        fun part(index: Int) = parts.getOrNull(index).orEmpty().trim()
        val town = listOf(part(5), part(3)).filter { it.isNotEmpty() }.joinToString(" ")
        return listOf(part(0), part(1), part(2), town, part(4), part(6)).filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun readDate(text: String): String {
        val match = Regex("^(\\d{4}|--)-?(\\d{2})-?(\\d{2})").find(text) ?: return ""
        val (year, month, day) = match.destructured
        return if (year == "--") "--$month-$day" else "$year-$month-$day"
    }

    private fun readPhoto(lines: List<Line>): ByteArray? {
        val line = lines.firstOrNull { it.name == "PHOTO" } ?: return null
        val encoding = line.param("ENCODING") ?: line.params.firstOrNull { it.first.isEmpty() && it.second.equals("BASE64", true) }?.second
        val data = when {
            line.value.startsWith("data:", true) -> line.value.substringAfter("base64,", "")
            encoding.equals("b", true) || encoding.equals("BASE64", true) -> line.value
            else -> ""
        }
        return if (data.isBlank()) null else runCatching { Base64.getMimeDecoder().decode(data.trim()) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun row(mimeType: String, vararg values: Pair<String, String>) =
        ContactRow(null, mimeType, ContactRow.columns.getValue(mimeType).associateWith { "" } + values)
}
