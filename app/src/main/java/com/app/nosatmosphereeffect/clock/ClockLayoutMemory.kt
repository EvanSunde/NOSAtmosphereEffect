package com.app.nosatmosphereeffect.clock

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.abs

/**
 * Per-photo layout choices: which of the best layouts to use ("Try another
 * layout"), a layout kept exactly as it is ("Keep this layout"), and areas the
 * clock must stay out of ("Avoid this area").
 *
 * Records are small strings keyed by the photo's [ClockScene.fingerprint] and
 * matched to the nearest fingerprint, so the same photo is recognised in the
 * wallpaper and in the editor whatever resolution each decoded it at. No
 * copy of any wallpaper is stored. The wallpaper and the editor share this
 * process, so a change in the editor is seen by the wallpaper at once; its
 * [version] tells a face to look again.
 */
object ClockLayoutMemory {

    data class Kept(
        val placement: ClockPlacement,
        val composition: ClockAdaptation.Composition,
        val split: Boolean
    )

    data class Record(
        val fingerprint: ByteArray,
        /** 0 is the best layout; each step tries the next; see [ClockLayoutVariants]. */
        val variant: Int = 0,
        val kept: Kept? = null,
        /** Areas to stay out of, as screen fractions. */
        val avoid: List<ClockBoxRect> = emptyList()
    ) {
        val isEmpty: Boolean get() = variant == 0 && kept == null && avoid.isEmpty()

        override fun equals(other: Any?): Boolean =
            other is Record && fingerprint.contentEquals(other.fingerprint) && variant == other.variant &&
                kept == other.kept && avoid == other.avoid

        override fun hashCode(): Int =
            ((fingerprint.contentHashCode() * 31 + variant) * 31 + (kept?.hashCode() ?: 0)) * 31 + avoid.hashCode()
    }

    /** Bumped on every change; part of a face's placement key. */
    @Volatile var version: Int = 0
        private set

    private val lock = Any()
    private var loaded = false
    private var preferences: SharedPreferences? = null
    private val records = ArrayList<Record>()

    /** The record for [fingerprint], or null when the photo has none. */
    fun find(context: Context, fingerprint: ByteArray?): Record? {
        fingerprint ?: return null
        synchronized(lock) {
            ensureLoaded(context)
            return nearestLocked(fingerprint)
        }
    }

    /** Changes the record for [fingerprint] with [change]; an empty result is removed. */
    fun update(context: Context, fingerprint: ByteArray, change: (Record) -> Record) {
        synchronized(lock) {
            ensureLoaded(context)
            val existing = nearestLocked(fingerprint)
            val next = change(existing ?: Record(fingerprint))
            if (existing != null) records.remove(existing)
            if (!next.isEmpty) {
                records.add(0, next)
                while (records.size > MAX_RECORDS) records.removeAt(records.size - 1)
            }
            version++
            saveLocked()
        }
    }

    private fun nearestLocked(fingerprint: ByteArray): Record? {
        var best: Record? = null
        var bestDistance = Int.MAX_VALUE
        for (record in records) {
            val distance = distance(record.fingerprint, fingerprint)
            if (distance < bestDistance) {
                bestDistance = distance
                best = record
            }
        }
        return best?.takeIf { bestDistance <= MAX_DISTANCE }
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        preferences = prefs
        val raw = runCatching { prefs.getString(KEY, null) }.getOrNull() ?: return
        raw.split('\n').mapNotNullTo(records) { decode(it) }
    }

    private fun saveLocked() {
        val encoded = records.joinToString("\n") { encode(it) }
        runCatching { preferences?.edit()?.putString(KEY, encoded)?.apply() }
    }

    internal fun distance(a: ByteArray, b: ByteArray): Int {
        if (a.size != b.size) return Int.MAX_VALUE
        var sum = 0
        for (i in a.indices) sum += abs(a[i] - b[i])
        return sum
    }

    // fingerprint hex | variant | kept: cx,top,h,ws,composition,split | avoid: l,t,r,b;...
    internal fun encode(record: Record): String {
        val fingerprint = record.fingerprint.joinToString("") { (it.toInt() and 0xF).toString(16) }
        val kept = record.kept?.let {
            "${it.placement.centerX},${it.placement.top},${it.placement.height},${it.placement.widthScale}," +
                "${it.composition.id},${if (it.split) 1 else 0}"
        } ?: ""
        val avoid = record.avoid.joinToString(";") { "${it.left},${it.top},${it.right},${it.bottom}" }
        return "$fingerprint|${record.variant}|$kept|$avoid"
    }

    internal fun decode(line: String): Record? = runCatching {
        val parts = line.split('|')
        if (parts.size < 4) return null
        val fingerprint = ByteArray(parts[0].length) { i -> parts[0][i].digitToInt(16).toByte() }
        if (fingerprint.isEmpty()) return null
        val kept = parts[2].takeIf { it.isNotBlank() }?.split(',')?.let { k ->
            Kept(
                ClockPlacement(k[0].toFloat(), k[1].toFloat(), k[2].toFloat(), k[3].toFloat()),
                ClockAdaptation.Composition.entries.firstOrNull { it.id == k[4] } ?: ClockAdaptation.Composition.AUTO,
                k[5] == "1"
            )
        }
        val avoid = parts[3].takeIf { it.isNotBlank() }?.split(';')?.map { r ->
            val v = r.split(',').map { it.toFloat() }
            ClockBoxRect(v[0], v[1], v[2], v[3])
        } ?: emptyList()
        Record(fingerprint, parts[1].toIntOrNull() ?: 0, kept, avoid)
    }.getOrNull()

    private const val PREFS = "clock_layouts"
    private const val KEY = "records"
    private const val MAX_RECORDS = 64
    /** Summed level difference over the 36 cells that still counts as the same photo. */
    private const val MAX_DISTANCE = 20
}

/**
 * What "Try another layout" steps through: the three best placements, each
 * with every composition. Variant 0 is the automatic choice.
 */
object ClockLayoutVariants {
    private val compositions: List<ClockAdaptation.Composition?> = listOf(
        null,
        ClockAdaptation.Composition.STEPPED,
        ClockAdaptation.Composition.ARCH,
        ClockAdaptation.Composition.SPLIT,
        ClockAdaptation.Composition.FLAT
    )
    const val PLACEMENTS = 3
    val COUNT: Int get() = PLACEMENTS * compositions.size

    /** Which of the ranked placements variant [variant] uses, 0 = best. */
    fun placementRank(variant: Int): Int = Math.floorMod(variant, COUNT) % PLACEMENTS

    /** The composition variant [variant] forces, or null to keep the setting. */
    fun composition(variant: Int): ClockAdaptation.Composition? =
        compositions[Math.floorMod(variant, COUNT) / PLACEMENTS]
}
