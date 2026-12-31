package org.fossify.phone.helpers

import android.content.Context
import org.fossify.phone.models.RecentCall
import org.fossify.phone.models.RowContact
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** The top of the call list as it was last seen. It is on the screen before the phone has read the real one. */
class RecentsSnapshot(context: Context) {
    data class Row(val call: RecentCall, val contact: RowContact?)

    // never leaves the phone with a backup
    private val file = File(context.noBackupFilesDir, "recents")

    fun read(): List<Row> = runCatching {
        if (!file.exists()) return emptyList()
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != VERSION) return emptyList()
            List(input.readInt().coerceIn(0, ROWS)) { Row(readCall(input), readContact(input)) }
        }
    }.getOrDefault(emptyList())

    fun write(calls: List<Row>) {
        runCatching {
            // a half written file would be worse than an old one
            val fresh = File(file.path + ".new")
            DataOutputStream(fresh.outputStream().buffered()).use { output ->
                val rows = calls.take(ROWS)
                output.writeInt(VERSION)
                output.writeInt(rows.size)
                rows.forEach {
                    writeCall(output, it.call)
                    writeContact(output, it.contact)
                }
            }
            fresh.renameTo(file)
        }
    }

    private fun writeCall(output: DataOutputStream, call: RecentCall) = output.run {
        writeInt(call.id)
        listOf(call.phoneNumber, call.name, call.photoUri, call.specificNumber, call.specificType).forEach { writeUTF(it) }
        writeLong(call.startTS)
        listOf(call.duration, call.type, call.simID, call.simColor).forEach { writeInt(it) }
        writeBoolean(call.isUnknownNumber)
        // the row shows only how many there are
        writeInt(call.groupedCalls?.size ?: 0)
    }

    private fun writeContact(output: DataOutputStream, contact: RowContact?) {
        output.writeBoolean(contact != null)
        if (contact == null) return
        output.writeUTF(contact.name)
        output.writeUTF(contact.company)
        output.writeBoolean(contact.type != null)
        contact.type?.let { output.writeUTF(it) }
    }

    private fun readContact(input: DataInputStream): RowContact? = input.run {
        if (!readBoolean()) return null
        RowContact(name = readUTF(), company = readUTF(), type = if (readBoolean()) readUTF() else null)
    }

    private fun readCall(input: DataInputStream): RecentCall = input.run {
        val id = readInt()
        val texts = List(5) { readUTF() }
        val startTS = readLong()
        val numbers = List(4) { readInt() }
        val isUnknown = readBoolean()
        val count = readInt().coerceIn(0, MAX_COUNT)
        val call = RecentCall(
            id = id, phoneNumber = texts[0], name = texts[1], photoUri = texts[2], startTS = startTS, duration = numbers[0], type = numbers[1],
            simID = numbers[2], simColor = numbers[3], specificNumber = texts[3], specificType = texts[4], isUnknownNumber = isUnknown
        )
        if (count > 1) call.copy(groupedCalls = MutableList(count) { call }) else call
    }

    companion object {
        private const val VERSION = 2
        const val ROWS = 20
        private const val MAX_COUNT = 10_000
    }
}
