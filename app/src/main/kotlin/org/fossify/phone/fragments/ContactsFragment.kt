package org.fossify.phone.fragments

import org.fossify.phone.helpers.LoadedContacts
import org.fossify.phone.helpers.GroupChange
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.getAlertDialogBuilder
import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.TextView
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getColorStateList
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.SMT_PRIVATE
import org.fossify.commons.helpers.getProperText
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.R
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.adapters.ContactsAdapter
import org.fossify.phone.databinding.FragmentContactsBinding
import org.fossify.phone.databinding.FragmentLettersLayoutBinding
import org.fossify.phone.databinding.ItemGroupChipBinding
import org.fossify.phone.dialogs.ListSheet
import org.fossify.phone.dialogs.TextDialog
import org.fossify.phone.dialogs.changeGroups
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.launchCreateNewContactIntent
import org.fossify.phone.extensions.runQuickAction
import org.fossify.phone.extensions.setupWithContacts
import org.fossify.phone.helpers.ContactGroup
import org.fossify.phone.helpers.ContactGroups
import org.fossify.phone.helpers.SwipeActions
import org.fossify.phone.interfaces.RefreshItemsListener
import org.fossify.phone.models.ActionTarget

class ContactsFragment(context: Context, attributeSet: AttributeSet) : MyViewPagerFragment<MyViewPagerFragment.LettersInnerBinding>(context, attributeSet),
    RefreshItemsListener {
    private lateinit var binding: FragmentLettersLayoutBinding
    private lateinit var tab: FragmentContactsBinding
    private var allContacts = ArrayList<Contact>()
    private var groups = listOf<ContactGroup>()
    private var pickedGroup: String? = null

    override fun onFinishInflate() {
        super.onFinishInflate()
        tab = FragmentContactsBinding.bind(this)
        binding = FragmentLettersLayoutBinding.bind(this)
        innerBinding = LettersInnerBinding(binding)
    }

    override fun setupFragment() {
        val placeholderResId = if (context.hasPermission(PERMISSION_READ_CONTACTS)) {
            R.string.no_contacts_found
        } else {
            R.string.could_not_access_contacts
        }

        binding.fragmentPlaceholder.text = context.getString(placeholderResId)

        val placeholderActionResId = if (context.hasPermission(PERMISSION_READ_CONTACTS)) {
            R.string.create_new_contact
        } else {
            R.string.request_access
        }

        binding.fragmentPlaceholder2.apply {
            text = context.getString(placeholderActionResId)
            underlineText()
            setOnClickListener {
                if (context.hasPermission(PERMISSION_READ_CONTACTS)) {
                    activity?.launchCreateNewContactIntent()
                } else {
                    requestReadContactsPermission()
                }
            }
        }
    }

    override fun setupColors(textColor: Int, primaryColor: Int, properPrimaryColor: Int) {
        binding.apply {
            (fragmentList.adapter as? MyRecyclerViewAdapter)?.updateTextColor(textColor)
            fragmentPlaceholder.setTextColor(textColor)
            fragmentPlaceholder2.setTextColor(properPrimaryColor)

            letterFastscroller.textColor = textColor.getColorStateList()
            letterFastscroller.pressedTextColor = properPrimaryColor
            letterFastscrollerThumb.setupWithFastScroller(letterFastscroller)
            letterFastscrollerThumb.textColor = properPrimaryColor.getContrastColor()
            letterFastscrollerThumb.thumbColor = properPrimaryColor.getColorStateList()
        }
    }

    override fun refreshItems(invalidate: Boolean, callback: (() -> Unit)?) {
        val privateCursor = context?.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        LoadedContacts.get(context) { contacts ->
            allContacts = contacts

            if (SMT_PRIVATE !in context.baseConfig.ignoredContactSources) {
                val privateContacts = MyContactsContentProvider.getContacts(context, privateCursor)
                if (privateContacts.isNotEmpty()) {
                    allContacts.addAll(privateContacts)
                    allContacts.sort()
                }
            }
            (activity as MainActivity).cacheContacts()

            ensureBackgroundThread {
                val loaded = if (context.hasPermission(PERMISSION_READ_CONTACTS)) runCatching { ContactGroups(context).load() }.getOrDefault(emptyList()) else emptyList()
                activity?.runOnUiThread {
                    groups = loaded.filter { it.contactIds.isNotEmpty() }
                    if (groups.none { it.title == pickedGroup }) pickedGroup = null
                    showGroups()
                    gotContacts(getShownContacts())
                    callback?.invoke()
                }
            }
        }
    }

    private fun getShownContacts(): ArrayList<Contact> {
        val ids = groups.firstOrNull { it.title == pickedGroup }?.contactIds ?: return allContacts
        return allContacts.filterTo(ArrayList()) { it.contactId in ids }
    }

    private fun showGroups() {
        tab.groupsScroll.beVisibleIf(groups.isNotEmpty())
        tab.groupsChips.removeAllViews()
        if (groups.isEmpty()) return
        addChip(context.getString(R.string.groups_all), pickedGroup == null) { pickGroup(null) }
        groups.forEach { group ->
            addChip(group.title, group.title == pickedGroup) { pickGroup(group.title) }.setOnLongClickListener {
                editGroup(group)
                true
            }
        }
    }

    private fun addChip(title: String, isPicked: Boolean, onClick: () -> Unit): TextView {
        val color = context.getProperPrimaryColor()
        val textColor = context.getProperTextColor()
        return ItemGroupChipBinding.inflate(LayoutInflater.from(context), tab.groupsChips, true).root.apply {
            text = title
            isSelected = isPicked
            backgroundTintList = ColorStateList.valueOf(if (isPicked) color else textColor.adjustAlpha(0.1f))
            setTextColor(if (isPicked) context.getProperBackgroundColor() else textColor)
            setOnClickListener { onClick() }
        }
    }

    private fun pickGroup(title: String?) {
        pickedGroup = title
        showGroups()
        gotContacts(getShownContacts())
    }

    private fun askCompany(activity: SimpleActivity, group: ContactGroup) {
        TextDialog(activity, context.getString(R.string.group_by_company), hint = context.getString(R.string.group_by_company_hint)) { query ->
            val change = GroupChange.byCompany(query, allContacts, group.contactIds)
            when {
                query.isEmpty() -> return@TextDialog
                change.matching.isEmpty() -> activity.toast(context.getString(R.string.group_nobody, query))
                change.added.isEmpty() && change.removed.isEmpty() -> activity.toast(R.string.group_already)
                else -> askChange(activity, group, query, change)
            }
        }
    }

    private fun askChange(activity: SimpleActivity, group: ContactGroup, query: String, change: GroupChange) {
        activity.getAlertDialogBuilder()
            .setTitle(group.title)
            .setMessage(context.getString(R.string.group_change, query, change.matching.size, change.added.size, change.removed.size))
            .setPositiveButton(R.string.group_replace) { _, _ -> changeMembers(activity, group.title, change.added, change.removed) }
            .setNegativeButton(R.string.cancel, null)
            .apply { if (change.added.isNotEmpty()) setNeutralButton(R.string.group_only_add) { _, _ -> changeMembers(activity, group.title, change.added, emptySet()) } }
            .show()
    }

    private fun changeMembers(activity: SimpleActivity, title: String, added: Set<Int>, removed: Set<Int>) {
        activity.changeGroups({ add(title, added); remove(title, removed) }) {
            refreshItems()
            (activity as? MainActivity)?.showUndo(context.getString(R.string.group_changed, title)) {
                activity.changeGroups({ add(title, removed); remove(title, added) }) { refreshItems() }
            }
        }
    }

    private fun editGroup(group: ContactGroup) {
        val activity = activity as SimpleActivity
        ListSheet(activity, group.title)
            .row(R.drawable.ic_line_edit, context.getString(R.string.rename_group)) {
                TextDialog(activity, context.getString(R.string.rename_group), group.title) { title ->
                    if (title.isNotEmpty() && title != group.title) {
                        if (pickedGroup == group.title) pickedGroup = title
                        activity.changeGroups({ rename(group, title) }) { refreshItems() }
                    }
                }
            }
            .row(R.drawable.ic_line_group, context.getString(R.string.group_by_company)) { askCompany(activity, group) }
            .row(R.drawable.ic_line_trash, context.getString(R.string.delete_group)) {
                ConfirmationDialog(activity, context.getString(R.string.delete_group_question, group.title)) {
                    activity.changeGroups({ delete(group) }) { refreshItems() }
                }
            }
            .show()
    }

    private fun gotContacts(contacts: ArrayList<Contact>) {
        setupLetterFastScroller(contacts)
        if (contacts.isEmpty()) {
            binding.apply {
                fragmentPlaceholder.beVisible()
                fragmentPlaceholder2.beVisible()
                fragmentList.beGone()
            }
        } else {
            binding.apply {
                fragmentPlaceholder.beGone()
                fragmentPlaceholder2.beGone()
                fragmentList.beVisible()
            }

            if (binding.fragmentList.adapter == null) {
                ContactsAdapter(
                    activity = activity as SimpleActivity,
                    contacts = contacts,
                    recyclerView = binding.fragmentList,
                    refreshItemsListener = this,
                    itemClick = {
                        activity?.runQuickAction(context.config.tapAction, ActionTarget.of(it as Contact))
                    },
                    profileIconClick = {
                        activity?.runQuickAction(context.config.photoAction, ActionTarget.of(it as Contact))
                    }
                ).apply {
                    binding.fragmentList.adapter = this
                    SwipeActions.attach(activity as SimpleActivity, binding.fragmentList) { position ->
                        (binding.fragmentList.adapter as? ContactsAdapter)?.getContact(position)?.let { ActionTarget.of(it) }
                    }
                }

                if (context.areSystemAnimationsEnabled) {
                    binding.fragmentList.scheduleLayoutAnimation()
                }
            } else {
                (binding.fragmentList.adapter as ContactsAdapter).updateItems(contacts)
            }
        }
    }

    private fun setupLetterFastScroller(contacts: ArrayList<Contact>) {
        binding.letterFastscroller.setupWithContacts(binding.fragmentList, contacts)
    }

    override fun onSearchClosed() {
        val shown = getShownContacts()
        binding.fragmentPlaceholder.beVisibleIf(shown.isEmpty())
        (binding.fragmentList.adapter as? ContactsAdapter)?.updateItems(shown)
        setupLetterFastScroller(shown)
    }

    override fun onSearchQueryChanged(text: String) {
        val fixedText = text.trim().replace("\\s+".toRegex(), " ")
        val shouldNormalize = fixedText.normalizeString() == fixedText
        val filtered = getShownContacts().filter { contact ->
            getProperText(contact.getNameToDisplay(), shouldNormalize).contains(fixedText, true) ||
                getProperText(contact.nickname, shouldNormalize).contains(fixedText, true) ||
                (fixedText.toLongOrNull() != null && contact.doesContainPhoneNumber(fixedText, true)) ||
                contact.emails.any { it.value.contains(fixedText, true) } ||
                contact.addresses.any { getProperText(it.value, shouldNormalize).contains(fixedText, true) } ||
                contact.IMs.any { it.value.contains(fixedText, true) } ||
                getProperText(contact.notes, shouldNormalize).contains(fixedText, true) ||
                getProperText(contact.organization.company, shouldNormalize).contains(fixedText, true) ||
                getProperText(contact.organization.jobPosition, shouldNormalize).contains(fixedText, true) ||
                contact.websites.any { it.contains(fixedText, true) }
        } as ArrayList

        filtered.sortBy {
            val nameToDisplay = it.getNameToDisplay()
            !getProperText(nameToDisplay, shouldNormalize).startsWith(fixedText, true) && !nameToDisplay.contains(fixedText, true)
        }

        binding.fragmentPlaceholder.beVisibleIf(filtered.isEmpty())
        (binding.fragmentList.adapter as? ContactsAdapter)?.updateItems(filtered, fixedText)
        setupLetterFastScroller(filtered)
    }

    private fun requestReadContactsPermission() {
        activity?.handlePermission(PERMISSION_READ_CONTACTS) {
            if (it) {
                binding.fragmentPlaceholder.text = context.getString(R.string.no_contacts_found)
                binding.fragmentPlaceholder2.text = context.getString(R.string.create_new_contact)
                LoadedContacts.get(context) { contacts ->
                    activity?.runOnUiThread {
                        gotContacts(contacts)
                    }
                }
            }
        }
    }
}
