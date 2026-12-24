package com.malluwayne.batbloom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * Today's date, the same for every screen. A screen left open overnight used to keep yesterday's until something else
 * redrew it, so questions could be logged on the wrong day. It's looked at again when the date, the clock or the time
 * zone changes, whenever the app comes to the front, and with every tick of a screen's own clock.
 */
object Today {
    data class Day(val date: LocalDate, val zone: ZoneId)

    private fun read(clock: Clock) = Day(LocalDate.now(clock), clock.zone)
    private val _day = MutableStateFlow(read(Clock.systemDefaultZone()))
    val day: StateFlow<Day> = _day

    fun refresh(clock: Clock = Clock.systemDefaultZone()) { _day.value = read(clock) }

    fun watch(context: Context) {
        val changes = IntentFilter(Intent.ACTION_DATE_CHANGED).apply { addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) }
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = refresh()
        }, changes, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}
