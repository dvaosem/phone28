package org.fossify.phone.models

import org.fossify.commons.models.contacts.Contact

data class DialResult(
    val contact: Contact?,
    val name: String,
    val company: String,
    val number: String,
    val type: String,
    val nameRange: IntRange?,
    val numberRange: IntRange?,
    val rank: Int,
    val callCount: Int,
)
