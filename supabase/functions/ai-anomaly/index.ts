// Edge Function: ai-anomaly
// ตรวจจับความผิดปกติอัตโนมัติ — ใช้กฎที่คำนวณได้ตรง ๆ (ไม่เรียก Gemini) เพื่อให้เร็ว ฟรี และเชื่อถือได้ 100%
// รันทุก 5 นาทีผ่าน pg_cron (ดู migration) หรือกดทดสอบเองจากเว็บได้เช่นกัน
//
// ตรวจ 3 อย่าง:
//   1) ขับเร็วเกินกำหนด (เทียบกับ max_allowed_speed ใน routes_geofences ถ้ามี ไม่งั้นใช้ 90 กม./ชม. เป็นค่าเริ่มต้น)
//   2) ขาดการติดต่อ (ไม่มีพิกัดใหม่ > 30 นาที ทั้งที่ทริปยังไม่จบ)
//   3) ออกนอกเขตที่กำหนด (วงกลม geofence ที่ตั้งไว้)
// กันแจ้งซ้ำ: เรื่องเดิมของคันเดิมจะเว้นระยะตาม DEDUPE_MS ก่อนแจ้งอีกครั้ง
// ต้องรัน migration 005 ก่อน (ใช้ fleet_snapshot)

import { corsHeaders, handlePreflight } from "../_shared/cors.ts";
import { getCaller, isCron, serviceClient } from "../_shared/auth.ts";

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
// พิกัดที่เก่ากว่านี้ไม่ใช่เหตุการณ์ปัจจุบัน ไม่ใช้ตัดสินความเร็วและเขต
const FRESH_MS = 10 * 60 * 1000;
// ทริปที่เงียบเกินหนึ่งวันถือว่าลืมกดจบ ไม่ต้องแจ้งต่อ
const TRIP_MAX_AGE_MS = 24 * 60 * 60 * 1000;
const DEDUPE_MS: Record<string, number> = {
  AI_OVERSPEED: 10 * 60 * 1000,
  AI_OUT_OF_ZONE: 60 * 60 * 1000,
  AI_OFFLINE: 6 * 60 * 60 * 1000,
};

