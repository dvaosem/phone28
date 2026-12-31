package org.fossify.phone.helpers

import java.time.LocalDate
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

/** Contacts keep birthdays as 1986-12-25, or as --12-25 when the year is not known. */
object ContactDates {
    fun parse(value: String): LocalDate? = runCatching { LocalDate.parse(value.take(10)) }.getOrNull()

    /** Days to the next birthday, 0 is today. */
    fun daysTo(value: String, today: LocalDate = LocalDate.now()): Int? {
        val day = parse(value)?.let { MonthDay.from(it) } ?: runCatching { MonthDay.parse(value) }.getOrNull() ?: return null
        val next = day.atYear(today.year).takeIf { !it.isBefore(today) } ?: day.atYear(today.year + 1)
        return ChronoUnit.DAYS.between(today, next).toInt()
    }

    fun format(value: String): String {
        parse(value)?.let { return it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) }
        return runCatching { MonthDay.parse(value).format(DateTimeFormatter.ofPattern("d. MMMM")) }.getOrDefault(value)
    }
}
