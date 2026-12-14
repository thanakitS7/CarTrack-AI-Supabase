// Edge Function: ai-chat
// รับคำถามภาษาพูดเกี่ยวกับรถ/คนขับ/สถานะ แล้วตอบเป็นภาษาไทยธรรมชาติ โดยอิงข้อมูลจริงจาก Supabase
// เรียกจากเว็บ: POST { question: "รถทะเบียน กข-1234 อยู่ไหน" }
// ความปลอดภัย: ต้องแนบ header "apikey" ให้ตรงกับ anon key ของโปรเจกต์ (เหมือนการเรียก REST ปกติ)

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import { corsHeaders, handlePreflight } from "../_shared/cors.ts";
import { askGemini } from "../_shared/gemini.ts";

Deno.serve(async (req: Request) => {
  const preflight = handlePreflight(req);
  if (preflight) return preflight;

  try {
    // ตรวจสอบว่าเรียกมาจากฝั่งที่มี anon key ที่ถูกต้อง (กันคนอื่นยิงตรงมาป่วน Gemini quota)
    const callerKey = req.headers.get("apikey") ?? "";
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    if (!callerKey || callerKey !== anonKey) {
      return new Response(JSON.stringify({ error: "unauthorized" }), {
        status: 401,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const { question } = await req.json();
    if (!question || typeof question !== "string") {
      return new Response(JSON.stringify({ error: "กรุณาระบุคำถาม (question)" }), {
        status: 400,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    );

    // ดึงข้อมูลสดของรถทั้งหมด + ตำแหน่งล่าสุด + alert ที่ยังไม่อ่าน เพื่อให้ Gemini ใช้ตอบ
    const [{ data: vehicles }, { data: recentLocations }, { data: unreadAlerts }] = await Promise.all([
      supabase.from("vehicles").select("*").limit(200),
      supabase
        .from("location_history")
        .select("vehicle_id, license_plate, driver_name, office_name, latitude, longitude, speed_kmh, status, created_at")
        .order("created_at", { ascending: false })
        .limit(300),
      supabase.from("alerts").select("*").eq("is_read", false).order("timestamp", { ascending: false }).limit(50),
    ]);

    // ย่อให้เหลือตำแหน่งล่าสุด "1 แถวต่อคัน" เท่านั้น ก่อนส่งให้ Gemini (ประหยัด token)
    const latestByVehicle = new Map<string, any>();
    for (const row of recentLocations ?? []) {
      const key = String(row.vehicle_id);
      if (!latestByVehicle.has(key)) latestByVehicle.set(key, row);
    }

    const contextLines: string[] = [];
    contextLines.push(`เวลาปัจจุบัน (UTC): ${new Date().toISOString()}`);
    contextLines.push(`จำนวนรถทั้งหมดที่ลงทะเบียน: ${vehicles?.length ?? 0}`);
    contextLines.push("ข้อมูลตำแหน่งล่าสุดของแต่ละคัน:");
    for (const loc of latestByVehicle.values()) {
      contextLines.push(
        `- ทะเบียน ${loc.license_plate || loc.vehicle_id} | คนขับ: ${loc.driver_name || "-"} | ที่ทำการ: ${loc.office_name || "-"} | ความเร็ว: ${loc.speed_kmh ?? 0} กม./ชม. | สถานะ: ${loc.status || "-"} | พิกัด: ${loc.latitude}, ${loc.longitude} | อัปเดตล่าสุด: ${loc.created_at}`,
      );
    }
    contextLines.push(`แจ้งเตือนที่ยังไม่อ่าน (${unreadAlerts?.length ?? 0} รายการ):`);
    for (const a of (unreadAlerts ?? []).slice(0, 20)) {
      contextLines.push(`- [${a.type}] ${a.title}: ${a.message}`);
    }

    const systemInstruction =
      "คุณคือผู้ช่วย AI ของระบบติดตามยานพาหนะ CarTrack AI ตอบคำถามของเจ้าหน้าที่เป็นภาษาไทยที่กระชับ เป็นมิตร และตรงประเด็น " +
      "ใช้เฉพาะข้อมูลที่ให้มาด้านล่างเท่านั้นในการตอบ ห้ามเดาหรือแต่งข้อมูลที่ไม่มีในบริบท ถ้าหาคำตอบจากข้อมูลที่มีไม่ได้ ให้บอกตรง ๆ ว่าไม่พบข้อมูล " +
      "ถ้าผู้ใช้ถามเรื่องตำแหน่งหรือความเร็ว ให้ตอบเป็นตัวเลข/ชื่อสถานที่ที่ชัดเจนจากข้อมูล ไม่ต้องอธิบายยืดยาว";

    const userPrompt = `ข้อมูลระบบ ณ ขณะนี้:\n${contextLines.join("\n")}\n\nคำถามจากผู้ใช้: ${question}`;

    const answer = await askGemini(systemInstruction, userPrompt);

    return new Response(JSON.stringify({ answer }), {
      headers: { ...corsHeaders, "Content-Type": "application/json" },
    });
  } catch (err) {
    console.error(err);
    return new Response(JSON.stringify({ error: String(err?.message ?? err) }), {
      status: 500,
      headers: { ...corsHeaders, "Content-Type": "application/json" },
    });
  }
});
