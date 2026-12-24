// Edge Function: manage-users — จุดเดียวที่สร้าง/แก้/ลบบัญชีได้
//   register (ไม่ต้องล็อกอิน) : สมัครเป็น DRIVER สถานะ PENDING เท่านั้น ใช้งานไม่ได้จนแอดมินอนุมัติ
//   create / update / delete  : เฉพาะ ADMIN
import { handlePreflight } from "../_shared/cors.ts";
import { getCaller, json, LOGIN_DOMAIN, serviceClient } from "../_shared/auth.ts";

const ROLES = ["ADMIN", "MANAGER", "DISPATCHER", "STAFF", "DRIVER"];
const STATUSES = ["ACTIVE", "PENDING", "DISABLED"];
const MIN_PASSWORD = 8;
const MAX_PENDING = 50; // กันคนนอกยิงสมัครถล่มระบบ

class BadRequest extends Error {}

const text = (v: unknown, max = 100) => String(v ?? "").trim().slice(0, max);

function parseUsername(v: unknown): string {
  const u = text(v).toLowerCase();
  if (!/^[a-z0-9._-]{3,40}$/.test(u)) {
    throw new BadRequest("Username ต้องยาว 3-40 ตัว ใช้ได้เฉพาะ a-z 0-9 . _ -");
  }
  return u;
}

function parsePassword(v: unknown): string {
  const p = String(v ?? "");
  if (p.length < MIN_PASSWORD) throw new BadRequest(`รหัสผ่านต้องยาวอย่างน้อย ${MIN_PASSWORD} ตัว`);
  if (new TextEncoder().encode(p).length > 72) throw new BadRequest("รหัสผ่านยาวเกินไป");
  return p;
}

function profileFields(b: any) {
  const name = text(b.name);
  if (!name) throw new BadRequest("กรุณาระบุชื่อ");
  return {
    name,
    phone: text(b.phone, 30),
    office_name: text(b.office_name),
    postal_code: text(b.postal_code, 10),
    province_group: text(b.province_group),
  };
}

function oneOf(v: unknown, allowed: string[], label: string): string {
  const s = text(v).toUpperCase();
  if (!allowed.includes(s)) throw new BadRequest(`${label} ไม่ถูกต้อง`);
  return s;
}

async function createAccount(admin: any, b: any, role: string, status: string) {
  const username = parseUsername(b.username);
  const password = parsePassword(b.password);
  const fields = profileFields(b);

  const { data: taken } = await admin.from("profiles").select("id").eq("username", username).maybeSingle();
  if (taken) throw new BadRequest("Username นี้ถูกใช้แล้ว");

  const { data, error } = await admin.auth.admin.createUser({
    email: `${username}@${LOGIN_DOMAIN}`,
    password,
    email_confirm: true,
  });
  if (error) throw new BadRequest(`สร้างบัญชีไม่สำเร็จ: ${error.message}`);

  const profile = {
    user_id: data.user.id,
    id: `USR-${crypto.randomUUID().slice(0, 8)}`,
    username, role, status, ...fields,
  };
  const { error: pErr } = await admin.from("profiles").insert(profile);
  if (pErr) {
    await admin.auth.admin.deleteUser(data.user.id); // ไม่ทิ้งบัญชีค้างครึ่งทาง
    throw pErr;
  }
  return profile;
}

Deno.serve(async (req: Request) => {
  const preflight = handlePreflight(req);
  if (preflight) return preflight;

  try {
    const b = await req.json().catch(() => ({}));
    const admin = serviceClient();

    if (b.action === "register") {
      const { count, error } = await admin.from("profiles")
        .select("id", { count: "exact", head: true }).eq("status", "PENDING");
      if (error) throw error;
      if ((count ?? 0) >= MAX_PENDING) {
        return json({ error: "มีคำขอรออนุมัติจำนวนมาก กรุณาติดต่อแอดมิน" }, 429);
      }
      await createAccount(admin, b, "DRIVER", "PENDING"); // ไม่รับ role จากผู้สมัคร
      return json({ ok: true, status: "PENDING" });
    }

    const caller = await getCaller(req);
    if (!caller) return json({ error: "กรุณาเข้าสู่ระบบใหม่" }, 401);
    if (caller.profile.role !== "ADMIN") return json({ error: "เฉพาะ ADMIN เท่านั้น" }, 403);

    if (b.action === "create") {
      const user = await createAccount(admin, b, oneOf(b.role, ROLES, "สิทธิ์"), "ACTIVE");
      return json({ ok: true, user });
    }

    if (b.action === "update" || b.action === "delete") {
      const { data: target } = await admin.from("profiles").select("*").eq("id", text(b.id)).maybeSingle();
      if (!target) return json({ error: "ไม่พบบัญชีนี้" }, 404);
      const isSelf = target.user_id === caller.profile.user_id;

      if (b.action === "delete") {
        if (isSelf) throw new BadRequest("ลบบัญชีของตัวเองไม่ได้");
        const { error } = await admin.auth.admin.deleteUser(target.user_id); // profiles ลบตาม (cascade)
        if (error) throw error;
        return json({ ok: true });
      }

      // แก้เฉพาะช่องที่ส่งมา
      const patch: Record<string, unknown> = { updated_at: new Date().toISOString() };
      const merged = profileFields({ ...target, ...b });
      for (const k of Object.keys(merged)) if (k in b) patch[k] = (merged as any)[k];
      if ("role" in b) patch.role = oneOf(b.role, ROLES, "สิทธิ์");
      if ("status" in b) patch.status = oneOf(b.status, STATUSES, "สถานะ");
      if (isSelf && ((patch.role ?? "ADMIN") !== "ADMIN" || (patch.status ?? "ACTIVE") !== "ACTIVE")) {
        throw new BadRequest("ลดสิทธิ์หรือปิดบัญชีของตัวเองไม่ได้");
      }
      if (b.password) {
        const { error } = await admin.auth.admin.updateUserById(target.user_id, { password: parsePassword(b.password) });
        if (error) throw new BadRequest(`เปลี่ยนรหัสผ่านไม่สำเร็จ: ${error.message}`);
      }
      const { error } = await admin.from("profiles").update(patch).eq("user_id", target.user_id);
      if (error) throw error;
      return json({ ok: true });
    }

    return json({ error: "ไม่รู้จักคำสั่งนี้" }, 400);
  } catch (err) {
    if (err instanceof BadRequest) return json({ error: err.message }, 400);
    console.error(err);
    return json({ error: "เกิดข้อผิดพลาดในระบบ" }, 500);
  }
});
