package org.fossify.phone.dialogs

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import androidx.annotation.DrawableRes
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
import org.fossify.phone.databinding.SheetActionRowBinding
import org.fossify.phone.databinding.SheetListBinding

/** A plain bottom sheet: title and rows. */
class ListSheet(private val activity: SimpleActivity, title: String) {
    private val binding = SheetListBinding.inflate(activity.layoutInflater)
    val dialog = TouchSheetDialog(activity)

    init {
        binding.listRoot.backgroundTintList = ColorStateList.valueOf(activity.getProperBackgroundColor().lightenColor(5))
        binding.listTitle.text = title
        binding.listTitle.setTextColor(activity.getProperTextColor())
    }

    fun row(@DrawableRes icon: Int, label: String, onClick: () -> Unit) = apply {
        addRow(icon, label).root.setOnClickListener {
            dialog.dismiss()
            onClick()
        }
    }

    /** A row that stays open and can be ticked. */
    fun check(label: String, isChecked: Boolean, onChange: (Boolean) -> Unit) = apply {
        var checked = isChecked
        addRow(R.drawable.ic_line_check, label).apply {
            rowIcon.setColorFilter(activity.getProperPrimaryColor())
            rowIcon.isInvisible = !checked
            root.setOnClickListener {
                checked = !checked
                rowIcon.isInvisible = !checked
                onChange(checked)
            }
        }
    }

    private fun addRow(icon: Int, label: String) = SheetActionRowBinding.inflate(activity.layoutInflater, binding.listRows, true).apply {
        rowIcon.setImageResource(icon)
        rowIcon.setColorFilter(activity.getProperTextColor().adjustAlpha(0.65f))
        rowLabel.text = label
        rowLabel.maxLines = 2
        rowLabel.setTextColor(activity.getProperTextColor())
    }

    fun show(): TouchSheetDialog {
        ViewCompat.setOnApplyWindowInsetsListener(binding.listRows) { view, insets ->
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
