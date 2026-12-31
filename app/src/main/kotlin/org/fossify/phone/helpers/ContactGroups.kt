package org.fossify.phone.helpers

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import org.fossify.commons.extensions.getIntValue
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getStringValueOrNull
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.models.contacts.Contact

/** One name can exist in several accounts, for the user it is still one group. */
class ContactGroup(val title: String, val ids: Set<Long>, val contactIds: Set<Int>)

/** Who joins and who leaves when a group should hold the people of a company. */
class GroupChange(val matching: Set<Int>, current: Set<Int>) {
    val added = matching - current
    val removed = current - matching

    companion object {
        /** Several companies can be split by commas. The company, the position and the name are searched. */
        fun byCompany(query: String, contacts: List<Contact>, current: Set<Int>): GroupChange {
            val words = query.split(',').map { it.trim().normalizeString() }.filter { it.isNotEmpty() }
            val matching = contacts.filter { contact ->
                val text = "${contact.organization.company} ${contact.organization.jobPosition} ${contact.getNameToDisplay()}".normalizeString()
                words.any { text.contains(it, ignoreCase = true) }
            }
            return GroupChange(matching.mapTo(HashSet()) { it.contactId }, current)
        }
    }
}

/** Groups of the phone's contacts. Call everything from a background thread. */
class ContactGroups(private val context: Context) {
    private class Row(val id: Long, val title: String, val account: Pair<String?, String?>)

    private val resolver = context.contentResolver

    private fun loadRows(): List<Row> {
        val rows = ArrayList<Row>()
        val projection = arrayOf(Groups._ID, Groups.TITLE, Groups.ACCOUNT_NAME, Groups.ACCOUNT_TYPE)
        val selection = "${Groups.DELETED} = 0 AND ${Groups.AUTO_ADD} = 0 AND ${Groups.FAVORITES} = 0"
        resolver.query(Groups.CONTENT_URI, projection, selection, null, Groups.TITLE)?.use { cursor ->
            while (cursor.moveToNext()) {
                val title = cursor.getStringValueOrNull(Groups.TITLE)?.trim().orEmpty()
                if (title.isEmpty()) continue
                rows += Row(
                    cursor.getLongValue(Groups._ID), title,
                    cursor.getStringValueOrNull(Groups.ACCOUNT_NAME) to cursor.getStringValueOrNull(Groups.ACCOUNT_TYPE)
                )
            }
        }
        return rows
    }

    fun load(): List<ContactGroup> {
        val members = HashMap<Long, HashSet<Int>>()
        val projection = arrayOf(Data.CONTACT_ID, GroupMembership.GROUP_ROW_ID)
        resolver.query(Data.CONTENT_URI, projection, "${Data.MIMETYPE} = ?", arrayOf(GroupMembership.CONTENT_ITEM_TYPE), null)?.use { cursor ->
            while (cursor.moveToNext()) {
                members.getOrPut(cursor.getLongValue(GroupMembership.GROUP_ROW_ID)) { HashSet() } += cursor.getIntValue(Data.CONTACT_ID)
            }
        }
        return loadRows().groupBy { it.title }.map { (title, rows) ->
            ContactGroup(title, rows.map { it.id }.toSet(), rows.flatMap { members[it.id].orEmpty() }.toSet())
        }
    }

    /** Puts contacts into the group, creates it in their account when it is not there yet. */
    fun add(title: String, contactIds: Collection<Int>) {
        val rows = loadRows().filter { it.title == title }.associateBy({ it.account }, { it.id }).toMutableMap()
        val existing = load().firstOrNull { it.title == title }?.contactIds.orEmpty()
        val store = ContactStore(context)
        val operations = ArrayList<ContentProviderOperation>()
        contactIds.filter { it !in existing }.forEach { contactId ->
            val (rawId, account) = store.findEditableAccount(contactId.toLong()) ?: return@forEach
            val groupId = rows.getOrPut(account) { create(title, account) }
            operations += ContentProviderOperation.newInsert(Data.CONTENT_URI)
                .withValue(Data.RAW_CONTACT_ID, rawId)
                .withValue(Data.MIMETYPE, GroupMembership.CONTENT_ITEM_TYPE)
                .withValue(GroupMembership.GROUP_ROW_ID, groupId)
                .build()
        }
        operations.chunked(BATCH).forEach { resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(it)) }
    }

    private fun create(title: String, account: Pair<String?, String?>): Long {
        val values = ContentValues().apply {
            put(Groups.TITLE, title)
            put(Groups.GROUP_VISIBLE, 1)
            put(Groups.ACCOUNT_NAME, account.first)
            put(Groups.ACCOUNT_TYPE, account.second)
        }
        return ContentUris.parseId(resolver.insert(Groups.CONTENT_URI, values)!!)
    }

    fun remove(group: ContactGroup, contactIds: Collection<Int>) {
        val operations = contactIds.flatMap { contactId ->
            group.ids.map { groupId ->
                ContentProviderOperation.newDelete(Data.CONTENT_URI).withSelection(
                    "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ? AND ${GroupMembership.GROUP_ROW_ID} = ?",
                    arrayOf(contactId.toString(), GroupMembership.CONTENT_ITEM_TYPE, groupId.toString())
                ).build()
            }
        }
        operations.chunked(BATCH).forEach { resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(it)) }
    }

    /** The group is looked up again, adding could have created it in another account. */
    fun remove(title: String, contactIds: Collection<Int>) {
        load().firstOrNull { it.title == title }?.let { remove(it, contactIds) }
    }

    fun rename(group: ContactGroup, title: String) = group.ids.forEach {
        resolver.update(ContentUris.withAppendedId(Groups.CONTENT_URI, it), ContentValues().apply { put(Groups.TITLE, title) }, null, null)
    }

    fun delete(group: ContactGroup) = group.ids.forEach {
        resolver.delete(ContentUris.withAppendedId(Groups.CONTENT_URI, it), null, null)
    }

    private companion object {
        const val BATCH = 200
    }
}
