package org.fossify.phone.models

import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import org.fossify.phone.R

/** Typefaces of the app. The ids are stored in settings. */
enum class AppFont(val id: Int, val label: String, @StringRes val labelRes: Int, @StyleRes val style: Int) {
    ROBOTO(0, "Roboto", 0, R.style.PhoneFont_Roboto),
    SYSTEM(1, "", R.string.font_system, R.style.PhoneFont_System),
    BARLOW(2, "Barlow", 0, R.style.PhoneFont_Barlow),
    FIRA(3, "Fira Sans", 0, R.style.PhoneFont_Fira),
    PLEX(4, "IBM Plex Sans", 0, R.style.PhoneFont_Plex),
    SOFIA(5, "Sofia Sans", 0, R.style.PhoneFont_Sofia),
    NUNITO(6, "Nunito", 0, R.style.PhoneFont_Nunito),
    LORA(7, "Lora", 0, R.style.PhoneFont_Lora);

    companion object {
        fun byId(id: Int) = entries.firstOrNull { it.id == id } ?: ROBOTO
    }
}
