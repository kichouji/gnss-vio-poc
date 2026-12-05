package jp.poc.gnssvio

import android.Manifest
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import jp.poc.gnssvio.ar.ArRenderer
import jp.poc.gnssvio.gnss.GnssTracker
import jp.poc.gnssvio.net.MqttLink
import androidx.lifecycle.lifecycleScope
import jp.poc.gnssvio.ui.AppTheme
import jp.poc.gnssvio.ui.MainScreen
import jp.poc.gnssvio.ui.PermissionScreen

class MainActivity : ComponentActivity() {

    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: ArRenderer
    private lateinit var gnss: GnssTracker
    private lateinit var link: MqttLink
    private var session: Session? = null
    private var installRequested = false
    private var running = false

    private val permissionsGranted = mutableStateOf(false)
    private val arError = mutableStateOf<String?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionsGranted.value = result.values.all { it }
        if (permissionsGranted.value) startAll()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        renderer = ArRenderer(this)
        glView = GLSurfaceView(this).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setWillNotDraw(false)
        }
        gnss = GnssTracker(this)
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        link = MqttLink(applicationContext, lifecycleScope, version).also { it.start() }
        permissionsGranted.value = REQUIRED.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

        setContent {
            AppTheme {
                if (permissionsGranted.value) {
                    MainScreen(
                        glView = glView,
                        arError = arError.value,
                        onResetOrigin = { renderer.requestResetOrigin() },
                        onLinkConfig = { link.updateConfig(it) },
                    )
                } else {
                    PermissionScreen(onRequest = { permissionLauncher.launch(REQUIRED) })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (permissionsGranted.value) startAll()
    }

    override fun onPause() {
        super.onPause()
        gnss.stop()
        if (running) {
            glView.onPause()
            session?.pause()
            running = false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        link.stop()
        session?.close()
        session = null
        renderer.release()
    }

    private fun startAll() {
        if (running) return
        gnss.start()
        if (!ensureSession()) return
        try {
            session?.resume()
        } catch (e: CameraNotAvailableException) {
            arError.value = "カメラを開けませんでした"
            session = null
            return
        }
        glView.onResume()
        running = true
    }

    /** ARCore のインストール確認とセッション生成。準備できたら true */
    private fun ensureSession(): Boolean {
        if (session != null) return true
        return try {
            when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                    installRequested = true
                    false
                }
                ArCoreApk.InstallStatus.INSTALLED -> {
                    val s = Session(this)
                    s.configure(Config(s).apply {
                        focusMode = Config.FocusMode.AUTO
                        updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                        planeFindingMode = Config.PlaneFindingMode.DISABLED
                        lightEstimationMode = Config.LightEstimationMode.DISABLED
                    })
                    session = s
                    renderer.session = s
                    arError.value = null
                    true
                }
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "ARCore init failed", e)
            arError.value = "ARCore を初期化できません: ${e.javaClass.simpleName}"
            false
        }
    }

    private companion object {
        val REQUIRED = arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
}
