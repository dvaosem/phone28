package com.dvaosem.phone28

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.fossify.phone.helpers.SettingsBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsBackupTest {
    private fun prefs(name: String) = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test
    fun everythingComesBack() {
        val old = prefs("old")
        old.edit().putInt("skin", 3).putBoolean("a", true).putString("call_note_900111222", "Poznámka „x“\n2").putFloat("f", 1.5f)
            .putStringSet("kept_duplicates", setOf("1-2")).putLong("last_update_check", 5).commit()
        val new = prefs("new")
        assertTrue(SettingsBackup.import(new, SettingsBackup.export(old)))
        assertEquals(old.all - "last_update_check", new.all)
    }

    @Test
    fun foreignFilesChangeNothing() {
        val prefs = prefs("safe").also { it.edit().putInt("skin", 1).commit() }
        listOf("", "[]", "{}", """{"app":"other","version":1,"settings":{}}""", """{"app":"phone28","version":1,"settings":{"skin":{"type":"??","value":1}}}""")
            .forEach { assertFalse(it, SettingsBackup.import(prefs, it)) }
        SettingsBackup.import(prefs, """{"app":"phone28","version":1,"settings":{"skin":{"type":"string","value":"x"}}}""")
        assertEquals(mapOf("skin" to 1), prefs.all)
    }
}
