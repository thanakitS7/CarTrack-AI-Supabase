# วิธี Deploy AI Edge Functions (ai-chat, ai-report, ai-anomaly)

## 1) ติดตั้ง Supabase CLI (ทำครั้งเดียว)
```bash
npm install -g supabase
supabase login
```

## 2) เชื่อมโปรเจกต์ (ทำครั้งเดียว ต่อเครื่อง)
```bash
cd CarTrack-AI-Supabase-main
supabase link --project-ref rhzglphlfzhautvwpnae
```
(ref ดูได้จาก URL ของ Supabase dashboard: `https://supabase.com/dashboard/project/<ref>`)

## 3) รัน SQL migration ก่อน
เปิด Supabase Dashboard > SQL Editor > วางเนื้อหาไฟล์
`supabase/migrations/001_realtime_and_ai.sql` ทั้งหมด > Run
(แก้ `YOUR_PROJECT_REF` และ `YOUR_CRON_SECRET` ในไฟล์ก่อนรัน ถ้าจะใช้ pg_cron อัตโนมัติ —
ถ้าไม่อยากยุ่งกับ pg_cron ตอนนี้ ข้ามส่วนที่ 5 ในไฟล์ SQL ไปก่อนได้ แล้วใช้ปุ่มกดเองในเว็บแทน)

## 4) ตั้งค่า Secret (API key ที่ห้ามฝังในโค้ดฝั่ง client)
```bash
supabase secrets set GEMINI_API_KEY=ใส่คีย์ของคุณที่นี่
supabase secrets set CRON_SECRET=ตั้งรหัสลับเองยาวๆ_สุ่มๆ
```
`CRON_SECRET` ต้องตรงกับค่าที่ใส่ไว้ใน SQL migration ส่วน pg_cron (ถ้าใช้)

## 5) Deploy ฟังก์ชันทั้ง 3 ตัว
```bash
supabase functions deploy ai-chat --no-verify-jwt
supabase functions deploy ai-report --no-verify-jwt
supabase functions deploy ai-anomaly --no-verify-jwt
```
`--no-verify-jwt` จำเป็น เพราะแอปนี้ไม่ได้ใช้ Supabase Auth (ใช้ตาราง `users` ของตัวเอง) —
ความปลอดภัยแทนที่ด้วยการเช็ค header `apikey`/`x-cron-secret` เองในโค้ดฟังก์ชันแล้ว

## 6) ทดสอบ
```bash
curl -X POST "https://rhzglphlfzhautvwpnae.supabase.co/functions/v1/ai-chat" \
  -H "apikey: <ANON_KEY_ของโปรเจกต์>" \
  -H "Content-Type: application/json" \
  -d '{"question": "ตอนนี้มีรถวิ่งอยู่กี่คัน"}'
```
ถ้าตอบกลับเป็น JSON มี `answer` แปลว่าใช้งานได้แล้ว

## หมายเหตุเรื่องต้นทุน
- `ai-chat` และ `ai-report` เรียก Gemini จริง ใช้โควต้าฟรีของ Google (Gemini free tier) — เพียงพอสำหรับงานขนาดนี้
- `ai-anomaly` **ไม่เรียก Gemini เลย** เป็นกฎคำนวณตรง ๆ (เปรียบเทียบความเร็ว/เวลา/ระยะทาง) เพื่อให้เร็ว ฟรี และไม่พังเวลาโควต้า AI หมด
