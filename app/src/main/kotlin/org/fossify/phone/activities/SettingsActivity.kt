package org.fossify.phone.activities

import org.fossify.phone.helpers.PhoneBackup
import org.fossify.phone.helpers.BackupContent
import org.fossify.commons.helpers.PERMISSION_WRITE_CALL_LOG
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.extensions.getAlertDialogBuilder
import androidx.core.content.FileProvider
import java.io.OutputStream
import org.fossify.phone.databinding.SheetActionRowBinding
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.adjustAlpha
import androidx.annotation.StringRes
import androidx.annotation.DrawableRes
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.phone.extensions.shareApp
import org.fossify.phone.helpers.Updater
import org.fossify.phone.models.Events
import org.greenrobot.eventbus.EventBus
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDate
import java.util.Locale
import kotlin.reflect.KMutableProperty0
import kotlin.system.exitProcess
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.fossify.commons.activities.ManageBlockedNumbersActivity
import org.fossify.commons.dialogs.ChangeDateTimeFormatDialog
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.getSharedPrefs
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getFontSizeText
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.TAB_CALL_HISTORY
import org.fossify.commons.helpers.TAB_CONTACTS
import org.fossify.commons.helpers.TAB_FAVORITES
import org.fossify.commons.helpers.TAB_LAST_USED
import org.fossify.commons.helpers.isNougatPlus
import org.fossify.commons.helpers.isQPlus
import org.fossify.commons.helpers.isTiramisuPlus
import org.fossify.commons.models.RadioItem
import org.fossify.phone.R
import org.fossify.phone.databinding.ActivitySettingsBinding
import org.fossify.phone.dialogs.ExportCallHistoryDialog
import org.fossify.phone.dialogs.ManageVisibleTabsDialog
import org.fossify.phone.dialogs.TextDialog
import org.fossify.phone.extensions.areMultipleSIMsAvailable
import org.fossify.phone.extensions.canLaunchAccountsConfiguration
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.forSimCount
import org.fossify.phone.extensions.launchAccountsConfiguration
import org.fossify.phone.extensions.pickDefaultSim
import org.fossify.phone.helpers.DEFAULT_SIM_1
import org.fossify.phone.helpers.DEFAULT_SIM_2
import org.fossify.phone.helpers.DEFAULT_SIM_ASK
import org.fossify.phone.dialogs.ListSheet
import org.fossify.phone.helpers.RecentsHelper
import org.fossify.phone.helpers.Reminders
import org.fossify.phone.helpers.SettingsBackup
import org.fossify.phone.models.QuickAction
import org.fossify.phone.models.RecentCall
import org.fossify.phone.models.Skin

class SettingsActivity : SimpleActivity() {
    companion object {
        const val EXTRA_SECTION = "section"
        private const val CALL_HISTORY_FILE_TYPE = "application/json"
    }

