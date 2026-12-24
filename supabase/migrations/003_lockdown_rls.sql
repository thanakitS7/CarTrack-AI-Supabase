-- =====================================================================
-- ขั้นที่ 2/3 — ปิดสิทธิ์สาธารณะ (จุดสับสวิตช์)
-- *** หลังรันไฟล์นี้ เว็บและแอปเวอร์ชันเดิมจะใช้งานไม่ได้ทันที ***
-- ต้องทำก่อน: รัน 002, ย้ายบัญชีด้วย scripts/migrate-users.mjs, deploy manage-users
--
-- สรุปสิทธิ์
--   ADMIN / DISPATCHER : เห็นข้อมูลทุกจังหวัด (ADMIN แก้ไขรถได้ทุกคัน)
--   MANAGER            : เห็นและแก้ไขเฉพาะกลุ่มจังหวัดตัวเอง
--   STAFF              : ดูอย่างเดียว เฉพาะกลุ่มจังหวัดตัวเอง
--   DRIVER             : เห็นรายชื่อรถ และข้อมูลที่ตัวเองส่งเท่านั้น
--   ไม่ล็อกอิน / PENDING / DISABLED : ไม่เห็นอะไรเลย
-- =====================================================================
begin;

-- กันล็อกตัวเองออก: ต้องมีแอดมินในระบบใหม่ก่อน
do $$
begin
  if not exists (select 1 from public.profiles where role = 'ADMIN' and status = 'ACTIVE') then
    raise exception 'ยังไม่มีบัญชี ADMIN ใน profiles — รัน scripts/migrate-users.mjs ก่อน';
  end if;
end $$;

-- ---------------------------------------------------------------------
-- 1) ล้าง policy เดิม (รวมที่สร้างเองผ่าน Dashboard) และถอนสิทธิ์ทั้งหมด
-- ---------------------------------------------------------------------
do $$
declare r record;
begin
  for r in select tablename, policyname from pg_policies
           where schemaname = 'public'
             and tablename in ('users','vehicles','location_history','vehicle_usage_logs',
                               'alerts','ai_daily_reports','routes_geofences') loop
    execute format('drop policy %I on public.%I', r.policyname, r.tablename);
  end loop;
  -- ทุกตารางใน public ต้องเปิด RLS รวมถึงตารางที่ไม่รู้จัก
  for r in select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
           where n.nspname = 'public' and c.relkind in ('r','p') and not c.relrowsecurity loop
    execute format('alter table public.%I enable row level security', r.relname);
  end loop;
end $$;

revoke all on all tables    in schema public from anon, authenticated;
revoke all on all sequences in schema public from anon, authenticated;
alter default privileges in schema public revoke all on tables    from anon, authenticated;
alter default privileges in schema public revoke all on sequences from anon, authenticated;

grant select on public.profiles to authenticated;
grant select, insert, update, delete on public.vehicles to authenticated;
grant select, insert on public.location_history, public.vehicle_usage_logs to authenticated;
grant select, insert, update, delete on public.routes_geofences to authenticated;
grant select on public.alerts, public.ai_daily_reports to authenticated;
grant update (is_read) on public.alerts to authenticated;      -- แก้ได้แค่ "อ่านแล้ว"
grant usage on all sequences in schema public to authenticated;
-- public.users: ไม่ให้สิทธิ์ใครเลย (เหลือเฉพาะ service_role)

-- ---------------------------------------------------------------------
-- 2) ฟังก์ชันรวมเงื่อนไขที่ใช้ซ้ำ
-- ---------------------------------------------------------------------
-- รถคันนี้อยู่ในกลุ่มจังหวัดที่ฉันดูแลหรือไม่
create or replace function private.vehicle_in_my_province(vid text)
returns boolean language sql stable security definer set search_path = '' as $$
  select private.my_province() = '*' or exists (
    select 1 from public.vehicles v
    where v.id::text = vid and private.norm_province(v.province_group) = private.my_province())
$$;

-- ฉัน (คนขับ) เคยส่งพิกัดของรถคันนี้ใน 24 ชม. ล่าสุดหรือไม่
create or replace function private.i_drove_recently(vid text)
returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.location_history l
                 where l.created_by = auth.uid() and l.vehicle_id::text = vid
                   and l.created_at > now() - interval '24 hours')
$$;
revoke all on function private.vehicle_in_my_province(text), private.i_drove_recently(text) from public, anon;
grant execute on function private.vehicle_in_my_province(text), private.i_drove_recently(text) to authenticated, service_role;

-- ---------------------------------------------------------------------
-- 3) policy ใหม่
-- ---------------------------------------------------------------------
-- vehicles
create policy vehicles_select on public.vehicles for select to authenticated
  using ((select private.my_role()) is not null);
