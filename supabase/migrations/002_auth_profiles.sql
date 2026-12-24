-- =====================================================================
-- ขั้นที่ 1/3 — เตรียมระบบบัญชีใหม่ (Supabase Auth + profiles)
-- ไฟล์นี้ "เพิ่ม" ของใหม่อย่างเดียว เว็บ/แอปเวอร์ชันเดิมยังทำงานได้ตามปกติ
-- รันซ้ำได้ ถ้ามีคำสั่งใดผิดพลาดจะย้อนกลับทั้งไฟล์
-- =====================================================================
begin;

create schema if not exists private;
revoke all on schema private from public, anon;
grant usage on schema private to authenticated, service_role;

-- ---------------------------------------------------------------------
-- 1) profiles: ข้อมูลผู้ใช้ + สิทธิ์ (รหัสผ่านอยู่ใน auth.users แบบ hash เท่านั้น)
-- ---------------------------------------------------------------------
create table if not exists public.profiles (
  user_id        uuid primary key references auth.users (id) on delete cascade,
  id             text not null unique,          -- รหัสเดิม เช่น U001 / USR-8742
  username       text not null unique check (username ~ '^[a-z0-9._-]{3,40}$'),
  name           text not null,
  role           text not null default 'DRIVER'
                 check (role in ('ADMIN','MANAGER','DISPATCHER','STAFF','DRIVER')),
  status         text not null default 'PENDING'
                 check (status in ('ACTIVE','PENDING','DISABLED')),
  phone          text not null default '',
  office_name    text not null default '',
  postal_code    text not null default '',
  province_group text not null default '',
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now()
);
alter table public.profiles enable row level security;
revoke all on public.profiles from anon, authenticated;
grant select on public.profiles to authenticated;   -- เขียนได้ผ่าน Edge Function manage-users เท่านั้น
grant all on public.profiles to service_role;

-- ---------------------------------------------------------------------
-- 2) ฟังก์ชันช่วยเช็กสิทธิ์ (security definer เพื่อไม่ให้ RLS วนซ้ำ)
-- ---------------------------------------------------------------------
-- "ขอนแก่น (ขก)" และ "ขอนแก่น" ถือเป็นกลุ่มเดียวกัน
create or replace function private.norm_province(p text)
-- ห้ามใส่ SET ที่นี่: จะทำให้ Postgres inline ไม่ได้ แล้ว RLS ช้าลงหลายสิบเท่า (เรียกทุกแถว)
returns text language sql immutable as $$
  select nullif(btrim(regexp_replace(coalesce(p, ''), '\s*\([^)]*\)\s*$', '')), '')
$$;

-- คืน NULL ถ้าบัญชีไม่ ACTIVE → ทุก policy ปฏิเสธทันที แม้ token ยังไม่หมดอายุ
create or replace function private.my_role()
returns text language sql stable security definer set search_path = '' as $$
  select role from public.profiles where user_id = auth.uid() and status = 'ACTIVE'
$$;

create or replace function private.my_province()
returns text language sql stable security definer set search_path = '' as $$
  select case when btrim(province_group) in ('ทุกกลุ่มจังหวัด', 'ALL') then '*'
              else private.norm_province(province_group) end
  from public.profiles where user_id = auth.uid() and status = 'ACTIVE'
$$;

-- ---------------------------------------------------------------------
-- 3) คอลัมน์ใหม่: เจ้าของข้อมูล และกลุ่มจังหวัดของรถ
-- ---------------------------------------------------------------------
alter table public.location_history   add column if not exists created_by uuid;
alter table public.vehicle_usage_logs add column if not exists created_by uuid;
alter table public.routes_geofences   add column if not exists created_by uuid;
alter table public.vehicles           add column if not exists province_group text;

create index if not exists idx_location_created_by on public.location_history (created_by, vehicle_id);
create index if not exists idx_location_created_at on public.location_history (created_at desc);
create index if not exists idx_usage_created_by    on public.vehicle_usage_logs (created_by);

-- รถของศูนย์ไปรษณีย์ขอนแก่น (40010) เป็นคนละกลุ่มกับ "ขอนแก่น (ขก)" — ต้องทำก่อนกฎ 2 หลักด้านล่าง
update public.vehicles set province_group = 'ศูนย์ขอนแก่น (ศป)'
where province_group is null and btrim(post_id::text) = '40010';

