package org.fossify.phone.activities

import org.fossify.phone.helpers.LoadedContacts
import android.provider.CallLog
import android.provider.ContactsContract
import android.os.Looper
import android.os.SystemClock
import android.view.ViewTreeObserver
import android.database.ContentObserver
import org.fossify.phone.helpers.CallLogUndo
import org.fossify.phone.helpers.ContactsSync
import android.content.ContentValues
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
import androidx.viewpager.widget.ViewPager
import com.google.android.material.snackbar.Snackbar
import org.fossify.commons.dialogs.ChangeViewTypeDialog
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.dialogs.PermissionRequiredDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.*
import org.fossify.commons.models.RadioItem
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.BuildConfig
import org.fossify.phone.R
import org.fossify.phone.adapters.ViewPagerAdapter
import org.fossify.phone.databinding.ActivityMainBinding
import org.fossify.phone.dialogs.ChangeSortingDialog
import org.fossify.phone.dialogs.FilterContactSourcesDialog
import org.fossify.phone.dialogs.ShowGroupedCallsDialog
import org.fossify.phone.extensions.clearMissedCalls
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.handleFullScreenNotificationsPermission
import org.fossify.phone.extensions.launchCreateNewContactIntent
import org.fossify.phone.fragments.ContactsFragment
import org.fossify.phone.fragments.FavoritesFragment
import org.fossify.phone.fragments.MyViewPagerFragment
import org.fossify.phone.fragments.RecentsFragment
import org.fossify.phone.fragments.UpdateBar
import org.fossify.phone.helpers.DialSearch
import org.fossify.phone.helpers.RecentsHelper
import org.fossify.phone.helpers.tabsList
import org.fossify.phone.models.ActionTarget
import org.fossify.phone.models.Events
import org.fossify.phone.models.RecentCall
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode

class MainActivity : SimpleActivity() {
    override var isSearchBarEnabled = true
    
    private val binding by viewBinding(ActivityMainBinding::inflate)

    val updateBar by lazy { UpdateBar(this, binding.updateBar) }
    private val callLogHandler = Handler(Looper.getMainLooper())
    private val callLogObserver = object : ContentObserver(callLogHandler) {
        override fun onChange(selfChange: Boolean) {
            callLogHandler.removeCallbacksAndMessages(null)
            callLogHandler.postDelayed({ getRecentsFragment()?.refreshItems() }, CALL_LOG_DELAY_MS)
        }
    }
    private val contactsHandler = Handler(Looper.getMainLooper())
    private val contactsObserver = object : ContentObserver(contactsHandler) {
        // a synchronisation reports every contact, the list is loaded once they stop coming
        override fun onChange(selfChange: Boolean) {
            LoadedContacts.invalidate()
            contactsHandler.removeCallbacksAndMessages(null)
            contactsHandler.postDelayed({ contactsChanged() }, CONTACTS_DELAY_MS)
        }
    }
    private var pendingDialNumber: String? = null
    private var storedShowTabs = 0
    private var storedFontSize = 0
    private var storedStartNameWithSurname = false
    var cachedContacts = ArrayList<Contact>()
    private var contactsByNumber = HashMap<String, Contact>()

    @Volatile
    var areContactsLoaded = false
        private set
    private var isFirstPictureDrawn = false
    private var isEnterAnimationDone = false
    private var afterStart: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        appLaunched(BuildConfig.APPLICATION_ID)
        setupOptionsMenu()
        refreshMenuItems()
        setupEdgeToEdge(
            padTopSystem = listOf(binding.mainTabsHolder),
            padBottomImeAndSystem = listOf(binding.viewPager)
        )
        pendingDialNumber = getDialNumber(intent)

        EventBus.getDefault().register(this)

