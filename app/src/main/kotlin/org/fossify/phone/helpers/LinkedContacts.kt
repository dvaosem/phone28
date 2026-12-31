package org.fossify.phone.helpers

import android.content.Context
import android.provider.ContactsContract.Contacts
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.helpers.SMT_PRIVATE
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact

/**
 * A person can be saved in several accounts (Google, phone, WhatsApp). The phone links such records into one contact,
 * so the lists show one row too.
 */
object LinkedContacts {
    fun join(context: Context, contacts: List<Contact>): List<Contact> {
        if (contacts.groupBy(::keyOf).size == contacts.size) return contacts
        return join(contacts, runCatching { loadNameOwners(context) }.getOrDefault(emptyMap())).sorted()
    }

    /** [nameOwners] says which record the phone takes the name of a contact from. */
    fun join(contacts: List<Contact>, nameOwners: Map<Int, Int>): List<Contact> = contacts.groupBy(::keyOf).values.map { records ->
        if (records.size == 1) return@map records.first()
        val main = records.firstOrNull { it.id == nameOwners[it.contactId] } ?: records.first()
        val all = listOf(main) + records.filter { it !== main }
        main.copy(
            nickname = all.firstFilled { it.nickname },
            photoUri = all.firstFilled { it.photoUri },
            thumbnailUri = all.firstFilled { it.thumbnailUri },
            notes = all.firstFilled { it.notes },
            phoneNumbers = joinNumbers(all.flatMap { it.phoneNumbers }),
            emails = ArrayList(all.flatMap { it.emails }.distinctBy { it.value.lowercase() }),
            addresses = ArrayList(all.flatMap { it.addresses }.distinctBy { it.value }),
            events = ArrayList(all.flatMap { it.events }.distinctBy { it.type to it.value }),
            groups = ArrayList(all.flatMap { it.groups }.distinctBy { it.id }),
            organization = all.map { it.organization }.firstOrNull { it.isNotEmpty() } ?: main.organization,
            websites = ArrayList(all.flatMap { it.websites }.distinct()),
            IMs = ArrayList(all.flatMap { it.IMs }.distinct()),
            starred = all.maxOf { it.starred }
        )
    }

    private fun keyOf(contact: Contact): Any =
        if (contact.source == SMT_PRIVATE || contact.contactId == 0) "record ${contact.source} ${contact.id}" else contact.contactId

    private fun List<Contact>.firstFilled(value: (Contact) -> String) = firstNotNullOfOrNull { value(it).ifEmpty { null } }.orEmpty()

    private fun joinNumbers(numbers: List<PhoneNumber>): ArrayList<PhoneNumber> =
        numbers.groupBy { DialSearch.numberKey(it.value) }.values.mapTo(ArrayList()) { same ->
            // the international form is recognised everywhere
            val best = same.firstOrNull { it.normalizedNumber.startsWith("+") } ?: same.first()
            best.copy(isPrimary = same.any { it.isPrimary })
        }

    private fun loadNameOwners(context: Context): Map<Int, Int> {
        val owners = HashMap<Int, Int>()
        context.contentResolver.query(Contacts.CONTENT_URI, arrayOf(Contacts._ID, Contacts.NAME_RAW_CONTACT_ID), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) owners[cursor.getLongValue(Contacts._ID).toInt()] = cursor.getLongValue(Contacts.NAME_RAW_CONTACT_ID).toInt()
        }
        return owners
    }
}
