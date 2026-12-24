-- =====================================================================
-- CarTrack AI — 005: ให้ฐานข้อมูลสรุปตำแหน่งล่าสุด/ระยะทาง แทนการโหลดพิกัดดิบไปคำนวณที่เบราว์เซอร์
-- รันหลัง 002 (ก่อนหรือหลัง 003/004 ก็ได้) รันซ้ำได้ ไม่แก้ไขหรือลบข้อมูลเดิม
--
-- ทุกฟังก์ชันเป็น SECURITY INVOKER: RLS ของผู้เรียกยังมีผล จึงเห็นเฉพาะรถที่มีสิทธิ์เห็น
-- =====================================================================

create index if not exists idx_location_vehicle_time
  on public.location_history (vehicle_id, created_at desc);

-- ระยะทาง (กม.) ระหว่างสองพิกัด
create or replace function public.gps_km(lat1 float8, lng1 float8, lat2 float8, lng2 float8)
returns float8 language sql immutable parallel safe as $$
  -- ไม่ใส่ SET เพื่อให้ Postgres inline ได้
  select 12742 * asin(least(1, sqrt(
    sin(radians(lat2 - lat1) / 2) ^ 2 +
    cos(radians(lat1)) * cos(radians(lat2)) * sin(radians(lng2 - lng1) / 2) ^ 2)))
$$;

-- สรุปการใช้รถในช่วงเวลา [p_from, p_to) หนึ่งแถวต่อคัน
-- ช่วงที่ขยับไม่ถึง 5 เมตร (GPS แกว่ง) หรือเร็วเกิน 180 กม./ชม. (พิกัดกระโดด) ไม่นับเป็นระยะทาง
-- กฎนี้ต้องตรงกับ segmentKm() ใน index.html
-- created_at ของบางโปรเจกต์เป็น timestamp บางโปรเจกต์เป็น timestamptz: ต้องเทียบด้วยชนิดเดียวกัน
-- ไม่งั้น Postgres จะไม่ใช้ index เมื่อเปิด RLS
do $do$
declare t text;
begin
  select format_type(atttypid, null) into t from pg_attribute
  where attrelid = 'public.location_history'::regclass and attname = 'created_at';
  execute format($sql$
create or replace function public.fleet_report(p_from timestamptz, p_to timestamptz)
returns table (vehicle_id text, points bigint, distance_km float8, max_speed float8, drivers text[])
language sql stable security invoker set search_path = '' as $fn$
  with p as (
    select l.vehicle_id::text as vid, l.latitude as lat, l.longitude as lng, l.speed_kmh as spd,
           nullif(btrim(l.driver_name), '') as driver, l.created_at as at,
           lag(l.latitude)   over w as lat0,
           lag(l.longitude)  over w as lng0,
           lag(l.created_at) over w as at0
    from public.location_history l
    where l.created_at >= p_from::%1$s and l.created_at < p_to::%1$s
      and l.latitude <> 0 and l.longitude <> 0
    window w as (partition by l.vehicle_id order by l.created_at)
  ), s as (
    select p.*, public.gps_km(lat0, lng0, lat, lng) as km,
           extract(epoch from (at - at0)) / 3600.0 as hrs
    from p
  )
  select vid, count(*),
         coalesce(sum(km) filter (where km > 0.005 and km <= hrs * 180), 0)::float8,
         coalesce(max(spd), 0)::float8,
         coalesce(array_agg(distinct driver) filter (where driver is not null and driver <> '-'), '{}')
  from s group by vid
$fn$;
$sql$, t);
end $do$;

-- พิกัดล่าสุดของรถแต่ละคัน + ระยะทางวันนี้ (นับวันตามเวลาไทย)
create or replace function public.fleet_snapshot()
returns table (
  vehicle_id text, latitude float8, longitude float8, speed_kmh float8,
  status text, driver_name text, last_seen timestamptz, today_km float8)
language sql stable security invoker set search_path = '' as $$
  select v.vid, l.latitude, l.longitude, l.speed_kmh, l.status, l.driver_name,
         l.created_at::timestamptz, coalesce(r.distance_km, 0)
  -- แปลง id เป็นข้อความใน subquery ก่อน (offset 0 ห้ามเอาออก): ถ้าแปลงในเงื่อนไข join
  -- Postgres จะไม่ใช้ index เมื่อเปิด RLS และไล่อ่านทั้งตารางซ้ำทุกคัน
  from (select id::text as vid from public.vehicles offset 0) v
  cross join lateral (
    select h.latitude, h.longitude, h.speed_kmh::float8 as speed_kmh,
           h.status::text as status, h.driver_name::text as driver_name, h.created_at
    from public.location_history h
    where h.vehicle_id = v.vid and h.latitude <> 0 and h.longitude <> 0
    order by h.created_at desc limit 1
  ) l
  left join public.fleet_report(
    date_trunc('day', now() at time zone 'Asia/Bangkok') at time zone 'Asia/Bangkok',
    now() + interval '5 minutes') r on r.vehicle_id = v.vid
$$;

revoke all on function public.gps_km(float8, float8, float8, float8) from public, anon;
revoke all on function public.fleet_report(timestamptz, timestamptz) from public, anon;
revoke all on function public.fleet_snapshot() from public, anon;
grant execute on function public.gps_km(float8, float8, float8, float8) to authenticated, service_role;
grant execute on function public.fleet_report(timestamptz, timestamptz) to authenticated, service_role;
grant execute on function public.fleet_snapshot() to authenticated, service_role;

analyze public.location_history;

notify pgrst, 'reload schema';
