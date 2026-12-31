package org.fossify.phone.helpers

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.bumptech.glide.Glide
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.adjustForContrast
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.phone.databinding.ActivityCallBinding
import org.fossify.phone.extensions.config

/**
 * Everything the user can change about the call screen. The real call and the preview in settings both use it,
 * so the preview can not show anything else than what the call will look like.
 */
class CallLook(private val context: Context, private val binding: ActivityCallBinding) {
    private val config get() = context.config
    private val density = context.resources.displayMetrics.density
    private val background = context.getProperBackgroundColor()
    private val textColor = context.getProperTextColor()
    private val softColor = textColor.adjustAlpha(0.75f)

    fun apply() {
        applyColors()
        applyAnswering()
        applySizes()
    }

    private fun applyColors() = binding.apply {
        callRoot.setBackgroundColor(background)
        callPhotoShade.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(background.adjustAlpha(0.45f), background.adjustAlpha(0f), background.adjustAlpha(0.75f), background)
        )
        arrayOf(callerNameLabel, callInfo, callReplyLabel).forEach { it.setTextColor(textColor) }
        (labels() + listOf(callerNumber, callStatusLabel, callDeclineLabel, callAcceptLabel)).forEach { it.setTextColor(softColor) }
        holdStatusLabel.setTextColor(context.getProperPrimaryColor())
        callReplyIcon.setColorFilter(textColor)
        arrayOf(callReply, callTrack).forEach { it.backgroundTintList = ColorStateList.valueOf(textColor.adjustAlpha(0.1f)) }
        callDraggable.backgroundTintList = ColorStateList.valueOf(textColor)
        callDraggable.drawable.mutate().setTint(background)
        arrayOf(callLeftArrow, callRightArrow).forEach { it.applyColorFilter(softColor) }
        buttons().forEach {
            it.applyColorFilter(background.getContrastColor())
            it.background.applyColorFilter(textColor.adjustAlpha(0.10f))
        }
    }

    private fun applyAnswering() = binding.apply {
        val isSwipe = !config.disableSwipeToAnswer
        callTrack.isInvisible = !isSwipe
        arrayOf(callDraggable, callDraggableBackground, callLeftArrow, callRightArrow).forEach { it.isVisible = isSwipe }
        incomingCallHolder.updatePadding(bottom = dp(if (config.callControlsHigher) 100 else 52))
    }

    private fun applySizes() = binding.apply {
        callerNameLabel.textSize = when (config.callNameSize) {
            SMALL -> 26f
            LARGE -> 42f
            else -> 34f
        }
        val size = dp(
            when (config.callButtonSize) {
                SMALL -> 56
                LARGE -> 76
                else -> 66
            }
        )
        buttons().forEach { button ->
            button.updateLayoutParams<ViewGroup.LayoutParams> {
                width = size
                height = size
            }
            (size * ICON_MARGIN).toInt().let { button.setPadding(it, it, it, it) }
        }
        labels().forEach { it.isVisible = config.callLabels }
        callEnd.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            width = size
            height = size
            bottomMargin = dp(if (config.callControlsHigher) 66 else 30)
        }
    }

    fun showPerson(name: String, photoUri: String) = binding.apply {
        callerNameLabel.text = name
        val isLarge = config.callPhoto == PHOTO_LARGE && photoUri.isNotEmpty()
        callPhoto.isVisible = isLarge
        callPhotoShade.isVisible = isLarge
        callerAvatar.isVisible = !isLarge && config.callPhoto != PHOTO_NONE
        // with a large photo the name sits on its lower edge
        callerBox.updateLayoutParams<ConstraintLayout.LayoutParams> { verticalBias = if (isLarge) 1f else 0.55f }
        if (isLarge) {
            Glide.with(callPhoto).load(photoUri).centerCrop().into(callPhoto)
        } else if (callerAvatar.isVisible) {
            SimpleContactsHelper(context).loadContactImage(photoUri, callerAvatar, name)
        }
    }

    fun showSim(number: Int, carrier: String, color: Int) = binding.callSim.apply {
        text = if (carrier.isEmpty() || carrier.startsWith("SIM", true)) "SIM $number" else "SIM $number · $carrier"
        isVisible = config.callSim != SIM_HIDDEN
        val isColored = config.callSim == SIM_COLOR
        val pill = if (isColored) color.adjustForContrast(this@CallLook.background) else textColor.adjustAlpha(0.12f)
        backgroundTintList = ColorStateList.valueOf(pill)
        setTextColor(if (isColored) pill.getContrastColor() else softColor)
    }

    fun showInfo(text: String) = binding.callInfo.let {
        it.text = text
        it.isVisible = text.isNotEmpty() && config.callInfo
    }

    private fun buttons(): List<ImageView> = binding.run {
        listOf(callToggleMicrophone, callToggleSpeaker, callDialpad, callToggleHold, callAdd, callSwap, callMerge, callManage, callNote)
    }

    private fun labels(): List<TextView> = binding.run {
        listOf(labelMic, labelDialpad, labelSpeaker, labelHold, labelSwap, labelAdd, labelMerge, labelNote, labelManage)
    }

    private fun dp(value: Int) = (value * density).toInt()

    companion object {
        const val PHOTO_LARGE = 0
        const val PHOTO_SMALL = 1
        const val PHOTO_NONE = 2
        const val SMALL = 0
        const val MEDIUM = 1
        const val LARGE = 2
        const val SIM_COLOR = 0
        const val SIM_PLAIN = 1
        const val SIM_HIDDEN = 2
        private const val ICON_MARGIN = 0.29f
    }
}
