
package com.minodroid.server

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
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
import java.nio.ByteBuffer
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

    // Demande d'autorisation de capture d'écran
    private val projectionLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            if (result.resultCode == RESULT_OK && result.data != null) {

                val manager = getSystemService(
                    Context.MEDIA_PROJECTION_SERVICE
                ) as MediaProjectionManager

                projection = manager.getMediaProjection(
                    result.resultCode,
                    result.data!!
                )

                startCapture()

            } else {
                statusText.text = "Capture refusee."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // TOKEN PERMANENT : charge la clé sauvegardée
        accessToken = getOrCreateAccessToken()

        statusText = TextView(this).apply {
            textSize = 16f
            text = "MINO DROID pret. Connecte les appareils au meme Wi-Fi."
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
                    android.content.Intent(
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

        // Démarrage du serveur avec le token permanent
        try {
            httpServer = MinoHttpServer(8080, accessToken)
            httpServer!!.start()

            statusText.text =
                "Serveur actif sur le port 8080. Consulte l'IP dans les parametres Wi-Fi."

        } catch (e: Exception) {
            statusText.text = "Erreur serveur : ${e.message}"
        }
    }

    // GENERATION ET SAUVEGARDE DU TOKEN PERMANENT
    private fun getOrCreateAccessToken(): String {

        val prefs = getSharedPreferences(
            "mino_security",
            Context.MODE_PRIVATE
        )

        // Récupération de l'ancien token
        val savedToken = prefs.getString(
            "access_token",
            null
        )

        if (!savedToken.isNullOrBlank()) {
            return savedToken
        }

        // Création uniquement lors de la première utilisation
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()

        val newToken = buildString {
            repeat(8) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }

        // Sauvegarde permanente
        val saved = prefs.edit()
            .putString("access_token", newToken)
            .commit()

        if (!saved) {
            throw IllegalStateException(
                "Impossible de sauvegarder le token MINO DROID."
            )
        }

        return newToken
    }

    // DEMANDE DE CAPTURE
    private fun requestCapture() {

        val manager = getSystemService(
            Context.MEDIA_PROJECTION_SERVICE
        ) as MediaProjectionManager

        projectionLauncher.launch(
            manager.createScreenCaptureIntent()
        )
    }

    // DEMARRAGE DE LA CAPTURE
    private fun startCapture() {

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
            2
        )

        imageThread = HandlerThread(
            "MinoFrameCapture"
        ).also {
            it.start()
        }

        imageHandler = Handler(imageThread!!.looper)

        imageReader!!.setOnImageAvailableListener({ reader ->

            var image: Image? = null
            var paddedBitmap: Bitmap? = null
            var bitmap: Bitmap? = null

            try {
                image = reader.acquireLatestImage()

                if (image != null) {

                    val plane = image.planes[0]
                    val buffer: ByteBuffer = plane.buffer

                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding =
                        rowStride - pixelStride * width

                    paddedBitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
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

                    bitmap.compress(
                        Bitmap.CompressFormat.JPEG,
                        55,
                        output
                    )

                    // Publication de la dernière image
                    MinoHttpServer.latestFrame =
                        output.toByteArray()
                }

            } catch (e: Exception) {

                android.util.Log.e(
                    "MINO_DROID",
                    "Erreur capture image",
                    e
                )

            } finally {

                bitmap?.recycle()
                paddedBitmap?.recycle()
                image?.close()
            }

        }, imageHandler)

        projection?.registerCallback(
            object : MediaProjection.Callback() {

                override fun onStop() {

                    runOnUiThread {
                        statusText.text = "Capture arretee."
                    }

                    virtualDisplay?.release()
                    virtualDisplay = null
                    MinoHttpServer.latestFrame = null
                }

            },
            imageHandler
        )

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

        statusText.text =
            "Capture active. Serveur local : port 8080."
    }

    // FERMETURE PROPRE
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
