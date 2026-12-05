package jp.poc.gnssvio.ar

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix as GlMatrix
import android.os.SystemClock
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.graphics.asImageBitmap
import com.google.ar.core.Camera
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.NotYetAvailableException
import jp.poc.gnssvio.data.PathPoint
import jp.poc.gnssvio.data.Telemetry
import jp.poc.gnssvio.util.YuvJpeg
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * GL スレッドで ARCore を更新し、
 *  - カメラ映像と特徴点を描画
 *  - VIO の自己位置・姿勢を Telemetry.vio に公開
 *  - 一定間隔でカメラ画像(CPU)を取得して Telemetry.camera に公開
 */
class ArRenderer(private val activity: Activity) : GLSurfaceView.Renderer {

    @Volatile var session: Session? = null
    @Volatile private var resetRequested = false

    private val background = BackgroundRenderer()
    private val pointCloud = PointCloudRenderer()
    private var textureBoundTo: Session? = null
    private var viewportChanged = false
    private var viewW = 0
    private var viewH = 0

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)

    // VIO 軌跡
    private var originX = 0f; private var originY = 0f; private var originZ = 0f
    private var hasOrigin = false
    private val path = ArrayList<PathPoint>()
    private var distance = 0f
    private var lastPublish = 0L

    // FPS
    private var frameCount = 0
    private var fpsWindowStart = 0L
    private var fps = 0f

    // 画像取得
    private val captureIntervalMs = 1000L
    private var lastCapture = 0L
    private val encoder = Executors.newSingleThreadExecutor()

    fun requestResetOrigin() { resetRequested = true }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.02f, 0.03f, 0.05f, 1f)
        background.createOnGlThread()
        pointCloud.createOnGlThread()
        textureBoundTo = null
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewW = width; viewH = height
        viewportChanged = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        if (textureBoundTo !== s) {
            s.setCameraTextureName(background.textureId)
            textureBoundTo = s
            viewportChanged = true
        }
        if (viewportChanged) {
            s.setDisplayGeometry(activity.display?.rotation ?: 0, viewW, viewH)
            viewportChanged = false
        }
        val frame = try { s.update() } catch (e: Exception) {
            Log.w(TAG, "session.update failed", e); return
        }
        background.draw(frame)

        val now = SystemClock.elapsedRealtime()
        countFps(now)

        val camera = frame.camera
        var features = 0
        if (camera.trackingState == TrackingState.TRACKING) {
            camera.getProjectionMatrix(proj, 0, 0.05f, 100f)
            camera.getViewMatrix(view, 0)
            GlMatrix.multiplyMM(mvp, 0, proj, 0, view, 0)
            frame.acquirePointCloud().use { features = pointCloud.draw(it, mvp) }
        }
        updateVio(frame, camera, features, now)
        maybeCapture(frame, now)
    }

    private fun countFps(now: Long) {
        if (fpsWindowStart == 0L) fpsWindowStart = now
        frameCount++
        val dt = now - fpsWindowStart
        if (dt >= 1000) {
            fps = frameCount * 1000f / dt
            frameCount = 0
            fpsWindowStart = now
        }
    }

    private fun updateVio(frame: Frame, camera: Camera, features: Int, now: Long) {
        val tracking = camera.trackingState
        if (tracking == TrackingState.TRACKING) {
            val pose = camera.displayOrientedPose
            if (!hasOrigin || resetRequested) {
                originX = pose.tx(); originY = pose.ty(); originZ = pose.tz()
                hasOrigin = true
                resetRequested = false
                path.clear(); distance = 0f
            }
            val x = pose.tx() - originX
            val y = pose.ty() - originY
            val z = pose.tz() - originZ
            val last = path.lastOrNull()
            if (last == null) {
                path.add(PathPoint(x, z))
            } else {
                val dx = x - last.x; val dz = z - last.z
                val d = sqrt(dx * dx + dz * dz)
                if (d > 0.03f) {
                    distance += d
                    path.add(PathPoint(x, z))
                    if (path.size > 4000) path.removeAt(0)
                }
            }
            if (now - lastPublish < 66) return
            lastPublish = now

            val xa = pose.xAxis; val ya = pose.yAxis; val za = pose.zAxis
            val fx = -za[0]; val fy = -za[1]; val fz = -za[2]
            val yaw = Math.toDegrees(atan2(fx, -fz).toDouble()).toFloat()
            val pitch = Math.toDegrees(asin(fy.coerceIn(-1f, 1f)).toDouble()).toFloat()
            val roll = Math.toDegrees(atan2(-xa[1], ya[1]).toDouble()).toFloat()
            val snapshot = ArrayList(path)
            Telemetry.vio.update {
                it.copy(
                    trackingState = tracking.name,
                    failureReason = null,
                    x = x, y = y, z = z,
                    qx = pose.qx(), qy = pose.qy(), qz = pose.qz(), qw = pose.qw(),
                    yawDeg = yaw, pitchDeg = pitch, rollDeg = roll,
                    path = snapshot,
                    distanceM = distance,
                    featurePoints = features,
                    fps = fps,
                    timestampNs = frame.timestamp,
                )
            }
        } else {
            if (now - lastPublish < 200) return
            lastPublish = now
            if (resetRequested) { hasOrigin = false; resetRequested = false }
            Telemetry.vio.update {
                it.copy(
                    trackingState = tracking.name,
                    failureReason = camera.trackingFailureReason.name.takeIf { r -> r != "NONE" },
                    featurePoints = 0,
                    fps = fps,
                )
            }
        }
    }

    private fun maybeCapture(frame: Frame, now: Long) {
        if (now - lastCapture < captureIntervalMs) return
        try {
            frame.acquireCameraImage().use { img ->
                lastCapture = now
                val w = img.width; val h = img.height
                val nv21 = YuvJpeg.toNv21(img)
                encoder.execute { publishImage(nv21, w, h) }
            }
        } catch (_: NotYetAvailableException) {
            // 次フレームで再試行
        } catch (e: Exception) {
            Log.w(TAG, "acquireCameraImage failed", e)
            lastCapture = now
        }
    }

    private fun publishImage(nv21: ByteArray, w: Int, h: Int) {
        val jpeg = YuvJpeg.nv21ToJpeg(nv21, w, h, 80)
        val raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return
        // センサーは横向き、画面は縦固定なので 90° 回転して表示
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(90f) }, true)
        Telemetry.camera.update {
            it.copy(
                bitmap = rotated.asImageBitmap(),
                width = w, height = h,
                captureCount = it.captureCount + 1,
                jpegBytes = jpeg.size,
                lastCaptureMillis = System.currentTimeMillis(),
                intervalMs = captureIntervalMs,
                jpeg = jpeg,
            )
        }
    }

    fun release() { encoder.shutdown() }

    private companion object { const val TAG = "ArRenderer" }
}
