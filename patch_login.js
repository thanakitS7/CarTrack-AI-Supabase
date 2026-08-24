const fs = require('fs');

let content = fs.readFileSync('./app/src/main/java/com/example/ui/screens/LoginScreen.kt', 'utf8');

// 1. Add state variable
if (!content.includes('var regPostalCode by remember')) {
    content = content.replace(
        'var regOffice by remember { mutableStateOf("ปณ.เมืองขอนแก่น") }',
        'var regOffice by remember { mutableStateOf("ปณ.เมืองขอนแก่น") }\n    var regPostalCode by remember { mutableStateOf("") }'
    );
}

// 2. Add postalCode OutlinedTextField below regOffice OutlinedTextField
const oldOfficeField = `                        OutlinedTextField(
                            value = regOffice,
                            onValueChange = { regOffice = it },
                            label = { Text("🏢 ที่ทำการไปรษณีย์") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFF10B981),
                                unfocusedBorderColor = Color(0xFF475569)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )`;

const newOfficeField = `                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = regOffice,
                                onValueChange = { regOffice = it },
                                label = { Text("🏢 ที่ทำการไปรษณีย์") },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color(0xFF475569)
                                ),
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = regPostalCode,
                                onValueChange = { regPostalCode = it },
                                label = { Text("รหัสไปรษณีย์") },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFF10B981),
                                    unfocusedBorderColor = Color(0xFF475569)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }`;

if (content.includes(oldOfficeField)) {
    content = content.replace(oldOfficeField, newOfficeField);
} else {
    console.error("Could not find oldOfficeField to replace.");
}

// 3. Add to validation
const oldValidation = `                                if (regOffice.isBlank()) { // Wait, regOffice was not validated?
                                if (regPassword.isBlank()) {
                                    Toast.makeText(context, "กรุณากำหนดรหัสผ่าน", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }`;

const targetValidation = `                                if (regPassword.isBlank()) {
                                    Toast.makeText(context, "กรุณากำหนดรหัสผ่าน", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }`;

const newValidation = `                                if (regPassword.isBlank()) {
                                    Toast.makeText(context, "กรุณากำหนดรหัสผ่าน", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                if (regOffice.isBlank()) {
                                    Toast.makeText(context, "กรุณากรอกชื่อที่ทำการไปรษณีย์", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                if (regPostalCode.isBlank()) {
                                    Toast.makeText(context, "กรุณากรอกรหัสไปรษณีย์", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }`;

content = content.replace(targetValidation, newValidation);


// 4. Pass it to UserEntity & viewModel.addUserToSupabase
const oldUserEntity = `                                val newUser = UserEntity(
                                    id = newUserId,
                                    name = fullName,
                                    username = regUsername.trim(),
                                    role = regRole, // "DRIVER"
                                    phone = regPhone.trim(),
                                    password = regPassword.trim(),
                                    officeName = regOffice.trim(),
                                    provinceGroup = regProvinceGroup,
                                    status = "ACTIVE"
                                )`;

const newUserEntity = `                                val newUser = UserEntity(
                                    id = newUserId,
                                    name = fullName,
                                    username = regUsername.trim(),
                                    role = regRole, // "DRIVER"
                                    phone = regPhone.trim(),
                                    password = regPassword.trim(),
                                    officeName = regOffice.trim(),
                                    postalCode = regPostalCode.trim(),
                                    provinceGroup = regProvinceGroup,
                                    status = "ACTIVE"
                                )`;
content = content.replace(oldUserEntity, newUserEntity);

const oldAddUser = `                                viewModel.addUserToSupabase(
                                    id = newUser.id,
                                    name = newUser.name,
                                    username = newUser.username,
                                    role = newUser.role,
                                    phone = newUser.phone,
                                    password = newUser.password,
                                    officeName = newUser.officeName,
                                    provinceGroup = newUser.provinceGroup
                                )`;

const newAddUser = `                                viewModel.addUserToSupabase(
                                    id = newUser.id,
                                    name = newUser.name,
                                    username = newUser.username,
                                    role = newUser.role,
                                    phone = newUser.phone,
                                    password = newUser.password,
                                    officeName = newUser.officeName,
                                    postalCode = newUser.postalCode,
                                    provinceGroup = newUser.provinceGroup
                                )`;

content = content.replace(oldAddUser, newAddUser);


fs.writeFileSync('./app/src/main/java/com/example/ui/screens/LoginScreen.kt', content);
console.log("Patched LoginScreen.kt");
