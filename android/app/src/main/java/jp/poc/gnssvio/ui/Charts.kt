package jp.poc.gnssvio.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.poc.gnssvio.data.Band
import jp.poc.gnssvio.data.PathPoint
import jp.poc.gnssvio.data.SatelliteInfo
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 天空図：中心が天頂、外周が仰角0°。塗り＝測位に使用、リング＝L5 も受信 */
@Composable
fun SkyPlot(sats: List<SatelliteInfo>, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    val sweep by rememberInfiniteTransition(label = "sweep")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "s")
    val merged = sats.groupBy { it.constellation to it.svid }.map { (_, list) ->
        val best = list.maxBy { it.cn0DbHz }
        Triple(best, list.any { it.usedInFix }, list.any { it.band == Band.L5 })
    }
    Canvas(modifier) {
        val c = center
        val r = min(size.width, size.height) / 2f - 14.dp.toPx()
        // 背景グロー
        drawCircle(Brush.radialGradient(listOf(Color(0x334FF0FF), Color.Transparent), c, r * 1.1f), r * 1.1f, c)
        // レーダースイープ
        rotate(sweep, c) {
            drawArc(
                Brush.sweepGradient(listOf(Color.Transparent, Color(0x004FF0FF), Color(0x404FF0FF)), c),
                startAngle = -60f, sweepAngle = 60f, useCenter = true,
                topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2, r * 2),
            )
        }
        listOf(1f, 2f / 3f, 1f / 3f).forEach { f ->
            drawCircle(Color(0x33FFFFFF), r * f, c, style = Stroke(1.dp.toPx()))
        }
        drawLine(Color(0x22FFFFFF), Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1.dp.toPx())
        drawLine(Color(0x22FFFFFF), Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1.dp.toPx())
        val ls = TextStyle(color = Palette.TextDim, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        listOf("N" to Offset(0f, -1f), "E" to Offset(1f, 0f), "S" to Offset(0f, 1f), "W" to Offset(-1f, 0f)).forEach { (t, d) ->
            val m = tm.measure(t, ls)
            drawText(m, topLeft = Offset(c.x + d.x * (r + 8.dp.toPx()) - m.size.width / 2f, c.y + d.y * (r + 8.dp.toPx()) - m.size.height / 2f))
        }
        merged.forEach { (s, used, l5) ->
            if (s.elevationDeg < 0f || (s.azimuthDeg == 0f && s.elevationDeg == 0f)) return@forEach
            val rr = r * (90f - s.elevationDeg) / 90f
            val a = Math.toRadians(s.azimuthDeg.toDouble())
            val p = Offset(c.x + rr * sin(a).toFloat(), c.y - rr * cos(a).toFloat())
            val col = Palette.constellationColor(s.constellation)
            val dot = (3.5f + (s.cn0DbHz.coerceIn(10f, 50f) - 10f) / 40f * 3.5f).dp.toPx()
            if (used) drawCircle(col.copy(alpha = 0.35f), dot * 2.2f, p)
            drawCircle(if (used) col else col.copy(alpha = 0.35f), dot, p)
            if (l5) drawCircle(Color.White.copy(alpha = 0.85f), dot + 3.dp.toPx(), p, style = Stroke(1.2.dp.toPx()))
        }
    }
}

