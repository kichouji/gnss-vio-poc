package jp.poc.gnssvio.net

import android.content.Context
import android.os.SystemClock
import android.util.Log
import jp.poc.gnssvio.data.LinkConfig
import jp.poc.gnssvio.data.LinkStatus
import jp.poc.gnssvio.data.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.update
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject

/**
 * Telemetry を購読して MQTT Broker へ送信する。
 *  - gnss : 1 Hz
 *  - vio  : 10 Hz（トラッキング中のみ）
 *  - image: 撮影ごと（1 秒間隔）
 *  - status: 接続時に online（retain）、切断時／異常切断時(LWT) に offline
 */
class MqttLink(context: Context, private val scope: CoroutineScope, private val appVersion: String) {

    private val prefs = context.getSharedPreferences("link", Context.MODE_PRIVATE)
    @Volatile private var client: MqttClient? = null
    @Volatile private var activeConfig: LinkConfig? = null
    private var jobs = emptyList<Job>()
    private var seqGnss = 0L
    private var seqVio = 0L
    private var seqImage = 0L

    init {
        Telemetry.linkConfig.value = LinkConfig(
            host = prefs.getString("host", null) ?: LinkConfig().host,
            port = prefs.getInt("port", LinkConfig().port),
            deviceId = prefs.getString("deviceId", null) ?: LinkConfig().deviceId,
            enabled = prefs.getBoolean("enabled", false),
        )
    }

    fun updateConfig(cfg: LinkConfig) {
        prefs.edit().putString("host", cfg.host).putInt("port", cfg.port)
            .putString("deviceId", cfg.deviceId).putBoolean("enabled", cfg.enabled).apply()
        Telemetry.linkConfig.value = cfg
    }

    fun start() {
        if (jobs.isNotEmpty()) return
        jobs = listOf(
            scope.launch(Dispatchers.IO) { connectionLoop() },
            scope.launch(Dispatchers.IO) { gnssLoop() },
            scope.launch(Dispatchers.IO) { vioLoop() },
            scope.launch(Dispatchers.IO) { imageLoop() },
            scope.launch(Dispatchers.IO) { rateLoop() },
        )
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        Thread { disconnect(graceful = true) }.start()
    }

    private fun topic(cfg: LinkConfig, type: String) = "gnssvio/${cfg.deviceId}/$type"

    // ---- 接続管理 ---------------------------------------------------------

    private suspend fun connectionLoop() {
        while (scope.isActive) {
            val cfg = Telemetry.linkConfig.value
            val c = client
            when {
                !cfg.enabled -> if (c != null) disconnect(graceful = true) else setStatus(LinkStatus.OFF)
                c != null && cfg != activeConfig -> disconnect(graceful = true)   // 設定変更 → 再接続
                c == null || !c.isConnected -> connect(cfg)
            }
            delay(2000)
        }
    }

    private fun connect(cfg: LinkConfig) {
        client?.let { runCatching { it.close(true) } }
        client = null
        setStatus(LinkStatus.CONNECTING)
        try {
            val c = MqttClient("tcp://${cfg.host}:${cfg.port}", "gnssvio-${cfg.deviceId}", MemoryPersistence())
            c.setCallback(object : MqttCallback {
                override fun connectionLost(cause: Throwable?) {
                    Telemetry.link.update { it.copy(status = LinkStatus.ERROR, lastError = "切断: ${cause?.message ?: "unknown"}") }
                }
                override fun messageArrived(topic: String?, message: MqttMessage?) {}
                override fun deliveryComplete(token: IMqttDeliveryToken?) {}
            })
            val opts = MqttConnectOptions().apply {
                isCleanSession = true
                connectionTimeout = 5
                keepAliveInterval = 20
                maxInflight = 64
                setWill(topic(cfg, "status"), Payloads.status(cfg.deviceId, false, appVersion).toString().toByteArray(), 1, true)
            }
            c.connect(opts)
            client = c
            activeConfig = cfg
            c.publish(topic(cfg, "status"), Payloads.status(cfg.deviceId, true, appVersion).toString().toByteArray(), 1, true)
            Telemetry.link.update {
                it.copy(status = LinkStatus.CONNECTED, connectedSinceMillis = System.currentTimeMillis(), lastError = null)
            }
        } catch (e: Exception) {
            Log.w(TAG, "connect failed", e)
            Telemetry.link.update { it.copy(status = LinkStatus.ERROR, lastError = "接続失敗: ${e.message ?: e.javaClass.simpleName}") }
        }
    }

