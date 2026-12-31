package org.fossify.phone.helpers

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import org.fossify.commons.extensions.getIntValue
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getStringValueOrNull
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.SMT_PRIVATE
import org.fossify.commons.models.contacts.ContactSource
import org.fossify.phone.R
import org.fossify.phone.extensions.config
import java.io.ByteArrayOutputStream

class StoredContact(
    val contactId: Long,
    val lookupKey: String,
    val name: String,
    val photoUri: String,
    val isStarred: Boolean,
    val rows: List<ContactRow>,
    /** The part of the contact that can be edited, null when it only lives in another app. */
    val editableRawId: Long?,
    val accountName: String,
) {
    val lookupUri: Uri get() = Contacts.getLookupUri(contactId, lookupKey)

    /** Rows of one kind, without the copies that merged accounts bring along. */
    fun rowsOf(mimeType: String) = rows.filter { it.mimeType == mimeType && !it.isBlank }.distinctBy {
        val value = it[ContactRow.columns.getValue(mimeType).first()]
        if (mimeType == ContactRow.PHONE) DialSearch.numberKey(value) else value.trim().lowercase()
    }
}

/** Reads and writes contacts of the phone. Call everything from a background thread. */
class ContactStore(private val context: Context) {
    private val resolver = context.contentResolver

