-- =====================================================================
-- ขั้นที่ 3/3 — ลบรหัสผ่านแบบข้อความธรรมดาออกจากตาราง users เดิม
-- *** ย้อนกลับไม่ได้ *** รันหลังยืนยันแล้วว่าทุกคนล็อกอินระบบใหม่ได้
-- =====================================================================
begin;
alter table public.users alter column password drop not null;
alter table public.users alter column pincode  drop not null;
alter table public.users alter column password drop default;
alter table public.users alter column pincode  drop default;
update public.users set password = null, pincode = null;
commit;
