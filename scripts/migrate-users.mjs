// ย้ายผู้ใช้จากตาราง users เดิมเข้า Supabase Auth + profiles
//
// วิธีใช้ (PowerShell) — คีย์ service_role ห้ามใส่ในไฟล์ใดๆ หรือส่งให้ใคร
//   $env:SUPABASE_SERVICE_ROLE_KEY = Read-Host "service_role key"
//   node scripts/migrate-users.mjs           <- ดูรายการก่อน ยังไม่เขียนอะไร
//   node scripts/migrate-users.mjs --apply   <- สร้างบัญชีจริง
//
// ทุกคนได้รหัสผ่านใหม่แบบสุ่ม (รหัสเดิมเคยเปิดสาธารณะ จึงไม่นำมาใช้ต่อ)
// รหัสใหม่อยู่ใน new-passwords.csv — แจกแล้วลบไฟล์ทิ้ง ไฟล์นี้ถูกกันไม่ให้ขึ้น Git
// รันซ้ำได้: บัญชีที่ย้ายแล้วจะถูกข้าม
import { randomInt } from "node:crypto";
import { appendFileSync, existsSync, writeFileSync } from "node:fs";

const URL_ = process.env.SUPABASE_URL ?? "https://rhzglphlfzhautvwpnae.supabase.co";
const KEY = process.env.SUPABASE_SERVICE_ROLE_KEY?.trim();
const DOMAIN = "users.thanakits7.github.io"; // ต้องตรงกับ _shared/auth.ts
const OUT = "new-passwords.csv";
const ROLES = ["ADMIN", "MANAGER", "DISPATCHER", "STAFF", "DRIVER"];
const apply = process.argv.includes("--apply");

if (!KEY) {
  console.error("ยังไม่ได้ตั้ง SUPABASE_SERVICE_ROLE_KEY (ดูวิธีใช้ด้านบนของไฟล์)");
  process.exit(1);
}

async function call(path, method = "GET", body) {
  const res = await fetch(URL_ + path, {
    method,
    headers: { apikey: KEY, Authorization: `Bearer ${KEY}`, "Content-Type": "application/json" },
    body: body && JSON.stringify(body),
  });
  const txt = await res.text();
  if (!res.ok) throw new Error(`${method} ${path.split("?")[0]} -> HTTP ${res.status}: ${txt}`);
  return txt ? JSON.parse(txt) : null;
}

const ALPHABET = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789"; // ตัดตัวที่อ่านสับสน
const newPassword = () => Array.from({ length: 12 }, () => ALPHABET[randomInt(ALPHABET.length)]).join("");
const valid = (u) => /^[a-z0-9._-]{3,40}$/.test(u);
// กัน Excel ตีความเป็นสูตร
const csv = (v) => `"${String(v).replace(/^([=+\-@])/, "'$1").replace(/"/g, '""')}"`;

const legacy = await call("/rest/v1/users?select=id,username,name,role,officename,provincegroup,postal_code&order=id");
const existing = await call("/rest/v1/profiles?select=id,username");
const done = new Set(existing.map((p) => p.id));
const used = new Set(existing.map((p) => p.username));
let failed = 0;

for (const u of legacy) {
  if (done.has(u.id)) { console.log(`ข้าม   ${u.id} (ย้ายแล้ว)`); continue; }

  const username = [u.username, u.id]
    .map((x) => String(x ?? "").trim().toLowerCase())
    .find((x) => valid(x) && !used.has(x));
  if (!username) {
    console.log(`ไม่ได้   ${u.id}: username ซ้ำหรือมีอักขระที่ใช้ไม่ได้ — ให้แอดมินสร้างใหม่บนเว็บ`);
    failed++; continue;
  }
  used.add(username);

  const role = ROLES.includes(String(u.role).toUpperCase()) ? String(u.role).toUpperCase() : "DRIVER";
  if (!apply) { console.log(`จะสร้าง ${u.id} -> ${username} (${role}, ${u.provincegroup ?? "-"})`); continue; }

  const password = newPassword();
  let authId;
  try {
    const created = await call("/auth/v1/admin/users", "POST", {
      email: `${username}@${DOMAIN}`, password, email_confirm: true,
    });
    authId = created.id;
    await call("/rest/v1/profiles", "POST", {
      user_id: authId, id: u.id, username, role, status: "ACTIVE",
      name: u.name || username,
      office_name: u.officename ?? "", province_group: u.provincegroup ?? "", postal_code: u.postal_code ?? "",
    });
    if (!existsSync(OUT)) writeFileSync(OUT, "\uFEFFusername,name,role,password\n");
    appendFileSync(OUT, [username, u.name, role, password].map(csv).join(",") + "\n");
    console.log(`สำเร็จ  ${u.id} -> ${username} (${role})`);
  } catch (e) {
    failed++;
    if (authId) await call(`/auth/v1/admin/users/${authId}`, "DELETE").catch(() => {});
    console.log(`ผิดพลาด ${u.id}: ${e.message}`);
  }
}

if (!apply) console.log("\nนี่คือการดูตัวอย่าง ยังไม่มีการเขียนข้อมูล — ใส่ --apply เพื่อสร้างจริง");
else console.log(`\nเสร็จแล้ว รหัสผ่านใหม่อยู่ใน ${OUT} (มีปัญหา ${failed} บัญชี)`);
process.exitCode = failed ? 1 : 0;
