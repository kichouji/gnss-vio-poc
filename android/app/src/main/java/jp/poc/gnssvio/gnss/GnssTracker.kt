package jp.poc.gnssvio.gnss

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.core.content.ContextCompat
import jp.poc.gnssvio.data.Band
import jp.poc.gnssvio.data.SatelliteInfo
import jp.poc.gnssvio.data.Telemetry
import kotlinx.coroutines.flow.update

/** LocationManager(GPS_PROVIDER) と GnssStatus から測位・衛星情報を取得する */
class GnssTracker(context: Context) {
    private val lm = context.getSystemService(LocationManager::class.java)
    private val executor = ContextCompat.getMainExecutor(context)
    private var started = false

    private val locationListener = LocationListener { loc: Location ->
        Telemetry.gnss.update {
            it.copy(
                hasFix = true,
                latitude = loc.latitude,
                longitude = loc.longitude,
                altitudeM = loc.altitude,
                horizontalAccuracyM = loc.accuracy,
                verticalAccuracyM = if (loc.hasVerticalAccuracy()) loc.verticalAccuracyMeters else null,
                speedMps = if (loc.hasSpeed()) loc.speed else 0f,
                bearingDeg = if (loc.hasBearing()) loc.bearing else null,
                fixTimeMillis = loc.time,
                fixCount = it.fixCount + 1,
            )
        }
    }

    private val statusCallback = object : GnssStatus.Callback() {
        override fun onFirstFix(ttffMillis: Int) {
            Telemetry.gnss.update { it.copy(ttffMillis = ttffMillis) }
        }

        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val sats = (0 until status.satelliteCount).map { i ->
                SatelliteInfo(
                    constellation = status.getConstellationType(i),
                    svid = status.getSvid(i),
                    cn0DbHz = status.getCn0DbHz(i),
                    usedInFix = status.usedInFix(i),
                    azimuthDeg = status.getAzimuthDegrees(i),
                    elevationDeg = status.getElevationDegrees(i),
                    band = if (status.hasCarrierFrequencyHz(i)) bandOf(status.getCarrierFrequencyHz(i)) else Band.OTHER,
                )
            }
            Telemetry.gnss.update { it.copy(satellites = sats) }
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (started) return
        started = true
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, executor, locationListener)
        lm.registerGnssStatusCallback(executor, statusCallback)
        Telemetry.gnss.update { it.copy(running = true) }
    }

    fun stop() {
        if (!started) return
        started = false
        lm.removeUpdates(locationListener)
        lm.unregisterGnssStatusCallback(statusCallback)
        Telemetry.gnss.update { it.copy(running = false) }
    }

    private fun bandOf(hz: Float): Band = when (hz / 1e6f) {
        in 1550f..1615f -> Band.L1   // L1 / E1 / B1 / G1
        in 1160f..1195f -> Band.L5   // L5 / E5a / B2a
        else -> Band.OTHER
    }
}
