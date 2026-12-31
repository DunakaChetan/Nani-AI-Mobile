package com.dunakachetan.nani.brain

import android.os.SystemClock
import com.dunakachetan.nani.BuildConfig
import com.dunakachetan.nani.config.NaniConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ProviderSpec(
    val id: String,
    val name: String,
    val envKey: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val models: List<String>,
    val protocol: String = "openai", // "openai" | "anthropic"
    val tier: String = "paid",       // "free_tier" | "mixed" | "paid" | "custom"
    val supportsVision: Boolean = false,
    val notes: String = "",
)

data class ProviderState(
    val spec: ProviderSpec,
    val hasKey: Boolean,
    val keyPreview: String,
    val model: String,
    val baseUrl: String,
    val enabled: Boolean,
    val cooldownSeconds: Int,
    val lastError: String,
)

data class FallbackChainItem(
    val position: Int,
    val id: String,
    val name: String,
    val model: String,
    val enabled: Boolean,
    val active: Boolean,
    val cooldownSeconds: Int,
    val supportsVision: Boolean,
    val lastError: String,
)

data class CloudBrainSnapshot(
    val cloudEnabled: Boolean,
    val localOnly: Boolean,
    val cloudActive: Boolean,
    val activeProvider: String,
    val ollamaUrl: String,
    val ollamaModel: String,
    val providers: List<ProviderState>,
    val fallbackChain: List<FallbackChainItem>,
)

data class ToolCallSpec(
    val name: String,
    val args: JSONObject,
)

sealed interface BrainStreamEvent {
    data class Token(val text: String) : BrainStreamEvent
    data class Done(
        val toolCalls: List<ToolCallSpec>,
        val promptTokens: Int,
        val completionTokens: Int,
        val provider: String,
        val model: String,
    ) : BrainStreamEvent
    data class Error(val message: String) : BrainStreamEvent
}

data class ProviderTestResult(
    val ok: Boolean,
    val latencyMs: Long = 0L,
    val message: String,
)

/**
 * Kotlin port of Nani's Cloud Brain Router:
 * - Supports all 11 cloud providers + Colab/Local Ollama final fallback
 * - Circular 429 rate-limit cooldown failover (#1 -> #2 -> #3 -> loopback -> Ollama)
 * - OpenAI SSE + Anthropic Messages SSE + Ollama NDJSON streaming & tool calling
 * - Persists masked/encrypted config & user drag-and-drop fallback order
 */
class CloudBrainManager(private val config: NaniConfig) {

