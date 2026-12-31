package org.fossify.phone.activities

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.Contacts
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.phone.R
import org.fossify.phone.databinding.ActivityCallBinding
import org.fossify.phone.databinding.ActivityCallLookBinding
import org.fossify.phone.databinding.ItemGroupChipBinding
import org.fossify.phone.databinding.ItemOptionBinding
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.getAvailableSIMCardLabels
import org.fossify.phone.helpers.CallLook
import java.io.File

/** The call screen with a live preview, every change is visible at once and holds for the next call. */
class CallLookActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityCallLookBinding::inflate)
    private lateinit var preview: ActivityCallBinding
    private val frame by lazy {
        GradientDrawable().apply {
            cornerRadius = CORNER * resources.displayMetrics.density
            setStroke((3 * resources.displayMetrics.density).toInt(), getProperTextColor().adjustAlpha(0.35f))
        }
    }
    private var isIncoming = true
    private var hasPhoto = true
    private var sampleName = ""
    private var samplePhoto = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.callLookBar), padBottomSystem = listOf(binding.callLookScroll))
        isIncoming = savedInstanceState?.getBoolean(STATE_INCOMING) ?: true
        sampleName = getString(R.string.call_look_sample)
        // stands in until a real one is found
        samplePhoto = drawSamplePhoto()

        preview = ActivityCallBinding.inflate(layoutInflater, binding.callLookPreview, true)
        preview.root.apply {
            isSaveFromParentEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            clipToOutline = true
            foreground = frame
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val radius = if (isFullscreen()) 0f else CORNER * resources.displayMetrics.density
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
        }
        val bar = (STATUS_BAR * resources.displayMetrics.density).toInt()
        preview.callHolder.updatePadding(top = bar, bottom = bar / 2)

        binding.apply {
            root.setBackgroundColor(getProperBackgroundColor())
            callLookBack.setColorFilter(getProperTextColor())
            callLookBack.setOnClickListener { finish() }
            callLookTitle.setTextColor(getProperTextColor())
            callLookHint.setTextColor(getProperTextColor().adjustAlpha(0.65f))
            callLookPreview.setOnClickListener { showFullscreen(!isFullscreen()) }
        }
        update()
        findPerson()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_INCOMING, isIncoming)
    }

    override fun onBackPressedCompat(): Boolean {
        if (!isFullscreen()) return false
        showFullscreen(false)
        return true
    }

    private fun isFullscreen() = !binding.callLookScroll.isVisible

    private fun showFullscreen(isFull: Boolean) {
        binding.apply { arrayOf(callLookBar, callLookTabs, callLookHint, callLookScroll).forEach { it.isVisible = !isFull } }
        preview.root.foreground = if (isFull) null else frame
        preview.root.invalidateOutline()
    }

    private fun drawSamplePhoto(): String {
        val file = File(cacheDir, "sample_portrait.png")
        runCatching {
            if (!file.exists()) file.outputStream().use { AppCompatResources.getDrawable(this, R.drawable.sample_portrait)!!.toBitmap(720, 720).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return Uri.fromFile(file).toString()
    }

    /** The preview is nicer with somebody the user knows. */
    private fun findPerson() {
        if (!hasPermission(PERMISSION_READ_CONTACTS)) return
        lifecycleScope.launch {
            val person = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.query(
                        Contacts.CONTENT_URI, arrayOf(Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_URI),
                        "${Contacts.PHOTO_FILE_ID} IS NOT NULL", null, "${Contacts.STARRED} DESC, ${Contacts.DISPLAY_NAME_PRIMARY}"
                    )?.use { if (it.moveToFirst()) it.getString(0).orEmpty() to it.getString(1).orEmpty() else null }
                }.getOrNull()
            } ?: return@launch
            if (person.first.isEmpty() || person.second.isEmpty()) return@launch
            sampleName = person.first
            samplePhoto = person.second
            updatePreview()
        }
    }

    private fun update() {
        showOptions()
        updatePreview()
    }

    private fun updatePreview() {
        val look = CallLook(this, preview)
        look.apply()
        look.showPerson(sampleName, if (hasPhoto) samplePhoto else "")
        val sim = runCatching { getAvailableSIMCardLabels().minByOrNull { it.id } }.getOrNull()
        look.showSim(1, sim?.label?.substringBefore(" (")?.trim().orEmpty(), sim?.color ?: getProperPrimaryColor())
        look.showInfo(getString(R.string.birthday_today) + "\n" + getString(R.string.call_look_note))
        preview.apply {
            callerNumber.text = "0900 123 456"
            callStatusLabel.text = if (isIncoming) getString(R.string.is_calling) else "1:23"
            incomingCallHolder.isVisible = isIncoming
            ongoingCallHolder.isVisible = !isIncoming
            callEnd.isVisible = !isIncoming
        }
    }

    private fun showOptions() {
        binding.callLookTabs.removeAllViews()
        addChip(binding.callLookTabs, R.string.call_look_incoming, isIncoming) { isIncoming = true }
        addChip(binding.callLookTabs, R.string.call_look_ongoing, !isIncoming) { isIncoming = false }

        binding.callLookOptions.removeAllViews()
        val sizes = listOf(CallLook.SMALL to R.string.small, CallLook.MEDIUM to R.string.medium, CallLook.LARGE to R.string.large)
        val yesNo = listOf(true to R.string.yes, false to R.string.no)
        config.apply {
            addOption(
                R.string.call_look_photo, callPhoto,
                listOf(CallLook.PHOTO_LARGE to R.string.call_look_photo_large, CallLook.PHOTO_SMALL to R.string.call_look_photo_small, CallLook.PHOTO_NONE to R.string.call_look_none)
            ) { callPhoto = it }
            addOption(R.string.call_look_name, callNameSize, sizes) { callNameSize = it }
            if (isIncoming) {
                addOption(
                    R.string.call_look_answer, disableSwipeToAnswer, listOf(false to R.string.call_look_swipe, true to R.string.call_look_tap)
                ) { disableSwipeToAnswer = it }
            } else {
                addOption(R.string.call_look_buttons, callButtonSize, sizes) { callButtonSize = it }
                addOption(R.string.call_look_labels, callLabels, yesNo) { callLabels = it }
            }
            addOption(R.string.call_look_controls, callControlsHigher, listOf(false to R.string.call_look_low, true to R.string.call_look_high)) {
                callControlsHigher = it
            }
            addOption(
                R.string.call_look_sim, callSim,
                listOf(CallLook.SIM_COLOR to R.string.call_look_color, CallLook.SIM_PLAIN to R.string.call_look_gray, CallLook.SIM_HIDDEN to R.string.call_look_none)
            ) { callSim = it }
            addOption(R.string.call_look_info, callInfo, yesNo) { callInfo = it }
        }
        // only changes the example
        addOption(R.string.call_look_example, hasPhoto, listOf(true to R.string.call_look_with_photo, false to R.string.call_look_without_photo)) { hasPhoto = it }
    }

    private fun <T> addOption(@StringRes label: Int, current: T, choices: List<Pair<T, Int>>, onPick: (T) -> Unit) {
        ItemOptionBinding.inflate(layoutInflater, binding.callLookOptions, true).apply {
            optionLabel.setText(label)
            optionLabel.setTextColor(getProperTextColor())
            choices.forEach { (value, text) -> addChip(optionChoices, text, value == current) { onPick(value) } }
        }
    }

    private fun addChip(parent: LinearLayout, @StringRes label: Int, isPicked: Boolean, onPick: () -> Unit) {
        ItemGroupChipBinding.inflate(layoutInflater, parent, true).root.apply {
            setText(label)
            isSelected = isPicked
            backgroundTintList = ColorStateList.valueOf(if (isPicked) getProperPrimaryColor() else getProperTextColor().adjustAlpha(0.1f))
            setTextColor(if (isPicked) getProperBackgroundColor() else getProperTextColor())
            setOnClickListener {
                onPick()
                update()
            }
        }
    }

    private companion object {
        const val STATE_INCOMING = "incoming"
        const val CORNER = 40
        const val STATUS_BAR = 30
    }
}
