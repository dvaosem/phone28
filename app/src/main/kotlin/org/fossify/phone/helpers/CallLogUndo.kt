package org.fossify.phone.helpers

import android.content.ContentValues
import android.content.Context
import android.provider.CallLog.Calls

/** Deletes calls from the history and can put them back as they were. Call from a background thread. */
class CallLogUndo(context: Context) {
    private val resolver = context.contentResolver

    /** Returns what was deleted. */
    fun delete(ids: List<Int>): List<ContentValues> {
        val rows = ArrayList<ContentValues>()
        ids.distinct().chunked(CHUNK).forEach { chunk ->
            val selection = "${Calls._ID} IN (${chunk.joinToString(",") { "?" }})"
            val args = chunk.map { it.toString() }.toTypedArray()
            rows += read(selection, args)
            resolver.delete(Calls.CONTENT_URI, selection, args)
        }
        return rows
    }

    fun readAll() = read(null, null)

    private fun read(selection: String?, args: Array<String>?): List<ContentValues> {
        val rows = ArrayList<ContentValues>()
        resolver.query(Calls.CONTENT_URI, columns, selection, args, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                rows += ContentValues().apply {
                    columns.forEachIndexed { index, column -> if (!cursor.isNull(index)) put(column, cursor.getString(index)) }
                }
            }
        }
        return rows
    }

    fun restore(rows: List<ContentValues>) {
        rows.chunked(CHUNK).forEach { resolver.bulkInsert(Calls.CONTENT_URI, it.toTypedArray()) }
    }

    companion object {
        private const val CHUNK = 100
        val columns = arrayOf(
            Calls.NUMBER, Calls.NUMBER_PRESENTATION, Calls.DATE, Calls.DURATION, Calls.TYPE, Calls.FEATURES, Calls.NEW, Calls.IS_READ,
            Calls.PHONE_ACCOUNT_COMPONENT_NAME, Calls.PHONE_ACCOUNT_ID, Calls.CACHED_NAME, Calls.CACHED_NUMBER_TYPE, Calls.CACHED_NUMBER_LABEL,
            Calls.COUNTRY_ISO, Calls.GEOCODED_LOCATION, Calls.POST_DIAL_DIGITS, Calls.VIA_NUMBER
        )
    }
}
