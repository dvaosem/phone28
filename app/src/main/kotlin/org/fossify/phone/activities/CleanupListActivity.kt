package org.fossify.phone.activities

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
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
import org.fossify.phone.R
import org.fossify.phone.databinding.ActivityCleanupListBinding
import org.fossify.phone.databinding.ItemCleanupBinding
import org.fossify.phone.helpers.CleanupChange
import org.fossify.phone.helpers.CleanupRules
import org.fossify.phone.helpers.ContactCard
import org.fossify.phone.helpers.ContactCleanup
import org.fossify.phone.helpers.ContactDuplicates

/** Proposed changes with a tick each, and below them the names that only the user can fix. */
class CleanupListActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityCleanupListBinding::inflate)
    private val cleanup by lazy { ContactCleanup(this) }
    private val isNumbers get() = intent.getStringExtra(EXTRA_KIND) == NUMBERS
    private var changes = listOf<CleanupChange>()
    private var groups = listOf<List<CleanupChange>>()
    private var problems = listOf<Pair<ContactCard, Int>>()
    private val picked = HashSet<Long>()
    private val adapter = Rows()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.cleanupBar), padBottomSystem = listOf(binding.cleanupBottom))
        binding.apply {
            root.setBackgroundColor(getProperBackgroundColor())
            cleanupBack.setColorFilter(getProperTextColor())
            cleanupBack.setOnClickListener { finish() }
            cleanupTitle.setText(if (isNumbers) R.string.cleanup_numbers else R.string.cleanup_names)
            cleanupTitle.setTextColor(getProperTextColor())
            cleanupNote.setText(if (isNumbers) R.string.cleanup_numbers_note else R.string.cleanup_names_note)
            cleanupNote.setTextColor(getProperTextColor().adjustAlpha(0.65f))
            cleanupAll.setColorFilter(getProperTextColor())
            cleanupAll.setOnClickListener {
                val all = changes.map { it.dataId }
                if (picked.size == all.size) picked.clear() else picked.addAll(all)
                show()
            }
            cleanupList.layoutManager = LinearLayoutManager(this@CleanupListActivity)
            cleanupList.adapter = adapter
            cleanupApply.setTextColor(getProperBackgroundColor())
            cleanupApply.backgroundTintList = android.content.res.ColorStateList.valueOf(getProperPrimaryColor())
            cleanupApply.setOnClickListener { apply() }
        }
    }

    override fun onStart() {
        super.onStart()
        load()
    }

    private fun load(): Job = lifecycleScope.launch {
        val unpicked = changes.map { it.dataId }.toSet() - picked
        val known = changes.map { it.dataId }.toSet()
        withContext(Dispatchers.IO) {
            runCatching {
                if (isNumbers) {
                    cleanup.findNumbers() to cleanup.findNumberProblems()
                } else {
                    cleanup.findNames() to CleanupRules.findProblems(ContactDuplicates(this@CleanupListActivity).loadCards()).map { (card, problem) -> card to problem.label }
                }
            }
        }.onSuccess { (found, unclear) ->
            changes = found
            groups = found.groupBy { it.groupKey }.values.toList()
            problems = unclear
            picked.clear()
            found.filter { if (it.dataId in known) it.dataId !in unpicked else it.isSure }.mapTo(picked) { it.dataId }
            show()
        }.onFailure { showErrorToast(it.toString()) }
    }

    private fun show() {
        adapter.notifyDataSetChanged()
        if (changes.isEmpty() && problems.isEmpty()) binding.cleanupNote.setText(R.string.cleanup_all_fine)
        binding.cleanupBottom.isVisible = changes.isNotEmpty()
        binding.cleanupAll.isVisible = changes.isNotEmpty()
        updateButton()
    }

    private fun updateButton() {
        binding.cleanupApply.text = getString(R.string.cleanup_apply, groups.count { it.first().dataId in picked })
        binding.cleanupApply.isEnabled = picked.isNotEmpty()
        binding.cleanupApply.alpha = if (picked.isEmpty()) 0.4f else 1f
    }

    private fun apply() {
        val chosen = changes.filter { it.dataId in picked }
        binding.cleanupApply.isEnabled = false
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { cleanup.apply(chosen) } }
                .onSuccess { toast(R.string.cleanup_done) }
                .onFailure { showErrorToast(it.toString()) }
            load()
        }
    }

    private inner class Rows : RecyclerView.Adapter<Rows.Holder>() {
        inner class Holder(val item: ItemCleanupBinding) : RecyclerView.ViewHolder(item.root)

        override fun getItemCount() = groups.size + problems.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ItemCleanupBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val text = getProperTextColor()
            holder.item.apply {
                cleanupName.setTextColor(text)
                cleanupOld.setTextColor(text.adjustAlpha(0.65f))
                cleanupNew.setTextColor(getProperPrimaryColor())
                cleanupCheck.setColorFilter(getProperPrimaryColor())
                if (position < groups.size) bindChange(this, groups[position]) else bindProblem(this, problems[position - groups.size])
            }
        }

        private fun bindChange(item: ItemCleanupBinding, group: List<CleanupChange>) = item.apply {
            val change = group.first()
            val ids = group.map { it.dataId }.toSet()
            val isPicked = change.dataId in picked
            cleanupName.isVisible = isNumbers
            cleanupName.text = change.name
            cleanupOld.text = change.oldText
            cleanupNew.isVisible = true
            cleanupNew.text = change.newText
            cleanupCheck.setImageResource(R.drawable.ic_line_check)
            cleanupCheck.isInvisible = !isPicked
            root.isSelected = isPicked
            root.setOnClickListener {
                if (change.dataId in picked) picked.removeAll(ids) else picked.addAll(ids)
                cleanupCheck.isInvisible = change.dataId !in picked
                root.isSelected = change.dataId in picked
                updateButton()
            }
        }

        private fun bindProblem(item: ItemCleanupBinding, problem: Pair<ContactCard, Int>) = item.apply {
            val (card, reason) = problem
            // as it is stored, so that it is clear what is wrong
            val number = card.numbers.firstOrNull().orEmpty()
            cleanupName.isVisible = true
            cleanupName.text = card.name.ifBlank { number }
            cleanupOld.text = listOf(getString(reason), number.takeIf { card.name.isNotBlank() }.orEmpty()).filter { it.isNotEmpty() }.joinToString("  ·  ")
            cleanupNew.isVisible = false
            cleanupCheck.setImageResource(R.drawable.ic_line_edit)
            cleanupCheck.isInvisible = false
            root.isSelected = false
            root.setOnClickListener {
                startActivity(Intent(this@CleanupListActivity, ContactActivity::class.java).putExtra(ContactActivity.EXTRA_CONTACT_ID, card.id))
            }
        }
    }

    companion object {
        const val EXTRA_KIND = "kind"
        const val NUMBERS = "numbers"
        const val NAMES = "names"
    }
}
