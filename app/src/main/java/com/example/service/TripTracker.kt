package com.example.service

import android.content.Context
import android.content.SharedPreferences
import com.example.data.UserEntity
import com.example.data.VehicleEntity
import com.example.util.SupabaseAuth
import com.example.util.SupabaseSyncManager
import com.example.util.SupabaseSyncManager.SendResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class SyncState(val pending: Int = 0, val lastSentAt: Long = 0L, val error: String? = null)

data class TripSummary(
    val vehicleName: String,
    val licensePlate: String,
    val distanceKm: Double,
    val durationMs: Long,
    val topSpeedKmh: Int,
    val overspeedCount: Int,
    val hadGps: Boolean
)

/**
 * แหล่งข้อมูลเดียวของทริปที่กำลังวิ่ง ใช้ร่วมกันระหว่าง Service ที่รับ GPS กับหน้าจอ
 * ทุกพิกัดลงคิวในเครื่องก่อน แล้วค่อยส่งขึ้น Supabase
 */
object TripTracker {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val sending = Mutex()
    private lateinit var prefs: SharedPreferences
    private lateinit var queue: PendingQueue

    private val _trip = MutableStateFlow(TripState())
    val trip: StateFlow<TripState> = _trip.asStateFlow()

    private val _sync = MutableStateFlow(SyncState())
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    private val _summary = MutableStateFlow<TripSummary?>(null)
    val summary: StateFlow<TripSummary?> = _summary.asStateFlow()

