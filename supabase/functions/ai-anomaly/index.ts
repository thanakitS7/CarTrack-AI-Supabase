// Edge Function: ai-anomaly
// ตรวจจับความผิดปกติอัตโนมัติ — ใช้กฎที่คำนวณได้ตรง ๆ (ไม่เรียก Gemini) เพื่อให้เร็ว ฟรี และเชื่อถือได้ 100%
// รันทุก 5 นาทีผ่าน pg_cron (ดู migration) หรือกดทดสอบเองจากเว็บได้เช่นกัน
//
// ตรวจ 3 อย่าง:
//   1) ขับเร็วเกินกำหนด (เทียบกับ max_allowed_speed ใน routes_geofences ถ้ามี ไม่งั้นใช้ 90 กม./ชม. เป็นค่าเริ่มต้น)
//   2) ขาดการติดต่อ (ไม่มีพิกัดใหม่ > 30 นาที ทั้งที่ทริปยังไม่จบ)
//   3) ออกนอกเขตที่กำหนด (วงกลม geofence ที่ตั้งไว้)
// กันแจ้งซ้ำ: เช็คก่อนว่ามี alert ประเภทเดียวกันของคันเดียวกันใน 10 นาทีล่าสุดหรือยัง

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import { corsHeaders, handlePreflight } from "../_shared/cors.ts";

function haversineMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6371000;
  const dLat = ((lat2 - lat1) * Math.PI) / 180;
  const dLon = ((lon2 - lon1) * Math.PI) / 180;
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos((lat1 * Math.PI) / 180) * Math.cos((lat2 * Math.PI) / 180) * Math.sin(dLon / 2) ** 2;
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

const DEFAULT_MAX_SPEED = 90;
const OFFLINE_THRESHOLD_MS = 30 * 60 * 1000;
const DEDUPE_WINDOW_MS = 10 * 60 * 1000;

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

    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    );

    const [{ data: recentLocations }, { data: routes }, { data: inProgressTrips }, { data: recentAlerts }] =
      await Promise.all([
        supabase
          .from("location_history")
          .select("vehicle_id, license_plate, latitude, longitude, speed_kmh, created_at")
          .order("created_at", { ascending: false })
          .limit(1000),
        supabase.from("routes_geofences").select("*").eq("is_active", true),
        supabase.from("vehicle_usage_logs").select("vehicle_id, license_plate, status").is("end_time", null),
        supabase
          .from("alerts")
          .select("vehicle_id, type, timestamp")
          .gte("timestamp", Date.now() - DEDUPE_WINDOW_MS),
      ]);

    // เหลือพิกัดล่าสุดต่อคันคันละ 1 แถว
    const latestByVehicle = new Map<string, any>();
    for (const row of recentLocations ?? []) {
      const key = String(row.vehicle_id);
      if (!latestByVehicle.has(key)) latestByVehicle.set(key, row);
    }

    const routesByVehicle = new Map<string, any[]>();
    for (const r of routes ?? []) {
      const key = String(r.vehicle_id);
      if (!routesByVehicle.has(key)) routesByVehicle.set(key, []);
      routesByVehicle.get(key)!.push(r);
    }

    const tripInProgressByVehicle = new Set((inProgressTrips ?? []).map((t) => String(t.vehicle_id)));

    const recentAlertKey = (vehicleId: string, type: string) => `${vehicleId}::${type}`;
    const recentAlertSet = new Set(
      (recentAlerts ?? []).map((a) => recentAlertKey(String(a.vehicle_id), String(a.type))),
    );

    const newAlerts: any[] = [];
    const now = Date.now();

    for (const [vehicleId, loc] of latestByVehicle.entries()) {
      const vehicleRoutes = routesByVehicle.get(vehicleId) ?? [];
      const speedLimit =
        vehicleRoutes.find((r) => r.max_allowed_speed)?.max_allowed_speed ?? DEFAULT_MAX_SPEED;

      // 1) Overspeed
      if ((loc.speed_kmh ?? 0) > speedLimit) {
        const key = recentAlertKey(vehicleId, "AI_OVERSPEED");
        if (!recentAlertSet.has(key)) {
          newAlerts.push({
            id: `AIAL${now}${Math.floor(Math.random() * 1000)}`,
            vehicle_id: vehicleId,
            type: "AI_OVERSPEED",
            title: `⚠️ AI ตรวจพบขับเร็วเกินกำหนด (${loc.license_plate || vehicleId})`,
            message: `ความเร็วล่าสุด ${loc.speed_kmh} กม./ชม. (เกินลิมิต ${speedLimit} กม./ชม.)`,
            latitude: loc.latitude,
            longitude: loc.longitude,
            timestamp: now,
            is_read: false,
          });
        }
      }

      // 2) Offline while trip in progress
      if (tripInProgressByVehicle.has(vehicleId)) {
        const lastUpdateMs = new Date(loc.created_at).getTime();
        if (now - lastUpdateMs > OFFLINE_THRESHOLD_MS) {
          const key = recentAlertKey(vehicleId, "AI_OFFLINE");
          if (!recentAlertSet.has(key)) {
            newAlerts.push({
              id: `AIAL${now}${Math.floor(Math.random() * 1000)}`,
              vehicle_id: vehicleId,
              type: "AI_OFFLINE",
              title: `📡 AI ตรวจพบรถขาดการติดต่อ (${loc.license_plate || vehicleId})`,
              message: `ไม่มีสัญญาณ GPS ใหม่มานานกว่า 30 นาที ขณะที่ทริปยังไม่จบ`,
              latitude: loc.latitude,
              longitude: loc.longitude,
              timestamp: now,
              is_read: false,
            });
          }
        }
      }

      // 3) Out of geofence (CIRCLE_ZONE only)
      for (const route of vehicleRoutes) {
        if (route.type !== "CIRCLE_ZONE") continue;
        const distM = haversineMeters(loc.latitude, loc.longitude, route.center_lat, route.center_lng);
        const allowed = (route.radius_meters ?? 0) + (route.tolerance_meters ?? 0);
        if (distM > allowed && allowed > 0) {
          const key = recentAlertKey(vehicleId, "AI_OUT_OF_ZONE");
          if (!recentAlertSet.has(key)) {
            newAlerts.push({
              id: `AIAL${now}${Math.floor(Math.random() * 1000)}`,
              vehicle_id: vehicleId,
              type: "AI_OUT_OF_ZONE",
              title: `🚧 AI ตรวจพบออกนอกเขตที่กำหนด (${loc.license_plate || vehicleId})`,
              message: `ออกนอกเขต "${route.name}" ไปแล้ว ${Math.round(distM - allowed)} เมตร`,
              latitude: loc.latitude,
              longitude: loc.longitude,
              timestamp: now,
              is_read: false,
            });
          }
        }
      }
    }

    if (newAlerts.length > 0) {
      const { error } = await supabase.from("alerts").insert(newAlerts);
      if (error) throw error;
    }

    return new Response(JSON.stringify({ created: newAlerts.length }), {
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
