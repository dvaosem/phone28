package org.fossify.phone.dialogs

import org.fossify.phone.helpers.LoadedContacts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.PERMISSION_WRITE_CONTACTS
import org.fossify.phone.R
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.helpers.ContactGroup
import org.fossify.phone.helpers.ContactGroups

/** Which groups the contacts belong to. */
class GroupsSheet(private val activity: SimpleActivity, private val contactIds: List<Int>, private val onChange: () -> Unit) {
    fun show() {
        activity.handlePermission(PERMISSION_WRITE_CONTACTS) { granted ->
            if (!granted) return@handlePermission
            activity.lifecycleScope.launch {
                val groups = withContext(Dispatchers.IO) { runCatching { ContactGroups(activity).load() }.getOrDefault(emptyList()) }
                show(groups)
            }
        }
    }

    private fun show(groups: List<ContactGroup>) {
        val sheet = ListSheet(activity, activity.getString(R.string.groups))
        groups.forEach { group ->
            sheet.check(group.title, group.contactIds.containsAll(contactIds)) { isIn ->
                write { if (isIn) add(group.title, contactIds) else remove(group, contactIds) }
            }
        }
        sheet.row(R.drawable.ic_line_plus, activity.getString(R.string.new_group)) {
            TextDialog(activity, activity.getString(R.string.new_group)) { title ->
                if (title.isNotEmpty()) write { add(title, contactIds) }
            }
        }
        sheet.show()
    }

    private fun write(work: ContactGroups.() -> Unit) = activity.changeGroups(work, onChange)
}

fun SimpleActivity.changeGroups(work: ContactGroups.() -> Unit, onDone: () -> Unit) {
    handlePermission(PERMISSION_WRITE_CONTACTS) { granted ->
        if (!granted) return@handlePermission
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { ContactGroups(this@changeGroups).work() } }.onFailure { showErrorToast(it.toString()) }
            LoadedContacts.invalidate()
            onDone()
        }
    }
}
