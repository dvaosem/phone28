package com.dvaosem.phone28

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import android.provider.CallLog.Calls
import android.telecom.Call
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.fossify.commons.extensions.telecomManager
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.models.contacts.Organization
import org.fossify.phone.R
import org.fossify.phone.activities.CallActivity
import org.fossify.phone.activities.ContactActivity
import org.fossify.phone.activities.EditContactActivity
import org.fossify.phone.activities.LookActivity
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.activities.SettingsActivity
import org.fossify.phone.extensions.config
import org.fossify.phone.fragments.RecentsFragment
import org.fossify.phone.helpers.CallManager
import org.fossify.phone.helpers.ContactRow
import org.fossify.phone.models.AppFont
import org.fossify.phone.models.Skin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Starts the real screens on invented data. With SHOT_DIR set it also saves them as PNG. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "sk-rSK-w384dp-h832dp-440dpi")
class ScreenshotTest {
    class FakeCallLog : ContentProvider() {
        private val now = System.currentTimeMillis()
        private val hour = 3_600_000L
        // name, number, age in hours, duration, type, sim
        private val calls = listOf(
            listOf("", "+421900111222", 2, 6, Calls.INCOMING_TYPE, "sim2"),
            listOf("Martin Hruška", "+421900333444", 5, 65, Calls.OUTGOING_TYPE, "sim1"),
            listOf("Kubko", "0900555666", 26, 134, Calls.OUTGOING_TYPE, "sim1"),
            listOf("Martin Hruška", "+421900333444", 27, 0, Calls.MISSED_TYPE, "sim1"),
            listOf("Kubko", "+421900555666", 50, 20, Calls.INCOMING_TYPE, "sim2"),
            listOf("Zuzana Malá", "+421900777888", 75, 50, Calls.INCOMING_TYPE, "sim2"),
            listOf("Autoservis Orech", "+421900999000", 99, 0, Calls.MISSED_TYPE, "sim2"),
            listOf("Kubko", "0900555666", 120, 400, Calls.OUTGOING_TYPE, "sim1"),
            listOf("Eva Dlhomenná-Priezviskovová", "+421900121212", 170, 3700, Calls.INCOMING_TYPE, "sim1"),
            listOf("Peter Jaseň", "+421900343434", 200, 30, Calls.OUTGOING_TYPE, "sim1"),
        )

        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
            val cursor = MatrixCursor(projection!!)
            missed.filter { selection == "date > ?" && now - it.second > args!![0].toLong() }.forEach { (number, age) ->
                cursor.addRow(projection.map {
                    when (it) {
                        Calls.NUMBER -> number
                        Calls.DATE -> now - age
                        Calls.TYPE -> Calls.MISSED_TYPE
                        else -> ""
                    }
                })
            }
            calls.forEachIndexed { index, (name, number, age, duration, type, sim) ->
                if (selection.orEmpty().startsWith("_id IN") && (index + 1).toString() !in args!!) return@forEachIndexed
                val date = now - (age as Int) * hour
                if (selection?.contains("> ?") == true && date <= args!![0].toLong()) return@forEachIndexed
                if (selection?.contains("< ?") == true && date >= args!![0].toLong()) return@forEachIndexed
                cursor.addRow(projection.map {
                    when (it) {
                        Calls._ID -> index + 1
                        Calls.NUMBER -> number
                        Calls.CACHED_NAME -> name
                        Calls.DATE -> date
                        Calls.DURATION -> duration
                        Calls.TYPE -> type
                        Calls.PHONE_ACCOUNT_ID -> sim
                        Calls.NUMBER_PRESENTATION -> Calls.PRESENTATION_ALLOWED
                        else -> ""
                    }
                })
            }
            return cursor
        }

        private operator fun List<Any>.component6() = this[5]
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri = uri.also {
            // the age tells whether the right date came back
            val age = (now - values!!.getAsLong(Calls.DATE)) / hour
            writes += "insert ${values.getAsString(Calls.NUMBER)} $age ${values.getAsString(Calls.PHONE_ACCOUNT_ID)}"
        }
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 1.also { writes += "delete ${args!!.joinToString(",")}" }

