package org.fossify.phone.activities

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.text.InputType
import android.view.Gravity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getPhoneNumberTypeText
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.PERMISSION_WRITE_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.contacts.ContactSource
import org.fossify.phone.R
import org.fossify.phone.databinding.ActivityEditContactBinding
import org.fossify.phone.databinding.ItemEditFieldBinding
import org.fossify.phone.databinding.SheetActionRowBinding
import org.fossify.phone.extensions.config
import org.fossify.phone.helpers.ContactDates
import org.fossify.phone.helpers.ContactRow
import org.fossify.phone.helpers.ContactStore
import org.fossify.phone.helpers.getContactChanges
import java.time.LocalDate

/** Creates a contact or edits the part of it that belongs to an editable account. */
class EditContactActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityEditContactBinding::inflate)
    private val store by lazy { ContactStore(this) }

    private var rawId: Long? = null
    private var before = listOf<ContactRow>()
    /** What the inputs start with: the stored contact or a card from a file, of which nothing is stored yet. */
    private var shown = listOf<ContactRow>()
    private var isReady = false
    private var isSaving = false

    /** Turns the inputs back into rows. */
    private val collectors = ArrayList<() -> ContactRow?>()

    private var accounts = listOf<ContactSource>()
    private var account: ContactSource? = null

    private var name = ""
    private var photoUri = ""
    private var newPhoto: Uri? = null
    private var isPhotoRemoved = false

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            newPhoto = uri
            isPhotoRemoved = false
            showPhoto()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.editBar), padBottomImeAndSystem = listOf(binding.editScroll))
        val textColor = getProperTextColor()
        val contactId = intent.getLongExtra(EXTRA_CONTACT_ID, 0)
        binding.apply {
            root.setBackgroundColor(getProperBackgroundColor())
            editTitle.setText(if (contactId == 0L) R.string.create_new_contact else R.string.edit_contact)
            editTitle.setTextColor(textColor)
            editClose.setColorFilter(textColor)
            editSave.setColorFilter(getProperPrimaryColor())
            editClose.setOnClickListener { close() }
            editSave.setOnClickListener { save() }
            editImage.setOnClickListener { changePhoto() }
        }

        lifecycleScope.launch {
            val stored = withContext(Dispatchers.IO) {
                runCatching {
                    if (contactId == 0L) {
                        accounts = store.getAccounts()
                        null
                    } else {
                        store.load(contactId)?.also { contact -> contact.editableRawId?.let { before = store.loadEditableRows(it) } }
                    }
                }.onFailure { runOnUiThread { showErrorToast(it.toString()) } }.getOrNull()
            }

            if (contactId != 0L && stored?.editableRawId == null) {
                toast(R.string.contact_not_editable)
                finish()
                return@launch
            }

            rawId = stored?.editableRawId
            name = stored?.name.orEmpty()
            photoUri = stored?.photoUri.orEmpty()
            account = store.pickAccount(accounts)
            shown = if (rawId == null) getCard() else before
            if (rawId == null) newPhoto = intent.getStringExtra(EXTRA_PHOTO)?.let(Uri::parse)
            showPhoto()
            showFields()
            isReady = true
        }
    }

    @Suppress("UNCHECKED_CAST", "DEPRECATION")
    private fun getCard() = (intent.getSerializableExtra(EXTRA_CARD) as? List<HashMap<String, String>>).orEmpty().mapNotNull { values ->
        val mimeType = values[KEY_MIME_TYPE]?.takeIf { it in ContactRow.columns } ?: return@mapNotNull null
        ContactRow(null, mimeType, values - KEY_MIME_TYPE)
    }

    override fun onBackPressedCompat(): Boolean {
        close()
        return true
    }

    private fun showFields() {
        val phones = shown.filter { it.mimeType == ContactRow.PHONE }.toMutableList()
        intent.getStringExtra(EXTRA_NUMBER)?.takeIf { it.isNotEmpty() }?.let { phones += newRow(ContactRow.PHONE, Phone.NUMBER to it, Phone.TYPE to "${Phone.TYPE_MOBILE}") }
        if (phones.isEmpty()) phones += newRow(ContactRow.PHONE, Phone.TYPE to "${Phone.TYPE_MOBILE}")

        val nameRow = single(ContactRow.NAME)
        val given = addField(R.drawable.ic_line_person, R.string.field_first_name, nameRow[StructuredName.GIVEN_NAME], NAME_INPUT)
        val family = addField(0, R.string.field_surname, nameRow[StructuredName.FAMILY_NAME], NAME_INPUT)
        collectors += { nameRow.with(StructuredName.GIVEN_NAME to given.text(), StructuredName.FAMILY_NAME to family.text()) }

        val companyRow = single(ContactRow.COMPANY)
        val company = addField(R.drawable.ic_line_work, R.string.field_company, companyRow[Organization.COMPANY], SENTENCE_INPUT)
        val job = addField(0, R.string.field_job, companyRow[Organization.TITLE], SENTENCE_INPUT)
        collectors += { companyRow.with(Organization.COMPANY to company.text(), Organization.TITLE to job.text()) }

        phones.forEachIndexed { index, row -> addPhone(row, isFirst = index == 0) }
        addAdder(R.string.add_phone) { position -> addPhone(newRow(ContactRow.PHONE, Phone.TYPE to "${Phone.TYPE_MOBILE}"), isFirst = false, position).fieldInput.focus() }

        shown.filter { it.mimeType == ContactRow.EMAIL }.forEachIndexed { index, row -> addEmail(row, isFirst = index == 0) }
        addAdder(R.string.add_email) { position -> addEmail(newRow(ContactRow.EMAIL, Email.TYPE to "${Email.TYPE_HOME}"), isFirst = false, position).fieldInput.focus() }

        addBirthday()

        val addresses = shown.filter { it.mimeType == ContactRow.ADDRESS }.ifEmpty { listOf(newRow(ContactRow.ADDRESS, StructuredPostal.TYPE to "${StructuredPostal.TYPE_HOME}")) }
        addresses.forEachIndexed { index, row ->
            val field = addField(if (index == 0) R.drawable.ic_line_pin else 0, R.string.field_address, row[StructuredPostal.FORMATTED_ADDRESS], MULTILINE_INPUT)
            collectors += { row.with(StructuredPostal.FORMATTED_ADDRESS to field.text()) }
        }

        val noteRow = single(ContactRow.NOTE)
        val note = addField(R.drawable.ic_line_note, R.string.field_note, noteRow[Note.NOTE], MULTILINE_INPUT)
        collectors += { noteRow.with(Note.NOTE to note.text()) }

        // rows that have no input of their own must come out untouched
        val withInput = setOf(nameRow, companyRow, noteRow) + phones + addresses + shown.filter { it.mimeType == ContactRow.EMAIL }
        shown.filter { row -> row !in withInput && !(row.mimeType == ContactRow.EVENT && row == birthdayRow) }.forEach { row -> collectors += { row } }
        if (rawId == null) addAccountField()
    }

    private fun newRow(mimeType: String, vararg values: Pair<String, String>) =
        ContactRow(null, mimeType, ContactRow.columns.getValue(mimeType).associateWith { "" } + values)

    private fun single(mimeType: String) = shown.firstOrNull { it.mimeType == mimeType } ?: newRow(mimeType)

    private fun ContactRow.with(vararg values: Pair<String, String>) = copy(values = this.values + values)

    // An untouched text must stay byte for byte the same, even when the input can not show all of it
    // (a phone input drops letters). Only typed texts get trimmed.
    private fun ItemEditFieldBinding.text(): String {
        val shown = fieldInput.text.toString()
        val (shownAtStart, original) = fieldInput.tag as Pair<*, *>
        return if (shown == shownAtStart) original as String else shown.trim()
    }

    private fun android.widget.EditText.focus() {
        requestFocus()
        showKeyboard(this)
    }

    private fun addField(@DrawableRes icon: Int, @StringRes hint: Int, text: String, input: Int, position: Int = -1): ItemEditFieldBinding {
        val textColor = getProperTextColor()
        val field = ItemEditFieldBinding.inflate(layoutInflater, binding.editFields, false).apply {
            if (icon != 0) fieldIcon.setImageResource(icon)
            fieldIcon.setColorFilter(textColor.adjustAlpha(0.65f))
            fieldInput.inputType = input
            fieldInput.setHint(hint)
            fieldInput.setText(text)
            fieldInput.tag = fieldInput.text.toString() to text
            fieldInput.setTextColor(textColor)
            fieldInput.setHintTextColor(textColor.adjustAlpha(0.45f))
            fieldType.setTextColor(getProperPrimaryColor())
            fieldRemove.setColorFilter(textColor.adjustAlpha(0.5f))
        }
        if (position < 0) binding.editFields.addView(field.root) else binding.editFields.addView(field.root, position)
        return field
    }

    private fun addPhone(row: ContactRow, isFirst: Boolean, position: Int = -1): ItemEditFieldBinding {
        val field = addField(if (isFirst) R.drawable.ic_line_phone else 0, R.string.field_phone, row[Phone.NUMBER], InputType.TYPE_CLASS_PHONE, position)
        val typeAtStart = row[Phone.TYPE].toIntOrNull() ?: Phone.TYPE_MOBILE
        var type = typeAtStart
        var label = row[Phone.LABEL]
        field.fieldType.apply {
            isVisible = true
            text = getPhoneNumberTypeText(type, label)
            setOnClickListener {
                val types = (PHONE_TYPES + type).distinct()
                val items = ArrayList(types.map { RadioItem(it, getPhoneNumberTypeText(it, label)) })
                RadioGroupDialog(this@EditContactActivity, items, type) {
                    if (type != it as Int) label = ""
                    type = it
                    text = getPhoneNumberTypeText(type, label)
                }
            }
        }
        makeRemovable(field) {
            if (type == typeAtStart) row.with(Phone.NUMBER to field.text())
            else row.with(Phone.NUMBER to field.text(), Phone.TYPE to "$type", Phone.LABEL to label)
        }
        return field
    }

    private fun addEmail(row: ContactRow, isFirst: Boolean, position: Int = -1): ItemEditFieldBinding {
        val input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val field = addField(if (isFirst) R.drawable.ic_line_mail else 0, R.string.field_email, row[Email.ADDRESS], input, position)
        makeRemovable(field) { row.with(Email.ADDRESS to field.text()) }
        return field
    }

    private fun makeRemovable(field: ItemEditFieldBinding, collect: () -> ContactRow) {
        val collector: () -> ContactRow? = { if (field.root.parent == null) null else collect() }
        collectors += collector
        field.fieldRemove.isVisible = true
        field.fieldRemove.setOnClickListener { binding.editFields.removeView(field.root) }
    }

    private fun addAdder(@StringRes label: Int, onClick: (position: Int) -> Unit) {
        SheetActionRowBinding.inflate(layoutInflater, binding.editFields, true).apply {
            rowIcon.setImageResource(R.drawable.ic_line_plus)
            rowIcon.setColorFilter(getProperPrimaryColor())
            rowLabel.setText(label)
            rowLabel.setTextColor(getProperPrimaryColor())
            root.setOnClickListener { onClick(binding.editFields.indexOfChild(root)) }
        }
    }

    private val birthdayRow by lazy {
        shown.firstOrNull { it.mimeType == ContactRow.EVENT && it[Event.TYPE] == Event.TYPE_BIRTHDAY.toString() }
            ?: newRow(ContactRow.EVENT, Event.TYPE to "${Event.TYPE_BIRTHDAY}")
    }

    private fun addBirthday() {
        var date = birthdayRow[Event.START_DATE]
        val field = addField(R.drawable.ic_line_cake, R.string.field_birthday, if (date.isEmpty()) "" else ContactDates.format(date), InputType.TYPE_NULL)
        field.fieldInput.isFocusable = false
        field.fieldRemove.isVisible = date.isNotEmpty()
        fun update(value: String) {
            date = value
            field.fieldInput.setText(if (value.isEmpty()) "" else ContactDates.format(value))
            field.fieldRemove.isVisible = value.isNotEmpty()
        }
        field.fieldRemove.setOnClickListener { update("") }
        field.fieldInput.setOnClickListener {
            val start = ContactDates.parse(date) ?: LocalDate.of(1990, 1, 1)
            DatePickerDialog(this, { _, year, month, day -> update(LocalDate.of(year, month + 1, day).toString()) }, start.year, start.monthValue - 1, start.dayOfMonth).show()
        }
        collectors += { birthdayRow.with(Event.START_DATE to date) }
    }

    private fun addAccountField() {
        if (accounts.size < 2) return
        SheetActionRowBinding.inflate(layoutInflater, binding.editFields, true).apply {
            rowIcon.setImageResource(R.drawable.ic_line_account)
            rowIcon.setColorFilter(getProperTextColor().adjustAlpha(0.65f))
            rowLabel.setText(R.string.save_to)
            rowLabel.setTextColor(getProperTextColor())
            rowValue.setTextColor(getProperPrimaryColor())
            rowValue.text = labelOf(account)
            root.setOnClickListener {
                val items = ArrayList(accounts.mapIndexed { index, source -> RadioItem(index, labelOf(source)) })
                RadioGroupDialog(this@EditContactActivity, items, accounts.indexOf(account)) {
                    account = accounts[it as Int]
                    rowValue.text = labelOf(account)
                }
            }
        }
    }

    private fun labelOf(source: ContactSource?) = store.labelOf(source)

    private fun showPhoto() {
        val shown = newPhoto?.toString() ?: if (isPhotoRemoved) "" else photoUri
        SimpleContactsHelper(this).loadContactImage(shown, binding.editImage, name)
    }

    private fun changePhoto() {
        val pick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (newPhoto == null && (photoUri.isEmpty() || isPhotoRemoved)) {
            pick()
            return
        }
        PopupMenu(this, binding.editImage, Gravity.CENTER).apply {
            menu.add(0, 1, 0, R.string.pick_photo)
            menu.add(0, 2, 1, R.string.remove_photo)
            setOnMenuItemClickListener {
                if (it.itemId == 1) {
                    pick()
                } else {
                    newPhoto = null
                    isPhotoRemoved = true
                    showPhoto()
                }
                true
            }
            show()
        }
    }

    fun collect(): List<ContactRow> = collectors.mapNotNull { it() }

    private fun hasChanges() = isReady && (newPhoto != null || isPhotoRemoved || getContactChanges(before, collect()).isNotEmpty())

    private fun close() {
        if (hasChanges()) ConfirmationDialog(this, getString(R.string.discard_changes)) { finish() } else finish()
    }

    private fun save() {
        if (!isReady || isSaving) return
        val after = collect()
        if (after.none { !it.isBlank && it.mimeType in setOf(ContactRow.NAME, ContactRow.PHONE, ContactRow.COMPANY, ContactRow.EMAIL) }) {
            toast(R.string.contact_is_empty)
            return
        }

        handlePermission(PERMISSION_WRITE_CONTACTS) { granted ->
            if (!granted) return@handlePermission
            isSaving = true
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val id = store.save(rawId, account, before, after)
                        // from now on it is an existing contact, a second try must not create it again
                        if (rawId == null) {
                            rawId = id
                            account?.let { config.lastUsedContactSource = it.name }
                        }
                        before = store.loadEditableRows(id)
                        newPhoto?.let { store.savePhoto(id, it) }
                        if (isPhotoRemoved) store.removePhoto(id)
                        store.getContactId(id)
                    }
                }
                isSaving = false
                result.onFailure { showErrorToast(it.toString()) }.onSuccess { contactId ->
                    toast(R.string.contact_saved)
                    if (intent.getLongExtra(EXTRA_CONTACT_ID, 0) == 0L && contactId != null) {
                        startActivity(Intent(this@EditContactActivity, ContactActivity::class.java).putExtra(ContactActivity.EXTRA_CONTACT_ID, contactId))
                    }
                    finish()
                }
            }
        }
    }

    companion object {
        const val EXTRA_CONTACT_ID = "contact_id"
        const val EXTRA_NUMBER = "number"
        private const val EXTRA_CARD = "card"
        private const val EXTRA_PHOTO = "photo"
        private const val KEY_MIME_TYPE = "mimetype"
        private const val NAME_INPUT = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        private const val SENTENCE_INPUT = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        private const val MULTILINE_INPUT = SENTENCE_INPUT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        private val PHONE_TYPES = listOf(Phone.TYPE_MOBILE, Phone.TYPE_HOME, Phone.TYPE_WORK, Phone.TYPE_MAIN, Phone.TYPE_OTHER)

        /** A new contact filled in from a card, the user looks it over and saves it. */
        fun getIntent(context: Context, rows: List<ContactRow>, photo: Uri?): Intent = Intent(context, EditContactActivity::class.java)
            .putExtra(EXTRA_CARD, ArrayList(rows.map { HashMap(it.values + (KEY_MIME_TYPE to it.mimeType)) }))
            .putExtra(EXTRA_PHOTO, photo?.toString())
    }
}
