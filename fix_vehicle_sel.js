const fs = require('fs');
let content = fs.readFileSync('./app/src/main/java/com/example/ui/screens/VehicleSelectionScreen.kt', 'utf8');

// 1. Add missing import for statusBarsPadding
if (!content.includes('import androidx.compose.foundation.layout.statusBarsPadding')) {
    content = content.replace(
        'import androidx.compose.foundation.layout.padding',
        'import androidx.compose.foundation.layout.padding\nimport androidx.compose.foundation.layout.statusBarsPadding'
    );
}

// 2. Add statusBarsPadding to Column
content = content.replace(
    'modifier = Modifier\n                .fillMaxSize()\n                .padding(horizontal = 14.dp, vertical = 10.dp)',
    'modifier = Modifier\n                .fillMaxSize()\n                .statusBarsPadding()\n                .padding(horizontal = 14.dp, vertical = 10.dp)'
);

// 3. Make Profile picture & text bigger
content = content.replace('modifier = Modifier.size(36.dp)', 'modifier = Modifier.size(42.dp)');
content = content.replace('modifier = Modifier.size(20.dp)', 'modifier = Modifier.size(24.dp)'); // Icon person
content = content.replace('fontSize = 14.sp,\n                                    fontWeight = FontWeight.Bold', 'fontSize = 16.sp,\n                                    fontWeight = FontWeight.Bold');
content = content.replace('fontSize = 11.sp,\n                                fontWeight = FontWeight.Medium', 'fontSize = 13.sp,\n                                fontWeight = FontWeight.Medium');


// 4. Make "ออก" button bigger
const oldExitBtn = `                    OutlinedButton(
                        onClick = onLogout,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171)),
                        modifier = Modifier.height(32.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("ออก", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }`;

const newExitBtn = `                    OutlinedButton(
                        onClick = onLogout,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171)),
                        modifier = Modifier.height(38.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ออก", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }`;

content = content.replace(oldExitBtn, newExitBtn);

fs.writeFileSync('./app/src/main/java/com/example/ui/screens/VehicleSelectionScreen.kt', content);
console.log("Updated VehicleSelectionScreen.kt topBar");
