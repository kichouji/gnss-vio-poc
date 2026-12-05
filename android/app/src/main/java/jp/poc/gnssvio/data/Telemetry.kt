package jp.poc.gnssvio.data

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow

/** 1衛星・1周波数ぶんの観測情報 */
data class SatelliteInfo(
    val constellation: Int,
    val svid: Int,
    val cn0DbHz: Float,
    val usedInFix: Boolean,
    val azimuthDeg: Float,
    val elevationDeg: Float,
    val band: Band,
)

enum class Band { L1, L5, OTHER }

data class GnssState(
    val running: Boolean = false,
    val hasFix: Boolean = false,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val altitudeM: Double = 0.0,
    val horizontalAccuracyM: Float = 0f,
    val verticalAccuracyM: Float? = null,
    val speedMps: Float = 0f,
    val bearingDeg: Float? = null,
    val fixTimeMillis: Long = 0L,
    val ttffMillis: Int? = null,
    val fixCount: Int = 0,
    val satellites: List<SatelliteInfo> = emptyList(),
)

data class PathPoint(val x: Float, val z: Float)

data class VioState(
    val trackingState: String = "INIT",
    val failureReason: String? = null,
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val qx: Float = 0f,
    val qy: Float = 0f,
    val qz: Float = 0f,
    val qw: Float = 1f,
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val path: List<PathPoint> = emptyList(),
    val distanceM: Float = 0f,
    val featurePoints: Int = 0,
    val fps: Float = 0f,
    val timestampNs: Long = 0L,
)

data class CameraState(
    val bitmap: ImageBitmap? = null,
    val width: Int = 0,
    val height: Int = 0,
    val captureCount: Int = 0,
    val jpegBytes: Int = 0,
    val lastCaptureMillis: Long = 0L,
    val intervalMs: Long = 1000L,
    /** 送信用の最新 JPEG（センサー向きのまま。表示用は bitmap を使う） */
    val jpeg: ByteArray? = null,
    val sensorRotationDeg: Int = 90,
)

enum class LinkMode { LAN, AWS }

data class LinkConfig(
    val mode: LinkMode = LinkMode.LAN,
    /** LAN の Mosquitto を動かしている PC の IP。初期値は空で、LINK タブで入力する */
    val host: String = "",
    val port: Int = 1883,
    val deviceId: String = "poco-x7pro",
    /** AWS IoT Core のポート（8883 か、ALPN を使う 443） */
    val awsPort: Int = 8883,
    val enabled: Boolean = false,
)

/** アプリに同梱された AWS IoT 接続情報（null なら未同梱） */
data class AwsInfo(val endpoint: String, val deviceId: String)

enum class LinkStatus { OFF, CONNECTING, CONNECTED, ERROR }

data class LinkState(
    val status: LinkStatus = LinkStatus.OFF,
    val sentGnss: Long = 0,
    val sentVio: Long = 0,
    val sentImage: Long = 0,
    val bytesSent: Long = 0,
    val kbps: Float = 0f,
    val connectedSinceMillis: Long = 0,
    val lastError: String? = null,
)

/** センサー層 → UI層 の受け渡し口（STEP 2 以降は送信層もここを購読する） */
object Telemetry {
    val gnss = MutableStateFlow(GnssState())
    val vio = MutableStateFlow(VioState())
    val camera = MutableStateFlow(CameraState())
    val linkConfig = MutableStateFlow(LinkConfig())
    val aws = MutableStateFlow<AwsInfo?>(null)
    val link = MutableStateFlow(LinkState())
}
