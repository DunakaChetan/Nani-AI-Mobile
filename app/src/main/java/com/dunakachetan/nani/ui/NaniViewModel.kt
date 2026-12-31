package com.dunakachetan.nani.ui

import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dunakachetan.nani.automation.DeviceTools
import com.dunakachetan.nani.automation.NaniAccessibilityService
import com.dunakachetan.nani.brain.AgentEngine
import com.dunakachetan.nani.brain.AgentUiEvent
import com.dunakachetan.nani.brain.CloudBrainManager
import com.dunakachetan.nani.brain.CloudBrainSnapshot
import com.dunakachetan.nani.brain.ProviderTestResult
import com.dunakachetan.nani.config.EndpointSettings
import com.dunakachetan.nani.config.NaniConfig
import com.dunakachetan.nani.data.AttachmentRecord
import com.dunakachetan.nani.data.ChatMessageRecord
import com.dunakachetan.nani.data.ChatSessionRecord
import com.dunakachetan.nani.data.MemoryRecord
import com.dunakachetan.nani.data.NaniDatabase
import com.dunakachetan.nani.data.ScheduleRecord
import com.dunakachetan.nani.data.ToolStepRecord
import com.dunakachetan.nani.voice.VoiceClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class MobileScreen {
    CHAT,
    VOICE,
    CLOUD_BRAIN,
    SETTINGS,
    MEMORIES,
}

class NaniViewModel(app: Application) : AndroidViewModel(app) {

    private val config = NaniConfig(app)
    private val db = NaniDatabase(app)
    val cloudBrain = CloudBrainManager(config)
    private val deviceTools = DeviceTools(app, config, db)
    val voiceClient = VoiceClient(app, config)
    private val agent = AgentEngine(app, config, db, cloudBrain, deviceTools, voiceClient)

    private val _currentScreen = MutableStateFlow(MobileScreen.CHAT)
    val currentScreen: StateFlow<MobileScreen> = _currentScreen.asStateFlow()

    private val _sessions = MutableStateFlow<List<ChatSessionRecord>>(emptyList())
    val sessions: StateFlow<List<ChatSessionRecord>> = _sessions.asStateFlow()

    private val _activeSessionId = MutableStateFlow(0L)
    val activeSessionId: StateFlow<Long> = _activeSessionId.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessageRecord>>(emptyList())
    val messages: StateFlow<List<ChatMessageRecord>> = _messages.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<List<AttachmentRecord>>(emptyList())
    val pendingAttachments: StateFlow<List<AttachmentRecord>> = _pendingAttachments.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _liveText = MutableStateFlow("")
    val liveText: StateFlow<String> = _liveText.asStateFlow()

    private val _liveSteps = MutableStateFlow<List<ToolStepRecord>>(emptyList())
    val liveSteps: StateFlow<List<ToolStepRecord>> = _liveSteps.asStateFlow()

    private val _cloudSnapshot = MutableStateFlow(cloudBrain.getSnapshot())
    val cloudSnapshot: StateFlow<CloudBrainSnapshot> = _cloudSnapshot.asStateFlow()

    private val _endpoints = MutableStateFlow(config.getEndpoints())
    val endpoints: StateFlow<EndpointSettings> = _endpoints.asStateFlow()

    private val _memories = MutableStateFlow<List<MemoryRecord>>(emptyList())
    val memories: StateFlow<List<MemoryRecord>> = _memories.asStateFlow()

    private val _schedules = MutableStateFlow<List<ScheduleRecord>>(emptyList())
    val schedules: StateFlow<List<ScheduleRecord>> = _schedules.asStateFlow()

    // Voice HUD State
    private val _isRecordingVoice = MutableStateFlow(false)
    val isRecordingVoice: StateFlow<Boolean> = _isRecordingVoice.asStateFlow()

    private val _voiceAmplitude = MutableStateFlow(0f)
    val voiceAmplitude: StateFlow<Float> = _voiceAmplitude.asStateFlow()

    private val _voiceUserCaption = MutableStateFlow("")
    val voiceUserCaption: StateFlow<String> = _voiceUserCaption.asStateFlow()

    private val _voiceNaniCaption = MutableStateFlow("")
    val voiceNaniCaption: StateFlow<String> = _voiceNaniCaption.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _accessibilityReady = MutableStateFlow(false)
    val accessibilityReady: StateFlow<Boolean> = _accessibilityReady.asStateFlow()

    private val _overlayReady = MutableStateFlow(false)
    val overlayReady: StateFlow<Boolean> = _overlayReady.asStateFlow()

