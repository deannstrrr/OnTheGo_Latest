package com.onthego.qc.data.commute

import java.util.Calendar
import java.util.TimeZone

/** Planning assumptions only; not measured congestion or a live traffic feed. */
internal fun estimatedRoadDelayPercent(nowMillis: Long = System.currentTimeMillis()): Int {
    val local = Calendar.getInstance(TimeZone.getTimeZone("Asia/Manila"))
    local.timeInMillis = nowMillis
    val weekday = local.get(Calendar.DAY_OF_WEEK) in Calendar.MONDAY..Calendar.FRIDAY
    val hour = local.get(Calendar.HOUR_OF_DAY)
    return when {
        weekday && (hour in 7..9 || hour in 17..19) -> 35
        hour in 6..21 -> 15
        else -> 0
    }
}
