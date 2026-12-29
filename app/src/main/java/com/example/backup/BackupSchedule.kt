package com.example.backup

import java.util.Calendar
import java.util.TimeZone

/** A week ends on Sunday at 8 pm, local time. */
object BackupSchedule {
    private const val CLOSING_HOUR = 20

    fun latestWeekEnd(now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, CLOSING_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        while (cal.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY || cal.timeInMillis > now) {
            cal.add(Calendar.DAY_OF_MONTH, -1)
        }
        return cal.timeInMillis
    }

    /** Stays true until a backup succeeds, so a phone that was off on Sunday catches up later. */
    fun isDue(lastBackupAt: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): Boolean =
        lastBackupAt < latestWeekEnd(now, zone)
}
