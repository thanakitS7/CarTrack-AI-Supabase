package com.example.util

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.data.UserEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * ล็อกอินผ่าน Supabase Auth และดูแล access token ให้ทุกคำสั่งที่คุยกับ Supabase
 * สิทธิ์จริงบังคับที่ฐานข้อมูล (RLS) — role ในเครื่องใช้แค่เลือกหน้าจอที่จะแสดง
 */
object SupabaseAuth {

    // ต้องตรงกับ LOGIN_DOMAIN ใน supabase/functions/_shared/auth.ts
    private const val LOGIN_DOMAIN = "users.thanakits7.github.io"
    private const val PREFS = "supabase_session" // ถูกกันไม่ให้สำรองข้อมูลใน backup_rules.xml
    private const val REFRESH_MARGIN_MS = 60_000L

    private const val BASE_URL = SupabaseSyncManager.DEFAULT_SUPABASE_URL
    private const val ANON_KEY = SupabaseSyncManager.DEFAULT_ANON_KEY
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private lateinit var prefs: SharedPreferences

    /** ข้อความที่แสดงให้ผู้ใช้อ่านได้โดยตรง */
    class AuthException(message: String) : Exception(message)

    @Synchronized
    fun init(context: Context) {
        if (!::prefs.isInitialized) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    /** รหัสบัญชีที่ล็อกอินอยู่ หรือว่างถ้ายังไม่ล็อกอิน */
    fun userId(): String = if (hasSession()) prefs.getString("user_id", "") ?: "" else ""

    fun hasSession(): Boolean = ::prefs.isInitialized && prefs.contains("refresh_token")

    /**
     * คืน access token ที่ยังใช้ได้ ต่ออายุให้เองเมื่อใกล้หมด (เรียกจาก background thread เท่านั้น)
     * Synchronized เพราะ refresh token ใช้ได้ครั้งเดียว ห้ามหลาย thread ต่ออายุพร้อมกัน
     */
    @Synchronized
    @Throws(IOException::class)
    fun accessToken(): String {
        if (!hasSession()) throw IOException("ยังไม่ได้เข้าสู่ระบบ")
        val token = prefs.getString("access_token", null)
        if (token != null && System.currentTimeMillis() < prefs.getLong("expires_at", 0L) - REFRESH_MARGIN_MS) {
            return token
        }

        val (code, body) = post(
            "/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", prefs.getString("refresh_token", ""))
        )
        if (code == 200) return saveSession(JSONObject(body))
        if (code in 400..403) {
            // เซิร์ฟเวอร์ยกเลิก session นี้แล้ว (เช่น แอดมินรีเซ็ตรหัส) ต้องล็อกอินใหม่
            clearSession()
            throw IOException("หมดเวลาเข้าสู่ระบบ กรุณาล็อกอินใหม่")
        }
        throw IOException("ต่ออายุการเข้าสู่ระบบไม่สำเร็จ (HTTP $code)")
    }

    suspend fun signIn(username: String, password: String): Result<UserEntity> = request {
        val email = "${username.trim().lowercase()}@$LOGIN_DOMAIN"
        val (code, body) = post(
            "/auth/v1/token?grant_type=password",
            JSONObject().put("email", email).put("password", password)
        )
        when (code) {
            200 -> saveSession(JSONObject(body))
            400 -> throw AuthException("ชื่อผู้ใช้หรือรหัสผ่านไม่ถูกต้อง")
            429 -> throw AuthException("ลองผิดหลายครั้งเกินไป กรุณารอสักครู่")
            else -> throw AuthException("ติดต่อระบบล็อกอินไม่ได้ (HTTP $code)")
        }
        try {
            loadMyProfile()
        } catch (e: Exception) {
            clearSession()
            throw e
        }
    }

    /** โหลดข้อมูลและสิทธิ์ล่าสุดของตัวเอง; โยน AuthException ถ้าบัญชีใช้งานไม่ได้ */
    suspend fun refreshProfile(): Result<UserEntity> = request { loadMyProfile() }

    suspend fun fetchProfiles(): Result<List<UserEntity>> = request {
        val rows = getProfiles("select=*&order=username")
        (0 until rows.length()).map { toUser(rows.getJSONObject(it)) }
    }

