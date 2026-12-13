
package com.minodroid.server

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.security.SecureRandom

class MainActivity : ComponentActivity() {

    private lateinit var statusText: TextView
    private lateinit var tokenText: TextView

    private lateinit var accessToken: String

    private var httpServer: MinoHttpServer? = null

    private val projectionLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            if (result.resultCode != RESULT_OK || result.data == null) {
                statusText.text = "Capture refusee."
                return@registerForActivityResult
            }

            try {
                val serviceIntent = Intent(
                    this,
                    MinoCaptureService::class.java
                ).apply {
                    putExtra(
                        MinoCaptureService.EXTRA_RESULT_CODE,
                        result.resultCode
                    )

                    putExtra(
                        MinoCaptureService.EXTRA_RESULT_DATA,
                        result.data
                    )
                }

                startForegroundService(serviceIntent)

                statusText.text =
                    "Service de capture lance. Attente de la premiere image..."

            } catch (e: Exception) {
                statusText.text =
                    "Erreur lancement service : ${e.message}"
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

        val savedToken = prefs.getString(
            "access_token",
            null
        )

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
            throw IllegalStateException(
                "Impossible de sauvegarder le token."
            )
        }

        return newToken
    }

    private fun requestCapture() {

        try {
            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            projectionLauncher.launch(
                manager.createScreenCaptureIntent()
            )

            statusText.text =
                "En attente de l'autorisation Android..."

        } catch (e: Exception) {
            statusText.text =
                "Erreur autorisation : ${e.message}"
        }
    }

    override fun onDestroy() {
        // Ne pas arrêter le service de capture ici.
        // Il doit pouvoir continuer en arrière-plan.

        httpServer?.stop()
        httpServer = null

        super.onDestroy()
    }
}
