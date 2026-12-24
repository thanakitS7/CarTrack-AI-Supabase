// Edge Function: ai-report
// สรุปรายงานประจำวัน/สัปดาห์ด้วย Gemini โดยอิงตัวเลขจริงที่คำนวณจาก Supabase (ไม่ใช่ Gemini เดาเลข)
// เรียกได้ 2 ทาง:
//   1) อัตโนมัติจาก pg_cron (ดู supabase/migrations/001_realtime_and_ai.sql) -> แนบ header x-cron-secret
//   2) กดปุ่ม "สร้างสรุปตอนนี้" จากหน้าเว็บ -> แนบ header apikey (anon key) แทน
// Body: { "report_type": "DAILY" | "WEEKLY" }

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import { corsHeaders, handlePreflight } from "../_shared/cors.ts";
import { askGemini } from "../_shared/gemini.ts";

function haversineKm(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6371;
  const dLat = ((lat2 - lat1) * Math.PI) / 180;
  const dLon = ((lon2 - lon1) * Math.PI) / 180;
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos((lat1 * Math.PI) / 180) * Math.cos((lat2 * Math.PI) / 180) * Math.sin(dLon / 2) ** 2;
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

Deno.serve(async (req: Request) => {
  const preflight = handlePreflight(req);
  if (preflight) return preflight;

  try {
    const cronSecretHeader = req.headers.get("x-cron-secret");
    const apikeyHeader = req.headers.get("apikey");
    const cronSecret = Deno.env.get("CRON_SECRET");
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY");

    const isCronAuthorized = !!cronSecret && cronSecretHeader === cronSecret;
    const isWebAuthorized = !!anonKey && apikeyHeader === anonKey;
    if (!isCronAuthorized && !isWebAuthorized) {
      return new Response(JSON.stringify({ error: "unauthorized" }), {
        status: 401,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const body = await req.json().catch(() => ({}));
    const reportType: "DAILY" | "WEEKLY" = body?.report_type === "WEEKLY" ? "WEEKLY" : "DAILY";

    const now = new Date();
    const periodEnd = now;
    const periodStart = new Date(now);
    if (reportType === "DAILY") {
      periodStart.setUTCHours(0, 0, 0, 0);
    } else {
      periodStart.setUTCDate(periodStart.getUTCDate() - 7);
    }

    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    );

    const [{ data: locRows }, { data: usageRows }, { data: alertRows }, { data: vehicles }] = await Promise.all([
      supabase
        .from("location_history")
        .select("vehicle_id, license_plate, latitude, longitude, speed_kmh, created_at")
        .gte("created_at", periodStart.toISOString())
        .lte("created_at", periodEnd.toISOString())
        .order("created_at", { ascending: true })
        .limit(20000),
      supabase
        .from("vehicle_usage_logs")
        .select("vehicle_id, license_plate, driver_name, status, start_time, end_time, max_speed_kmh")
        .gte("start_time", periodStart.toISOString())
        .lte("start_time", periodEnd.toISOString())
        .limit(5000),
      supabase
        .from("alerts")
        .select("vehicle_id, type, title")
        .gte("timestamp", periodStart.getTime())
        .lte("timestamp", periodEnd.getTime())
        .limit(5000),
      supabase.from("vehicles").select("id, license_plate"),
    ]);

    // คำนวณระยะทางจริงต่อคันจากจุดพิกัด (กรอง jitter > 50km เหมือนฝั่งเว็บ)
    const byVehicle = new Map<string, any[]>();
    for (const row of locRows ?? []) {
      const key = String(row.vehicle_id);
      if (!byVehicle.has(key)) byVehicle.set(key, []);
      byVehicle.get(key)!.push(row);
    }

    let totalDistanceKm = 0;
    const perVehicleDistance: Record<string, number> = {};
    for (const [vid, points] of byVehicle.entries()) {
      let dist = 0;
      for (let i = 1; i < points.length; i++) {
        const d = haversineKm(points[i - 1].latitude, points[i - 1].longitude, points[i].latitude, points[i].longitude);
        if (d < 50) dist += d;
      }
      perVehicleDistance[vid] = Math.round(dist * 10) / 10;
      totalDistanceKm += dist;
    }

    const overspeedAlerts = (alertRows ?? []).filter((a) => String(a.type).toUpperCase().includes("SPEED"));
    const completedTrips = (usageRows ?? []).filter((u) => String(u.status).toUpperCase().includes("COMPLETED"));
    const activeVehicleCount = byVehicle.size;
    const totalVehicleCount = vehicles?.length ?? 0;
    const offlineVehicleCount = Math.max(0, totalVehicleCount - activeVehicleCount);

    const topDistanceEntries = Object.entries(perVehicleDistance)
      .sort((a, b) => b[1] - a[1])
      .slice(0, 5);

    const stats = {
      period_start: periodStart.toISOString(),
      period_end: periodEnd.toISOString(),
      total_distance_km: Math.round(totalDistanceKm * 10) / 10,
      active_vehicle_count: activeVehicleCount,
      total_vehicle_count: totalVehicleCount,
      offline_vehicle_count: offlineVehicleCount,
      overspeed_alert_count: overspeedAlerts.length,
      completed_trip_count: completedTrips.length,
      top_distance_vehicles: topDistanceEntries.map(([vid, km]) => ({ vehicle_id: vid, distance_km: km })),
    };

    const systemInstruction =
      "คุณคือนักวิเคราะห์ของระบบ CarTrack AI เขียนสรุปรายงานการใช้งานยานพาหนะเป็นภาษาไทย อ่านง่าย กระชับ ใช้หัวข้อย่อย " +
      "ห้ามสร้างตัวเลขเอง ให้ใช้เฉพาะตัวเลขที่ให้มาเท่านั้น เน้นประเด็นที่ผู้บริหารควรรู้ (ความผิดปกติ, รถที่ใช้งานหนัก, รถที่ขาดการเชื่อมต่อ)";

    const userPrompt = `ช่วงเวลา: ${reportType === "DAILY" ? "รายวัน" : "รายสัปดาห์"} (${stats.period_start} ถึง ${stats.period_end})\nข้อมูลสถิติ (JSON):\n${JSON.stringify(stats, null, 2)}\n\nเขียนสรุปสั้น ๆ 4-6 บรรทัด พร้อมหัวข้อย่อยถ้าจำเป็น`;

    const summaryText = await askGemini(systemInstruction, userPrompt);

    const { data: inserted, error } = await supabase
      .from("ai_daily_reports")
      .insert({
        report_type: reportType,
        period_start: periodStart.toISOString(),
        period_end: periodEnd.toISOString(),
        summary_text: summaryText,
        stats,
      })
      .select()
      .single();

    if (error) throw error;

    return new Response(JSON.stringify({ report: inserted }), {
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
