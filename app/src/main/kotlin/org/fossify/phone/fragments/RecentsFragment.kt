package org.fossify.phone.fragments

import org.fossify.phone.helpers.RecentsSnapshot
import org.fossify.phone.models.RowContact
import org.fossify.phone.helpers.LoadedContacts
import android.content.Context
import android.util.AttributeSet
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beInvisible
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.PERMISSION_READ_CALL_LOG
import org.fossify.commons.helpers.SMT_PRIVATE
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.R
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.adapters.DialResultsAdapter
import org.fossify.phone.adapters.RecentCallsAdapter
import org.fossify.phone.databinding.FragmentRecentsBinding
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.runAfterAnimations
import org.fossify.phone.extensions.runQuickAction
import org.fossify.phone.helpers.DialSearch
import org.fossify.phone.helpers.RecentsHelper
import org.fossify.phone.helpers.SwipeActions
import org.fossify.phone.interfaces.RefreshItemsListener
import org.fossify.phone.models.ActionTarget
import org.fossify.phone.models.CallLogItem
import org.fossify.phone.models.QuickAction
import org.fossify.phone.models.RecentCall

class RecentsFragment(
    context: Context, attributeSet: AttributeSet,
) : MyViewPagerFragment<MyViewPagerFragment.RecentsInnerBinding>(context, attributeSet), RefreshItemsListener {

    private lateinit var binding: FragmentRecentsBinding
    private var allRecentCalls = listOf<CallLogItem>()
    private var recentsAdapter: RecentCallsAdapter? = null

    private var searchQuery: String? = null
    private var recentsHelper = RecentsHelper(context)
    private val snapshot = RecentsSnapshot(context)
    // false while the list shows only what was seen the last time
    private var isLoaded = false
    private var isWholeLogLoaded = false
    private var isSnapshotShown = false
    private var dialPanel: DialPanel? = null
    private var dialResultsAdapter: DialResultsAdapter? = null
    private var dialSearchJob: Job? = null

    override fun onFinishInflate() {
        super.onFinishInflate()
        binding = FragmentRecentsBinding.bind(this)
        innerBinding = RecentsInnerBinding(binding)
    }

    override fun setupFragment() {
        val placeholderResId = if (context.hasPermission(PERMISSION_READ_CALL_LOG)) {
            R.string.no_previous_calls
        } else {
            R.string.could_not_access_the_call_history
        }

        binding.recentsPlaceholder.text = context.getString(placeholderResId)
        binding.recentsPlaceholder2.apply {
            underlineText()
            setOnClickListener {
                requestCallLogPermission()
            }
        }

        setupDialPanel()
        showSnapshot()
    }

    private fun showSnapshot() {
        if (allRecentCalls.isNotEmpty() || !context.hasPermission(PERMISSION_READ_CALL_LOG)) return
        val rows = snapshot.read()
        if (rows.isEmpty()) return
        isSnapshotShown = true
        gotRecents(rows.map { it.call }, rows.mapNotNull { row -> row.contact?.let { row.call.id to it } }.toMap())
    }

    private fun saveSnapshot() {
        val activity = activity as? MainActivity ?: return
        if (!isWholeLogLoaded || !activity.areContactsLoaded) return
        val calls = allRecentCalls.filterIsInstance<RecentCall>()
        ensureBackgroundThread {
            snapshot.write(calls.take(RecentsSnapshot.ROWS).map { call ->
                RecentsSnapshot.Row(call, activity.findCachedContact(call.phoneNumber)?.let { RowContact.of(context, it, call.phoneNumber) })
            })
        }
    }

    /** Whether the last seen calls fill the screen, so there is no hurry with the real ones. */
    fun isShowingLastSeen() = isSnapshotShown && !isLoaded

    fun arePhotosReady() = (recentsAdapter?.pendingPhotos ?: 0) <= 0

    fun firstShowFinished() {
        recentsAdapter?.isFirstShow = false
    }

    private fun hasCalls() = allRecentCalls.isNotEmpty() || (!isLoaded && (recentsAdapter?.itemCount ?: 0) > 0)

    private fun setupDialPanel() {
        val activity = activity as MainActivity
        dialPanel = DialPanel(
            activity = activity,
            binding = binding.dialPanel,
            onTextChanged = ::searchDialed,
            onRedial = {
                val lastNumber = allRecentCalls.filterIsInstance<RecentCall>().firstOrNull { !it.isUnknownNumber }?.phoneNumber
                if (lastNumber != null) setDialNumber(lastNumber)
            },
            onMenu = { activity.launchSettings() }
        ).apply {
            if (!context.config.openDialPadAtLaunch) collapse()
        }

        dialResultsAdapter = DialResultsAdapter(
            activity = activity,
            onClick = { activity.runQuickAction(context.config.tapAction, ActionTarget.of(it)) },
            onPhoto = { activity.runQuickAction(context.config.photoAction, ActionTarget.of(it)) },
            onLongClick = { activity.runQuickAction(QuickAction.MENU, ActionTarget.of(it)) },
            onCard = { activity.runQuickAction(QuickAction.VIEW_CONTACT, ActionTarget.of(it)) }
        )
        binding.dialResults.adapter = dialResultsAdapter

        SwipeActions.attach(activity, binding.dialResults) { dialResultsAdapter?.getItem(it)?.let(ActionTarget::of) }
        SwipeActions.attach(activity, binding.recentsList) { position ->
            recentsAdapter?.getCall(position)?.let(::targetOf)
        }

        // make room for the list when the user starts browsing it
        val hideOnDrag = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && recyclerView.scrollState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    recyclerView.post { dialPanel?.collapse() }
                }
            }
        }
        binding.recentsList.addOnScrollListener(hideOnDrag)
        binding.dialResults.addOnScrollListener(hideOnDrag)

        activity.takeDialNumber()?.let { setDialNumber(it) }
    }

    private fun targetOf(call: RecentCall) = ActionTarget.of(call, findContactByCall(call))

    fun getCallsOf(numbers: List<String>): List<RecentCall> {
        val keys = numbers.map { DialSearch.numberKey(it) }.toSet()
        return allRecentCalls.filterIsInstance<RecentCall>()
            .flatMap { it.groupedCalls ?: listOf(it) }
            .filter { DialSearch.numberKey(it.phoneNumber) in keys }
            .map { it.copy(groupedCalls = null) }
            .sortedByDescending { it.startTS }
    }

    fun contactsChanged() {
        recentsAdapter?.contactsChanged()
        saveSnapshot()
        dialPanel?.number?.takeIf { it.isNotEmpty() }?.let { searchDialed(it) }
    }

    fun resizeKeypad() {
        dialPanel?.startResizing()
    }

    fun setDialNumber(number: String) {
        dialPanel?.setNumber(number)
    }

    /** Returns true when there was something typed to clear. */
    fun clearDialed(): Boolean {
        val panel = dialPanel ?: return false
        if (panel.stopResizing()) return true
        if (panel.number.isEmpty()) return false
        panel.clear()
        return true
    }

    private fun searchDialed(text: String) {
        dialSearchJob?.cancel()
        finishActMode()
        if (text.isEmpty()) {
            binding.dialResults.beGone()
            if (hasCalls()) binding.recentsList.beVisible()
            showOrHidePlaceholder(isLoaded && !hasCalls())
            binding.recentsPlaceholder.text = context.getString(R.string.no_previous_calls)
            return
        }

        val activity = activity as MainActivity
        val contacts = activity.cachedContacts.toList()
        val recents = allRecentCalls.filterIsInstance<RecentCall>()
        dialSearchJob = activity.lifecycleScope.launch {
            val results = withContext(Dispatchers.Default) { DialSearch(context).search(text, contacts, recents) }
            dialResultsAdapter?.submit(results)
            binding.dialResults.scrollToPosition(0)
            binding.recentsList.beInvisible()
            binding.dialResults.beVisibleIf(results.isNotEmpty())
            binding.recentsPlaceholder.text = context.getString(R.string.no_match)
            binding.recentsPlaceholder.beVisibleIf(results.isEmpty())
        }
    }

    override fun setupColors(textColor: Int, primaryColor: Int, properPrimaryColor: Int) {
        binding.recentsPlaceholder.setTextColor(textColor)
        binding.recentsPlaceholder2.setTextColor(properPrimaryColor)
        dialPanel?.setColors(textColor)

        recentsAdapter?.apply {
            updateTextColor(textColor)
            initDrawables()
        }
    }

    override fun refreshItems(invalidate: Boolean, callback: (() -> Unit)?) {
        if (invalidate) {
            allRecentCalls = emptyList()
            isLoaded = false
            isWholeLogLoaded = false
        }

        // a shorter list first would only change the counts of calls there and back
        if (isShowingLastSeen()) {
            refreshCallLog(loadAll = true, callback = callback)
            return
        }

        refreshCallLog(loadAll = false) {
            binding.recentsList.runAfterAnimations {
                refreshCallLog(loadAll = true)
            }
        }
    }

    override fun onSearchClosed() {
        searchQuery = null
        if (!isLoaded) return
        showOrHidePlaceholder(allRecentCalls.isEmpty())
        recentsAdapter?.updateItems(allRecentCalls)
    }

    override fun onSearchQueryChanged(text: String) {
        searchQuery = text
        // selecting the tab comes here too, before there is anything to search in
        if (text.isNotEmpty() || isLoaded) updateSearchResult()
    }

    @Suppress("UNCHECKED_CAST")
    private fun updateSearchResult() {
        ensureBackgroundThread {
            val fixedText = searchQuery!!.trim().replace("\\s+".toRegex(), " ")
            val recentCalls = allRecentCalls
                .filterIsInstance<RecentCall>()
                .filter {
                    it.name.contains(fixedText, true) || it.doesContainPhoneNumber(fixedText)
                }
                .sortedWith(
                    compareByDescending<RecentCall> { it.dayCode }
                        .thenByDescending { it.name.startsWith(fixedText, true) }
                        .thenByDescending { it.startTS }
                )

            prepareCallLog(recentCalls) {
                activity?.runOnUiThread {
                    showOrHidePlaceholder(recentCalls.isEmpty())
                    recentsAdapter?.updateItems(it, fixedText)
                }
            }
        }
    }

    private fun requestCallLogPermission() {
        activity?.handlePermission(PERMISSION_READ_CALL_LOG) {
            if (it) {
                binding.recentsPlaceholder.text = context.getString(R.string.no_previous_calls)
                binding.recentsPlaceholder2.beGone()
                refreshCallLog()
            }
        }
    }

    private fun showOrHidePlaceholder(show: Boolean) {
        if (show && !binding.progressIndicator.isVisible()) {
            binding.recentsPlaceholder.beVisible()
        } else {
            binding.recentsPlaceholder.beGone()
        }
    }

    private fun gotRecents(recents: List<CallLogItem>, seenContacts: Map<Int, RowContact> = emptyMap()) {
        binding.progressIndicator.hide()
        val isDialing = !dialPanel?.number.isNullOrEmpty()
        if (recents.isEmpty()) {
            binding.apply {
                if (!isDialing) showOrHidePlaceholder(true)
                recentsPlaceholder2.beGoneIf(context.hasPermission(PERMISSION_READ_CALL_LOG))
                recentsList.beGone()
            }
        } else {
            binding.apply {
                if (!isDialing) showOrHidePlaceholder(false)
                recentsPlaceholder2.beGone()
                if (!isDialing) recentsList.beVisible()
            }

            if (binding.recentsList.adapter == null) {
                recentsAdapter = RecentCallsAdapter(
                    activity = activity as SimpleActivity,
                    recyclerView = binding.recentsList,
                    refreshItemsListener = this,
                    itemDelete = { deleted ->
                        allRecentCalls = allRecentCalls.filter { it !in deleted }
                    },
                    itemClick = { activity?.runQuickAction(context.config.tapAction, targetOf(it as RecentCall)) },
                    photoClick = { activity?.runQuickAction(context.config.photoAction, targetOf(it)) },
                    cardClick = { activity?.runQuickAction(QuickAction.VIEW_CONTACT, targetOf(it)) }
                )

                recentsAdapter?.isFirstShow = seenContacts.isNotEmpty()
                recentsAdapter?.seenContacts = seenContacts
                binding.recentsList.adapter = recentsAdapter
                recentsAdapter?.updateItems(recents)
            } else {
                recentsAdapter?.updateItems(recents)
            }
        }
    }

    private fun refreshCallLog(loadAll: Boolean = false, callback: (() -> Unit)? = null) {
        getRecentCalls(loadAll) {
            allRecentCalls = it
            isLoaded = true
            if (loadAll) {
                isWholeLogLoaded = true
                saveSnapshot()
            }
            if (searchQuery.isNullOrEmpty()) {
                activity?.runOnUiThread { gotRecents(it) }
            } else {
                updateSearchResult()
            }

            callback?.invoke()
        }
    }

    private fun getRecentCalls(loadAll: Boolean, callback: (List<CallLogItem>) -> Unit) {
        val queryCount = if (loadAll) Int.MAX_VALUE else RecentsHelper.QUERY_LIMIT
        val existingRecentCalls = allRecentCalls.filterIsInstance<RecentCall>()

        with(recentsHelper) {
            if (context.config.groupSubsequentCalls) {
                getGroupedRecentCalls(existingRecentCalls, queryCount) {
                    prepareCallLog(it, callback)
                }
            } else {
                getRecentCalls(existingRecentCalls, queryCount) {
                    prepareCallLog(it, callback)
                }
            }
        }
    }

    private fun prepareCallLog(calls: List<RecentCall>, callback: (List<CallLogItem>) -> Unit) {
        if (calls.isEmpty()) {
            callback(emptyList())
            return
        }

        LoadedContacts.get(context) { contacts ->
            ensureBackgroundThread {
                val privateContacts = getPrivateContacts()
                val updatedCalls = updateNamesIfEmpty(
                    calls = maybeFilterPrivateCalls(calls, privateContacts),
                    contacts = contacts,
                    privateContacts = privateContacts
                )

                // every row shows its own day, so there are no date headers
                callback(updatedCalls)
            }
        }
    }

    private fun getPrivateContacts(): ArrayList<Contact> {
        val privateCursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        return MyContactsContentProvider.getContacts(context, privateCursor)
    }

    private fun maybeFilterPrivateCalls(calls: List<RecentCall>, privateContacts: List<Contact>): List<RecentCall> {
        val ignoredSources = context.baseConfig.ignoredContactSources
        return if (SMT_PRIVATE in ignoredSources) {
            val privateNumbers = privateContacts.flatMap { it.phoneNumbers }.map { it.value }
            calls.filterNot { it.phoneNumber in privateNumbers }
        } else {
            calls
        }
    }

    private fun updateNamesIfEmpty(calls: List<RecentCall>, contacts: List<Contact>, privateContacts: List<Contact>): List<RecentCall> {
        if (calls.isEmpty()) return mutableListOf()

        val contactsWithNumbers = contacts.filter { it.phoneNumbers.isNotEmpty() }
        return calls.map { call ->
            if (call.phoneNumber == call.name) {
                val privateContact = privateContacts.firstOrNull { it.doesContainPhoneNumber(call.phoneNumber) }
                val contact = contactsWithNumbers.firstOrNull { it.phoneNumbers.first().normalizedNumber == call.phoneNumber }

                when {
                    privateContact != null -> withUpdatedName(call = call, name = privateContact.getNameToDisplay())
                    contact != null -> withUpdatedName(call = call, name = contact.getNameToDisplay())
                    else -> call
                }
            } else {
                call
            }
        }
    }

    private fun withUpdatedName(call: RecentCall, name: String): RecentCall {
        return call.copy(
            name = name,
            groupedCalls = call.groupedCalls
                ?.map { it.copy(name = name) }
                ?.toMutableList()
                ?.ifEmpty { null }
        )
    }

    private fun findContactByCall(recentCall: RecentCall): Contact? {
        return (activity as MainActivity).findCachedContact(recentCall.phoneNumber)
    }
}
