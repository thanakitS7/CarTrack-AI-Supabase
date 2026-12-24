package com.example
import androidx.compose.runtime.remember

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.TrackingViewModel
import com.example.ui.screens.AdminUserManagementScreen
import com.example.ui.screens.AlertLogScreen
import com.example.ui.screens.GeofenceRouteScreen
import com.example.ui.screens.LiveTrackingScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.PlaybackScreen
import com.example.ui.screens.VehicleSelectionScreen
import androidx.compose.material.icons.filled.DirectionsCar
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                AutoGuardApp()
            }
        }
    }
}

@Composable
fun AutoGuardApp() {
    val viewModel: TrackingViewModel = viewModel()
    val currentUser by viewModel.currentUser.collectAsState()
    val isVehicleSelectedPersisted by viewModel.isVehicleSelectedPersisted.collectAsState()
    val activeVehicle by viewModel.activeVehicle.collectAsState()
    var selectedScreen by rememberSaveable { mutableStateOf("LIVE_MAP") }
    var isVehicleSelected by rememberSaveable { mutableStateOf(false) }
    val isTripActive by viewModel.isTripActive.collectAsState()
    var showTripWarningDialog by remember { mutableStateOf(false) }

    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.notices.collect { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
    }

    LaunchedEffect(isVehicleSelectedPersisted) {
        if (isVehicleSelectedPersisted && currentUser != null) {
            isVehicleSelected = true
        }
    }

    if (currentUser == null) {
        LoginScreen(
            viewModel = viewModel,
            onLoginSuccess = {
                // ถ้ายังมีทริปวิ่งอยู่ให้กลับไปหน้าเดินทางเลย
                isVehicleSelected = viewModel.isTripActive.value
                viewModel.setVehicleSelectedState(isVehicleSelected)
                selectedScreen = "LIVE_MAP"
            }
        )
    } else if (!isVehicleSelected) {
        VehicleSelectionScreen(
            viewModel = viewModel,
            onVehicleConfirmed = { vehicle ->
                isVehicleSelected = true
                viewModel.setVehicleSelectedState(true)
                selectedScreen = "LIVE_MAP"
            },
            onLogout = {
                viewModel.logout()
                isVehicleSelected = false
            }
        )
    } else {
        val user = currentUser!!
        val roleColor = when (user.role.uppercase()) {
            "MANAGER" -> Color(0xFFF59E0B) // Amber
            "ADMIN" -> Color(0xFFA855F7) // Purple
            "DISPATCHER" -> Color(0xFF06B6D4) // Cyan
            else -> Color(0xFF3B82F6) // Blue
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                Surface(
                    color = Color(0xFF0F172A),
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp).padding(top = 12.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = roleColor.copy(alpha = 0.2f),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = when (user.role.uppercase()) {
                                            "ADMIN" -> Icons.Default.AdminPanelSettings
                                            "MANAGER" -> Icons.Default.Shield
                                            else -> Icons.Default.Person
                                        },
                                        contentDescription = null,
                                        tint = roleColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            Column {
                                Text(
                                    text = user.name,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = user.officeName,
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { 
                                    if (isTripActive) {
                                        showTripWarningDialog = true
                                    } else {
                                        isVehicleSelected = false 
                                        viewModel.setVehicleSelectedState(false)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFF38BDF8)
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DirectionsCar,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("สลับรถ", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { 
                                    if (isTripActive) {
                                        showTripWarningDialog = true
                                    } else {
                                        viewModel.logout() 
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFFF87171)
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ExitToApp,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ออก", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF0F172A), tonalElevation = 0.dp) {
                    val canManage = user.role.uppercase() in listOf("ADMIN", "MANAGER")
                    val tabs = listOfNotNull(
                        Triple("LIVE_MAP", "เดินทาง", Icons.Default.Map),
                        Triple("PLAYBACK", "ย้อนหลัง", Icons.Default.History),
                        Triple("ALERTS", "แจ้งเตือน", Icons.Default.NotificationsActive),
                        if (canManage) Triple("USERS", "จัดการ", Icons.Default.People) else null
                    )
                    tabs.forEach { (id, label, icon) ->
                        NavigationBarItem(
                            selected = selectedScreen == id,
                            onClick = { selectedScreen = id },
                            icon = { Icon(imageVector = icon, contentDescription = null) },
                            label = { Text(label, fontSize = 13.sp, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color(0xFF0F172A),
                                selectedTextColor = Color(0xFF2DD4BF),
                                indicatorColor = Color(0xFF2DD4BF),
                                unselectedIconColor = Color(0xFFCBD5E1),
                                unselectedTextColor = Color(0xFFCBD5E1)
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                when (selectedScreen) {
                    "LIVE_MAP" -> LiveTrackingScreen(viewModel = viewModel)
                    "ALERTS" -> AlertLogScreen(viewModel = viewModel)
                    "PLAYBACK" -> PlaybackScreen(viewModel = viewModel)
                    "USERS" -> AdminUserManagementScreen(viewModel = viewModel)
                }
            }
        }

        if (showTripWarningDialog) {
            AlertDialog(
                onDismissRequest = { showTripWarningDialog = false },
                title = { Text("กำลังเดินทางอยู่", fontWeight = FontWeight.Bold) },
                text = { Text("ยังไม่ได้จบการเดินทาง กรุณากด \"จบการเดินทาง\" ในหน้าเดินทางก่อนสลับรถหรือออกจากระบบ") },
                confirmButton = {
                    TextButton(onClick = { showTripWarningDialog = false }) {
                        Text("ตกลง", fontWeight = FontWeight.Bold, color = Color(0xFF10B981))
                    }
                },
                containerColor = Color(0xFF1E293B),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFE2E8F0)
            )
        }
    }
}


