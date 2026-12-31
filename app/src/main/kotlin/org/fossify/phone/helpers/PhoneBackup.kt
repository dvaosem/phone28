package org.fossify.phone.helpers

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract.Contacts
import org.fossify.commons.extensions.getSharedPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What was found in a backup file. Contacts stay in a file, they can have megabytes of photos. */
class BackupContent(val settings: String?, val calls: List<ContentValues>, val contacts: File?, val contactCount: Int) {
    val isEmpty get() = settings == null && calls.isEmpty() && contactCount == 0
}

/** Settings, contacts and calls in one zip, or the parts alone. Call from a background thread. */
class PhoneBackup(private val context: Context) {
    private val resolver = context.contentResolver

    fun writeAll(out: OutputStream) = ZipOutputStream(out).use { zip ->
        zip.putNextEntry(ZipEntry(SETTINGS))
        zip.write(SettingsBackup.export(context.getSharedPrefs()).toByteArray())
        zip.closeEntry()
        zip.putNextEntry(ZipEntry(CONTACTS))
        writeContacts(zip)
        zip.closeEntry()
        zip.putNextEntry(ZipEntry(CALLS))
        zip.write(exportCalls().toByteArray())
        zip.closeEntry()
    }

    /** The usual vCard file, any phone can read it. Does not close the stream. */
    fun writeContacts(out: OutputStream): Int {
        val keys = LinkedHashSet<String>()
        resolver.query(Contacts.CONTENT_URI, arrayOf(Contacts.LOOKUP_KEY), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) cursor.getString(0)?.let { keys += it }
        }
        keys.chunked(CONTACTS_AT_ONCE).forEach { chunk ->
            val uri = Uri.withAppendedPath(Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(chunk.joinToString(":")))
            resolver.openAssetFileDescriptor(uri, "r")!!.use { file -> file.createInputStream().use { it.copyTo(out) } }
        }
        return keys.size
    }

    private fun exportCalls(): String {
        val rows = JSONArray()
        CallLogUndo(context).readAll().forEach { values ->
            rows.put(JSONObject().apply { values.keySet().forEach { put(it, values.getAsString(it)) } })
        }
        return rows.toString()
    }

    /** Knows the big backup, settings alone and contacts alone. Null means that it is something else. */
    fun read(source: InputStream): BackupContent? {
        val input = BufferedInputStream(source)
        input.mark(HEAD)
        val head = ByteArray(HEAD).let { bytes -> String(bytes, 0, input.read(bytes).coerceAtLeast(0), Charsets.UTF_8) }.trimStart('\uFEFF', ' ', '\n', '\r')
        input.reset()
        return when {
            head.startsWith("PK") -> readZip(input)
            head.startsWith("BEGIN:VCARD", true) -> contactsOnly(input)
            head.startsWith("{") -> input.bufferedReader().readText().takeIf { SettingsBackup.isBackup(it) }?.let { BackupContent(it, emptyList(), null, 0) }
            else -> null
        }
    }

    private fun readZip(input: InputStream): BackupContent? {
        var settings: String? = null
        var calls = emptyList<ContentValues>()
        var contacts: File? = null
        ZipInputStream(input).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                // only the names we write ourselves, never a path from the file
                when (entry.name) {
                    SETTINGS -> settings = zip.readBytes().decodeToString().takeIf { SettingsBackup.isBackup(it) }
                    CALLS -> calls = readCalls(zip.readBytes().decodeToString())
                    CONTACTS -> contacts = saveContacts(zip)
                }
            }
        }
        return BackupContent(settings, calls, contacts, contacts?.let { countContacts(it) } ?: 0).takeUnless { it.isEmpty }
    }

    private fun contactsOnly(input: InputStream): BackupContent {
        val file = saveContacts(input)
        return BackupContent(null, emptyList(), file, countContacts(file))
    }

    // the folder is one that the app may share with the contacts app
    private fun saveContacts(input: InputStream) = File(File(context.cacheDir, "share").apply { mkdirs() }, CONTACTS).also { file -> file.outputStream().use { input.copyTo(it) } }

    private fun countContacts(file: File) = file.useLines { lines -> lines.count { it.startsWith("BEGIN:VCARD", true) } }

    private fun readCalls(text: String): List<ContentValues> {
        val rows = JSONArray(text)
        return (0 until rows.length()).map { rows.getJSONObject(it) }.map { row ->
            ContentValues().apply { CallLogUndo.columns.forEach { if (row.has(it)) put(it, row.getString(it)) } }
        }.filter { it.containsKey(Calls.DATE) && it.containsKey(Calls.TYPE) }
    }

    /** Adds only calls that are not in the phone, so the same backup can be restored twice. */
    fun restoreCalls(calls: List<ContentValues>): Int {
        fun keyOf(values: ContentValues) = values.getAsString(Calls.DATE) + "|" + values.getAsString(Calls.NUMBER).orEmpty()
        val known = CallLogUndo(context).readAll().mapTo(HashSet()) { keyOf(it) }
        val missing = calls.filter { known.add(keyOf(it)) }
        CallLogUndo(context).restore(missing)
        return missing.size
    }

    private companion object {
        const val SETTINGS = "settings.json"
        const val CONTACTS = "contacts.vcf"
        const val CALLS = "calls.json"
        const val HEAD = 64
        const val CONTACTS_AT_ONCE = 40
    }
}
