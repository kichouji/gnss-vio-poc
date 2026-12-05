package jp.poc.gnssvio.ui

import android.opengl.GLSurfaceView
import android.view.ViewGroup
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import jp.poc.gnssvio.data.Band
import jp.poc.gnssvio.data.CameraState
import jp.poc.gnssvio.data.GnssState
import jp.poc.gnssvio.data.AwsInfo
import jp.poc.gnssvio.data.LinkConfig
import jp.poc.gnssvio.data.LinkMode
import jp.poc.gnssvio.data.LinkState
import jp.poc.gnssvio.data.LinkStatus
import jp.poc.gnssvio.data.Telemetry
import jp.poc.gnssvio.data.VioState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun f(fmt: String, vararg a: Any?) = String.format(Locale.US, fmt, *a)

@Composable
fun MainScreen(glView: GLSurfaceView, arError: String?, onResetOrigin: () -> Unit, onLinkConfig: (LinkConfig) -> Unit) {
    val gnss by Telemetry.gnss.collectAsState()
    val vio by Telemetry.vio.collectAsState()
    val cam by Telemetry.camera.collectAsState()
    val link by Telemetry.link.collectAsState()
    val linkCfg by Telemetry.linkConfig.collectAsState()
    val awsInfo by Telemetry.aws.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }

    val tracking = vio.trackingState == "TRACKING"
    val gnssLive = gnss.hasFix && now - gnss.fixTimeMillis < 5000
    val camLive = cam.captureCount > 0 && now - cam.lastCaptureMillis < 3000

    Box(Modifier.fillMaxSize().background(Palette.Bg)) {
        AndroidView(
            factory = { (glView.parent as? ViewGroup)?.removeView(glView); glView },
            modifier = Modifier.fillMaxSize(),
        )
        // 上下のスクリム
        Box(Modifier.fillMaxWidth().height(200.dp).background(Brush.verticalGradient(listOf(Color(0xE605070D), Color.Transparent))))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.35f to Color.Transparent, 0.62f to Color(0xCC05070D), 1f to Palette.Bg)
            )
        )

        // レティクル（カメラ領域の中央）
        val reticleColor by animateColorAsState(if (tracking) Palette.Cyan else Palette.Amber, label = "rc")
        Reticle(reticleColor, Modifier.align(Alignment.TopCenter).padding(top = 170.dp).size(84.dp))

        Column(Modifier.fillMaxSize()) {
            Header(gnss, vio, cam, link, linkCfg, gnssLive, tracking, camLive)
            if (arError != null) ErrorBanner(arError)
            if (!tracking && vio.failureReason != null) HintBanner(trackingHint(vio.failureReason))
            Spacer(Modifier.weight(1f))
            BottomPanel(gnss, vio, cam, link, linkCfg, awsInfo, now, onResetOrigin, onLinkConfig)
        }
    }
}

@Composable
private fun Header(gnss: GnssState, vio: VioState, cam: CameraState, link: LinkState, linkCfg: LinkConfig, gnssLive: Boolean, tracking: Boolean, camLive: Boolean) {
    Column(Modifier.statusBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(9.dp))
                    .background(Brush.linearGradient(listOf(Palette.Violet, Palette.Cyan))),
                contentAlignment = Alignment.Center,
            ) { Text("◎", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("GNSS × VIO", color = Palette.Text, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
                Text(if (linkCfg.mode == LinkMode.AWS) "POCO X7 Pro · STEP 3 · AWS IoT" else "POCO X7 Pro · STEP 2 · LAN", color = Palette.TextDim, fontSize = 10.sp, letterSpacing = 0.8.sp)
            }
            StatusPill("MQTT", linkLabel(link.status), linkColor(link.status), link.status == LinkStatus.CONNECTED)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val used = gnss.satellites.filter { it.usedInFix }.distinctBy { it.constellation to it.svid }.size
            StatusPill("GNSS", if (gnssLive) "${used} SV" else "SEARCH", Palette.Mint, gnssLive, Modifier.weight(1.1f))
            StatusPill("VIO", if (tracking) f("%.0f fps", vio.fps) else vio.trackingState.take(6), Palette.Cyan, tracking, Modifier.weight(1f))
            StatusPill("CAM", if (camLive) "#${cam.captureCount}" else "—", Palette.Violet, camLive, Modifier.weight(0.9f))
        }
    }
}

@Composable
private fun ErrorBanner(msg: String) {
    Text(msg, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
        .glass(RoundedCornerShape(12.dp), Color(0xCC5A1020)).padding(10.dp).fillMaxWidth())
}

@Composable
private fun HintBanner(msg: String) {
    Text(msg, color = Palette.Amber, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
        .glass(RoundedCornerShape(12.dp)).padding(10.dp))
}