create policy vehicles_insert on public.vehicles for insert to authenticated with check (
  (select private.my_role()) = 'ADMIN'
  or ((select private.my_role()) = 'MANAGER' and ((select private.my_province()) = '*'
      or private.norm_province(province_group) = (select private.my_province()))));
create policy vehicles_update on public.vehicles for update to authenticated
  using (
    (select private.my_role()) = 'ADMIN'
    or ((select private.my_role()) = 'MANAGER' and ((select private.my_province()) = '*'
        or private.norm_province(province_group) = (select private.my_province()))))
  with check (
    (select private.my_role()) = 'ADMIN'
    or ((select private.my_role()) = 'MANAGER' and ((select private.my_province()) = '*'
        or private.norm_province(province_group) = (select private.my_province()))));
create policy vehicles_delete on public.vehicles for delete to authenticated using (
  (select private.my_role()) = 'ADMIN'
  or ((select private.my_role()) = 'MANAGER' and ((select private.my_province()) = '*'
      or private.norm_province(province_group) = (select private.my_province()))));

-- location_history / vehicle_usage_logs: เพิ่มได้ แก้และลบไม่ได้
create policy location_select on public.location_history for select to authenticated using (
  (select private.my_role()) in ('ADMIN','DISPATCHER')
  or ((select private.my_role()) in ('MANAGER','STAFF') and ((select private.my_province()) = '*'
      or private.norm_province(province_group) = (select private.my_province())))
  or ((select private.my_role()) is not null and created_by = (select auth.uid())));
create policy location_insert on public.location_history for insert to authenticated
  with check ((select private.my_role()) is not null and created_by = (select auth.uid()));

create policy usage_select on public.vehicle_usage_logs for select to authenticated using (
  (select private.my_role()) in ('ADMIN','DISPATCHER')
  or ((select private.my_role()) in ('MANAGER','STAFF') and ((select private.my_province()) = '*'
      or private.norm_province(province_group) = (select private.my_province())))
  or ((select private.my_role()) is not null and created_by = (select auth.uid())));
create policy usage_insert on public.vehicle_usage_logs for insert to authenticated
  with check ((select private.my_role()) is not null and created_by = (select auth.uid()));

-- alerts: สร้างได้เฉพาะ Edge Function (service_role)
create policy alerts_select on public.alerts for select to authenticated using (
  (select private.my_role()) in ('ADMIN','DISPATCHER')
  or ((select private.my_role()) in ('MANAGER','STAFF') and private.vehicle_in_my_province(vehicle_id::text))
  or ((select private.my_role()) = 'DRIVER' and private.i_drove_recently(vehicle_id::text)));
create policy alerts_mark_read on public.alerts for update to authenticated
  using ((select private.my_role()) in ('ADMIN','DISPATCHER')
         or ((select private.my_role()) = 'MANAGER' and private.vehicle_in_my_province(vehicle_id::text)))
  with check (true);

-- ai_daily_reports: เป็นสรุปทั้งองค์กร จึงให้เฉพาะ ADMIN / DISPATCHER
create policy reports_select on public.ai_daily_reports for select to authenticated
  using ((select private.my_role()) in ('ADMIN','DISPATCHER'));

-- routes_geofences
create policy routes_select on public.routes_geofences for select to authenticated using (
  (select private.my_role()) in ('ADMIN','DISPATCHER')
  or ((select private.my_role()) in ('MANAGER','STAFF') and private.vehicle_in_my_province(vehicle_id::text))
  or ((select private.my_role()) is not null and created_by = (select auth.uid())));
create policy routes_insert on public.routes_geofences for insert to authenticated
  with check ((select private.my_role()) is not null and created_by = (select auth.uid()));
create policy routes_update on public.routes_geofences for update to authenticated
  using ((select private.my_role()) in ('ADMIN','DISPATCHER')
         or ((select private.my_role()) is not null and created_by = (select auth.uid())))
  with check ((select private.my_role()) in ('ADMIN','DISPATCHER')
         or ((select private.my_role()) is not null and created_by = (select auth.uid())));
create policy routes_delete on public.routes_geofences for delete to authenticated
  using ((select private.my_role()) in ('ADMIN','DISPATCHER')
         or ((select private.my_role()) is not null and created_by = (select auth.uid())));

commit;

-- ตรวจผล: ต้องไม่มีแถวใดคืนมา (= ไม่มีตาราง/วิวใดที่คนไม่ล็อกอินเข้าถึงได้)
select table_name, privilege_type from information_schema.role_table_grants
where table_schema = 'public' and grantee = 'anon';
