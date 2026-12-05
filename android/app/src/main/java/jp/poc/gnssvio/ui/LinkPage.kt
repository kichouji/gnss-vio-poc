package jp.poc.gnssvio.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.poc.gnssvio.data.LinkConfig
import jp.poc.gnssvio.data.LinkState
import jp.poc.gnssvio.data.LinkStatus
import java.util.Locale

fun linkColor(s: LinkStatus): Color = when (s) {
    LinkStatus.CONNECTED -> Palette.Mint
    LinkStatus.CONNECTING -> Palette.Amber
    LinkStatus.ERROR -> Palette.Rose
    LinkStatus.OFF -> Palette.TextFaint
}

fun linkLabel(s: LinkStatus): String = when (s) {
    LinkStatus.CONNECTED -> "送信中"
    LinkStatus.CONNECTING -> "接続中…"
    LinkStatus.ERROR -> "エラー"
    LinkStatus.OFF -> "停止"
}

@Composable
fun LinkPage(cfg: LinkConfig, link: LinkState, now: Long, onApply: (LinkConfig) -> Unit) {
    var host by remember(cfg.host) { mutableStateOf(cfg.host) }
    var port by remember(cfg.port) { mutableStateOf(cfg.port.toString()) }
    var device by remember(cfg.deviceId) { mutableStateOf(cfg.deviceId) }
    val color by animateColorAsState(linkColor(link.status), label = "lc")

    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusOrb(color, link.status == LinkStatus.CONNECTED || link.status == LinkStatus.CONNECTING)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Caption("MQTT Broker")
            Text(linkLabel(link.status), color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text("tcp://${cfg.host}:${cfg.port}", color = Palette.TextDim, fontSize = 11.sp, fontFamily = Palette.Mono)
            if (link.status == LinkStatus.CONNECTED) {
                val sec = (now - link.connectedSinceMillis).coerceAtLeast(0) / 1000
                Text(String.format(Locale.US, "接続 %d:%02d", sec / 60, sec % 60), color = Palette.TextFaint, fontSize = 10.sp, fontFamily = Palette.Mono)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("GNSS", "${link.sentGnss}", "msg", Palette.Mint, Modifier.weight(1f))
        MetricTile("VIO", "${link.sentVio}", "msg", Palette.Cyan, Modifier.weight(1f))
        MetricTile("IMG", "${link.sentImage}", "msg", Palette.Violet, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("Throughput", String.format(Locale.US, "%.0f", link.kbps), "kbps", Palette.Amber, Modifier.weight(1f))
        MetricTile("Total", String.format(Locale.US, "%.2f", link.bytesSent / 1_048_576f), "MB", Palette.Rose, Modifier.weight(1f))
    }
    link.lastError?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, color = Palette.Rose, fontSize = 11.sp, lineHeight = 15.sp)
    }
    Spacer(Modifier.height(14.dp))
    Caption("Connection")
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("Host", host, { host = it.trim() }, Modifier.weight(1f), KeyboardType.Uri)
        Field("Port", port, { port = it.filter(Char::isDigit).take(5) }, Modifier.width(84.dp), KeyboardType.Number)
    }
    Spacer(Modifier.height(8.dp))
    Field("Device ID", device, { device = it.filter { c -> c.isLetterOrDigit() || c == '-' || c == '_' }.take(32) }, Modifier.fillMaxWidth(), KeyboardType.Ascii)
    Spacer(Modifier.height(12.dp))
    val newCfg = LinkConfig(host, port.toIntOrNull() ?: 1883, device.ifBlank { "poco-x7pro" }, cfg.enabled)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (cfg.enabled && newCfg != cfg) {
            ActionButton("設定を反映", listOf(Palette.Amber, Palette.Rose), Modifier.weight(1f)) { onApply(newCfg) }
        }
        ActionButton(
            if (cfg.enabled) "送信を停止" else "送信を開始",
            if (cfg.enabled) listOf(Color(0xFF3A4560), Color(0xFF283048)) else listOf(Palette.Violet, Palette.Cyan),
            Modifier.weight(1f),
        ) { onApply(newCfg.copy(enabled = !cfg.enabled)) }
    }
    Spacer(Modifier.height(12.dp))
    Caption("Topics")
    Spacer(Modifier.height(4.dp))
    listOf("gnss" to "1 Hz", "vio" to "10 Hz", "image" to "1 / s", "status" to "retain").forEach { (t, r) ->
        Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("gnssvio/${cfg.deviceId}/$t", color = Palette.TextDim, fontSize = 11.sp, fontFamily = Palette.Mono, modifier = Modifier.weight(1f))
            Text(r, color = Palette.TextFaint, fontSize = 10.sp, fontFamily = Palette.Mono)
        }
    }
}

@Composable
private fun StatusOrb(color: Color, live: Boolean) {
    val t = rememberInfiniteTransition(label = "orb")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Restart), label = "p")
    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(72.dp)) {
            val r = size.minDimension / 2f
            if (live) {
                drawCircle(color.copy(alpha = (1f - p) * 0.5f), r * (0.45f + 0.55f * p), center, style = Stroke(2.dp.toPx()))
                drawCircle(color.copy(alpha = (1f - ((p + 0.5f) % 1f)) * 0.5f), r * (0.45f + 0.55f * ((p + 0.5f) % 1f)), center, style = Stroke(2.dp.toPx()))
            }
            drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0.15f)), center, r * 0.42f), r * 0.42f, center)
            drawCircle(Color.White.copy(alpha = 0.8f), r * 0.1f, center)
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, type: KeyboardType) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Caption(label)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(color = Palette.Text, fontSize = 15.sp, fontFamily = Palette.Mono, fontWeight = FontWeight.Bold),
            cursorBrush = SolidColor(Palette.Cyan),
            keyboardOptions = KeyboardOptions(keyboardType = type),
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}

@Composable
private fun ActionButton(text: String, colors: List<Color>, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp).clip(CircleShape).background(Brush.horizontalGradient(colors.map { it.copy(alpha = 0.75f) }))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}