    private val binding by viewBinding(ActivitySettingsBinding::inflate)
    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument(CALL_HISTORY_FILE_TYPE)) { uri ->
        if (uri != null) {
            runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(SettingsBackup.export(baseContext.getSharedPrefs()).toByteArray()) } }
                .onSuccess { toast(R.string.backup_saved) }
                .onFailure { showErrorToast(it.toString()) }
        }
    }

    private val saveAll = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) save(uri) { writeAll(it) }
    }

    private val saveContacts = registerForActivityResult(ActivityResultContracts.CreateDocument("text/x-vcard")) { uri ->
        if (uri != null) save(uri) { writeContacts(it) }
    }

    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) open(uri)
    }

    private val saveDocument = registerForActivityResult(ActivityResultContracts.CreateDocument(CALL_HISTORY_FILE_TYPE)) { uri ->
        if (uri != null) {
            toast(R.string.exporting)
            RecentsHelper(this).getRecentCalls(queryLimit = Int.MAX_VALUE) { recents ->
                exportCallHistory(recents, uri)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.settingsBar), padBottomSystem = listOf(binding.settingsNestedScrollview))
        binding.settingsBack.setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        setupCallingAccounts()
        setupUseEnglish()
        setupLanguage()
        setupManageBlockedNumbers()
        setupManageSpeedDial()
        setupChangeDateTimeFormat()
        setupManageShownTabs()
        setupDefaultTab()
        setupQuickActions()
        setupDialPadOpen()
        setupGroupSubsequentCalls()
        setupStartNameWithSurname()
        setupFormatPhoneNumbers()
        setupDialpadVibrations()
        setupDialpadNumbers()
        setupDialpadBeeps()
        setupShowCallConfirmation()
        setupDisableProximitySensor()
        setupDisableSwipeToAnswer()
        setupAlwaysShowFullscreen()
        setupCallHelp()
        setupReminders()
        setupApp()
        setupBackup()
        setupQuickReplies()
        setupCallsExport()
        updateTextColors(binding.settingsHolder)
        showSection()
    }

    private enum class Section(val view: (ActivitySettingsBinding) -> View, @StringRes val label: Int, @DrawableRes val icon: Int) {
        GENERAL({ it.sectionGeneral }, R.string.settings_general, R.drawable.ic_line_settings),
        CALLS({ it.sectionCalls }, R.string.settings_calls, R.drawable.ic_line_phone),
        GESTURES({ it.sectionGestures }, R.string.quick_actions, R.drawable.ic_line_swipe),
        DIALPAD({ it.sectionDialpad }, R.string.dialpad, R.drawable.ic_line_dialpad),
        BACKUP({ it.sectionBackup }, R.string.settings_backups, R.drawable.ic_line_backup),
        APP({ it.sectionApp }, R.string.settings_app, R.drawable.ic_line_info),
    }

    /** Without a section the screen is a list of them. */
    private fun showSection() {
        val section = Section.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_SECTION) }
        binding.settingsTitle.setText(section?.label ?: R.string.settings)
        binding.settingsTitle.setTextColor(getProperTextColor())
        binding.settingsBack.setColorFilter(getProperTextColor())
        binding.root.setBackgroundColor(getProperBackgroundColor())
        binding.settingsHub.beVisibleIf(section == null)
        Section.entries.forEach { it.view(binding).beVisibleIf(it == section) }
        if (section != null) return

        binding.settingsHub.removeAllViews()
        addHubRow(R.string.settings_look, R.drawable.ic_line_look, getString(Skin.labelOf(config.skin))) { startActivity(Intent(this, LookActivity::class.java)) }
        Section.entries.forEach { entry ->
            addHubRow(entry.label, entry.icon, "") { startActivity(Intent(this, SettingsActivity::class.java).putExtra(EXTRA_SECTION, entry.name)) }
        }
    }

    private fun addHubRow(@StringRes label: Int, @DrawableRes icon: Int, value: String, onClick: () -> Unit) {
        SheetActionRowBinding.inflate(layoutInflater, binding.settingsHub, true).apply {
            rowIcon.setImageResource(icon)
            rowIcon.setColorFilter(getProperPrimaryColor())
            rowLabel.setText(label)
            rowLabel.setTextColor(getProperTextColor())
            rowValue.text = value
            rowValue.setTextColor(getProperTextColor().adjustAlpha(0.65f))
            root.setOnClickListener { onClick() }
        }
    }

    private fun setupCallingAccounts() {
        binding.settingsCallingAccountsHolder.beVisibleIf(canLaunchAccountsConfiguration())
        binding.settingsCallingAccountsHolder.setOnClickListener { launchAccountsConfiguration() }
    }

    private fun setupUseEnglish() {
        binding.apply {
            settingsUseEnglishHolder.beVisibleIf((config.wasUseEnglishToggled || Locale.getDefault().language != "en") && !isTiramisuPlus())
            settingsUseEnglish.isChecked = config.useEnglish
            settingsUseEnglishHolder.setOnClickListener {
                settingsUseEnglish.toggle()
                config.useEnglish = settingsUseEnglish.isChecked
                exitProcess(0)
            }
        }
    }

    private fun setupLanguage() {
        binding.apply {
            settingsLanguage.text = Locale.getDefault().displayLanguage
            settingsLanguageHolder.beVisibleIf(isTiramisuPlus())
            settingsLanguageHolder.setOnClickListener {
                launchChangeAppLanguageIntent()
            }
        }
    }

    private fun setupManageBlockedNumbers() {
        binding.apply {
            settingsManageBlockedNumbersLabel.text = getString(R.string.manage_blocked_numbers)
            settingsManageBlockedNumbersHolder.beVisibleIf(isNougatPlus())
            settingsManageBlockedNumbersHolder.setOnClickListener {
                Intent(this@SettingsActivity, ManageBlockedNumbersActivity::class.java).apply {
                    startActivity(this)
                }
            }
        }
    }

    private fun setupManageSpeedDial() {
        binding.settingsManageSpeedDialHolder.setOnClickListener {
            Intent(this, ManageSpeedDialActivity::class.java).apply {
                startActivity(this)
            }
        }
    }

    private fun setupChangeDateTimeFormat() {
        binding.settingsChangeDateTimeFormatHolder.setOnClickListener {
            ChangeDateTimeFormatDialog(this) {}
        }
    }

    private fun setupManageShownTabs() {
        binding.settingsManageTabsHolder.setOnClickListener {
            ManageVisibleTabsDialog(this)
        }
    }

    private fun setupDefaultTab() {
        binding.settingsDefaultTab.text = getDefaultTabText()
        binding.settingsDefaultTabHolder.setOnClickListener {
            val items = arrayListOf(
                RadioItem(TAB_CONTACTS, getString(R.string.contacts_tab)),
                RadioItem(TAB_FAVORITES, getString(R.string.favorites_tab)),
                RadioItem(TAB_CALL_HISTORY, getString(R.string.call_history_tab)),
                RadioItem(TAB_LAST_USED, getString(R.string.last_used_tab))
            )

            RadioGroupDialog(this@SettingsActivity, items, config.defaultTab) {
                config.defaultTab = it as Int
                binding.settingsDefaultTab.text = getDefaultTabText()
            }
        }
    }

    private fun getDefaultTabText() = getString(
        when (baseConfig.defaultTab) {
            TAB_CONTACTS -> R.string.contacts_tab
            TAB_FAVORITES -> R.string.favorites_tab
            TAB_CALL_HISTORY -> R.string.call_history_tab
            else -> R.string.last_used_tab
        }
    )

    private fun setupQuickActions() {
        val hasTwoSims = areMultipleSIMsAvailable()
        binding.apply {
            setupAction(settingsActionTapHolder, settingsActionTap, config::tapAction)
            setupAction(settingsActionPhotoHolder, settingsActionPhoto, config::photoAction)
            setupAction(settingsActionSwipeRightHolder, settingsActionSwipeRight, config::swipeRightAction)
            setupAction(settingsActionSwipeLeftHolder, settingsActionSwipeLeft, config::swipeLeftAction)

            settingsCheckUpdates.isChecked = config.checkUpdates
            settingsCheckUpdatesHolder.setOnClickListener {
                settingsCheckUpdates.toggle()
                config.checkUpdates = settingsCheckUpdates.isChecked
            }

            settingsDefaultSimHolder.beVisibleIf(hasTwoSims)
            settingsDefaultSim.text = getDefaultSimText()
            settingsDefaultSimHolder.setOnClickListener {
                pickDefaultSim { settingsDefaultSim.text = getDefaultSimText() }
            }
        }
    }

    private fun getDefaultSimText() = when (config.defaultSim) {
        DEFAULT_SIM_1 -> "SIM 1"
        DEFAULT_SIM_2 -> "SIM 2"
        DEFAULT_SIM_ASK -> getString(R.string.always_ask)
        else -> getString(R.string.ask_or_default)
    }

    private fun setupAction(holder: View, value: TextView, property: KMutableProperty0<QuickAction>) {
        val hasTwoSims = areMultipleSIMsAvailable()
        value.setText(property.get().forSimCount(hasTwoSims).label)
        holder.setOnClickListener {
            val actions = QuickAction.entries.filter { it.forSimCount(hasTwoSims) == it }
            val items = ArrayList(actions.map { RadioItem(it.id, getString(it.label)) })
            RadioGroupDialog(this, items, property.get().forSimCount(hasTwoSims).id) {
                property.set(QuickAction.byId(it as Int))
                value.setText(property.get().label)
            }
        }
    }

    private fun setupDialPadOpen() {
        binding.apply {
            settingsOpenDialpadAtLaunch.isChecked = config.openDialPadAtLaunch
            settingsOpenDialpadAtLaunchHolder.setOnClickListener {
                settingsOpenDialpadAtLaunch.toggle()
                config.openDialPadAtLaunch = settingsOpenDialpadAtLaunch.isChecked
            }
        }
    }

    private fun setupGroupSubsequentCalls() {
        binding.apply {
            settingsGroupSubsequentCalls.isChecked = config.groupSubsequentCalls
            settingsGroupSubsequentCallsHolder.setOnClickListener {
                settingsGroupSubsequentCalls.toggle()
                config.groupSubsequentCalls = settingsGroupSubsequentCalls.isChecked
                settingsGroupCallsByContactHolder.beVisibleIf(config.groupSubsequentCalls)
            }

            settingsGroupCallsByContactHolder.beVisibleIf(config.groupSubsequentCalls)
            settingsGroupCallsByContact.isChecked = config.groupCallsByContact
            settingsGroupCallsByContactHolder.setOnClickListener {
                settingsGroupCallsByContact.toggle()
                config.groupCallsByContact = settingsGroupCallsByContact.isChecked
            }
        }
    }

    private fun setupStartNameWithSurname() {
        binding.apply {
            settingsStartNameWithSurname.isChecked = config.startNameWithSurname
            settingsStartNameWithSurnameHolder.setOnClickListener {
                settingsStartNameWithSurname.toggle()
                config.startNameWithSurname = settingsStartNameWithSurname.isChecked
            }
        }
    }

    private fun setupFormatPhoneNumbers() {
        binding.settingsFormatPhoneNumbers.isChecked = config.formatPhoneNumbers
        binding.settingsFormatPhoneNumbersHolder.setOnClickListener {
            binding.settingsFormatPhoneNumbers.toggle()
            config.formatPhoneNumbers = binding.settingsFormatPhoneNumbers.isChecked
        }
    }

    private fun setupDialpadVibrations() {
        binding.apply {
            settingsDialpadVibration.isChecked = config.dialpadVibration
            settingsDialpadVibrationHolder.setOnClickListener {
                settingsDialpadVibration.toggle()
                config.dialpadVibration = settingsDialpadVibration.isChecked
            }
        }
    }

    private fun setupDialpadNumbers() {
        binding.apply {
            settingsHideDialpadNumbers.isChecked = config.hideDialpadNumbers
            settingsHideDialpadNumbersHolder.setOnClickListener {
                settingsHideDialpadNumbers.toggle()
                config.hideDialpadNumbers = settingsHideDialpadNumbers.isChecked
            }
        }
    }

    private fun setupDialpadBeeps() {
        binding.apply {
            settingsDialpadBeeps.isChecked = config.dialpadBeeps
            settingsDialpadBeepsHolder.setOnClickListener {
                settingsDialpadBeeps.toggle()
                config.dialpadBeeps = settingsDialpadBeeps.isChecked
            }
        }
    }

    private fun setupShowCallConfirmation() {
        binding.apply {
            settingsShowCallConfirmation.isChecked = config.showCallConfirmation
            settingsShowCallConfirmationHolder.setOnClickListener {
                settingsShowCallConfirmation.toggle()
                config.showCallConfirmation = settingsShowCallConfirmation.isChecked
            }
        }
    }

    private fun setupDisableProximitySensor() {
        binding.apply {
            settingsDisableProximitySensor.isChecked = config.disableProximitySensor
            settingsDisableProximitySensorHolder.setOnClickListener {
                settingsDisableProximitySensor.toggle()
                config.disableProximitySensor = settingsDisableProximitySensor.isChecked
            }
        }
    }

    private fun setupDisableSwipeToAnswer() {
        binding.apply {
            settingsDisableSwipeToAnswer.isChecked = config.disableSwipeToAnswer
            settingsDisableSwipeToAnswerHolder.setOnClickListener {
                settingsDisableSwipeToAnswer.toggle()
                config.disableSwipeToAnswer = settingsDisableSwipeToAnswer.isChecked
            }
        }
    }

    private fun setupAlwaysShowFullscreen() {
        binding.apply {
            settingsAlwaysShowFullscreen.isChecked = config.alwaysShowFullscreen
            settingsAlwaysShowFullscreenHolder.setOnClickListener {
                settingsAlwaysShowFullscreen.toggle()
                config.alwaysShowFullscreen = settingsAlwaysShowFullscreen.isChecked
            }
        }
    }

    private fun setupCallHelp() = binding.apply {
        settingsFlipToSilence.isChecked = config.flipToSilence
        settingsFlipToSilenceHolder.setOnClickListener {
            settingsFlipToSilence.toggle()
            config.flipToSilence = settingsFlipToSilence.isChecked
        }
        settingsOfferUnknownNumbers.isChecked = config.offerUnknownNumbers
        settingsOfferUnknownNumbersHolder.setOnClickListener {
            settingsOfferUnknownNumbers.toggle()
            config.offerUnknownNumbers = settingsOfferUnknownNumbers.isChecked
        }
    }

    private fun setupReminders() {
        val reminders = Reminders(this)
        val all = reminders.all()
        binding.settingsReminders.text = if (all.isEmpty()) {
            getString(R.string.reminders_none)
        } else {
            all.joinToString("\n") { "${it.name} · ${Reminders.format(this, it.time)}" }
        }
        binding.settingsRemindersHolder.isClickable = all.isNotEmpty()
        binding.settingsRemindersHolder.setOnClickListener {
            if (all.isEmpty()) return@setOnClickListener
            ListSheet(this, getString(R.string.reminders_cancel)).apply {
                all.forEach { reminder ->
                    row(R.drawable.ic_line_close, "${reminder.name} · ${Reminders.format(this@SettingsActivity, reminder.time)}") {
                        reminders.cancel(reminder.number)
                        setupReminders()
                    }
                }
            }.show()
        }
    }

    private fun setupApp() = binding.apply {
        settingsClearHistoryHolder.setOnClickListener { clearCallHistory() }
        settingsUpdateNowHolder.setOnClickListener { checkUpdate() }
        settingsShareAppHolder.setOnClickListener { shareApp() }
        settingsAboutHolder.setOnClickListener { startActivity(Intent(this@SettingsActivity, AboutPhoneActivity::class.java)) }
    }

    private fun openPhoneTab(extra: String) {
        startActivity(
            Intent(this, MainActivity::class.java).putExtra(extra, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    // the update itself is offered on the main screen
    private fun checkUpdate() {
        toast(R.string.update_checking)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { Updater.findUpdate() } }
                .onSuccess { if (it == null) toast(R.string.update_none) else openPhoneTab(MainActivity.EXTRA_CHECK_UPDATE) }
                .onFailure { toast(R.string.update_no_connection) }
        }
    }

    private fun clearCallHistory() {
        ConfirmationDialog(this, "${getString(R.string.clear_history_confirmation)}\n\n${getString(R.string.cannot_be_undone)}") {
            RecentsHelper(this).removeAllRecentCalls(this) {
                EventBus.getDefault().post(Events.RefreshCallLog)
            }
        }
    }

    private fun setupBackup() = binding.apply {
        settingsPartsLabel.setTextColor(getProperPrimaryColor())
        settingsBackupAllHolder.setOnClickListener {
            handlePermission(PERMISSION_READ_CONTACTS) { granted -> if (granted) saveAll.launch("phone28-zaloha-${LocalDate.now()}.zip") }
        }
        settingsExportContactsHolder.setOnClickListener {
            handlePermission(PERMISSION_READ_CONTACTS) { granted -> if (granted) saveContacts.launch("kontakty-${LocalDate.now()}.vcf") }
        }
        settingsBackupHolder.setOnClickListener { saveBackup.launch("phone28-nastavenia-${LocalDate.now()}.json") }
        settingsRestoreHolder.setOnClickListener { openBackup.launch(arrayOf("*/*")) }
    }

    private fun save(uri: Uri, write: PhoneBackup.(OutputStream) -> Unit) {
        toast(R.string.backup_working)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { PhoneBackup(applicationContext).write(it) } } }
                .onSuccess { toast(R.string.backup_done) }
                .onFailure { showErrorToast(it.toString()) }
        }
    }

    private fun open(uri: Uri) = lifecycleScope.launch {
        val found = withContext(Dispatchers.IO) { runCatching { contentResolver.openInputStream(uri)!!.use { PhoneBackup(applicationContext).read(it) } } }
        when (val content = found.getOrNull()) {
            // the call history has its own older format
            null -> if (found.isSuccess) importCallHistory(uri) else toast(R.string.backup_invalid)
            else -> askRestore(content)
        }
    }

    private fun askRestore(content: BackupContent) {
        val parts = listOfNotNull(
            content.settings?.let { getString(R.string.restore_settings_part) },
            content.contactCount.takeIf { it > 0 }?.let { getString(R.string.restore_contacts_part, it) },
            content.calls.size.takeIf { it > 0 }?.let { getString(R.string.restore_calls_part, it) }
        ).joinToString(", ")
        val message = getString(R.string.restore_question, parts) + if (content.contactCount > 0) "\n\n" + getString(R.string.restore_contacts_note) else ""
        val hasMore = content.settings != null || content.calls.isNotEmpty()
        getAlertDialogBuilder()
            .setMessage(message)
            .setPositiveButton(R.string.ok) { _, _ -> restore(content, withContacts = true) }
            .setNegativeButton(R.string.cancel, null)
            .apply { if (content.contactCount > 0 && hasMore) setNeutralButton(R.string.restore_skip_contacts) { _, _ -> restore(content, withContacts = false) } }
            .show()
    }

    private fun restore(content: BackupContent, withContacts: Boolean) {
        if (content.calls.isEmpty()) {
            finishRestore(content, withContacts)
            return
        }
        handlePermission(PERMISSION_WRITE_CALL_LOG) { granted ->
            if (!granted) return@handlePermission
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { runCatching { PhoneBackup(applicationContext).restoreCalls(content.calls) } }
                    .onSuccess {
                        EventBus.getDefault().post(Events.RefreshCallLog)
                        finishRestore(content, withContacts)
                    }
                    .onFailure { showErrorToast(it.toString()) }
            }
        }
    }

    private fun finishRestore(content: BackupContent, withContacts: Boolean) {
        val isRestored = content.settings?.let { SettingsBackup.import(baseContext.getSharedPrefs(), it) } ?: true
        toast(if (isRestored) R.string.backup_restored else R.string.backup_invalid)
        if (withContacts && content.contacts != null && content.contactCount > 0) {
            val uri = FileProvider.getUriForFile(this, "$packageName.provider", content.contacts)
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "text/x-vcard").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // the app of the phone knows every field of a card, Phone28 only the usual ones
            launchActivityIntent(
                Intent.createChooser(view, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, VcardActivity::class.java)))
            )
        }
        if (content.settings != null) recreate()
    }

    private fun setupQuickReplies() {
        binding.settingsCallLookHolder.setOnClickListener { startActivity(Intent(this, CallLookActivity::class.java)) }
        binding.settingsQuickRepliesHolder.setOnClickListener {
            TextDialog(this, getString(R.string.quick_replies), config.quickReplies, getString(R.string.quick_replies_hint), true) { config.quickReplies = it }
        }
    }

    private fun setupCallsExport() {
        binding.settingsExportCallsHolder.setOnClickListener {
            ExportCallHistoryDialog(this) { filename ->
                saveDocument.launch("$filename.json")
            }
        }
    }

    private fun importCallHistory(uri: Uri) {
        try {
            val jsonString = contentResolver.openInputStream(uri)!!.use { inputStream ->
                inputStream.bufferedReader().readText()
            }

            val objects = Json.decodeFromString<List<RecentCall>>(jsonString)

            if (objects.isEmpty()) {
                toast(R.string.no_entries_for_importing)
                return
            }

            RecentsHelper(this).restoreRecentCalls(this, objects) {
                toast(R.string.importing_successful)
            }
        } catch (_: SerializationException) {
            toast(R.string.invalid_file_format)
        } catch (_: IllegalArgumentException) {
            toast(R.string.invalid_file_format)
        } catch (e: Exception) {
            showErrorToast(e)
        }
    }

    private fun exportCallHistory(recents: List<RecentCall>, uri: Uri) {
        if (recents.isEmpty()) {
            toast(R.string.no_entries_for_exporting)
        } else {
            try {
                val outputStream = contentResolver.openOutputStream(uri)!!

                val jsonString = Json.encodeToString(recents)
                outputStream.use {
                    it.write(jsonString.toByteArray())
                }
                toast(R.string.exporting_successful)
            } catch (e: Exception) {
                showErrorToast(e)
            }
        }
    }
}
