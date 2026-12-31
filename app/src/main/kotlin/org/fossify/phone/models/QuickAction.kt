package org.fossify.phone.models

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.fossify.phone.R

/** What a tap or a swipe on a row does. The ids are stored in settings, never renumber them. */
enum class QuickAction(val id: Int, @StringRes val label: Int, @DrawableRes val icon: Int) {
    NONE(0, R.string.action_none, R.drawable.ic_line_hide),
    MENU(1, R.string.action_menu, R.drawable.ic_line_more),
    CALL(2, R.string.action_call, R.drawable.ic_line_phone),
    CALL_SIM_1(3, R.string.action_sim1, R.drawable.ic_line_phone),
    CALL_SIM_2(4, R.string.action_sim2, R.drawable.ic_line_phone),
    SMS(5, R.string.action_sms, R.drawable.ic_line_sms),
    VIEW_CONTACT(6, R.string.action_view, R.drawable.ic_line_card),
    HISTORY(7, R.string.action_history, R.drawable.ic_line_history),
    EDIT_NUMBER(8, R.string.action_edit, R.drawable.ic_line_edit),
    COPY(9, R.string.action_copy, R.drawable.ic_line_copy),
    WHATSAPP(10, R.string.action_whatsapp, R.drawable.ic_line_chat);

    companion object {
        fun byId(id: Int) = entries.firstOrNull { it.id == id } ?: NONE
    }
}
