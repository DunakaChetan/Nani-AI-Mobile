package com.dunakachetan.nani.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import com.dunakachetan.nani.brain.FallbackChainItem
import com.dunakachetan.nani.brain.ProviderState
import com.dunakachetan.nani.ui.MobileScreen
import com.dunakachetan.nani.ui.NaniViewModel
import com.dunakachetan.nani.ui.components.ProviderBadge
import com.dunakachetan.nani.ui.theme.NaniColors
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudBrainScreen(vm: NaniViewModel) {
    val snap by vm.cloudSnapshot.collectAsState()
    var selectedProvider by remember { mutableStateOf<ProviderState?>(null) }

    // Local draft chain for smooth 120Hz touch long-press & drag reordering
    var chainDraft by remember(snap.fallbackChain) { mutableStateOf(snap.fallbackChain) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }

    val anyCooldown = snap.providers.any { it.cooldownSeconds > 0 }
    val activeLabel = if (snap.cloudActive) {
        snap.fallbackChain.firstOrNull { it.active }?.name ?: "Cloud"
    } else {
        "Ollama (${snap.ollamaModel})"
    }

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
                title = {
                    Column {
                        Text("Cloud AI Brain & Fallback", color = NaniColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Active: $activeLabel", color = NaniColors.TextMuted, fontSize = 11.sp)
                    }
                },
                actions = {
                    if (anyCooldown) {
                        TextButton(onClick = { vm.clearCloudCooldowns() }) {
                            Text("Reset", color = NaniColors.Amber, fontSize = 12.sp)
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Master Switch
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(NaniColors.Surface)
                        .border(1.dp, NaniColors.Border, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Cloud API Mode", color = NaniColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Runs #1 provider and automatically rotates on 429 rate limits -> #2 -> #3 -> loops back once recovered, with Colab Ollama as final safety net.",
                            color = NaniColors.TextMuted,
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = snap.cloudEnabled,
                        onCheckedChange = { vm.toggleCloudMode(it) },
                    )
                }
            }

            // Fallback Chain Priority (long-press and drag)
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(NaniColors.Surface)
                        .border(1.dp, NaniColors.Border, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Fallback Chain Priority", color = NaniColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Hold & drag any configured key up or down to set its order.", color = NaniColors.TextMuted, fontSize = 11.5.sp)

                    if (chainDraft.isEmpty()) {
                        Text(
                            "No cloud API keys added yet. Tap any provider below to add a key.",
                            color = NaniColors.TextMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        chainDraft.forEachIndexed { idx, entry ->
                            val isDragged = draggingId == entry.id
                            ChainRow(
                                entry = entry,
                                isDragged = isDragged,
                                offsetY = if (isDragged) dragDeltaY else 0f,
                                onDragStart = {
                                    draggingId = entry.id
                                    dragDeltaY = 0f
                                },
                                onDragDelta = { dy ->
                                    dragDeltaY += dy
                                    val curIdx = chainDraft.indexOfFirst { it.id == entry.id }
                                    val rowPx = 150f
                                    if (dragDeltaY > rowPx && curIdx in 0 until chainDraft.lastIndex) {
                                        val next = chainDraft.toMutableList()
                                        val item = next.removeAt(curIdx)
                                        next.add(curIdx + 1, item)
                                        chainDraft = next.mapIndexed { i, c -> c.copy(position = i + 1) }
                                        dragDeltaY -= rowPx
                                    } else if (dragDeltaY < -rowPx && curIdx > 0) {
                                        val next = chainDraft.toMutableList()
                                        val item = next.removeAt(curIdx)
                                        next.add(curIdx - 1, item)
                                        chainDraft = next.mapIndexed { i, c -> c.copy(position = i + 1) }
                                        dragDeltaY += rowPx
                                    }
                                },
                                onDragEnd = {
                                    draggingId = null
                                    dragDeltaY = 0f
                                    vm.reorderCloudChain(chainDraft.map { it.id })
                                },
                                onToggleEnabled = { en -> vm.toggleCloudProviderInChain(entry.id, en) },
                            )
                        }
                    }

                    // Pinned Final Fallback: Ollama
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(NaniColors.Surface2.copy(alpha = 0.55f))
                            .border(1.dp, NaniColors.Cyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Default.Memory, contentDescription = null, tint = NaniColors.Cyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Colab / Local Ollama", color = NaniColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("${snap.ollamaModel} · Pinned Final Fallback", color = NaniColors.TextMuted, fontSize = 11.sp)
                        }
                    }
                }
            }

            // Minimal Cloud Providers Grid (ONLY Symbol + Name)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Cloud Providers", color = NaniColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Tap a provider to add/view its API key and choose a model.", color = NaniColors.TextMuted, fontSize = 11.5.sp)

                    val rows = snap.providers.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        rows.forEach { pair ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                pair.forEach { p ->
                                    ProviderTile(
                                        provider = p,
                                        modifier = Modifier.weight(1f),
                                        onClick = { selectedProvider = p },
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }

    selectedProvider?.let { current ->
        val fresh = snap.providers.firstOrNull { it.spec.id == current.spec.id } ?: current
        ProviderConfigDialog(
            provider = fresh,
            vm = vm,
            onDismiss = { selectedProvider = null },
        )
    }
}

@Composable
private fun ChainRow(
    entry: FallbackChainItem,
    isDragged: Boolean,
    offsetY: Float,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragged) 2f else 0f)
            .offset { IntOffset(0, offsetY.roundToInt()) }
            .clip(RoundedCornerShape(12.dp))
            .background(if (isDragged) NaniColors.Primary.copy(alpha = 0.18f) else NaniColors.Surface2)
            .border(
                1.dp,
                if (isDragged) NaniColors.Primary else NaniColors.Border,
                RoundedCornerShape(12.dp),
            )
            .pointerInput(entry.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { onDragStart() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDragDelta(dragAmount.y)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                )
            }
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Icon(Icons.Default.DragIndicator, contentDescription = "Drag", tint = NaniColors.TextMuted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("#${entry.position}", color = NaniColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        ProviderBadge(entry.id, size = 28.dp)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.name, color = NaniColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val statusTxt = when {
                entry.cooldownSeconds > 0 -> "Cooldown ${entry.cooldownSeconds}s"
                entry.active -> "Active · ${entry.model}"
                else -> entry.model
            }
            Text(
                statusTxt,
                color = if (entry.cooldownSeconds > 0) NaniColors.Amber else if (entry.active) NaniColors.Success else NaniColors.TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(checked = entry.enabled, onCheckedChange = onToggleEnabled)
    }
}

@Composable
private fun ProviderTile(
    provider: ProviderState,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(NaniColors.Surface)
            .border(
                1.dp,
                if (provider.hasKey) NaniColors.Primary.copy(alpha = 0.55f) else NaniColors.Border,
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        ProviderBadge(provider.spec.id, size = 34.dp)
        Text(
            provider.spec.name,
            color = NaniColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (provider.hasKey) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(NaniColors.Success),
            )
        }
    }
}

@Composable
private fun ProviderConfigDialog(
    provider: ProviderState,
    vm: NaniViewModel,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var draftKey by remember(provider.spec.id) { mutableStateOf("") }
    var draftModel by remember(provider.spec.id, provider.model) { mutableStateOf(provider.model) }
    var draftUrl by remember(provider.spec.id, provider.baseUrl) { mutableStateOf(provider.baseUrl) }
    var showInputKey by remember { mutableStateOf(false) }

    // View / Unview + Copy for already-saved key
    var revealedSavedKey by remember(provider.spec.id) { mutableStateOf<String?>(null) }
    var copiedFeedback by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResultMsg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(NaniColors.Surface)
                .border(1.dp, NaniColors.Border, RoundedCornerShape(20.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProviderBadge(provider.spec.id, size = 38.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(provider.spec.name, color = NaniColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(provider.spec.notes, color = NaniColors.TextMuted, fontSize = 11.sp)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = NaniColors.TextMuted)
                }
            }

            // Saved key row with View / Unview & Copy
            if (provider.hasKey) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(NaniColors.Success.copy(alpha = 0.1f))
                        .border(1.dp, NaniColors.Success.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = revealedSavedKey ?: provider.keyPreview,
                        color = NaniColors.TextPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (revealedSavedKey != null) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(revealedSavedKey!!))
                                copiedFeedback = true
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                if (copiedFeedback) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = "Copy key",
                                tint = if (copiedFeedback) NaniColors.Success else NaniColors.TextPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (revealedSavedKey != null) {
                                revealedSavedKey = null
                                copiedFeedback = false
                            } else {
                                revealedSavedKey = vm.revealSavedKey(provider.spec.id)
                            }
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            if (revealedSavedKey != null) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (revealedSavedKey != null) "Unview key" else "View key",
                            tint = NaniColors.TextPrimary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draftKey,
                onValueChange = { draftKey = it },
                label = { Text("API Key (${provider.spec.envKey})", fontSize = 12.sp) },
                placeholder = { Text(if (provider.hasKey) "Enter new key to replace" else "Paste API key") },
                visualTransformation = if (showInputKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showInputKey = !showInputKey }) {
                        Icon(
                            if (showInputKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = null,
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // Model selector chips + manual model input
            if (provider.spec.models.isNotEmpty()) {
                LazyRowChips(
                    options = provider.spec.models,
                    selected = draftModel,
                    onSelect = { draftModel = it },
                )
            }
            OutlinedTextField(
                value = draftModel,
                onValueChange = { draftModel = it },
                label = { Text("Model ID", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (provider.spec.id == "custom") {
                OutlinedTextField(
                    value = draftUrl,
                    onValueChange = { draftUrl = it },
                    label = { Text("Base URL (with /v1)", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            testResultMsg?.let { (ok, msg) ->
                Text(
                    text = msg,
                    color = if (ok) NaniColors.Success else NaniColors.Danger,
                    fontSize = 12.sp,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        vm.saveCloudProvider(provider.spec.id, draftKey.takeIf { it.isNotBlank() }, draftModel, draftUrl)
                        draftKey = ""
                        revealedSavedKey = null
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Save")
                }
                OutlinedButton(
                    enabled = !testing,
                    onClick = {
                        testing = true
                        testResultMsg = null
                        vm.testCloudProvider(provider.spec.id, draftKey.takeIf { it.isNotBlank() }, draftModel, draftUrl) { res ->
                            testing = false
                            testResultMsg = res.ok to res.message
                        }
                    },
                ) {
                    Text(if (testing) "..." else "Test")
                }
                if (provider.hasKey) {
                    IconButton(onClick = {
                        vm.removeCloudProviderKey(provider.spec.id)
                        revealedSavedKey = null
                        testResultMsg = null
                    }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Remove key", tint = NaniColors.Danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun LazyRowChips(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(options.size) { i ->
            val opt = options[i]
            val active = opt == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) NaniColors.Primary else NaniColors.Surface2)
                    .clickable { onSelect(opt) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(opt, color = if (active) Color.White else NaniColors.TextMuted, fontSize = 11.sp)
            }
        }
    }
}
