package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.VehicleEntity
import com.example.service.Fix
import com.example.service.SyncState
import com.example.service.TripState
import com.example.service.TripSummary
import com.example.ui.TrackingViewModel
import com.example.ui.components.MapViewCanvas
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Panel = Color(0xFF0F172A)
private val Muted = Color(0xFFCBD5E1)
private val Accent = Color(0xFF2DD4BF)
private val Danger = Color(0xFFDC2626)
private val Warn = Color(0xFFFBBF24)

private val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION
)

@Composable
fun LiveTrackingScreen(
    viewModel: TrackingViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val vehicle by viewModel.activeVehicle.collectAsState()
    val historyPoints by viewModel.activeHistoryPoints.collectAsState()
    val trip by viewModel.trip.collectAsState()
    val sync by viewModel.sync.collectAsState()
    val live by viewModel.liveFix.collectAsState()
    val summary by viewModel.tripSummary.collectAsState()

    // ต้องได้ตำแหน่งแบบแม่นยำ ตำแหน่งโดยประมาณคลาดเคลื่อนเป็นกิโลเมตร ใช้ติดตามรถไม่ได้
    fun preciseGranted() = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    var gpsAllowed by remember { mutableStateOf(preciseGranted()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { gpsAllowed = preciseGranted() }

    fun askPermission() {
        val wanted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LOCATION_PERMISSIONS + Manifest.permission.POST_NOTIFICATIONS
        } else LOCATION_PERMISSIONS
        permissionLauncher.launch(wanted)
    }

    LaunchedEffect(Unit) {
        delay(500)
        if (!gpsAllowed) askPermission()
    }

    // ระหว่างทริป Service เป็นผู้รับ GPS หน้าจอนี้รับเองเฉพาะตอนยังไม่เริ่ม เพื่อแสดงตำแหน่งบนแผนที่
    DisposableEffect(gpsAllowed, trip.active) {
        if (!gpsAllowed || trip.active) return@DisposableEffect onDispose { }
        val client = LocationServices.getFusedLocationProviderClient(context)
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val l = result.lastLocation ?: return
                viewModel.showLiveLocation(
                    Fix(
                        l.latitude, l.longitude,
                        if (l.hasSpeed()) Math.round(l.speed * 3.6f) else 0,
                        l.bearing, l.accuracy, l.time
                    )
                )
            }
        }
        try {
            client.requestLocationUpdates(
                LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3_000L).build(),
                callback, android.os.Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            gpsAllowed = false
        }
        onDispose { client.removeLocationUpdates(callback) }
    }

    Column(modifier = modifier.fillMaxSize().background(Panel)) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            MapViewCanvas(vehicle = vehicle, historyPoints = historyPoints, modifier = Modifier.fillMaxSize())

            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val current = live
                when {
                    !gpsAllowed -> Banner(
                        "แอปยังใช้ตำแหน่งแบบแม่นยำไม่ได้", Danger, Color.White,
                        action = "อนุญาต", onAction = { askPermission() }
                    )
                    trip.overspeeding -> Banner("ขับเร็วเกินกำหนด โปรดลดความเร็ว", Danger, Color.White)
                    !trip.active && current != null && current.speedKmh > 15 ->
                        Banner("รถกำลังวิ่ง แต่ยังไม่ได้กดเริ่มเดินทาง", Warn, Color.Black)
                }
            }
        }

        val v = vehicle
        if (v == null) {
            Text(
                "ยังไม่ได้เลือกรถ กด \"สลับรถ\" ด้านบน",
                color = Color.White, fontSize = 16.sp,
                modifier = Modifier.fillMaxWidth().padding(20.dp)
            )
        } else {
            TripPanel(
                vehicle = v, trip = trip, sync = sync, live = live,
                onStart = { if (gpsAllowed) viewModel.startTrip() else askPermission() },
                onPause = { viewModel.togglePause() },
                onEnd = { viewModel.endTrip() }
            )
        }
    }

    summary?.let { TripSummaryDialog(it, sync, onDismiss = { viewModel.dismissTripSummary() }) }
}