private fun trackingHint(reason: String?) = when (reason) {
    "INSUFFICIENT_FEATURES" -> "特徴が少ない場所です。模様のある方向へ向けてください"
    "INSUFFICIENT_LIGHT" -> "暗すぎます。明るい場所で使ってください"
    "EXCESSIVE_MOTION" -> "動きが速すぎます。ゆっくり動かしてください"
    "CAMERA_UNAVAILABLE" -> "カメラが他のアプリで使用中です"
    else -> "端末をゆっくり左右に動かして初期化してください"
}

private val Tabs = listOf("GNSS", "VIO", "CAMERA", "LINK")
private val TabColors = listOf(Palette.Mint, Palette.Cyan, Palette.Violet, Palette.Amber)

@Composable
private fun BottomPanel(
    gnss: GnssState, vio: VioState, cam: CameraState, link: LinkState, linkCfg: LinkConfig, awsInfo: AwsInfo?, now: Long,
    onResetOrigin: () -> Unit, onLinkConfig: (LinkConfig) -> Unit,
) {
    val pager = rememberPagerState { Tabs.size }
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 10.dp)
            .glass().padding(top = 10.dp)
    ) {
        // セグメントタブ
        BoxWithConstraints(
            Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(38.dp)
                .clip(CircleShape).background(Color(0x14FFFFFF))
        ) {
            val w = maxWidth / Tabs.size
            val pos = pager.currentPage + pager.currentPageOffsetFraction
            val idx = pos.toInt().coerceIn(0, Tabs.lastIndex)
            Box(
                Modifier.offset(x = w * pos).width(w).fillMaxSize().padding(3.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(TabColors[idx].copy(alpha = 0.35f), TabColors[idx].copy(alpha = 0.12f))))
            )
            Row(Modifier.fillMaxSize()) {
                Tabs.forEachIndexed { i, t ->
                    Box(
                        Modifier.weight(1f).fillMaxSize().clickable(remember { MutableInteractionSource() }, null) {
                            scope.launch { pager.animateScrollToPage(i) }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(t, color = if (pager.currentPage == i) Palette.Text else Palette.TextDim,
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1)
                    }
                }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().height(400.dp)) { page ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
                when (page) {
                    0 -> GnssPage(gnss, now)
                    1 -> VioPage(vio, onResetOrigin)
                    2 -> CameraPage(cam, now)
                    else -> LinkPage(linkCfg, link, awsInfo, now, onLinkConfig)
                }
            }
        }
    }
}

