-- =====================================================================
-- CarTrack AI — Migration: เปิด Realtime + ตารางสำหรับฟีเจอร์ AI
-- วิธีใช้: Supabase Dashboard > SQL Editor > วางทั้งหมดนี้ > Run
-- รันซ้ำได้ (idempotent) ไม่พังถ้ารันมากกว่า 1 ครั้ง
-- =====================================================================

-- ---------------------------------------------------------------------
-- 0) เผื่อยังไม่เคยรัน patch เดิม: เติมคอลัมน์ที่แอปส่งมาแต่ตารางอาจยังไม่มี
-- ---------------------------------------------------------------------
alter table public.location_history
  add column if not exists license_plate character varying(50),
  add column if not exists driver_name character varying(100),
  add column if not exists office_name character varying(100),
  add column if not exists postal_code character varying(20),
  add column if not exists province_group character varying(100),
  add column if not exists status character varying(50);

-- ---------------------------------------------------------------------
-- 1) เปิด REPLICA IDENTITY FULL ให้ตารางที่ต้องอัปเดตสด ๆ
--    จำเป็นสำหรับ UPDATE/DELETE ให้ payload ของ Realtime มีข้อมูลครบ
--    (INSERT ใช้ default ได้อยู่แล้ว แต่ FULL ปลอดภัยกว่าและไม่กระทบ performance มาก)
-- ---------------------------------------------------------------------
alter table public.location_history   replica identity full;
alter table public.vehicles           replica identity full;
alter table public.alerts             replica identity full;
alter table public.vehicle_usage_logs replica identity full;

-- ---------------------------------------------------------------------
-- 2) เพิ่มตารางเข้า publication 'supabase_realtime'
--    (ตารางที่ไม่อยู่ใน publication นี้ = เว็บ/แอพจะ subscribe real-time ไม่ได้)
-- ---------------------------------------------------------------------
do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and tablename = 'location_history'
  ) then
    alter publication supabase_realtime add table public.location_history;
  end if;

  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and tablename = 'vehicles'
  ) then
    alter publication supabase_realtime add table public.vehicles;
  end if;

  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and tablename = 'alerts'
  ) then
    alter publication supabase_realtime add table public.alerts;
  end if;

  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and tablename = 'vehicle_usage_logs'
  ) then
    alter publication supabase_realtime add table public.vehicle_usage_logs;
  end if;
end $$;

-- ---------------------------------------------------------------------
-- 3) ตารางใหม่: ai_daily_reports — เก็บผลสรุปรายงานที่ AI (Gemini) เขียนให้
-- ---------------------------------------------------------------------
create table if not exists public.ai_daily_reports (
  id uuid primary key default gen_random_uuid(),
  report_type text not null check (report_type in ('DAILY', 'WEEKLY')),
  period_start timestamptz not null,
  period_end timestamptz not null,
  summary_text text not null,          -- ข้อความสรุปภาษาไทยที่ Gemini เขียน
  stats jsonb not null default '{}'::jsonb,  -- ตัวเลขดิบที่ใช้ประกอบ (ระยะทาง, จำนวนคันวิ่ง, overspeed ฯลฯ)
  created_at timestamptz not null default now()
);
create index if not exists idx_ai_reports_period on public.ai_daily_reports (report_type, period_start desc);

alter table public.ai_daily_reports enable row level security;
drop policy if exists "Allow public read/write ai_daily_reports" on public.ai_daily_reports;
create policy "Allow public read/write ai_daily_reports" on public.ai_daily_reports
  for all using (true) with check (true);

do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and tablename = 'ai_daily_reports'
  ) then
    alter publication supabase_realtime add table public.ai_daily_reports;
  end if;
end $$;

