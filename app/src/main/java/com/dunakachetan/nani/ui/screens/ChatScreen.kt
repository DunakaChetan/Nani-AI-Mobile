package com.dunakachetan.nani.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dunakachetan.nani.R
import com.dunakachetan.nani.data.ChatMessageRecord
import com.dunakachetan.nani.data.ToolStepRecord
import com.dunakachetan.nani.ui.MobileScreen
import com.dunakachetan.nani.ui.NaniViewModel
import com.dunakachetan.nani.ui.theme.NaniColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: NaniViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    val sessions by vm.sessions.collectAsState()
    val activeSid by vm.activeSessionId.collectAsState()
    val messages by vm.messages.collectAsState()
    val pendingAtts by vm.pendingAttachments.collectAsState()
    val isStreaming by vm.isStreaming.collectAsState()
    val liveText by vm.liveText.collectAsState()
    val liveSteps by vm.liveSteps.collectAsState()
    val cloudSnap by vm.cloudSnapshot.collectAsState()
    val isRecording by vm.isRecordingVoice.collectAsState()

    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            var name = "attachment"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) name = c.getString(idx)
            }
            vm.attachUri(uri, name, mime)
        }
    }

    LaunchedEffect(messages.size, liveText, liveSteps.size) {
        val total = messages.size + (if (isStreaming) 1 else 0)
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = NaniColors.Surface,
                modifier = Modifier.width(300.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(bottom = 14.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.nani_logo),
                            contentDescription = "Nani AI",
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Column {
                            Text("Nani AI", color = NaniColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text("Android Standalone", color = NaniColors.TextMuted, fontSize = 11.sp)
                        }
                    }

                    Button(
                        onClick = {
                            vm.newSession()
                            scope.launch { drawerState.close() }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NaniColors.Primary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("New Chat", fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(Modifier.height(10.dp))

                    DrawerActionItem("Voice Mode", Icons.Default.GraphicEq, NaniColors.Cyan) {
                        scope.launch { drawerState.close() }
                        vm.navigate(MobileScreen.VOICE)
                    }
                    DrawerActionItem("Cloud AI Brain & Fallback", Icons.Default.AutoAwesome, NaniColors.Violet) {
                        scope.launch { drawerState.close() }
                        vm.navigate(MobileScreen.CLOUD_BRAIN)
                    }
                    DrawerActionItem("Saved Memories & Reminders", Icons.Default.Psychology, NaniColors.Success) {
                        scope.launch { drawerState.close() }
                        vm.navigate(MobileScreen.MEMORIES)
                    }
                    DrawerActionItem("Settings & Permissions", Icons.Default.Settings, NaniColors.TextMuted) {
                        scope.launch { drawerState.close() }
                        vm.navigate(MobileScreen.SETTINGS)
                    }

                    HorizontalDivider(color = NaniColors.Border, modifier = Modifier.padding(vertical = 10.dp))
                    Text("RECENT CHATS", color = NaniColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))

                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(sessions, key = { it.id }) { s ->
                            val selected = s.id == activeSid
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) NaniColors.Surface2 else Color.Transparent)
                                    .clickable {
                                        vm.selectSession(s.id)
                                        scope.launch { drawerState.close() }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    s.title,
                                    color = if (selected) NaniColors.TextPrimary else NaniColors.TextMuted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { vm.deleteSession(s.id) },
                                    modifier = Modifier.size(26.dp),
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete chat", tint = NaniColors.TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
    ) {
        Scaffold(
            containerColor = NaniColors.BgDark,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = NaniColors.BgDark),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Menu", tint = NaniColors.TextPrimary)
                        }
                    },
                    title = {
                        val activeLabel = if (cloudSnap.cloudActive) {
                            cloudSnap.fallbackChain.firstOrNull { it.active }?.name ?: "Cloud AI"
                        } else {
                            cloudSnap.ollamaModel
                        }
                        Column {
                            Text("Nani AI", color = NaniColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.clickable { vm.navigate(MobileScreen.CLOUD_BRAIN) },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (cloudSnap.cloudActive) NaniColors.Success else NaniColors.Cyan),
                                )
                                Text(activeLabel, color = NaniColors.TextMuted, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { vm.navigate(MobileScreen.CLOUD_BRAIN) }) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = "Cloud Brain", tint = NaniColors.Primary)
                        }
                        IconButton(onClick = { vm.navigate(MobileScreen.VOICE) }) {
                            Icon(Icons.Default.GraphicEq, contentDescription = "Voice Mode", tint = NaniColors.Cyan)
                        }
                    },
                )
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NaniColors.BgDark)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (pendingAtts.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 8.dp),
                        ) {
                            items(pendingAtts, key = { it.id }) { att ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(NaniColors.Surface2)
                                        .border(1.dp, NaniColors.Border, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Icon(Icons.Default.AttachFile, contentDescription = null, tint = NaniColors.Primary, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(att.name, color = NaniColors.TextPrimary, fontSize = 12.sp, maxLines = 1)
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Remove",
                                        tint = NaniColors.TextMuted,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable { vm.removePendingAttachment(att.id) },
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(NaniColors.Surface)
                            .border(1.dp, NaniColors.Border, RoundedCornerShape(24.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        IconButton(onClick = { filePicker.launch(arrayOf("*/*")) }) {
                            Icon(Icons.Default.Add, contentDescription = "Attach", tint = NaniColors.TextMuted)
                        }
                        TextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            placeholder = { Text("Ask Nani anything...", color = NaniColors.TextMuted, fontSize = 14.sp) },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedTextColor = NaniColors.TextPrimary,
                                unfocusedTextColor = NaniColors.TextPrimary,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            maxLines = 4,
                            modifier = Modifier.weight(1f),
                        )

                        IconButton(
                            onClick = {
                                if (!isRecording) {
                                    vm.startMicCapture()
                                } else {
                                    vm.stopMicAndSend(inVoiceMode = false) { transcribed ->
                                        inputText = if (inputText.isBlank()) transcribed else "$inputText $transcribed"
                                    }
                                }
                            },
                        ) {
                            Icon(
                                if (isRecording) Icons.Default.StopCircle else Icons.Default.Mic,
                                contentDescription = "Voice Input",
                                tint = if (isRecording) NaniColors.Danger else NaniColors.TextMuted,
                            )
                        }

                        if (isStreaming) {
                            IconButton(
                                onClick = { vm.cancelGeneration() },
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(NaniColors.Danger.copy(alpha = 0.2f)),
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = "Stop", tint = NaniColors.Danger, modifier = Modifier.size(18.dp))
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    val txt = inputText
                                    inputText = ""
                                    vm.sendPrompt(txt)
                                },
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(NaniColors.Primary),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            if (messages.isEmpty() && !isStreaming) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(
                            painter = painterResource(R.drawable.nani_logo),
                            contentDescription = "Nani AI",
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(18.dp)),
                        )
                        Text("Hello, Sir.", color = NaniColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Standalone on Android · Colab STT/TTS/OCR + Cloud Brain Fallback.",
                            color = NaniColors.TextMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    items(messages, key = { it.id }) { msg ->
                        MessageItem(msg)
                    }
                    if (isStreaming) {
                        item {
                            StreamingAssistantCard(steps = liveSteps, liveText = liveText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerActionItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, color = NaniColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MessageItem(msg: ChatMessageRecord) {
    val isUser = msg.role == "user"
    var showTelemetry by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        if (!isUser && msg.steps.isNotEmpty()) {
            StepsBlock(msg.steps)
            Spacer(Modifier.height(6.dp))
        }

        if (isUser) {
            Box(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                    .background(NaniColors.Primary)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(msg.content, color = Color.White, fontSize = 14.sp)
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth(0.95f)) {
                Text(
                    text = msg.content,
                    color = NaniColors.TextPrimary,
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                )
                msg.telemetry?.let { tel ->
                    if (tel.model.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${tel.model} · ${tel.totalMs}ms · ${tel.tokensPerSec} tok/s",
                            color = NaniColors.TextMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.clickable { showTelemetry = !showTelemetry },
                        )
                        AnimatedVisibility(visible = showTelemetry) {
                            Column(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NaniColors.Surface)
                                    .border(1.dp, NaniColors.Border, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                            ) {
                                Text("Engine: ${tel.route} (${tel.model})", color = NaniColors.TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                Text("Tokens: ${tel.completionTokens} out · ${tel.promptTokens} in", color = NaniColors.TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                Text("TTFT: ${tel.ttftMs}ms · Total: ${tel.totalMs}ms", color = NaniColors.TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepsBlock(steps: List<ToolStepRecord>) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .clip(RoundedCornerShape(12.dp))
            .background(NaniColors.Surface)
            .border(1.dp, NaniColors.Border, RoundedCornerShape(12.dp))
            .clickable { expanded = !expanded }
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val allOk = steps.all { it.ok }
            Icon(
                if (allOk) Icons.Default.CheckCircle else Icons.Default.Error,
                contentDescription = null,
                tint = if (allOk) NaniColors.Success else NaniColors.Danger,
                modifier = Modifier.size(16.dp),
            )
            Text(
                if (allOk) "Task completed (${steps.size} step${if (steps.size == 1) "" else "s"})" else "Task finished with errors",
                color = NaniColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = NaniColors.TextMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        AnimatedVisibility(visible = expanded || steps.size <= 2) {
            Column(modifier = Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                steps.forEach { st ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (st.ok) "✓" else "✕", color = if (st.ok) NaniColors.Success else NaniColors.Danger, fontSize = 12.sp)
                        Text("${st.name}: ${st.detail}", color = NaniColors.TextMuted, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingAssistantCard(steps: List<ToolStepRecord>, liveText: String) {
    Column(modifier = Modifier.fillMaxWidth(0.95f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (steps.isNotEmpty()) {
            StepsBlock(steps)
        }
        if (liveText.isNotBlank()) {
            Text(liveText, color = NaniColors.TextPrimary, fontSize = 14.5.sp, lineHeight = 21.sp)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = NaniColors.Primary)
                Text("Thinking...", color = NaniColors.TextMuted, fontSize = 13.sp)
            }
        }
    }
}
