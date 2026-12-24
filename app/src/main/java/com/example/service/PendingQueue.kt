package com.example.service

import org.json.JSONObject
import java.io.File

/**
 * แถวที่ยังส่งขึ้น Supabase ไม่สำเร็จ เก็บเป็นไฟล์บรรทัดละแถว จึงไม่หายเมื่อเน็ตหลุดหรือแอปถูกปิด
 * แต่ละแถวจำว่าใครเป็นคนบันทึก และจะส่งในนามคนนั้นเท่านั้น
 */
class PendingQueue(private val file: File, private val maxRows: Int = 20_000) {

    class Entry(val uid: String, val table: String, val row: JSONObject) {
        fun toLine(): String = JSONObject().put("u", uid).put("t", table).put("r", row).toString()
    }

    private val entries = ArrayList<Entry>()

    init {
        if (file.exists()) {
            file.forEachLine { line ->
                // บรรทัดสุดท้ายอาจขาดถ้าเครื่องดับระหว่างเขียน
                try {
                    val o = JSONObject(line)
                    entries += Entry(o.getString("u"), o.getString("t"), o.getJSONObject("r"))
                } catch (e: Exception) { }
            }
        }
    }

    @Synchronized
    fun size(uid: String): Int = entries.count { it.uid == uid }

    @Synchronized
    fun add(entry: Entry) {
        entries += entry
        if (entries.size > maxRows) {
            // ตัดทีละก้อน ไม่ต้องเขียนไฟล์ใหม่ทุกจุด
            entries.subList(0, maxRows / 20).clear()
            rewrite()
        } else {
            file.appendText("\n" + entry.toLine())
        }
    }

    /** ชุดเก่าสุดของผู้ใช้คนนี้ที่ส่งพร้อมกันได้ */
    @Synchronized
    fun nextBatch(uid: String, limit: Int = 200): List<Entry> {
        val mine = entries.asSequence().filter { it.uid == uid }
        val first = mine.firstOrNull() ?: return emptyList()
        // Supabase รับหลายแถวพร้อมกันได้เมื่อทุกแถวมีคอลัมน์ชุดเดียวกัน
        val columns = first.row.keys().asSequence().toSet()
        return mine.takeWhile { it.table == first.table && it.row.keys().asSequence().toSet() == columns }
            .take(limit).toList()
    }

    @Synchronized
    fun remove(done: Collection<Entry>) {
        val set = done.toSet()
        if (entries.removeAll { it in set }) rewrite()
    }

    private fun rewrite() {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(entries.joinToString("\n") { it.toLine() })
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }
}
