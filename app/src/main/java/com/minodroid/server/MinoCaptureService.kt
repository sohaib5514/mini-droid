
package com.minodroid.server

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import java.io.ByteArrayOutputStream

class MinoCaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private const val CHANNEL_ID = "mino_capture"
        private const val NOTIFICATION_ID = 101
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null

    private var frameCount = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        try {
            // Le service passe au premier plan AVANT MediaProjection.
            val notification = buildNotification(
                "Initialisation de la capture..."
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            val resultCode = intent?.getIntExtra(
                EXTRA_RESULT_CODE,
                0
            ) ?: 0

            val resultData: Intent? =
                if (Build.VERSION.SDK_INT >= 33) {
                    intent?.getParcelableExtra(
                        EXTRA_RESULT_DATA,
                        Intent::class.java
                    )
                } else {
                    @Suppress("DEPRECATION")
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA)
                }

            if (resultData == null || resultCode == 0) {
                throw IllegalStateException("Autorisation MediaProjection manquante")
            }

            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            projection = manager.getMediaProjection(
                resultCode,
                resultData
            ) ?: throw IllegalStateException("MediaProjection null")

            startScreenCapture()

        } catch (e: Exception) {
            android.util.Log.e(
                "MINO_DROID",
                "Erreur service capture",
                e
            )

            updateNotification("Erreur : ${e.message}")
            MinoHttpServer.latestFrame = null

            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun startScreenCapture() {

        val width = 320
        val height = 240

        imageReader = ImageReader.newInstance(
            width,
            height,
            PixelFormat.RGBA_8888,
            3
        )

        imageThread = HandlerThread(
            "MinoFrameCapture"
        ).also {
            it.start()
        }

        imageHandler = Handler(imageThread!!.looper)

        imageReader!!.setOnImageAvailableListener(
            { reader ->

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

                    val paddedWidth = rowStride / pixelStride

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

                    bitmap.compress(
                        Bitmap.CompressFormat.JPEG,
                        60,
                        output
                    )

                    val jpeg = output.toByteArray()

                    if (jpeg.isNotEmpty()) {
                        MinoHttpServer.latestFrame = jpeg
                        frameCount++

                        if (frameCount == 1 || frameCount % 30 == 0) {
                            updateNotification(
                                "Capture active | Images : $frameCount"
                            )
                        }
                    }

                } catch (e: Exception) {
                    android.util.Log.e(
                        "MINO_DROID",
                        "Erreur traitement image",
                        e
                    )
                } finally {
                    bitmap?.recycle()
                    paddedBitmap?.recycle()
                    image?.close()
                }

            },
            imageHandler
        )

        projection!!.registerCallback(
            object : MediaProjection.Callback() {

                override fun onStop() {
                    MinoHttpServer.latestFrame = null

                    virtualDisplay?.release()
                    virtualDisplay = null

                    updateNotification("Capture arretee.")
                    stopSelf()
                }

            },
            imageHandler
        )

        val metrics = resources.displayMetrics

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

        updateNotification("Ecran virtuel cree. Attente des images...")
    }

    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                "MINO DROID Capture",
                NotificationManager.IMPORTANCE_LOW
            )

            val manager = getSystemService(
                NotificationManager::class.java
            )

            manager.createNotificationChannel(channel)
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

        val manager = getSystemService(
            NotificationManager::class.java
        )

        manager.notify(
            NOTIFICATION_ID,
            buildNotification(message)
        )
    }

    override fun onDestroy() {

        MinoHttpServer.latestFrame = null

        virtualDisplay?.release()
        virtualDisplay = null

        imageReader?.close()
        imageReader = null

        projection?.stop()
        projection = null

        imageThread?.quitSafely()
        imageThread = null
        imageHandler = null

        super.onDestroy()
    }
}
