package org.fossify.commons.extensions

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat

/** The typeface that the theme has for one of the phoneFont roles. */
fun Context.getPhoneFont(@AttrRes role: Int, @FontRes fallback: Int): Typeface? {
    val value = TypedValue()
    return when {
        !theme.resolveAttribute(role, value, true) -> ResourcesCompat.getFont(this, fallback)
        value.resourceId != 0 -> ResourcesCompat.getFont(this, value.resourceId)
        else -> Typeface.create(value.string?.toString(), Typeface.NORMAL)
    }
}
