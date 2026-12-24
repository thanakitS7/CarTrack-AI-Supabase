package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AlertEntity
import com.example.data.AppDatabase
import com.example.data.TrackingRepository
import com.example.util.SupabaseAuth
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** รับ GPS ตลอดทริปแม้ปิดหน้าจอ เป็นตัวเดียวที่บันทึกและส่งพิกัด */
class TrackingForegroundService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val locationClient by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val repository by lazy { TrackingRepository(AppDatabase.getDatabase(applicationContext).appDao()) }
    private var lastVibrateMs = 0L

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { handleLocation(it) }
        }
    }

    companion object {
        private const val CHANNEL_ID = "gps_tracking_channel"
        private const val NOTIFICATION_ID = 8881
        private const val ACTION_UPDATE = "ACTION_UPDATE_TRACKING"
        private const val ACTION_FINISH = "ACTION_FINISH_TRIP"

        /** เริ่มติดตาม หรือปรับตามสถานะทริปล่าสุด (พัก/เดินทางต่อ) */
        fun update(context: Context) {
            val intent = Intent(context, TrackingForegroundService::class.java).setAction(ACTION_UPDATE)
            ContextCompat.startForegroundService(context, intent)
        }

        fun finish(context: Context) {
            context.startService(Intent(context, TrackingForegroundService::class.java).setAction(ACTION_FINISH))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        SupabaseAuth.init(applicationContext)
        TripTracker.init(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "ติดตามรถระหว่างเดินทาง", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_FINISH) {
            finishTrip()
            return START_NOT_STICKY
        }
        // intent เป็น null เมื่อระบบปิดแอปแล้วเปิด service ให้ใหม่ ทริปเดิมถูกโหลดกลับมาจากเครื่อง
        if (!showNotification() || !TripTracker.trip.value.active) {
            stopSelf()
            return START_NOT_STICKY
        }
        requestLocation()
        return START_STICKY
    }

    private fun showNotification(): Boolean {
        val trip = TripTracker.trip.value
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val finish = PendingIntent.getService(
            this, 1,
            Intent(this, TrackingForegroundService::class.java).setAction(ACTION_FINISH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(if (trip.paused) "พักรถอยู่ ${trip.licensePlate}" else "กำลังเดินทาง ${trip.licensePlate}")
            .setContentText("ส่งพิกัดรถอยู่ ปิดหน้าจอได้")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "จบการเดินทาง", finish)
            .build()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            // Android ใหม่ไม่ยอมให้เริ่มจากเบื้องหลัง ทริปยังอยู่ในเครื่อง และจะติดตามต่อเมื่อเปิดแอป
            Log.w("Tracking", "startForeground refused", e)
            false
        }
    }

    private fun requestLocation() {
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
        if (!granted) return
        // ห้ามตั้งระยะขั้นต่ำ เพราะรถที่จอดนิ่งต้องส่งสัญญาณเป็นระยะด้วย
        val request = if (TripTracker.trip.value.paused) {
            LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 120_000L).build()
        } else {
            LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3_000L).build()
        }
        try {
            // ใช้ callback เดิมซ้ำ คำขอใหม่จะแทนคำขอเก่า
            locationClient.requestLocationUpdates(request, locationCallback, mainLooper)
        } catch (e: SecurityException) {
            Log.w("Tracking", "no location permission", e)
        }
    }

    private fun handleLocation(location: Location) {
        val fix = Fix(
            lat = location.latitude,
            lng = location.longitude,
            speedKmh = if (location.hasSpeed()) Math.round(location.speed * 3.6f) else 0,
            heading = location.bearing,
            accuracyM = if (location.hasAccuracy()) location.accuracy else 0f,
            timeMs = location.time
        )
        scope.launch {
            val step = TripTracker.onFix(fix)
            val s = step.state
            if (s.overspeeding) vibrate()
            if (step.record != null) {
                repository.updateVehiclePosition(s.vehicleId, s.lat, s.lng, s.speedKmh, s.heading)
            }
            step.events.forEach { saveAlert(s, it, fix.timeMs) }
        }
    }

    private suspend fun saveAlert(s: TripState, event: TripEvent, at: Long) {
        val (type, severity, title, text) = when (event) {
            is TripEvent.Overspeed -> listOf(
                "SPEEDING", "CRITICAL", "ขับเร็วเกินกำหนด",
                "ความเร็ว ${event.speedKmh} กม./ชม. (กำหนดไม่เกิน ${TripLogic.SPEED_LIMIT_KMH}) ผู้ขับ ${s.driverName}"
            )
            is TripEvent.RestStop -> listOf(
                "REST_STOP", "INFO", "จอดพักเกิน 30 นาที", "ผู้ขับ ${s.driverName}"
            )
        }
        repository.addAlert(
            AlertEntity(
                vehicleId = s.vehicleId, vehicleName = s.vehicleName, licensePlate = s.licensePlate,
                alertType = type, severity = severity, title = title, description = text,
                latitude = s.lat, longitude = s.lng, distanceFromRouteMeters = 0,
                timestamp = at, isAcknowledged = false
            )
        )
    }

    private fun vibrate() {
        val now = System.currentTimeMillis()
        if (now - lastVibrateMs < 15_000L) return
        lastVibrateMs = now
        try {
            val vibrator = ContextCompat.getSystemService(this, Vibrator::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(500)
            }
        } catch (e: Exception) {
            Log.w("Tracking", "vibrate failed", e)
        }
    }

    private fun finishTrip() {
        locationClient.removeLocationUpdates(locationCallback)
        TripTracker.finish()
        scope.launch {
            // รอส่งข้อมูลท้ายทริปก่อนปิด ถ้าไม่มีเน็ตข้อมูลจะค้างในเครื่องและส่งเมื่อเปิดแอปครั้งหน้า
            withTimeoutOrNull(20_000L) {
                while (!TripTracker.flush()) delay(2_000L)
            }
            if (!TripTracker.trip.value.active) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        locationClient.removeLocationUpdates(locationCallback)
        scope.cancel()
        super.onDestroy()
    }
}
