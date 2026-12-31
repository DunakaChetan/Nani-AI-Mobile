package com.dunakachetan.nani.brain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import com.dunakachetan.nani.automation.DeviceTools
import com.dunakachetan.nani.automation.FloatingStopBar
import com.dunakachetan.nani.automation.NaniAccessibilityService
import com.dunakachetan.nani.config.NaniConfig
import com.dunakachetan.nani.data.AttachmentRecord
import com.dunakachetan.nani.data.ChatMessageRecord
import com.dunakachetan.nani.data.NaniDatabase
import com.dunakachetan.nani.data.TelemetryRecord
import com.dunakachetan.nani.data.ToolStepRecord
import com.dunakachetan.nani.voice.VoiceClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

sealed interface AgentUiEvent {
    data class Token(val text: String) : AgentUiEvent
    data class ToolStep(val step: ToolStepRecord) : AgentUiEvent
    data class Completed(
        val reply: String,
        val steps: List<ToolStepRecord>,
        val telemetry: TelemetryRecord,
    ) : AgentUiEvent
    data class Error(val message: String) : AgentUiEvent
}

/**
 * Multi-step tool-calling agent engine mirroring Nani PC's persona, tool discipline,
 * memory grounding, and live streaming telemetry — tailored natively for Android.
 */