    private fun disconnect(graceful: Boolean) {
        val c = client ?: return
        val cfg = activeConfig
        client = null
        activeConfig = null
        runCatching {
            if (graceful && c.isConnected && cfg != null) {
                c.publish(topic(cfg, "status"), Payloads.status(cfg.deviceId, false, appVersion).toString().toByteArray(), 1, true)
            }
            c.disconnect(1000)
        }
        runCatching { c.close(true) }
        setStatus(LinkStatus.OFF)
    }

    private fun setStatus(s: LinkStatus) = Telemetry.link.update { if (it.status == s) it else it.copy(status = s) }

    // ---- 送信 -------------------------------------------------------------

    private fun send(type: String, json: JSONObject): Boolean {
        val c = client ?: return false
        val cfg = activeConfig ?: return false
        if (!c.isConnected) return false
        val bytes = json.toString().toByteArray()
        return try {
            c.publish(topic(cfg, type), bytes, 0, false)
            Telemetry.link.update {
                when (type) {
                    "gnss" -> it.copy(sentGnss = it.sentGnss + 1, bytesSent = it.bytesSent + bytes.size)
                    "vio" -> it.copy(sentVio = it.sentVio + 1, bytesSent = it.bytesSent + bytes.size)
                    else -> it.copy(sentImage = it.sentImage + 1, bytesSent = it.bytesSent + bytes.size)
                }
            }
            true
        } catch (e: Exception) {
            Telemetry.link.update { it.copy(lastError = "送信失敗: ${e.message ?: e.javaClass.simpleName}") }
            false
        }
    }

    private suspend fun gnssLoop() {
        while (scope.isActive) {
            val g = Telemetry.gnss.value
            if (g.running && (g.hasFix || g.satellites.isNotEmpty())) {
                val id = activeConfig?.deviceId
                if (id != null) send("gnss", Payloads.gnss(id, ++seqGnss, g))
            }
            delay(1000)
        }
    }

    private suspend fun vioLoop() {
        var lastTs = 0L
        while (scope.isActive) {
            val v = Telemetry.vio.value
            val id = activeConfig?.deviceId
            if (id != null && v.timestampNs != lastTs && v.trackingState == "TRACKING") {
                lastTs = v.timestampNs
                send("vio", Payloads.vio(id, ++seqVio, v))
            }
            delay(100)
        }
    }

    private suspend fun imageLoop() {
        Telemetry.camera.distinctUntilChangedBy { it.captureCount }.collect { c ->
            val jpeg = c.jpeg ?: return@collect
            val id = activeConfig?.deviceId ?: return@collect
            send("image", Payloads.image(id, ++seqImage, c, jpeg))
        }
    }

    private suspend fun rateLoop() {
        var lastBytes = Telemetry.link.value.bytesSent
        var lastT = SystemClock.elapsedRealtime()
        while (scope.isActive) {
            delay(1000)
            val now = SystemClock.elapsedRealtime()
            val b = Telemetry.link.value.bytesSent
            val kbps = (b - lastBytes) * 8f / 1000f / ((now - lastT) / 1000f)
            lastBytes = b; lastT = now
            Telemetry.link.update { it.copy(kbps = kbps) }
        }
    }

    private companion object { const val TAG = "MqttLink" }
}
