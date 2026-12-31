package org.fossify.phone.models

import android.content.Context
import org.fossify.commons.extensions.getPhoneNumberTypeText
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.helpers.DialSearch

/** What a row of the call list shows about the contact. Two equal ones look the same. */
data class RowContact(val name: String, val company: String, val type: String?) {
    companion object {
        fun of(context: Context, contact: Contact, number: String): RowContact {
            val key = DialSearch.numberKey(number)
            val phone = contact.phoneNumbers.firstOrNull { DialSearch.numberKey(it.value) == key }
            return RowContact(
                name = contact.getNameToDisplay(),
                company = contact.organization.company,
                type = phone?.let { context.getPhoneNumberTypeText(it.type, it.label) }
            )
        }
    }
}
