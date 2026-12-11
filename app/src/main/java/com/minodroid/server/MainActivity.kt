package com.minodroid.server

import androidx.activity.ComponentActivity
import android.content.Context
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Bitmap
import android.graphics.PixelFormat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class MainActivity : ComponentActivity() {
    private lateinit var statusText: TextView
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var httpServer: MinoHttpServer? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null

    private val projectionLauncher =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projection = manager.getMediaProjection(result.resultCode, result.data!!)
                startCapture()
            } else {
                statusText.text = "Capture refusée. Appuie sur Démarrer la capture."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        statusText = TextView(this).apply {
            textSize = 16f
            text = "MINO DROID prêt. Connecte ce téléphone au même Wi-Fi que l'ESP32."
            setPadding(24, 24, 24, 24)
        }
        val captureButton = Button(this).apply {
            text = "Démarrer la capture d'écran"
            setOnClickListener { requestCapture() }
        }
        val accessibilityButton = Button(this).apply {
            text = "Activer le contrôle tactile"
            setOnClickListener {
                startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
            addView(statusText)
            addView(captureButton)
            addView(accessibilityButton)
        }
        setContentView(layout)

        try {
            httpServer = MinoHttpServer(8080)
            httpServer!!.start()
            statusText.text = "Serveur local actif sur le port 8080.\nIP du Note9 : vérifie-la dans les paramètres Wi-Fi.\nPuis démarre la capture."
        } catch (e: Exception) {
            statusText.text = "Erreur serveur : ${e.message}"
        }
    }

    private fun requestCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun startCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)

        val width = 320
        val height = 240
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageThread = HandlerThread("MinoFrameCapture").also { it.start() }
        imageHandler = Handler(imageThread!!.looper)

        imageReader!!.setOnImageAvailableListener({ reader ->
            var image: Image? = null
            try {
                image = reader.acquireLatestImage()
                if (image != null) {
                    val plane = image.planes[0]
                    val buffer: ByteBuffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * width
                    val paddedBitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
                        height,
                        Bitmap.Config.ARGB_8888
                    )
                    buffer.rewind()
                    paddedBitmap.copyPixelsFromBuffer(buffer)
                    val bitmap = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
                    val output = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 55, output)
                    MinoHttpServer.latestFrame = output.toByteArray()
                    paddedBitmap.recycle()
                    bitmap.recycle()
                }
            } catch (_: Exception) {
            } finally {
                image?.close()
            }
        }, imageHandler)

        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                statusText.text = "Capture arrêtée."
                virtualDisplay?.release()
                virtualDisplay = null
            }
        }, imageHandler)

        virtualDisplay = projection?.createVirtualDisplay(
            "MINO_DROID",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            imageHandler
        )
        statusText.text = "Capture active !\nServeur : http://192.168.3.117:8080\nImage : /frame\nContrôle : /touch?x=160&y=120"
    }

    override fun onDestroy() {
        super.onDestroy()
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        httpServer?.stop()
        imageThread?.quitSafely()
    }
}
