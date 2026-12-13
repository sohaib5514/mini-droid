package com.minodroid.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import java.io.ByteArrayOutputStream

class MinoCaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private const val TAG = "MINO_DROID"
        private const val CHANNEL_ID = "mino_capture"
        private const val NOTIFICATION_ID = 101

        @Volatile var captureState: String = "STOPPED"
            private set
        @Volatile var lastError: String = ""
            private set
        @Volatile var capturedFrames: Int = 0
            private set
        @Volatile var lastFrameBytes: Int = 0
            private set

        private fun setState(state: String, error: String = "") {
            captureState = state
            lastError = error
        }
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null
    private var isCleaningUp = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        setState("CREATED")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            setState("STARTING")
            startForegroundCompat(buildNotification("Initialisation de la capture..."))

            val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
            val resultData: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent?.getParcelableExtra(EXTRA_RESULT_DATA)
            }

            if (resultData == null || resultCode != android.app.Activity.RESULT_OK) {
                throw IllegalStateException("Autorisation de capture absente ou invalide")
            }

            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
                ?: throw IllegalStateException("Android a retourne MediaProjection null")

            startScreenCapture()
            return START_NOT_STICKY
        } catch (e: Exception) {
            Log.e(TAG, "Echec initialisation MediaProjection", e)
            val message = "${e.javaClass.simpleName}: ${e.message ?: "erreur inconnue"}"
            setState("ERROR", message)
            MinoHttpServer.latestFrame = null
            updateNotification("Erreur capture : $message")
            stopSelf()
            return START_NOT_STICKY
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startScreenCapture() {
        val width = 320
        val height = 240

        imageThread = HandlerThread("MinoFrameCapture").also { it.start() }
        imageHandler = Handler(imageThread!!.looper)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)

        imageReader!!.setOnImageAvailableListener({ reader ->
            var image: Image? = null
            var bitmap: Bitmap? = null
            try {
                image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                bitmap = imageToBitmap(image, width, height)

                val output = ByteArrayOutputStream(32 * 1024)
                bitmap.compress(Bitmap.CompressFormat.JPEG, 65, output)
                val jpeg = output.toByteArray()
                if (jpeg.isNotEmpty()) {
                    MinoHttpServer.latestFrame = jpeg
                    capturedFrames += 1
                    lastFrameBytes = jpeg.size
                    if (capturedFrames == 1) {
                        setState("RUNNING")
                        Log.i(TAG, "Premiere image capturee : ${jpeg.size} octets")
                        updateNotification("Capture active - images recues")
                    } else if (capturedFrames % 60 == 0) {
                        Log.i(TAG, "Images capturees : $capturedFrames")
                        updateNotification("Capture active - $capturedFrames images")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Erreur conversion image en JPEG", e)
                setState("FRAME_ERROR", "${e.javaClass.simpleName}: ${e.message ?: "erreur"}")
            } finally {
                bitmap?.recycle()
                image?.close()
            }
        }, imageHandler)

        projection!!.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.w(TAG, "MediaProjection arretee par Android ou l'utilisateur")
                MinoHttpServer.latestFrame = null
                setState("STOPPED", "Autorisation de capture arretee")
                virtualDisplay?.release()
                virtualDisplay = null
                updateNotification("Capture arretee")
                stopSelf()
            }
        }, imageHandler)

        val densityDpi = resources.displayMetrics.densityDpi
        virtualDisplay = projection!!.createVirtualDisplay(
            "MINO_DROID_CAPTURE",
            width,
            height,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            imageHandler
        ) ?: throw IllegalStateException("Android n'a pas cree le VirtualDisplay")

        setState("WAITING_FOR_FIRST_FRAME")
        updateNotification("Ecran partage - attente de la premiere image")
        Log.i(TAG, "VirtualDisplay cree en ${width}x${height}, densite ${densityDpi} dpi")
    }

    /**
     * Copie les pixels ligne par ligne. Image.Plane peut avoir un rowStride
     * superieur a width * pixelStride et le dernier padding de ligne peut
     * manquer dans le buffer. Une copie globale vers un bitmap elargi echouait
     * sur certains appareils.
     */
    private fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap {
        val plane = image.planes.firstOrNull()
            ?: throw IllegalStateException("Image sans plan de pixels")
        val buffer = plane.buffer.duplicate()
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride < 4 || rowStride < width * pixelStride) {
            throw IllegalStateException("Strides invalides : pixel=$pixelStride row=$rowStride")
        }

        val base = buffer.position()
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val rowStart = base + y * rowStride
            for (x in 0 until width) {
                val offset = rowStart + x * pixelStride
                if (offset + 3 >= buffer.limit()) {
                    throw IllegalStateException("Buffer image incomplet a la ligne $y")
                }
                val red = buffer.get(offset).toInt() and 0xFF
                val green = buffer.get(offset + 1).toInt() and 0xFF
                val blue = buffer.get(offset + 2).toInt() and 0xFF
                val alpha = buffer.get(offset + 3).toInt() and 0xFF
                pixels[y * width + x] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "MINO DROID Capture", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("MINO DROID")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("MINO DROID")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build()
        }
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onDestroy() {
        if (!isCleaningUp) {
            isCleaningUp = true
            MinoHttpServer.latestFrame = null
            try { virtualDisplay?.release() } catch (_: Exception) {}
            virtualDisplay = null
            try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
            try { imageReader?.close() } catch (_: Exception) {}
            imageReader = null
            try { projection?.stop() } catch (_: Exception) {}
            projection = null
            imageThread?.quitSafely()
            imageThread = null
            imageHandler = null
            if (captureState != "ERROR") setState("STOPPED")
        }
        super.onDestroy()
    }
}