-- เติมกลุ่มจังหวัดจากรหัสไปรษณีย์ 2 หลักแรก เฉพาะคันที่ยังว่าง
update public.vehicles v
set province_group = m.province
from (values
  ('30','นครราชสีมา (นม)'), ('34','อุบลราชธานี (อบ)'), ('38','บึงกาฬ (บก)'),
  ('39','หนองบัวลำภู (นภ)'), ('40','ขอนแก่น (ขก)'),   ('41','อุดรธานี (อด)'),
  ('42','เลย (เลย)'),        ('43','หนองคาย (นค)'),   ('44','มหาสารคาม (มค)'),
  ('46','กาฬสินธุ์ (กส)'),    ('47','สกลนคร (สน)')
) as m(prefix, province)
where v.province_group is null and left(v.post_id::text, 2) = m.prefix;

-- vehicles.id: ให้ฐานข้อมูลออกเลขเอง (เว็บเดิมสุ่มรหัส "V123" ซึ่งใส่คอลัมน์ตัวเลขไม่ได้)
do $$
begin
  if exists (select 1 from information_schema.columns
             where table_schema='public' and table_name='vehicles' and column_name='id'
               and data_type in ('bigint','integer') and column_default is null and is_identity='NO') then
    create sequence if not exists public.vehicles_id_seq owned by public.vehicles.id;
    alter table public.vehicles alter column id set default nextval('public.vehicles_id_seq');
  end if;
  -- แอปเคยใส่ id เอง ตัวนับจึงอาจตามไม่ทัน
  if pg_get_serial_sequence('public.vehicles','id') is not null then
    perform setval(pg_get_serial_sequence('public.vehicles','id'),
                   (select coalesce(max(id), 0) + 1 from public.vehicles)::bigint, false);
  end if;
end $$;

-- ตาราง users เดิมจะเลิกใช้ จึงถอด foreign key ที่ชี้ไปหา
do $$
declare r record;
begin
  if to_regclass('public.users') is null then return; end if;
  for r in select conrelid::regclass as tbl, conname from pg_constraint
           where contype = 'f' and confrelid = 'public.users'::regclass loop
    execute format('alter table %s drop constraint %I', r.tbl, r.conname);
  end loop;
end $$;

-- ---------------------------------------------------------------------
-- 4) ประทับเจ้าของข้อมูลฝั่งเซิร์ฟเวอร์ — client ปลอมค่าไม่ได้
-- ---------------------------------------------------------------------
create or replace function private.stamp_owner()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is not null then new.created_by := auth.uid(); end if;
  return new;
end $$;

create or replace function private.stamp_owner_and_province()
returns trigger language plpgsql security definer set search_path = '' as $$
declare p public.profiles%rowtype;
begin
  if auth.uid() is null then return new; end if;
  new.created_by := auth.uid();
  select * into p from public.profiles where user_id = auth.uid();
  if p.role = 'DRIVER' then
    new.province_group := p.province_group;
    new.driver_name := p.name;
  end if;
  return new;
end $$;

drop trigger if exists stamp_owner on public.location_history;
create trigger stamp_owner before insert on public.location_history
  for each row execute function private.stamp_owner_and_province();
drop trigger if exists stamp_owner on public.vehicle_usage_logs;
create trigger stamp_owner before insert on public.vehicle_usage_logs
  for each row execute function private.stamp_owner_and_province();
drop trigger if exists stamp_owner on public.routes_geofences;
create trigger stamp_owner before insert on public.routes_geofences
  for each row execute function private.stamp_owner();

revoke all on all functions in schema private from public, anon;
grant execute on function private.norm_province(text), private.my_role(), private.my_province()
  to authenticated, service_role;

drop policy if exists profiles_select on public.profiles;
create policy profiles_select on public.profiles for select to authenticated using (
  user_id = (select auth.uid())
  or (select private.my_role()) = 'ADMIN'
  or ((select private.my_role()) = 'MANAGER'
      and ((select private.my_province()) = '*'
           or private.norm_province(province_group) = (select private.my_province())))
);

commit;