/** C/N0 の棒グラフ（強い順） */
@Composable
fun Cn0Bars(sats: List<SatelliteInfo>, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    val top = sats.filter { it.cn0DbHz > 0 }.sortedByDescending { it.cn0DbHz }.take(16)
    Canvas(modifier) {
        if (top.isEmpty()) return@Canvas
        val labelH = 12.dp.toPx()
        val chartH = size.height - labelH
        val slot = size.width / top.size
        val bw = slot * 0.56f
        listOf(20f, 30f, 40f).forEach { v ->
            val y = chartH * (1f - v / 50f)
            drawLine(Color(0x14FFFFFF), Offset(0f, y), Offset(size.width, y), 1f)
        }
        top.forEachIndexed { i, s ->
            val h = chartH * (s.cn0DbHz.coerceIn(0f, 50f) / 50f)
            val x = i * slot + (slot - bw) / 2f
            val col = Palette.constellationColor(s.constellation)
            drawRoundRect(
                Brush.verticalGradient(listOf(col, col.copy(alpha = if (s.usedInFix) 0.35f else 0.1f)), startY = chartH - h, endY = chartH),
                topLeft = Offset(x, chartH - h), size = Size(bw, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(bw / 2f),
            )
            if (s.band == Band.L5) drawCircle(Color.White, 1.6.dp.toPx(), Offset(x + bw / 2f, chartH - h - 4.dp.toPx()))
            val m = tm.measure(Palette.constellationPrefix(s.constellation) + s.svid, TextStyle(color = Palette.TextFaint, fontSize = 7.sp))
            drawText(m, topLeft = Offset(x + bw / 2f - m.size.width / 2f, chartH + 2.dp.toPx()))
        }
    }
}

/** 上から見た VIO 軌跡（x–z 平面）。自動スケール＋1m グリッド */
@Composable
fun TrajectoryView(path: List<PathPoint>, headingDeg: Float, tracking: Boolean, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val pts = path.ifEmpty { listOf(PathPoint(0f, 0f)) }
        var minX = 0f; var maxX = 0f; var minZ = 0f; var maxZ = 0f
        pts.forEach { minX = min(minX, it.x); maxX = max(maxX, it.x); minZ = min(minZ, it.z); maxZ = max(maxZ, it.z) }
        val span = max(2f, max(maxX - minX, maxZ - minZ) * 1.25f)
        val scale = min(size.width, size.height) / span
        val cx = (minX + maxX) / 2f; val cz = (minZ + maxZ) / 2f
        fun map(x: Float, z: Float) = Offset(center.x + (x - cx) * scale, center.y + (z - cz) * scale)

        // グリッド
        val step = when { span > 40 -> 10f; span > 12 -> 5f; span > 4 -> 1f; else -> 0.5f }
        var g = kotlin.math.floor((cx - span) / step) * step
        while (g < cx + span) { val p = map(g, 0f).x; drawLine(Color(0x12FFFFFF), Offset(p, 0f), Offset(p, size.height), 1f); g += step }
        g = kotlin.math.floor((cz - span) / step) * step
        while (g < cz + span) { val p = map(0f, g).y; drawLine(Color(0x12FFFFFF), Offset(0f, p), Offset(size.width, p), 1f); g += step }
        val o = map(0f, 0f)
        drawCircle(Palette.TextDim, 3.dp.toPx(), o, style = Stroke(1.dp.toPx()))

        if (pts.size >= 2) {
            val path2 = Path().apply { pts.forEachIndexed { i, p -> val m = map(p.x, p.z); if (i == 0) moveTo(m.x, m.y) else lineTo(m.x, m.y) } }
            val brush = Brush.linearGradient(listOf(Palette.Violet, Palette.Cyan), map(pts.first().x, pts.first().z), map(pts.last().x, pts.last().z))
            drawPath(path2, brush, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round), alpha = 0.12f)
            drawPath(path2, brush, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val cur = map(pts.last().x, pts.last().z)
        val col = if (tracking) Palette.Cyan else Palette.Amber
        // 視野方向のくさび（yaw 0 = 画面上方向 = -Z）
        rotate(headingDeg, cur) {
            drawArc(
                Brush.radialGradient(listOf(col.copy(alpha = 0.45f), Color.Transparent), cur, 34.dp.toPx()),
                startAngle = -90f - 28f, sweepAngle = 56f, useCenter = true,
                topLeft = Offset(cur.x - 34.dp.toPx(), cur.y - 34.dp.toPx()), size = Size(68.dp.toPx(), 68.dp.toPx()),
            )
        }
        drawCircle(col.copy(alpha = 0.3f), 9.dp.toPx(), cur)
        drawCircle(col, 4.5.dp.toPx(), cur)
        drawCircle(Color.White, 1.8.dp.toPx(), cur)
        val m = tm.measure("grid ${if (step < 1f) "${(step * 100).toInt()}cm" else "${step.toInt()}m"}", TextStyle(color = Palette.TextFaint, fontSize = 8.sp))
        drawText(m, topLeft = Offset(6.dp.toPx(), size.height - m.size.height - 4.dp.toPx()))
    }
}

/** 角度ゲージ（yaw/pitch/roll） */
@Composable
fun AngleGauge(label: String, deg: Float, range: Float, color: Color, size: Dp = 74.dp) {
    val anim by animateFloatAsState(deg, tween(120), label = "deg")
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
        Canvas(Modifier.size(size)) {
            val st = 5.dp.toPx()
            val tl = Offset(st, st); val sz = Size(this.size.width - st * 2, this.size.height - st * 2)
            drawArc(Color(0x1FFFFFFF), 135f, 270f, false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
            val frac = (anim / range).coerceIn(-1f, 1f)
            val start = 270f
            drawArc(
                Brush.sweepGradient(listOf(color.copy(alpha = 0.4f), color, color.copy(alpha = 0.4f))),
                if (frac >= 0) start else start + 135f * frac, abs(135f * frac), false, tl, sz,
                style = Stroke(st, cap = StrokeCap.Round),
            )
            rotate(135f * frac, center) {
                drawLine(Color.White, Offset(center.x, st * 2.2f), Offset(center.x, st * 3.6f), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(String.format(java.util.Locale.US, "%+.0f°", anim), color = Palette.Text, fontFamily = Palette.Mono, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(label, color = Palette.TextDim, fontSize = 8.sp, letterSpacing = 1.2.sp)
        }
    }
}

/** 画面中央のレティクル */
@Composable
fun Reticle(color: Color, modifier: Modifier = Modifier) {
    val spin by rememberInfiniteTransition(label = "ret")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "r")
    Canvas(modifier) {
        val r = size.minDimension / 2f
        rotate(spin, center) {
            for (i in 0 until 4) {
                drawArc(color.copy(alpha = 0.7f), i * 90f + 12f, 66f, false,
                    Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        drawCircle(color.copy(alpha = 0.25f), r * 0.55f, center, style = Stroke(1.dp.toPx()))
        drawCircle(color, 2.5.dp.toPx(), center)
        tick(color, r)
    }
}

private fun DrawScope.tick(color: Color, r: Float) {
    val l = 6.dp.toPx()
    drawLine(color, Offset(center.x - r - l, center.y), Offset(center.x - r + 2f, center.y), 1.5.dp.toPx())
    drawLine(color, Offset(center.x + r - 2f, center.y), Offset(center.x + r + l, center.y), 1.5.dp.toPx())
}
