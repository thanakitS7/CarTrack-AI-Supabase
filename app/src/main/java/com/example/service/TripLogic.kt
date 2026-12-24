package com.example.service

import com.example.util.GeoUtils

/** พิกัดหนึ่งครั้งที่ได้จาก GPS ของเครื่อง */
data class Fix(
    val lat: Double,
    val lng: Double,
    val speedKmh: Int,
    val heading: Float,
    val accuracyM: Float,
    val timeMs: Long
)

/** ข้อมูลทริปที่กำลังวิ่งอยู่ บันทึกลงเครื่องตลอด จึงไม่หายเมื่อแอปถูกปิด */
data class TripState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val uid: String = "",
    val userId: String = "",
    val vehicleId: String = "",
    val vehicleName: String = "",
    val licensePlate: String = "",
    val driverName: String = "",
    val officeName: String = "",
    val postalCode: String = "",
    val provinceGroup: String = "",
    val startedAt: Long = 0L,
    val distanceM: Double = 0.0,
    val topSpeedKmh: Int = 0,
    val overspeeding: Boolean = false,
    val overspeedCount: Int = 0,
    val hasFix: Boolean = false,
    val startLat: Double = 0.0,
    val startLng: Double = 0.0,
    /** ตำแหน่งล่าสุดที่นับระยะทางแล้ว ใช้เป็นตำแหน่งที่ส่งขึ้นระบบ */
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val heading: Float = 0f,
    val speedKmh: Int = 0,
    val seenAt: Long = 0L,
    val recordedAt: Long = 0L,
    val recordedStatus: String = "",
    val idleSince: Long = 0L,
    val restLogged: Boolean = false
)

sealed class TripEvent {
    data class Overspeed(val speedKmh: Int) : TripEvent()
    data class RestStop(val sinceMs: Long, val untilMs: Long) : TripEvent()
}

/** record = สถานะที่ต้องบันทึกพิกัดตอนนี้ หรือ null ถ้ายังไม่ถึงเวลา */
data class TripStep(
    val state: TripState,
    val record: String? = null,
    val firstFix: Boolean = false,
    val events: List<TripEvent> = emptyList()
)

object TripLogic {
    const val SPEED_LIMIT_KMH = 90
    const val MOVING_INTERVAL_MS = 10_000L
    const val IDLE_INTERVAL_MS = 60_000L

    // เว็บถือว่าขาดสัญญาณเมื่อไม่มีพิกัดเกิน 15 นาที จึงต้องส่งถี่กว่านั้นแม้พักรถ
    const val PAUSED_INTERVAL_MS = 5 * 60_000L
    const val REST_STOP_MS = 30 * 60_000L

    private const val MAX_ACCURACY_M = 60f
    private const val MAX_REAL_SPEED_KMH = 180.0

    fun onFix(s: TripState, f: Fix): TripStep {
        if (!s.active || f.timeMs <= s.seenAt) return TripStep(s)

        if (s.paused) {
            val due = s.hasFix && f.timeMs - s.recordedAt >= PAUSED_INTERVAL_MS
            return if (due) TripStep(s.copy(recordedAt = f.timeMs, recordedStatus = "PAUSED"), "PAUSED") else TripStep(s)
        }

        if (f.accuracyM > MAX_ACCURACY_M) return TripStep(s)

        val speed = f.speedKmh.coerceAtLeast(0)
        if (speed > MAX_REAL_SPEED_KMH) return TripStep(s)
        val moving = speed > 3
        val status = if (moving) "MOVING" else "IDLE"

        if (!s.hasFix) {
            return TripStep(
                s.copy(
                    hasFix = true, startLat = f.lat, startLng = f.lng, lat = f.lat, lng = f.lng,
                    heading = f.heading, speedKmh = speed, topSpeedKmh = speed, seenAt = f.timeMs,
                    recordedAt = f.timeMs, recordedStatus = status, idleSince = if (moving) 0L else f.timeMs
                ),
                record = status, firstFix = true
            )
        }

        val meters = GeoUtils.distanceMeters(s.lat, s.lng, f.lat, f.lng)
        val impliedKmh = meters / ((f.timeMs - s.seenAt) / 1000.0) * 3.6
        // จอดนิ่ง GPS จะแกว่งไปมา จึงนับระยะเมื่อห่างจากจุดเดิมจริง ๆ เท่านั้น
        val moved = meters >= (if (moving) 10.0 else maxOf(50.0, f.accuracyM * 1.5))
        if (moved && impliedKmh > MAX_REAL_SPEED_KMH) return TripStep(s) // พิกัดกระโดด

        val events = mutableListOf<TripEvent>()
        val over = speed > SPEED_LIMIT_KMH
        if (over && !s.overspeeding) events += TripEvent.Overspeed(speed)

        val idleSince = when {
            moved -> 0L
            s.idleSince == 0L -> f.timeMs
            else -> s.idleSince
        }
        var restLogged = s.restLogged && !moved
        if (idleSince != 0L && !restLogged && f.timeMs - idleSince >= REST_STOP_MS) {
            restLogged = true
            events += TripEvent.RestStop(idleSince, f.timeMs)
        }

        val sinceRecord = f.timeMs - s.recordedAt
        val due = sinceRecord >= (if (moving) MOVING_INTERVAL_MS else IDLE_INTERVAL_MS) ||
            (status != s.recordedStatus && sinceRecord >= 5_000L)

        return TripStep(
            s.copy(
                distanceM = if (moved) s.distanceM + meters else s.distanceM,
                lat = if (moved) f.lat else s.lat,
                lng = if (moved) f.lng else s.lng,
                heading = if (moving) f.heading else s.heading,
                speedKmh = speed,
                topSpeedKmh = maxOf(s.topSpeedKmh, speed),
                overspeeding = over,
                overspeedCount = s.overspeedCount + if (over && !s.overspeeding) 1 else 0,
                seenAt = f.timeMs,
                idleSince = idleSince,
                restLogged = restLogged,
                recordedAt = if (due) f.timeMs else s.recordedAt,
                recordedStatus = if (due) status else s.recordedStatus
            ),
            record = if (due) status else null,
            events = events
        )
    }
}
