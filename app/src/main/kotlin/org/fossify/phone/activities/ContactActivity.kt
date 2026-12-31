package org.fossify.phone.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.text.format.DateUtils
import android.view.Gravity
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.PopupMenu
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.getPhoneNumberTypeText
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.PERMISSION_WRITE_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.phone.R
import org.fossify.phone.databinding.ActivityContactBinding
import org.fossify.phone.databinding.SheetActionButtonBinding
import org.fossify.phone.databinding.SheetActionRowBinding
import org.fossify.phone.dialogs.GroupsSheet
import org.fossify.phone.dialogs.ShowGroupedCallsDialog
import org.fossify.phone.dialogs.TextDialog
import org.fossify.phone.extensions.areMultipleSIMsAvailable
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.getAvailableSIMCardLabels
import org.fossify.phone.extensions.getCallColor
import org.fossify.phone.extensions.getDayAndTime
import org.fossify.phone.extensions.hasWhatsApp
import org.fossify.phone.extensions.openSystemContact
import org.fossify.phone.extensions.runQuickAction
import org.fossify.phone.extensions.shareContact
import org.fossify.phone.helpers.ContactDates
import org.fossify.phone.helpers.ContactGroups
import org.fossify.phone.helpers.ContactRow
import org.fossify.phone.helpers.ContactStore
import org.fossify.phone.helpers.DialSearch
import org.fossify.phone.helpers.RecentsHelper
import org.fossify.phone.helpers.StoredContact
import org.fossify.phone.models.ActionTarget
import org.fossify.phone.models.QuickAction
import org.fossify.phone.models.RecentCall

