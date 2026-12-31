package org.fossify.phone.dialogs

import org.fossify.phone.extensions.searchNumberOnWeb
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import org.fossify.phone.helpers.TouchSheetDialog
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.getPhoneNumberTypeText
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.lightenColor
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.RadioItem
import org.fossify.phone.R
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.databinding.SheetActionButtonBinding
import org.fossify.phone.databinding.SheetActionRowBinding
import org.fossify.phone.databinding.SheetContactActionsBinding
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.getAvailableSIMCardLabels
import org.fossify.phone.extensions.getCallColor
import org.fossify.phone.extensions.hasWhatsApp
import org.fossify.phone.extensions.runQuickAction
import org.fossify.phone.extensions.shareContact
import org.fossify.phone.extensions.shareNumber
import org.fossify.phone.helpers.DialSearch
import org.fossify.phone.helpers.Reminders
import org.fossify.phone.models.ActionTarget
import org.fossify.phone.models.QuickAction

/** Everything that can be done with one contact or number. */
class ContactActionsSheet(private val activity: SimpleActivity, private val target: ActionTarget) {
    private val binding = SheetContactActionsBinding.inflate(activity.layoutInflater)
    private val dialog = TouchSheetDialog(activity)
    private val textColor = activity.getProperTextColor()
    private val softColor = textColor.adjustAlpha(0.65f)
    private val sims = activity.getAvailableSIMCardLabels().sortedBy { it.id }

    // the same number can be saved twice, once per account
    private val numbers = target.contact?.phoneNumbers.orEmpty().distinctBy { DialSearch.numberKey(it.value) }
    private var number = target.number ?: numbers.firstOrNull()?.value.orEmpty()

    fun show(): TouchSheetDialog {
        binding.apply {
            sheetRoot.backgroundTintList = ColorStateList.valueOf(activity.getProperBackgroundColor().lightenColor(5))
            sheetName.setTextColor(textColor)
            sheetSubtitle.setTextColor(softColor)
            val isNameless = target.contact == null
            sheetName.text = if (isNameless && target.name == number) number.formatPhoneNumber() else target.name
            SimpleContactsHelper(activity).loadContactImage(target.photoUri, sheetImage, target.name)
            ViewCompat.setOnApplyWindowInsetsListener(sheetContent) { view, insets ->
                view.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom + view.resources.getDimensionPixelSize(R.dimen.medium_margin))
                insets
            }
        }

        fill()
        dialog.setContentView(binding.root)
        (binding.root.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.show()
        return dialog
    }

    private fun fill() {
        val company = target.contact?.organization?.company.orEmpty().takeIf { it != target.name }.orEmpty()
        val shownNumber = number.formatPhoneNumber().takeIf { it != binding.sheetName.text.toString() && numbers.size <= 1 }.orEmpty()
        binding.sheetSubtitle.text = listOf(company, shownNumber).filter { it.isNotEmpty() }.joinToString("  ·  ")
        binding.sheetSubtitle.beVisibleIf(binding.sheetSubtitle.text.isNotEmpty())
        fillNumbers()
        fillButtons()
        fillRows()
    }

    private fun fillNumbers() {
        binding.sheetNumbers.removeAllViews()
        binding.sheetNumbers.beVisibleIf(numbers.size > 1)
        if (numbers.size <= 1) return
        numbers.forEach { phone ->
            val isPicked = DialSearch.numberKey(phone.value) == DialSearch.numberKey(number)
            SheetActionRowBinding.inflate(activity.layoutInflater, binding.sheetNumbers, true).apply {
                rowIcon.setImageResource(R.drawable.ic_line_check)
                rowIcon.setColorFilter(activity.getProperPrimaryColor())
                rowIcon.visibility = if (isPicked) View.VISIBLE else View.INVISIBLE
                rowLabel.text = phone.value.formatPhoneNumber()
                rowLabel.setTextColor(if (isPicked) textColor else softColor)
                rowValue.text = activity.getPhoneNumberTypeText(phone.type, phone.label)
                rowValue.setTextColor(softColor)
                root.setOnClickListener {
                    number = phone.value
                    fill()
                }
            }
        }
    }

    private fun fillButtons() {
        binding.sheetButtons.removeAllViews()
        if (number.isEmpty()) return
        if (sims.size > 1) {
            sims.take(2).forEachIndexed { index, sim ->
                val carrier = sim.label.substringBefore(" (").trim()
                val label = if (carrier.isEmpty() || carrier.startsWith("SIM", true)) "SIM ${index + 1}" else "${index + 1} · $carrier"
                addButton(R.drawable.ic_line_phone, label, sim.color) { run(if (index == 0) QuickAction.CALL_SIM_1 else QuickAction.CALL_SIM_2) }
            }
        } else {
            addButton(R.drawable.ic_line_phone, activity.getString(R.string.action_call), activity.getCallColor()) { run(QuickAction.CALL) }
        }
        addButton(R.drawable.ic_line_sms, "SMS", null) { run(QuickAction.SMS) }
    }

