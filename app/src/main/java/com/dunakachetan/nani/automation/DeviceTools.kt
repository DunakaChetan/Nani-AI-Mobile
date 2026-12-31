package com.dunakachetan.nani.automation

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.view.KeyEvent
import com.dunakachetan.nani.config.NaniConfig
import com.dunakachetan.nani.data.NaniDatabase
import com.dunakachetan.nani.data.ReminderReceiver
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Direct native Android OS tools (zero Accessibility needed for app launching,
 * alarms, flashlight, media keys, battery, weather, Tavily web search, math,
 * memories, and scheduled reminders).
 */
class DeviceTools(
    private val context: Context,
    private val config: NaniConfig,
    private val db: NaniDatabase,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val APP_ALIASES = mapOf(
        "yt" to "youtube",
        "wa" to "whatsapp",
        "insta" to "instagram",
        "calc" to "calculator",
        "cam" to "camera",
        "browser" to "chrome",
        "mail" to "gmail",
    )

    fun openApp(rawName: String): Pair<Boolean, String> {
        val q0 = rawName.trim().lowercase()
        if (q0.isEmpty()) return false to "Please specify an app name."
        val q = APP_ALIASES[q0] ?: q0

        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        val candidates = apps.map { ri ->
            val label = ri.loadLabel(pm).toString()
            val pkg = ri.activityInfo.packageName
            Triple(label, pkg, scoreMatch(q, label.lowercase(), pkg.lowercase()))
        }.filter { it.third > 0 }.sortedByDescending { it.third }

        val best = candidates.firstOrNull()
            ?: return false to "I couldn't find an installed app matching '$rawName'."

        val launch = pm.getLaunchIntentForPackage(best.second)
            ?: return false to "Found ${best.first}, but it cannot be launched directly."
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return true to "Opened ${best.first}"
    }

    private fun scoreMatch(query: String, label: String, pkg: String): Int {
        if (label == query) return 100
        if (label.startsWith(query)) return 80
        if (label.contains(query)) return 60
        if (pkg.contains(query)) return 40
        val tokens = query.split(Regex("\\s+")).filter { it.length >= 2 }
        if (tokens.isNotEmpty() && tokens.all { label.contains(it) }) return 50
        return 0
    }

    fun openWebsite(rawUrl: String): Pair<Boolean, String> {
        val url = rawUrl.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        return runCatching {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            true to "Opened $url"
        }.getOrElse { false to "Could not open URL: ${it.message}" }
    }

    fun setAlarm(hour: Int, minute: Int, label: String): Pair<Boolean, String> {
        return runCatching {
            val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(i)
            true to String.format("Alarm set for %02d:%02d.", hour, minute)
        }.getOrElse { false to "Clock app did not allow setting the alarm automatically." }
    }

    fun setTimer(seconds: Int, label: String): Pair<Boolean, String> {
        return runCatching {
            val i = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
                if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(i)
            true to "Timer set for $seconds seconds."
        }.getOrElse { false to "Could not start timer: ${it.message}" }
    }

    fun toggleFlashlight(enable: Boolean): Pair<Boolean, String> {
        return runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cid ->
                cm.getCameraCharacteristics(cid).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return false to "No flashlight hardware found."
            cm.setTorchMode(id, enable)
            true to if (enable) "Flashlight turned ON." else "Flashlight turned OFF."
        }.getOrElse { false to "Could not toggle flashlight: ${it.message}" }
    }

    fun mediaControl(command: String): Pair<Boolean, String> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val keyCode = when (command.lowercase()) {
            "play_pause", "pause", "play" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return false to "Unknown media command: $command"
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return true to "Sent media '$command'."
    }

    fun deviceStatus(): Pair<Boolean, String> {
        val bm = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bm?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val plugged = bm?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = plugged != 0
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val vol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val volPct = (vol * 100) / maxVol
        return true to "Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}), Battery: $pct% (${if (charging) "charging" else "on battery"}), Media volume: $volPct%."
    }

    fun webSearch(query: String): Pair<Boolean, String> {
        val tavilyKey = config.getEndpoints().tavilyApiKey
        if (tavilyKey.isNotEmpty()) {
            val payload = JSONObject().apply {
                put("api_key", tavilyKey)
                put("query", query)
                put("max_results", 5)
                put("include_answer", true)
            }
            val req = Request.Builder()
                .url("https://api.tavily.com/search")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        val answer = obj.optString("answer", "")
                        val results = obj.optJSONArray("results") ?: JSONArray()
                        val sb = StringBuilder()
                        if (answer.isNotBlank()) sb.append("Summary: ").append(answer).append("\n\n")
                        for (i in 0 until results.length()) {
                            val r = results.getJSONObject(i)
                            sb.append("- ").append(r.optString("title"))
                                .append(": ").append(r.optString("content").take(220))
                                .append(" (").append(r.optString("url")).append(")\n")
                        }
                        if (sb.isNotBlank()) return true to sb.toString().trim()
                    }
                }
            }
        }

        // DuckDuckGo Instant Answer fallback
        return runCatching {
            val q = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://api.duckduckgo.com/?q=$q&format=json&no_html=1")
                .build()
            http.newCall(req).execute().use { resp ->
                val obj = JSONObject(resp.body?.string().orEmpty())
                val abs = obj.optString("AbstractText", "")
                val related = obj.optJSONArray("RelatedTopics")
                val out = StringBuilder()
                if (abs.isNotBlank()) out.append(abs).append("\n")
                if (related != null) {
                    for (i in 0 until minOf(4, related.length())) {
                        val item = related.optJSONObject(i)
                        val txt = item?.optString("Text", "").orEmpty()
                        if (txt.isNotBlank()) out.append("- ").append(txt).append("\n")
                    }
                }
                val text = out.toString().trim()
                if (text.isNotEmpty()) true to text else false to "No live search snippet found for '$query'."
            }
        }.getOrElse { false to "Search failed: ${it.message}" }
    }

    fun getWeather(city: String): Pair<Boolean, String> {
        return runCatching {
            val q = URLEncoder.encode(city, "UTF-8")
            val geoReq = Request.Builder()
                .url("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1")
                .build()
            val (lat, lon, resolvedName) = http.newCall(geoReq).execute().use { resp ->
                val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results")
                    ?: return false to "Could not locate '$city'."
                if (results.length() == 0) return false to "Could not locate '$city'."
                val r = results.getJSONObject(0)
                Triple(r.getDouble("latitude"), r.getDouble("longitude"), "${r.optString("name")}, ${r.optString("country")}")
            }
            val wxReq = Request.Builder()
                .url("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code")
                .build()
            http.newCall(wxReq).execute().use { resp ->
                val cur = JSONObject(resp.body?.string().orEmpty()).getJSONObject("current")
                val temp = cur.getDouble("temperature_2m")
                val hum = cur.getInt("relative_humidity_2m")
                val wind = cur.getDouble("wind_speed_10m")
                true to "$resolvedName: ${temp}°C, humidity $hum%, wind $wind km/h."
            }
        }.getOrElse { false to "Weather check failed: ${it.message}" }
    }

    fun calculate(expr: String): Pair<Boolean, String> {
        return runCatching {
            val clean = expr.replace("×", "*").replace("÷", "/").replace(",", "").trim()
            val value = evalExpression(clean)
            val display = if (value % 1.0 == 0.0 && value in -1e15..1e15) value.toLong().toString() else value.toString()
            true to "$expr = $display"
        }.getOrElse { false to "Invalid math expression: '$expr'" }
    }

    private fun evalExpression(str: String): Double {
        return object : Any() {
            var pos = -1
            var ch = 0
            fun nextChar() { ch = if (++pos < str.length) str[pos].code else -1 }
            fun eat(charToEat: Int): Boolean {
                while (ch == ' '.code) nextChar()
                if (ch == charToEat) { nextChar(); return true }
                return false
            }
            fun parse(): Double {
                nextChar()
                val x = parseExpression()
                if (pos < str.length) throw IllegalArgumentException("Unexpected char")
                return x
            }
            fun parseExpression(): Double {
                var x = parseTerm()
                while (true) {
                    x = when {
                        eat('+'.code) -> x + parseTerm()
                        eat('-'.code) -> x - parseTerm()
                        else -> return x
                    }
                }
            }
            fun parseTerm(): Double {
                var x = parseFactor()
                while (true) {
                    x = when {
                        eat('*'.code) -> x * parseFactor()
                        eat('/'.code) -> x / parseFactor()
                        eat('%'.code) -> x % parseFactor()
                        else -> return x
                    }
                }
            }
            fun parseFactor(): Double {
                if (eat('+'.code)) return parseFactor()
                if (eat('-'.code)) return -parseFactor()
                var x: Double
                val startPos = pos
                if (eat('('.code)) {
                    x = parseExpression()
                    if (!eat(')'.code)) throw IllegalArgumentException("Missing ')'")
                } else if (ch in '0'.code..'9'.code || ch == '.'.code) {
                    while (ch in '0'.code..'9'.code || ch == '.'.code) nextChar()
                    x = str.substring(startPos, pos).toDouble()
                } else {
                    throw IllegalArgumentException("Unexpected token")
                }
                return x
            }
        }.parse()
    }

    fun scheduleReminder(title: String, prompt: String, delaySeconds: Long): Pair<Boolean, String> {
        val triggerAt = System.currentTimeMillis() + (delaySeconds.coerceAtLeast(5L) * 1000L)
        val rec = db.createSchedule(title, prompt, triggerAt)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("schedule_id", rec.id)
            putExtra("title", title)
            putExtra("prompt", prompt)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            rec.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
        return true to "Reminder scheduled: '$title' in ${delaySeconds}s."
    }
}
