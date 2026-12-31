package org.fossify.phone.dialogs

import android.text.InputType
import android.widget.FrameLayout
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.views.MyEditText
import org.fossify.phone.R
import org.fossify.phone.activities.SimpleActivity

/** Asks for a text. */
class TextDialog(
    activity: SimpleActivity,
    title: String,
    text: String = "",
    hint: String = "",
    isMultiline: Boolean = false,
    onDone: (String) -> Unit,
) {
    init {
        val input = MyEditText(activity).apply {
            setText(text)
            setSelection(text.length)
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                (if (isMultiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            if (isMultiline) maxLines = 8
            setColors(activity.getProperTextColor(), activity.getProperPrimaryColor(), activity.getProperBackgroundColor())
        }
        val margin = activity.resources.getDimensionPixelSize(R.dimen.activity_margin)
        val holder = FrameLayout(activity).apply {
            setPadding(margin, margin, margin, 0)
            addView(input)
        }
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.ok) { _, _ -> onDone(input.text.toString().trim()) }
            .setNegativeButton(R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(holder, this, titleText = title) { it.showKeyboard(input) }
            }
    }
}