    fun load(contactId: Long): StoredContact? {
        val uri = ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId)
        val projection = arrayOf(Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_URI, Contacts.STARRED)
        resolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val raw = findEditable(contactId)
            return StoredContact(
                contactId = contactId,
                lookupKey = cursor.getStringValueOrNull(Contacts.LOOKUP_KEY).orEmpty(),
                name = cursor.getStringValueOrNull(Contacts.DISPLAY_NAME_PRIMARY).orEmpty(),
                photoUri = cursor.getStringValueOrNull(Contacts.PHOTO_URI).orEmpty(),
                isStarred = cursor.getIntValue(Contacts.STARRED) == 1,
                rows = loadRows(Data.CONTACT_ID, contactId),
                editableRawId = raw?.first,
                accountName = raw?.second.orEmpty()
            )
        }
        return null
    }

    fun loadEditableRows(rawId: Long) = loadRows(Data.RAW_CONTACT_ID, rawId)

    private fun loadRows(idColumn: String, id: Long): List<ContactRow> {
        val dataColumns = ContactRow.columns.values.flatten().distinct()
        val types = ContactRow.columns.keys.toList()
        val projection = (listOf(Data._ID, Data.MIMETYPE) + dataColumns).toTypedArray()
        val selection = "$idColumn = ? AND ${Data.MIMETYPE} IN (${types.joinToString(",") { "?" }})"
        val rows = ArrayList<ContactRow>()
        resolver.query(Data.CONTENT_URI, projection, selection, (listOf(id.toString()) + types).toTypedArray(), Data._ID)?.use { cursor ->
            while (cursor.moveToNext()) {
                val type = cursor.getStringValueOrNull(Data.MIMETYPE) ?: continue
                val values = ContactRow.columns.getValue(type).associateWith { cursor.getStringValueOrNull(it).orEmpty() }
                rows += ContactRow(cursor.getLongValue(Data._ID), type, values)
            }
        }
        return rows
    }

    private fun findEditable(contactId: Long) = findEditableAccount(contactId)?.let { (rawId, account) -> rawId to account.first.orEmpty() }

    /** Raw contact that can be changed, with the name and type of its account. */
    fun findEditableAccount(contactId: Long): Pair<Long, Pair<String?, String?>>? {
        val projection = arrayOf(RawContacts._ID, RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE)
        val selection = "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0"
        resolver.query(RawContacts.CONTENT_URI, projection, selection, arrayOf(contactId.toString()), RawContacts._ID)?.use { cursor ->
            while (cursor.moveToNext()) {
                val type = cursor.getStringValueOrNull(RawContacts.ACCOUNT_TYPE).orEmpty()
                if (foreignAccounts.none { type.contains(it, true) }) {
                    val account = cursor.getStringValueOrNull(RawContacts.ACCOUNT_NAME) to cursor.getStringValueOrNull(RawContacts.ACCOUNT_TYPE)
                    return cursor.getLongValue(RawContacts._ID) to account
                }
            }
        }
        return null
    }

    /** Accounts that a new contact can be saved to. */
    fun getAccounts(): List<ContactSource> = ContactsHelper(context).getDeviceContactSources().filter { source ->
        source.type != SMT_PRIVATE && !source.type.contains(".sim") && foreignAccounts.none { source.type.contains(it, true) }
    }

    /** The account that was used the last time, else Google. */
    fun pickAccount(accounts: List<ContactSource>) = accounts.firstOrNull { it.name == context.config.lastUsedContactSource && it.name.isNotEmpty() }
        ?: accounts.firstOrNull { it.type == "com.google" } ?: accounts.firstOrNull()

    fun labelOf(source: ContactSource?): String = when {
        source == null || source.name.isEmpty() || source.type.startsWith("vnd.sec.contact.phone") -> context.getString(R.string.phone_memory)
        else -> source.publicName
    }

    /** Saves the changes, returns the id of the raw contact. Throws when the phone refuses them. */
    fun save(rawId: Long?, account: ContactSource?, before: List<ContactRow>, after: List<ContactRow>): Long {
        val operations = ArrayList<ContentProviderOperation>()
        if (rawId == null) {
            operations += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_NAME, account?.name?.ifEmpty { null })
                .withValue(RawContacts.ACCOUNT_TYPE, account?.type?.ifEmpty { null })
                .build()
        }

        getContactChanges(before, after).forEach { change ->
            operations += when (change) {
                is ContactChange.Delete -> ContentProviderOperation.newDelete(dataUri(change.id)).build()
                is ContactChange.Update -> ContentProviderOperation.newUpdate(dataUri(change.id))
                    .apply { change.values.forEach { (column, value) -> withValue(column, value) } }
                    .build()

                is ContactChange.Insert -> ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .apply { if (rawId == null) withValueBackReference(Data.RAW_CONTACT_ID, 0) else withValue(Data.RAW_CONTACT_ID, rawId) }
                    .withValue(Data.MIMETYPE, change.row.mimeType)
                    .apply { change.row.values.forEach { (column, value) -> withValue(column, value) } }
                    .build()
            }
        }

        if (operations.isEmpty()) return rawId!!
        val results = resolver.applyBatch(ContactsContract.AUTHORITY, operations)
        return rawId ?: ContentUris.parseId(results.first().uri!!)
    }

    fun getContactId(rawId: Long): Long? {
        val uri = ContentUris.withAppendedId(RawContacts.CONTENT_URI, rawId)
        resolver.query(uri, arrayOf(RawContacts.CONTACT_ID), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLongValue(RawContacts.CONTACT_ID)
        }
        return null
    }

    fun savePhoto(rawId: Long, photo: Uri) {
        val uri = Uri.withAppendedPath(ContentUris.withAppendedId(RawContacts.CONTENT_URI, rawId), RawContacts.DisplayPhoto.CONTENT_DIRECTORY)
        val bytes = readSquarePhoto(photo)
        resolver.openAssetFileDescriptor(uri, "rw")!!.use { file ->
            file.createOutputStream().use { it.write(bytes) }
        }
    }

    fun removePhoto(rawId: Long) {
        val selection = "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?"
        resolver.delete(Data.CONTENT_URI, selection, arrayOf(rawId.toString(), ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE))
    }

    private fun readSquarePhoto(photo: Uri): ByteArray {
        val source = ImageDecoder.createSource(resolver, photo)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val shorter = minOf(info.size.width, info.size.height)
            if (shorter > PHOTO_SIZE) {
                val scale = PHOTO_SIZE.toFloat() / shorter
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(PHOTO_SIZE), (info.size.height * scale).toInt().coerceAtLeast(PHOTO_SIZE))
            }
        }
        val side = minOf(bitmap.width, bitmap.height)
        val square = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
        return ByteArrayOutputStream().also { square.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    }

    fun setStarred(contactId: Long, isStarred: Boolean) {
        val values = android.content.ContentValues().apply { put(Contacts.STARRED, if (isStarred) 1 else 0) }
        resolver.update(ContentUris.withAppendedId(Contacts.CONTENT_URI, contactId), values, null, null)
    }

    fun delete(contact: StoredContact) = resolver.delete(contact.lookupUri, null, null) > 0

    private fun dataUri(id: Long) = ContentUris.withAppendedId(Data.CONTENT_URI, id)

    companion object {
        private const val PHOTO_SIZE = 720

        // these apps only mirror contacts, changes to them would be thrown away
        fun isSimAccount(type: String) = type.contains(".sim")

        fun isForeignAccount(type: String) = foreignAccounts.any { type.contains(it, true) }

        private val foreignAccounts = listOf("whatsapp", "telegram", "thoughtcrime", "viber", "threema", "tachyon", "facebook")
    }
}
