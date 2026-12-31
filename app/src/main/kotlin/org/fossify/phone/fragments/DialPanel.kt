package org.fossify.phone.fragments

import android.widget.LinearLayout
import android.graphics.drawable.GradientDrawable
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.isDefaultDialer
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getPopupMenuTheme
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.onTextChangeListener
import org.fossify.phone.helpers.TouchHaptics
import org.fossify.commons.extensions.telecomManager
import org.fossify.commons.extensions.value
import org.fossify.phone.R
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.databinding.ViewDialPanelBinding
import org.fossify.phone.extensions.addCharacter
import org.fossify.phone.extensions.areMultipleSIMsAvailable
import org.fossify.phone.extensions.boundingBox
import org.fossify.phone.extensions.callContactWithSimWithConfirmationCheck
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.disableKeyboard
import org.fossify.phone.extensions.getCallColor
import org.fossify.phone.extensions.getDefaultSim
import org.fossify.phone.extensions.getKeyEvent
import org.fossify.phone.extensions.pickDefaultSim
import org.fossify.phone.extensions.startAddContactIntent
import org.fossify.phone.extensions.startCallWithConfirmationCheck
import org.fossify.phone.helpers.DIALPAD_TONE_LENGTH_MS
import org.fossify.phone.helpers.KEY_HEIGHT_DEFAULT
import org.fossify.phone.helpers.KEY_HEIGHT_MAX
import org.fossify.phone.helpers.KEY_HEIGHT_MIN
import org.fossify.phone.helpers.ToneGeneratorHelper
import kotlin.math.roundToInt

