package com.app.nosatmosphereeffect.clock

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * An extra on the date line: the next alarm, the battery, or the user's own
 * words — drawn in the clock's own style, as part of the date.
 *
 * Stored as one string ([encode]/[decode]) so it travels as a single field.
 */
data class ClockInfo(val kind: Kind = Kind.NONE, val text: String = "") {

    enum class Kind(val id: String, val label: String) {
        NONE("none", "None"),
        ALARM("alarm", "Next alarm"),
        BATTERY("battery", "Battery"),
        ALARM_BATTERY("alarm_battery", "Alarm + battery"),
        TEXT("text", "Your text")
    }

    val isNone: Boolean get() = kind == Kind.NONE || (kind == Kind.TEXT && text.isBlank())

    fun encode(): String = if (kind == Kind.TEXT) "${kind.id}:${text.take(MAX_TEXT)}" else kind.id

    fun sanitized(): ClockInfo = copy(text = text.replace('\n', ' ').take(MAX_TEXT))

    companion object {
        const val MAX_TEXT = 28
        val DEFAULT = ClockInfo()

        fun decode(raw: String?): ClockInfo {
            if (raw.isNullOrBlank()) return DEFAULT
            val id = raw.substringBefore(':')
            val kind = Kind.entries.firstOrNull { it.id == id } ?: return DEFAULT
            val text = if (kind == Kind.TEXT) raw.substringAfter(':', "") else ""
            return ClockInfo(kind, text).sanitized()
        }
    }
}

/**
 * Reads what [ClockInfo] shows. Asked on every redraw but answers from a
 * cache that refreshes at most once a minute, and every value is coarse on
 * purpose — battery to the nearest 10% — because each new line of text costs
 * a distance-field build of the date line.
 *
 * Nothing is registered: the battery comes from the sticky broadcast, the
 * alarm from AlarmManager, so no listener runs and no permission is needed.
 */
internal class ClockInfoSource(context: Context) {
    private val appContext = context.applicationContext
    private var cachedMinute = Long.MIN_VALUE
    private var cachedFor: ClockInfo? = null
    private var cached: String? = null

    fun text(info: ClockInfo, nowMillis: Long): String? {
        if (info.isNone) return null
        val minute = nowMillis / 60_000L
        if (minute == cachedMinute && info == cachedFor) return cached
        cachedMinute = minute
        cachedFor = info
        cached = when (info.kind) {
            ClockInfo.Kind.NONE -> null
            ClockInfo.Kind.TEXT -> info.text.trim().ifEmpty { null }
            ClockInfo.Kind.ALARM -> alarm(nowMillis)
            ClockInfo.Kind.BATTERY -> battery()
            ClockInfo.Kind.ALARM_BATTERY -> listOfNotNull(alarm(nowMillis), battery())
                .joinToString(SEPARATOR).ifEmpty { null }
        }
        return cached
    }

    /** The next alarm if it rings within a day, e.g. "Alarm 7:00". */
    private fun alarm(nowMillis: Long): String? = runCatching {
        val manager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val next = manager?.nextAlarmClock?.triggerTime ?: return null
        if (next < nowMillis || next - nowMillis > DAY_MS) return null
        "Alarm " + DateFormat.getTimeFormat(appContext).format(java.util.Date(next))
    }.getOrNull()

    /** "80%", or "Charging 80%". */
    private fun battery(): String? {
        val state = readBattery() ?: return null
        return if (state.charging) "Charging ${state.percent}%" else "${state.percent}%"
    }

    /** Battery to the nearest 10%, and whether it is plugged in. */
    data class Battery(val percent: Int, val charging: Boolean)

    private var batteryMinute = Long.MIN_VALUE
    private var batteryCached: Battery? = null

    /** The battery, read at most once a minute; null when it cannot be read. */
    fun batteryState(nowMillis: Long): Battery? {
        val minute = nowMillis / 60_000L
        if (minute != batteryMinute) {
            batteryMinute = minute
            batteryCached = readBattery()
        }
        return batteryCached
    }

    private fun readBattery(): Battery? = runCatching {
        val status: Intent = ContextCompat.registerReceiver(
            appContext,
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        ) ?: return null
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val percent = ((level * 100f / scale) / 10f).roundToInt() * 10
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        Battery(percent, plugged)
    }.getOrNull()

    companion object {
        const val SEPARATOR = "  ·  "
        private const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}
