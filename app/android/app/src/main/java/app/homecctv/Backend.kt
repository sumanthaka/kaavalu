package app.homecctv

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime

/** The app's own Tailscale node. Forwards local ports to cctv-server. */
object Tailnet {
    const val API = "http://127.0.0.1:18080"
    const val RTSP = "rtsp://127.0.0.1:18554"

    private fun stateDir(context: Context) = File(context.filesDir, "tailscale").absolutePath
    private fun prefs(context: Context) = context.getSharedPreferences("kaavalu", Context.MODE_PRIVATE)

    /** The CCTV server's Tailscale address, entered on the setup screen. */
    fun server(context: Context): String? = prefs(context).getString("server", null)

    fun forgetServer(context: Context) {
        stop()
        prefs(context).edit().remove("server").apply()
    }

    /** True until this device has joined Tailscale. */
    fun loginRequired(context: Context): Boolean = tsbridge.Tsbridge.loginRequired(stateDir(context))

    fun needsSetup(context: Context): Boolean = loginRequired(context) || server(context) == null

    /**
     * Blocks until connected (up to ~90 s). Safe to call again when already connected.
     * [server] defaults to the saved address.
     */
    fun connect(context: Context, authKey: String = "", server: String? = server(context)) {
        val to = requireNotNull(server) { "No server address" }
        val name = "cctv-" + Build.MODEL.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        tsbridge.Tsbridge.start(stateDir(context), authKey, name, "18080=$to:8080,18554=$to:8554") { interfaces() }
    }

    fun stop() = tsbridge.Tsbridge.stop()

    /** Joins Tailscale, checks a Kaavalu server answers at [server], then saves it. Blocking. */
    fun setUp(context: Context, authKey: String, server: String) {
        stop()
        connect(context, authKey, server)
        try {
            Api.cameras()
        } catch (e: Exception) {
            stop()
            throw IOException("Connected, but no Kaavalu server answered at $server. Check the address.")
        }
        prefs(context).edit().putString("server", server).apply()
    }

    /** Android blocks netlink for apps, so Tailscale gets the interface list from Java. */
    private fun interfaces(): String = NetworkInterface.getNetworkInterfaces().toList().joinToString("\n") { ni ->
        var flags = 0
        if (ni.isUp) flags = flags or 1
        if (!ni.isPointToPoint && !ni.isLoopback) flags = flags or 2
        if (ni.isLoopback) flags = flags or 4
        if (ni.isPointToPoint) flags = flags or 8
        if (ni.supportsMulticast()) flags = flags or 16
        val addrs = ni.interfaceAddresses.joinToString(",") {
            "${it.address.hostAddress?.substringBefore('%')}/${it.networkPrefixLength}"
        }
        "${ni.name}|${ni.index}|${ni.mtu}|$flags|$addrs"
    }
}

data class Camera(val id: String, val name: String)

private val ANIMALS = setOf("bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe")

data class Detection(val time: Instant, val camera: String, val objectClass: String) {
    val isPerson get() = objectClass == "person"
    val isAnimal get() = objectClass in ANIMALS
    val label get() = if (isPerson) "Person" else objectClass.replaceFirstChar { it.uppercase() }
    val emoji get() = when (objectClass) {
        "person" -> "🚶"
        "motorcycle" -> "🏍️"
        "bicycle" -> "🚲"
        "bus" -> "🚌"
        "truck" -> "🚚"
        else -> "🚗"
    }
}

/** cctv-server's JSON API. Call from a background thread. */
object Api {
    fun getJson(path: String): JSONObject = get(path)

    private fun get(path: String): JSONObject {
        val conn = URL(Tailnet.API + path).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        try {
            if (conn.responseCode != 200) throw IOException("Server error ${conn.responseCode}")
            return JSONObject(conn.inputStream.bufferedReader().readText())
        } finally {
            conn.disconnect()
        }
    }

    /** How many recordings the server lets play at once, across all devices. */
    @Volatile var maxPlaybacks = 4
        private set

    fun cameras(): List<Camera> {
        val json = get("/api/cameras")
        maxPlaybacks = json.optInt("maxPlaybacks", 4).coerceAtLeast(1)
        val arr = json.getJSONArray("cameras")
        return (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Camera(o.getString("id"), o.getString("name")) } }
    }

    /** Earliest recording the NVR still has, per camera. */
    fun recordingStart(): Map<String, Instant> {
        val o = get("/api/recordings").getJSONObject("earliest")
        return o.keys().asSequence().associateWith { Instant.parse(o.getString(it)) }
    }

    fun detections(camera: String? = null, from: Instant? = null, to: Instant? = null, limit: Int = 300): List<Detection> {
        val q = buildList {
            camera?.let { add("camera=" + URLEncoder.encode(it, "UTF-8")) }
            from?.let { add("from=$it") }
            to?.let { add("to=$it") }
            add("limit=$limit")
        }.joinToString("&")
        val arr = get("/api/detections?$q").getJSONArray("events")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Detection(OffsetDateTime.parse(o.getString("time")).toInstant(), o.getString("camera"), o.getString("object"))
        }
    }

    fun liveUrl(camera: String, main: Boolean) = "${Tailnet.RTSP}/live/$camera" + if (main) "?quality=main" else ""
    fun playbackUrl(camera: String, start: Instant) = "${Tailnet.RTSP}/playback/$camera?start=${start.epochSecond}"
}
