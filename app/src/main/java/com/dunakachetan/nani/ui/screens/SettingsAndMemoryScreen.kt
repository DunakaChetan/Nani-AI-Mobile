package com.dunakachetan.nani.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dunakachetan.nani.ui.MobileScreen
import com.dunakachetan.nani.ui.NaniViewModel
import com.dunakachetan.nani.ui.theme.NaniColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: NaniViewModel) {
    val context = LocalContext.current
    val ep by vm.endpoints.collectAsState()
    val accReady by vm.accessibilityReady.collectAsState()
    val overlayReady by vm.overlayReady.collectAsState()

    var ollamaUrl by remember(ep) { mutableStateOf(ep.ollamaUrl) }
    var ollamaModel by remember(ep) { mutableStateOf(ep.ollamaModel) }
    var sttUrl by remember(ep) { mutableStateOf(ep.sttUrl) }
    var ttsUrl by remember(ep) { mutableStateOf(ep.ttsUrl) }
    var ocrUrl by remember(ep) { mutableStateOf(ep.ocrUrl) }
    var tavilyKey by remember(ep) { mutableStateOf(ep.tavilyApiKey) }
    var speakReplies by remember(ep) { mutableStateOf(ep.speakReplies) }
    var localOnly by remember(ep) { mutableStateOf(ep.localOnly) }
    var userName by remember(ep) { mutableStateOf(ep.userName) }
    var savedBanner by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = NaniColors.BgDark,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = NaniColors.BgDark),
                navigationIcon = {
                    IconButton(onClick = { vm.navigate(MobileScreen.CHAT) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NaniColors.TextPrimary)
                    }
                },
                title = { Text("Settings & Endpoints", color = NaniColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Android Phone Control Permissions
            item {
                SectionCard("Phone Control Permissions") {
                    PermissionRow(
                        title = "Nani AI Phone Control (Accessibility)",
                        subtitle = if (accReady) "Enabled — Nani can read screen, tap, scroll & skip ads" else "Tap to enable in Android Accessibility settings",
                        ready = accReady,
                    ) {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    PermissionRow(
                        title = "Floating Stop Bar (Display over apps)",
                        subtitle = if (overlayReady) "Enabled — STOP pill shows during phone automation" else "Tap to allow overlay pill",
                        ready = overlayReady,
                    ) {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }

            // Cloud Brain entry
            item {
                SectionCard("AI Brain & Cloud APIs") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.navigate(MobileScreen.CLOUD_BRAIN) }
                            .padding(vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = NaniColors.Primary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Manage Cloud Brain & Fallback Chain", color = NaniColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Gemini, Groq, NVIDIA, Claude, OpenAI & drag order", color = NaniColors.TextMuted, fontSize = 11.5.sp)
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = NaniColors.TextMuted)
                    }
                }
            }

            // Preferences
            item {
                SectionCard("Preferences") {
                    ToggleRow("Speak replies automatically", speakReplies) {
                        speakReplies = it
                        vm.saveEndpoints(ollamaUrl, ollamaModel, sttUrl, ttsUrl, ocrUrl, tavilyKey, speakReplies, localOnly, userName)
                    }
                    ToggleRow("Local only (block Cloud APIs)", localOnly) {
                        localOnly = it
                        vm.saveEndpoints(ollamaUrl, ollamaModel, sttUrl, ttsUrl, ocrUrl, tavilyKey, speakReplies, localOnly, userName)
                    }
                    OutlinedTextField(value = userName, onValueChange = { userName = it }, label = { Text("Your Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }

            // Colab & .env endpoints
            item {
                SectionCard("Colab & Service Endpoints (from .env)") {
                    OutlinedTextField(value = ollamaUrl, onValueChange = { ollamaUrl = it }, label = { Text("OLLAMA_URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = ollamaModel, onValueChange = { ollamaModel = it }, label = { Text("MODEL_NAME") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sttUrl, onValueChange = { sttUrl = it }, label = { Text("STT_URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = ttsUrl, onValueChange = { ttsUrl = it }, label = { Text("TTS_URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = ocrUrl, onValueChange = { ocrUrl = it }, label = { Text("OCR_URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = tavilyKey, onValueChange = { tavilyKey = it }, label = { Text("TAVILY_API_KEY") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            vm.saveEndpoints(ollamaUrl, ollamaModel, sttUrl, ttsUrl, ocrUrl, tavilyKey, speakReplies, localOnly, userName)
                            savedBanner = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save Endpoints")
                    }
                    if (savedBanner) {
                        Text("Endpoints saved locally.", color = NaniColors.Success, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoriesAndSchedulesScreen(vm: NaniViewModel) {
    val memories by vm.memories.collectAsState()
    val schedules by vm.schedules.collectAsState()
    var newMemory by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.US) }

    Scaffold(
        containerColor = NaniColors.BgDark,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = NaniColors.BgDark),
                navigationIcon = {
                    IconButton(onClick = { vm.navigate(MobileScreen.CHAT) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NaniColors.TextPrimary)
                    }
                },
                title = { Text("Memories & Reminders", color = NaniColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newMemory,
                        onValueChange = { newMemory = it },
                        label = { Text("Add fact to remember") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = {
                        if (newMemory.isNotBlank()) {
                            vm.addMemory(newMemory)
                            newMemory = ""
                        }
                    }) { Text("Add") }
                }
            }

            item {
                Text("Saved Memories (${memories.size})", color = NaniColors.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            items(memories, key = { it.id }) { m ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(NaniColors.Surface)
                        .border(1.dp, NaniColors.Border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(m.content, color = NaniColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.deleteMemory(m.id) }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = NaniColors.Danger, modifier = Modifier.size(18.dp))
                    }
                }
            }

            item {
                Spacer(Modifier.height(6.dp))
                Text("Scheduled Reminders (${schedules.size})", color = NaniColors.TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            items(schedules, key = { it.id }) { s ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(NaniColors.Surface)
                        .border(1.dp, NaniColors.Border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.title, color = NaniColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${fmt.format(Date(s.triggerAtMs))} · ${if (s.active) "Active" else "Done"}", color = NaniColors.TextMuted, fontSize = 11.sp)
                    }
                    IconButton(onClick = { vm.deleteSchedule(s.id) }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = NaniColors.Danger, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(NaniColors.Surface)
            .border(1.dp, NaniColors.Border, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = NaniColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun PermissionRow(title: String, subtitle: String, ready: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NaniColors.Surface2)
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Icon(
            if (ready) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = null,
            tint = if (ready) NaniColors.Success else NaniColors.Amber,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = NaniColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = NaniColors.TextMuted, fontSize = 11.5.sp)
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = NaniColors.TextPrimary, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChanged)
    }
}
