package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AddVehicleDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, licensePlate: String, modelYear: String, driverName: String, officeName: String, postalCode: String, provinceGroup: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var licensePlate by remember { mutableStateOf("") }
    var modelYear by remember { mutableStateOf("") }
    var driverName by remember { mutableStateOf("") }
    var officeName by remember { mutableStateOf("") }
    var postalCode by remember { mutableStateOf("") }
    var provinceGroup by remember { mutableStateOf("") }
    var provinceDropdownExpanded by remember { mutableStateOf(false) }

    val provinceList = listOf(
        "ขอนแก่น (ขก)", "ศูนย์ขอนแก่น (ศป)", "อุดรธานี (อด)", "เลย (เลย)", "หนองคาย (นค)",
        "หนองบัวลำภู (นภ)", "บึงกาฬ (บก)", "มหาสารคาม (มค)", "กาฬสินธุ์ (กส)", "สกลนคร (สน)", "นครราชสีมา (นม)", "อุบลราชธานี (อบ)"
    )

    // เดาที่ทำการหรือรหัสไปรษณีย์ให้ไม่ได้ เพราะใช้กำหนดว่าใครเห็นรถคันนี้
    val canSave = licensePlate.isNotBlank() && officeName.isNotBlank() && postalCode.length == 5 && provinceGroup.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text(
                text = "เพิ่มรถ",
                color = Color(0xFF1D1B20),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = licensePlate,
                    onValueChange = { licensePlate = it },
                    label = { Text("ทะเบียนรถ") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFF1D1B20),
                        unfocusedTextColor = Color(0xFF1D1B20),
                        focusedBorderColor = Color(0xFF6750A4),
                        unfocusedBorderColor = Color(0xFFCAC4D0)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("ชื่อเรียกรถ (ไม่บังคับ)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFF1D1B20),
                        unfocusedTextColor = Color(0xFF1D1B20),
                        focusedBorderColor = Color(0xFF6750A4),
                        unfocusedBorderColor = Color(0xFFCAC4D0)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = driverName,
                    onValueChange = { driverName = it },
                    label = { Text("ชื่อคนขับ (ไม่บังคับ)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFF1D1B20),
                        unfocusedTextColor = Color(0xFF1D1B20),
                        focusedBorderColor = Color(0xFF6750A4),
                        unfocusedBorderColor = Color(0xFFCAC4D0)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = officeName,
                    onValueChange = { officeName = it },
                    label = { Text("ที่ทำการ") },
                    placeholder = { Text("เช่น ปณ.ขอนแก่น, ศป.ขอนแก่น") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFF1D1B20),
                        unfocusedTextColor = Color(0xFF1D1B20),
                        focusedBorderColor = Color(0xFF6750A4),
                        unfocusedBorderColor = Color(0xFFCAC4D0)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = postalCode,
                    onValueChange = { postalCode = it },
                    label = { Text("รหัสไปรษณีย์ 5 หลัก") },
                    placeholder = { Text("เช่น 40000 (ปณ.ขอนแก่น) หรือ 40010 (ศป.ขอนแก่น)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFF1D1B20),
                        unfocusedTextColor = Color(0xFF1D1B20),
                        focusedBorderColor = Color(0xFF6750A4),
                        unfocusedBorderColor = Color(0xFFCAC4D0)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Province Group Dropdown
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = provinceGroup,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("กลุ่มจังหวัด", color = Color(0xFF6750A4)) },
                        trailingIcon = {
                            IconButton(onClick = { provinceDropdownExpanded = true }) {
                                Icon(Icons.Default.ArrowDropDown, contentDescription = "Select Province Group", tint = Color(0xFF1D1B20))
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFF1D1B20),
                            unfocusedTextColor = Color(0xFF1D1B20),
                            disabledTextColor = Color(0xFF1D1B20),
                            focusedBorderColor = Color(0xFF6750A4),
                            unfocusedBorderColor = Color(0xFFCAC4D0),
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable { provinceDropdownExpanded = true }
                    )
                    DropdownMenu(
                        expanded = provinceDropdownExpanded,
                        onDismissRequest = { provinceDropdownExpanded = false },
                        modifier = Modifier.background(Color.White)
                    ) {
                        provinceList.forEach { province ->
                            DropdownMenuItem(
                                text = { 
                                    Text(
                                        text = province, 
                                        color = Color(0xFF1D1B20),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    ) 
                                },
                                onClick = {
                                    provinceGroup = province
                                    provinceDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = modelYear,
                    onValueChange = { modelYear = it },
                    label = { Text("รุ่น/ปี (ไม่บังคับ)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFF1D1B20),
                        unfocusedTextColor = Color(0xFF1D1B20),
                        focusedBorderColor = Color(0xFF6750A4),
                        unfocusedBorderColor = Color(0xFFCAC4D0)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (canSave) {
                        val finalName = name.ifBlank { "รถขนส่ง $licensePlate" }
                        val finalDriver = driverName
                        onAdd(finalName, licensePlate, modelYear, finalDriver, officeName, postalCode, provinceGroup)
                    }
                },
                enabled = canSave,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4), contentColor = Color.White),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text("บันทึก", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ยกเลิก", color = Color(0xFF49454F))
            }
        }
    )
}
