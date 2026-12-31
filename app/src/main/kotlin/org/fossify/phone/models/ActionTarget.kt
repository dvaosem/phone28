package org.fossify.phone.models

import org.fossify.commons.models.contacts.Contact

/** The person or number that an action works with. The number is null when a contact has several and none was picked. */
data class ActionTarget(
    val name: String,
    val number: String?,
    val contact: Contact?,
    val photoUri: String,
) {
    companion object {
        fun of(contact: Contact) = ActionTarget(
            name = contact.getNameToDisplay(),
            number = contact.phoneNumbers.singleOrNull()?.value ?: contact.phoneNumbers.firstOrNull { it.isPrimary }?.value,
            contact = contact,
            photoUri = contact.photoUri
        )

        fun of(call: RecentCall, contact: Contact?) = ActionTarget(
            name = contact?.getNameToDisplay() ?: call.name,
            number = call.phoneNumber,
            contact = contact,
            photoUri = contact?.photoUri?.ifEmpty { call.photoUri } ?: call.photoUri
        )

        fun of(result: DialResult) = ActionTarget(
            name = result.name,
            number = result.number,
            contact = result.contact,
            photoUri = result.contact?.photoUri.orEmpty()
        )
    }
}