-- ---------------------------------------------------------------------
-- 4) ตารางใหม่: routes_geofences — sync เส้นทาง/จุดหมายจากแอพมือถือขึ้นคลาวด์
--    (เดิมตารางนี้มีแค่ใน Room DB ในเครื่อง ทำให้เว็บคำนวณ ETA ไม่ได้เพราะไม่รู้ปลายทาง)
-- ---------------------------------------------------------------------
create table if not exists public.routes_geofences (
  id character varying(50) primary key,
  vehicle_id character varying(50) not null,
  name character varying(150) not null default '',
  type character varying(30) not null default 'ROUTE_CORRIDOR',
  center_lat double precision not null default 0,
  center_lng double precision not null default 0,
  radius_meters double precision not null default 0,
  max_allowed_speed integer not null default 90,
  tolerance_meters integer not null default 100,
  waypoints_json text not null default '[]',
  is_active boolean not null default true,
  start_location_name character varying(150) default '',
  end_location_name character varying(150) default '',
  updated_at timestamptz not null default now()
);
create index if not exists idx_routes_vehicle on public.routes_geofences (vehicle_id, is_active);

alter table public.routes_geofences enable row level security;
drop policy if exists "Allow public read/write routes_geofences" on public.routes_geofences;
create policy "Allow public read/write routes_geofences" on public.routes_geofences
  for all using (true) with check (true);

-- ---------------------------------------------------------------------
-- 5) (ไม่บังคับ) ตั้งเวลาอัตโนมัติด้วย pg_cron + pg_net ให้เรียก Edge Function
--    สร้างรายงานประจำวัน/สัปดาห์ และตรวจจับความผิดปกติเป็นช่วง ๆ เอง
--    ถ้าแผน Supabase ของคุณไม่รองรับ extension เหล่านี้ ข้ามส่วนนี้ไปได้เลย —
--    เว็บมีปุ่ม "สร้างสรุปตอนนี้" ให้กดเองเป็นทางเลือกสำรองอยู่แล้ว
-- ---------------------------------------------------------------------
create extension if not exists pg_cron;
create extension if not exists pg_net;

-- *** แก้ 2 บรรทัดนี้ก่อนรัน ***
-- YOUR_PROJECT_REF  -> ref โปรเจกต์ (ดูจาก URL: https://<ref>.supabase.co)
-- YOUR_CRON_SECRET  -> รหัสลับที่คุณตั้งเอง (ต้องตรงกับ secret ชื่อ CRON_SECRET ตอน deploy edge function)
select cron.schedule(
  'ai-daily-report',
  '0 18 * * *',  -- ทุกวัน 18:00 น. (เวลาเซิร์ฟเวอร์เป็น UTC ปรับเองได้)
  $$
  select net.http_post(
    url := 'https://YOUR_PROJECT_REF.supabase.co/functions/v1/ai-report',
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-cron-secret', 'YOUR_CRON_SECRET'),
    body := jsonb_build_object('report_type', 'DAILY')
  );
  $$
);

select cron.schedule(
  'ai-weekly-report',
  '0 19 * * 0',  -- ทุกวันอาทิตย์ 19:00 น.
  $$
  select net.http_post(
    url := 'https://YOUR_PROJECT_REF.supabase.co/functions/v1/ai-report',
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-cron-secret', 'YOUR_CRON_SECRET'),
    body := jsonb_build_object('report_type', 'WEEKLY')
  );
  $$
);

select cron.schedule(
  'ai-anomaly-check',
  '*/5 * * * *', -- ทุก 5 นาที
  $$
  select net.http_post(
    url := 'https://YOUR_PROJECT_REF.supabase.co/functions/v1/ai-anomaly',
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-cron-secret', 'YOUR_CRON_SECRET'),
    body := jsonb_build_object()
  );
  $$
);

-- หมายเหตุ: ถ้ารันซ้ำแล้วเจอ error ว่า job ชื่อนี้มีอยู่แล้ว ให้รันบรรทัดนี้ก่อนเพื่อลบของเก่า:
-- select cron.unschedule('ai-daily-report');
-- select cron.unschedule('ai-weekly-report');
-- select cron.unschedule('ai-anomaly-check');
