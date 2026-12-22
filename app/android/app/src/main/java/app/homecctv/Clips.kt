package app.homecctv

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

/** Saves recording clips from the server's /api/clip into the gallery (Movies/Kaavalu). */
object Clips {
    class Saved(val uri: Uri?, val name: String)

    /**
     * Blocking: the server plays the recording at normal speed, so this takes about
     * [seconds] before the first byte arrives. Reports bytes received and the total.
     */
    fun save(
        context: Context, camera: String, start: Instant, seconds: Int,
        cancelled: () -> Boolean, progress: (Long, Long) -> Unit,
    ): Saved {
        val url = "${Tailnet.API}/api/clip?camera=${URLEncoder.encode(camera, "UTF-8")}" +
            "&start=${start.epochSecond}&seconds=$seconds"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = (seconds + 90) * 1000 // the server records before it answers
        try {
            if (conn.responseCode != 200) {
                val reason = runCatching {
                    JSONObject(conn.errorStream.bufferedReader().readText()).getString("error")
                }.getOrNull()
                throw IOException(reason ?: "the server answered ${conn.responseCode}")
            }
            val name = Regex("filename=\"([^\"]+)\"").find(conn.getHeaderField("Content-Disposition") ?: "")
                ?.groupValues?.get(1) ?: "kaavalu-$camera-${start.epochSecond}.mp4"
            val total = conn.contentLengthLong
            return if (Build.VERSION.SDK_INT >= 29) toGallery(context, conn, name, total, cancelled, progress)
            else toAppFolder(context, conn, name, total, cancelled, progress)
        } finally {
            conn.disconnect()
        }
    }

    // Android 10+: straight into the gallery, no storage permission needed.
    private fun toGallery(
        context: Context, conn: HttpURLConnection, name: String, total: Long,
        cancelled: () -> Boolean, progress: (Long, Long) -> Unit,
    ): Saved {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Kaavalu")
            put(MediaStore.Video.Media.IS_PENDING, 1) // hidden from the gallery until complete
        }
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("could not create the file")
        try {
            resolver.openOutputStream(uri)!!.use { out -> copy(conn, out, total, cancelled, progress) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            return Saved(uri, name)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null) // no half-written clips in the gallery
            throw e
        }
    }

    // Android 8 and 9: the gallery needs a storage permission, so use Kaavalu's own folder.
    private fun toAppFolder(
        context: Context, conn: HttpURLConnection, name: String, total: Long,
        cancelled: () -> Boolean, progress: (Long, Long) -> Unit,
    ): Saved {
        val file = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), name)
        try {
            file.outputStream().use { out -> copy(conn, out, total, cancelled, progress) }
            return Saved(null, name)
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
    }

    private fun copy(
        conn: HttpURLConnection, out: java.io.OutputStream, total: Long,
        cancelled: () -> Boolean, progress: (Long, Long) -> Unit,
    ) {
        conn.inputStream.use { input ->
            val buf = ByteArray(64 * 1024)
            var done = 0L
            while (true) {
                if (cancelled()) throw IOException("cancelled")
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                progress(done, total)
            }
        }
    }

    fun open(context: Context, uri: Uri) = context.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    fun share(context: Context, uri: Uri) = context.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            "Share clip",
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
