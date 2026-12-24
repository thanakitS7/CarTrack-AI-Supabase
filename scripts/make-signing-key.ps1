# สร้างกุญแจเซ็น APK ถาวร (ทำครั้งเดียว) แล้วคัดลอกค่าสำหรับ GitHub Secret ไว้ในคลิปบอร์ด
# เก็บไฟล์นี้สำรองไว้ให้ดี: ถ้าหาย ทุกเครื่องต้องถอนแอปแล้วติดตั้งใหม่ และห้ามให้คนอื่น
$ErrorActionPreference = 'Stop'
$dir = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'CarTrack-signing-key'
$file = Join-Path $dir 'cartrack.keystore'
if (Test-Path $file) {
    Write-Host "มีกุญแจอยู่แล้ว ใช้อันเดิม"
} else {
    New-Item -ItemType Directory -Force $dir | Out-Null
    & keytool -genkeypair -keystore $file -storetype PKCS12 -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=CarTrack AI'
    if ($LASTEXITCODE -ne 0) { throw 'สร้างกุญแจไม่สำเร็จ' }
}
Set-Clipboard ([Convert]::ToBase64String([IO.File]::ReadAllBytes($file)))
Write-Host "ไฟล์กุญแจ: $file"
Write-Host "คัดลอกค่าไว้ในคลิปบอร์ดแล้ว วางใน GitHub Secret ชื่อ DEBUG_KEYSTORE_B64"