        companion object {
            val writes = ArrayList<String>()
            var missed = emptyList<Pair<String, Long>>()
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    /** One stored contact, remembers what gets written. */
    class FakeContacts : ContentProvider() {
        val writes = ArrayList<String>()

        @Volatile
        var hasNewcomer = false
        private val rows = listOf(
            listOf(11, ContactRow.NAME, "Ján Kubíček", "Ján", "Kubíček"),
            listOf(12, ContactRow.PHONE, "+421905202020", "2", ""),
            listOf(13, ContactRow.PHONE, "02 5555 1234", "3", ""),
            listOf(14, ContactRow.EMAIL, "jan@example.com", "2", ""),
            listOf(15, ContactRow.COMPANY, "Pekáreň", "", "", "Majster"),
            listOf(16, ContactRow.EVENT, "1980-03-14", "3", ""),
            listOf(17, ContactRow.ADDRESS, "Hlavná 1, Pezinok", "1", ""),
            listOf(18, ContactRow.NOTE, "Rožky objednať deň vopred", "", ""),
        )

        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
            val cursor = MatrixCursor(projection ?: arrayOf("_id"))
            val path = uri.path.orEmpty()
            fun add(vararg values: Pair<String, Any?>) = cursor.addRow(projection!!.map { name -> values.firstOrNull { it.first == name }?.second })
            when {
                path == "/groups" -> add("_id" to 5, "title" to "Rodina", "account_name" to "", "account_type" to "", "auto_add" to 0, "favorites" to 0)
                path == "/data" && selection == "mimetype = ?" && args!![0].endsWith("group_membership") -> add("contact_id" to 6, "data1" to 5)
                path == "/data" && selection == "mimetype = ?" && args!![0] == ContactRow.PHONE -> {
                    add("_id" to 21, "contact_id" to 71, "display_name" to "Peter Jaseň", "data1" to "0900 565656")
                    add("_id" to 22, "contact_id" to 72, "display_name" to "Peťo", "data1" to "+421900565656")
                    // the first contact once more, from another account
                    add("_id" to 25, "contact_id" to 71, "display_name" to "Peter Jaseň", "data1" to "0900 565656")
                    add("_id" to 26, "contact_id" to 74, "display_name" to "Karol", "data1" to "0900 585858", "account_type" to "vnd.sec.contact.sim")
                    add("_id" to 27, "contact_id" to 75, "display_name" to "Stará pevná", "data1" to "5551234")
                    add("_id" to 23, "contact_id" to 73, "display_name" to "Eva", "data1" to "0900/575757")
                    add("_id" to 24, "contact_id" to 73, "display_name" to "Eva", "data1" to "0900575757", "account_type" to "com.whatsapp")
                }

                path == "/data" && args?.contentEquals(arrayOf(ContactRow.NAME)) == true && "raw_contact_id" in projection!! && hasNewcomer ->
                    add("raw_contact_id" to 90, "contact_id" to 90, "data2" to "Nová", "data3" to "Známa", "account_name" to "a", "account_type" to "com.google")

                path == "/data/phones" && "raw_contact_id" in projection!! && hasNewcomer -> add("raw_contact_id" to 90, "data1" to "0900 919191", "data2" to 2)
                path == "/data" && selection == "mimetype = ?" && args!![0] == ContactRow.NAME -> {
                    add("_id" to 31, "contact_id" to 71, "display_name" to "peter jaseň", "data2" to "peter", "data3" to "jaseň")
                    add("_id" to 32, "contact_id" to 74, "display_name" to "ZUZANA MALÁ", "data2" to "ZUZANA", "data3" to "MALÁ")
                }

                path == "/data/phones" && projection!!.size == 2 -> {
                    add("contact_id" to 71, "data1" to "+421 900 565 656")
                    add("contact_id" to 72, "data1" to "0900565656")
                    add("contact_id" to 73, "data1" to "0900575757")
                }

                path == "/contacts" && projection!!.size == 1 -> listOf("71", "72", "73", "75").forEach { add("lookup" to it) }
                path == "/contacts" && projection!!.size == 3 -> {
                    add("_id" to 71, "display_name" to "Peter Jaseň")
                    add("_id" to 72, "display_name" to "Peťo")
                    add("_id" to 73, "display_name" to "Eva")
                    add("_id" to 75, "display_name" to ".Taxi")
                }

                path == "/raw_contacts" && selection!!.startsWith("contact_id IN") -> args!!.forEach { add("_id" to it.toInt() * 10) }
                path == "/contacts/6" -> cursor.addRow(projection!!.map {
                    when (it) {
                        "lookup" -> "key"
                        "display_name" -> "Ján Kubíček"
                        "starred" -> 1
                        else -> null
                    }
                })

                path == "/raw_contacts" && selection!!.startsWith("contact_id") -> cursor.addRow(projection!!.map { if (it == "_id") 60 else "" })
                path == "/raw_contacts/60" -> cursor.addRow(projection!!.map { 6 })
                path == "/data" && selection.orEmpty().contains(" IN (") && args!![0] in listOf("6", "60") -> rows.forEach { row ->
                    cursor.addRow(projection!!.map {
                        when (it) {
                            "_id" -> row[0]
                            "mimetype" -> row[1]
                            else -> row.getOrNull(it.removePrefix("data").toIntOrNull()?.plus(1) ?: 99)
                        }
                    })
                }
            }
            return cursor
        }

        override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor {
            val keys = uri.lastPathSegment!!.split(":")
            val file = File.createTempFile("card", ".vcf").apply { writeText(keys.joinToString("") { "BEGIN:VCARD\r\nFN:$it\r\nEND:VCARD\r\n" }) }
            return android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            writes += "insert ${uri.path} ${values!!.keySet().sorted().map { "$it=${values[it]}" }}"
            return Uri.withAppendedPath(uri, "99")
        }

        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 1.also { writes += "delete ${uri.path}" }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
            writes += "update ${uri.path} ${values!!.keySet().sorted().map { "$it=${values[it]}" }}"
            return 1
        }
    }

    private val contactsProvider = FakeContacts()
    private val app get() = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        shadowOf(app as android.app.Application).grantPermissions(
            Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS
        )
        shadowOf(app.getSystemService(RoleManager::class.java)).apply {
            addAvailableRole(RoleManager.ROLE_DIALER)
            addHeldRole(RoleManager.ROLE_DIALER)
        }
        android.provider.Settings.canDrawOverlays(app)
        app.getSharedPreferences("Prefs", Context.MODE_PRIVATE).edit().putBoolean("was_overlay_snackbar_confirmed", true).putBoolean("check_updates", false).commit()
        val telecom = app.getSystemService(TelecomManager::class.java)
        listOf("sim1" to 0xFF3C9A4B.toInt(), "sim2" to 0xFFF39200.toInt()).forEach { (id, color) ->
            telecom.registerPhoneAccount(
                PhoneAccount.builder(PhoneAccountHandle(ComponentName(app, "sim"), id), id)
                    .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER).setHighlightColor(color)
                    .setAddress(Uri.parse("tel:")).build()
            )
            ReflectionHelpers.callInstanceMethod<Unit>(
                telecom, "enablePhoneAccount",
                ClassParameter.from(PhoneAccountHandle::class.java, PhoneAccountHandle(ComponentName(app, "sim"), id)),
                ClassParameter.from(Boolean::class.javaPrimitiveType, true)
            )
        }
        ShadowContentResolver.registerProviderInternal("com.android.contacts", contactsProvider.also { it.attachInfo(app, android.content.pm.ProviderInfo().apply { authority = "com.android.contacts"; exported = true }) })
        ShadowContentResolver.registerProviderInternal("call_log", FakeCallLog().also { it.attachInfo(app, null) })
    }

    private fun settle() = repeat(12) {
        Thread.sleep(120)
        shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
    }

    private fun shoot(activity: android.app.Activity, name: String) = shoot(activity.window.decorView, name)

    private fun shoot(view: View, name: String) {
        settle()
        val dir = System.getenv("SHOT_DIR") ?: return
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        view.draw(canvas)
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun contact(id: Int, first: String, last: String, company: String, vararg numbers: String) = Contact(
        id = id, contactId = id, firstName = first, surname = last, organization = Organization(company, ""),
        phoneNumbers = ArrayList(numbers.map { PhoneNumber(it, 2, "", it) })
    )

    private fun giveContacts(activity: MainActivity) {
        val contacts = listOf(
            contact(1, "Martin", "Hruška", "Stavby Hruška", "+421900333444"),
            contact(2, "Kubko", "", "", "0900555666"),
            contact(3, "Zuzana", "Malá", "", "+421900777888", "+421244556677"),
            contact(4, "Autoservis", "Orech", "", "+421900999000"),
            contact(5, "Marek", "Lipa", "", "+421905101010"),
            contact(6, "Ján", "Kubíček", "Pekáreň", "+421905202020"),
        )
        activity.cachedContacts.addAll(contacts)
        val field = MainActivity::class.java.getDeclaredField("contactsByNumber").apply { isAccessible = true }
        field.set(activity, HashMap(contacts.flatMap { c -> c.phoneNumbers.map { org.fossify.phone.helpers.DialSearch.numberKey(it.value) to c } }.toMap()))
        activity.findViewById<RecentsFragment>(R.id.recents_fragment).contactsChanged()
    }

    @Test
    fun phoneTab() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        giveContacts(activity)
        shoot(activity, "1_phone")

        val list = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recents_list)
        // ten calls from seven people
        assertEquals(7, list.adapter!!.itemCount)
        assertEquals(android.view.View.VISIBLE, list.getChildAt(0).findViewById<android.view.View>(R.id.item_recents_sim).visibility)
        assertEquals("SIM 2", list.getChildAt(0).findViewById<View>(R.id.item_recents_sim).contentDescription)
        assertEquals("2", list.getChildAt(0).findViewById<android.widget.TextView>(R.id.item_recents_sim_id).text.toString())

        val fragment = activity.findViewById<RecentsFragment>(R.id.recents_fragment)
        fragment.setDialNumber("582")
        shoot(activity, "2_t9")
        val results = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.dial_results)
        assertEquals(2, results.adapter!!.itemCount)

        fragment.setDialNumber("0900111")
        settle()
        assertEquals(1, results.adapter!!.itemCount)
        shoot(activity, "3_number")

        assertTrue(fragment.clearDialed())
        settle()
        assertEquals(android.view.View.VISIBLE, list.visibility)

        activity.findViewById<com.google.android.material.tabs.TabLayout>(R.id.main_tabs_holder).getTabAt(2)!!.select()
        settle()
        val contacts = activity.findViewById<org.fossify.phone.fragments.ContactsFragment>(R.id.contacts_fragment)
        contacts.javaClass.getDeclaredMethod("gotContacts", ArrayList::class.java).apply { isAccessible = true }.invoke(contacts, ArrayList(activity.cachedContacts))
        settle()
        // the opening animation does not run in tests, rows would stay invisible
        contacts.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.fragment_list).apply {
            layoutAnimation = null
            views(this).forEach { it.clearAnimation(); it.alpha = 1f }
        }
        shoot(activity, "4_contacts")
        val texts = views(contacts).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        assertTrue(texts.toString(), texts.containsAll(listOf("Kubko", "0900 555 666")))
    }

    private fun touch(view: View, action: Int, x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    /** Swipes the second row, returns the SIM of the call it started. */
    private fun swipe(activity: MainActivity, direction: Int, shot: String?): String? {
        val decor = activity.window.decorView
        val row = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recents_list).getChildAt(1)
        val place = IntArray(2).also { row.getLocationInWindow(it) }
        val y = place[1] + row.height / 2f
        val start = decor.width / 2f
        touch(decor, MotionEvent.ACTION_DOWN, start, y)
        for (step in 1..12) touch(decor, MotionEvent.ACTION_MOVE, start + direction * step * 30f, y)
        if (shot != null) shoot(activity, shot)
        touch(decor, MotionEvent.ACTION_UP, start + direction * 360f, y)
        settle()
        assertEquals(0f, row.translationX)
        assertEquals(1, activity.findViewById<com.google.android.material.tabs.TabLayout>(R.id.main_tabs_holder).selectedTabPosition)
        val call = shadowOf(app as android.app.Application).nextStartedActivity ?: return null
        assertEquals("tel:+421900333444", android.net.Uri.decode(call.dataString))
        return call.getParcelableExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle::class.java)?.id
    }

    @Test
    fun swipesCallFromTheRightSim() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        giveContacts(activity)
        settle()
        while (shadowOf(app as android.app.Application).nextStartedActivity != null) Unit
        assertEquals("sim1", swipe(activity, 1, "6_swipe_right"))
        assertEquals("sim2", swipe(activity, -1, "7_swipe_left"))
    }

    @Test
    fun tapOpensFunctions() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        giveContacts(activity)
        settle()
        activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recents_list).getChildAt(1).performClick()
        settle()
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(sheet.isShowing)
        assertEquals(3, sheet.findViewById<android.view.ViewGroup>(R.id.sheet_buttons).childCount)
        shoot(sheet.window!!.decorView, "8_functions")
    }

    /** Pictures for the page of the app, in English. */
    @Test
    @Config(sdk = [35], qualifiers = "en-rUS-w384dp-h832dp-440dpi")
    fun storeScreens() {
        val icon = androidx.core.content.ContextCompat.getDrawable(app, R.mipmap.ic_launcher) as android.graphics.drawable.AdaptiveIconDrawable
        System.getenv("SHOT_DIR")?.let { dir ->
            val size = 512
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.clipPath(android.graphics.Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), 116f, 116f, android.graphics.Path.Direction.CW) })
            // the layers are half as big again as what is seen of them
            listOf(icon.background, icon.foreground).forEach {
                it.setBounds(-size / 4, -size / 4, size + size / 4, size + size / 4)
                it.draw(canvas)
            }
            File(dir, "store_icon.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        giveContacts(activity)
        shoot(activity, "store_1_calls")
        activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recents_list).getChildAt(1).performClick()
        settle()
        shoot(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "store_4_menu")
        activity.findViewById<RecentsFragment>(R.id.recents_fragment).setDialNumber("582")
        shoot(activity, "store_2_search")
        shoot(Robolectric.buildActivity(LookActivity::class.java).setup().get(), "store_5_look")

        val call = fakeCall(Call.STATE_RINGING, "+421900111222", "sim2", ArrayList())
        CallManager.onCallAdded(call)
        try {
            shoot(Robolectric.buildActivity(CallActivity::class.java).setup().get(), "store_3_call")
        } finally {
            CallManager.onCallRemoved(call)
        }
    }

    private fun views(root: View): List<View> =
        listOf(root) + ((root as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).flatMap { views(group.getChildAt(it)) } }.orEmpty())

    @Test
    fun contactCard() {
        val intent = Intent(app, ContactActivity::class.java).putExtra(ContactActivity.EXTRA_CONTACT_ID, 6L)
        val activity = Robolectric.buildActivity(ContactActivity::class.java, intent).setup().get()
        shoot(activity, "9_contact")
        assertEquals("Ján Kubíček", activity.findViewById<android.widget.TextView>(R.id.contact_name).text.toString())
    }

    @Test
    fun editingWritesOnlyTheChange() {
        val intent = Intent(app, EditContactActivity::class.java).putExtra(EditContactActivity.EXTRA_CONTACT_ID, 6L)
        val activity = Robolectric.buildActivity(EditContactActivity::class.java, intent).setup().get()
        shoot(activity, "10_edit")
        contactsProvider.writes.clear()
        activity.findViewById<View>(R.id.edit_save).performClick()
        settle()
        assertEquals(emptyList<String>(), contactsProvider.writes)

        val again = Robolectric.buildActivity(EditContactActivity::class.java, intent).setup().get()
        settle()
        contactsProvider.writes.clear()
        views(again.window.decorView).filterIsInstance<android.widget.EditText>().first { it.text.toString() == "Kubíček" }.setText("Kubica")
        again.findViewById<View>(R.id.edit_save).performClick()
        settle()
        assertEquals(listOf("update /data/11 [data3=Kubica]"), contactsProvider.writes)
        assertTrue(again.isFinishing)
    }

    private fun openCard(text: String): org.robolectric.android.controller.ActivityController<org.fossify.phone.activities.VcardActivity> {
        val file = File(app.cacheDir, "card.vcf").apply { writeText(text) }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(file), "text/x-vcard").setPackage(app.packageName)
        assertEquals(1, app.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://a/b"), "text/x-vcard").setPackage(app.packageName), 0).size)
        return Robolectric.buildActivity(org.fossify.phone.activities.VcardActivity::class.java, intent).setup().also { settle() }
    }

    @Test
    fun cardIsOpenedAndSaved() {
        val opened = openCard("BEGIN:VCARD\nVERSION:3.0\nN:Jaseň;Peter;;;\nFN:Peter Jaseň\nORG:Pekáreň\nTEL;TYPE=WORK,CELL:+421900111222\nEMAIL;TYPE=WORK:peter@example.com\nEND:VCARD\n").get()
        assertTrue(opened.isFinishing)
        val next = shadowOf(opened).nextStartedActivity
        assertEquals(EditContactActivity::class.java.name, next.component!!.className)
        val activity = Robolectric.buildActivity(EditContactActivity::class.java, next).setup().get()
        settle()
        shoot(activity, "42_card")
        contactsProvider.writes.clear()
        activity.findViewById<View>(R.id.edit_save).performClick()
        settle()
        val writes = contactsProvider.writes
        assertEquals(writes.toString(), 5, writes.size)
        assertTrue(writes.toString(), writes.any { it.contains("data2=Peter") && it.contains("data3=Jaseň") })
        assertTrue(writes.toString(), writes.any { it.contains("data1=+421900111222") })
        assertTrue(writes.toString(), writes.any { it.contains("data1=peter@example.com") })
    }

    @Test
    fun moreCardsAreSavedAfterAQuestion() {
        contactsProvider.writes.clear()
        openCard(listOf("Eva", "Adam").joinToString("") { "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:$it\r\nTEL:0900123456\r\nEND:VCARD\r\n" })
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        // looking for the accounts leaves nothing behind, but nobody is saved before the answer
        assertTrue(contactsProvider.writes.toString(), contactsProvider.writes.none { it.startsWith("insert /data") })
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        val saved = contactsProvider.writes.filter { it.startsWith("insert /data") }
        assertEquals(contactsProvider.writes.toString(), 4, saved.size)
        assertTrue(saved.toString(), saved.any { it.contains("data2=Eva") } && saved.any { it.contains("data2=Adam") })
    }

    @Test
    fun newContactIsSaved() {
        val intent = Intent(app, EditContactActivity::class.java).putExtra(EditContactActivity.EXTRA_NUMBER, "0900123456")
        val activity = Robolectric.buildActivity(EditContactActivity::class.java, intent).setup().get()
        settle()
        contactsProvider.writes.clear()
        views(activity.window.decorView).filterIsInstance<android.widget.EditText>().first().setText("Eva")
        activity.findViewById<View>(R.id.edit_save).performClick()
        settle()
        val writes = contactsProvider.writes
        assertEquals(writes.toString(), 3, writes.size)
        assertTrue(writes[0].startsWith("insert /raw_contacts"))
        assertTrue(writes[1], writes[1].contains("data2=Eva") && writes[1].contains("raw_contact_id=99"))
        assertTrue(writes[2], writes[2].contains("data1=0900123456"))
    }

    @Test
    fun defaultSimIsUsed() {
        app.config.defaultSim = 2
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        activity.findViewById<RecentsFragment>(R.id.recents_fragment).setDialNumber("0900123456")
        settle()
        while (shadowOf(app as android.app.Application).nextStartedActivity != null) Unit
        activity.findViewById<View>(R.id.dial_call).performClick()
        settle()
        val call = shadowOf(app as android.app.Application).nextStartedActivity
        assertEquals("sim2", call.getParcelableExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle::class.java)?.id)
    }

    @Test
    fun skins() {
        listOf(Skin.UHLIE, Skin.HLINA, Skin.PIESOK, Skin.PAPIER).forEach { skin ->
            Skin.apply(app, skin.id)
            val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            settle()
            giveContacts(activity)
            shoot(activity, "12_skin_${skin.name.lowercase()}")
        }
    }

    @Test
    fun fontsAndKeypadSize() {
        val chooser = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        shoot(org.fossify.phone.dialogs.FontSheet(chooser).show().window!!.decorView, "14_fonts")
        listOf(AppFont.BARLOW to 34, AppFont.PLEX to 60, AppFont.LORA to 74, AppFont.SOFIA to 44).forEach { (font, height) ->
            app.config.appFont = font
            app.config.keyHeight = height
            val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            settle()
            giveContacts(activity)
            if (height == 60) activity.findViewById<RecentsFragment>(R.id.recents_fragment).resizeKeypad()
            shoot(activity, "15_font_${font.name.lowercase()}")
            val row = activity.findViewById<android.view.ViewGroup>(R.id.dial_keys).getChildAt(0)
            assertEquals((height * activity.resources.displayMetrics.density).toInt(), row.height)
        }
    }

    @Test
    fun about() {
        val activity = Robolectric.buildActivity(org.fossify.phone.activities.AboutPhoneActivity::class.java).setup().get()
        shoot(activity, "16_about")
        assertTrue(views(activity.window.decorView).filterIsInstance<android.widget.TextView>().none { it.text.contains("Fossify") })
        while (shadowOf(app as android.app.Application).nextStartedActivity != null) Unit
        views(activity.window.decorView).filterIsInstance<android.widget.TextView>().first { it.text == "PayPal" }.let { (it.parent as View).performClick() }
        assertEquals("https://www.paypal.com/paypalme/dvaosem", shadowOf(app as android.app.Application).nextStartedActivity.dataString)
    }

    /** Telecom calls have no public constructor, so the test fills in the fields. */
    private fun fakeCall(state: Int, number: String, sim: String, rejected: ArrayList<Any?>): Call {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val allocate = unsafe.javaClass.getMethod("allocateInstance", Class::class.java)
        val details = allocate.invoke(unsafe, Call.Details::class.java) as Call.Details
        mapOf(
            "mState" to state, "mHandle" to Uri.fromParts("tel", number, null), "mCallDirection" to 0,
            "mAccountHandle" to PhoneAccountHandle(ComponentName(app, "sim"), sim),
            "mCallCapabilities" to Call.Details.CAPABILITY_RESPOND_VIA_TEXT, "mConnectTimeMillis" to System.currentTimeMillis() - 83_000L
        ).forEach { (name, value) -> ReflectionHelpers.setField(details, name, value) }

        val binder = Class.forName("com.android.internal.telecom.IInCallAdapter")
        val proxy = java.lang.reflect.Proxy.newProxyInstance(binder.classLoader, arrayOf(binder)) { _, method, args ->
            if (method.name == "rejectCall") rejected.addAll(args)
            null
        }
        val adapterClass = Class.forName("android.telecom.InCallAdapter")
        val adapter = adapterClass.getDeclaredConstructor(binder).apply { isAccessible = true }.newInstance(proxy)
        val call = allocate.invoke(unsafe, Call::class.java) as Call
        mapOf(
            "mState" to state, "mDetails" to details, "mInCallAdapter" to adapter, "mTelecomCallId" to "1",
            "mCallbackRecords" to java.util.concurrent.CopyOnWriteArrayList<Any>(), "mChildren" to ArrayList<Call>(),
            "mChildrenIds" to ArrayList<String>(), "mConferenceableCalls" to ArrayList<Call>()
        ).forEach { (name, value) -> ReflectionHelpers.setField(call, name, value) }
        return call
    }

    private fun text(activity: android.app.Activity, id: Int) = activity.findViewById<android.widget.TextView>(id).text.toString()

    @Test
    fun incomingCallCanBeDeclinedWithMessage() {
        val rejected = ArrayList<Any?>()
        app.config.setCallNote("+421900111222", "Volal kvôli oprave strechy")
        val call = fakeCall(Call.STATE_RINGING, "+421900111222", "sim2", rejected)
        CallManager.onCallAdded(call)
        try {
            val activity = Robolectric.buildActivity(CallActivity::class.java).setup().get()
            shoot(activity, "17_incoming")
            assertEquals("SIM 2", text(activity, R.id.call_sim))
            assertEquals("Volal kvôli oprave strechy", text(activity, R.id.call_info))
            activity.findViewById<View>(R.id.call_reply).performClick()
            settle()
            val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            shoot(sheet.window!!.decorView, "18_replies")
            views(sheet.window!!.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString() == "Zavolám neskôr." }
                .let { (it.parent as View).performClick() }
            settle()
            assertEquals(listOf<Any?>("1", true, "Zavolám neskôr."), rejected)
        } finally {
            CallManager.onCallRemoved(call)
        }
    }

    @Test
    fun ongoingCall() {
        val call = fakeCall(Call.STATE_ACTIVE, "+421900111222", "sim1", ArrayList())
        CallManager.onCallAdded(call)
        try {
            val activity = Robolectric.buildActivity(CallActivity::class.java).setup().get()
            shoot(activity, "19_call")
            activity.findViewById<View>(R.id.call_dialpad).performClick()
            shoot(activity, "20_call_keypad")
            assertEquals(View.INVISIBLE, activity.findViewById<View>(R.id.ongoing_call_holder).visibility)
            activity.findViewById<View>(R.id.dialpad_close).performClick()
            settle()

            // what a contact with a photo looks like
            val contact = org.fossify.phone.models.CallContact("Ján Kubíček", photo(), "0905 202 020", "", LocalDate.now().toString(), "Rožky objednať deň vopred")
            CallActivity::class.java.getDeclaredField("callContact").apply { isAccessible = true }.set(activity, contact)
            CallActivity::class.java.getDeclaredMethod("updateOtherPersonsInfo", String::class.java).apply { isAccessible = true }.invoke(activity, contact.photoUri)
            assertTrue(text(activity, R.id.call_info).startsWith("Dnes má narodeniny"))
            shoot(activity, "21_call_photo")
        } finally {
            CallManager.onCallRemoved(call)
        }
    }

    /** An invented portrait. */
    private fun photo(): String {
        val bitmap = Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        Canvas(bitmap).apply {
            drawColor(0xFF9DB4B0.toInt())
            drawCircle(360f, 330f, 150f, paint.apply { color = 0xFFE0B99A.toInt() })
            drawCircle(360f, 780f, 300f, paint.apply { color = 0xFF7A5C48.toInt() })
        }
        val file = File(app.cacheDir, "photo.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file).toString()
    }

    @Test
    fun duplicatesAreLinkedAndUndone() {
        val activity = Robolectric.buildActivity(org.fossify.phone.activities.DuplicatesActivity::class.java).setup().get()
        shoot(activity, "22_duplicates")
        val list = activity.findViewById<android.view.ViewGroup>(R.id.duplicates_list)
        assertEquals(1, list.childCount)
        contactsProvider.writes.clear()
        val button = list.findViewById<android.widget.TextView>(R.id.duplicate_merge)
        button.performClick()
        settle()
        assertEquals(listOf("update /aggregation_exceptions [raw_contact_id1=710, raw_contact_id2=720, type=1]"), contactsProvider.writes)
        contactsProvider.writes.clear()
        button.performClick()
        settle()
        assertEquals(listOf("update /aggregation_exceptions [raw_contact_id1=710, raw_contact_id2=720, type=0]"), contactsProvider.writes)
    }

    @Test
    fun numbersAreUnifiedAndUndone() {
        val phone = "data1=+421900"
        shadowOf(app.getSystemService(android.telephony.TelephonyManager::class.java)).setSimCountryIso("sk")
        val intent = Intent(app, org.fossify.phone.activities.CleanupListActivity::class.java)
        val list = Robolectric.buildActivity(org.fossify.phone.activities.CleanupListActivity::class.java, Intent(intent).putExtra("kind", "numbers")).setup().get()
        shoot(list, "29_numbers")
        contactsProvider.writes.clear()
        assertTrue(list.findViewById<android.widget.TextView>(R.id.cleanup_apply).text.contains("2"))
        list.findViewById<View>(R.id.cleanup_apply).performClick()
        settle()
        assertEquals(listOf("update /data/21 [${phone}565656]", "update /data/25 [${phone}565656]", "update /data/23 [${phone}575757]"), contactsProvider.writes)

        shoot(Robolectric.buildActivity(org.fossify.phone.activities.CleanupActivity::class.java).setup().get(), "30_cleanup")
        contactsProvider.writes.clear()
        assertEquals(3, org.fossify.phone.helpers.ContactCleanup(app).undo())
        assertEquals(listOf("update /data/21 [data1=0900 565656]", "update /data/25 [data1=0900 565656]", "update /data/23 [data1=0900/575757]"), contactsProvider.writes)

        val names = Robolectric.buildActivity(org.fossify.phone.activities.CleanupListActivity::class.java, Intent(intent).putExtra("kind", "names")).setup().get()
        shoot(names, "31_names")
        contactsProvider.writes.clear()
        names.findViewById<View>(R.id.cleanup_apply).performClick()
        settle()
        // the one in capitals is not ticked by itself
        assertEquals(listOf("update /data/31 [data2=Peter, data3=Jaseň]"), contactsProvider.writes)
    }

    @Test
    fun wholeBackupComesBack() {
        app.config.appFont = AppFont.LORA
        val backup = org.fossify.phone.helpers.PhoneBackup(app)
        val file = java.io.ByteArrayOutputStream().also { backup.writeAll(it) }.toByteArray()
        app.config.appFont = AppFont.ROBOTO

        val content = backup.read(file.inputStream())!!
        assertEquals(10, content.calls.size)
        assertEquals(4, content.contactCount)
        assertTrue(content.contacts!!.readText().contains("FN:71"))
        assertTrue(org.fossify.phone.helpers.SettingsBackup.isBackup(content.settings!!))
        // all of the calls are still in the phone
        assertEquals(0, backup.restoreCalls(content.calls))
        val older = android.content.ContentValues(content.calls[0]).apply { put(Calls.DATE, "1000") }
        FakeCallLog.writes.clear()
        assertEquals(1, backup.restoreCalls(content.calls + older))
        assertEquals(1, FakeCallLog.writes.size)

        assertEquals(null, backup.read("[]".byteInputStream()))
        assertEquals(null, backup.read("".byteInputStream()))
        assertEquals(1, backup.read("BEGIN:VCARD\r\nFN:Eva\r\nEND:VCARD\r\n".byteInputStream())!!.contactCount)
        // the contacts app gets the file through the provider
        androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.provider", content.contacts!!)
        shoot(section("BACKUP"), "32_backup")
    }

    @Test
    fun contactIsSharedFromTheSheet() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        giveContacts(activity)
        while (shadowOf(app as android.app.Application).nextStartedActivity != null) Unit
        val target = org.fossify.phone.models.ActionTarget.of(contact(6, "Ján", "Kubíček", "Pekáreň", "+421905202020"))
        val sheet = org.fossify.phone.dialogs.ContactActionsSheet(activity, target).show()
        shoot(sheet.window!!.decorView, "33_sheet")
        views(sheet.window!!.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString() == "Zdieľať kontakt" }.let { (it.parent as View).performClick() }
        settle()
        val sent = shadowOf(app as android.app.Application).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("content://com.android.contacts/contacts/as_vcard/key", sent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java).toString())
    }

    @Test
    fun callScreenCanBeEditedWithPreview() {
        val activity = Robolectric.buildActivity(org.fossify.phone.activities.CallLookActivity::class.java).setup().get()
        fun pick(vararg labels: String) = labels.forEach { label ->
            val chip = views(activity.window.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString() == label && it.isClickable }
            chip.performClick()
            settle()
        }
        shoot(activity, "34_call_look")
        pick("Tlačidlami", "Sivá", "Vyššie")
        assertTrue(app.config.disableSwipeToAnswer)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.call_draggable).visibility)
        shoot(activity, "35_call_look_tap")
        pick("Potiahnutím")
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.call_draggable).visibility)
        pick("Počas hovoru", "Bez fotky", "Nie")
        assertTrue(!app.config.callLabels)
        shoot(activity, "36_call_look_ongoing")
        activity.findViewById<View>(R.id.call_look_preview).performClick()
        shoot(activity, "37_call_look_full")
        assertEquals(View.GONE, activity.findViewById<View>(R.id.call_look_scroll).visibility)
    }

    @Test
    fun groupIsFilledByCompany() {
        val people = listOf(
            contact(1, "Ján", "Malý", "Alfa Beta", "+421900000001"), contact(2, "Eva", "Malá", "Gama, a.s.", "+421900000002"),
            contact(3, "Peter", "Gama", "", "+421900000003"), contact(4, "Iva", "Biela", "Pekáreň", "+421900000004")
        )
        val ids = people.map { it.contactId }
        val change = org.fossify.phone.helpers.GroupChange.byCompany("gama", people, setOf(ids[0], ids[1]))
        assertEquals(setOf(ids[2]), change.added)
        assertEquals(setOf(ids[0]), change.removed)
        assertEquals(setOf(ids[0], ids[3]), org.fossify.phone.helpers.GroupChange.byCompany("Alfa, pekaren", people, emptySet()).added)
        assertTrue(org.fossify.phone.helpers.GroupChange.byCompany(" , ", people, emptySet()).matching.isEmpty())
    }

    @Test
    fun lastCallsAreThereBeforeAnythingIsLoaded() {
        val call = org.fossify.phone.models.RecentCall(1, "0900111222", "Ján Malý", "", 1000L, 5, 2, 2, Color.RED, "0900111222", "Mobil", false)
        val snapshot = org.fossify.phone.helpers.RecentsSnapshot(app)
        val seen = org.fossify.phone.models.RowContact("Ján Malý", "Gama", null)
        snapshot.write(
            listOf(
                org.fossify.phone.helpers.RecentsSnapshot.Row(call.copy(groupedCalls = MutableList(7) { call }), seen),
                org.fossify.phone.helpers.RecentsSnapshot.Row(call.copy(id = 2), null)
            )
        )
        assertEquals(listOf(seen, null), snapshot.read().map { it.contact })
        val read = snapshot.read().map { it.call }
        assertEquals(listOf(7, null), read.map { it.groupedCalls?.size })
        assertEquals(call, read[0].copy(groupedCalls = null))

        // only the views are made, the call log has not been read yet
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val fragment = android.view.LayoutInflater.from(controller.get()).inflate(R.layout.fragment_recents, null) as RecentsFragment
        fragment.setupFragment(controller.get())
        val list = fragment.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recents_list)
        assertEquals(2, list.adapter!!.itemCount)
        // selecting the tab asks for an empty search, the list has to stay
        fragment.onSearchQueryChanged("")
        settle()
        assertEquals(View.VISIBLE, list.visibility)
        assertEquals(View.GONE, fragment.findViewById<View>(R.id.recents_placeholder).visibility)
        java.io.File(app.noBackupFilesDir, "recents").writeText("broken")
        assertEquals(emptyList<Any>(), snapshot.read())
    }

    @Test
    fun tapsVibrate() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        val ticks = ReflectionHelpers.getStaticField<MutableList<Any>>(org.robolectric.shadows.ShadowVibrator::class.java, "vibrationEffectSegments")
        fun tap(moveBy: Float = 0f): Int {
            ticks.clear()
            val place = android.graphics.Rect().also { activity.findViewById<View>(R.id.main_tabs_holder).getGlobalVisibleRect(it) }
            val x = place.right - 60f
            val y = place.exactCenterY()
            val start = android.os.SystemClock.uptimeMillis() + 5
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            fun send(action: Int, dy: Float) = activity.dispatchTouchEvent(android.view.MotionEvent.obtain(start, start + 20, action, x, y + dy, 0))
            send(android.view.MotionEvent.ACTION_DOWN, 0f)
            if (moveBy != 0f) send(android.view.MotionEvent.ACTION_MOVE, moveBy)
            send(android.view.MotionEvent.ACTION_UP, moveBy)
            return ticks.size
        }
        assertEquals(1, tap())
        assertEquals(0, tap(moveBy = 200f))
        app.config.dialpadVibration = false
        assertEquals(0, tap())
    }

    @Test
    fun remindsOfACall() {
        val manager = app.getSystemService(android.app.NotificationManager::class.java)
        val alarms = shadowOf(app.getSystemService(android.app.AlarmManager::class.java))
        val reminders = org.fossify.phone.helpers.Reminders(app)
        val time = System.currentTimeMillis() + 3_600_000L
        reminders.set("+421900555666", "Kubko", time)
        // the other form of the same number replaces it
        reminders.set("0900555666", "Kubko", time)
        reminders.set("+421900111222", "Martin Hruška", time + 1000)
        assertEquals(2, reminders.all().size)
        assertEquals(setOf(time, time + 1000), alarms.scheduledAlarms.map { it.triggerAtMs }.toSet())
        shoot(section("CALLS"), "5_settings_calls")

        reminders.fire("0900555666")
        val shown = manager.activeNotifications.single().notification
        assertEquals("Zavolať: Kubko", shown.extras.getString("android.title"))
        assertEquals(listOf("Zavolať", "O hodinu"), shown.actions.map { it.title.toString() })
        assertEquals(1, reminders.all().size)

        // a call that began before the reminder was made does not count
        reminders.spoken("0900111222", System.currentTimeMillis() - 60_000)
        assertEquals(1, reminders.all().size)
        reminders.spoken("0900111222", System.currentTimeMillis() + 60_000)
        assertEquals(0, reminders.all().size)
        manager.cancelAll()

        val sheet = Robolectric.buildActivity(
            org.fossify.phone.activities.NumberSheetActivity::class.java,
            org.fossify.phone.activities.NumberSheetActivity.getIntent(app, "+421900111222", "remind").putExtra("name", "Martin Hruška")
        ).setup().get()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        shoot(dialog.window!!.decorView, "40_remind")
        views(dialog.window!!.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString() == "O hodinu" }.let { (it.parent as View).performClick() }
        settle()
        assertTrue(reminders.of("0900111222") != null)
        assertTrue(sheet.isFinishing)
        reminders.cancel("0900111222")
    }

    @Test
    fun strangersAreOfferedOnce() {
        val sheet = org.fossify.phone.activities.NumberSheetActivity
        assertTrue(sheet.shouldOffer(app, "+421911000012"))
        assertTrue(!sheet.shouldOffer(app, "0911000012"))
        assertTrue(!sheet.shouldOffer(app, "112"))
        app.config.offerUnknownNumbers = false
        assertTrue(!sheet.shouldOffer(app, "+421911000013"))

        val activity = Robolectric.buildActivity(sheet::class.java.enclosingClass as Class<android.app.Activity>, sheet.getIntent(app, "+421911000012")).setup().get()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        shoot(dialog.window!!.decorView, "41_stranger")
        dialog.dismiss()
        settle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun missedCallsAreOurs() {
        val action = Intent(TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION).setPackage(app.packageName)
        // the phone asks exactly this before it lets another app show them
        assertEquals(1, app.packageManager.queryBroadcastReceivers(action, 0).size)

        val manager = app.getSystemService(android.app.NotificationManager::class.java)
        val missed = org.fossify.phone.helpers.MissedCalls(app)
        FakeCallLog.missed = listOf("+421900555666" to 30_000L, "0900555666" to 60_000L, "+421900111222" to 90_000L)
        try {
            missed.update(isExpected = true)
            val shown = manager.activeNotifications.filter { it.id == org.fossify.phone.helpers.MissedCalls.ID }.map { it.notification }
            val people = shown.filter { it.flags and android.app.Notification.FLAG_GROUP_SUMMARY == 0 }
            assertEquals(setOf("Zmeškané hovory: 2", "Zmeškaný hovor"), people.map { it.extras.getString("android.text") }.toSet())
            assertEquals(3, shown.size)
            assertEquals(listOf("Zavolať späť", "Správa", "Pripomenúť"), people.first().actions.map { it.title.toString() })
            val open = shadowOf(people.first().contentIntent).savedIntent
            assertEquals(MainActivity::class.java.name, open.component!!.className)

            missed.seen()
            assertEquals(0, manager.activeNotifications.size)
            missed.update(isExpected = false)
            assertEquals(0, manager.activeNotifications.size)
        } finally {
            FakeCallLog.missed = emptyList()
        }
    }

    @Test
    fun startDoesNotBlink() {
        // the first start leaves behind what the second one shows at once
        val first = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle()
        first.pause().stop().destroy()
        assertTrue(org.fossify.phone.helpers.RecentsSnapshot(app).read().isNotEmpty())

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val looks = LinkedHashSet<String>()
        fun look() {
            val list = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recents_list) ?: return
            if (list.childCount == 0 && list.visibility == View.VISIBLE && looks.isEmpty()) return
            looks += list.visibility.toString() + activity.findViewById<View>(R.id.recents_placeholder).visibility +
                views(list).filter { it.isShown }.filterIsInstance<android.widget.TextView>().joinToString("|") { it.text } + "|" + list.getChildAt(0)?.height
        }
        repeat(150) {
            look()
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS)
        }
        look()
        assertEquals(looks.joinToString("\n"), 1, looks.size)
        assertTrue(activity.areContactsLoaded)
    }

    @Test
    fun newContactAppearsWhileTheAppIsOpen() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        activity.findViewById<com.google.android.material.tabs.TabLayout>(R.id.main_tabs_holder).getTabAt(2)!!.select()
        settle()
        fun isShown() = views(activity.findViewById(R.id.contacts_fragment)).filterIsInstance<android.widget.TextView>().any { it.text.toString() == "Nová Známa" }
        assertFalse(isShown())

        val menu = activity.findViewById<org.fossify.commons.views.MySearchMenu>(R.id.main_menu).requireToolbar().menu
        assertTrue(menu.findItem(R.id.sync_contacts).isVisible)
        assertTrue(menu.performIdentifierAction(R.id.sync_contacts, 0))
        assertEquals(activity.getString(R.string.sync_contacts_started), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(1, ShadowContentResolver.getStatus(null, "com.android.contacts").syncRequests)

        contactsProvider.hasNewcomer = true
        app.contentResolver.notifyChange(android.provider.ContactsContract.AUTHORITY_URI, null)
        repeat(3) { settle() }
        shoot(activity, "41_new_contact")
        assertTrue(isShown())
    }

    @Test
    fun contactsAreLoadedOnceForAll() {
        val loaded = java.util.Collections.synchronizedList(ArrayList<List<org.fossify.commons.models.contacts.Contact>>())
        repeat(4) { org.fossify.phone.helpers.LoadedContacts.get(app) { loaded += it } }
        val end = System.currentTimeMillis() + 10_000
        while (loaded.size < 4 && System.currentTimeMillis() < end) { settle(); Thread.sleep(20) }
        assertEquals(4, loaded.size)
        // nobody can change the list of another
        assertTrue(loaded[0] !== loaded[1])
    }

    @Test
    fun keypadGridAndWebSearch() {
        app.config.keyGrid = true
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        giveContacts(activity)
        shoot(activity, "38_grid")
        val recents = activity.findViewById<RecentsFragment>(R.id.recents_fragment)
        recents.resizeKeypad()
        shoot(activity, "39_grid_resize")
        activity.findViewById<View>(R.id.dial_grid).performClick()
        assertTrue(!app.config.keyGrid)

        while (shadowOf(app as android.app.Application).nextStartedActivity != null) Unit
        shadowOf(app.getSystemService(android.telephony.TelephonyManager::class.java)).setSimCountryIso("sk")
        val target = org.fossify.phone.models.ActionTarget("+421 911 000 012", "+421 911 000 012", null, "")
        val sheet = org.fossify.phone.dialogs.ContactActionsSheet(activity, target).show()
        views(sheet.window!!.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString() == "Vyhľadať na webe" }.let { (it.parent as View).performClick() }
        settle()
        val query = shadowOf(app as android.app.Application).nextStartedActivity.data!!.getQueryParameter("q")
        assertEquals("\"0911000012\" OR \"+421911000012\"", query)
    }

    @Test
    fun groups() {
        val groups = org.fossify.phone.helpers.ContactGroups(app)
        val family = groups.load().single()
        assertEquals("Rodina", family.title)
        assertEquals(setOf(6), family.contactIds)
        contactsProvider.writes.clear()
        // contact 6 is already in
        groups.add("Rodina", listOf(6))
        assertEquals(emptyList<String>(), contactsProvider.writes)
        groups.add("Práca", listOf(6))
        assertTrue(contactsProvider.writes.toString(), contactsProvider.writes[0].startsWith("insert /groups") && contactsProvider.writes[0].contains("title=Práca"))
        assertTrue(contactsProvider.writes[1], contactsProvider.writes[1].startsWith("insert /data [data1=99, mimetype=vnd.android.cursor.item/group_membership, raw_contact_id=60"))

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        activity.findViewById<com.google.android.material.tabs.TabLayout>(R.id.main_tabs_holder).getTabAt(2)!!.select()
        shoot(activity, "23_groups")
        assertEquals(2, activity.findViewById<android.view.ViewGroup>(R.id.groups_chips).childCount)
    }

    @Test
    fun sharesTheApkLink() {
        val activity = section("APP")
        settle()
        while (shadowOf(app as android.app.Application).nextStartedActivity != null) Unit
        shoot(activity, "24_settings_app")
        activity.findViewById<View>(R.id.settings_share_app_holder).performClick()
        val chooser = shadowOf(app as android.app.Application).nextStartedActivity
        val sent = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertTrue(sent.getStringExtra(Intent.EXTRA_TEXT)!!.endsWith("https://github.com/dvaosem/phone28/releases/latest/download/phone28.apk"))
    }

    @Test
    fun menuButtonOpensSettingsAndKeypadSizeComesBack() {
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle()
        while (shadowOf(app as android.app.Application).nextStartedActivity != null) Unit
        main.get().findViewById<View>(R.id.dial_menu).performClick()
        assertEquals(SettingsActivity::class.java.name, shadowOf(app as android.app.Application).nextStartedActivity.component!!.className)

        val settings = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        shoot(settings, "25_settings_top")
        (settings.findViewById<android.view.ViewGroup>(R.id.settings_hub)).getChildAt(0).performClick()
        assertEquals(LookActivity::class.java.name, shadowOf(app as android.app.Application).nextStartedActivity.component!!.className)

        val look = Robolectric.buildActivity(LookActivity::class.java).setup().get()
        shoot(look, "11_look")
        look.findViewById<androidx.core.widget.NestedScrollView>(R.id.look_scroll).scrollTo(0, 5000)
        shoot(look, "11_look_end")
        // text in the colour of the background is refused, a readable one makes the look a custom one
        val apply = LookActivity::class.java.getDeclaredMethod("applyColor", Int::class.java, kotlin.jvm.functions.Function1::class.java).apply { isAccessible = true }
        val save: (Int) -> Unit = { app.config.textColor = it }
        apply.invoke(look, Skin.GRAFIT.background, save)
        assertEquals(Skin.GRAFIT.text, app.config.textColor)
        assertEquals(Skin.GRAFIT.id, app.config.skin)
        apply.invoke(look, Color.WHITE, save)
        assertEquals(Skin.CUSTOM, app.config.skin)
        Skin.apply(app, Skin.GRAFIT.id)
        views(look.findViewById(R.id.look_keypad)).first { it.isClickable }.performClick()
        main.newIntent(shadowOf(app as android.app.Application).nextStartedActivity)
        giveContacts(main.get())
        shoot(main.get(), "26_resize")
        assertTrue(main.get().findViewById<RecentsFragment>(R.id.recents_fragment).clearDialed())
    }

    @Test
    fun updateBar() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        giveContacts(activity)
        activity.updateBar.show(org.fossify.phone.helpers.AppUpdate(99, "", 0, ""))
        shoot(activity, "13_update")
        activity.findViewById<View>(R.id.update_close).performClick()
        assertEquals(99, app.config.skippedUpdate)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.update_bar).visibility)
    }

    @Test
    fun dialIntentFillsNumber() {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:0900123456"))
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        settle()
        assertEquals("0900123456", activity.findViewById<android.widget.EditText>(R.id.dial_input).text.toString())
    }

    private fun section(name: String) =
        Robolectric.buildActivity(SettingsActivity::class.java, Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_SECTION, name)).setup().get()

    @Test
    fun settings() {
        shoot(section("GENERAL"), "5_settings_general")
        shoot(section("CALLS"), "5_settings_calls")
        shoot(section("GESTURES"), "5_settings_gestures")
    }

    @Test
    fun deletedCallsComeBack() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        FakeCallLog.writes.clear()
        activity.deleteCalls(listOf(1, 2))
        shoot(activity, "27_undo")
        assertEquals(listOf("delete 1,2"), FakeCallLog.writes)
        FakeCallLog.writes.clear()
        views(activity.window.decorView).filterIsInstance<android.widget.Button>().first { it.text.toString().equals("Vrátiť späť", true) }.performClick()
        settle()
        assertEquals(listOf("insert +421900111222 2 sim2", "insert +421900333444 5 sim1"), FakeCallLog.writes)
    }

    @Test
    fun callNotification() {
        val call = fakeCall(Call.STATE_RINGING, "+421900111222", "sim2", ArrayList())
        CallManager.onCallAdded(call)
        try {
            org.fossify.phone.helpers.CallNotificationManager(app).setupNotification()
            settle()
            val notification = shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).allNotifications.single()
            val density = app.resources.displayMetrics.density
            // what a Samsung leaves for the content beside its own icon and arrow
            fun show(views: android.widget.RemoteViews, widthDp: Int, name: String): View {
                val view = views.apply(app, android.widget.FrameLayout(app))
                view.setBackgroundColor(Color.WHITE)
                view.findViewById<android.widget.TextView>(R.id.notification_caller_name).text = name
                repeat(2) {
                    view.measure(
                        View.MeasureSpec.makeMeasureSpec((widthDp * density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                    )
                    view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                }
                return view
            }
            listOf("Martin Vzor", "Michaela Najdlhšiaová", "+421 900 111 222", "Zuzana Dlhomenná-Priezvisková").forEachIndexed { index, name ->
                val compact = show(notification.headsUpContentView, 222, name)
                shoot(compact, "28_notification_$index")
                val layout = compact.findViewById<android.widget.TextView>(R.id.notification_caller_name).layout
                assertEquals(name, 0, (0 until layout.lineCount).sumOf { layout.getEllipsisCount(it) })
                assertEquals(name, name.length, layout.getLineEnd(layout.lineCount - 1))
            }
            val big = show(notification.bigContentView, 247, "Michaela Najdlhšiaová")
            shoot(big, "28_notification_big")
            assertEquals("SIM 2", big.findViewById<android.widget.TextView>(R.id.notification_sim).text.toString())
            assertEquals(View.VISIBLE, big.findViewById<View>(R.id.notification_reply).visibility)
            assertEquals("+421 900 111 222", notification.extras.getString(android.app.Notification.EXTRA_TITLE))
        } finally {
            CallManager.onCallRemoved(call)
        }
    }
}
