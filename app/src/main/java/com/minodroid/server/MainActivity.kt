
package com.minodroid.server

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import android.content.Intent
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Bitmap
import android.graphics.PixelFormat
import java.io.ByteArrayOutputStream
import java.security.SecureRandom

class MainActivity : ComponentActivity() {

    private lateinit var statusText: TextView
    private lateinit var tokenText: TextView

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var httpServer: MinoHttpServer? = null

    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null

    private lateinit var accessToken: String

    private var frameCount = 0

    private val projectionLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            if (result.resultCode != RESULT_OK || result.data == null) {
                statusText.text = "Autorisation de capture refusee."
                return@registerForActivityResult
            }

            statusText.text = "Autorisation acceptee. Initialisation..."

            try {
                val manager = getSystemService(
                    Context.MEDIA_PROJECTION_SERVICE
                ) as MediaProjectionManager

                projection = manager.getMediaProjection(
                    result.resultCode,
                    result.data!!
                )

                if (projection == null) {
                    statusText.text = "ERREUR : MediaProjection null."
                    return@registerForActivityResult
                }

                startCapture()

            } catch (e: Exception) {
                android.util.Log.e("MINO_DROID", "Projection error", e)
                statusText.text = "ERREUR projection : ${e.message}"
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        accessToken = getOrCreateAccessToken()

        statusText = TextView(this).apply {
            textSize = 16f
            text = "MINO DROID pret."
            setPadding(20, 20, 20, 12)
        }

        tokenText = TextView(this).apply {
            textSize = 22f
            setPadding(20, 12, 20, 20)
            text = "CODE ESP32 : $accessToken"
            setTextIsSelectable(true)
        }

        val captureButton = Button(this).apply {
            text = "Demarrer la capture d'ecran"
            setOnClickListener {
                requestCapture()
            }
        }

        val accessibilityButton = Button(this).apply {
            text = "Activer le controle tactile"
            setOnClickListener {
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
                    )
                )
            }
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 12, 12, 12)

            addView(statusText)
            addView(tokenText)
            addView(captureButton)
            addView(accessibilityButton)
        }

        setContentView(layout)

        try {
            httpServer = MinoHttpServer(8080, accessToken)
            httpServer!!.start()

            statusText.text =
                "Serveur actif sur le port 8080. Capture non demarree."

        } catch (e: Exception) {
            statusText.text = "Erreur serveur : ${e.message}"
        }
    }

    private fun getOrCreateAccessToken(): String {

        val prefs = getSharedPreferences(
            "mino_security",
            Context.MODE_PRIVATE
        )

        val savedToken = prefs.getString("access_token", null)

        if (!savedToken.isNullOrBlank()) {
            return savedToken
        }

        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()

        val newToken = buildString {
            repeat(8) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }

        val saved = prefs.edit()
            .putString("access_token", newToken)
            .commit()

        if (!saved) {
            throw IllegalStateException("Sauvegarde du token impossible.")
        }

        return newToken
    }

    private fun requestCapture() {

        try {
            statusText.text = "Attente de l'autorisation Android..."

            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            projectionLauncher.launch(
                manager.createScreenCaptureIntent()
            )

        } catch (e: Exception) {
            statusText.text = "Erreur autorisation : ${e.message}"
        }
    }

    private fun startCapture() {

        try {
            // Nettoyage d'une ancienne capture
            virtualDisplay?.release()
            imageReader?.close()

            virtualDisplay = null
            imageReader = null

            MinoHttpServer.latestFrame = null
            frameCount = 0

            val metrics = android.util.DisplayMetrics()

            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.getRealMetrics(metrics)

            val width = 320
            val height = 240

            imageReader = ImageReader.newInstance(
                width,
                height,
                PixelFormat.RGBA_8888,
                3
            )

            imageThread = HandlerThread("MinoFrameCapture").also {
                it.start()
            }

            imageHandler = Handler(imageThread!!.looper)

            imageReader!!.setOnImageAvailableListener({ reader ->

                var image: Image? = null
                var paddedBitmap: Bitmap? = null
                var bitmap: Bitmap? = null

                try {
                    image = reader.acquireLatestImage()

                    if (image == null) {
                        return@setOnImageAvailableListener
                    }

                    val plane = image.planes[0]
                    val buffer = plane.buffer

                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride

                    val paddedWidth =
                        rowStride / pixelStride

                    paddedBitmap = Bitmap.createBitmap(
                        paddedWidth,
                        height,
                        Bitmap.Config.ARGB_8888
                    )

                    buffer.rewind()
                    paddedBitmap.copyPixelsFromBuffer(buffer)

                    bitmap = Bitmap.createBitmap(
                        paddedBitmap,
                        0,
                        0,
                        width,
                        height
                    )

                    val output = ByteArrayOutputStream()

                    val success = bitmap.compress(
                        Bitmap.CompressFormat.JPEG,
                        60,
                        output
                    )

                    if (!success) {
                        throw IllegalStateException("Compression JPEG echouee")
                    }

                    val jpeg = output.toByteArray()

                    if (jpeg.isNotEmpty()) {
                        MinoHttpServer.latestFrame = jpeg

                        frameCount++

                        if (frameCount == 1 || frameCount % 30 == 0) {
                            runOnUiThread {
                                statusText.text =
                                    "CAPTURE ACTIVE | Images : $frameCount"
                            }
                        }
                    }

                } catch (e: Exception) {
                    android.util.Log.e(
                        "MINO_DROID",
                        "Erreur reception image",
                        e
                    )

                    runOnUiThread {
                        statusText.text =
                            "ERREUR IMAGE : ${e.message}"
                    }

                } finally {
                    bitmap?.recycle()
                    paddedBitmap?.recycle()
                    image?.close()
                }

            }, imageHandler)

            projection!!.registerCallback(
                object : MediaProjection.Callback() {

                    override fun onStop() {
                        MinoHttpServer.latestFrame = null

                        virtualDisplay?.release()
                        virtualDisplay = null

                        runOnUiThread {
                            statusText.text = "Capture arretee par Android."
                        }
                    }

                },
                imageHandler
            )

            virtualDisplay = projection!!.createVirtualDisplay(
                "MINO_DROID",
                width,
                height,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader!!.surface,
                null,
                imageHandler
            )

            if (virtualDisplay == null) {
                throw IllegalStateException("VirtualDisplay null")
            }

            statusText.text =
                "Ecran virtuel cree. Attente de la premiere image..."

        } catch (e: Exception) {

            android.util.Log.e(
                "MINO_DROID",
                "Erreur demarrage capture",
                e
            )

            statusText.text =
                "ERREUR DEMARRAGE : ${e.message}"

            virtualDisplay?.release()
            virtualDisplay = null
        }
    }

    override fun onDestroy() {

        virtualDisplay?.release()
        virtualDisplay = null

        imageReader?.close()
        imageReader = null

        projection?.stop()
        projection = null

        httpServer?.stop()
        httpServer = null

        imageThread?.quitSafely()
        imageThread = null
        imageHandler = null

        super.onDestroy()
    }
}