    /** พิกัดสดสำหรับแสดงบนจอเท่านั้น */
    private val _live = MutableStateFlow<Fix?>(null)
    val live: StateFlow<Fix?> = _live.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (::queue.isInitialized) return
        prefs = context.getSharedPreferences("current_trip", Context.MODE_PRIVATE)
        queue = PendingQueue(File(context.filesDir, "pending_rows.jsonl"))
        prefs.getString("state", null)?.let {
            try { _trip.value = fromJson(JSONObject(it)) } catch (e: Exception) { }
        }
        refreshPending()
    }

    @Synchronized
    fun start(vehicle: VehicleEntity, user: UserEntity) {
        if (_trip.value.active) return
        _summary.value = null
        save(
            TripState(
                active = true,
                uid = SupabaseAuth.userId(),
                userId = user.id,
                vehicleId = vehicle.id,
                vehicleName = vehicle.name,
                licensePlate = vehicle.licensePlate,
                driverName = user.name.ifBlank { user.username },
                officeName = user.officeName.ifBlank { vehicle.officeName },
                postalCode = user.postalCode.ifBlank { vehicle.postalCode },
                provinceGroup = user.provinceGroup.ifBlank { vehicle.provinceGroup },
                startedAt = System.currentTimeMillis()
            )
        )
    }

    @Synchronized
    fun setPaused(paused: Boolean) {
        val s = _trip.value
        if (!s.active || s.paused == paused) return
        val now = System.currentTimeMillis()
        val status = if (paused) "PAUSED" else "IDLE"
        save(
            s.copy(
                paused = paused, speedKmh = 0, overspeeding = false, idleSince = 0L, restLogged = false,
                recordedAt = now, recordedStatus = status
            )
        )
        if (s.hasFix) {
            enqueue("location_history", locationRow(_trip.value, status, now))
            flushSoon()
        }
    }

    fun showLive(fix: Fix) {
        _live.value = fix
    }

    @Synchronized
    fun onFix(fix: Fix): TripStep {
        _live.value = fix
        val step = TripLogic.onFix(_trip.value, fix)
        if (step.state === _trip.value) return step
        // เขียนลงเครื่องเฉพาะตอนบันทึกพิกัด ไม่ต้องเขียนทุกวินาที
        if (step.record != null) save(step.state) else _trip.value = step.state

        val s = step.state
        if (step.firstFix) enqueue("vehicle_usage_logs", usageRow(s, "IN_PROGRESS", s.startedAt, null))
        step.events.filterIsInstance<TripEvent.RestStop>().forEach {
            enqueue("vehicle_usage_logs", usageRow(s, "Rest Stop", it.sinceMs, it.untilMs))
        }
        if (step.record != null) {
            enqueue("location_history", locationRow(s, step.record, fix.timeMs))
            flushSoon()
        }
        return step
    }

    /** จบทริป เรียกซ้ำได้ ครั้งถัดไปจะไม่ทำอะไร */
    @Synchronized
    fun finish(): TripSummary? {
        val s = _trip.value
        if (!s.active) return null
        val now = System.currentTimeMillis()
        if (s.hasFix) {
            enqueue("location_history", locationRow(s.copy(speedKmh = 0), "COMPLETED", now))
            enqueue("vehicle_usage_logs", usageRow(s, "COMPLETED", s.startedAt, now))
        }
        val result = TripSummary(
            s.vehicleName, s.licensePlate, s.distanceM / 1000.0, now - s.startedAt,
            s.topSpeedKmh, s.overspeedCount, s.hasFix
        )
        _summary.value = result
        save(TripState())
        flushSoon()
        return result
    }

    fun dismissSummary() {
        _summary.value = null
    }

    fun flushSoon() {
        scope.launch { flush() }
    }

    /** ส่งทุกแถวที่ค้างของผู้ใช้ที่ล็อกอินอยู่ คืน true เมื่อไม่เหลือค้าง */
    suspend fun flush(): Boolean {
        if (!sending.tryLock()) return false
        try {
            while (true) {
                val uid = SupabaseAuth.userId()
                if (uid.isBlank()) break
                val batch = queue.nextBatch(uid)
                if (batch.isEmpty()) break
                var error: String? = null
                var refused: String? = null
                when (val r = SupabaseSyncManager.sendRows(batch[0].table, batch.map { it.row })) {
                    is SendResult.Ok -> queue.remove(batch)
                    is SendResult.Retry -> error = r.message
                    is SendResult.Rejected -> {
                        // บางแถวในชุดมีปัญหา ส่งทีละแถวเพื่อไม่ให้แถวเดียวทำให้ทั้งหมดค้าง
                        for (entry in batch) {
                            val one = SupabaseSyncManager.sendRows(entry.table, listOf(entry.row))
                            if (one is SendResult.Retry) { error = one.message; break }
                            if (one is SendResult.Rejected) refused = one.message
                            queue.remove(listOf(entry))
                        }
                    }
                }
                refreshPending()
                if (error != null) {
                    _sync.value = _sync.value.copy(error = error)
                    return false
                }
                _sync.value = if (refused != null) _sync.value.copy(error = refused)
                else _sync.value.copy(lastSentAt = System.currentTimeMillis(), error = null)
            }
            refreshPending()
            return _sync.value.pending == 0
        } finally {
            sending.unlock()
        }
    }

    // ------------------------------------------------------------------

    private fun enqueue(table: String, row: JSONObject) {
        queue.add(PendingQueue.Entry(_trip.value.uid, table, row))
        refreshPending()
    }

    fun refreshPending() {
        val uid = SupabaseAuth.userId().ifBlank { _trip.value.uid }
        _sync.value = _sync.value.copy(pending = queue.size(uid))
    }

    private fun save(s: TripState) {
        _trip.value = s
        prefs.edit().putString("state", toJson(s).toString()).apply()
    }

    private fun baseRow(prefix: String, s: TripState, status: String) = JSONObject()
        .put("id", SupabaseSyncManager.newRowId(prefix))
        .put("vehicle_id", s.vehicleId.toLongOrNull() ?: s.vehicleId)
        .put("license_plate", s.licensePlate)
        .put("driver_name", s.driverName)
        .put("office_name", s.officeName)
        .put("postal_code", s.postalCode)
        .put("province_group", s.provinceGroup)
        .put("status", status)

    private fun locationRow(s: TripState, status: String, at: Long) = baseRow("L", s, status)
        .put("latitude", s.lat)
        .put("longitude", s.lng)
        .put("speed_kmh", s.speedKmh)
        .put("heading_bearing", s.heading.toDouble())
        .put("timestamp", at)
        .put("created_at", iso(at))

    private fun usageRow(s: TripState, status: String, from: Long, to: Long?): JSONObject {
        val rest = status == "Rest Stop"
        val row = baseRow("U", s, status)
            .put("user_id", s.userId)
            .put("start_time", iso(from))
            .put("start_lat", if (rest) s.lat else s.startLat)
            .put("start_lng", if (rest) s.lng else s.startLng)
            .put("created_at", iso(to ?: from))
        if (to != null) {
            row.put("end_time", iso(to)).put("end_lat", s.lat).put("end_lng", s.lng)
                .put("total_distance_km", if (rest) 0.0 else Math.round(s.distanceM / 10.0) / 100.0)
                .put("max_speed_kmh", if (rest) 0 else s.topSpeedKmh)
        }
        return row
    }

    private fun iso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    private fun toJson(s: TripState) = JSONObject()
        .put("active", s.active).put("paused", s.paused).put("uid", s.uid).put("userId", s.userId)
        .put("vehicleId", s.vehicleId).put("vehicleName", s.vehicleName).put("licensePlate", s.licensePlate)
        .put("driverName", s.driverName).put("officeName", s.officeName).put("postalCode", s.postalCode)
        .put("provinceGroup", s.provinceGroup).put("startedAt", s.startedAt).put("distanceM", s.distanceM)
        .put("topSpeedKmh", s.topSpeedKmh).put("overspeedCount", s.overspeedCount).put("hasFix", s.hasFix)
        .put("startLat", s.startLat).put("startLng", s.startLng).put("lat", s.lat).put("lng", s.lng)
        .put("heading", s.heading.toDouble()).put("seenAt", s.seenAt).put("recordedAt", s.recordedAt)
        .put("recordedStatus", s.recordedStatus).put("idleSince", s.idleSince).put("restLogged", s.restLogged)

    private fun fromJson(o: JSONObject) = TripState(
        active = o.getBoolean("active"), paused = o.getBoolean("paused"), uid = o.getString("uid"),
        userId = o.getString("userId"), vehicleId = o.getString("vehicleId"), vehicleName = o.getString("vehicleName"),
        licensePlate = o.getString("licensePlate"), driverName = o.getString("driverName"),
        officeName = o.getString("officeName"), postalCode = o.getString("postalCode"),
        provinceGroup = o.getString("provinceGroup"), startedAt = o.getLong("startedAt"),
        distanceM = o.getDouble("distanceM"), topSpeedKmh = o.getInt("topSpeedKmh"),
        overspeedCount = o.getInt("overspeedCount"), hasFix = o.getBoolean("hasFix"),
        startLat = o.getDouble("startLat"), startLng = o.getDouble("startLng"), lat = o.getDouble("lat"),
        lng = o.getDouble("lng"), heading = o.getDouble("heading").toFloat(), seenAt = o.getLong("seenAt"),
        recordedAt = o.getLong("recordedAt"), recordedStatus = o.getString("recordedStatus"),
        idleSince = o.getLong("idleSince"), restLogged = o.getBoolean("restLogged")
    )
}
