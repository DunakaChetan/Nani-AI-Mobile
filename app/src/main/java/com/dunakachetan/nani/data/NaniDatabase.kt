package com.dunakachetan.nani.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ChatSessionRecord(
    val id: Long,
    val title: String,
    val mode: String,
    val updatedAt: Long,
)

data class ToolStepRecord(
    val name: String,
    val detail: String,
    val ok: Boolean,
    val latencyMs: Long = 0L,
)

data class TelemetryRecord(
    val model: String = "",
    val route: String = "llm",
    val totalMs: Long = 0L,
    val ttftMs: Long = 0L,
    val tokensPerSec: Double = 0.0,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
)

data class AttachmentRecord(
    val id: String,
    val name: String,
    val mimeType: String,
    val localPath: String,
    val extractedText: String = "",
)

data class ChatMessageRecord(
    val id: Long,
    val sessionId: Long,
    val role: String,
    val content: String,
    val attachments: List<AttachmentRecord> = emptyList(),
    val steps: List<ToolStepRecord> = emptyList(),
    val telemetry: TelemetryRecord? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

data class MemoryRecord(
    val id: Long,
    val content: String,
    val createdAt: Long,
)

data class ScheduleRecord(
    val id: Long,
    val title: String,
    val prompt: String,
    val triggerAtMs: Long,
    val active: Boolean,
)

/**
 * Local SQLite database (`nani_ai.db`, WAL mode) + file uploads directory (`files/uploads/`)
 * mirroring Nani's PC `backend/data/` storage completely on the phone.
 */
class NaniDatabase(private val context: Context) :
    SQLiteOpenHelper(context, "nani_ai.db", null, 1) {

    val uploadsDir: File by lazy {
        File(context.filesDir, "uploads").apply { mkdirs() }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                mode TEXT NOT NULL DEFAULT 'chat',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id INTEGER NOT NULL,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                attachments_json TEXT NOT NULL DEFAULT '[]',
                steps_json TEXT NOT NULL DEFAULT '[]',
                telemetry_json TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_messages_session ON messages(session_id, id)")
        db.execSQL(
            """
            CREATE TABLE memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                content TEXT NOT NULL UNIQUE,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE schedules (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                prompt TEXT NOT NULL,
                trigger_at_ms INTEGER NOT NULL,
                active INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // ---------------- Sessions ----------------

    fun listSessions(): List<ChatSessionRecord> {
        val out = mutableListOf<ChatSessionRecord>()
        readableDatabase.rawQuery(
            "SELECT id, title, mode, updated_at FROM sessions ORDER BY updated_at DESC, id DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ChatSessionRecord(
                        id = c.getLong(0),
                        title = c.getString(1),
                        mode = c.getString(2),
                        updatedAt = c.getLong(3),
                    )
                )
            }
        }
        return out
    }

    fun createSession(title: String = "New Chat", mode: String = "chat"): ChatSessionRecord {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("title", title)
            put("mode", mode)
            put("created_at", now)
            put("updated_at", now)
        }
        val id = writableDatabase.insertOrThrow("sessions", null, cv)
        return ChatSessionRecord(id = id, title = title, mode = mode, updatedAt = now)
    }

    fun renameSession(sessionId: Long, newTitle: String) {
        val cv = ContentValues().apply {
            put("title", newTitle.take(64))
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("sessions", cv, "id = ?", arrayOf(sessionId.toString()))
    }

    fun deleteSession(sessionId: Long) {
        writableDatabase.delete("messages", "session_id = ?", arrayOf(sessionId.toString()))
        writableDatabase.delete("sessions", "id = ?", arrayOf(sessionId.toString()))
    }

    // ---------------- Messages ----------------

    fun listMessages(sessionId: Long): List<ChatMessageRecord> {
        val out = mutableListOf<ChatMessageRecord>()
        readableDatabase.rawQuery(
            "SELECT id, session_id, role, content, attachments_json, steps_json, telemetry_json, created_at FROM messages WHERE session_id = ? ORDER BY id ASC",
            arrayOf(sessionId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ChatMessageRecord(
                        id = c.getLong(0),
                        sessionId = c.getLong(1),
                        role = c.getString(2),
                        content = c.getString(3),
                        attachments = decodeAttachments(c.getString(4)),
                        steps = decodeSteps(c.getString(5)),
                        telemetry = decodeTelemetry(c.getString(6)),
                        createdAt = c.getLong(7),
                    )
                )
            }
        }
        return out
    }

    fun addMessage(
        sessionId: Long,
        role: String,
        content: String,
        attachments: List<AttachmentRecord> = emptyList(),
        steps: List<ToolStepRecord> = emptyList(),
        telemetry: TelemetryRecord? = null,
    ): ChatMessageRecord {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("session_id", sessionId)
            put("role", role)
            put("content", content)
            put("attachments_json", encodeAttachments(attachments))
            put("steps_json", encodeSteps(steps))
            put("telemetry_json", encodeTelemetry(telemetry))
            put("created_at", now)
        }
        val id = writableDatabase.insertOrThrow("messages", null, cv)
        val scv = ContentValues().apply { put("updated_at", now) }
        writableDatabase.update("sessions", scv, "id = ?", arrayOf(sessionId.toString()))
        return ChatMessageRecord(id, sessionId, role, content, attachments, steps, telemetry, now)
    }

    // ---------------- Saved File Uploads ----------------

    fun saveUploadedUri(uri: Uri, displayName: String, mimeType: String): AttachmentRecord? {
        return try {
            val cleanName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val id = UUID.randomUUID().toString().take(8)
            val dest = File(uploadsDir, "${id}_$cleanName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            val extracted = if (mimeType.startsWith("text/") ||
                cleanName.endsWith(".txt") || cleanName.endsWith(".md") ||
                cleanName.endsWith(".json") || cleanName.endsWith(".csv") ||
                cleanName.endsWith(".py") || cleanName.endsWith(".kt")
            ) {
                dest.readText().take(24000)
            } else ""
            AttachmentRecord(
                id = id,
                name = displayName,
                mimeType = mimeType,
                localPath = dest.absolutePath,
                extractedText = extracted,
            )
        } catch (_: Throwable) {
            null
        }
    }

    // ---------------- Memories ----------------

    fun listMemories(): List<MemoryRecord> {
        val out = mutableListOf<MemoryRecord>()
        readableDatabase.rawQuery(
            "SELECT id, content, created_at FROM memories ORDER BY id DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(MemoryRecord(c.getLong(0), c.getString(1), c.getLong(2)))
            }
        }
        return out
    }

    fun saveMemory(fact: String): Boolean {
        val clean = fact.trim()
        if (clean.isEmpty()) return false
        val cv = ContentValues().apply {
            put("content", clean)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("memories", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        return true
    }

    fun deleteMemory(id: Long) {
        writableDatabase.delete("memories", "id = ?", arrayOf(id.toString()))
    }

    fun deleteMemoryMatching(query: String): Int {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 0
        val all = listMemories()
        var deleted = 0
        for (m in all) {
            if (m.content.lowercase().contains(q)) {
                deleteMemory(m.id)
                deleted++
            }
        }
        return deleted
    }

    // ---------------- Schedules ----------------

    fun listSchedules(): List<ScheduleRecord> {
        val out = mutableListOf<ScheduleRecord>()
        readableDatabase.rawQuery(
            "SELECT id, title, prompt, trigger_at_ms, active FROM schedules ORDER BY trigger_at_ms ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(ScheduleRecord(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4) == 1))
            }
        }
        return out
    }

    fun createSchedule(title: String, prompt: String, triggerAtMs: Long): ScheduleRecord {
        val cv = ContentValues().apply {
            put("title", title)
            put("prompt", prompt)
            put("trigger_at_ms", triggerAtMs)
            put("active", 1)
        }
        val id = writableDatabase.insertOrThrow("schedules", null, cv)
        return ScheduleRecord(id, title, prompt, triggerAtMs, true)
    }

    fun deactivateSchedule(id: Long) {
        val cv = ContentValues().apply { put("active", 0) }
        writableDatabase.update("schedules", cv, "id = ?", arrayOf(id.toString()))
    }

    fun deleteSchedule(id: Long) {
        writableDatabase.delete("schedules", "id = ?", arrayOf(id.toString()))
    }

    // ---------------- JSON Serialization Helpers ----------------

    private fun encodeAttachments(items: List<AttachmentRecord>): String {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("name", it.name)
                put("mimeType", it.mimeType)
                put("localPath", it.localPath)
                put("extractedText", it.extractedText)
            })
        }
        return arr.toString()
    }

    private fun decodeAttachments(raw: String): List<AttachmentRecord> {
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                AttachmentRecord(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    mimeType = o.optString("mimeType"),
                    localPath = o.optString("localPath"),
                    extractedText = o.optString("extractedText"),
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun encodeSteps(items: List<ToolStepRecord>): String {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().apply {
                put("name", it.name)
                put("detail", it.detail)
                put("ok", it.ok)
                put("latencyMs", it.latencyMs)
            })
        }
        return arr.toString()
    }

    private fun decodeSteps(raw: String): List<ToolStepRecord> {
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                ToolStepRecord(
                    name = o.optString("name"),
                    detail = o.optString("detail"),
                    ok = o.optBoolean("ok", true),
                    latencyMs = o.optLong("latencyMs", 0L),
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun encodeTelemetry(t: TelemetryRecord?): String {
        if (t == null) return ""
        return JSONObject().apply {
            put("model", t.model)
            put("route", t.route)
            put("totalMs", t.totalMs)
            put("ttftMs", t.ttftMs)
            put("tokensPerSec", t.tokensPerSec)
            put("promptTokens", t.promptTokens)
            put("completionTokens", t.completionTokens)
        }.toString()
    }

    private fun decodeTelemetry(raw: String): TelemetryRecord? {
        if (raw.isBlank()) return null
        return try {
            val o = JSONObject(raw)
            TelemetryRecord(
                model = o.optString("model"),
                route = o.optString("route", "llm"),
                totalMs = o.optLong("totalMs"),
                ttftMs = o.optLong("ttftMs"),
                tokensPerSec = o.optDouble("tokensPerSec", 0.0),
                promptTokens = o.optInt("promptTokens"),
                completionTokens = o.optInt("completionTokens"),
            )
        } catch (_: Throwable) {
            null
        }
    }
}
