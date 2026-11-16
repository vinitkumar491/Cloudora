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

    private val dayTitleCache = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val yearCache = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val monthYearCache = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val daySubtextCache = java.util.concurrent.ConcurrentHashMap<Long, String>()

    fun formatYear(timestamp: Long): String {
        val yearKey = timestamp / (86_400_000L * 365)
        return yearCache.computeIfAbsent(yearKey) {
            synchronized(yearFormat) { yearFormat.format(Date(timestamp)) }
        }
    }

    fun formatDayTitle(timestamp: Long): String {
        val dayKey = timestamp / 86_400_000L
        return dayTitleCache.computeIfAbsent(dayKey) {
            val now = System.currentTimeMillis()
            val diffDays = (now - timestamp) / 86_400_000L
            when {
                diffDays == 0L -> "Today"
                diffDays == 1L -> "Yesterday"
                diffDays in 2..6 -> "Recent Days"
                else -> synchronized(monthYearFormat) { monthYearFormat.format(Date(timestamp)) }
            }
        }
    }

    fun formatDaySubtext(timestamp: Long): String {
        val dayKey = timestamp / 86_400_000L
        return daySubtextCache.computeIfAbsent(dayKey) {
            synchronized(dayFormat) { dayFormat.format(Date(timestamp)) }
        }
    }

    fun formatMonthYear(timestamp: Long): String {
        val monthKey = timestamp / (86_400_000L * 28)
        return monthYearCache.computeIfAbsent(monthKey) {
            synchronized(monthYearFormat) { monthYearFormat.format(Date(timestamp)) }
        }
    }

    fun formatFullDate(timestamp: Long): String {
        return synchronized(fullDateFormat) { fullDateFormat.format(Date(timestamp)) }
    }

    fun formatShortDate(timestamp: Long): String {
        return synchronized(shortDateFormat) { shortDateFormat.format(Date(timestamp)) }
    }
}

