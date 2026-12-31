package org.fossify.phone.activities

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.PERMISSION_WRITE_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.phone.R
import org.fossify.phone.databinding.ActivityDuplicatesBinding
import org.fossify.phone.databinding.ItemDuplicateBinding
import org.fossify.phone.databinding.SheetActionRowBinding
import org.fossify.phone.extensions.config
import org.fossify.phone.helpers.ContactCard
import org.fossify.phone.helpers.ContactDuplicates

/** People that are saved more than once. */
class DuplicatesActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityDuplicatesBinding::inflate)
    private val duplicates by lazy { ContactDuplicates(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.duplicatesBar), padBottomSystem = listOf(binding.duplicatesScroll))
        binding.apply {
            root.setBackgroundColor(getProperBackgroundColor())
            duplicatesBack.setColorFilter(getProperTextColor())
            duplicatesBack.setOnClickListener { finish() }
            duplicatesTitle.setTextColor(getProperTextColor())
            duplicatesNote.setTextColor(getProperTextColor().adjustAlpha(0.65f))
        }
        handlePermission(PERMISSION_WRITE_CONTACTS) { granted -> if (granted) load() else finish() }
    }

    private fun load() = lifecycleScope.launch {
        val groups = withContext(Dispatchers.IO) { runCatching { ContactDuplicates.find(duplicates.loadCards()) }.getOrDefault(emptyList()) }
            .filter { ContactDuplicates.keyOf(it) !in config.keptDuplicates }
        binding.duplicatesNote.setText(if (groups.isEmpty()) R.string.duplicates_none else R.string.duplicates_note)
        groups.take(MAX_SHOWN).forEach { addGroup(it) }
    }

    private fun addGroup(group: List<ContactCard>) {
        ItemDuplicateBinding.inflate(layoutInflater, binding.duplicatesList, true).apply {
            group.forEach { card ->
                SheetActionRowBinding.inflate(layoutInflater, duplicatePeople, true).apply {
                    root.isClickable = false
                    root.background = null
                    SimpleContactsHelper(this@DuplicatesActivity).loadContactImage(card.photoUri, rowIcon, card.name)
                    rowLabel.text = card.name
                    rowLabel.setTextColor(getProperTextColor())
                    val more = if (card.numbers.size > 1) " +${card.numbers.size - 1}" else ""
                    rowValue.text = card.numbers.firstOrNull()?.formatPhoneNumber().orEmpty() + more
                    rowValue.setTextColor(getProperTextColor().adjustAlpha(0.65f))
                }
            }
            duplicateKeep.setTextColor(getProperTextColor().adjustAlpha(0.65f))
            duplicateKeep.setOnClickListener {
                config.keptDuplicates += ContactDuplicates.keyOf(group)
                root.beGone()
            }
            duplicateMerge.setTextColor(getProperPrimaryColor())
            offerMerge(this, group)
        }
    }

    private fun offerMerge(item: ItemDuplicateBinding, group: List<ContactCard>) {
        item.duplicateMerge.setText(R.string.duplicates_merge)
        item.duplicateKeep.setText(R.string.duplicates_keep)
        item.duplicateKeep.isEnabled = true
        item.duplicateMerge.setOnClickListener { button ->
            button.isEnabled = false
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { runCatching { duplicates.merge(group.map { it.id }) } }
                    .onSuccess { offerUndo(item, group, it) }
                    .onFailure { showErrorToast(it.toString()) }
                button.isEnabled = true
            }
        }
    }

    private fun offerUndo(item: ItemDuplicateBinding, group: List<ContactCard>, rawIds: List<Long>) {
        item.duplicateKeep.setText(R.string.duplicates_merged)
        item.duplicateKeep.isEnabled = false
        item.duplicateMerge.setText(R.string.duplicates_undo)
        item.duplicateMerge.setOnClickListener { button ->
            button.isEnabled = false
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { runCatching { duplicates.undo(rawIds) } }
                    .onSuccess { offerMerge(item, group) }
                    .onFailure { showErrorToast(it.toString()) }
                button.isEnabled = true
            }
        }
    }

    private companion object {
        const val MAX_SHOWN = 150
    }
}