    /** สมัครสมาชิก: ได้บัญชี DRIVER สถานะรออนุมัติ ยังล็อกอินใช้งานไม่ได้จนแอดมินอนุมัติ */
    suspend fun register(
        username: String, password: String, name: String, phone: String,
        officeName: String, postalCode: String, provinceGroup: String
    ): Result<Unit> = request {
        manageUsers(
            JSONObject()
                .put("action", "register").put("username", username).put("password", password)
                .put("name", name).put("phone", phone).put("office_name", officeName)
                .put("postal_code", postalCode).put("province_group", provinceGroup),
            ANON_KEY
        )
    }

    /** คำสั่งจัดการบัญชีของแอดมิน (create / update / delete) เซิร์ฟเวอร์ตรวจสิทธิ์อีกชั้น */
    suspend fun adminManageUser(payload: JSONObject): Result<Unit> = request {
        manageUsers(payload, accessToken())
    }

    @Synchronized
    fun clearSession() {
        if (::prefs.isInitialized) prefs.edit().clear().apply()
    }

    // ------------------------------------------------------------------

    private suspend fun <T> request(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: AuthException) {
            Result.failure(e)
        } catch (e: Exception) {
            Log.w("SupabaseAuth", "request failed", e)
            Result.failure(IOException("เชื่อมต่อไม่ได้ กรุณาตรวจสอบอินเทอร์เน็ต", e))
        }
    }

    @Synchronized
    private fun saveSession(json: JSONObject): String {
        val token = json.getString("access_token")
        prefs.edit()
            .putString("access_token", token)
            .putString("refresh_token", json.getString("refresh_token"))
            .putLong("expires_at", System.currentTimeMillis() + json.getLong("expires_in") * 1000L)
            .putString("user_id", json.getJSONObject("user").getString("id"))
            .commit() // refresh token เก่าใช้ซ้ำไม่ได้ ต้องลงดิสก์ให้เสร็จก่อนใช้งานต่อ
        return token
    }

    private fun loadMyProfile(): UserEntity {
        val rows = getProfiles("select=*&user_id=eq.${prefs.getString("user_id", "")}")
        val profile = if (rows.length() > 0) rows.getJSONObject(0) else null
        when (profile?.optString("status")) {
            "ACTIVE" -> return toUser(profile)
            "PENDING" -> throw AuthException("บัญชีนี้รอแอดมินอนุมัติ")
            else -> throw AuthException("บัญชีนี้ถูกปิดใช้งาน กรุณาติดต่อแอดมิน")
        }
    }

    private fun getProfiles(query: String): JSONArray {
        val req = Request.Builder()
            .url("$BASE_URL/rest/v1/profiles?$query")
            .addHeader("apikey", ANON_KEY)
            .addHeader("Authorization", "Bearer ${accessToken()}")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $body")
            return JSONArray(body)
        }
    }

    private fun manageUsers(payload: JSONObject, bearer: String) {
        val (code, body) = post("/functions/v1/manage-users", payload, bearer)
        if (code == 200) return
        val message = try { JSONObject(body).optString("error") } catch (e: Exception) { "" }
        throw AuthException(message.ifBlank { "ระบบจัดการผู้ใช้ไม่ตอบสนอง (HTTP $code)" })
    }

    private fun post(path: String, payload: JSONObject, bearer: String = ANON_KEY): Pair<Int, String> {
        val req = Request.Builder()
            .url(BASE_URL + path)
            .addHeader("apikey", ANON_KEY)
            .addHeader("Authorization", "Bearer $bearer")
            .post(payload.toString().toRequestBody(JSON_TYPE))
            .build()
        client.newCall(req).execute().use { resp -> return resp.code to (resp.body?.string() ?: "") }
    }

    private fun toUser(p: JSONObject) = UserEntity(
        id = p.getString("id"),
        name = p.getString("name"),
        username = p.getString("username"),
        role = p.getString("role"),
        phone = p.getString("phone"),
        officeName = p.getString("office_name"),
        postalCode = p.getString("postal_code"),
        provinceGroup = p.getString("province_group"),
        status = p.getString("status")
    )
}