/** Contact card. */
class ContactActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityContactBinding::inflate)
    private val store by lazy { ContactStore(this) }
    private var contact: StoredContact? = null
    private var calls = listOf<RecentCall>()
    private var groups = listOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.contactBar), padBottomSystem = listOf(binding.contactScroll))
        binding.contactBack.setOnClickListener { finish() }
        binding.contactStar.setOnClickListener { toggleStar() }
        binding.contactEdit.setOnClickListener { edit() }
        binding.contactMore.setOnClickListener { showMenu() }
    }

    override fun onResume() {
        super.onResume()
        binding.root.setBackgroundColor(getProperBackgroundColor())
        load()
    }

    private fun load() {
        val id = intent.getLongExtra(EXTRA_CONTACT_ID, 0)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { store.load(id) }.getOrNull() }
            if (loaded == null) {
                finish()
                return@launch
            }
            groups = withContext(Dispatchers.IO) { runCatching { ContactGroups(this@ContactActivity).load() }.getOrDefault(emptyList()) }
                .filter { id.toInt() in it.contactIds }.map { it.title }
            contact = loaded
            show(loaded)
            loadCalls(loaded)
        }
    }

    private fun loadCalls(contact: StoredContact) {
        val keys = contact.rowsOf(ContactRow.PHONE).map { DialSearch.numberKey(it[Phone.NUMBER]) }.toSet()
        if (keys.isEmpty()) return
        RecentsHelper(this).getRecentCalls(queryLimit = Int.MAX_VALUE) { all ->
            val own = all.filter { DialSearch.numberKey(it.phoneNumber) in keys }
            runOnUiThread {
                if (isDestroyed || own == calls) return@runOnUiThread
                calls = own
                show(contact)
            }
        }
    }

    private fun show(contact: StoredContact) {
        val textColor = getProperTextColor()
        val softColor = textColor.adjustAlpha(0.65f)
        binding.apply {
            arrayOf(contactBack, contactEdit, contactMore).forEach { it.setColorFilter(textColor) }
            contactStar.setImageResource(if (contact.isStarred) R.drawable.ic_line_star_filled else R.drawable.ic_line_star)
            contactStar.setColorFilter(if (contact.isStarred) getProperPrimaryColor() else textColor)
            SimpleContactsHelper(this@ContactActivity).loadContactImage(contact.photoUri, contactImage, contact.name)
            contactName.text = contact.name
            contactName.setTextColor(textColor)

            val company = contact.rowsOf(ContactRow.COMPANY).firstOrNull()
            contactCompany.text = listOfNotNull(company?.get(Organization.COMPANY), company?.get(Organization.TITLE))
                .filter { it.isNotBlank() && it != contact.name }.joinToString("  ·  ")
            contactCompany.setTextColor(softColor)
            contactCompany.beVisibleIf(contactCompany.text.isNotEmpty())
        }
        showButtons(contact)
        showRows(contact)
    }

    private fun targetOf(contact: StoredContact, number: String) = ActionTarget(contact.name, number, null, contact.photoUri)

    private fun showButtons(contact: StoredContact) {
        binding.contactButtons.removeAllViews()
        val phones = contact.rowsOf(ContactRow.PHONE)
        // with more numbers the buttons belong to the first one, the others have their own icons below
        val number = phones.firstOrNull()?.get(Phone.NUMBER) ?: return
        if (areMultipleSIMsAvailable()) {
            getAvailableSIMCardLabels().sortedBy { it.id }.take(2).forEachIndexed { index, sim ->
                addButton(R.drawable.ic_line_phone, "SIM ${index + 1}", sim.color) {
                    runQuickAction(if (index == 0) QuickAction.CALL_SIM_1 else QuickAction.CALL_SIM_2, targetOf(contact, number))
                }
            }
        } else {
            addButton(R.drawable.ic_line_phone, getString(R.string.action_call), getCallColor()) { runQuickAction(QuickAction.CALL, targetOf(contact, number)) }
        }
        addButton(R.drawable.ic_line_sms, "SMS", getProperTextColor()) { runQuickAction(QuickAction.SMS, targetOf(contact, number)) }
        if (hasWhatsApp()) {
            addButton(R.drawable.ic_line_chat, "WhatsApp", getProperTextColor()) { runQuickAction(QuickAction.WHATSAPP, targetOf(contact, number)) }
        }
    }

    private fun addButton(@DrawableRes icon: Int, label: String, color: Int, onClick: () -> Unit) {
        SheetActionButtonBinding.inflate(layoutInflater, binding.contactButtons, true).apply {
            buttonIcon.setImageResource(icon)
            buttonIcon.setColorFilter(color)
            buttonLabel.text = label
            buttonLabel.setTextColor(getProperTextColor())
            root.setOnClickListener { onClick() }
        }
    }

    private fun showRows(contact: StoredContact) {
        binding.contactRows.removeAllViews()
        contact.rowsOf(ContactRow.PHONE).forEach { row ->
            val number = row[Phone.NUMBER]
            addRow(R.drawable.ic_line_phone, number.formatPhoneNumber(), typeText(row), onLongClick = { copyToClipboard(number) }) {
                runQuickAction(QuickAction.CALL, targetOf(contact, number))
            }
        }
        contact.rowsOf(ContactRow.EMAIL).forEach { row ->
            addRow(R.drawable.ic_line_mail, row[Email.ADDRESS], onLongClick = { copyToClipboard(row[Email.ADDRESS]) }) {
                launchActivityIntent(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", row[Email.ADDRESS], null)))
            }
        }
        contact.rowsOf(ContactRow.ADDRESS).forEach { row ->
            val address = row[StructuredPostal.FORMATTED_ADDRESS]
            addRow(R.drawable.ic_line_pin, address.replace('\n', ' ')) {
                launchActivityIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(address)}")))
            }
        }
        contact.rowsOf(ContactRow.EVENT).firstOrNull { it[Event.TYPE] == Event.TYPE_BIRTHDAY.toString() }?.let { row ->
            addRow(R.drawable.ic_line_cake, ContactDates.format(row[Event.START_DATE]), getString(R.string.field_birthday))
        }
        contact.rowsOf(ContactRow.NOTE).forEach { row -> addRow(R.drawable.ic_line_note, row[Note.NOTE], isLong = true) }

        contact.rowsOf(ContactRow.PHONE).firstOrNull()?.get(Phone.NUMBER)?.let { number ->
            val note = config.getCallNote(number)
            addRow(R.drawable.ic_line_edit, note.ifEmpty { getString(R.string.call_note) }, isLong = true) {
                TextDialog(this, getString(R.string.call_note), note, getString(R.string.call_note_hint), true) {
                    config.setCallNote(number, it)
                    showRows(contact)
                }
            }
        }
        addRow(R.drawable.ic_line_group, groups.joinToString(", ").ifEmpty { getString(R.string.groups) }) {
            GroupsSheet(this, listOf(contact.contactId.toInt())) { load() }.show()
        }

        calls.take(CALLS_SHOWN).forEach { call ->
            val duration = if (call.duration > 0) DateUtils.formatElapsedTime(call.duration.toLong()).removePrefix("0") else ""
            addRow(R.drawable.ic_line_history, getDayAndTime(call.startTS), duration) { ShowGroupedCallsDialog(this, calls) }
        }
        if (calls.size > CALLS_SHOWN) {
            addRow(R.drawable.ic_line_more, getString(R.string.show_all_calls), calls.size.toString()) { ShowGroupedCallsDialog(this, calls) }
        }
    }

    private fun typeText(row: ContactRow) = getPhoneNumberTypeText(row[Phone.TYPE].toIntOrNull() ?: Phone.TYPE_MOBILE, row[Phone.LABEL])

    private fun addRow(
        @DrawableRes icon: Int,
        label: String,
        value: String = "",
        isLong: Boolean = false,
        onLongClick: (() -> Unit)? = null,
        onClick: (() -> Unit)? = null,
    ) {
        SheetActionRowBinding.inflate(layoutInflater, binding.contactRows, true).apply {
            rowIcon.setImageResource(icon)
            rowIcon.setColorFilter(getProperTextColor().adjustAlpha(0.65f))
            rowLabel.text = label
            rowLabel.maxLines = if (isLong) Int.MAX_VALUE else 2
            rowLabel.setTextColor(getProperTextColor())
            rowValue.text = value
            rowValue.setTextColor(getProperTextColor().adjustAlpha(0.65f))
            root.isClickable = onClick != null
            if (onClick != null) root.setOnClickListener { onClick() }
            if (onLongClick != null) root.setOnLongClickListener {
                onLongClick()
                true
            }
        }
    }

    private fun toggleStar() {
        val contact = contact ?: return
        withWritePermission { store.setStarred(contact.contactId, !contact.isStarred) }
    }

    private fun withWritePermission(work: () -> Unit) {
        handlePermission(PERMISSION_WRITE_CONTACTS) { granted ->
            if (!granted) return@handlePermission
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { runCatching(work) }.onFailure { showErrorToast(it.toString()) }
                load()
            }
        }
    }

    private fun edit() {
        val contact = contact ?: return
        if (contact.editableRawId == null) {
            toast(R.string.contact_not_editable)
            openSystemContact(contact.lookupUri)
        } else {
            startActivity(Intent(this, EditContactActivity::class.java).putExtra(EditContactActivity.EXTRA_CONTACT_ID, contact.contactId))
        }
    }

    private fun showMenu() {
        val contact = contact ?: return
        PopupMenu(this, binding.contactMore, Gravity.END).apply {
            menu.add(0, MENU_SHARE, 0, R.string.share)
            menu.add(0, MENU_SYSTEM, 1, R.string.open_in_system)
            menu.add(0, MENU_DELETE, 2, R.string.delete)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    MENU_SHARE -> shareContact(contact.contactId, contact.name)
                    MENU_SYSTEM -> openSystemContact(contact.lookupUri)
                    MENU_DELETE -> askDelete(contact)
                }
                true
            }
            show()
        }
    }

    private fun askDelete(contact: StoredContact) {
        ConfirmationDialog(this, getString(R.string.delete_contact_question, contact.name)) {
            withWritePermission { store.delete(contact) }
        }
    }

    companion object {
        const val EXTRA_CONTACT_ID = "contact_id"
        private const val CALLS_SHOWN = 4
        private const val MENU_SHARE = 1
        private const val MENU_SYSTEM = 2
        private const val MENU_DELETE = 3
    }
}
