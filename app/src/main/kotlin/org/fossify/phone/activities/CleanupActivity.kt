package org.fossify.phone.activities

import android.content.Intent
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.PERMISSION_WRITE_CONTACTS
import org.fossify.phone.R
import org.fossify.phone.databinding.ActivityDuplicatesBinding
import org.fossify.phone.databinding.SheetActionRowBinding
import org.fossify.phone.extensions.config
import org.fossify.phone.helpers.CleanupRules
import org.fossify.phone.helpers.ContactCleanup
import org.fossify.phone.helpers.ContactDuplicates

/** What could be tidied up in the contacts and how much of it there is. */
class CleanupActivity : SimpleActivity() {
    private class Counts(val duplicates: Int, val numbers: Int, val names: Int, val canUndo: Boolean)

    private val binding by viewBinding(ActivityDuplicatesBinding::inflate)
    private val cleanup by lazy { ContactCleanup(this) }
    private var isAllowed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.duplicatesBar), padBottomSystem = listOf(binding.duplicatesScroll))
        binding.apply {
            root.setBackgroundColor(getProperBackgroundColor())
            duplicatesBack.setColorFilter(getProperTextColor())
            duplicatesBack.setOnClickListener { finish() }
            duplicatesTitle.setText(R.string.cleanup)
            duplicatesTitle.setTextColor(getProperTextColor())
            duplicatesNote.setText(R.string.cleanup_note)
            duplicatesNote.setTextColor(getProperTextColor().adjustAlpha(0.65f))
        }
        handlePermission(PERMISSION_WRITE_CONTACTS) { granted ->
            isAllowed = granted
            if (granted) load() else finish()
        }
    }

    // the numbers change after every visit of the lists
    override fun onRestart() {
        super.onRestart()
        if (isAllowed) load()
    }

    private fun load(): Job = lifecycleScope.launch {
        val counts = withContext(Dispatchers.IO) {
            runCatching {
                val cards = ContactDuplicates(this@CleanupActivity).loadCards()
                Counts(
                    duplicates = ContactDuplicates.find(cards).count { ContactDuplicates.keyOf(it) !in config.keptDuplicates },
                    numbers = cleanup.findNumbers().distinctBy { it.groupKey }.size + cleanup.findNumberProblems().size,
                    names = cleanup.findNames().distinctBy { it.groupKey }.size + CleanupRules.findProblems(cards).size,
                    canUndo = cleanup.canUndo()
                )
            }
        }.onFailure { showErrorToast(it.toString()) }.getOrNull() ?: return@launch

        binding.duplicatesList.removeAllViews()
        addRow(R.drawable.ic_line_group, getString(R.string.duplicates), counts.duplicates) { startActivity(Intent(this@CleanupActivity, DuplicatesActivity::class.java)) }
        addRow(R.drawable.ic_line_dialpad, getString(R.string.cleanup_numbers), counts.numbers) { openList(CleanupListActivity.NUMBERS) }
        addRow(R.drawable.ic_line_card, getString(R.string.cleanup_names), counts.names) { openList(CleanupListActivity.NAMES) }
        if (counts.canUndo) addRow(R.drawable.ic_line_history, getString(R.string.cleanup_undo), null) { undo() }
    }

    private fun openList(kind: String) = startActivity(Intent(this, CleanupListActivity::class.java).putExtra(CleanupListActivity.EXTRA_KIND, kind))

    private fun addRow(@DrawableRes icon: Int, label: String, count: Int?, onClick: () -> Unit) {
        SheetActionRowBinding.inflate(layoutInflater, binding.duplicatesList, true).apply {
            rowIcon.setImageResource(icon)
            rowIcon.setColorFilter(getProperPrimaryColor())
            rowLabel.text = label
            rowLabel.setTextColor(getProperTextColor())
            rowValue.text = count?.toString().orEmpty()
            rowValue.setTextColor(getProperTextColor().adjustAlpha(0.65f))
            root.setOnClickListener { onClick() }
        }
    }

    private fun undo(): Job = lifecycleScope.launch {
        withContext(Dispatchers.IO) { runCatching { cleanup.undo() } }
            .onSuccess { toast(getString(R.string.cleanup_undone, it)) }
            .onFailure { showErrorToast(it.toString()) }
        load()
    }
}
