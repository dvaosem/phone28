package org.fossify.phone.models

import android.content.Context
import androidx.annotation.StringRes
import org.fossify.commons.extensions.isSystemInDarkMode
import org.fossify.phone.R
import org.fossify.phone.extensions.config

/** Ready-made looks in warm greys and earth tones. The ids are stored in settings. */
enum class Skin(val id: Int, @StringRes val label: Int, val background: Int, val text: Int, val primary: Int) {
    GRAFIT(1, R.string.skin_grafit, 0xFF262522.toInt(), 0xFFEFEBE4.toInt(), 0xFFC4B8A5.toInt()),
    UHLIE(2, R.string.skin_uhlie, 0xFF000000.toInt(), 0xFFE8E3DA.toInt(), 0xFFA89F91.toInt()),
    HLINA(3, R.string.skin_hlina, 0xFF302721.toInt(), 0xFFF3E9DE.toInt(), 0xFFD6A683.toInt()),
    PIESOK(4, R.string.skin_piesok, 0xFFE6DCCB.toInt(), 0xFF38312A.toInt(), 0xFF7E6340.toInt()),
    PAPIER(5, R.string.skin_papier, 0xFFF7F4EE.toInt(), 0xFF3A3732.toInt(), 0xFF7A6D59.toInt());

    companion object {
        const val AUTO = 0
        const val CUSTOM = -1

        fun forMode(isDark: Boolean) = if (isDark) GRAFIT else PAPIER

        fun apply(context: Context, id: Int) {
            context.config.skin = id
            val skin = if (id == AUTO) forMode(context.isSystemInDarkMode()) else entries.firstOrNull { it.id == id } ?: return
            context.config.apply {
                if (backgroundColor == skin.background && textColor == skin.text && primaryColor == skin.primary) return
                backgroundColor = skin.background
                textColor = skin.text
                primaryColor = skin.primary
                accentColor = skin.primary
                isSystemThemeEnabled = false
            }
        }

        fun labelOf(id: Int) = when (id) {
            AUTO -> R.string.skin_auto
            else -> entries.firstOrNull { it.id == id }?.label ?: R.string.skin_custom
        }
    }
}
