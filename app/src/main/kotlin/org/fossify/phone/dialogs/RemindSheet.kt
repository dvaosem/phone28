package org.fossify.phone.dialogs

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import org.fossify.commons.extensions.getDatePickerDialogTheme
import org.fossify.commons.extensions.getTimePickerDialogTheme
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.phone.R
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.helpers.MissedCalls
import org.fossify.phone.helpers.Reminders
import java.time.LocalDateTime
import java.time.ZoneId

/** When to remind of a call. [onClosed] comes when there is nothing on the screen any more. */
class RemindSheet(private val activity: SimpleActivity, private val number: String, private val name: String, private val onClosed: () -> Unit = {}) {
    private val reminders = Reminders(activity)
    private var isPicking = false

    fun show() = ListSheet(activity, activity.getString(R.string.reminder_title, name)).apply {
        reminders.of(number)?.let { current ->
            row(R.drawable.ic_line_close, activity.getString(R.string.reminder_cancel, Reminders.format(activity, current.time))) {
                reminders.cancel(number)
                activity.toast(R.string.reminder_cancelled)
            }
        }
        Reminders.getMoments(LocalDateTime.now()).forEach { (moment, time) ->
            val label = when (moment) {
                Reminders.Moment.QUARTER -> R.string.reminder_quarter
                Reminders.Moment.HOUR -> R.string.reminder_hour
                Reminders.Moment.EVENING -> R.string.reminder_evening
                Reminders.Moment.MORNING -> R.string.reminder_morning
            }
            row(R.drawable.ic_line_bell, activity.getString(label)) { set(time) }
        }
        row(R.drawable.ic_line_edit, activity.getString(R.string.reminder_custom)) { pickDate() }
        dialog.setOnDismissListener { if (!isPicking) onClosed() }
    }.show()

    private fun set(time: LocalDateTime) {
        val millis = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (millis <= System.currentTimeMillis()) {
            activity.toast(R.string.reminder_past)
            return
        }
        reminders.set(number, name, millis)
        val app = activity.applicationContext
        ensureBackgroundThread { runCatching { MissedCalls(app).update(isExpected = false) } }
        activity.toast(activity.getString(R.string.reminder_set, Reminders.format(activity, millis)))
    }

    private fun pickDate() {
        isPicking = true
        val now = LocalDateTime.now()
        var isDatePicked = false
        DatePickerDialog(activity, activity.getDatePickerDialogTheme(), { _, year, month, day ->
            isDatePicked = true
            TimePickerDialog(activity, activity.getTimePickerDialogTheme(), { _, hour, minute ->
                set(LocalDateTime.of(year, month + 1, day, hour, minute))
            }, now.hour, now.minute, DateFormat.is24HourFormat(activity)).apply {
                setOnDismissListener { onClosed() }
            }.show()
        }, now.year, now.monthValue - 1, now.dayOfMonth).apply {
            datePicker.minDate = System.currentTimeMillis() - 1000
            setOnDismissListener { if (!isDatePicked) onClosed() }
        }.show()
    }
}
