# วิธีเปิดใช้ระบบล็อกอินใหม่ และ Deploy Edge Functions

> ทำตามลำดับ ขั้นที่ 1–5 ระบบเดิมยังใช้งานได้ตามปกติ
> **ขั้นที่ 6 คือจุดสับสวิตช์: เว็บและแอปเวอร์ชันเดิมจะหยุดทำงานทันที** ต้องมี APK ใหม่พร้อมแจกก่อน

## 1) เตรียมเครื่องมือ
```bash
npm install -g supabase
supabase login
supabase link --project-ref rhzglphlfzhautvwpnae
```
สำรองข้อมูลก่อน: Dashboard > Database > Backups (ถ้าแพ็กเกจไม่มี backup ให้ export ตารางเป็น CSV)

## 2) เตรียมฐานข้อมูล (เพิ่มอย่างเดียว ไม่กระทบระบบเดิม)
Dashboard > SQL Editor > วางทั้งไฟล์ > Run
- `supabase/migrations/001_realtime_and_ai.sql` — เฉพาะถ้ายังไม่เคยรัน
- `supabase/migrations/002_auth_profiles.sql`
- `supabase/migrations/005_fleet_performance.sql` — **จำเป็น** เว็บใหม่และ `ai-anomaly` เรียกฟังก์ชันในไฟล์นี้ (รันหลัง 002)

Dashboard > Authentication: ปิด **Allow new users to sign up** (เปิด Email provider ไว้ตามเดิม)
และตั้งความยาวรหัสผ่านขั้นต่ำเป็น 8 — การสมัครจะผ่าน `manage-users` ทางเดียว

## 3) Deploy ฟังก์ชัน
```bash
supabase functions deploy manage-users --no-verify-jwt
```
ฟังก์ชัน AI (ทำทีหลังได้):
```bash
supabase secrets set GEMINI_API_KEY=ใส่คีย์ของคุณที่นี่
supabase secrets set CRON_SECRET=ตั้งรหัสลับเองยาวๆ_สุ่มๆ
supabase functions deploy ai-chat --no-verify-jwt
supabase functions deploy ai-report --no-verify-jwt
supabase functions deploy ai-anomaly --no-verify-jwt
```
`--no-verify-jwt` ใช้เพราะโค้ดฟังก์ชันตรวจ token, สถานะบัญชี และสิทธิ์เองทุกครั้ง (`_shared/auth.ts`)
และต้องรับคำขอสมัครสมาชิกกับ pg_cron ที่ไม่มี token ได้ — `CRON_SECRET` ต้องตรงกับใน SQL ส่วน pg_cron

## 4) ย้ายบัญชีผู้ใช้เดิม
ใช้คีย์ `service_role` (Dashboard > Settings > API) **ห้ามใส่ในไฟล์หรือส่งให้ใคร**
```powershell
$env:SUPABASE_SERVICE_ROLE_KEY = Read-Host "service_role key"
node scripts/migrate-users.mjs
node scripts/migrate-users.mjs --apply
```
คำสั่งแรกแค่แสดงรายการ คำสั่งที่สองสร้างบัญชีจริง ทุกคนได้รหัสผ่านใหม่ใน `new-passwords.csv`
แจกให้แต่ละคนเป็นการส่วนตัว แล้วลบไฟล์

## 5) ทดสอบก่อนสับสวิตช์
```bash
npx serve .
```
เปิดเว็บใหม่จากเครื่องตัวเอง ล็อกอินด้วย ADMIN, MANAGER และ DRIVER อย่างละบัญชี และลองส่งพิกัดจาก APK ใหม่

## 6) สับสวิตช์ (นอกเวลาวิ่งรถ)
1. แจก APK ใหม่ และ push เว็บใหม่ขึ้น GitHub
2. รัน `supabase/migrations/003_lockdown_rls.sql` — ตารางผลลัพธ์ท้ายไฟล์ต้อง **ว่าง**
3. เช็กว่าคนไม่ล็อกอินอ่านไม่ได้ (ต้องได้ `permission denied`):
```bash
curl "https://rhzglphlfzhautvwpnae.supabase.co/rest/v1/users?select=id" -H "apikey: <ANON_KEY>"
```

## 7) ลบรหัสผ่านเก่า (ย้อนกลับไม่ได้)
เมื่อทุกคนล็อกอินได้แล้ว รัน `supabase/migrations/004_remove_legacy_passwords.sql`

## เมื่อแก้หน้าเว็บ
แก้ที่ `index.html` หรือ `styles/app.src.css` เท่านั้น แล้วรันคำสั่งนี้เพื่อสร้าง `app.css` และคัดลอกไป `web/` กับ `docs/`
```bash
node scripts/build-css.mjs
```

## สิทธิ์แต่ละบทบาท
| บทบาท | ดูข้อมูล | แก้ไขรถ | จัดการผู้ใช้ |
|---|---|---|---|
| ADMIN | ทุกจังหวัด | ทุกคัน | ได้ |
| DISPATCHER | ทุกจังหวัด | ไม่ได้ | ไม่ได้ |
| MANAGER | จังหวัดตัวเอง | จังหวัดตัวเอง | ไม่ได้ |
| STAFF | จังหวัดตัวเอง | ไม่ได้ | ไม่ได้ |
| DRIVER | ข้อมูลที่ตัวเองส่ง | ไม่ได้ | ไม่ได้ |

ทุกคนที่ล็อกอินเห็นรายการรถ (ทะเบียน/ที่ทำการ) ทั้งหมด เพราะคนขับต้องเลือกรถ
แต่พิกัดและประวัติการใช้งานแยกตามตารางข้างบน

## หมายเหตุเรื่องต้นทุน
- `ai-chat` และ `ai-report` เรียก Gemini จริง ใช้โควต้าของ Google
- `ai-anomaly` ไม่เรียก Gemini เป็นกฎคำนวณตรง ๆ
