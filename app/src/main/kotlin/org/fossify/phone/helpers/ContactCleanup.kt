package org.fossify.phone.helpers

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.telephony.PhoneNumberUtils
import androidx.annotation.StringRes
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getStringValueOrNull
import org.fossify.phone.R
import org.fossify.phone.extensions.getSimCountry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One proposed edit of one stored row. Nothing is written until the user confirms it. */
data class CleanupChange(
    val dataId: Long,
    val contactId: Long,
    val name: String,
    val before: Map<String, String>,
    val after: Map<String, String>,
    val isSure: Boolean = true,
    /** Contacts on the SIM card are left to the contacts app of the phone. */
    val isEditable: Boolean = true,
) {
    /** The same contact in two accounts is one thing for the user. */
    val groupKey get() = Triple(name, oldText, newText)
    val oldText get() = before.values.filter { it.isNotEmpty() }.joinToString(" ")
    val newText get() = after.values.filter { it.isNotEmpty() }.joinToString(" ")
}

enum class NameProblem(@StringRes val label: Int) {
    MISSING(R.string.name_missing),
    NUMBER(R.string.name_number),
    EMAIL(R.string.name_email),
    SYMBOL(R.string.name_symbol),
    BROKEN(R.string.name_broken),
    SHORT(R.string.name_short),
    SHARED(R.string.name_shared),
}

/** The rules, without any access to the phone. */
object CleanupRules {
    /** Null when nothing should change. The flag is false when the country is only a guess. */
    fun tidyNumber(number: String, toE164: (String) -> String?): Pair<String, Boolean>? {
        // service codes, extensions and pauses would lose their meaning
        if (hasSpecialMeaning(number)) return null
        // stored without spaces, every app adds its own when it shows the number
        return recognise(number, toE164)?.takeIf { it.first != number }
    }

    /** A number that looks complete, but it is not clear what it should be. */
    fun isUnclear(number: String, toE164: (String) -> String?) =
        !hasSpecialMeaning(number) && number.count { it.isDigit() } >= MIN_DIGITS && recognise(number, toE164) == null

    private fun hasSpecialMeaning(number: String) = number.any { it.isLetter() || it in "*#,;" }

    private fun recognise(number: String, toE164: (String) -> String?): Pair<String, Boolean>? {
        val digits = number.filter { it.isDigit() }
        val certain = when {
            number.trim().startsWith("+") -> "+$digits"
            digits.startsWith("0") -> digits
            digits.length == 12 && digits.startsWith("421") -> "+$digits"
            // a mobile number whose zero got lost, it cannot be dialled like this
            digits.length == 9 && slovakMobile.any { digits.startsWith(it) } -> "0$digits"
            else -> null
        }
        if (certain != null) return toE164(certain)?.let { it to true }
        val guess = when {
            digits.length == 9 && digits.first() in "67" -> "+420$digits"
            digits.length >= 11 -> "+$digits"
            else -> null
        }
        return guess?.let(toE164)?.let { it to false }
    }

    /** Extra spaces and the size of letters. The flag is false when it could be an abbreviation. */
    fun tidyName(parts: List<String>): Pair<List<String>, Boolean>? {
        val spaced = parts.map { it.trim().replace(Regex("\\s+"), " ") }
        val letters = spaced.joinToString("").filter { it.isLetter() }
        var isSure = true
        val fixed = when {
            letters.isEmpty() -> spaced
            letters.all { it.isLowerCase() } && spaced.none { '@' in it } -> spaced.map { capitalize(it) }
            letters.length >= 4 && letters.all { it.isUpperCase() } && spaced.any { part -> part.split(' ').any { it.length >= 4 } } -> {
                isSure = false
                spaced.map { capitalize(it.lowercase()) }
            }

            else -> spaced
        }
        return if (fixed == parts) null else fixed to isSure
    }

    private fun capitalize(text: String) = buildString {
        var isStart = true
        text.forEach { char ->
            append(if (isStart) char.titlecaseChar() else char)
            isStart = char == ' ' || char == '-'
        }
    }

    fun findProblems(cards: List<ContactCard>): List<Pair<ContactCard, NameProblem>> {
        val shared = cards.filter { ' ' !in it.name.trim() }.groupingBy { it.name.trim().lowercase() }.eachCount()
        return cards.mapNotNull { card ->
            val name = card.name.trim()
            val problem = when {
                name.isEmpty() -> NameProblem.MISSING
                name.none { it.isLetter() } && name.count { it.isDigit() } >= 5 -> NameProblem.MISSING
                '@' in name -> NameProblem.EMAIL
                broken.containsMatchIn(name) -> NameProblem.BROKEN
                name.count { it.isDigit() } >= 6 -> NameProblem.NUMBER
                !name.first().isLetterOrDigit() -> NameProblem.SYMBOL
                name.count { it.isLetter() } < 2 -> NameProblem.SHORT
                (shared[name.lowercase()] ?: 0) > 1 -> NameProblem.SHARED
                else -> null
            }
            problem?.let { card to it }
        }.sortedWith(compareBy({ it.second }, { it.first.name.lowercase() }))
    }

    // what is left of a letter after a bad import, for example Srn?íková
    private val broken = Regex("\\p{L}\\?+\\p{L}|\uFFFD")
    private const val MIN_DIGITS = 7
    private val slovakMobile = listOf("90", "91", "94", "95")
}