/** The dialpad that sits under the call history. Key handling comes from the upstream DialpadActivity. */
@SuppressLint("ClickableViewAccessibility")
class DialPanel(
    private val activity: SimpleActivity,
    private val binding: ViewDialPanelBinding,
    private val onTextChanged: (String) -> Unit,
    private val onRedial: () -> Unit,
    private val onMenu: (View) -> Unit,
) {
    private val config = activity.config
    private val tones = ToneGeneratorHelper(activity, DIALPAD_TONE_LENGTH_MS)
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val longPressHandler = Handler(Looper.getMainLooper())
    private val pressedKeys = mutableSetOf<Char>()

    val number: String get() = binding.dialInput.value
    val isExpanded: Boolean get() = binding.dialKeys.isVisible

    init {
        binding.apply {
            mapOf(
                key1 to '1', key2 to '2', key3 to '3',
                key4 to '4', key5 to '5', key6 to '6',
                key7 to '7', key8 to '8', key9 to '9',
                keyAsterisk to '*', key0 to '0', keyHashtag to '#'
            ).forEach { (view, char) -> setupKey(view, char) }

            dialBackspace.setOnClickListener {
                dialInput.dispatchKeyEvent(dialInput.getKeyEvent(KeyEvent.KEYCODE_DEL))
                haptic(it)
            }
            dialBackspace.setOnLongClickListener {
                clear()
                true
            }

            dialInput.disableKeyboard()
            dialInput.onTextChangeListener { text ->
                updateInputState()
                if (!handleSecretCode(text)) onTextChanged(text)
            }

            dialAddContact.setOnClickListener { activity.startAddContactIntent(number) }
            dialMenu.setOnClickListener { onMenu(it) }
            dialCall.setOnClickListener {
                when {
                    !isExpanded -> expand()
                    number.isEmpty() -> onRedial()
                    else -> call(number, number)
                }
            }
            dialCall.setOnLongClickListener {
                if (isExpanded && activity.areMultipleSIMsAvailable()) {
                    showSimMenu()
                    true
                } else {
                    false
                }
            }
        }

        setupResizing()
        applyKeyHeight(config.keyHeight)
        updateInputState()
    }

    private fun setupResizing() {
        binding.dialSize.apply {
            max = KEY_HEIGHT_MAX - KEY_HEIGHT_MIN
            progress = config.keyHeight - KEY_HEIGHT_MIN
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) = applyKeyHeight(progress + KEY_HEIGHT_MIN)
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    config.keyHeight = seekBar.progress + KEY_HEIGHT_MIN
                }
            })
        }
        binding.dialSizeDone.setOnClickListener { stopResizing() }
        binding.dialGrid.setOnClickListener {
            config.keyGrid = !config.keyGrid
            showGrid(activity.getProperTextColor())
        }
    }

    /** The slider takes the place of the number and the keys follow it. */
    fun startResizing() {
        clear()
        expand()
        binding.dialInputRow.isVisible = false
        binding.dialSizeRow.isVisible = true
    }

    /** Returns false when the slider was not open. */
    fun stopResizing(): Boolean {
        if (!binding.dialSizeRow.isVisible) return false
        config.keyHeight = binding.dialSize.progress + KEY_HEIGHT_MIN
        binding.dialSizeRow.isVisible = false
        binding.dialInputRow.isVisible = isExpanded || number.isNotEmpty()
        return true
    }

    private fun applyKeyHeight(height: Int) {
        val density = activity.resources.displayMetrics.density
        val scale = height.toFloat() / KEY_HEIGHT_DEFAULT
        binding.dialKeys.children.forEach { row ->
            row.updateLayoutParams { this.height = (height * density).toInt() }
            (row as ViewGroup).children.forEach { key ->
                val digit = (key as ViewGroup).getChildAt(0) as TextView
                val letters = key.getChildAt(1) as TextView
                val digitSize = DIGIT_SIZE * scale
                digit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, digitSize)
                digit.updateLayoutParams { width = (digitSize * DIGIT_WIDTH_RATIO * density).toInt() }
                letters.setTextSize(TypedValue.COMPLEX_UNIT_DIP, (LETTERS_SIZE * scale).coerceIn(10f, 17f))
            }
        }
    }

    fun call(number: String, name: String, forceSimSelector: Boolean = false) {
        activity.startCallWithConfirmationCheck(number, name, forceSimSelector)
        binding.root.postDelayed({ clear() }, CLEAR_DELAY_MS)
    }

    // the other SIM for this one call, or a new default
    private fun showSimMenu() {
        PopupMenu(ContextThemeWrapper(activity, activity.getPopupMenuTheme()), binding.dialCall, Gravity.CENTER_HORIZONTAL).apply {
            if (number.isNotEmpty()) {
                menu.add(0, 1, 0, R.string.action_sim1)
                menu.add(0, 2, 1, R.string.action_sim2)
            }
            menu.add(0, 3, 2, R.string.default_sim)
            setOnMenuItemClickListener { item ->
                if (item.itemId == 3) {
                    activity.pickDefaultSim { }
                } else {
                    activity.callContactWithSimWithConfirmationCheck(number, number, item.itemId == 1)
                    binding.root.postDelayed({ clear() }, CLEAR_DELAY_MS)
                }
                true
            }
            show()
        }
    }

    fun clear() = binding.dialInput.setText("")

    fun setNumber(number: String) {
        expand()
        binding.dialInput.setText(number)
        binding.dialInput.setSelection(binding.dialInput.length())
    }

    fun expand() = setExpanded(true)

    fun collapse() {
        if (isExpanded) setExpanded(false)
    }

    private fun setExpanded(expanded: Boolean) {
        if (!expanded) stopResizing()
        binding.dialKeys.isVisible = expanded
        binding.dialInputRow.isVisible = expanded || number.isNotEmpty()
        binding.dialCallIcon.setImageResource(if (expanded) R.drawable.ic_line_phone else R.drawable.ic_line_dialpad)
        binding.dialCall.contentDescription = activity.getString(if (expanded) R.string.call_number else R.string.show_dialpad)
    }

    /** Thin lines between the keys, or nothing. */
    private fun showGrid(textColor: Int) {
        val hasGrid = config.keyGrid
        val line = GradientDrawable().apply {
            val thickness = activity.resources.displayMetrics.density.toInt().coerceAtLeast(1)
            setSize(thickness, thickness)
            setColor(textColor.adjustAlpha(0.14f))
        }
        binding.dialKeys.apply {
            dividerDrawable = line
            showDividers = if (hasGrid) LinearLayout.SHOW_DIVIDER_BEGINNING or LinearLayout.SHOW_DIVIDER_MIDDLE or LinearLayout.SHOW_DIVIDER_END else LinearLayout.SHOW_DIVIDER_NONE
            children.forEach { row ->
                (row as LinearLayout).dividerDrawable = line
                row.showDividers = if (hasGrid) LinearLayout.SHOW_DIVIDER_MIDDLE else LinearLayout.SHOW_DIVIDER_NONE
            }
        }
        binding.dialGrid.setColorFilter(if (hasGrid) activity.getProperPrimaryColor() else textColor.adjustAlpha(0.45f))
    }

    fun setColors(textColor: Int) {
        showGrid(textColor)
        val soft = textColor.adjustAlpha(0.75f)
        binding.apply {
            root.setBackgroundColor(activity.getProperBackgroundColor())
            dialInput.setTextColor(textColor)
            dialBackspace.setColorFilter(soft)
            dialAddContact.setColorFilter(soft)
            dialMenu.setColorFilter(soft)
            dialSizeDone.setColorFilter(activity.getProperPrimaryColor())
            dialSize.progressTintList = ColorStateList.valueOf(activity.getProperPrimaryColor())
            dialSize.thumbTintList = ColorStateList.valueOf(activity.getProperPrimaryColor())
            dialSizeSmall.setTextColor(soft)
            dialSizeBig.setTextColor(soft)
            dialCallIcon.setColorFilter(activity.getCallColor())
            dialKeys.children.forEach { row ->
                (row as android.view.ViewGroup).children.forEach { key ->
                    (key as android.view.ViewGroup).children.forEach { (it as TextView).setTextColor(textColor) }
                }
            }
        }
    }

    private fun updateInputState() {
        val hasText = number.isNotEmpty()
        binding.dialBackspace.alpha = if (hasText) 1f else 0.4f
        binding.dialInput.isCursorVisible = hasText
        if (!isExpanded) binding.dialInputRow.isVisible = hasText
    }

    // *#*#4636#*#* and similar
    @SuppressLint("MissingPermission")
    private fun handleSecretCode(text: String): Boolean {
        if (text == IMEI_CODE && activity.isDefaultDialer()) {
            return runCatching { activity.telecomManager.handleMmi(text) }.getOrDefault(false)
        }

        if (text.length <= 8 || !text.startsWith("*#*#") || !text.endsWith("#*#*")) return false
        if (activity.isDefaultDialer()) {
            val code = text.substring(4, text.length - 4)
            activity.getSystemService(TelephonyManager::class.java)?.sendDialerSpecialCode(code)
        }
        return true
    }

    private fun haptic(view: View) = TouchHaptics.click(view.context)

    private fun press(char: Char, view: View) {
        binding.dialInput.requestFocus()
        binding.dialInput.addCharacter(char)
        haptic(view)
    }

    private fun startTone(char: Char) {
        if (config.dialpadBeeps) {
            pressedKeys.add(char)
            tones.startTone(char)
        }
    }

    private fun stopTone(char: Char) {
        if (!pressedKeys.remove(char)) return
        if (pressedKeys.isEmpty()) tones.stopTone() else tones.startTone(pressedKeys.last())
    }

    private fun deleteLast() = binding.dialInput.dispatchKeyEvent(binding.dialInput.getKeyEvent(KeyEvent.KEYCODE_DEL))

    private fun longPress(view: View, char: Char) {
        if (char == '0') {
            deleteLast()
            press('+', view)
        } else if (number.length == 1) {
            val speedDial = config.getSpeedDialValues().firstOrNull { it.id == char.digitToInt() }
            if (speedDial?.isValid() == true) {
                stopTone(char)
                deleteLast()
                call(speedDial.number, speedDial.getName(activity))
            }
        }
    }

    private fun setupKey(view: View, char: Char) {
        val hasLongPress = char.isDigit()
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    press(char, view)
                    startTone(char)
                    if (hasLongPress) {
                        longPressHandler.removeCallbacksAndMessages(null)
                        longPressHandler.postDelayed({ longPress(view, char) }, longPressTimeout)
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release(char, hasLongPress)
                MotionEvent.ACTION_MOVE -> {
                    val inside = !event.rawX.isNaN() && !event.rawY.isNaN() &&
                        view.boundingBox.contains(event.rawX.roundToInt(), event.rawY.roundToInt())
                    if (!inside) release(char, hasLongPress)
                }
            }
            false
        }
    }

    private fun release(char: Char, hasLongPress: Boolean) {
        stopTone(char)
        if (hasLongPress) longPressHandler.removeCallbacksAndMessages(null)
    }

    companion object {
        private const val DIGIT_SIZE = 34f
        private const val DIGIT_WIDTH_RATIO = 0.7f
        private const val LETTERS_SIZE = 12f
        private const val CLEAR_DELAY_MS = 1000L
        private const val IMEI_CODE = "*#06#"
    }
}
