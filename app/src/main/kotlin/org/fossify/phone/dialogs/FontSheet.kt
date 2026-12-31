package org.fossify.phone.dialogs

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import org.fossify.phone.helpers.TouchSheetDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.lightenColor
import org.fossify.phone.R
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.databinding.ItemFontBinding
import org.fossify.phone.databinding.SheetFontsBinding
import org.fossify.phone.extensions.config
import org.fossify.phone.models.AppFont

/** Every font introduces itself: its name, a number and the thin digits of the dialpad. */
class FontSheet(private val activity: SimpleActivity) {
    fun show(): TouchSheetDialog {
        val binding = SheetFontsBinding.inflate(activity.layoutInflater)
        val dialog = TouchSheetDialog(activity)
        val textColor = activity.getProperTextColor()
        binding.fontsRoot.backgroundTintList = ColorStateList.valueOf(activity.getProperBackgroundColor().lightenColor(5))
        binding.fontsTitle.setTextColor(textColor)

        AppFont.entries.forEach { font ->
            val inflater = activity.layoutInflater.cloneInContext(ContextThemeWrapper(activity, font.style))
            ItemFontBinding.inflate(inflater, binding.fontsList, true).apply {
                val isPicked = activity.config.appFont == font
                fontCheck.isInvisible = !isPicked
                fontCheck.setColorFilter(activity.getProperPrimaryColor())
                fontName.text = if (font.labelRes == 0) font.label else activity.getString(font.labelRes)
                fontName.setTextColor(if (isPicked) activity.getProperPrimaryColor() else textColor)
                fontNumber.setTextColor(textColor.adjustAlpha(0.65f))
                fontDigits.setTextColor(textColor)
                root.isSelected = isPicked
                root.setOnClickListener {
                    dialog.dismiss()
                    activity.config.appFont = font
                    activity.recreate()
                }
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.fontsList) { view, insets ->
            view.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom + view.resources.getDimensionPixelSize(R.dimen.medium_margin))
            insets
        }
        dialog.setContentView(binding.root)
        (binding.root.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.show()
        return dialog
    }
}
