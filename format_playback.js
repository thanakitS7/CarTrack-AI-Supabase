const fs = require('fs');

let content = fs.readFileSync('./app/src/main/java/com/example/ui/screens/PlaybackScreen.kt', 'utf8');

// Ensure imports for horizontalScroll and statusBarsPadding
if (!content.includes('import androidx.compose.foundation.horizontalScroll')) {
    content = content.replace(
        'import androidx.compose.foundation.layout.padding',
        'import androidx.compose.foundation.layout.padding\nimport androidx.compose.foundation.layout.statusBarsPadding\nimport androidx.compose.foundation.horizontalScroll\nimport androidx.compose.foundation.rememberScrollState\nimport androidx.compose.ui.text.style.TextOverflow\nimport androidx.compose.foundation.layout.PaddingValues\nimport androidx.compose.foundation.layout.wrapContentWidth'
    );
}

// 1. Fix the main Column modifier
content = content.replace(
    'modifier = modifier\n            .fillMaxSize()\n            .background(Color(0xFF0F172A))\n            .padding(16.dp)',
    'modifier = modifier\n            .fillMaxSize()\n            .background(Color(0xFF0F172A))\n            .statusBarsPadding()\n            .padding(horizontal = 14.dp, vertical = 10.dp)'
);

// We will use substring replacement so we do not have to fight JS escaping

content = content.replace(
    'text = "📅 ประวัติเส้นทางที่วิ่งของวันปัจจุบัน",',
    'text = "ประวัติเส้นทาง (วันนี้)",\n                        maxLines = 1,\n                        overflow = TextOverflow.Ellipsis,'
);

content = content.replace(
    'text = "ประจำวันที่ " + "$" + "todayStr • รถคันติดตาม: " + "$" + "{vehicle?.name ?: \\"คันหลัก\\"}",'.replace(/" \+ "\$" \+ "/g, '$'),
    'text = "ประจำวันที่ " + "$" + "todayStr",\n                        maxLines = 1,\n                        overflow = TextOverflow.Ellipsis,'.replace(/" \+ "\$" \+ "/g, '$')
);

const rowCardSearch = `Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "\${vehicle?.name ?: "ยานพาหนะ"} (\${vehicle?.licensePlate ?: "ทะเบียน -"})",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }`;
const rowCardReplace = `Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "\${vehicle?.name ?: "ยานพาหนะ"} (\${vehicle?.licensePlate ?: "-"})",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }`;
content = content.replace(rowCardSearch, rowCardReplace);

const timeSearch = `Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF10B981).copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = "เวลาวิ่ง: \${startTimeStr} - \${endTimeStr} น.",
                            color = Color(0xFF10B981),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }`;
const timeReplace = `Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFF10B981).copy(alpha = 0.2f),
                        modifier = Modifier.wrapContentWidth()
                    ) {
                        Text(
                            text = "\${startTimeStr} - \${endTimeStr} น.",
                            color = Color(0xFF10B981),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }`;
content = content.replace(timeSearch, timeReplace);

// Now for the 4 grid stats
const gridSearch = `                // 4 Grid Stats Cards
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // Distance Today
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(text = "ระยะทางวันนี้", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${String.format(Locale.US, "%.1f", tripDistanceKm)} กม.",
                                color = Color(0xFF38BDF8),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    // Max Speed
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(text = "ความเร็วสูงสุด", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${maxSpeedToday} กม./ชม.",
                                color = Color(0xFFF59E0B),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    // Total Points
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(text = "บันทึกพิกัด", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${historyPoints.size} จุด",
                                color = Color(0xFFA855F7),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    // Deviations
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(text = "ออกนอกเส้นทาง", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${totalDeviations} จุด",
                                color = if (totalDeviations > 0) CrimsonAlert else EmeraldSafe,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }`;
                
const gridReplace = `                // 4 Grid Stats Cards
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
                
content = content.replace(gridSearch, gridReplace);

fs.writeFileSync('./app/src/main/java/com/example/ui/screens/PlaybackScreen.kt', content);
console.log("Patched PlaybackScreen.kt");
