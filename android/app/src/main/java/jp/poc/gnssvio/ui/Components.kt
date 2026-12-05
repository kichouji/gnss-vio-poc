package jp.poc.gnssvio.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val GlassShape = RoundedCornerShape(28.dp)

/** 半透明＋グラデーション枠のガラス風パネル */
fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape = GlassShape, tint: Color = Palette.Glass): Modifier =
    this
        .clip(shape)
        .background(tint)
        .background(Brush.verticalGradient(listOf(Palette.GlassHi, Color.Transparent)))
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color(0x55FFFFFF), Color(0x10FFFFFF), Color(0x334FF0FF))),
            shape,
        )

@Composable
fun GlassCard(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.glass(RoundedCornerShape(22.dp)).padding(padding), content = content)
}

@Composable
fun PulseDot(color: Color, live: Boolean, size: Dp = 8.dp) {
    val t = rememberInfiniteTransition(label = "pulse")
    val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "a")
    Box(contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(size * 2.2f).alpha(if (live) (1f - a) * 0.6f else 0f)
                .background(color.copy(alpha = 0.5f), CircleShape)
        )
        Box(Modifier.size(size).alpha(if (live) a else 0.5f).background(if (live) color else Palette.TextFaint, CircleShape))
    }
}

@Composable
fun StatusPill(label: String, value: String, color: Color, live: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier
            .glass(CircleShape, Color(0x990B111C))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        PulseDot(color, live, 7.dp)
        Spacer(Modifier.width(8.dp))
        Text(label, color = Palette.TextDim, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(5.dp))
        Text(value, color = if (live) Palette.Text else Palette.TextDim, fontSize = 10.sp, fontFamily = Palette.Mono, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

@Composable
fun Caption(text: String, color: Color = Palette.TextDim) {
    Text(text.uppercase(), color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp, maxLines = 1, softWrap = false)
}

@Composable
fun MetricTile(label: String, value: String, unit: String = "", accent: Color = Palette.Cyan, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x14FFFFFF))
            .drawBehind {
                drawRect(Brush.verticalGradient(listOf(accent.copy(alpha = 0.16f), Color.Transparent)), size = size.copy(height = size.height * 0.6f))
                drawRect(accent, size = size.copy(width = 3.dp.toPx()))
            }
            .padding(start = 12.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Caption(label)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = Palette.Text, fontSize = 17.sp, fontFamily = Palette.Mono, fontWeight = FontWeight.Bold, maxLines = 1)
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(3.dp))
                Text(unit, color = Palette.TextDim, fontSize = 10.sp, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}
