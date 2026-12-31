package org.fossify.phone.helpers

import android.content.ContentProviderOperation
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.RawContacts
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getStringValueOrNull
import org.fossify.commons.extensions.normalizeString

data class ContactCard(val id: Long, val name: String, val photoUri: String, val numbers: List<String>)

/** Finds people that are saved more than once and links them. Everything but [find] needs a background thread. */
class ContactDuplicates(context: Context) {
    private val resolver = context.contentResolver

    fun loadCards(): List<ContactCard> {
        val numbers = HashMap<Long, ArrayList<String>>()
        resolver.query(Phone.CONTENT_URI, arrayOf(Phone.CONTACT_ID, Phone.NUMBER), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                numbers.getOrPut(cursor.getLongValue(Phone.CONTACT_ID)) { ArrayList() } += cursor.getStringValueOrNull(Phone.NUMBER).orEmpty()
            }
        }
        val cards = ArrayList<ContactCard>()
        val projection = arrayOf(Contacts._ID, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_URI)
        resolver.query(Contacts.CONTENT_URI, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLongValue(Contacts._ID)
                val own = numbers[id].orEmpty().filter { it.isNotBlank() }.distinctBy { DialSearch.numberKey(it) }
                cards += ContactCard(id, cursor.getStringValueOrNull(Contacts.DISPLAY_NAME_PRIMARY).orEmpty(), cursor.getStringValueOrNull(Contacts.PHOTO_URI).orEmpty(), own)
            }
        }
        return cards
    }

    fun merge(contactIds: List<Long>): List<Long> = rawIdsOf(contactIds).also { setTogether(it, AggregationExceptions.TYPE_KEEP_TOGETHER) }

    /** Takes the raw ids that [merge] returned. */
    fun undo(rawIds: List<Long>) = setTogether(rawIds, AggregationExceptions.TYPE_AUTOMATIC)

    private fun rawIdsOf(contactIds: List<Long>): List<Long> {
        val ids = ArrayList<Long>()
        val selection = "${RawContacts.CONTACT_ID} IN (${contactIds.joinToString(",") { "?" }}) AND ${RawContacts.DELETED} = 0"
        val args = contactIds.map { it.toString() }.toTypedArray()
        resolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), selection, args, RawContacts._ID)?.use { cursor ->
            while (cursor.moveToNext()) ids += cursor.getLongValue(RawContacts._ID)
        }
        return ids
    }

    private fun setTogether(rawIds: List<Long>, type: Int) {
        val pairs = rawIds.indices.flatMap { a -> (a + 1 until rawIds.size).map { b -> rawIds[a] to rawIds[b] } }
        val operations = pairs.map { (first, second) ->
            ContentProviderOperation.newUpdate(AggregationExceptions.CONTENT_URI)
                .withValue(AggregationExceptions.TYPE, type)
                .withValue(AggregationExceptions.RAW_CONTACT_ID1, first)
                .withValue(AggregationExceptions.RAW_CONTACT_ID2, second)
                .build()
        }
        operations.chunked(200).forEach { resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(it)) }
    }

    companion object {
        private const val MIN_DIGITS = 7

        /** What the user marked as "keep apart" is stored under this key. */
        fun keyOf(group: List<ContactCard>) = group.map { it.id }.sorted().joinToString("-")

        fun find(cards: List<ContactCard>): List<List<ContactCard>> {
            val parent = IntArray(cards.size) { it }
            fun root(index: Int): Int {
                var at = index
                while (parent[at] != at) at = parent[at]
                return at
            }

            val firstWith = HashMap<String, Int>()
            cards.forEachIndexed { index, card ->
                keysOf(card).forEach { key ->
                    val other = firstWith.putIfAbsent(key, index)
                    if (other != null) parent[root(index)] = root(other)
                }
            }
            return cards.indices.groupBy { root(it) }.values.filter { it.size > 1 }
                .map { group -> group.map { cards[it] } }
                .sortedBy { it.first().name.lowercase() }
        }

        private fun keysOf(card: ContactCard): List<String> {
            // short numbers and single first names are shared by different people
            val numbers = card.numbers.filter { number -> number.count { it.isDigit() } >= MIN_DIGITS }.map { "n" + DialSearch.numberKey(it) }
            val words = card.name.normalizeString().lowercase().split(' ', ',', '.').filter { it.isNotBlank() }
            return if (words.size >= 2) numbers + ("t" + words.sorted().joinToString(" ")) else numbers
        }
    }
}
