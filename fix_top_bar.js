const fs = require('fs');

let content = fs.readFileSync('./app/src/main/java/com/example/MainActivity.kt', 'utf8');

// 1. Add missing import if needed
if (!content.includes('import androidx.compose.foundation.layout.statusBarsPadding')) {
    content = content.replace(
        'import androidx.compose.foundation.layout.padding',
        'import androidx.compose.foundation.layout.padding\nimport androidx.compose.foundation.layout.statusBarsPadding\nimport androidx.compose.foundation.layout.WindowInsets\nimport androidx.compose.foundation.layout.statusBars\nimport androidx.compose.foundation.layout.windowInsetsPadding'
    );
}

// 2. Fix the topBar Surface
const oldTopBar = `        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                Surface(
                    color = Color(0xFF0F172A),
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),`;

const newTopBar = `        Scaffold(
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
                            .padding(horizontal = 12.dp, top = 12.dp, bottom = 10.dp),`;

content = content.replace(oldTopBar, newTopBar);

// 3. Make buttons larger
const oldSwitchBtn = `                            OutlinedButton(
                                onClick = { 
                                     isVehicleSelected = false 
                                     viewModel.setVehicleSelectedState(false)
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFF38BDF8)
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DirectionsCar,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("สลับรถ", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }`;

const newSwitchBtn = `                            OutlinedButton(
                                onClick = { 
                                     isVehicleSelected = false 
                                     viewModel.setVehicleSelectedState(false)
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFF38BDF8)
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DirectionsCar,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("สลับรถ", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }`;

content = content.replace(oldSwitchBtn, newSwitchBtn);

const oldExitBtn = `                            OutlinedButton(
                                onClick = { viewModel.logout() },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFFF87171)
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ExitToApp,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("ออก", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }`;

const newExitBtn = `                            OutlinedButton(
                                onClick = { viewModel.logout() },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFFF87171)
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ExitToApp,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ออก", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }`;

content = content.replace(oldExitBtn, newExitBtn);

// Also fix Profile info sizes to match
content = content.replace('modifier = Modifier.size(30.dp)', 'modifier = Modifier.size(40.dp)'); // Profile circle
content = content.replace('modifier = Modifier.size(16.dp)', 'modifier = Modifier.size(20.dp)'); // Profile icon
content = content.replace('fontSize = 12.sp,\n                                        fontWeight = FontWeight.Bold,', 'fontSize = 14.sp,\n                                        fontWeight = FontWeight.Bold,'); // User name
content = content.replace('fontSize = 10.sp,\n                                    maxLines = 1,', 'fontSize = 12.sp,\n                                    maxLines = 1,'); // User office

fs.writeFileSync('./app/src/main/java/com/example/MainActivity.kt', content);
console.log("Updated MainActivity.kt topBar");