/** Call everything from a background thread. */
class ContactCleanup(private val context: Context) {
    private val resolver = context.contentResolver
    private val undoFile = File(context.filesDir, "contact_cleanup.json")

    fun findNumbers(): List<CleanupChange> = loadNumbers().filter { it.isEditable }.mapNotNull { row ->
        val (number, isSure) = CleanupRules.tidyNumber(row.before.getValue(Phone.NUMBER), ::toE164) ?: return@mapNotNull null
        row.copy(after = mapOf(Phone.NUMBER to number), isSure = isSure)
    }

    /** Numbers that have to be fixed by hand, with the reason. */
    fun findNumberProblems(): List<Pair<ContactCard, Int>> = loadNumbers().mapNotNull { row ->
        val number = row.before.getValue(Phone.NUMBER)
        val reason = when {
            CleanupRules.isUnclear(number, ::toE164) -> R.string.number_unclear
            !row.isEditable && CleanupRules.tidyNumber(number, ::toE164) != null -> R.string.number_on_sim
            else -> return@mapNotNull null
        }
        ContactCard(row.contactId, row.name, "", listOf(number)) to reason
    }.distinctBy { (card, reason) -> Triple(card.name, card.numbers, reason) }.sortedBy { it.second }

    private fun loadNumbers() = load(Phone.CONTENT_ITEM_TYPE, listOf(Phone.NUMBER))

    private val country by lazy { context.getSimCountry() }

    private fun toE164(number: String): String? = PhoneNumberUtils.formatNumberToE164(number, country)

    fun findNames(): List<CleanupChange> {
        val columns = listOf(StructuredName.GIVEN_NAME, StructuredName.FAMILY_NAME)
        return load(StructuredName.CONTENT_ITEM_TYPE, columns).filter { it.isEditable }.mapNotNull { row ->
            val (parts, isSure) = CleanupRules.tidyName(columns.map { row.before.getValue(it) }) ?: return@mapNotNull null
            row.copy(after = columns.zip(parts).toMap(), isSure = isSure)
        }
    }

    private fun load(mimeType: String, columns: List<String>): List<CleanupChange> {
        val rows = ArrayList<CleanupChange>()
        val projection = (listOf(Data._ID, Data.CONTACT_ID, Contacts.DISPLAY_NAME_PRIMARY, RawContacts.ACCOUNT_TYPE) + columns).toTypedArray()
        resolver.query(Data.CONTENT_URI, projection, "${Data.MIMETYPE} = ?", arrayOf(mimeType), Contacts.DISPLAY_NAME_PRIMARY)?.use { cursor ->
            while (cursor.moveToNext()) {
                val account = cursor.getStringValueOrNull(RawContacts.ACCOUNT_TYPE).orEmpty()
                if (ContactStore.isForeignAccount(account)) continue
                val values = columns.associateWith { cursor.getStringValueOrNull(it).orEmpty() }
                if (values.values.all { it.isBlank() }) continue
                rows += CleanupChange(
                    cursor.getLongValue(Data._ID), cursor.getLongValue(Data.CONTACT_ID),
                    cursor.getStringValueOrNull(Contacts.DISPLAY_NAME_PRIMARY).orEmpty(), values, values,
                    isEditable = !ContactStore.isSimAccount(account)
                )
            }
        }
        return rows
    }

    /** The old values are on the disk before the first change is written. */
    fun apply(changes: List<CleanupChange>) {
        saveUndo(changes)
        write(changes.map { Triple(it.dataId, it.before, it.after) })
    }

    fun canUndo() = undoFile.exists()

    /** Puts the old values back, but not where the contact was changed again in the meantime. */
    fun undo(): Int {
        val saved = JSONArray(undoFile.readText())
        val rows = (0 until saved.length()).map { saved.getJSONObject(it) }.map { Triple(it.getLong("id"), it.getJSONObject("after").toMap(), it.getJSONObject("before").toMap()) }
        val count = write(rows)
        undoFile.delete()
        return count
    }

    /** Changes a row only when it still holds the value that was shown to the user. */
    private fun write(rows: List<Triple<Long, Map<String, String>, Map<String, String>>>): Int {
        var count = 0
        rows.chunked(BATCH).forEach { chunk ->
            val operations = chunk.map { (id, expected, values) ->
                val selection = expected.entries.joinToString(" AND ") { (column, value) -> if (value.isEmpty()) "($column IS NULL OR $column = '')" else "$column = ?" }
                ContentProviderOperation.newUpdate(ContentUris.withAppendedId(Data.CONTENT_URI, id))
                    .withSelection(selection, expected.values.filter { it.isNotEmpty() }.toTypedArray())
                    .apply { values.forEach { (column, value) -> withValue(column, value) } }
                    .build()
            }
            count += resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(operations)).sumOf { it.count ?: 0 }
        }
        return count
    }

    private fun saveUndo(changes: List<CleanupChange>) {
        val rows = JSONArray()
        changes.forEach { rows.put(JSONObject().put("id", it.dataId).put("before", JSONObject(it.before)).put("after", JSONObject(it.after))) }
        undoFile.writeText(rows.toString())
    }

    private fun JSONObject.toMap() = keys().asSequence().associateWith { getString(it) }

    private companion object {
        const val BATCH = 200
    }
}
