package jp.poc.gnssvio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PermissionScreen(onRequest: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(listOf(Color(0xFF16204A), Palette.Bg), radius = 1400f)
        ),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Reticle(Palette.Cyan, Modifier.size(120.dp))
            Spacer(Modifier.height(28.dp))
            Text("GNSS × VIO", color = Palette.Text, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(8.dp))
            Text("衛星測位とカメラによる自己位置推定を\nこの端末上でリアルタイムに可視化します",
                color = Palette.TextDim, fontSize = 13.sp, lineHeight = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                PermRow(Palette.Mint, "位置情報", "GNSS の測位結果と衛星情報の取得")
                Spacer(Modifier.height(12.dp))
                PermRow(Palette.Violet, "カメラ", "VIO（ARCore）と画像の取得")
            }
            Spacer(Modifier.height(28.dp))
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(Palette.Violet, Palette.Cyan)))
                    .clickable { onRequest() },
                contentAlignment = Alignment.Center,
            ) { Text("権限を許可して開始", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        }
    }
}

@Composable
private fun PermRow(color: Color, title: String, desc: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = Palette.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(desc, color = Palette.TextDim, fontSize = 11.sp)
        }
    }
}
