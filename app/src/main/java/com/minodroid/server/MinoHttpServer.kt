package com.minodroid.server

import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class MinoHttpServer(port: Int, private val accessToken: String) : NanoHTTPD(port) {
    override fun serve(session: IHTTPSession): Response {
        if (session.uri == "/health") {
            return newFixedLengthResponse(Response.Status.OK, "text/plain; charset=utf-8", "MINO DROID SERVER OK")
        }

        val suppliedToken = session.headers["x-mino-token"] ?: ""
        val authorized = MessageDigest.isEqual(
            accessToken.toByteArray(Charsets.UTF_8),
            suppliedToken.toByteArray(Charsets.UTF_8)
        )
        if (!authorized) {
            return newFixedLengthResponse(Response.Status.UNAUTHORIZED, "text/plain; charset=utf-8", "UNAUTHORIZED")
        }

        return when (session.uri) {
            "/status" -> newFixedLengthResponse(
                Response.Status.OK,
                "text/plain; charset=utf-8",
                "MINO DROID SERVER AUTHENTICATED"
            )
            "/diagnostics" -> newFixedLengthResponse(
                Response.Status.OK,
                "text/plain; charset=utf-8",
                "capture=${MinoCaptureService.captureState}\n" +
                    "frames=${MinoCaptureService.capturedFrames}\n" +
                    "lastFrameBytes=${MinoCaptureService.lastFrameBytes}\n" +
                    "lastError=${MinoCaptureService.lastError}\n" +
                    "frameReady=${latestFrame != null}"
            )
            "/frame" -> {
                val frame = latestFrame
                if (frame == null) {
                    newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "FRAME_NOT_READY")
                } else {
                    newFixedLengthResponse(
                        Response.Status.OK,
                        "image/jpeg",
                        ByteArrayInputStream(frame),
                        frame.size.toLong()
                    )
                }
            }
            "/touch" -> {
                val x = session.parameters["x"]?.firstOrNull()?.toFloatOrNull()
                val y = session.parameters["y"]?.firstOrNull()?.toFloatOrNull()
                if (x == null || y == null) {
                    newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "Use /touch?x=160&y=120")
                } else {
                    val accepted = MinoAccessibilityService.tap(x, y)
                    newFixedLengthResponse(
                        if (accepted) Response.Status.OK else Response.Status.SERVICE_UNAVAILABLE,
                        "text/plain",
                        if (accepted) "TOUCH_SENT" else "ACCESSIBILITY_NOT_READY"
                    )
                }
            }
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Routes: /status /diagnostics /frame /touch")
        }
    }

    companion object {
        @Volatile
        var latestFrame: ByteArray? = null
    }
}
