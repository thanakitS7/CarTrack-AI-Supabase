const fs = require('fs');

let lines = fs.readFileSync('./app/src/main/java/com/example/ui/screens/PlaybackScreen.kt', 'utf8').split('\n');

const newGrid = `                // 4 Grid Stats Cards
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    // Distance Today
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(text = "ระยะทางวันนี้", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${String.format(Locale.US, "%.1f", tripDistanceKm)} กม.",
                                color = Color(0xFF38BDF8),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    // Max Speed
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(text = "ความเร็วสูงสุด", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${maxSpeedToday} กม./ชม.",
                                color = Color(0xFFF59E0B),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    // Total Points
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(text = "บันทึกพิกัด", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${historyPoints.size} จุด",
                                color = Color(0xFFA855F7),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    // Deviations
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(text = "ออกนอกเส้นทาง", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${totalDeviations} จุด",
                                color = if (totalDeviations > 0) CrimsonAlert else EmeraldSafe,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }`;

// the 4 grid stats start at line 231 (index 230) and end at line 305 (index 304). 
// Wait, I will just find the exact index.
let startIndex = lines.findIndex(l => l.includes('// 4 Grid Stats Cards'));
let endIndex = lines.findIndex((l, i) => i > startIndex && l.includes('// View Mode Tab Switcher'));

if (startIndex !== -1 && endIndex !== -1) {
    // we need to replace from startIndex to endIndex - 2 (to keep the Spacer or whatever is before the View Mode tab)
    // Wait, let's just splice it out: replace from startIndex to the line before TabRow / Spacer.
    
    // find the closing brace of the Row...
    let removeCount = endIndex - startIndex - 2; // leaving Spacer(modifier = Modifier.height(14.dp)) intact
    
    lines.splice(startIndex, removeCount, newGrid);
    
    fs.writeFileSync('./app/src/main/java/com/example/ui/screens/PlaybackScreen.kt', lines.join('\n'));
    console.log("Replaced lines successfully");
} else {
    console.log("Could not find start or end index", startIndex, endIndex);
}