        if (isDefaultDialer()) {
            checkContactPermissions()

            if (!config.wasOverlaySnackbarConfirmed && !Settings.canDrawOverlays(this)) {
                val snackbar = Snackbar.make(
                    binding.mainHolder,
                    R.string.allow_displaying_over_other_apps,
                    Snackbar.LENGTH_INDEFINITE
                ).setAction(R.string.ok) {
                    config.wasOverlaySnackbarConfirmed = true
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                }

                snackbar.setBackgroundTint(getProperBackgroundColor().darkenColor())
                snackbar.setTextColor(getProperTextColor())
                snackbar.setActionTextColor(getProperTextColor())
                snackbar.show()
            }

            handleFullScreenNotificationsPermission { granted ->
                if (!granted) {
                    toast(org.fossify.commons.R.string.notifications_disabled)
                }
            }
        } else {
            launchSetDefaultDialerIntent()
        }

        if (isQPlus() && (config.blockUnknownNumbers || config.blockHiddenNumbers)) {
            setDefaultCallerIdApp()
        }

        setupTabs()
        Contact.sorting = config.sorting
        holdFirstPicture()
    }

    /** The launch screen stays until the first picture has its photos too, but never for long. */
    private fun holdFirstPicture() {
        val content = binding.root
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            private val start = SystemClock.uptimeMillis()

            override fun onPreDraw(): Boolean {
                val recents = getRecentsFragment()
                val isLate = SystemClock.uptimeMillis() - start > FIRST_PICTURE_MS
                if (recents?.arePhotosReady() == false && !isLate) {
                    content.postInvalidateOnAnimation()
                    return false
                }
                content.viewTreeObserver.removeOnPreDrawListener(this)
                recents?.firstShowFinished()
                isFirstPictureDrawn = true
                content.postDelayed({ startFinished() }, ENTER_ANIMATION_MS)
                if (isEnterAnimationDone) content.post { startFinished() }
                return true
            }
        })
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        isEnterAnimationDone = true
        if (isFirstPictureDrawn) startFinished()
    }

    private fun startFinished() {
        val action = afterStart ?: return
        afterStart = null
        if (!isDestroyed && !isFinishing) action()
    }

    override fun onResume() {
        super.onResume()
        if (storedShowTabs != config.showTabs) {
            config.lastUsedViewPagerPage = 0
            System.exit(0)
            return
        }

        updateMenuColors()
        updateTextColors(binding.viewPager)
        binding.mainCoordinator.setBackgroundColor(getProperBackgroundColor())
        setupTabColors()

        getAllFragments().forEach {
            it?.setupColors(getProperTextColor(), getProperPrimaryColor(), getProperPrimaryColor())
        }

        val configStartNameWithSurname = config.startNameWithSurname
        if (storedStartNameWithSurname != configStartNameWithSurname) {
            getContactsFragment()?.startNameWithSurnameChanged(configStartNameWithSurname)
            getFavoritesFragment()?.startNameWithSurnameChanged(configStartNameWithSurname)
            storedStartNameWithSurname = config.startNameWithSurname
        }

        if (!binding.mainMenu.isSearchOpen) {
            refreshItems()
        }

        val configFontSize = config.fontSize
        if (storedFontSize != configFontSize) {
            getAllFragments().forEach {
                it?.fontSizeChanged()
            }
        }

        checkShortcuts()
        updateBar.checkQuietly()
        if (binding.viewPager.adapter != null && isPhoneTab()) clearMissedCalls()
    }

    override fun onStart() {
        super.onStart()
        LoadedContacts.invalidate()
        // a finished call gets into the history a moment later than the user gets back here
        if (hasPermission(PERMISSION_READ_CALL_LOG)) {
            runCatching { contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, callLogObserver) }
        }
        if (hasPermission(PERMISSION_READ_CONTACTS)) {
            runCatching { contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, contactsObserver) }
        }
    }

    override fun onStop() {
        super.onStop()
        contentResolver.unregisterContentObserver(callLogObserver)
        callLogHandler.removeCallbacksAndMessages(null)
        contentResolver.unregisterContentObserver(contactsObserver)
        contactsHandler.removeCallbacksAndMessages(null)
    }

    override fun onPause() {
        super.onPause()
        storedShowTabs = config.showTabs
        storedStartNameWithSurname = config.startNameWithSurname
        config.lastUsedViewPagerPage = binding.viewPager.currentItem
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        // we don't really care about the result, the app can work without being the default Dialer too
        if (requestCode == REQUEST_CODE_SET_DEFAULT_DIALER) {
            checkContactPermissions()
        } else if (requestCode == REQUEST_CODE_SET_DEFAULT_CALLER_ID && resultCode != Activity.RESULT_OK) {
            toast(R.string.must_make_default_caller_id_app, length = Toast.LENGTH_LONG)
            baseConfig.blockUnknownNumbers = false
            baseConfig.blockHiddenNumbers = false
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openPhoneTab()
        if (intent.getBooleanExtra(EXTRA_RESIZE_KEYPAD, false)) getRecentsFragment()?.resizeKeypad()
        if (intent.getBooleanExtra(EXTRA_CHECK_UPDATE, false)) updateBar.checkNow()
        getDialNumber(intent)?.let { number ->
            getRecentsFragment()?.setDialNumber(number) ?: run { pendingDialNumber = number }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshItems()
    }

    override fun onBackPressedCompat(): Boolean {
        return if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
            true
        } else {
            isPhoneTab() && getRecentsFragment()?.clearDialed() == true
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        EventBus.getDefault().unregister(this)
    }

    private fun refreshMenuItems() {
        binding.mainMenu.beVisibleIf(!isPhoneTab())
        prepareMenu(binding.mainMenu.requireToolbar().menu)
    }

    private fun prepareMenu(menu: Menu) {
        val currentFragment = getCurrentFragment()
        menu.apply {
            findItem(R.id.sort).isVisible = currentFragment != getRecentsFragment()
            findItem(R.id.filter).isVisible = currentFragment != getRecentsFragment()
            findItem(R.id.cleanup).isVisible = currentFragment == getContactsFragment()
            findItem(R.id.sync_contacts).isVisible = currentFragment == getContactsFragment()
            findItem(R.id.create_new_contact).isVisible = currentFragment == getContactsFragment()
            findItem(R.id.change_view_type).isVisible = currentFragment == getFavoritesFragment()
            findItem(R.id.column_count).isVisible = currentFragment == getFavoritesFragment() && config.viewType == VIEW_TYPE_GRID
        }
    }

    private fun handleMenuItem(id: Int): Boolean {
        when (id) {
            R.id.create_new_contact -> launchCreateNewContactIntent()
            R.id.sort -> showSortingDialog(showCustomSorting = getCurrentFragment() is FavoritesFragment)
            R.id.filter -> showFilterDialog()
            R.id.cleanup -> startActivity(Intent(this, CleanupActivity::class.java))
            R.id.sync_contacts -> syncContacts()
            R.id.settings -> launchSettings()
            R.id.change_view_type -> changeViewType()
            R.id.column_count -> changeColumnCount()
            else -> return false
        }
        return true
    }

    private fun setupOptionsMenu() {
        binding.mainMenu.apply {
            requireToolbar().inflateMenu(R.menu.menu)
            toggleHideOnScroll(false)
            setupMenu()

            onSearchClosedListener = {
                getAllFragments().forEach {
                    it?.onSearchQueryChanged("")
                }
            }

            onSearchTextChangedListener = { text ->
                getCurrentFragment()?.onSearchQueryChanged(text)
            }

            requireToolbar().setOnMenuItemClickListener { handleMenuItem(it.itemId) }
        }
    }

    private fun changeColumnCount() {
        val items = ArrayList<RadioItem>()
        for (i in 1..CONTACTS_GRID_MAX_COLUMNS_COUNT) {
            items.add(RadioItem(i, resources.getQuantityString(R.plurals.column_counts, i, i)))
        }

        val currentColumnCount = config.contactsGridColumnCount
        RadioGroupDialog(this, ArrayList(items), currentColumnCount) {
            val newColumnCount = it as Int
            if (currentColumnCount != newColumnCount) {
                config.contactsGridColumnCount = newColumnCount
                getFavoritesFragment()?.columnCountChanged()
            }
        }
    }

    private fun changeViewType() {
        ChangeViewTypeDialog(this) {
            refreshMenuItems()
            getFavoritesFragment()?.refreshItems()
        }
    }

    private fun updateMenuColors() {
        binding.mainMenu.updateColors()
    }

    private fun checkContactPermissions() {
        handlePermission(PERMISSION_READ_CONTACTS) {
            initFragments()
        }
    }

    @SuppressLint("NewApi")
    private fun checkShortcuts() {
        val appIconColor = config.appIconColor
        if (isNougatMR1Plus() && config.lastHandledShortcutColor != appIconColor) {
            val launchDialpad = getLaunchDialpadShortcut(appIconColor)

            try {
                shortcutManager.dynamicShortcuts = listOf(launchDialpad)
                config.lastHandledShortcutColor = appIconColor
            } catch (ignored: Exception) {
            }
        }
    }

    @SuppressLint("NewApi")
    private fun getLaunchDialpadShortcut(appIconColor: Int): ShortcutInfo {
        val newEvent = getString(R.string.dialpad)
        val drawable = resources.getDrawable(R.drawable.shortcut_dialpad)
        (drawable as LayerDrawable).findDrawableByLayerId(R.id.shortcut_dialpad_background).applyColorFilter(appIconColor)
        val bmp = drawable.convertToBitmap()

        val intent = Intent(this, MainActivity::class.java)
        intent.action = Intent.ACTION_DIAL
        return ShortcutInfo.Builder(this, "launch_dialpad")
            .setShortLabel(newEvent)
            .setLongLabel(newEvent)
            .setIcon(Icon.createWithBitmap(bmp))
            .setIntent(intent)
            .build()
    }

    private fun setupTabColors() {
        val selectedColor = getProperTextColor()
        for (index in 0 until binding.mainTabsHolder.tabCount) {
            val isSelected = index == binding.viewPager.currentItem
            binding.mainTabsHolder.getTabAt(index)?.icon?.mutate()
                ?.setTint(if (isSelected) selectedColor else selectedColor.adjustAlpha(0.5f))
        }
        binding.mainTabsHolder.setSelectedTabIndicatorColor(getProperPrimaryColor())
        binding.mainTabsHolder.setBackgroundColor(getProperBackgroundColor())
    }

    private fun getVisibleTabs() = tabsList.filter { config.showTabs and it != 0 }

    private fun isPhoneTab() = getVisibleTabs().getOrNull(binding.viewPager.currentItem) == TAB_CALL_HISTORY

    private fun openPhoneTab() {
        val index = getVisibleTabs().indexOf(TAB_CALL_HISTORY)
        if (index >= 0) binding.mainTabsHolder.getTabAt(index)?.select()
    }

    private fun getDialNumber(intent: Intent?): String? {
        val data = intent?.dataString ?: return null
        val isDial = intent.action == Intent.ACTION_DIAL || intent.action == Intent.ACTION_VIEW
        return if (isDial && data.startsWith("tel:")) Uri.decode(data).substringAfter("tel:") else null
    }

    fun editNumber(number: String) {
        openPhoneTab()
        getRecentsFragment()?.setDialNumber(number)
    }

    fun getCallsOf(target: ActionTarget): List<RecentCall> {
        val numbers = target.contact?.phoneNumbers?.map { it.value } ?: listOfNotNull(target.number)
        return getRecentsFragment()?.getCallsOf(numbers).orEmpty()
    }

    fun showCallHistory(target: ActionTarget) {
        val calls = getCallsOf(target)
        if (calls.isEmpty()) toast(R.string.no_previous_calls) else ShowGroupedCallsDialog(this, calls)
    }

    /** Deletes at once, a mistake can be taken back for a few seconds. */
    fun deleteCalls(ids: List<Int>) {
        handlePermission(PERMISSION_WRITE_CALL_LOG) { granted ->
            if (!granted || ids.isEmpty()) return@handlePermission
            ensureBackgroundThread {
                val deleted = runCatching { CallLogUndo(this).delete(ids) }
                runOnUiThread {
                    refreshCalls()
                    deleted.onSuccess { offerUndo(it) }.onFailure { showErrorToast(it.toString()) }
                }
            }
        }
    }

    private fun offerUndo(rows: List<ContentValues>) {
        if (rows.isEmpty()) return
        showUndo(resources.getQuantityString(R.plurals.calls_deleted, rows.size, rows.size)) {
            ensureBackgroundThread {
                runCatching { CallLogUndo(this@MainActivity).restore(rows) }.onFailure { error -> runOnUiThread { showErrorToast(error.toString()) } }
                runOnUiThread { refreshCalls() }
            }
        }
    }

    fun showUndo(message: String, onUndo: () -> Unit) {
        if (isFinishing || isDestroyed) return
        Snackbar.make(binding.mainCoordinator, message, UNDO_MS).apply {
            findViewById<View>(R.id.dial_actions)?.takeIf { it.isShown }?.let { anchorView = it }
            setBackgroundTint(getProperTextColor())
            setTextColor(getProperBackgroundColor())
            setActionTextColor(getProperBackgroundColor())
            setAction(R.string.duplicates_undo) { onUndo() }
            show()
        }
    }

    fun refreshCalls() {
        getRecentsFragment()?.refreshItems(invalidate = true)
    }

    fun takeDialNumber() = pendingDialNumber.also { pendingDialNumber = null }

    fun findCachedContact(number: String): Contact? = contactsByNumber[DialSearch.numberKey(number)]

    private fun initFragments() {
        binding.viewPager.offscreenPageLimit = 2
        binding.viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrollStateChanged(state: Int) {}

            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {}

            override fun onPageSelected(position: Int) {
                binding.mainTabsHolder.getTabAt(position)?.select()
                getAllFragments().forEach {
                    it?.finishActMode()
                }
                refreshMenuItems()
            }
        })

        // selecting the proper tab sometimes glitches, add an extra selector to make sure we have it right
        binding.mainTabsHolder.onGlobalLayout {
            Handler().postDelayed({
                var wantedTab = getDefaultTab()

                // open the Recents tab if we got here by clicking a missed call notification
                if ((intent.action == Intent.ACTION_VIEW || intent.action == Intent.ACTION_DIAL) && config.showTabs and TAB_CALL_HISTORY > 0) {
                    wantedTab = getVisibleTabs().indexOf(TAB_CALL_HISTORY)
                }

                binding.mainTabsHolder.getTabAt(wantedTab)?.select()
                refreshMenuItems()
                if (isPhoneTab()) clearMissedCalls()
            }, 100L)
        }

        binding.viewPager.onGlobalLayout {
            refreshMenuItems()
        }
    }

    private fun setupTabs() {
        binding.viewPager.adapter = null
        binding.mainTabsHolder.removeAllTabs()
        getVisibleTabs().forEach { tab ->
            val (icon, label) = when (tab) {
                TAB_FAVORITES -> R.drawable.ic_line_star to R.string.favorites_tab
                TAB_CONTACTS -> R.drawable.ic_line_contacts to R.string.contacts_tab
                else -> R.drawable.ic_line_phone to R.string.call_history_tab
            }
            binding.mainTabsHolder.addTab(binding.mainTabsHolder.newTab().setIcon(icon).setContentDescription(label))
        }

        binding.mainTabsHolder.onTabSelectionChanged(
            tabUnselectedAction = {},
            tabSelectedAction = {
                getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                binding.viewPager.currentItem = it.position
                setupTabColors()
                if (isPhoneTab()) clearMissedCalls()
            }
        )

        binding.mainTabsHolder.beGoneIf(binding.mainTabsHolder.tabCount == 1)
        storedShowTabs = config.showTabs
        storedStartNameWithSurname = config.startNameWithSurname
    }

    private fun refreshItems() {
        if (isDestroyed || isFinishing) {
            return
        }

        binding.apply {
            if (viewPager.adapter == null) {
                viewPager.adapter = ViewPagerAdapter(this@MainActivity)
                viewPager.currentItem = getDefaultTab()
                viewPager.onGlobalLayout {
                    // the opening animation has the phone for itself when there is something to look at
                    val isStarting = !isFirstPictureDrawn && getRecentsFragment()?.isShowingLastSeen() == true
                    if (isStarting) afterStart = ::refreshFragments else refreshFragments()
                }
            } else {
                refreshFragments()
            }
        }
    }

    private fun syncContacts() {
        val isStarted = ContactsSync.request()
        toast(if (isStarted) R.string.sync_contacts_started else R.string.sync_contacts_failed, Toast.LENGTH_LONG)
    }

    /** Somebody else changed the contacts, what is being searched for stays. */
    private fun contactsChanged() {
        if (isDestroyed || isFinishing || binding.viewPager.adapter == null) return
        cacheContacts()
        listOf(getContactsFragment(), getFavoritesFragment()).forEach { fragment ->
            fragment?.refreshItems {
                if (binding.mainMenu.isSearchOpen && fragment === getCurrentFragment()) {
                    fragment.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }
        }
    }

    fun refreshFragments() {
        // the tab that is seen first goes first
        getRecentsFragment()?.refreshItems()
        cacheContacts()
        getContactsFragment()?.refreshItems()
        getFavoritesFragment()?.refreshItems()
    }

    private fun getAllFragments(): List<MyViewPagerFragment<*>?> = getVisibleTabs().map { tab ->
        when (tab) {
            TAB_CONTACTS -> getContactsFragment()
            TAB_FAVORITES -> getFavoritesFragment()
            else -> getRecentsFragment()
        }
    }

    private fun getCurrentFragment(): MyViewPagerFragment<*>? = getAllFragments().getOrNull(binding.viewPager.currentItem)

    private fun getContactsFragment(): ContactsFragment? = findViewById(R.id.contacts_fragment)

    private fun getFavoritesFragment(): FavoritesFragment? = findViewById(R.id.favorites_fragment)

    private fun getRecentsFragment(): RecentsFragment? = findViewById(R.id.recents_fragment)

    private fun getDefaultTab(): Int {
        val tabs = getVisibleTabs()
        if (config.defaultTab == TAB_LAST_USED) {
            return config.lastUsedViewPagerPage.takeIf { it < tabs.size } ?: 0
        }
        return tabs.indexOf(config.defaultTab).coerceAtLeast(0)
    }

    fun launchSettings() {
        hideKeyboard()
        startActivity(Intent(applicationContext, SettingsActivity::class.java))
    }

    private fun showSortingDialog(showCustomSorting: Boolean) {
        ChangeSortingDialog(this, showCustomSorting) {
            getFavoritesFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            getContactsFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }
        }
    }

    private fun showFilterDialog() {
        FilterContactSourcesDialog(this) {
            getFavoritesFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            getContactsFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            getRecentsFragment()?.refreshItems {
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }
        }
    }

    fun cacheContacts() {
        val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
        LoadedContacts.get(this) { contacts ->
            if (SMT_PRIVATE !in config.ignoredContactSources) {
                val privateContacts = MyContactsContentProvider.getContacts(this, privateCursor)
                if (privateContacts.isNotEmpty()) {
                    contacts.addAll(privateContacts)
                    contacts.sort()
                }
            }

            try {
                cachedContacts.clear()
                cachedContacts.addAll(contacts)
                val byNumber = HashMap<String, Contact>()
                contacts.forEach { contact ->
                    contact.phoneNumbers.forEach { byNumber.getOrPut(DialSearch.numberKey(it.value)) { contact } }
                }
                contactsByNumber = byNumber
                areContactsLoaded = true
                runOnUiThread { getRecentsFragment()?.contactsChanged() }
            } catch (ignored: Exception) {
            }
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun refreshCallLog(event: Events.RefreshCallLog) {
        getRecentsFragment()?.refreshItems(invalidate = true)
    }

    companion object {
        const val EXTRA_RESIZE_KEYPAD = "resize_keypad"
        const val EXTRA_CHECK_UPDATE = "check_update"
        private const val UNDO_MS = 8000
        private const val CALL_LOG_DELAY_MS = 500L
        private const val CONTACTS_DELAY_MS = 1000L
        private const val FIRST_PICTURE_MS = 400L
        private const val ENTER_ANIMATION_MS = 700L
    }
}
