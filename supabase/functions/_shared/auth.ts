// ตรวจตัวตนจาก access token ของผู้ใช้จริง (anon key เป็นค่าสาธารณะ ใช้ยืนยันตัวตนไม่ได้)
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import { corsHeaders } from "./cors.ts";

// Supabase Auth ต้องใช้อีเมล จึงแปลง username เป็นอีเมลภายใน (ไม่มีการส่งเมลจริง)
// ต้องตรงกับค่าใน index.html, SupabaseAuth.kt และ scripts/migrate-users.mjs
export const LOGIN_DOMAIN = "users.thanakits7.github.io";

export function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

/** คีย์แบบใหม่ (JSON แยกตามชื่อ) ถ้าไม่มีค่อยใช้คีย์แบบเก่าที่ Supabase จะเลิกต้นปี 2027 */
function apiKey(newVar: string, legacyVar: string): string {
  try {
    const keys = JSON.parse(Deno.env.get(newVar) ?? "{}");
    const key = keys.default ?? Object.values(keys)[0];
    if (typeof key === "string" && key) return key;
  } catch { /* ใช้คีย์แบบเก่าแทน */ }
  return Deno.env.get(legacyVar)!;
}

export function serviceClient() {
  return createClient(Deno.env.get("SUPABASE_URL")!, apiKey("SUPABASE_SECRET_KEYS", "SUPABASE_SERVICE_ROLE_KEY"), {
    auth: { persistSession: false, autoRefreshToken: false },
  });
}

/** client ที่ทำงานในนามผู้ใช้ — RLS จำกัดข้อมูลตามสิทธิ์ของคนนั้น */
export function userClient(token: string) {
  return createClient(Deno.env.get("SUPABASE_URL")!, apiKey("SUPABASE_PUBLISHABLE_KEYS", "SUPABASE_ANON_KEY"), {
    global: { headers: { Authorization: `Bearer ${token}` } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
}

export async function getCaller(req: Request) {
  const token = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (!token) return null;
  const admin = serviceClient();
  const { data, error } = await admin.auth.getUser(token);
  if (error || !data?.user) return null;
  const { data: profile } = await admin
    .from("profiles").select("*").eq("user_id", data.user.id).maybeSingle();
  if (!profile || profile.status !== "ACTIVE") return null;
  return { token, profile };
}

export function isCron(req: Request): boolean {
  const secret = Deno.env.get("CRON_SECRET");
  return !!secret && req.headers.get("x-cron-secret") === secret;
}