@Composable
private fun GnssPage(g: GnssState, now: Long) {
    val distinct = g.satellites.distinctBy { it.constellation to it.svid }
    val used = g.satellites.filter { it.usedInFix }.distinctBy { it.constellation to it.svid }
    val l5 = g.satellites.count { it.band == Band.L5 && it.usedInFix }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Caption("Latitude")
            Text(if (g.hasFix) f("%.7f°", g.latitude) else "--.-------°", color = Palette.Text, fontFamily = Palette.Mono, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Caption("Longitude")
            Text(if (g.hasFix) f("%.7f°", g.longitude) else "---.-------°", color = Palette.Text, fontFamily = Palette.Mono, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        AccuracyBadge(g)
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("Alt", if (g.hasFix) f("%.1f", g.altitudeM) else "—", "m", Palette.Mint, Modifier.weight(1f))
        MetricTile("Speed", if (g.hasFix) f("%.1f", g.speedMps * 3.6f) else "—", "km/h", Palette.Cyan, Modifier.weight(1f))
        MetricTile("TTFF", g.ttffMillis?.let { f("%.1f", it / 1000f) } ?: "—", "s", Palette.Amber, Modifier.weight(1f))
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        SkyPlot(g.satellites, Modifier.size(170.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Caption("Sats used/seen")
            Text("${used.size} / ${distinct.size}", color = Palette.Text, fontFamily = Palette.Mono, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("L5/E5a 使用中: $l5", color = Palette.TextDim, fontSize = 10.sp)
            Spacer(Modifier.height(2.dp))
            distinct.groupBy { it.constellation }.toList().sortedByDescending { it.second.size }.forEach { (type, list) ->
                val u = used.count { it.constellation == type }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.constellationColor(type)))
                    Spacer(Modifier.width(6.dp))
                    Text(Palette.constellationName(type), color = Palette.Text, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    Text("$u/${list.size}", color = Palette.TextDim, fontSize = 11.sp, fontFamily = Palette.Mono)
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Caption("Signal strength  C/N0 dB-Hz")
    Spacer(Modifier.height(6.dp))
    Cn0Bars(g.satellites, Modifier.fillMaxWidth().height(80.dp))
    Spacer(Modifier.height(6.dp))
    Text(
        if (g.hasFix) "最終更新 ${(now - g.fixTimeMillis).coerceAtLeast(0) / 1000}s 前 · ${g.fixCount} fixes" else "衛星を捕捉中… 屋外か窓際で試してください",
        color = Palette.TextFaint, fontSize = 10.sp,
    )
}

@Composable
private fun AccuracyBadge(g: GnssState) {
    val acc = g.horizontalAccuracyM
    val col = when { !g.hasFix -> Palette.TextFaint; acc < 5 -> Palette.Mint; acc < 15 -> Palette.Amber; else -> Palette.Rose }
    Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val frac = if (g.hasFix) (1f - (acc / 30f)).coerceIn(0.05f, 1f) else 0f
            val st = 6.dp.toPx()
            drawArc(Color(0x1FFFFFFF), -90f, 360f, false, androidx.compose.ui.geometry.Offset(st, st),
                androidx.compose.ui.geometry.Size(size.width - 2 * st, size.height - 2 * st), style = androidx.compose.ui.graphics.drawscope.Stroke(st))
            drawArc(Brush.sweepGradient(listOf(col.copy(alpha = 0.3f), col, col.copy(alpha = 0.3f))), -90f, 360f * frac, false,
                androidx.compose.ui.geometry.Offset(st, st), androidx.compose.ui.geometry.Size(size.width - 2 * st, size.height - 2 * st),
                style = androidx.compose.ui.graphics.drawscope.Stroke(st, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (g.hasFix) f("±%.1f", acc) else "—", color = Palette.Text, fontFamily = Palette.Mono, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("m", color = Palette.TextDim, fontSize = 9.sp)
        }
    }
}

@Composable
private fun VioPage(v: VioState, onResetOrigin: () -> Unit) {
    val tracking = v.trackingState == "TRACKING"
    Row {
        TrajectoryView(v.path, v.yawDeg, tracking, Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(18.dp)).background(Color(0x0FFFFFFF)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MetricTile("X", f("%+.2f", v.x), "m", Palette.Rose)
            MetricTile("Y", f("%+.2f", v.y), "m", Palette.Mint)
            MetricTile("Z", f("%+.2f", v.z), "m", Palette.Cyan)
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        AngleGauge("YAW", v.yawDeg, 180f, Palette.Cyan)
        AngleGauge("PITCH", v.pitchDeg, 90f, Palette.Violet)
        AngleGauge("ROLL", v.rollDeg, 180f, Palette.Amber)
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("Distance", f("%.2f", v.distanceM), "m", Palette.Cyan, Modifier.weight(1f))
        MetricTile("Features", "${v.featurePoints}", "pts", Palette.Violet, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Text(f("q = (%.3f, %.3f, %.3f, %.3f)", v.qx, v.qy, v.qz, v.qw), color = Palette.TextFaint, fontFamily = Palette.Mono, fontSize = 10.sp)
    Spacer(Modifier.height(10.dp))
    Box(
        Modifier.fillMaxWidth().height(42.dp).clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(Palette.Violet.copy(alpha = 0.55f), Palette.Cyan.copy(alpha = 0.55f))))
            .clickable { onResetOrigin() },
        contentAlignment = Alignment.Center,
    ) { Text("原点をリセット", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}

@Composable
private fun CameraPage(c: CameraState, now: Long) {
    Row {
        Box(
            Modifier.width(168.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = c.bitmap
            if (bmp != null) {
                Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Row(
                    Modifier.align(Alignment.TopStart).padding(8.dp).glass(CircleShape, Color(0x99000000)).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PulseDot(Palette.Rose, now - c.lastCaptureMillis < 3000, 5.dp)
                    Spacer(Modifier.width(5.dp))
                    Text("LIVE", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            } else {
                Text("画像待ち…", color = Palette.TextDim, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MetricTile("Resolution", if (c.width > 0) "${c.width}×${c.height}" else "—", "", Palette.Violet)
            MetricTile("Captured", "${c.captureCount}", "frames", Palette.Cyan)
            MetricTile("JPEG", if (c.jpegBytes > 0) f("%.1f", c.jpegBytes / 1024f) else "—", "KB", Palette.Amber)
            MetricTile("Interval", f("%.1f", c.intervalMs / 1000f), "s", Palette.Mint)
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        if (c.lastCaptureMillis > 0) "最終取得 " + SimpleDateFormat("HH:mm:ss", Locale.JAPAN).format(Date(c.lastCaptureMillis)) else "",
        color = Palette.TextDim, fontSize = 11.sp, fontFamily = Palette.Mono,
    )
    Spacer(Modifier.height(4.dp))
    Text("ARCore のカメラフレーム（CPU 画像）から一定間隔で取得し、JPEG に圧縮しています。LINK タブで送信を開始すると、この JPEG を MQTT で PC に送ります。",
        color = Palette.TextFaint, fontSize = 10.sp, lineHeight = 14.sp)
}
