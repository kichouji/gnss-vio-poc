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
)

/** センサー層 → UI層 の受け渡し口（STEP 2 以降は送信層もここを購読する） */
object Telemetry {
    val gnss = MutableStateFlow(GnssState())
    val vio = MutableStateFlow(VioState())
    val camera = MutableStateFlow(CameraState())
}
