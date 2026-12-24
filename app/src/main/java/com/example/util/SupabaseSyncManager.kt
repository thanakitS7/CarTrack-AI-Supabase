package com.example.util

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object SupabaseSyncManager {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        // ทุกคำสั่งในไฟล์นี้ทำงานในนามผู้ใช้ที่ล็อกอิน: แทน anon key ด้วย access token ที่ยังไม่หมดอายุ
        // ถ้ายังไม่ล็อกอิน accessToken() จะโยน IOException และคำสั่งนั้นจะไม่ถูกส่งออกไป
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer ${SupabaseAuth.accessToken()}")
                    .build()
            )
        }
        .build()

    const val DEFAULT_SUPABASE_URL = "https://rhzglphlfzhautvwpnae.supabase.co"
    const val DEFAULT_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InJoemdscGhsZnpoYXV0dndwbmFlIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODU4OTQzNDUsImV4cCI6MjEwMTQ3MDM0NX0.JMx8DvXgES0x9N7YmjW2n_7mgMYm_bgAkv39xb_Q2Jo"

    // เวลาอย่างเดียวชนกันได้เมื่อหลายเครื่องส่งพร้อมกัน จึงต่อท้ายด้วยเลขสุ่ม
    fun newRowId(prefix: String) = "$prefix${System.currentTimeMillis()}${(1000..9999).random()}"

    sealed class SendResult {
        object Ok : SendResult()
        /** ยังส่งไม่ได้ตอนนี้ (ไม่มีเน็ต เซิร์ฟเวอร์มีปัญหา หรือต้องล็อกอินใหม่) เก็บไว้ส่งใหม่ */
        class Retry(val message: String) : SendResult()
        /** ฐานข้อมูลไม่รับข้อมูลนี้ ส่งซ้ำก็ไม่ผ่าน */
        class Rejected(val message: String) : SendResult()
    }

    private val missingColumn = "Could not find the '([^']+)' column".toRegex()

    /** เพิ่มหลายแถวในคำสั่งเดียว ทุกแถวต้องมีคอลัมน์ชุดเดียวกัน */
    suspend fun sendRows(table: String, rows: List<JSONObject>): SendResult = withContext(Dispatchers.IO) {
        val payload = rows.map { JSONObject(it.toString()) }
        try {
            var last = ""
            repeat(8) {
                val request = Request.Builder()
                    .url("$DEFAULT_SUPABASE_URL/rest/v1/$table")
                    .addHeader("apikey", DEFAULT_ANON_KEY)
                    .addHeader("Prefer", "return=minimal")
                    .post(JSONArray(payload).toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                val (code, body) = client.newCall(request).execute().use { it.code to (it.body?.string() ?: "") }
                last = "HTTP $code"
                when {
                    code in 200..299 -> return@withContext SendResult.Ok
                    code == 401 -> return@withContext SendResult.Retry("กรุณาเข้าสู่ระบบใหม่")
                    code == 403 -> return@withContext SendResult.Rejected("ไม่มีสิทธิ์ส่งพิกัดของรถคันนี้")
                    code == 408 || code == 429 || code >= 500 -> return@withContext SendResult.Retry("ระบบไม่ตอบสนอง ($last)")
                    // รหัสแถวซ้ำ = แถวนี้ถึงระบบแล้วในรอบก่อน แต่แอปไม่ได้รับคำตอบ
                    code == 409 && payload.size == 1 -> return@withContext SendResult.Ok
                    code == 409 -> return@withContext SendResult.Rejected(last)
                }
                // ตารางจริงอาจไม่มีบางคอลัมน์ หรือจำกัดความยาวข้อความ
                val column = missingColumn.find(body)?.groupValues?.get(1)
                when {
                    column != null -> payload.forEach { it.remove(column) }
                    body.contains("22001") -> {
                        val limit = "varying\\((\\d+)\\)".toRegex().find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 20
                        payload.forEach { truncateStringFields(it, limit) }
                    }
                    body.contains("22P02") && payload[0].has("id") -> payload.forEach { it.remove("id") }
                    else -> {
                        Log.w("SupabaseSync", "$table: $last $body")
                        return@withContext SendResult.Rejected("ระบบไม่รับข้อมูล ($last)")
                    }
                }
            }
            SendResult.Rejected("ระบบไม่รับข้อมูล ($last)")
        } catch (e: java.io.IOException) {
            SendResult.Retry(if (SupabaseAuth.hasSession()) "ไม่มีอินเทอร์เน็ต" else "กรุณาเข้าสู่ระบบใหม่")
        }
    }

    private fun truncateStringFields(jsonObj: JSONObject, maxLength: Int = 20) {
        val keys = jsonObj.keys()
        val keysList = mutableListOf<String>()
        while (keys.hasNext()) {
            keysList.add(keys.next())
        }
        for (k in keysList) {
            val value = jsonObj.opt(k)
            if (value is String && value.length > maxLength) {
                jsonObj.put(k, value.take(maxLength))
            }
        }
    }

    /**
     * Fetch all vehicles from Supabase
     */
    suspend fun fetchVehiclesFromSupabase(
        baseUrl: String = DEFAULT_SUPABASE_URL,
        anonKey: String = DEFAULT_ANON_KEY
    ): Result<List<JSONObject>> = withContext(Dispatchers.IO) {
        val cleanedUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/rest/v1")

        try {
            val request = Request.Builder()
                .url("$cleanedUrl/rest/v1/vehicles?select=*")
                .addHeader("apikey", anonKey)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    val jsonArray = JSONArray(body)
                    val list = mutableListOf<JSONObject>()
                    for (i in 0 until jsonArray.length()) {
                        val row = jsonArray.getJSONObject(i)
                        // optString() คืนคำว่า "null" ให้ค่า null จึงตัดคีย์ทิ้งก่อน
                        row.keys().asSequence().toList().filter { row.isNull(it) }.forEach { row.remove(it) }
                        list.add(row)
                    }
                    Result.success(list)
                } else {
                    Result.failure(Exception("HTTP ${response.code}: $body"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** เพิ่มรถใหม่ (ADMIN/MANAGER) คืนรหัสรถที่ฐานข้อมูลออกให้ */
    suspend fun createVehicle(
        licensePlate: String, officeName: String, postalCode: String, provinceGroup: String
    ): Result<String> = writeVehicle(null, licensePlate, officeName, postalCode, provinceGroup)

    /** แก้ไขข้อมูลรถ (ADMIN/MANAGER) */
    suspend fun updateVehicle(
        vehicleId: String, licensePlate: String, officeName: String, postalCode: String, provinceGroup: String
    ): Result<String> = writeVehicle(vehicleId, licensePlate, officeName, postalCode, provinceGroup)

    private suspend fun writeVehicle(
        vehicleId: String?, licensePlate: String, officeName: String, postalCode: String, provinceGroup: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (vehicleId != null && vehicleId.toLongOrNull() == null) {
                return@withContext Result.failure(Exception("รถคันนี้มีอยู่ในเครื่องเท่านั้น"))
            }
            val body = JSONObject()
                .put("license_plate", licensePlate).put("workplace", officeName)
                .put("post_id", postalCode).put("province_group", provinceGroup)
                .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val builder = Request.Builder()
                .addHeader("apikey", DEFAULT_ANON_KEY)
                .addHeader("Prefer", "return=representation")
            if (vehicleId == null) builder.url("$DEFAULT_SUPABASE_URL/rest/v1/vehicles").post(body)
            else builder.url("$DEFAULT_SUPABASE_URL/rest/v1/vehicles?id=eq.$vehicleId").patch(body)

            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (resp.code == 401 || resp.code == 403) {
                    return@withContext Result.failure(Exception("ไม่มีสิทธิ์จัดการรถในกลุ่มจังหวัดนี้"))
                }
                if (!resp.isSuccessful) return@withContext Result.failure(Exception("HTTP ${resp.code}: $text"))
                val rows = JSONArray(text)
                // แก้ไขสำเร็จแต่ 0 แถว = RLS กันไว้
                if (rows.length() == 0) return@withContext Result.failure(Exception("ไม่มีสิทธิ์แก้ไขรถคันนี้"))
                Result.success(rows.getJSONObject(0).get("id").toString())
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** ลบรถออกจากระบบ (ADMIN/MANAGER) */
    suspend fun deleteVehicle(vehicleId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$DEFAULT_SUPABASE_URL/rest/v1/vehicles?id=eq.$vehicleId")
                .addHeader("apikey", DEFAULT_ANON_KEY)
                .addHeader("Prefer", "return=representation")
                .delete()
                .build()
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                when {
                    !resp.isSuccessful -> Result.failure(Exception("HTTP ${resp.code}"))
                    JSONArray(text).length() == 0 -> Result.failure(Exception("ไม่มีสิทธิ์ลบรถคันนี้"))
                    else -> Result.success(Unit)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Sync เส้นทาง/จุดหมายปลายทาง (geofence/route) ขึ้น Supabase ตาราง routes_geofences
     * จำเป็นสำหรับให้เว็บแดชบอร์ดคำนวณ ETA ได้ — ก่อนหน้านี้ข้อมูลนี้อยู่แค่ใน Room DB ในเครื่อง
     * ต้องรัน supabase/migrations/001_realtime_and_ai.sql ก่อน ไม่งั้นตารางนี้จะยังไม่มี (ฟังก์ชันจะ fail เงียบ ๆ)
     */
    suspend fun syncRouteGeofenceToSupabase(
        baseUrl: String = DEFAULT_SUPABASE_URL,
        anonKey: String = DEFAULT_ANON_KEY,
        id: String,
        vehicleId: String,
        name: String,
        type: String,
        centerLat: Double,
        centerLng: Double,
        radiusMeters: Double,
        maxAllowedSpeed: Int,
        toleranceMeters: Int,
        waypointsJson: String,
        isActive: Boolean,
        startLocationName: String,
        endLocationName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanedUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/rest/v1")
        try {
            // waypointsJson ในเครื่องเก็บเป็น "lat,lng;lat,lng" ต้องแปลงเป็น JSON array ก่อนส่งขึ้น Supabase
            val waypointsArray = JSONArray()
            waypointsJson.split(";").forEach { pair ->
                val parts = pair.split(",")
                if (parts.size == 2) {
                    val lat = parts[0].trim().toDoubleOrNull()
                    val lng = parts[1].trim().toDoubleOrNull()
                    if (lat != null && lng != null) {
                        waypointsArray.put(JSONArray().apply { put(lat); put(lng) })
                    }
                }
            }

            val payload = JSONObject().apply {
                put("id", id)
                put("vehicle_id", vehicleId)
                put("name", name)
                put("type", type)
                put("center_lat", centerLat)
                put("center_lng", centerLng)
                put("radius_meters", radiusMeters)
                put("max_allowed_speed", maxAllowedSpeed)
                put("tolerance_meters", toleranceMeters)
                put("waypoints_json", waypointsArray.toString())
                put("is_active", isActive)
                put("start_location_name", startLocationName)
                put("end_location_name", endLocationName)
            }

            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url("$cleanedUrl/rest/v1/routes_geofences")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "resolution=merge-duplicates,return=representation")
                .post(body)
                .build()

            client.newCall(request).execute().use { resp ->
                val respStr = resp.body?.string() ?: ""
                if (resp.isSuccessful) {
                    Result.success("Sync เส้นทางขึ้น Supabase สำเร็จ")
                } else {
                    Result.failure(Exception("HTTP ${resp.code}: $respStr"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * ดึงแจ้งเตือนที่ AI (Edge Function "ai-anomaly") ตรวจพบล่าสุดของรถคันนี้ ที่ยังไม่เคยเห็นมาก่อน
     * ใช้ poll เป็นระยะจากแอพ เพื่อแจ้งเตือนคนขับ/ผู้ดูแลแบบเกือบเรียลไทม์ โดยไม่ต้องเพิ่ม dependency WebSocket ใหม่
     */
    suspend fun fetchNewAiAlertsForVehicle(
        baseUrl: String = DEFAULT_SUPABASE_URL,
        anonKey: String = DEFAULT_ANON_KEY,
        vehicleId: String,
        sinceTimestampMs: Long
    ): Result<List<JSONObject>> = withContext(Dispatchers.IO) {
        val cleanedUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/rest/v1")
        try {
            val url = "$cleanedUrl/rest/v1/alerts?vehicle_id=eq.$vehicleId&type=like.AI_*&timestamp=gt.$sinceTimestampMs&order=timestamp.desc&limit=10"
            val request = Request.Builder()
                .url(url)
                .addHeader("apikey", anonKey)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    val jsonArray = JSONArray(body)
                    val list = mutableListOf<JSONObject>()
                    for (i in 0 until jsonArray.length()) list.add(jsonArray.getJSONObject(i))
                    Result.success(list)
                } else {
                    // ตาราง alerts เดิมมีอยู่แล้ว แต่ type=AI_* จะยังไม่มีแถวจนกว่าจะ deploy ai-anomaly function
                    Result.success(emptyList())
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
