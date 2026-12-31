package org.fossify.phone.helpers

import android.content.Context
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.getPhoneNumberTypeText
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.models.DialResult
import org.fossify.phone.models.RecentCall

/** Looks up the typed digits in contacts and in the call history. Call it from a background thread. */
class DialSearch(private val context: Context) {

    fun search(query: String, contacts: List<Contact>, recents: List<RecentCall>): List<DialResult> {
        if (query.isEmpty()) return emptyList()

        val callCounts = HashMap<String, Int>()
        recents.forEach { call ->
            val key = numberKey(call.phoneNumber)
            callCounts[key] = (callCounts[key] ?: 0) + (call.groupedCalls?.size ?: 1)
        }

        val results = ArrayList<DialResult>()
        val knownNumbers = HashSet<String>()
        contacts.forEach { contact ->
            val name = contact.getNameToDisplay()
            val company = contact.organization.company.takeIf { it != name }.orEmpty()
            val nameMatch = T9Matcher.matchName(name, query)
            // a contact can have a phone number saved twice, once per account
            val numbers = contact.phoneNumbers.distinctBy { numberKey(it.value) }
            val primary = numbers.firstOrNull { it.isPrimary }
                ?: numbers.maxByOrNull { callCounts[numberKey(it.value)] ?: 0 }

            numbers.forEach { phone ->
                knownNumbers.add(numberKey(phone.value))
                val number = phone.value.formatPhoneNumber()
                val numberMatch = T9Matcher.matchNumber(number, query)
                val match = when {
                    nameMatch != null && phone == primary -> nameMatch
                    numberMatch != null -> numberMatch
                    // the other numbers of a contact found by name follow right below it
                    nameMatch != null -> nameMatch
                    else -> return@forEach
                }

                results.add(
                    DialResult(
                        contact = contact,
                        name = name,
                        company = company,
                        number = number,
                        type = context.getPhoneNumberTypeText(phone.type, phone.label),
                        nameRange = nameMatch?.nameRange,
                        numberRange = numberMatch?.numberRange,
                        rank = minOf(match.rank, numberMatch?.rank ?: Int.MAX_VALUE),
                        callCount = callCounts[numberKey(phone.value)] ?: 0
                    )
                )
            }
        }

        recents.asSequence()
            .filter { !it.isUnknownNumber && numberKey(it.phoneNumber) !in knownNumbers }
            .distinctBy { numberKey(it.phoneNumber) }
            .forEach { call ->
                val number = call.phoneNumber.formatPhoneNumber()
                val match = T9Matcher.matchNumber(number, query) ?: return@forEach
                results.add(
                    DialResult(
                        contact = null,
                        name = number,
                        company = "",
                        number = number,
                        type = "",
                        nameRange = null,
                        numberRange = match.numberRange,
                        rank = match.rank,
                        callCount = callCounts[numberKey(call.phoneNumber)] ?: 0
                    )
                )
            }

        return results
            .sortedWith(compareBy<DialResult> { it.rank }.thenByDescending { it.callCount }.thenBy { it.name.lowercase() })
            .take(MAX_RESULTS)
    }

    companion object {
        private const val MAX_RESULTS = 60
        private const val COMPARABLE_LENGTH = 9

        /** Last nine digits, so that 0903... and +421903... are the same number. */
        fun numberKey(number: String): String {
            val digits = number.filter { it.isDigit() }
            return if (digits.length >= COMPARABLE_LENGTH) digits.takeLast(COMPARABLE_LENGTH) else number.filterNot { it.isWhitespace() }
        }
    }
}
