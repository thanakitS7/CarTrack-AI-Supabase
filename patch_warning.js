const fs = require('fs');
let content = fs.readFileSync('./app/src/main/java/com/example/MainActivity.kt', 'utf8');

// 1. Add missing imports if needed
if (!content.includes('androidx.compose.material3.AlertDialog')) {
    content = content.replace(
        'import androidx.compose.material3.Text',
        'import androidx.compose.material3.Text\nimport androidx.compose.material3.AlertDialog\nimport androidx.compose.material3.TextButton'
    );
}
if (!content.includes('import androidx.compose.runtime.remember')) {
    content = content.replace(
        'import androidx.compose.runtime.rememberSaveable',
        'import androidx.compose.runtime.remember\nimport androidx.compose.runtime.rememberSaveable'
    );
}

// 2. Add states to AutoGuardApp
const oldStateBlock = `    var selectedScreen by rememberSaveable { mutableStateOf("LIVE_MAP") }
    var isVehicleSelected by rememberSaveable { mutableStateOf(false) }`;

const newStateBlock = `    var selectedScreen by rememberSaveable { mutableStateOf("LIVE_MAP") }
    var isVehicleSelected by rememberSaveable { mutableStateOf(false) }
    val isTripActive by viewModel.isTripActive.collectAsState()
    var showTripWarningDialog by remember { mutableStateOf(false) }`;

if (content.includes(oldStateBlock)) {
    content = content.replace(oldStateBlock, newStateBlock);
} else {
    console.log("Could not find oldStateBlock");
}

// 3. Update Switch button onClick
const oldSwitchBtn = `                            OutlinedButton(
                                onClick = { 
                                     isVehicleSelected = false 
                                     viewModel.setVehicleSelectedState(false)
                                },
                                shape = RoundedCornerShape(8.dp),`;

const newSwitchBtn = `                            OutlinedButton(
                                onClick = { 
                                    if (isTripActive) {
                                        showTripWarningDialog = true
                                    } else {
                                        isVehicleSelected = false 
                                        viewModel.setVehicleSelectedState(false)
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),`;
if (content.includes(oldSwitchBtn)) {
    content = content.replace(oldSwitchBtn, newSwitchBtn);
} else {
    console.log("Could not find oldSwitchBtn");
    console.log("Trying alternative (since size was changed in last patch)");
    const altOldSwitchBtn = `                            OutlinedButton(
                                onClick = { 
                                     isVehicleSelected = false 
                                     viewModel.setVehicleSelectedState(false)
                                },
                                shape = RoundedCornerShape(10.dp),`;
    const altNewSwitchBtn = `                            OutlinedButton(
                                onClick = { 
                                    if (isTripActive) {
                                        showTripWarningDialog = true
                                    } else {
                                        isVehicleSelected = false 
                                        viewModel.setVehicleSelectedState(false)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),`;
    if (content.includes(altOldSwitchBtn)) {
        content = content.replace(altOldSwitchBtn, altNewSwitchBtn);
    } else {
        console.log("Could not find altOldSwitchBtn either");
    }
}

// 4. Update Exit button onClick
const oldExitBtn = `                            OutlinedButton(
                                onClick = { viewModel.logout() },
                                shape = RoundedCornerShape(10.dp),`;
const newExitBtn = `                            OutlinedButton(
                                onClick = { 
                                    if (isTripActive) {
                                        showTripWarningDialog = true
                                    } else {
                                        viewModel.logout() 
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),`;
if (content.includes(oldExitBtn)) {
    content = content.replace(oldExitBtn, newExitBtn);
} else {
    console.log("Could not find oldExitBtn");
}

// 5. Add AlertDialog at the end of AutoGuardApp (or inside the else block)
const oldEnd = `        }
    }
}`;

const newEnd = `        }

        if (showTripWarningDialog) {
            AlertDialog(
                onDismissRequest = { showTripWarningDialog = false },
                title = { Text("แจ้งเตือน", fontWeight = FontWeight.Bold) },
                text = { Text("รถกำลังวิ่งอยู่! กรุณากดปุ่ม 'ถึงที่หมาย' ในหน้าแผนที่สดเพื่อจบเส้นทางก่อนทำการออกหรือสลับรถ เพื่อให้ข้อมูลบันทึกได้อย่างสมบูรณ์") },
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
}`;
if (content.includes(oldEnd)) {
    // Only replace the last occurrence to ensure we don't break earlier braces
    let lastIndex = content.lastIndexOf(oldEnd);
    content = content.substring(0, lastIndex) + newEnd + content.substring(lastIndex + oldEnd.length);
} else {
    console.log("Could not find oldEnd");
}

fs.writeFileSync('./app/src/main/java/com/example/MainActivity.kt', content);
console.log("Patched warning dialog");