@Composable
private fun Banner(
    text: String, background: Color, content: Color,
    action: String? = null, onAction: () -> Unit = {}
) {
    Surface(color = background, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp).heightIn(min = 40.dp)
        ) {
            Text(text, color = content, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (action != null) {
                TextButton(onClick = onAction) {
                    Text(action, color = content, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun TripPanel(
    vehicle: VehicleEntity,
    trip: TripState,
    sync: SyncState,
    live: Fix?,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onEnd: () -> Unit
) {
    var confirmEnd by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val gpsFresh = live != null && now - live.timeMs < 30_000L
    val speed = if (gpsFresh && !trip.paused) live!!.speedKmh else 0

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(vehicle.licensePlate, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    vehicle.officeName, color = Muted, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                when {
                    !trip.active -> "ยังไม่เริ่ม"
                    trip.paused -> "พักรถ"
                    else -> "กำลังเดินทาง"
                },
                color = if (!trip.active) Muted else if (trip.paused) Warn else Accent,
                fontSize = 16.sp, fontWeight = FontWeight.Bold
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.weight(1f)) {
                Text(
                    "$speed", fontSize = 56.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold,
                    color = if (trip.overspeeding) Color(0xFFF87171) else Color.White
                )
                Text(" กม./ชม.", color = Muted, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (trip.active) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        String.format(Locale.US, "%.1f กม.", trip.distanceM / 1000.0),
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold
                    )
                    Text(formatDuration(now - trip.startedAt), color = Muted, fontSize = 16.sp)
                }
            }
        }

        if (!trip.active) {
            BigButton("เริ่มเดินทาง", Icons.Default.PlayArrow, Accent, Color(0xFF0F172A), onStart, Modifier.fillMaxWidth())
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton(
                    if (trip.paused) "เดินทางต่อ" else "พักรถ",
                    if (trip.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    if (trip.paused) Accent else Color(0xFF334155),
                    if (trip.paused) Color(0xFF0F172A) else Color.White,
                    onPause, Modifier.weight(1f)
                )
                BigButton("จบการเดินทาง", Icons.Default.Flag, Danger, Color.White, { confirmEnd = true }, Modifier.weight(1f))
            }
        }

        SyncLine(trip, sync, gpsFresh)
    }

    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            containerColor = Color(0xFF1E293B),
            title = { Text("จบการเดินทาง?", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) },
            text = { Text("ระบบจะหยุดติดตามรถ ${vehicle.licensePlate} และบันทึกระยะทาง", color = Muted, fontSize = 16.sp) },
            confirmButton = {
                Button(
                    onClick = { confirmEnd = false; onEnd() },
                    colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                    modifier = Modifier.height(48.dp)
                ) { Text("จบการเดินทาง", fontSize = 16.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEnd = false }, modifier = Modifier.height(48.dp)) {
                    Text("ยังไม่จบ", color = Color.White, fontSize = 16.sp)
                }
            }
        )
    }
}

@Composable
private fun BigButton(
    label: String, icon: ImageVector, container: Color, content: Color,
    onClick: () -> Unit, modifier: Modifier
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        shape = RoundedCornerShape(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
        modifier = modifier.height(64.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** บอกตามจริงว่าพิกัดถึงระบบแล้วหรือยัง */
@Composable
private fun SyncLine(trip: TripState, sync: SyncState, gpsFresh: Boolean) {
    val (text, color) = when {
        trip.active && !trip.paused && (!trip.hasFix || !gpsFresh) -> "กำลังหาสัญญาณ GPS" to Warn
        // แถวล่าสุดค้างชั่วครู่เป็นเรื่องปกติ จึงเตือนเมื่อส่งไม่ผ่านจริงเท่านั้น
        sync.error != null && sync.pending > 0 -> "${sync.error} เก็บไว้ในเครื่อง ${sync.pending} รายการ จะส่งให้เอง" to Warn
        sync.error != null -> sync.error to Warn
        sync.pending > 1 -> "กำลังส่ง เหลือ ${sync.pending} รายการ" to Muted
        trip.active && sync.lastSentAt > 0 ->
            "ส่งพิกัดล่าสุด ${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(sync.lastSentAt))}" to Muted
        trip.active -> "กำลังส่งพิกัด" to Muted
        else -> "ระบบจะส่งพิกัดเมื่อกดเริ่มเดินทาง" to Muted
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).background(if (color == Warn) Warn else Accent, CircleShape))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text, color = color, fontSize = 14.sp)
    }
}

private fun formatDuration(ms: Long): String {
    val minutes = (ms / 60_000L).coerceAtLeast(0)
    return if (minutes >= 60) "${minutes / 60} ชม. ${minutes % 60} นาที" else "$minutes นาที"
}

@Composable
private fun TripSummaryDialog(summary: TripSummary, sync: SyncState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E293B),
        title = {
            Text("จบการเดินทาง ${summary.licensePlate}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!summary.hadGps) {
                    Text("ทริปนี้ไม่ได้รับสัญญาณ GPS เลย จึงไม่มีข้อมูลบันทึก", color = Warn, fontSize = 16.sp)
                } else {
                    SummaryRow("ระยะทาง", String.format(Locale.US, "%.1f กม.", summary.distanceKm))
                    SummaryRow("เวลา", formatDuration(summary.durationMs))
                    SummaryRow("เร็วสุด", "${summary.topSpeedKmh} กม./ชม.")
                    SummaryRow("ขับเร็วเกินกำหนด", "${summary.overspeedCount} ครั้ง")
                    Text(
                        if (sync.pending > 0) "รอส่งขึ้นระบบ ${sync.pending} รายการ" else "ส่งข้อมูลขึ้นระบบครบแล้ว",
                        color = if (sync.pending > 0) Warn else Accent, fontSize = 14.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF0F172A)),
                modifier = Modifier.height(48.dp)
            ) { Text("ตกลง", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    )
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Muted, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}