Deno.serve(async (req: Request) => {
  const preflight = handlePreflight(req);
  if (preflight) return preflight;

  try {
    // เรียกได้จาก pg_cron (x-cron-secret) หรือผู้ใช้ที่เห็นข้อมูลทุกจังหวัดอยู่แล้ว
    const caller = isCron(req) ? null : await getCaller(req);
    if (!isCron(req) && !["ADMIN", "DISPATCHER"].includes(caller?.profile.role)) {
      return new Response(JSON.stringify({ error: "unauthorized" }), {
        status: 401,
        headers: { ...corsHeaders, "Content-Type": "application/json" },
      });
    }

    const supabase = serviceClient();

    const started = Date.now();
    const results = await Promise.all([
      // พิกัดล่าสุดของรถทุกคัน คันละ 1 แถว
      supabase.rpc("fleet_snapshot"),
      supabase.from("routes_geofences").select("*").eq("is_active", true),
      supabase
        .from("vehicle_usage_logs")
        .select("vehicle_id, status, created_at")
        .in("status", ["IN_PROGRESS", "COMPLETED"])
        .gte("created_at", new Date(started - TRIP_MAX_AGE_MS).toISOString())
        .order("created_at", { ascending: false })
        .limit(1000),
      supabase
        .from("alerts")
        .select("vehicle_id, type, timestamp")
        .in("type", Object.keys(DEDUPE_MS))
        .gte("timestamp", started - Math.max(...Object.values(DEDUPE_MS)))
        .order("timestamp", { ascending: false })
        .limit(1000),
      supabase.from("vehicles").select("id, license_plate"),
    ]);
    // อ่านไม่ได้แล้วทำต่อจะกลายเป็น "ไม่พบความผิดปกติ" ทั้งที่ไม่ได้ตรวจ
    const failed = results.find((r: any) => r.error);
    if (failed) throw failed.error;
    const [{ data: snapshot }, { data: routes }, { data: trips }, { data: recentAlerts }, { data: vehicles }] = results as any[];

    const plates = new Map<string, string>((vehicles ?? []).map((v: any) => [String(v.id), v.license_plate]));
    const latestByVehicle = new Map<string, any>(
      (snapshot ?? []).map((r: any) => [
        String(r.vehicle_id),
        { ...r, license_plate: plates.get(String(r.vehicle_id)), created_at: r.last_seen },
      ]),
    );

    const routesByVehicle = new Map<string, any[]>();
    for (const r of routes ?? []) {
      const key = String(r.vehicle_id);
      if (!routesByVehicle.has(key)) routesByVehicle.set(key, []);
      routesByVehicle.get(key)!.push(r);
    }

    // เรียงใหม่ไปเก่า แถวแรกของแต่ละคันบอกว่าทริปล่าสุดจบแล้วหรือยัง
    const lastTripStatus = new Map<string, string>();
    for (const t of trips ?? []) {
      const key = String(t.vehicle_id);
      if (!lastTripStatus.has(key)) lastTripStatus.set(key, t.status);
    }

    const recentAlertKey = (vehicleId: string, type: string) => `${vehicleId}::${type}`;
    const recentAlertSet = new Set(
      (recentAlerts ?? [])
        .filter((a: any) => Number(a.timestamp) >= started - DEDUPE_MS[a.type])
        .map((a: any) => recentAlertKey(String(a.vehicle_id), String(a.type))),
    );

    const newAlerts: any[] = [];
    const now = Date.now();

    for (const [vehicleId, loc] of latestByVehicle.entries()) {
      const vehicleRoutes = routesByVehicle.get(vehicleId) ?? [];
      const speedLimit =
        vehicleRoutes.find((r) => r.max_allowed_speed)?.max_allowed_speed ?? DEFAULT_MAX_SPEED;

      const lastUpdateMs = new Date(loc.created_at).getTime();
      const fresh = now - lastUpdateMs <= FRESH_MS;

      // 1) Overspeed
      if (fresh && (loc.speed_kmh ?? 0) > speedLimit) {
        const key = recentAlertKey(vehicleId, "AI_OVERSPEED");
        if (!recentAlertSet.has(key)) {
          newAlerts.push({
            id: `AIAL${now}${newAlerts.length}`,
            vehicle_id: vehicleId,
            type: "AI_OVERSPEED",
            title: `ขับเร็วเกินกำหนด (${loc.license_plate || vehicleId})`,
            message: `ความเร็วล่าสุด ${loc.speed_kmh} กม./ชม. (เกินลิมิต ${speedLimit} กม./ชม.)`,
            latitude: loc.latitude,
            longitude: loc.longitude,
            timestamp: now,
            is_read: false,
          });
        }
      }

      // 2) Offline while trip in progress
      if (lastTripStatus.get(vehicleId) === "IN_PROGRESS" && loc.status !== "COMPLETED") {
        if (now - lastUpdateMs > OFFLINE_THRESHOLD_MS) {
          const key = recentAlertKey(vehicleId, "AI_OFFLINE");
          if (!recentAlertSet.has(key)) {
            newAlerts.push({
              id: `AIAL${now}${newAlerts.length}`,
              vehicle_id: vehicleId,
              type: "AI_OFFLINE",
              title: `รถขาดการติดต่อ (${loc.license_plate || vehicleId})`,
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
      for (const route of fresh ? vehicleRoutes : []) {
        if (route.type !== "CIRCLE_ZONE") continue;
        const distM = haversineMeters(loc.latitude, loc.longitude, route.center_lat, route.center_lng);
        const allowed = (route.radius_meters ?? 0) + (route.tolerance_meters ?? 0);
        if (distM > allowed && allowed > 0) {
          const key = recentAlertKey(vehicleId, "AI_OUT_OF_ZONE");
          if (!recentAlertSet.has(key)) {
            newAlerts.push({
              id: `AIAL${now}${newAlerts.length}`,
              vehicle_id: vehicleId,
              type: "AI_OUT_OF_ZONE",
              title: `ออกนอกเขตที่กำหนด (${loc.license_plate || vehicleId})`,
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
