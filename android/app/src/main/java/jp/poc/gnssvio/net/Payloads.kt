package jp.poc.gnssvio.net

import android.os.Build
import android.util.Base64
import jp.poc.gnssvio.data.CameraState
import jp.poc.gnssvio.data.GnssState
import jp.poc.gnssvio.data.VioState
import jp.poc.gnssvio.ui.Palette
import org.json.JSONArray
import org.json.JSONObject

/**
 * MQTT ペイロード（JSON）。トピックは gnssvio/<deviceId>/<type>。
 * 項目の意味は docs/MQTT.md を参照。
 */
object Payloads {
    const val SCHEMA = 1

    private fun base(type: String, device: String, seq: Long) = JSONObject()
        .put("v", SCHEMA).put("type", type).put("device", device)
        .put("seq", seq).put("t", System.currentTimeMillis())

    private fun num(v: Float): Any = if (v.isFinite()) v.toDouble() else JSONObject.NULL
    private fun num(v: Double): Any = if (v.isFinite()) v else JSONObject.NULL

    fun gnss(device: String, seq: Long, g: GnssState): JSONObject {
        val fix = if (!g.hasFix) JSONObject.NULL else JSONObject()
            .put("lat", g.latitude).put("lon", g.longitude).put("alt", num(g.altitudeM))
            .put("hacc", num(g.horizontalAccuracyM))
            .put("vacc", g.verticalAccuracyM?.let { num(it) } ?: JSONObject.NULL)
            .put("speed", num(g.speedMps))
            .put("bearing", g.bearingDeg?.let { num(it) } ?: JSONObject.NULL)
            .put("time", g.fixTimeMillis)
        val sats = JSONArray()
        g.satellites.forEach { s ->
            sats.put(
                JSONObject()
                    .put("c", Palette.constellationName(s.constellation))
                    .put("svid", s.svid).put("band", s.band.name)
                    .put("cn0", num(s.cn0DbHz)).put("used", s.usedInFix)
                    .put("az", num(s.azimuthDeg)).put("el", num(s.elevationDeg))
            )
        }
        return base("gnss", device, seq)
            .put("fix", fix)
            .put("ttff_ms", g.ttffMillis ?: JSONObject.NULL)
            .put("sats", sats)
    }

    fun vio(device: String, seq: Long, v: VioState): JSONObject = base("vio", device, seq)
        .put("ts_ns", v.timestampNs)
        .put("tracking", v.trackingState)
        .put("failure", v.failureReason ?: JSONObject.NULL)
        .put("pos", JSONArray().put(num(v.x)).put(num(v.y)).put(num(v.z)))
        .put("quat", JSONArray().put(num(v.qx)).put(num(v.qy)).put(num(v.qz)).put(num(v.qw)))
        .put("ypr", JSONArray().put(num(v.yawDeg)).put(num(v.pitchDeg)).put(num(v.rollDeg)))
        .put("dist", num(v.distanceM))
        .put("features", v.featurePoints)
        .put("fps", num(v.fps))

    fun image(device: String, seq: Long, c: CameraState, jpeg: ByteArray): JSONObject = base("image", device, seq)
        .put("captured_t", c.lastCaptureMillis)
        .put("w", c.width).put("h", c.height)
        .put("rot", c.sensorRotationDeg)
        .put("format", "jpeg")
        .put("jpeg_b64", Base64.encodeToString(jpeg, Base64.NO_WRAP))

    fun status(device: String, online: Boolean, appVersion: String): JSONObject = JSONObject()
        .put("v", SCHEMA).put("type", "status").put("device", device)
        .put("t", System.currentTimeMillis())
        .put("online", online)
        .put("app", appVersion)
        .put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
        .put("android", Build.VERSION.RELEASE)
}
