package com.dunakachetan.nani.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dunakachetan.nani.ui.theme.NaniColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * Crisp 120Hz vector brand symbols for each supported Cloud AI provider.
 */
@Composable
fun ProviderBadge(
    providerId: String,
    size: Dp = 36.dp,
) {
    val (bgColor, borderColor) = when (providerId) {
        "gemini" -> Color(0xFF1E2A45) to Color(0xFF3B82F6).copy(alpha = 0.45f)
        "claude" -> Color(0xFF2D211D) to Color(0xFFD97757).copy(alpha = 0.45f)
        "openai" -> Color(0xFF152923) to Color(0xFF10A37F).copy(alpha = 0.45f)
        "groq" -> Color(0xFF2F1D1A) to Color(0xFFF55036).copy(alpha = 0.45f)
        "nvidia" -> Color(0xFF1F2A16) to Color(0xFF76B900).copy(alpha = 0.45f)
        "openrouter" -> Color(0xFF222818) to Color(0xFFC8FF00).copy(alpha = 0.45f)
        "deepseek" -> Color(0xFF1C233E) to Color(0xFF4D6BFE).copy(alpha = 0.45f)
        "glm" -> Color(0xFF172638) to Color(0xFF38BDF8).copy(alpha = 0.45f)
        "minimax" -> Color(0xFF2F1C26) to Color(0xFFFB7185).copy(alpha = 0.45f)
        "atlascloud" -> Color(0xFF162930) to Color(0xFF22D3EE).copy(alpha = 0.45f)
        else -> Color(0xFF231F35) to Color(0xFFA78BFA).copy(alpha = 0.45f)
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (providerId) {
            "gemini" -> Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                val r = minOf(cx, cy) * 0.92f
                val path = Path().apply {
                    moveTo(cx, cy - r)
                    quadraticTo(cx, cy, cx + r, cy)
                    quadraticTo(cx, cy, cx, cy + r)
                    quadraticTo(cx, cy, cx - r, cy)
                    quadraticTo(cx, cy, cx, cy - r)
                    close()
                }
                drawPath(
                    path = path,
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF3186FF), Color(0xFF8E67FF), Color(0xFFD96570)),
                    ),
                )
            }

            "claude" -> Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                val rOuter = minOf(cx, cy) * 0.9f
                val rInner = rOuter * 0.25f
                for (i in 0 until 12) {
                    val ang = Math.toRadians((i * 30.0))
                    val x1 = cx + (rInner * cos(ang)).toFloat()
                    val y1 = cy + (rInner * sin(ang)).toFloat()
                    val x2 = cx + (rOuter * cos(ang)).toFloat()
                    val y2 = cy + (rOuter * sin(ang)).toFloat()
                    drawLine(
                        color = Color(0xFFD97757),
                        start = Offset(x1, y1),
                        end = Offset(x2, y2),
                        strokeWidth = this.size.minDimension * 0.11f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            "openai" -> Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                val r = minOf(cx, cy) * 0.78f
                val stroke = Stroke(width = this.size.minDimension * 0.11f, cap = StrokeCap.Round)
                drawCircle(color = Color(0xFF10A37F), radius = r * 0.42f, center = Offset(cx, cy), style = stroke)
                for (i in 0 until 6) {
                    val a = Math.toRadians(i * 60.0)
                    val px = cx + (r * cos(a)).toFloat()
                    val py = cy + (r * sin(a)).toFloat()
                    drawCircle(color = Color(0xFF10A37F), radius = r * 0.36f, center = Offset(px, py), style = stroke)
                }
            }

            "groq" -> Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                val r = minOf(cx, cy) * 0.8f
                drawArc(
                    color = Color(0xFFF55036),
                    startAngle = -35f,
                    sweepAngle = 310f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                    style = Stroke(width = this.size.minDimension * 0.16f, cap = StrokeCap.Round),
                )
            }

            "nvidia" -> Canvas(modifier = Modifier.fillMaxSize()) {
                val w = this.size.width
                val h = this.size.height
                val p = Path().apply {
                    moveTo(w * 0.1f, h * 0.52f)
                    quadraticTo(w * 0.5f, h * 0.12f, w * 0.9f, h * 0.52f)
                    quadraticTo(w * 0.5f, h * 0.88f, w * 0.1f, h * 0.52f)
                }
                drawPath(p, color = Color(0xFF76B900), style = Stroke(width = this.size.minDimension * 0.12f, cap = StrokeCap.Round))
                drawCircle(color = Color(0xFF76B900), radius = w * 0.14f, center = Offset(w * 0.52f, h * 0.52f))
            }

            else -> {
                val short = when (providerId) {
                    "openrouter" -> "OR"
                    "deepseek" -> "DS"
                    "glm" -> "Z"
                    "minimax" -> "MM"
                    "atlascloud" -> "AC"
                    else -> "{ }"
                }
                val txtColor = when (providerId) {
                    "openrouter" -> Color(0xFFC8FF00)
                    "deepseek" -> Color(0xFF60A5FA)
                    "glm" -> NaniColors.Cyan
                    "minimax" -> Color(0xFFFB7185)
                    "atlascloud" -> Color(0xFF22D3EE)
                    else -> NaniColors.Violet
                }
                Text(
                    text = short,
                    color = txtColor,
                    fontSize = (size.value * 0.34f).sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
