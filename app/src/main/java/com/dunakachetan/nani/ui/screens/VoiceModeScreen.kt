package com.dunakachetan.nani.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dunakachetan.nani.ui.MobileScreen
import com.dunakachetan.nani.ui.NaniViewModel
import com.dunakachetan.nani.ui.theme.NaniColors

/**
 * 120Hz Full-screen Voice Mode featuring an amplitude-reactive Glowing Voice Orb
 * and Dual-Color Live Captions (User in cyan, Nani word-by-word reply in bright white).
 */
@Composable
fun VoiceModeScreen(vm: NaniViewModel) {
    val isRecording by vm.isRecordingVoice.collectAsState()
    val amp by vm.voiceAmplitude.collectAsState()
    val isStreaming by vm.isStreaming.collectAsState()
    val isSpeaking by vm.isSpeaking.collectAsState()
    val userCaption by vm.voiceUserCaption.collectAsState()
    val naniCaption by vm.voiceNaniCaption.collectAsState()

    val smoothAmp by animateFloatAsState(
        targetValue = amp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "amp",
    )

    val inf = rememberInfiniteTransition(label = "orb")
    val pulse by inf.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NaniColors.BgDark)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Voice Mode", color = NaniColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = {
                vm.cancelGeneration()
                vm.navigate(MobileScreen.CHAT)
            }) {
                Icon(Icons.Default.Close, contentDescription = "Close Voice Mode", tint = NaniColors.TextMuted)
            }
        }

        Spacer(Modifier.weight(1f))

        // Glowing 120Hz Voice Orb
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(230.dp)
                .clickable {
                    if (isRecording) {
                        vm.stopMicAndSend(inVoiceMode = true)
                    } else {
                        vm.startMicCapture()
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val boost = if (isRecording) (1f + smoothAmp * 0.45f) else if (isSpeaking) 1.15f else pulse
                val baseR = size.minDimension * 0.34f * boost

                val primaryGlow = when {
                    isRecording -> NaniColors.Cyan
                    isSpeaking -> NaniColors.Violet
                    isStreaming -> NaniColors.Amber
                    else -> NaniColors.Primary
                }

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primaryGlow.copy(alpha = 0.38f), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = baseR * 1.65f,
                    ),
                    radius = baseR * 1.65f,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.9f), primaryGlow, NaniColors.Surface),
                        center = Offset(cx - baseR * 0.2f, cy - baseR * 0.2f),
                        radius = baseR,
                    ),
                    radius = baseR,
                )
            }

            Icon(
                if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(38.dp),
            )
        }

        Spacer(Modifier.height(16.dp))

        val statusLabel = when {
            isRecording -> "Listening... Tap orb to send"
            isStreaming -> "Thinking..."
            isSpeaking -> "Speaking..."
            else -> "Tap the orb to speak"
        }
        Text(statusLabel, color = NaniColors.TextMuted, fontSize = 14.sp)

        Spacer(Modifier.height(24.dp))

        // Dual-Color Live Captions Ticker
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(NaniColors.Surface)
                .border(1.dp, NaniColors.Border, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (userCaption.isNotBlank()) {
                Text(
                    text = userCaption,
                    color = NaniColors.Cyan,
                    fontSize = 13.5.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (naniCaption.isNotBlank()) {
                Text(
                    text = naniCaption,
                    color = NaniColors.TextPrimary,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (userCaption.isBlank() && naniCaption.isBlank()) {
                Text(
                    text = "Live words appear here as you speak and Nani answers.",
                    color = NaniColors.TextMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.weight(1f))

        if (isSpeaking || isStreaming) {
            OutlinedButton(
                onClick = { vm.cancelGeneration() },
                shape = CircleShape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = NaniColors.Danger),
            ) {
                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Stop")
            }
        }
    }
}