    private var activeCancelFlag: AtomicBoolean? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val all = db.listSessions()
            if (all.isEmpty()) {
                val created = db.createSession("New Chat")
                _sessions.value = listOf(created)
                _activeSessionId.value = created.id
            } else {
                _sessions.value = all
                _activeSessionId.value = all.first().id
                _messages.value = db.listMessages(all.first().id)
            }
            _memories.value = db.listMemories()
            _schedules.value = db.listSchedules()
            refreshPermissions()
        }
    }

    fun navigate(screen: MobileScreen) {
        _currentScreen.value = screen
        if (screen == MobileScreen.CLOUD_BRAIN) {
            _cloudSnapshot.value = cloudBrain.getSnapshot()
        } else if (screen == MobileScreen.SETTINGS) {
            refreshPermissions()
            _endpoints.value = config.getEndpoints()
        } else if (screen == MobileScreen.MEMORIES) {
            viewModelScope.launch(Dispatchers.IO) {
                _memories.value = db.listMemories()
                _schedules.value = db.listSchedules()
            }
        }
    }

    fun refreshPermissions() {
        _accessibilityReady.value = NaniAccessibilityService.instance != null
        _overlayReady.value = Settings.canDrawOverlays(getApplication())
    }

    fun newSession() {
        viewModelScope.launch(Dispatchers.IO) {
            val created = db.createSession("New Chat")
            _sessions.value = db.listSessions()
            _activeSessionId.value = created.id
            _messages.value = emptyList()
            _currentScreen.value = MobileScreen.CHAT
        }
    }

    fun selectSession(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            _activeSessionId.value = id
            _messages.value = db.listMessages(id)
            _currentScreen.value = MobileScreen.CHAT
        }
    }

    fun deleteSession(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.deleteSession(id)
            var list = db.listSessions()
            if (list.isEmpty()) {
                val fresh = db.createSession("New Chat")
                list = listOf(fresh)
            }
            _sessions.value = list
            if (_activeSessionId.value == id || _activeSessionId.value == 0L) {
                _activeSessionId.value = list.first().id
                _messages.value = db.listMessages(list.first().id)
            }
        }
    }

    fun attachUri(uri: Uri, displayName: String, mimeType: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val rec = db.saveUploadedUri(uri, displayName, mimeType) ?: return@launch
            _pendingAttachments.value = _pendingAttachments.value + rec
        }
    }

    fun removePendingAttachment(id: String) {
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
    }

    fun sendPrompt(rawText: String, viaVoice: Boolean = false) {
        val prompt = rawText.trim()
        val atts = _pendingAttachments.value
        if (prompt.isEmpty() && atts.isEmpty()) return
        if (_isStreaming.value) return

        val sid = _activeSessionId.value
        val cancel = AtomicBoolean(false)
        activeCancelFlag = cancel

        _pendingAttachments.value = emptyList()
        _isStreaming.value = true
        _liveText.value = ""
        _liveSteps.value = emptyList()

        viewModelScope.launch(Dispatchers.IO) {
            val historySnapshot = db.listMessages(sid)
            val isFirstMsg = historySnapshot.isEmpty()
            val userMsg = db.addMessage(sid, "user", prompt.ifEmpty { "Analyze attached file(s)." }, atts)
            if (isFirstMsg && prompt.isNotBlank()) {
                db.renameSession(sid, prompt.take(36))
                _sessions.value = db.listSessions()
            }
            _messages.value = db.listMessages(sid)

            var finalReply = ""
            agent.runTurn(
                prompt = userMsg.content,
                history = historySnapshot,
                attachments = atts,
                cancelFlag = cancel,
                onEvent = { ev ->
                    when (ev) {
                        is AgentUiEvent.Token -> {
                            _liveText.value += ev.text
                        }
                        is AgentUiEvent.ToolStep -> {
                            _liveSteps.value = _liveSteps.value + ev.step
                        }
                        is AgentUiEvent.Completed -> {
                            finalReply = ev.reply
                            db.addMessage(sid, "assistant", ev.reply, emptyList(), ev.steps, ev.telemetry)
                            _messages.value = db.listMessages(sid)
                            _memories.value = db.listMemories()
                            _schedules.value = db.listSchedules()
                            _cloudSnapshot.value = cloudBrain.getSnapshot()
                            _liveText.value = ""
                            _liveSteps.value = emptyList()
                            _isStreaming.value = false
                        }
                        is AgentUiEvent.Error -> {
                            finalReply = ev.message
                            db.addMessage(sid, "assistant", "Error: ${ev.message}")
                            _messages.value = db.listMessages(sid)
                            _liveText.value = ""
                            _liveSteps.value = emptyList()
                            _isStreaming.value = false
                        }
                    }
                },
            )

            if (viaVoice || _endpoints.value.speakReplies) {
                if (finalReply.isNotBlank()) {
                    _voiceNaniCaption.value = ""
                    _isSpeaking.value = true
                    // Stream words into caption smoothly while speaking
                    viewModelScope.launch(Dispatchers.Main) {
                        val words = finalReply.split(Regex("\\s+"))
                        val acc = StringBuilder()
                        for (w in words) {
                            if (!_isSpeaking.value) break
                            if (acc.isNotEmpty()) acc.append(' ')
                            acc.append(w)
                            _voiceNaniCaption.value = acc.toString()
                            kotlinx.coroutines.delay(140L)
                        }
                    }
                    voiceClient.speak(finalReply) {
                        _isSpeaking.value = false
                    }
                }
            }
        }
    }

    fun cancelGeneration() {
        activeCancelFlag?.set(true)
        NaniAccessibilityService.emergencyStopped.set(true)
        voiceClient.stopSpeaking()
        _isSpeaking.value = false
        _isStreaming.value = false
    }

    // ---------------- Voice Recording ----------------

    fun startMicCapture() {
        voiceClient.stopSpeaking()
        _isSpeaking.value = false
        _isRecordingVoice.value = true
        voiceClient.startRecording { amp ->
            _voiceAmplitude.value = amp
        }
    }

    fun stopMicAndSend(inVoiceMode: Boolean, onTranscribedToChat: (String) -> Unit = {}) {
        if (!_isRecordingVoice.value) return
        _isRecordingVoice.value = false
        viewModelScope.launch(Dispatchers.IO) {
            val text = voiceClient.stopAndTranscribe()
            if (text.isNotBlank()) {
                if (inVoiceMode) {
                    _voiceUserCaption.value = text
                    sendPrompt(text, viaVoice = true)
                } else {
                    onTranscribedToChat(text)
                }
            }
        }
    }

    // ---------------- Cloud Brain Actions ----------------

    fun toggleCloudMode(enabled: Boolean) {
        _cloudSnapshot.value = cloudBrain.setCloudMode(enabled)
        _endpoints.value = config.getEndpoints()
    }

    fun saveCloudProvider(id: String, apiKey: String?, model: String, baseUrl: String) {
        _cloudSnapshot.value = cloudBrain.updateProvider(id, apiKey = apiKey, model = model, enabled = true, baseUrl = baseUrl)
    }

    fun toggleCloudProviderInChain(id: String, enabled: Boolean) {
        _cloudSnapshot.value = cloudBrain.updateProvider(id, enabled = enabled)
    }

    fun removeCloudProviderKey(id: String) {
        _cloudSnapshot.value = cloudBrain.removeProviderKey(id)
    }

    fun reorderCloudChain(order: List<String>) {
        _cloudSnapshot.value = cloudBrain.setFallbackOrder(order)
    }

    fun clearCloudCooldowns() {
        _cloudSnapshot.value = cloudBrain.clearCooldowns()
    }

    fun revealSavedKey(id: String): String = cloudBrain.revealProviderKey(id)

    fun testCloudProvider(id: String, apiKey: String?, model: String, baseUrl: String, onResult: (ProviderTestResult) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = cloudBrain.testProvider(id, apiKey, model, baseUrl)
            _cloudSnapshot.value = cloudBrain.getSnapshot()
            viewModelScope.launch(Dispatchers.Main) { onResult(res) }
        }
    }

    // ---------------- Settings / Memories / Schedules ----------------

    fun saveEndpoints(
        ollamaUrl: String,
        ollamaModel: String,
        sttUrl: String,
        ttsUrl: String,
        ocrUrl: String,
        tavilyKey: String,
        speakReplies: Boolean,
        localOnly: Boolean,
        userName: String,
    ) {
        config.updateEndpoints(
            ollamaUrl = ollamaUrl,
            ollamaModel = ollamaModel,
            sttUrl = sttUrl,
            ttsUrl = ttsUrl,
            ocrUrl = ocrUrl,
            tavilyApiKey = tavilyKey,
            speakReplies = speakReplies,
            localOnly = localOnly,
            userName = userName,
        )
        if (localOnly) cloudBrain.setCloudMode(false)
        _endpoints.value = config.getEndpoints()
        _cloudSnapshot.value = cloudBrain.getSnapshot()
    }

    fun addMemory(fact: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.saveMemory(fact)
            _memories.value = db.listMemories()
        }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.deleteMemory(id)
            _memories.value = db.listMemories()
        }
    }

    fun deleteSchedule(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.deleteSchedule(id)
            _schedules.value = db.listSchedules()
        }
    }

    override fun onCleared() {
        voiceClient.shutdown()
        super.onCleared()
    }
}
