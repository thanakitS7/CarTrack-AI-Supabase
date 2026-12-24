package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.RouteGeofenceEntity
import com.example.data.TrackingRepository
import com.example.data.VehicleEntity
import com.example.service.Fix
import com.example.service.TrackingForegroundService
import com.example.service.TripLogic
import com.example.service.TripTracker
import com.example.util.SupabaseSyncManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class TrackingViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val repository = TrackingRepository(db.appDao())

    val allVehicles = repository.allVehicles.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allRoutes = repository.allRoutes.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allAlerts = repository.allAlerts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allUsers = repository.allUsers.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val prefs = application.getSharedPreferences("autoguard_user_session", Context.MODE_PRIVATE)

    private val _currentUser = MutableStateFlow<com.example.data.UserEntity?>(null)
    val currentUser: StateFlow<com.example.data.UserEntity?> = _currentUser.asStateFlow()

    private val _savedVehicleSelectedState = MutableStateFlow(false)
    val isVehicleSelectedPersisted: StateFlow<Boolean> = _savedVehicleSelectedState.asStateFlow()

    fun signIn(username: String, password: String, onResult: (Result<com.example.data.UserEntity>) -> Unit) {
        viewModelScope.launch {
            val result = com.example.util.SupabaseAuth.signIn(username, password)
            result.onSuccess { user ->
                loginUser(user)
                syncVehiclesFromCloud()
                syncUsersFromCloud()
            }
            onResult(result)
        }
    }

    fun register(
        username: String, password: String, name: String, phone: String,
        officeName: String, postalCode: String, provinceGroup: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            onResult(com.example.util.SupabaseAuth.register(username, password, name, phone, officeName, postalCode, provinceGroup))
        }
    }

    private fun loginUser(user: com.example.data.UserEntity) {
        _currentUser.value = user
        // ล็อกอินกลับเข้ามาระหว่างที่ทริปเดิมยังวิ่งอยู่ ให้กลับไปที่รถคันเดิม
        val running = TripTracker.trip.value
        if (running.active) {
            selectVehicle(running.vehicleId)
            setVehicleSelectedState(true)
        }
        TripTracker.refreshPending()
        TripTracker.flushSoon()
        prefs.edit()
            .putString("saved_user_id", user.id)
            .putString("saved_user_name", user.name)
            .putString("saved_user_username", user.username)
            .putString("saved_user_role", user.role)
            .putString("saved_user_phone", user.phone)
            .putString("saved_user_office", user.officeName)
            .putString("saved_user_postal", user.postalCode)
            .putString("saved_user_province", user.provinceGroup)
            .apply()
    }

    fun logout() {
        com.example.util.SupabaseAuth.clearSession()
        viewModelScope.launch { repository.replaceUsers(emptyList()) }
        _currentUser.value = null
        _savedVehicleSelectedState.value = false
        _selectedVehicleId.value = ""
        prefs.edit()
            .remove("saved_user_id")
            .remove("saved_user_name")
            .remove("saved_user_username")
            .remove("saved_user_role")
            .remove("saved_user_phone")
            .remove("saved_user_office")
            .remove("saved_user_postal")
            .remove("saved_user_province")
            .remove("saved_vehicle_id")
            .remove("is_vehicle_selected")
            .apply()
    }

    fun setVehicleSelectedState(selected: Boolean) {
        _savedVehicleSelectedState.value = selected
        prefs.edit().putBoolean("is_vehicle_selected", selected).apply()
    }

    private val _selectedVehicleId = MutableStateFlow("")
    val selectedVehicleId: StateFlow<String> = _selectedVehicleId.asStateFlow()

    /** ผลของคำสั่งที่ต้องบอกผู้ใช้ แสดงเป็นข้อความสั้นที่ MainActivity */
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 5)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    // ข้อมูลทริปมาจาก TripTracker ที่เดียว ซึ่ง Service เป็นผู้อัปเดต
    val trip = TripTracker.trip
    val sync = TripTracker.sync
    val tripSummary = TripTracker.summary
    val liveFix = TripTracker.live

    val isTripActive = trip.map { it.active }.stateIn(viewModelScope, SharingStarted.Eagerly, trip.value.active)
    val isOverspeeding = trip.map { it.overspeeding }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val tripDistanceMeters = trip.map { it.distanceM }.stateIn(viewModelScope, SharingStarted.Eagerly, trip.value.distanceM)
    val speedLimitKmh: StateFlow<Int> = MutableStateFlow(TripLogic.SPEED_LIMIT_KMH)

    // ระหว่างทริปใช้รถของทริปเสมอ แม้จะไปเปิดดูรถคันอื่นในหน้าจัดการ
    private val activeVehicleId = combine(_selectedVehicleId, trip) { selected, t ->
        if (t.active) t.vehicleId else selected
    }.distinctUntilChanged()

    val activeVehicle = combine(allVehicles, activeVehicleId, liveFix, trip) { vehicles, id, fix, t ->
        val vehicle = vehicles.firstOrNull { it.id == id }
        if (vehicle == null || fix == null) vehicle
        else vehicle.copy(
            currentLat = fix.lat,
            currentLng = fix.lng,
            speedKmh = if (t.paused) 0 else fix.speedKmh,
            headingBearing = if (fix.speedKmh > 3) fix.heading else vehicle.headingBearing,
            status = if (fix.speedKmh > 3 && !t.paused) "MOVING" else "IDLE",
            lastUpdateMillis = fix.timeMs
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeHistoryPoints = activeVehicleId.flatMapLatest { repository.getLocationHistory(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        // Restore user session if previously logged in
        // เครื่องที่ล็อกอินค้างจากแอปเวอร์ชันเก่าจะไม่มี session จริง จึงต้องล็อกอินใหม่
        com.example.util.SupabaseAuth.init(application)
        TripTracker.init(application)
        val savedUserId = prefs.getString("saved_user_id", null)
        val savedUserName = prefs.getString("saved_user_name", null)
        if (com.example.util.SupabaseAuth.hasSession() && !savedUserId.isNullOrBlank() && !savedUserName.isNullOrBlank()) {
            _currentUser.value = com.example.data.UserEntity(
                id = savedUserId,
                name = savedUserName,
                username = prefs.getString("saved_user_username", "") ?: "",
                role = prefs.getString("saved_user_role", "DRIVER") ?: "DRIVER",
                phone = prefs.getString("saved_user_phone", "") ?: "",
                officeName = prefs.getString("saved_user_office", "ปณ.เมืองขอนแก่น") ?: "ปณ.เมืองขอนแก่น",
                postalCode = prefs.getString("saved_user_postal", "40000") ?: "40000",
                provinceGroup = prefs.getString("saved_user_province", "ขอนแก่น (ขก)") ?: "ขอนแก่น (ขก)"
            )
        }

        val savedVehId = prefs.getString("saved_vehicle_id", null)
        if (!savedVehId.isNullOrBlank()) {
            _selectedVehicleId.value = savedVehId
        }
        val isVehSelected = prefs.getBoolean("is_vehicle_selected", false)
        _savedVehicleSelectedState.value = isVehSelected

        viewModelScope.launch {
            // แอปถูกปิดระหว่างทริป ให้ติดตามต่อทันทีที่เปิดกลับมา
            if (TripTracker.trip.value.active) startTracking()
            // ล้างรายชื่อเดิม (เวอร์ชันเก่าเก็บรหัสผ่านไว้ในเครื่อง) แล้วดึงใหม่เฉพาะที่มีสิทธิ์เห็น
            repository.replaceUsers(emptyList())
            repository.pruneOldData()
            if (_currentUser.value != null) {
                com.example.util.SupabaseAuth.refreshProfile()
                    .onSuccess { loginUser(it) } // สิทธิ์อาจถูกแก้ระหว่างที่ปิดแอป
                    .onFailure { if (it is com.example.util.SupabaseAuth.AuthException) logout() }
            }
            syncVehiclesFromCloud()
            syncUsersFromCloud()
            var minutes = 0
            while (isActive) {
                delay(60_000)
                minutes++
                if (_currentUser.value != null && !com.example.util.SupabaseAuth.hasSession()) logout()
                TripTracker.flushSoon() // พิกัดที่ค้างจากตอนไม่มีเน็ต
                if (minutes % 5 == 0) syncVehiclesFromCloud() // รายชื่อรถเปลี่ยนไม่บ่อย
            }
        }

        // Poll สำหรับแจ้งเตือนที่ฝั่งเซิร์ฟเวอร์ (Supabase Edge Function "ai-anomaly") ตรวจพบ
        // เช่น ขับเร็วเกิน/ออกนอกเขต/ขาดการติดต่อ แล้วนำมาแสดงในหน้าแจ้งเตือนเดิม (AlertLogScreen)
        // ใช้ polling แทน WebSocket Realtime เพื่อลดความเสี่ยงจาก dependency ที่ยังไม่ได้ทดสอบจริง
        var lastAiAlertCheckMs = System.currentTimeMillis()
        viewModelScope.launch {
            while (isActive) {
                delay(60_000)
                try {
                    val vId = selectedVehicleId.value
                    if (_currentUser.value != null && vId.isNotBlank()) {
                        val checkFromMs = lastAiAlertCheckMs
                        lastAiAlertCheckMs = System.currentTimeMillis()
                        val result = SupabaseSyncManager.fetchNewAiAlertsForVehicle(
                            vehicleId = vId,
                            sinceTimestampMs = checkFromMs
                        )
                        result.getOrNull()?.forEach { aiAlertJson ->
                            val alertType = aiAlertJson.optString("type", "AI_ALERT")
                            val severity = when {
                                alertType.contains("OVERSPEED") -> "CRITICAL"
                                alertType.contains("OUT_OF_ZONE") -> "HIGH"
                                alertType.contains("OFFLINE") -> "WARNING"
                                else -> "INFO"
                            }
                            val vehicle = allVehicles.value.find { it.id == vId }
                            val alert = com.example.data.AlertEntity(
                                vehicleId = vId,
                                vehicleName = vehicle?.name ?: vId,
                                licensePlate = vehicle?.licensePlate ?: "",
                                alertType = alertType,
                                severity = severity,
                                title = aiAlertJson.optString("title", "AI ตรวจพบความผิดปกติ"),
                                description = aiAlertJson.optString("message", ""),
                                latitude = aiAlertJson.optDouble("latitude", 0.0),
                                longitude = aiAlertJson.optDouble("longitude", 0.0),
                                distanceFromRouteMeters = 0,
                                timestamp = aiAlertJson.optLong("timestamp", System.currentTimeMillis()),
                                isAcknowledged = false
                            )
                            repository.addAlert(alert)
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    /** พิกัดสำหรับแสดงบนจอก่อนเริ่มทริป ไม่ถูกบันทึกและไม่ถูกส่งออก */
    fun showLiveLocation(fix: Fix) = TripTracker.showLive(fix)

    fun startTrip() {
        val vehicle = activeVehicle.value ?: return
        val user = _currentUser.value ?: return
        TripTracker.start(vehicle, user)
        startTracking()
    }

    fun togglePause() {
        TripTracker.setPaused(!trip.value.paused)
        startTracking()
    }

    fun endTrip() {
        val ended = trip.value
        TripTracker.finish()
        if (ended.hasFix) viewModelScope.launch {
            com.example.util.GoogleSheetsSyncManager.sendTelemetryToGoogleSheets(
                webhookUrl = com.example.util.GoogleSheetsSyncManager.DEFAULT_WEBHOOK_URL,
                vehicleId = ended.vehicleId, vehicleName = ended.vehicleName, licensePlate = ended.licensePlate,
                driverName = ended.driverName, status = "PARKED (ถึงเป้าหมายเรียบร้อย)",
                latitude = ended.lat, longitude = ended.lng, speedKmh = 0, fuelPercent = 100, batteryVoltage = 12.6
            )
        }
        try {
            TrackingForegroundService.finish(getApplication())
        } catch (e: Exception) {
            TripTracker.flushSoon()
        }
    }

    private fun startTracking() {
        try {
            TrackingForegroundService.update(getApplication())
        } catch (e: Exception) {
            _notices.tryEmit("เริ่มติดตามไม่ได้ กรุณาเปิดแอปค้างไว้แล้วลองใหม่")
        }
    }

    fun dismissTripSummary() = TripTracker.dismissSummary()

    fun selectVehicle(vehicleId: String) {
        _selectedVehicleId.value = vehicleId
        prefs.edit().putString("saved_vehicle_id", vehicleId).apply()
    }

    fun acknowledgeAlert(alertId: Long) {
        viewModelScope.launch {
            repository.acknowledgeAlert(alertId)
        }
    }

    fun addNewVehicle(
        name: String,
        licensePlate: String,
        modelYear: String,
        driverName: String,
        officeName: String,
        postalCode: String,
        provinceGroup: String
    ) {
        viewModelScope.launch {
            // ฐานข้อมูลเป็นผู้ออกรหัสรถ เพื่อไม่ให้ชนกับรถคันอื่น
            val newId = SupabaseSyncManager.createVehicle(licensePlate, officeName, postalCode, provinceGroup)
                .getOrElse {
                    _notices.tryEmit("เพิ่มรถไม่สำเร็จ: ${it.message}")
                    return@launch
                }
            repository.addVehicle(
                VehicleEntity(
                    id = newId, name = name, licensePlate = licensePlate, modelYear = modelYear,
                    status = "STOPPED", currentLat = DEFAULT_LAT, currentLng = DEFAULT_LNG, speedKmh = 0,
                    headingBearing = 0f, fuelPercent = 100, batteryVoltage = 12.6, activeRouteId = null,
                    driverName = driverName, officeName = officeName, postalCode = postalCode,
                    provinceGroup = provinceGroup, lastUpdateMillis = 0L
                )
            )
            _notices.tryEmit("เพิ่มรถ $licensePlate แล้ว")
        }
    }

    fun updateVehicleDetails(
        vehicleId: String,
        name: String,
        licensePlate: String,
        modelYear: String,
        driverName: String,
        officeName: String = "",
        postalCode: String = "",
        provinceGroup: String = ""
    ) {
        viewModelScope.launch {
            val v = allVehicles.value.firstOrNull { it.id == vehicleId } ?: return@launch
            val updated = v.copy(
                name = name.ifBlank { v.name },
                licensePlate = licensePlate.ifBlank { v.licensePlate },
                modelYear = modelYear.ifBlank { v.modelYear },
                driverName = driverName.ifBlank { v.driverName },
                officeName = officeName.ifBlank { v.officeName },
                postalCode = postalCode.ifBlank { v.postalCode },
                provinceGroup = provinceGroup.ifBlank { v.provinceGroup }
            )
            SupabaseSyncManager.updateVehicle(
                updated.id, updated.licensePlate, updated.officeName, updated.postalCode, updated.provinceGroup
            ).onSuccess {
                repository.updateVehicle(updated)
                _notices.tryEmit("บันทึกข้อมูลรถแล้ว")
            }.onFailure { _notices.tryEmit("บันทึกไม่สำเร็จ: ${it.message}") }
        }
    }

    fun deleteVehicle(vehicleId: String) {
        if (trip.value.active && trip.value.vehicleId == vehicleId) {
            _notices.tryEmit("รถคันนี้กำลังเดินทางอยู่ ลบไม่ได้")
            return
        }
        viewModelScope.launch {
            SupabaseSyncManager.deleteVehicle(vehicleId)
                .onSuccess {
                    repository.deleteVehicle(vehicleId)
                    if (_selectedVehicleId.value == vehicleId) selectVehicle("")
                    _notices.tryEmit("ลบรถแล้ว")
                }
                .onFailure { _notices.tryEmit("ลบไม่สำเร็จ: ${it.message}") }
        }
    }

    fun syncVehiclesFromCloud(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        if (_currentUser.value == null) {
            onComplete(false, "ยังไม่ได้เข้าสู่ระบบ")
            return
        }
        viewModelScope.launch {
            val rows = SupabaseSyncManager.fetchVehiclesFromSupabase().getOrElse {
                onComplete(false, "โหลดรายชื่อรถไม่ได้ ใช้รายชื่อเดิมในเครื่อง")
                return@launch
            }
            if (rows.isEmpty()) {
                onComplete(true, "ไม่มีรถที่บัญชีนี้ดูได้")
                return@launch
            }
            val current = allVehicles.value.associateBy { it.id }
            repository.replaceVehicles(rows.mapNotNull { row ->
                fun first(vararg keys: String) = keys.map { row.optString(it) }.firstOrNull { it.isNotBlank() } ?: ""
                val id = first("id", "vehicle_id")
                if (id.isBlank()) return@mapNotNull null
                val old = current[id]
                val plate = first("license_plate", "licenseplate").ifBlank { "-" }
                VehicleEntity(
                    id = id,
                    name = first("name", "vehicle_name").ifBlank { old?.name ?: "รถ $plate" },
                    licensePlate = plate,
                    modelYear = first("model_year", "modelyear").ifBlank { old?.modelYear ?: "" },
                    status = old?.status ?: "STOPPED",
                    currentLat = old?.currentLat ?: DEFAULT_LAT,
                    currentLng = old?.currentLng ?: DEFAULT_LNG,
                    speedKmh = old?.speedKmh ?: 0,
                    headingBearing = old?.headingBearing ?: 0f,
                    fuelPercent = old?.fuelPercent ?: 100,
                    batteryVoltage = old?.batteryVoltage ?: 12.6,
                    activeRouteId = old?.activeRouteId,
                    isEngineLocked = old?.isEngineLocked ?: false,
                    driverName = first("driver_name").ifBlank { old?.driverName ?: "" },
                    officeName = first("workplace", "office_name"),
                    postalCode = first("post_id", "postal_code"),
                    provinceGroup = first("province_group"),
                    lastUpdateMillis = old?.lastUpdateMillis ?: 0L
                )
            })
            onComplete(true, "โหลดรายชื่อรถแล้ว ${rows.size} คัน")
        }
    }

    fun addNewRoute(
        routeName: String,
        type: String,
        startName: String,
        endName: String,
        toleranceMeters: Int,
        maxSpeed: Int
    ) {
        viewModelScope.launch {
            val vId = selectedVehicleId.value
            val newRoute = RouteGeofenceEntity(
                id = "R_${System.currentTimeMillis()}",
                vehicleId = vId,
                name = routeName,
                type = type,
                centerLat = 13.7381,
                centerLng = 100.6283,
                radiusMeters = if (type == "CIRCLE_ZONE") 1000.0 else 300.0,
                maxAllowedSpeed = maxSpeed,
                toleranceMeters = toleranceMeters,
                waypointsJson = "13.7381,100.6283;13.7292,100.6782;13.7125,100.7421;13.6821,100.8251",
                isActive = true,
                startLocationName = startName,
                endLocationName = endName
            )
            repository.addRoute(newRoute)

            // Sync เส้นทางขึ้น Supabase ด้วย เพื่อให้เว็บแดชบอร์ดคำนวณ ETA ได้ (ถ้าตาราง routes_geofences
            // ยังไม่ถูกสร้าง/migrate บน Supabase ฟังก์ชันนี้จะ fail เงียบ ๆ ไม่กระทบการทำงานในแอพ)
            try {
                SupabaseSyncManager.syncRouteGeofenceToSupabase(
                    id = newRoute.id,
                    vehicleId = newRoute.vehicleId,
                    name = newRoute.name,
                    type = newRoute.type,
                    centerLat = newRoute.centerLat,
                    centerLng = newRoute.centerLng,
                    radiusMeters = newRoute.radiusMeters,
                    maxAllowedSpeed = newRoute.maxAllowedSpeed,
                    toleranceMeters = newRoute.toleranceMeters,
                    waypointsJson = newRoute.waypointsJson,
                    isActive = newRoute.isActive,
                    startLocationName = newRoute.startLocationName,
                    endLocationName = newRoute.endLocationName
                )
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** รายชื่อผู้ใช้ — RLS ให้ ADMIN เห็นทุกคน, MANAGER เห็นเฉพาะกลุ่มจังหวัดตัวเอง */
    fun syncUsersFromCloud(onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        if (_currentUser.value?.role?.uppercase() !in listOf("ADMIN", "MANAGER")) {
            onComplete(false, "เฉพาะ Admin/Manager ที่ดูรายชื่อผู้ใช้ได้")
            return
        }
        viewModelScope.launch {
            com.example.util.SupabaseAuth.fetchProfiles()
                .onSuccess {
                    repository.replaceUsers(it)
                    onComplete(true, "ซิงค์รายชื่อผู้ใช้ ${it.size} รายการสำเร็จ")
                }
                .onFailure { onComplete(false, it.message ?: "ไม่สามารถดึงข้อมูลผู้ใช้ได้") }
        }
    }

    fun addUserToSupabase(
        name: String,
        username: String,
        role: String,
        phone: String,
        password: String,
        officeName: String,
        provinceGroup: String,
        onComplete: (Boolean, String) -> Unit
    ) = manageUser(
        org.json.JSONObject()
            .put("action", "create").put("name", name).put("username", username).put("role", role)
            .put("phone", phone).put("password", password).put("office_name", officeName)
            .put("province_group", provinceGroup),
        "เพิ่มผู้ใช้ $name ($role) สำเร็จ", onComplete
    )

    /** newPassword ว่าง = ไม่เปลี่ยนรหัสผ่าน */
    fun updateUserInSupabase(
        user: com.example.data.UserEntity,
        newPassword: String,
        onComplete: (Boolean, String) -> Unit
    ) = manageUser(
        org.json.JSONObject()
            .put("action", "update").put("id", user.id).put("name", user.name).put("role", user.role)
            .put("phone", user.phone).put("office_name", user.officeName)
            .put("province_group", user.provinceGroup)
            .apply { if (newPassword.isNotEmpty()) put("password", newPassword) },
        "อัปเดตผู้ใช้ ${user.name} สำเร็จ", onComplete
    )

    fun approveUser(userId: String, onComplete: (Boolean, String) -> Unit) = manageUser(
        org.json.JSONObject().put("action", "update").put("id", userId).put("status", "ACTIVE"),
        "เปิดใช้งานบัญชีแล้ว", onComplete
    )

    fun deleteUserInSupabase(userId: String, onComplete: (Boolean, String) -> Unit) = manageUser(
        org.json.JSONObject().put("action", "delete").put("id", userId),
        "ลบผู้ใช้เรียบร้อยแล้ว", onComplete
    )

    private fun manageUser(
        payload: org.json.JSONObject,
        successMessage: String,
        onComplete: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            com.example.util.SupabaseAuth.adminManageUser(payload)
                .onSuccess {
                    onComplete(true, successMessage)
                    syncUsersFromCloud()
                }
                .onFailure { onComplete(false, "❌ ${it.message}") }
        }
    }

    private companion object {
        // จุดกลางแผนที่เมื่อยังไม่เคยมีพิกัด (เมืองขอนแก่น) ใช้แสดงผลเท่านั้น ไม่ถูกส่งออก
        const val DEFAULT_LAT = 16.4322
        const val DEFAULT_LNG = 102.8236
    }
}
