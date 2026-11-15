package com.cloudora.core.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DateTimeUtils {
    private val monthYearFormat = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
    private val fullDateFormat = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())
    private val shortDateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    private val yearFormat = SimpleDateFormat("yyyy", Locale.getDefault())
    private val dayFormat = SimpleDateFormat("EEE, MMM d", Locale.getDefault())

    fun formatYear(timestamp: Long): String = yearFormat.format(Date(timestamp))

    fun formatDayTitle(timestamp: Long): String {
        val now = System.currentTimeMillis()
        val diffDays = (now - timestamp) / (1000 * 60 * 60 * 24)
        return when {
            diffDays == 0L -> "Today"
            diffDays == 1L -> "Yesterday"
            diffDays in 2..6 -> "Recent Days"
            else -> monthYearFormat.format(Date(timestamp))
        }
    }

    fun formatDaySubtext(timestamp: Long): String = dayFormat.format(Date(timestamp))

    fun formatMonthYear(timestamp: Long): String {
        return monthYearFormat.format(Date(timestamp))
    }

    fun formatFullDate(timestamp: Long): String {
        return fullDateFormat.format(Date(timestamp))
    }

    fun formatShortDate(timestamp: Long): String {
        return shortDateFormat.format(Date(timestamp))
    }
}