    private fun addButton(@DrawableRes icon: Int, label: String, color: Int?, onClick: () -> Unit) {
        SheetActionButtonBinding.inflate(activity.layoutInflater, binding.sheetButtons, true).apply {
            buttonIcon.setImageResource(icon)
            buttonIcon.setColorFilter(color ?: textColor)
            buttonLabel.text = label
            buttonLabel.setTextColor(textColor)
            root.setOnClickListener {
                dialog.dismiss()
                onClick()
            }
        }
    }

    private fun fillRows() {
        binding.sheetRows.removeAllViews()
        val main = activity as? MainActivity
        val calls = main?.getCallsOf(target).orEmpty()
        if (target.contact != null) {
            addRow(R.drawable.ic_line_card, R.string.action_view) { run(QuickAction.VIEW_CONTACT) }
        } else if (number.isNotEmpty()) {
            addRow(R.drawable.ic_line_person_add, R.string.add_to_contacts) { run(QuickAction.VIEW_CONTACT) }
        }
        target.contact?.let { contact -> addRow(R.drawable.ic_line_share, R.string.share_contact) { activity.shareContact(contact.contactId.toLong(), target.name) } }
        if (calls.isNotEmpty()) addRow(R.drawable.ic_line_history, R.string.action_history, calls.size.toString()) { run(QuickAction.HISTORY) }
        if (number.isEmpty()) return

        if (main != null) addRow(R.drawable.ic_line_edit, R.string.action_edit) { run(QuickAction.EDIT_NUMBER) }
        addRow(R.drawable.ic_line_copy, R.string.action_copy) { run(QuickAction.COPY) }
        // a name without a contact means only that the contacts are not loaded yet
        if (target.contact == null && target.name.none { it.isLetter() }) addRow(R.drawable.ic_line_web, R.string.search_on_web) { activity.searchNumberOnWeb(number) }
        if (target.contact == null) addRow(R.drawable.ic_line_share, R.string.share_number) { activity.shareNumber(number) }
        if (sims.size > 1) {
            val saved = activity.config.getCustomSIM(number)
            val index = sims.indexOfFirst { it.handle == saved }
            addRow(R.drawable.ic_line_sim, R.string.always_call_from, if (index >= 0) "SIM ${index + 1}" else activity.getString(R.string.ask_or_default)) {
                pickSim(index)
            }
        }
        if (activity.hasWhatsApp()) addRow(R.drawable.ic_line_chat, R.string.action_whatsapp) { run(QuickAction.WHATSAPP) }
        val reminder = Reminders(activity).of(number)
        addRow(R.drawable.ic_line_bell, R.string.reminder_add, reminder?.let { Reminders.format(activity, it.time) }.orEmpty()) {
            RemindSheet(activity, number, if (target.name == number) number.formatPhoneNumber() else target.name).show()
        }
        val note = activity.config.getCallNote(number)
        addRow(R.drawable.ic_line_note, R.string.call_note, note.lineSequence().first().let { if (it.length > 18) it.take(17) + "…" else it }) {
            TextDialog(activity, activity.getString(R.string.call_note), note, activity.getString(R.string.call_note_hint), true) {
                activity.config.setCallNote(number, it)
            }
        }
        addRow(R.drawable.ic_line_block, R.string.block_number) { askBlock() }
        if (calls.isNotEmpty()) addRow(R.drawable.ic_line_trash, R.string.delete_from_history) { main?.deleteCalls(calls.map { it.id }) }
    }

    private fun addRow(@DrawableRes icon: Int, label: Int, value: String = "", onClick: () -> Unit) {
        SheetActionRowBinding.inflate(activity.layoutInflater, binding.sheetRows, true).apply {
            rowIcon.setImageResource(icon)
            rowIcon.setColorFilter(softColor)
            rowLabel.setText(label)
            rowLabel.setTextColor(textColor)
            rowValue.text = value
            rowValue.setTextColor(softColor)
            root.setOnClickListener {
                dialog.dismiss()
                onClick()
            }
        }
    }

    private fun run(action: QuickAction) = activity.runQuickAction(action, target.copy(number = number))

    private fun pickSim(current: Int) {
        val items = arrayListOf(RadioItem(-1, activity.getString(R.string.ask_or_default)))
        sims.forEachIndexed { index, sim -> items.add(RadioItem(index, "SIM ${index + 1} · ${sim.label}")) }
        RadioGroupDialog(activity, items, current) {
            val index = it as Int
            if (index < 0) activity.config.removeCustomSIM(number) else activity.config.saveCustomSIM(number, sims[index].handle)
        }
    }

    private fun askBlock() {
        ConfirmationDialog(activity, String.format(activity.getString(R.string.block_confirmation), number)) {
            ensureBackgroundThread {
                activity.addBlockedNumber(number)
                activity.runOnUiThread { (activity as? MainActivity)?.refreshCalls() }
            }
        }
    }
}