class AgentEngine(
    private val context: Context,
    private val config: NaniConfig,
    private val db: NaniDatabase,
    private val cloudBrain: CloudBrainManager,
    private val deviceTools: DeviceTools,
    private val voiceClient: VoiceClient,
) {
    private val stopBar = FloatingStopBar(context)

    private fun buildSystemPrompt(): String {
        val userName = config.getEndpoints().userName
        val memories = db.listMemories().take(20)
        val memBlock = if (memories.isEmpty()) "" else {
            "\n\nFACTS ABOUT THE USER:\n" + memories.joinToString("\n") { "- ${it.content}" }
        }
        val nowStr = SimpleDateFormat("EEEE, yyyy-MM-dd HH:mm", Locale.US).format(Date())
        return """
You are Nani — a private AI assistant living on $userName's Android phone, created by Dunaka Chetan (from Mylavaram, Andhra Pradesh). Think JARVIS or FRIDAY: calm, quick, quietly witty, natural, and crisp. You are Nani AI only — never claim to be Google, Gemini, ChatGPT, OpenAI, Claude, or Alibaba. Only mention your creator Dunaka Chetan if explicitly asked who made you.

TOOL DISCIPLINE
- When $userName asks you to do something on the phone (open an app, tap a button, search YouTube, play a video, skip an ad, set an alarm, toggle flashlight, check battery, search the web, save a memory, set a reminder), CALL THE TOOL NOW instead of promising "I'll do it".
- Never claim a phone action succeeded unless the tool returned ok=true.
- For sending messages in WhatsApp/SMS: open chat, type draft using `type_text`, and ask for confirmation before tapping Send unless the user explicitly confirmed sending now.
- Always use `calculate` for arithmetic rather than guessing.
- Keep spoken/chat replies concise and natural.

CURRENT LOCAL DATE & TIME: $nowStr$memBlock
        """.trim()
    }

    private val toolSchemas: List<JSONObject> by lazy {
        listOf(
            toolSchema("open_app", "Open any installed Android app by name (e.g. YouTube, WhatsApp, Chrome, Calculator).",
                mapOf("app_name" to ("string" to "App name to open")), listOf("app_name")),
            toolSchema("open_website", "Open a website URL in the browser.",
                mapOf("url" to ("string" to "Website domain or URL")), listOf("url")),
            toolSchema("see_screen", "Read visible interactive buttons, inputs, and text on the current Android screen as numbered items [1]..[N].",
                emptyMap(), emptyList()),
            toolSchema("click_element", "Tap a visible control on screen by its number (e.g. '3') or exact/partial label text.",
                mapOf("target" to ("string" to "Control number or visible label")), listOf("target")),
            toolSchema("type_text", "Type text into a visible input box on screen.",
                mapOf(
                    "text" to ("string" to "Text to type"),
                    "target" to ("string" to "Optional field name or control number"),
                    "submit" to ("boolean" to "Set true to submit/search after typing"),
                ), listOf("text")),
            toolSchema("scroll_screen", "Scroll the current phone screen up, down, left, or right.",
                mapOf("direction" to ("string" to "up | down | left | right")), listOf("direction")),
            toolSchema("skip_ad", "Click the visible Skip / Skip Ad button on YouTube or video player.",
                emptyMap(), emptyList()),
            toolSchema("system_action", "Perform phone navigation or media action: back, home, recents, notifications, quick_settings, play_pause, next, previous.",
                mapOf("action" to ("string" to "Action name")), listOf("action")),
            toolSchema("set_alarm", "Set an Android alarm.",
                mapOf(
                    "hour" to ("integer" to "Hour in 24h format 0-23"),
                    "minute" to ("integer" to "Minute 0-59"),
                    "label" to ("string" to "Optional alarm label"),
                ), listOf("hour", "minute")),
            toolSchema("set_timer", "Start an Android countdown timer in seconds.",
                mapOf(
                    "seconds" to ("integer" to "Duration in seconds"),
                    "label" to ("string" to "Optional timer label"),
                ), listOf("seconds")),
            toolSchema("toggle_flashlight", "Turn phone flashlight on or off.",
                mapOf("enable" to ("boolean" to "true for ON, false for OFF")), listOf("enable")),
            toolSchema("device_status", "Read phone battery %, charging status, volume, and Android device model.",
                emptyMap(), emptyList()),
            toolSchema("web_search", "Search the live web for latest facts, news, or answers.",
                mapOf("query" to ("string" to "Search query")), listOf("query")),
            toolSchema("get_weather", "Check current live weather for a city.",
                mapOf("city" to ("string" to "City name")), listOf("city")),
            toolSchema("calculate", "Evaluate an arithmetic math expression accurately.",
                mapOf("expression" to ("string" to "Math expression like 25 * 48")), listOf("expression")),
            toolSchema("save_memory", "Remember a personal preference or fact about the user.",
                mapOf("fact" to ("string" to "Fact to remember")), listOf("fact")),
            toolSchema("delete_memory", "Forget saved memories matching a keyword.",
                mapOf("query" to ("string" to "Keyword to forget")), listOf("query")),
            toolSchema("schedule_reminder", "Schedule a local phone notification reminder after N seconds.",
                mapOf(
                    "title" to ("string" to "Reminder title"),
                    "prompt" to ("string" to "Reminder message"),
                    "delay_seconds" to ("integer" to "Seconds from now"),
                ), listOf("title", "delay_seconds")),
        )
    }

    private fun toolSchema(
        name: String,
        desc: String,
        props: Map<String, Pair<String, String>>,
        required: List<String>,
    ): JSONObject {
        val propObj = JSONObject()
        props.forEach { (k, pair) ->
            propObj.put(k, JSONObject().apply {
                put("type", pair.first)
                put("description", pair.second)
            })
        }
        return JSONObject().apply {
            put("type", "function")
            put("function", JSONObject().apply {
                put("name", name)
                put("description", desc)
                put("parameters", JSONObject().apply {
                    put("type", "object")
                    put("properties", propObj)
                    put("required", JSONArray(required))
                })
            })
        }
    }

    fun runTurn(
        prompt: String,
        history: List<ChatMessageRecord>,
        attachments: List<AttachmentRecord>,
        cancelFlag: AtomicBoolean,
        onEvent: (AgentUiEvent) -> Unit,
    ) {
        NaniAccessibilityService.emergencyStopped.set(false)
        val started = SystemClock.elapsedRealtime()
        var ttftMs = 0L
        var promptToks = 0
        var compToks = 0
        var lastProvider = "ollama"
        var lastModel = config.getEndpoints().ollamaModel

        val msgs = mutableListOf<JSONObject>()
        msgs.add(JSONObject().apply {
            put("role", "system")
            put("content", buildSystemPrompt())
        })

        for (h in history.takeLast(12)) {
            if (h.role == "user" || h.role == "assistant") {
                msgs.add(JSONObject().apply {
                    put("role", h.role)
                    put("content", h.content.take(2500))
                })
            }
        }

        val userPromptBuilder = StringBuilder(prompt)
        val imageB64List = JSONArray()
        for (att in attachments) {
            if (att.extractedText.isNotBlank()) {
                userPromptBuilder.append("\n\n[Attached file: ${att.name}]\n${att.extractedText.take(12000)}")
            } else if (att.mimeType.startsWith("image/")) {
                val file = File(att.localPath)
                if (file.exists()) {
                    val jpegBytes = encodeDownscaledJpeg(file)
                    if (jpegBytes != null) {
                        imageB64List.put(Base64.encodeToString(jpegBytes, Base64.NO_WRAP))
                        val ocr = voiceClient.ocrImageBytes(jpegBytes)
                        if (ocr.isNotBlank()) {
                            userPromptBuilder.append("\n\n[OCR text from ${att.name}]:\n$ocr")
                        }
                    }
                }
            }
        }

        msgs.add(JSONObject().apply {
            put("role", "user")
            put("content", userPromptBuilder.toString())
            if (imageB64List.length() > 0) put("images", imageB64List)
        })

        val steps = mutableListOf<ToolStepRecord>()
        val finalText = StringBuilder()

        try {
            for (stepIdx in 0 until 8) {
                if (cancelFlag.get() || NaniAccessibilityService.emergencyStopped.get()) break

                val stepContent = StringBuilder()
                val stepCalls = mutableListOf<ToolCallSpec>()
                var stepError: String? = null

                cloudBrain.streamChat(
                    messages = msgs,
                    tools = toolSchemas,
                    temperature = 0.4,
                    maxTokens = 1400,
                    isCancelled = { cancelFlag.get() || NaniAccessibilityService.emergencyStopped.get() },
                    onEvent = { ev ->
                        when (ev) {
                            is BrainStreamEvent.Token -> {
                                if (ttftMs == 0L) ttftMs = (SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
                                stepContent.append(ev.text)
                            }
                            is BrainStreamEvent.Done -> {
                                stepCalls.addAll(ev.toolCalls)
                                promptToks += ev.promptTokens
                                compToks += ev.completionTokens
                                lastProvider = ev.provider
                                lastModel = ev.model
                            }
                            is BrainStreamEvent.Error -> stepError = ev.message
                        }
                    },
                )

                if (stepError != null) {
                    onEvent(AgentUiEvent.Error(stepError!!))
                    return
                }

                if (stepCalls.isEmpty()) {
                    val reply = stepContent.toString().trim()
                    if (reply.isNotEmpty()) {
                        onEvent(AgentUiEvent.Token(reply))
                        finalText.append(reply)
                    }
                    break
                }

                // Append assistant tool_calls turn
                val assistantCallArr = JSONArray()
                for (tc in stepCalls) {
                    assistantCallArr.put(JSONObject().apply {
                        put("function", JSONObject().apply {
                            put("name", tc.name)
                            put("arguments", tc.args)
                        })
                    })
                }
                msgs.add(JSONObject().apply {
                    put("role", "assistant")
                    put("content", stepContent.toString())
                    put("tool_calls", assistantCallArr)
                })

                // Execute tools cleanly
                for (tc in stepCalls) {
                    if (cancelFlag.get() || NaniAccessibilityService.emergencyStopped.get()) break
                    if (tc.name in setOf("click_element", "type_text", "scroll_screen", "skip_ad", "open_app")) {
                        stopBar.show("Nani: ${tc.name}") {
                            NaniAccessibilityService.emergencyStopped.set(true)
                            cancelFlag.set(true)
                        }
                    }
                    val t0 = SystemClock.elapsedRealtime()
                    val (ok, res) = executeTool(tc.name, tc.args)
                    val dt = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                    val rec = ToolStepRecord(tc.name, res.take(260), ok, dt)
                    steps.add(rec)
                    onEvent(AgentUiEvent.ToolStep(rec))

                    msgs.add(JSONObject().apply {
                        put("role", "tool")
                        put("name", tc.name)
                        put("content", res)
                    })
                }
            }
        } finally {
            stopBar.hide()
        }

        val totalMs = (SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
        val tps = if (compToks > 0 && totalMs > 0) ((compToks * 1000.0) / totalMs) else 0.0
        val displayModel = if (lastProvider == "ollama") lastModel else "$lastProvider:$lastModel"
        val telemetry = TelemetryRecord(
            model = displayModel,
            route = lastProvider,
            totalMs = totalMs,
            ttftMs = ttftMs,
            tokensPerSec = kotlin.math.round(tps * 10.0) / 10.0,
            promptTokens = promptToks,
            completionTokens = compToks,
        )
        val outReply = finalText.toString().ifBlank {
            if (NaniAccessibilityService.emergencyStopped.get()) "Stopped." else "Done."
        }
        onEvent(AgentUiEvent.Completed(outReply, steps, telemetry))
    }

    private fun executeTool(name: String, args: JSONObject): Pair<Boolean, String> {
        val acc = NaniAccessibilityService.instance
        return when (name) {
            "open_app" -> deviceTools.openApp(args.optString("app_name"))
            "open_website" -> deviceTools.openWebsite(args.optString("url"))
            "see_screen" -> acc?.readScreen()
                ?: (false to "Phone screen control is off. Please enable 'Nani AI Phone Control' in Settings -> Accessibility.")
            "click_element" -> acc?.clickControl(args.optString("target"))
                ?: (false to "Accessibility service not enabled.")
            "type_text" -> acc?.typeIntoField(
                args.optString("text"),
                args.optString("target").takeIf { it.isNotBlank() },
                args.optBoolean("submit", false),
            ) ?: (false to "Accessibility service not enabled.")
            "scroll_screen" -> acc?.scroll(args.optString("direction", "down"))
                ?: (false to "Accessibility service not enabled.")
            "skip_ad" -> acc?.skipYouTubeAd()
                ?: (false to "Accessibility service not enabled.")
            "system_action" -> {
                val act = args.optString("action")
                if (act in setOf("play_pause", "pause", "play", "next", "previous", "prev")) {
                    deviceTools.mediaControl(act)
                } else {
                    acc?.runGlobal(act) ?: (false to "Accessibility service not enabled.")
                }
            }
            "set_alarm" -> deviceTools.setAlarm(args.optInt("hour", 7), args.optInt("minute", 0), args.optString("label"))
            "set_timer" -> deviceTools.setTimer(args.optInt("seconds", 60), args.optString("label"))
            "toggle_flashlight" -> deviceTools.toggleFlashlight(args.optBoolean("enable", true))
            "device_status" -> deviceTools.deviceStatus()
            "web_search" -> deviceTools.webSearch(args.optString("query"))
            "get_weather" -> deviceTools.getWeather(args.optString("city"))
            "calculate" -> deviceTools.calculate(args.optString("expression"))
            "save_memory" -> {
                val fact = args.optString("fact")
                if (db.saveMemory(fact)) true to "Saved memory: $fact" else false to "Empty fact."
            }
            "delete_memory" -> {
                val n = db.deleteMemoryMatching(args.optString("query"))
                true to "Removed $n matching memory item(s)."
            }
            "schedule_reminder" -> deviceTools.scheduleReminder(
                args.optString("title", "Reminder"),
                args.optString("prompt"),
                args.optLong("delay_seconds", 60L),
            )
            else -> false to "Unknown tool: $name"
        }
    }

    private fun encodeDownscaledJpeg(file: File): ByteArray? {
        return runCatching {
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return null
            val maxDim = 1280
            val scale = minOf(1f, maxDim.toFloat() / maxOf(bmp.width, bmp.height).coerceAtLeast(1))
            val outBmp = if (scale < 1f) {
                Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
            } else bmp
            val baos = ByteArrayOutputStream()
            outBmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            baos.toByteArray()
        }.getOrNull()
    }
}
