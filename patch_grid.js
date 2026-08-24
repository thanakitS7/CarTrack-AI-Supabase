const fs = require('fs');

let content = fs.readFileSync('./app/src/main/java/com/example/ui/screens/PlaybackScreen.kt', 'utf8');

const search = `                // 4 Grid Stats Cards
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

const replace = `                // 4 Grid Stats Cards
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
                            Text(text = "ออกนอก", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Text(
                                text = "\${totalDeviations} จุด",
                                color = if (totalDeviations > 0) CrimsonAlert else EmeraldSafe,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }`;
                
if (content.includes(search)) {
    content = content.replace(search, replace);
    fs.writeFileSync('./app/src/main/java/com/example/ui/screens/PlaybackScreen.kt', content);
    console.log("Patched successfully");
} else {
    console.log("Search block not found!");
}
