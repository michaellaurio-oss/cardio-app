package com.laurio.slamlog.data

import android.content.Context
import org.json.JSONArray
import java.io.File

/** Saves workout history as a JSON file in the app's private storage. */
class SessionStore(context: Context) {
    private val file = File(context.filesDir, "sessions.json")

    @Synchronized
    fun load(): List<Session> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            val list = (0 until arr.length()).map { Session.fromJson(arr.getJSONObject(it)) }
            val fixed = list.map(::repairBikeDistance).map(::fillZone2Incline)
            if (fixed != list) write(fixed)
            fixed.sortedByDescending { it.startMillis }
        } catch (e: Exception) {
            // Keep a copy of an unreadable file instead of silently overwriting it later.
            runCatching { file.copyTo(File(file.parentFile, "sessions-unreadable-${System.currentTimeMillis()}.json")) }
            file.delete()
            emptyList()
        }
    }

    @Synchronized
    fun save(session: Session) {
        write(load().filter { it.id != session.id } + session)
    }

    @Synchronized
    fun delete(id: Long) {
        write(load().filter { it.id != id })
    }

    /**
     * One-time repair (Dec 2026): bike rides saved before distance came from speed × time used the bike's
     * own distance counter, which read 5-6× too high (a 31-minute ride saved as 22 miles, 43 mph). Any bike
     * interval faster than 25 mph is impossible, so its distance is re-estimated at 7.9 mph, the speed
     * Michael saw on that ride. Rides saved since the fix are never that fast, so this changes nothing else.
     */
    private fun repairBikeDistance(s: Session): Session {
        val bike = s.activity == Activity.BIKE || s.zone2Machine == "bike"
        if (!bike) return s
        val tooFast = s.sets.any { it.durationSec > 0 && it.meters.toDouble() / it.durationSec > MAX_BIKE_MPS }
        if (!tooFast) return s
        return s.copy(sets = s.sets.map {
            if (it.durationSec > 0 && it.meters.toDouble() / it.durationSec > MAX_BIKE_MPS)
                it.copy(meters = (it.durationSec * ESTIMATE_MPS).toInt()) else it
        })
    }

    /**
     * One-time fill (Dec 2026): zone 2 treadmill sessions from before incline was logged saved 0%. Michael
     * walks at 3% almost always and asked for those to read 3%. Only sessions before 30 Dec 2026 with no
     * incline recorded are changed; later ones keep what he logs.
     */
    private fun fillZone2Incline(s: Session): Session {
        if (!s.isZone2 || s.zone2Machine != "run" || s.startMillis >= INCLINE_CUTOFF_MS) return s
        if (s.sets.none { it.inclineTenths == 0 }) return s
        return s.copy(sets = s.sets.map { if (it.inclineTenths == 0) it.copy(inclineTenths = 30) else it })
    }

    private companion object {
        /** 30 Dec 2026, 00:00 Los Angeles. */
        const val INCLINE_CUTOFF_MS = 1_798_617_600_000L
        const val MAX_BIKE_MPS = 25 / 2.2369363 // 25 mph
        const val ESTIMATE_MPS = 7.9 / 2.2369363 // 7.9 mph
    }

    private fun write(list: List<Session>) {
        val arr = JSONArray()
        list.sortedBy { it.startMillis }.forEach { arr.put(it.toJson()) }
        val tmp = File(file.parentFile, "sessions.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(arr.toString())
            tmp.delete()
        }
    }
}
