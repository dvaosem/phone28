package org.fossify.phone.adapters

import android.annotation.SuppressLint
import android.graphics.drawable.Drawable
import android.provider.CallLog.Calls
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.TextUtils
import android.util.TypedValue
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.SimpleItemAnimator
import com.bumptech.glide.Glide
import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.geocoding.PhoneNumberOfflineGeocoder
import org.fossify.commons.adapters.MyRecyclerViewListAdapter
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.addBlockedNumber
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.adjustForContrast
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.formatDateOrTime
import org.fossify.commons.extensions.formatPhoneNumber
import org.fossify.commons.extensions.formatTime
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.highlightTextPart
import org.fossify.commons.extensions.launchSendSMSIntent
import org.fossify.commons.extensions.setupViewBackground
import org.fossify.commons.helpers.PERMISSION_WRITE_CALL_LOG
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isNougatPlus
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.views.MyRecyclerView
import org.fossify.phone.R
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.databinding.ItemRecentCallBinding
import org.fossify.phone.databinding.ItemRecentsDateBinding
import org.fossify.phone.dialogs.ShowGroupedCallsDialog
import org.fossify.phone.extensions.areMultipleSIMsAvailable
import org.fossify.phone.extensions.callContactWithSimWithConfirmationCheck
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.getDayCode
import org.fossify.phone.extensions.getReadableColor
import org.fossify.phone.extensions.startAddContactIntent
import org.fossify.phone.extensions.startContactDetailsIntent
import org.fossify.phone.helpers.RecentsHelper
import org.fossify.phone.interfaces.RefreshItemsListener
import org.fossify.phone.models.CallLogItem
import org.fossify.phone.models.RecentCall
import org.fossify.phone.models.RowContact
import org.joda.time.DateTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecentCallsAdapter(
    activity: SimpleActivity,
    recyclerView: MyRecyclerView,
    private val refreshItemsListener: RefreshItemsListener?,
    private val itemDelete: (List<RecentCall>) -> Unit = {},
    itemClick: (Any) -> Unit,
    private val photoClick: (RecentCall) -> Unit = {},
    private val cardClick: (RecentCall) -> Unit = {}
) : MyRecyclerViewListAdapter<CallLogItem>(activity, recyclerView, RecentCallsDiffCallback(), itemClick) {

    private lateinit var outgoingCallIcon: Drawable
    private lateinit var incomingCallIcon: Drawable
    private lateinit var incomingMissedCallIcon: Drawable
    var fontSize: Float = activity.getTextSize()
    private val areMultipleSIMsAvailable = activity.areMultipleSIMsAvailable()
    private var missedCallColor = activity.getReadableColor(R.color.color_missed_call)
    private var secondaryTextColor = textColor.adjustAlpha(0.6f)
    private var textToHighlight = ""
    private var phoneNumberUtilInstance: PhoneNumberUtil = PhoneNumberUtil.getInstance()
    private var phoneNumberOfflineGeocoderInstance: PhoneNumberOfflineGeocoder = PhoneNumberOfflineGeocoder.getInstance()
    private val homeRegion = activity.getSystemService(TelephonyManager::class.java)?.simCountryIso
        ?.takeIf { it.isNotBlank() }?.uppercase(Locale.US) ?: Locale.getDefault().country
    private val cachedShortNumbers = HashMap<String, String>()
    private val cachedLocations = HashMap<String, String>()
    private val cachedSimColors = HashMap<Pair<Int,Int>, Int>()

    // what the rows on the screen show about their contacts
    private val shownContacts = HashMap<Int, RowContact?>()

    /** Contacts of the rows as they were last seen, used until the real ones are loaded. */
    var seenContacts: Map<Int, RowContact> = emptyMap()

    /** Until the first picture of the app is complete the photos do not fade in and are counted. */
    var isFirstShow = false
    var pendingPhotos = 0
        private set

    init {
        initDrawables()
        setupDragListener(true)
        setHasStableIds(true)
        (recyclerView.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    override fun getActionMenuId() = R.menu.cab_recent_calls

    override fun prepareActionMode(menu: Menu) {
        val hasMultipleSIMs = activity.areMultipleSIMsAvailable()
        val selectedItems = getSelectedItems()
        val isOneItemSelected = selectedItems.size == 1
        val selectedNumber = "tel:${getSelectedPhoneNumber()}"

        menu.apply {
            findItem(R.id.cab_call_sim_1).isVisible = hasMultipleSIMs && isOneItemSelected
            findItem(R.id.cab_call_sim_2).isVisible = hasMultipleSIMs && isOneItemSelected
            findItem(R.id.cab_remove_default_sim).isVisible = isOneItemSelected && (activity.config.getCustomSIM(selectedNumber) ?: "") != ""

            findItem(R.id.cab_block_number).title = activity.getString(R.string.block_number)
            findItem(R.id.cab_block_number).isVisible = isNougatPlus()
            findItem(R.id.cab_add_number).isVisible = isOneItemSelected
            findItem(R.id.cab_copy_number).isVisible = isOneItemSelected
            findItem(R.id.cab_show_call_details).isVisible = isOneItemSelected
            findItem(R.id.cab_view_details).isVisible = isOneItemSelected && findContactByCall(selectedItems.first()) != null
        }
    }

    override fun actionItemPressed(id: Int) {
        if (selectedKeys.isEmpty()) {
            return
        }

        when (id) {
            R.id.cab_call_sim_1 -> callContact(true)
            R.id.cab_call_sim_2 -> callContact(false)
            R.id.cab_remove_default_sim -> removeDefaultSIM()
            R.id.cab_block_number -> askConfirmBlock()
            R.id.cab_add_number -> addNumberToContact()
            R.id.cab_send_sms -> sendSMS()
            R.id.cab_show_call_details -> showCallDetails()
            R.id.cab_copy_number -> copyNumber()
            R.id.cab_remove -> askConfirmRemove()
            R.id.cab_select_all -> selectAll()
            R.id.cab_view_details -> launchContactDetailsIntent(findContactByCall(getSelectedItems().first()))
        }
    }

    override fun getItemId(position: Int) = currentList[position].getItemId().toLong()

    override fun getSelectableItemCount() = currentList.filterIsInstance<RecentCall>().size

    override fun getIsItemSelectable(position: Int) = currentList.getOrNull(position) is RecentCall

    override fun getItemSelectionKey(position: Int) = currentList.getOrNull(position)?.getItemId()

    override fun getItemKeyPosition(key: Int) = currentList.indexOfFirst { it.getItemId() == key }

    override fun onActionModeCreated() {}

    override fun onActionModeDestroyed() {}

    override fun getItemViewType(position: Int): Int {
        return when (currentList[position]) {
            is CallLogItem.Date -> VIEW_TYPE_DATE
            is RecentCall -> VIEW_TYPE_CALL
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val viewHolder = when (viewType) {
            VIEW_TYPE_DATE -> RecentCallDateViewHolder(
                ItemRecentsDateBinding.inflate(layoutInflater, parent, false)
            )

            VIEW_TYPE_CALL -> RecentCallViewHolder(
                ItemRecentCallBinding.inflate(layoutInflater, parent, false)
            )

            else -> throw IllegalArgumentException("Unknown view type: $viewType")
        }

        return viewHolder
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val callRecord = currentList[position]
        when (holder) {
            is RecentCallDateViewHolder -> holder.bind(callRecord as CallLogItem.Date)
            is RecentCallViewHolder -> holder.bind(callRecord as RecentCall)
        }

        bindViewHolder(holder)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        if (!activity.isDestroyed && !activity.isFinishing) {
            if (holder is RecentCallViewHolder) {
                Glide.with(activity).clear(holder.binding.itemRecentsImage)
            }
        }
    }

    override fun submitList(list: List<CallLogItem>?) {
        val layoutManager = recyclerView.layoutManager!!
        val recyclerViewState = layoutManager.onSaveInstanceState()
        super.submitList(list) {
            layoutManager.onRestoreInstanceState(recyclerViewState)
        }
    }

    fun initDrawables() {
        missedCallColor = activity.getReadableColor(R.color.color_missed_call)
        secondaryTextColor = textColor.adjustAlpha(0.6f)

        val outgoingCallColor = activity.getReadableColor(R.color.color_outgoing_call)
        val incomingCallColor = activity.getReadableColor(R.color.color_incoming_call)
        outgoingCallIcon = resources.getColoredDrawableWithColor(R.drawable.ic_call_made_vector, outgoingCallColor)
        incomingCallIcon = resources.getColoredDrawableWithColor(R.drawable.ic_call_received_vector, incomingCallColor)
        incomingMissedCallIcon = resources.getColoredDrawableWithColor(R.drawable.ic_call_missed_vector, missedCallColor)
    }

    private fun callContact(useSimOne: Boolean) {
        val phoneNumber = getSelectedPhoneNumber() ?: return
        val name = getSelectedName() ?: return

        activity.callContactWithSimWithConfirmationCheck(phoneNumber, name, useSimOne)
    }

    private fun removeDefaultSIM() {
        val phoneNumber = getSelectedPhoneNumber() ?: return
        activity.config.removeCustomSIM(phoneNumber)
        finishActMode()
    }

    private fun askConfirmBlock() {
        val numbers = TextUtils.join(", ", getSelectedItems().distinctBy { it.phoneNumber }.map { it.phoneNumber })
        val baseString = R.string.block_confirmation
        val question = String.format(resources.getString(baseString), numbers)

        ConfirmationDialog(activity, question) {
            blockNumbers()
        }
    }

    private fun blockNumbers() {
        if (selectedKeys.isEmpty()) {
            return
        }

        val callsToBlock = getSelectedItems()
        ensureBackgroundThread {
            callsToBlock.map { it.phoneNumber }.forEach { number ->
                activity.addBlockedNumber(number)
            }

            val recentCalls = currentList.toMutableList().also { it.removeAll(callsToBlock) }
            activity.runOnUiThread {
                submitList(recentCalls)
                finishActMode()
            }
        }
    }

    private fun addNumberToContact() {
        val phoneNumber = getSelectedPhoneNumber() ?: return
        (activity as SimpleActivity).startAddContactIntent(phoneNumber)
    }

    private fun sendSMS() {
        val numbers = getSelectedItems().map { it.phoneNumber }
        val recipient = TextUtils.join(";", numbers)
        activity.launchSendSMSIntent(recipient)
    }

    private fun showCallDetails() {
        val recentCall = getSelectedItems().firstOrNull() ?: return
        val recentCalls = recentCall.groupedCalls ?: listOf(recentCall)
        ShowGroupedCallsDialog(activity, recentCalls)
    }

    private fun copyNumber() {
        val recentCall = getSelectedItems().firstOrNull() ?: return
        activity.copyToClipboard(recentCall.phoneNumber)
        finishActMode()
    }

    private fun askConfirmRemove() {
        (activity as? MainActivity)?.let { main ->
            val ids = getSelectedItems().flatMap { call -> listOf(call.id) + call.groupedCalls.orEmpty().map { it.id } }.distinct()
            finishActMode()
            main.deleteCalls(ids)
            return
        }
        val count = getSelectedItems().sumOf { it.groupedCalls?.size ?: 1 }
        val message = activity.getString(R.string.remove_confirmation) + "\n\n" + activity.getString(R.string.calls_will_be_deleted, count)
        ConfirmationDialog(activity, message) {
            activity.handlePermission(PERMISSION_WRITE_CALL_LOG) {
                removeRecents()
            }
        }
    }

    private fun removeRecents() {
        if (selectedKeys.isEmpty()) {
            return
        }

        val callsToRemove = getSelectedItems()
        val idsToRemove = ArrayList<Int>()
        callsToRemove.forEach {
            idsToRemove.add(it.id)
            it.groupedCalls?.mapTo(idsToRemove) { call -> call.id }
        }

        RecentsHelper(activity).removeRecentCalls(idsToRemove) {
            itemDelete(callsToRemove)
            val recentCalls = currentList.toMutableList().also { it.removeAll(callsToRemove) }
            activity.runOnUiThread {
                refreshItemsListener?.refreshItems()
                submitList(recentCalls)
                finishActMode()
            }
        }
    }

    private fun findContactByCall(recentCall: RecentCall): Contact? {
        return (activity as? MainActivity)?.findCachedContact(recentCall.phoneNumber)
    }

    private fun getRowContact(call: RecentCall): RowContact? {
        val main = activity as? MainActivity ?: return null
        val contact = main.findCachedContact(call.phoneNumber) ?: return if (main.areContactsLoaded) null else seenContacts[call.id]
        return RowContact.of(activity, contact, call.phoneNumber)
    }

    /** Touches only the rows that will look different, so nothing blinks. */
    fun contactsChanged() {
        currentList.forEachIndexed { index, item ->
            if (item is RecentCall && item.id in shownContacts && shownContacts[item.id] != getRowContact(item)) notifyItemChanged(index)
        }
    }

    private fun launchContactDetailsIntent(contact: Contact?) {
        if (contact != null) {
            activity.startContactDetailsIntent(contact)
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    fun updateItems(newItems: List<CallLogItem>, highlightText: String = "") {
        if (textToHighlight != highlightText) {
            textToHighlight = highlightText
            submitList(newItems) {
                recyclerView.post {
                    notifyDataSetChanged()
                }
            }
            finishActMode()
        } else {
            submitList(newItems)
        }
    }

    private fun getSelectedItems() = currentList.filterIsInstance<RecentCall>()
        .filter { selectedKeys.contains(it.getItemId()) }

    private fun getSelectedPhoneNumber() = getSelectedItems().firstOrNull()?.phoneNumber

    private fun getSelectedName() = getSelectedItems().firstOrNull()?.name

    /** The call on a row, or null while rows are being selected or when the caller hid the number. */
    fun getCall(position: Int): RecentCall? {
        if (actModeCallback.isSelectable) return null
        return (currentList.getOrNull(position) as? RecentCall)?.takeIf { !it.isUnknownNumber }
    }

    private inner class RecentCallViewHolder(val binding: ItemRecentCallBinding) : ViewHolder(binding.root) {
        fun bind(call: RecentCall) = bindView(
            item = call,
            allowSingleClick = refreshItemsListener != null && !call.isUnknownNumber,
            allowLongClick = refreshItemsListener != null && !call.isUnknownNumber
        ) { _, _ ->
            binding.apply {
                root.setupViewBackground(activity)

                val currentFontSize = fontSize
                val smallFontSize = currentFontSize * 0.9f
                val isDetail = refreshItemsListener == null
                itemRecentsHolder.isSelected = selectedKeys.contains(call.id)
                val matchingContact = getRowContact(call)
                shownContacts[call.id] = matchingContact
                val name = matchingContact?.name ?: call.name
                val isNameless = name == call.phoneNumber
                val shownNumber = if (activity.config.formatPhoneNumbers) call.phoneNumber.formatPhoneNumber() else call.phoneNumber
                val shouldShowDuration = call.type != Calls.MISSED_TYPE && call.type != Calls.REJECTED_TYPE && call.duration > 0
                val nameToShow = if (isNameless) shownNumber else name

                itemRecentsName.apply {
                    text = if (textToHighlight.isNotEmpty() && nameToShow.contains(textToHighlight, true)) {
                        nameToShow.highlightTextPart(textToHighlight, properPrimaryColor)
                    } else {
                        nameToShow
                    }
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, currentFontSize * 1.12f)
                }

                itemRecentsCount.apply {
                    text = call.groupedCalls?.size?.toString().orEmpty()
                    setTextColor(secondaryTextColor)
                    beVisibleIf(call.groupedCalls != null)
                }

                itemRecentsCompany.apply {
                    val company = matchingContact?.company.orEmpty()
                    text = company
                    setTextColor(secondaryTextColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, smallFontSize)
                    val isShown = !isDetail && company.isNotEmpty() && company != name
                    itemRecentsCompanyRow.beVisibleIf(isShown)
                    itemRecentsDay.beVisibleIf(!isShown)
                }

                itemRecentsNumber.apply {
                    val info = when {
                        call.isUnknownNumber -> ""
                        isNameless -> getLocation(call.phoneNumber)
                        // the length of the call says more than the type of the number
                        shouldShowDuration && !isDetail -> getShortNumber(call.phoneNumber, shownNumber)
                        else -> {
                            val type = matchingContact?.type ?: call.specificType
                            "${getShortNumber(call.phoneNumber, shownNumber)}  $type".trim()
                        }
                    }
                    val duration = DateUtils.formatElapsedTime(call.duration.toLong()).removePrefix("0")
                    text = if (shouldShowDuration) listOf(info, duration).filter { it.isNotEmpty() }.joinToString(" · ") else info
                    setTextColor(secondaryTextColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, smallFontSize)
                }

                itemRecentsDateTime.apply {
                    text = call.startTS.formatTime(activity)
                    setTextColor(if (call.type == Calls.MISSED_TYPE) missedCallColor else secondaryTextColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, smallFontSize)
                }

                arrayOf(itemRecentsDay, itemRecentsCompanyDay).forEach {
                    it.text = getDayLabel(call)
                    it.setTextColor(secondaryTextColor)
                    it.setTextSize(TypedValue.COMPLEX_UNIT_PX, smallFontSize)
                }

                itemRecentsSim.beVisibleIf(areMultipleSIMsAvailable && call.simID != -1)
                if (areMultipleSIMsAvailable && call.simID != -1) {
                    itemRecentsSimImage.applyColorFilter(secondaryTextColor)
                    itemRecentsSimId.setTextColor(secondaryTextColor)
                    itemRecentsSimId.text = call.simID.toString()
                    itemRecentsSim.contentDescription = "SIM ${call.simID}"
                }

                val onPhoto = if (isFirstShow && call.photoUri.isNotEmpty()) {
                    pendingPhotos++
                    fun() { pendingPhotos-- }
                } else {
                    null
                }
                SimpleContactsHelper(root.context).loadContactImage(call.photoUri, itemRecentsImage, name, onFinished = onPhoto)
                itemRecentsImage.beVisibleIf(!isDetail)
                itemRecentsImage.setOnClickListener {
                    if (actModeCallback.isSelectable) viewClicked(call) else if (!call.isUnknownNumber) photoClick(call)
                }
                itemRecentsImage.setOnLongClickListener {
                    viewLongClicked()
                    true
                }

                val drawable = when (call.type) {
                    Calls.OUTGOING_TYPE -> outgoingCallIcon
                    Calls.MISSED_TYPE, Calls.REJECTED_TYPE -> incomingMissedCallIcon
                    else -> incomingCallIcon
                }

                itemRecentsType.setImageDrawable(drawable)

                itemRecentsSeparator.beVisibleIf(!isDetail)
                itemRecentsCard.apply {
                    beVisibleIf(!isDetail)
                    setImageResource(if (matchingContact == null) R.drawable.ic_line_person_add else R.drawable.ic_line_card)
                    applyColorFilter(secondaryTextColor)
                    isEnabled = !call.isUnknownNumber
                    alpha = if (call.isUnknownNumber) 0.3f else 1f
                    setOnClickListener {
                        if (actModeCallback.isSelectable) viewClicked(call) else cardClick(call)
                    }
                }
            }
        }
    }

    // +421 900 123 456 -> 0900 123 456, so that the whole number fits next to the date
    private fun getShortNumber(number: String, fallback: String): String {
        if (!activity.config.formatPhoneNumbers) return fallback
        return cachedShortNumbers.getOrPut(number) {
            try {
                val parsed = phoneNumberUtilInstance.parse(number, homeRegion)
                val isHome = parsed.countryCode == phoneNumberUtilInstance.getCountryCodeForRegion(homeRegion)
                if (isHome && phoneNumberUtilInstance.isValidNumber(parsed)) {
                    phoneNumberUtilInstance.format(parsed, PhoneNumberUtil.PhoneNumberFormat.NATIONAL)
                } else {
                    fallback
                }
            } catch (_: NumberParseException) {
                fallback
            }
        }
    }

    // country or region for numbers that are not in contacts
    private fun getLocation(number: String): String {
        return cachedLocations.getOrPut(number) {
            val locale = Locale.getDefault()
            try {
                val parsed = phoneNumberUtilInstance.parse(number, locale.country)
                phoneNumberOfflineGeocoderInstance.getDescriptionForNumber(parsed, locale).orEmpty()
            } catch (_: NumberParseException) {
                ""
            }
        }
    }

    private fun getDayLabel(call: RecentCall): String {
        val now = DateTime.now()
        return when (call.dayCode) {
            now.millis.getDayCode() -> activity.getString(R.string.today).lowercase()
            now.minusDays(1).millis.getDayCode() -> activity.getString(R.string.yesterday).lowercase()
            else -> {
                val skeleton = if (DateTime(call.startTS).year == now.year) "EEEdMMM" else "dMMMyyyy"
                val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
                SimpleDateFormat(pattern, Locale.getDefault()).format(Date(call.startTS))
            }
        }
    }

    private inner class RecentCallDateViewHolder(val binding: ItemRecentsDateBinding) : ViewHolder(binding.root) {
        fun bind(date: CallLogItem.Date) {
            binding.dateTextView.apply {
                setTextColor(secondaryTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.76f)

                val now = DateTime.now()
                text = when (date.dayCode) {
                    now.millis.getDayCode() -> activity.getString(R.string.today)
                    now.minusDays(1).millis.getDayCode() -> activity.getString(R.string.yesterday)
                    else -> date.timestamp.formatDateOrTime(
                        context = activity,
                        hideTimeOnOtherDays = true,
                        showCurrentYear = false
                    )
                }
            }
        }
    }

    companion object {
        private const val VIEW_TYPE_DATE = 0
        private const val VIEW_TYPE_CALL = 1
    }
}

class RecentCallsDiffCallback : DiffUtil.ItemCallback<CallLogItem>() {

    override fun areItemsTheSame(oldItem: CallLogItem, newItem: CallLogItem) = oldItem.getItemId() == newItem.getItemId()

    override fun areContentsTheSame(oldItem: CallLogItem, newItem: CallLogItem): Boolean {
        return when {
            oldItem is CallLogItem.Date && newItem is CallLogItem.Date -> oldItem.timestamp == newItem.timestamp && oldItem.dayCode == newItem.dayCode
            oldItem is RecentCall && newItem is RecentCall -> {
                oldItem.phoneNumber == newItem.phoneNumber &&
                        oldItem.name == newItem.name &&
                        oldItem.photoUri == newItem.photoUri &&
                        oldItem.startTS == newItem.startTS &&
                        oldItem.duration == newItem.duration &&
                        oldItem.type == newItem.type &&
                        oldItem.simID == newItem.simID &&
                        oldItem.specificNumber == newItem.specificNumber &&
                        oldItem.specificType == newItem.specificType &&
                        oldItem.isUnknownNumber == newItem.isUnknownNumber &&
                        // the ids too, a click works with the calls that the row was bound with
                        oldItem.groupedCalls?.map { it.id } == newItem.groupedCalls?.map { it.id }
            }

            else -> false
        }
    }
}