    companion object {
        private val JSON_MT = "application/json; charset=utf-8".toMediaType()
        private const val STORE_KEY = "cloud_brain_state_json"

        val PROVIDERS: List<ProviderSpec> = listOf(
            ProviderSpec(
                id = "gemini",
                name = "Google Gemini",
                envKey = "GEMINI_API_KEY",
                defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
                defaultModel = "gemini-2.5-flash",
                models = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"),
                tier = "free_tier",
                supportsVision = true,
                notes = "Google AI Studio · Fast & strong tool calling, free tier available",
            ),
            ProviderSpec(
                id = "groq",
                name = "Groq",
                envKey = "GROQ_API_KEY",
                defaultBaseUrl = "https://api.groq.com/openai/v1",
                defaultModel = "llama-3.3-70b-versatile",
                models = listOf(
                    "llama-3.3-70b-versatile",
                    "llama-3.1-8b-instant",
                    "meta-llama/llama-4-scout-17b-16e-instruct",
                    "qwen/qwen3-32b",
                ),
                tier = "free_tier",
                supportsVision = true,
                notes = "Ultra-fast LPU inference · Free tier available",
            ),
            ProviderSpec(
                id = "nvidia",
                name = "NVIDIA NIM",
                envKey = "NVIDIA_API_KEY",
                defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
                defaultModel = "meta/llama-3.3-70b-instruct",
                models = listOf(
                    "meta/llama-3.3-70b-instruct",
                    "qwen/qwen2.5-72b-instruct",
                    "nvidia/llama-3.1-nemotron-70b-instruct",
                ),
                tier = "free_tier",
                supportsVision = false,
                notes = "Free developer credits at build.nvidia.com",
            ),
            ProviderSpec(
                id = "openrouter",
                name = "OpenRouter",
                envKey = "OPENROUTER_API_KEY",
                defaultBaseUrl = "https://openrouter.ai/api/v1",
                defaultModel = "google/gemini-2.5-flash",
                models = listOf(
                    "google/gemini-2.5-flash",
                    "meta-llama/llama-3.3-70b-instruct:free",
                    "anthropic/claude-sonnet-4",
                    "openai/gpt-4o-mini",
                ),
                tier = "mixed",
                supportsVision = true,
                notes = "Unified gateway to free & paid models",
            ),
            ProviderSpec(
                id = "openai",
                name = "OpenAI",
                envKey = "OPENAI_API_KEY",
                defaultBaseUrl = "https://api.openai.com/v1",
                defaultModel = "gpt-4o-mini",
                models = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini", "gpt-4.1"),
                tier = "paid",
                supportsVision = true,
                notes = "GPT-4o / GPT-4.1 models",
            ),
            ProviderSpec(
                id = "claude",
                name = "Anthropic Claude",
                envKey = "ANTHROPIC_API_KEY",
                defaultBaseUrl = "https://api.anthropic.com/v1",
                defaultModel = "claude-sonnet-4-20250514",
                models = listOf("claude-sonnet-4-20250514", "claude-haiku-4-5", "claude-3-5-haiku-20241022"),
                protocol = "anthropic",
                tier = "paid",
                supportsVision = true,
                notes = "Claude Sonnet / Haiku via native Messages API",
            ),
            ProviderSpec(
                id = "deepseek",
                name = "DeepSeek",
                envKey = "DEEPSEEK_API_KEY",
                defaultBaseUrl = "https://api.deepseek.com/v1",
                defaultModel = "deepseek-chat",
                models = listOf("deepseek-chat", "deepseek-reasoner"),
                tier = "paid",
                supportsVision = false,
                notes = "DeepSeek V3 / Reasoner",
            ),
            ProviderSpec(
                id = "glm",
                name = "Z.ai / GLM",
                envKey = "ZAI_API_KEY",
                defaultBaseUrl = "https://api.z.ai/api/paas/v4",
                defaultModel = "glm-4.5-flash",
                models = listOf("glm-4.5-flash", "glm-4.5"),
                tier = "mixed",
                supportsVision = false,
                notes = "Zhipu / Z.ai GLM models",
            ),
            ProviderSpec(
                id = "minimax",
                name = "MiniMax",
                envKey = "MINIMAX_API_KEY",
                defaultBaseUrl = "https://api.minimax.io/v1",
                defaultModel = "MiniMax-M2.5",
                models = listOf("MiniMax-M2.5", "MiniMax-M1"),
                tier = "paid",
                supportsVision = false,
                notes = "MiniMax cloud API",
            ),
            ProviderSpec(
                id = "atlascloud",
                name = "Atlas Cloud",
                envKey = "ATLASCLOUD_API_KEY",
                defaultBaseUrl = "https://api.atlascloud.ai/v1",
                defaultModel = "Qwen/Qwen3-32B",
                models = listOf("Qwen/Qwen3-32B", "deepseek-ai/DeepSeek-V3"),
                tier = "paid",
                supportsVision = false,
                notes = "Atlas Cloud OpenAI-compatible gateway",
            ),
            ProviderSpec(
                id = "custom",
                name = "Custom OpenAI Endpoint",
                envKey = "CUSTOM_API_KEY",
                defaultBaseUrl = "",
                defaultModel = "",
                models = emptyList(),
                tier = "custom",
                supportsVision = false,
                notes = "Any custom /v1 OpenAI-compatible API",
            ),
        )

        val PROVIDER_MAP: Map<String, ProviderSpec> = PROVIDERS.associateBy { it.id }

        private fun defaultSeededKey(id: String): String = when (id) {
            "gemini" -> BuildConfig.DEFAULT_GEMINI_API_KEY
            "groq" -> BuildConfig.DEFAULT_GROQ_API_KEY
            "nvidia" -> BuildConfig.DEFAULT_NVIDIA_API_KEY
            "openrouter" -> BuildConfig.DEFAULT_OPENROUTER_API_KEY
            "openai" -> BuildConfig.DEFAULT_OPENAI_API_KEY
            "claude" -> BuildConfig.DEFAULT_ANTHROPIC_API_KEY
            "deepseek" -> BuildConfig.DEFAULT_DEEPSEEK_API_KEY
            "glm" -> BuildConfig.DEFAULT_ZAI_API_KEY
            "minimax" -> BuildConfig.DEFAULT_MINIMAX_API_KEY
            "atlascloud" -> BuildConfig.DEFAULT_ATLASCLOUD_API_KEY
            else -> ""
        }.trim()
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val lock = Any()
    private val cooldowns = ConcurrentHashMap<String, Long>()
    private val lastErrors = ConcurrentHashMap<String, String>()

    private var cloudEnabled = false
    private var fallbackOrder = PROVIDERS.map { it.id }.toMutableList()
    private val providerEntries = mutableMapOf<String, JSONObject>()

    init {
        load()
    }

    private fun load() {
        synchronized(lock) {
            val raw = config.getRawString(STORE_KEY)
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val obj = JSONObject(raw)
                    cloudEnabled = obj.optBoolean("cloud_enabled", false)
                    val ord = obj.optJSONArray("fallback_order")
                    if (ord != null) {
                        val parsed = mutableListOf<String>()
                        for (i in 0 until ord.length()) {
                            val pid = ord.optString(i)
                            if (pid in PROVIDER_MAP && pid !in parsed) parsed.add(pid)
                        }
                        fallbackOrder = parsed
                    }
                    val provs = obj.optJSONObject("providers")
                    if (provs != null) {
                        provs.keys().forEach { k ->
                            if (k in PROVIDER_MAP) {
                                provs.optJSONObject(k)?.let { providerEntries[k] = it }
                            }
                        }
                    }
                }
            }
            reconcileOrder()
        }
    }

    private fun save() {
        synchronized(lock) {
            val obj = JSONObject().apply {
                put("cloud_enabled", cloudEnabled)
                put("fallback_order", JSONArray(fallbackOrder))
                val provs = JSONObject()
                providerEntries.forEach { (k, v) -> provs.put(k, v) }
                put("providers", provs)
            }
            config.putRawString(STORE_KEY, obj.toString())
        }
    }

    private fun maskKey(key: String): String {
        val k = key.trim()
        if (k.isEmpty()) return ""
        if (k.length <= 8) return "*".repeat(k.length)
        return "${k.take(4)}...${k.takeLast(4)}"
    }

    private data class ResolvedProvider(
        val spec: ProviderSpec,
        val apiKey: String,
        val hasKey: Boolean,
        val model: String,
        val baseUrl: String,
        val enabled: Boolean,
    )

    private fun resolveProvider(id: String): ResolvedProvider {
        val spec = PROVIDER_MAP.getValue(id)
        val entry = providerEntries[id]
        val savedKey = entry?.optString("api_key", "")?.trim().orEmpty()
        val clearedDefault = entry?.optBoolean("cleared_default", false) == true
        val apiKey = savedKey.ifEmpty { if (clearedDefault) "" else defaultSeededKey(id) }
        val baseUrl = (entry?.optString("base_url", "")?.trim().orEmpty())
            .ifEmpty { spec.defaultBaseUrl }
            .trimEnd('/')
        val model = (entry?.optString("model", "")?.trim().orEmpty())
            .ifEmpty { spec.defaultModel }
        val enabled = entry?.optBoolean("enabled", true) ?: true
        val hasKey = apiKey.isNotEmpty() && (spec.id != "custom" || baseUrl.isNotEmpty())
        return ResolvedProvider(spec, apiKey, hasKey, model, baseUrl, enabled)
    }

    private fun reconcileOrder() {
        val seen = fallbackOrder.filter { it in PROVIDER_MAP }.distinct().toMutableList()
        for (p in PROVIDERS) {
            if (p.id !in seen) seen.add(p.id)
        }
        val configured = seen.filter { resolveProvider(it).hasKey }
        val unconfigured = seen.filter { !resolveProvider(it).hasKey }
        fallbackOrder = (configured + unconfigured).toMutableList()
    }

    fun shouldUseCloud(): Boolean = synchronized(lock) {
        if (config.getEndpoints().localOnly || !cloudEnabled) return false
        fallbackOrder.any { pid ->
            val r = resolveProvider(pid)
            r.hasKey && r.enabled
        }
    }

    fun getSnapshot(): CloudBrainSnapshot = synchronized(lock) {
        reconcileOrder()
        val now = SystemClock.elapsedRealtime()
        val ep = config.getEndpoints()

        val states = PROVIDERS.map { spec ->
            val r = resolveProvider(spec.id)
            val cdUntil = cooldowns[spec.id] ?: 0L
            val cdRem = if (cdUntil > now) ((cdUntil - now) / 1000L).toInt().coerceAtLeast(1) else 0
            if (cdRem == 0) cooldowns.remove(spec.id)
            ProviderState(
                spec = spec,
                hasKey = r.hasKey,
                keyPreview = maskKey(r.apiKey),
                model = r.model,
                baseUrl = r.baseUrl,
                enabled = r.enabled,
                cooldownSeconds = cdRem,
                lastError = lastErrors[spec.id].orEmpty(),
            )
        }

        val activeId = if (shouldUseCloud()) {
            eligibleProviders(requireVision = false).firstOrNull()?.spec?.id ?: "ollama"
        } else "ollama"

        var pos = 0
        val chain = fallbackOrder.mapNotNull { pid ->
            val r = resolveProvider(pid)
            if (!r.hasKey) return@mapNotNull null
            pos++
            val cdUntil = cooldowns[pid] ?: 0L
            val cdRem = if (cdUntil > now) ((cdUntil - now) / 1000L).toInt().coerceAtLeast(1) else 0
            FallbackChainItem(
                position = pos,
                id = pid,
                name = r.spec.name,
                model = r.model,
                enabled = r.enabled,
                active = pid == activeId && shouldUseCloud(),
                cooldownSeconds = cdRem,
                supportsVision = r.spec.supportsVision,
                lastError = lastErrors[pid].orEmpty(),
            )
        }

        CloudBrainSnapshot(
            cloudEnabled = cloudEnabled,
            localOnly = ep.localOnly,
            cloudActive = shouldUseCloud(),
            activeProvider = activeId,
            ollamaUrl = ep.ollamaUrl,
            ollamaModel = ep.ollamaModel,
            providers = states,
            fallbackChain = chain,
        )
    }

    fun setCloudMode(enabled: Boolean): CloudBrainSnapshot = synchronized(lock) {
        cloudEnabled = enabled
        if (enabled) config.updateEndpoints(localOnly = false)
        save()
        getSnapshot()
    }

    fun updateProvider(
        providerId: String,
        apiKey: String? = null,
        model: String? = null,
        enabled: Boolean? = null,
        baseUrl: String? = null,
    ): CloudBrainSnapshot = synchronized(lock) {
        val entry = providerEntries[providerId]?.let { JSONObject(it.toString()) } ?: JSONObject()
        if (apiKey != null && apiKey.isNotBlank()) {
            entry.put("api_key", apiKey.trim())
            entry.remove("cleared_default")
        }
        if (model != null) entry.put("model", model.trim())
        if (enabled != null) entry.put("enabled", enabled) else if (!entry.has("enabled")) entry.put("enabled", true)
        if (baseUrl != null) entry.put("base_url", baseUrl.trim().trimEnd('/'))
        providerEntries[providerId] = entry
        cooldowns.remove(providerId)
        lastErrors.remove(providerId)
        reconcileOrder()
        save()
        getSnapshot()
    }

    fun removeProviderKey(providerId: String): CloudBrainSnapshot = synchronized(lock) {
        val entry = providerEntries[providerId]?.let { JSONObject(it.toString()) } ?: JSONObject()
        entry.remove("api_key")
        if (defaultSeededKey(providerId).isNotEmpty()) {
            entry.put("cleared_default", true)
        }
        providerEntries[providerId] = entry
        cooldowns.remove(providerId)
        lastErrors.remove(providerId)
        reconcileOrder()
        save()
        getSnapshot()
    }

    fun revealProviderKey(providerId: String): String = synchronized(lock) {
        resolveProvider(providerId).apiKey
    }

    fun setFallbackOrder(order: List<String>): CloudBrainSnapshot = synchronized(lock) {
        val next = order.filter { it in PROVIDER_MAP }.distinct().toMutableList()
        fallbackOrder.forEach { if (it !in next) next.add(it) }
        fallbackOrder = next
        reconcileOrder()
        save()
        getSnapshot()
    }

    fun clearCooldowns(): CloudBrainSnapshot {
        cooldowns.clear()
        lastErrors.clear()
        return getSnapshot()
    }

    private fun eligibleProviders(requireVision: Boolean, exclude: Set<String> = emptySet()): List<ResolvedProvider> {
        val now = SystemClock.elapsedRealtime()
        return fallbackOrder.mapNotNull { pid ->
            if (pid in exclude) return@mapNotNull null
            val r = resolveProvider(pid)
            if (!r.hasKey || !r.enabled) return@mapNotNull null
            if (requireVision && !r.spec.supportsVision) return@mapNotNull null
            val cd = cooldowns[pid] ?: 0L
            if (cd > now) return@mapNotNull null
            cooldowns.remove(pid)
            r
        }
    }

    private fun markCooldown(providerId: String, seconds: Long, reason: String) {
        cooldowns[providerId] = SystemClock.elapsedRealtime() + (seconds.coerceAtLeast(5L) * 1000L)
        lastErrors[providerId] = reason.take(140)
    }

    private fun markSuccess(providerId: String) {
        cooldowns.remove(providerId)
        lastErrors.remove(providerId)
    }

    // ---------------- Streaming + Circular Failover Execution ----------------

    fun streamChat(
        messages: List<JSONObject>,
        tools: List<JSONObject> = emptyList(),
        temperature: Double = 0.4,
        maxTokens: Int = 1400,
        isCancelled: () -> Boolean = { false },
        onEvent: (BrainStreamEvent) -> Unit,
    ) {
        val hasImages = messages.any { (it.optJSONArray("images")?.length() ?: 0) > 0 }
        val attempted = mutableSetOf<String>()

        if (shouldUseCloud()) {
            while (!isCancelled()) {
                val candidate = synchronized(lock) {
                    eligibleProviders(requireVision = hasImages, exclude = attempted).firstOrNull()
                } ?: break
                val pid = candidate.spec.id
                attempted.add(pid)

                var emittedTokens = false
                val failure = runSingleCloudStream(
                    candidate = candidate,
                    messages = messages,
                    tools = tools,
                    temperature = temperature,
                    maxTokens = maxTokens,
                    isCancelled = isCancelled,
                    onToken = { tok ->
                        emittedTokens = true
                        onEvent(BrainStreamEvent.Token(tok))
                    },
                    onDone = { done ->
                        markSuccess(pid)
                        onEvent(done)
                    },
                )

                if (failure == null) return
                if (!failure.visionSkip) {
                    markCooldown(pid, failure.cooldownSec, failure.message)
                }
                if (emittedTokens) {
                    onEvent(BrainStreamEvent.Error(failure.message))
                    return
                }
            }
        }

        // Final Fallback -> Colab / Local Ollama
        val ep = config.getEndpoints()
        if (ep.ollamaUrl.isBlank()) {
            onEvent(
                BrainStreamEvent.Error(
                    if (attempted.isEmpty()) "Cloud AI Mode is off and no Colab Ollama URL is configured in Settings."
                    else "All enabled cloud APIs hit rate limits or errors, and no Colab Ollama URL is set."
                )
            )
            return
        }

        runOllamaStream(
            ollamaUrl = ep.ollamaUrl,
            model = ep.ollamaModel,
            messages = messages,
            tools = tools,
            temperature = temperature,
            maxTokens = maxTokens,
            isCancelled = isCancelled,
            onEvent = onEvent,
        )
    }

    fun testProvider(
        providerId: String,
        apiKey: String? = null,
        model: String? = null,
        baseUrl: String? = null,
    ): ProviderTestResult {
        val saved = synchronized(lock) { resolveProvider(providerId) }
        val key = apiKey?.trim()?.takeIf { it.isNotEmpty() } ?: saved.apiKey
        val useModel = model?.trim()?.takeIf { it.isNotEmpty() } ?: saved.model
        val useUrl = baseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: saved.baseUrl
        if (key.isEmpty()) return ProviderTestResult(false, message = "No API key set for ${saved.spec.name}.")
        if (useUrl.isEmpty() || useModel.isEmpty()) {
            return ProviderTestResult(false, message = "Model and Base URL are required.")
        }

        val testCandidate = ResolvedProvider(saved.spec, key, true, useModel, useUrl, true)
        val started = SystemClock.elapsedRealtime()
        var okDone = false
        val err = runSingleCloudStream(
            candidate = testCandidate,
            messages = listOf(JSONObject().apply {
                put("role", "user")
                put("content", "Reply with OK")
            }),
            tools = emptyList(),
            temperature = 0.0,
            maxTokens = 12,
            isCancelled = { false },
            onToken = {},
            onDone = { okDone = true },
        )
        val latency = (SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
        return if (okDone && err == null) {
            markSuccess(providerId)
            ProviderTestResult(true, latency, "${saved.spec.name} ($useModel) responded in ${latency}ms.")
        } else {
            ProviderTestResult(false, latency, err?.message ?: "Connection failed.")
        }
    }

    private data class CallFailure(val message: String, val cooldownSec: Long, val visionSkip: Boolean = false)

    private fun runSingleCloudStream(
        candidate: ResolvedProvider,
        messages: List<JSONObject>,
        tools: List<JSONObject>,
        temperature: Double,
        maxTokens: Int,
        isCancelled: () -> Boolean,
        onToken: (String) -> Unit,
        onDone: (BrainStreamEvent.Done) -> Unit,
    ): CallFailure? {
        return if (candidate.spec.protocol == "anthropic") {
            streamAnthropic(candidate, messages, tools, temperature, maxTokens, isCancelled, onToken, onDone)
        } else {
            streamOpenAi(candidate, messages, tools, temperature, maxTokens, isCancelled, onToken, onDone)
        }
    }

    private fun streamOpenAi(
        candidate: ResolvedProvider,
        messages: List<JSONObject>,
        tools: List<JSONObject>,
        temperature: Double,
        maxTokens: Int,
        isCancelled: () -> Boolean,
        onToken: (String) -> Unit,
        onDone: (BrainStreamEvent.Done) -> Unit,
    ): CallFailure? {
        val body = JSONObject().apply {
            put("model", candidate.model)
            put("messages", toOpenAiMessages(messages))
            put("temperature", temperature)
            put("max_tokens", maxTokens)
            put("stream", true)
            if (tools.isNotEmpty()) {
                put("tools", JSONArray(tools))
                put("tool_choice", "auto")
            }
        }

        val reqBuilder = Request.Builder()
            .url("${candidate.baseUrl}/chat/completions")
            .header("Authorization", "Bearer ${candidate.apiKey}")
            .post(body.toString().toRequestBody(JSON_MT))
        if (candidate.spec.id == "openrouter") {
            reqBuilder.header("HTTP-Referer", "https://naniai.me")
            reqBuilder.header("X-Title", "Nani AI Mobile")
        }

        return try {
            http.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val txt = resp.body?.string().orEmpty().take(240)
                    val code = resp.code
                    val low = txt.lowercase()
                    if (code == 400 && (low.contains("image") || low.contains("vision") || low.contains("multimodal"))) {
                        return CallFailure("${candidate.spec.name} rejected image payload", 5L, visionSkip = true)
                    }
                    val retryAfter = resp.header("Retry-After")?.toLongOrNull()?.coerceIn(5L, 600L)
                    val cd = when {
                        code == 429 -> retryAfter ?: 60L
                        code in listOf(401, 403) -> 180L
                        code == 402 -> 300L
                        else -> 30L
                    }
                    return CallFailure("${candidate.spec.name} ($code): $txt", cd)
                }

                val stream = resp.body?.byteStream() ?: return CallFailure("Empty response stream", 30L)
                val reader = BufferedReader(InputStreamReader(stream))
                val tcMap = sortedMapOf<Int, Triple<StringBuilder, StringBuilder, StringBuilder>>()
                var promptTokens = 0
                var compTokens = 0

                while (!isCancelled()) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val payload = trimmed.removePrefix("data:").trim()
                    if (payload == "[DONE]") break
                    val chunk = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                    chunk.optJSONObject("usage")?.let { u ->
                        promptTokens = u.optInt("prompt_tokens", promptTokens)
                        compTokens = u.optInt("completion_tokens", compTokens)
                    }
                    val choices = chunk.optJSONArray("choices") ?: continue
                    if (choices.length() == 0) continue
                    val delta = choices.getJSONObject(0).optJSONObject("delta") ?: continue
                    val tok = delta.optString("content", "")
                    if (tok.isNotEmpty() && tok != "null") onToken(tok)

                    val tcs = delta.optJSONArray("tool_calls") ?: continue
                    for (i in 0 until tcs.length()) {
                        val tc = tcs.getJSONObject(i)
                        val idx = tc.optInt("index", 0)
                        val slot = tcMap.getOrPut(idx) {
                            Triple(StringBuilder(), StringBuilder(), StringBuilder())
                        }
                        tc.optString("id", "").takeIf { it.isNotEmpty() }?.let {
                            slot.first.clear()
                            slot.first.append(it)
                        }
                        tc.optJSONObject("function")?.let { fn ->
                            fn.optString("name", "").takeIf { it.isNotEmpty() }?.let { slot.second.append(it) }
                            fn.optString("arguments", "").takeIf { it.isNotEmpty() }?.let { slot.third.append(it) }
                        }
                    }
                }

                val parsedCalls = tcMap.values.mapNotNull { (_, nameBuf, argsBuf) ->
                    val name = nameBuf.toString().trim()
                    if (name.isEmpty()) return@mapNotNull null
                    val args = runCatching { JSONObject(argsBuf.toString().ifBlank { "{}" }) }
                        .getOrDefault(JSONObject())
                    ToolCallSpec(name, args)
                }
                onDone(
                    BrainStreamEvent.Done(
                        toolCalls = parsedCalls,
                        promptTokens = promptTokens,
                        completionTokens = compTokens,
                        provider = candidate.spec.id,
                        model = candidate.model,
                    )
                )
                null
            }
        } catch (e: Throwable) {
            CallFailure("${candidate.spec.name} network error: ${e.message}", 30L)
        }
    }

    private fun streamAnthropic(
        candidate: ResolvedProvider,
        messages: List<JSONObject>,
        tools: List<JSONObject>,
        temperature: Double,
        maxTokens: Int,
        isCancelled: () -> Boolean,
        onToken: (String) -> Unit,
        onDone: (BrainStreamEvent.Done) -> Unit,
    ): CallFailure? {
        val sysParts = mutableListOf<String>()
        val anthMsgs = JSONArray()
        var pendingToolId = ""
        var tcCounter = 0

        for (m in messages) {
            val role = m.optString("role", "user")
            val content = m.optString("content", "")
            val imgs = m.optJSONArray("images")
            if (role == "system") {
                if (content.isNotBlank()) sysParts.add(content)
                continue
            }
            if (role == "assistant" && m.has("tool_calls")) {
                val blocks = JSONArray()
                if (content.isNotBlank()) {
                    blocks.put(JSONObject().apply { put("type", "text"); put("text", content) })
                }
                val arr = m.getJSONArray("tool_calls")
                for (i in 0 until arr.length()) {
                    val fn = arr.getJSONObject(i).optJSONObject("function") ?: continue
                    val id = "toolu_${tcCounter++}"
                    pendingToolId = id
                    blocks.put(JSONObject().apply {
                        put("type", "tool_use")
                        put("id", id)
                        put("name", fn.optString("name"))
                        put("input", fn.optJSONObject("arguments") ?: JSONObject())
                    })
                }
                anthMsgs.put(JSONObject().apply { put("role", "assistant"); put("content", blocks) })
                continue
            }
            if (role == "tool") {
                val block = JSONObject().apply {
                    put("type", "tool_result")
                    put("tool_use_id", pendingToolId.ifEmpty { "toolu_0" })
                    put("content", content)
                }
                anthMsgs.put(JSONObject().apply {
                    put("role", "user")
                    put("content", JSONArray().put(block))
                })
                continue
            }
            val blocks = JSONArray()
            blocks.put(JSONObject().apply {
                put("type", "text")
                put("text", content.ifBlank { "Look at this image." })
            })
            if (imgs != null) {
                for (i in 0 until imgs.length()) {
                    val b64 = imgs.optString(i)
                    if (b64.isNotBlank()) {
                        blocks.put(JSONObject().apply {
                            put("type", "image")
                            put("source", JSONObject().apply {
                                put("type", "base64")
                                put("media_type", "image/jpeg")
                                put("data", b64)
                            })
                        })
                    }
                }
            }
            anthMsgs.put(JSONObject().apply {
                put("role", if (role == "assistant") "assistant" else "user")
                put("content", blocks)
            })
        }

        val anthTools = JSONArray()
        for (t in tools) {
            val fn = t.optJSONObject("function") ?: continue
            anthTools.put(JSONObject().apply {
                put("name", fn.optString("name"))
                put("description", fn.optString("description"))
                put("input_schema", fn.optJSONObject("parameters") ?: JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject())
                })
            })
        }

        val body = JSONObject().apply {
            put("model", candidate.model)
            put("messages", anthMsgs)
            put("max_tokens", maxTokens)
            put("temperature", temperature)
            put("stream", true)
            if (sysParts.isNotEmpty()) put("system", sysParts.joinToString("\n\n"))
            if (anthTools.length() > 0) put("tools", anthTools)
        }

        val req = Request.Builder()
            .url("${candidate.baseUrl}/messages")
            .header("x-api-key", candidate.apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody(JSON_MT))
            .build()

        return try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val txt = resp.body?.string().orEmpty().take(240)
                    val cd = if (resp.code == 429) 60L else if (resp.code in listOf(401, 403)) 180L else 30L
                    return CallFailure("Claude (${resp.code}): $txt", cd)
                }
                val stream = resp.body?.byteStream() ?: return CallFailure("Empty Claude stream", 30L)
                val reader = BufferedReader(InputStreamReader(stream))
                val toolBlocks = sortedMapOf<Int, Pair<String, StringBuilder>>()
                var promptTokens = 0
                var compTokens = 0

                while (!isCancelled()) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val ev = runCatching { JSONObject(trimmed.removePrefix("data:").trim()) }.getOrNull() ?: continue
                    when (ev.optString("type")) {
                        "message_start" -> {
                            promptTokens = ev.optJSONObject("message")?.optJSONObject("usage")?.optInt("input_tokens", 0) ?: 0
                        }
                        "content_block_start" -> {
                            val idx = ev.optInt("index", 0)
                            val blk = ev.optJSONObject("content_block")
                            if (blk?.optString("type") == "tool_use") {
                                toolBlocks[idx] = Pair(blk.optString("name"), StringBuilder())
                            }
                        }
                        "content_block_delta" -> {
                            val idx = ev.optInt("index", 0)
                            val delta = ev.optJSONObject("delta")
                            when (delta?.optString("type")) {
                                "text_delta" -> delta.optString("text", "").takeIf { it.isNotEmpty() }?.let(onToken)
                                "input_json_delta" -> toolBlocks[idx]?.second?.append(delta.optString("partial_json", ""))
                            }
                        }
                        "message_delta" -> {
                            compTokens = ev.optJSONObject("usage")?.optInt("output_tokens", compTokens) ?: compTokens
                        }
                        "message_stop" -> break
                    }
                }

                val calls = toolBlocks.values.mapNotNull { (name, buf) ->
                    if (name.isBlank()) return@mapNotNull null
                    val args = runCatching { JSONObject(buf.toString().ifBlank { "{}" }) }.getOrDefault(JSONObject())
                    ToolCallSpec(name, args)
                }
                onDone(BrainStreamEvent.Done(calls, promptTokens, compTokens, "claude", candidate.model))
                null
            }
        } catch (e: Throwable) {
            CallFailure("Claude network error: ${e.message}", 30L)
        }
    }

    private fun runOllamaStream(
        ollamaUrl: String,
        model: String,
        messages: List<JSONObject>,
        tools: List<JSONObject>,
        temperature: Double,
        maxTokens: Int,
        isCancelled: () -> Boolean,
        onEvent: (BrainStreamEvent) -> Unit,
    ) {
        val payload = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray(messages))
            put("stream", true)
            put("think", false)
            put("options", JSONObject().apply {
                put("temperature", temperature)
                put("num_predict", maxTokens)
            })
            if (tools.isNotEmpty()) put("tools", JSONArray(tools))
        }
        val req = Request.Builder()
            .url("${ollamaUrl.trimEnd('/')}/api/chat")
            .post(payload.toString().toRequestBody(JSON_MT))
            .build()

        try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    onEvent(BrainStreamEvent.Error("Colab Ollama error (${resp.code}): ${resp.body?.string()?.take(200)}"))
                    return
                }
                val stream = resp.body?.byteStream() ?: return
                val reader = BufferedReader(InputStreamReader(stream))
                val calls = mutableListOf<ToolCallSpec>()
                var promptTokens = 0
                var compTokens = 0

                while (!isCancelled()) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val data = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    val msg = data.optJSONObject("message")
                    if (msg != null) {
                        val tok = msg.optString("content", "")
                        if (tok.isNotEmpty()) onEvent(BrainStreamEvent.Token(tok))
                        msg.optJSONArray("tool_calls")?.let { arr ->
                            for (i in 0 until arr.length()) {
                                val fn = arr.getJSONObject(i).optJSONObject("function") ?: continue
                                val name = fn.optString("name")
                                val rawArgs = fn.opt("arguments")
                                val argsObj = when (rawArgs) {
                                    is JSONObject -> rawArgs
                                    is String -> runCatching { JSONObject(rawArgs) }.getOrDefault(JSONObject())
                                    else -> JSONObject()
                                }
                                if (name.isNotBlank()) calls.add(ToolCallSpec(name, argsObj))
                            }
                        }
                    }
                    if (data.optBoolean("done", false)) {
                        promptTokens = data.optInt("prompt_eval_count", 0)
                        compTokens = data.optInt("eval_count", 0)
                        break
                    }
                }
                onEvent(BrainStreamEvent.Done(calls, promptTokens, compTokens, "ollama", model))
            }
        } catch (e: Throwable) {
            onEvent(BrainStreamEvent.Error("Colab Ollama unreachable: ${e.message}"))
        }
    }

    private fun toOpenAiMessages(messages: List<JSONObject>): JSONArray {
        val out = JSONArray()
        val pendingIds = ArrayDeque<String>()
        var counter = 0

        for (m in messages) {
            val role = m.optString("role", "user")
            val content = m.optString("content", "")
            val imgs = m.optJSONArray("images")

            if (role == "assistant" && m.has("tool_calls")) {
                val arr = m.getJSONArray("tool_calls")
                val oaiCalls = JSONArray()
                for (i in 0 until arr.length()) {
                    val fn = arr.getJSONObject(i).optJSONObject("function") ?: continue
                    val id = "call_${counter++}"
                    pendingIds.addLast(id)
                    oaiCalls.put(JSONObject().apply {
                        put("id", id)
                        put("type", "function")
                        put("function", JSONObject().apply {
                            put("name", fn.optString("name"))
                            put("arguments", (fn.optJSONObject("arguments") ?: JSONObject()).toString())
                        })
                    })
                }
                out.put(JSONObject().apply {
                    put("role", "assistant")
                    if (content.isNotBlank()) put("content", content) else put("content", JSONObject.NULL)
                    put("tool_calls", oaiCalls)
                })
                continue
            }

            if (role == "tool") {
                val tcId = if (pendingIds.isNotEmpty()) pendingIds.removeFirst() else "call_${counter++}"
                out.put(JSONObject().apply {
                    put("role", "tool")
                    put("tool_call_id", tcId)
                    put("content", content)
                })
                continue
            }

            if (imgs != null && imgs.length() > 0) {
                val parts = JSONArray()
                parts.put(JSONObject().apply {
                    put("type", "text")
                    put("text", content.ifBlank { "Look at this image." })
                })
                for (i in 0 until imgs.length()) {
                    val b64 = imgs.optString(i)
                    if (b64.isNotBlank()) {
                        parts.put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", if (b64.startsWith("data:")) b64 else "data:image/jpeg;base64,$b64")
                            })
                        })
                    }
                }
                out.put(JSONObject().apply {
                    put("role", role)
                    put("content", parts)
                })
            } else {
                out.put(JSONObject().apply {
                    put("role", role)
                    put("content", content)
                })
            }
        }
        return out
    }
}
