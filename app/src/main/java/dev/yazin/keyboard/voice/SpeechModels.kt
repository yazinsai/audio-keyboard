package dev.yazin.keyboard.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** TinyASR's model files, downloaded when dictation on this phone is turned on. Main thread unless noted. */
object SpeechModels {
    /** [sha256] and [bytes] are of the download, a .gz. */
    private class Model(val name: String, val sha256: String, val bytes: Int)

    private const val BASE = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/7a22af6ecb5b28aab96afb92be6b528b079a4d7d/models"
    private val AR = Model("ar.tzf", "ab77dcb6a17fd2b4b0d0ecf1534f6b1147ab28dbabcd6e5a4c4340bdd5eeb4e3", 31_288_180)
    private val EN = Model("en-ru-uk.tzf", "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", 33_400_935)
    private val VAD = Model("silero_vad.onnx", "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13", 1_936_861)
    private val ALL = listOf(AR, EN, VAD)

    /** Percent done while a download runs, else null. */
    var progress: Int? = null
        private set
    /** Told of each change of [progress], and with an error message when the download failed. */
    var listener: ((error: String?) -> Unit)? = null

    fun file(context: Context, language: String) = path(context, if (language == "ar") AR else EN)
    fun vad(context: Context) = path(context, VAD)
    fun ready(context: Context) = ALL.all { path(context, it).exists() }

    fun delete(context: Context) {
        dir(context).deleteRecursively()
    }

    /** Fetches what is missing; [onReady] runs once everything is there, even if the settings screen has closed. */
    fun download(context: Context, onReady: () -> Unit) {
        if (progress != null) return
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        progress = 0
        Thread({
            val error = try {
                val total = ALL.sumOf { it.bytes.toLong() }
                var before = 0L
                var shown = 0
                for (m in ALL) {
                    if (!path(app, m).exists()) fetch(app, m) { read ->
                        val percent = ((before + read) * 100 / total).toInt()
                        if (percent != shown) {
                            shown = percent
                            main.post { if (progress != null) { progress = percent; listener?.invoke(null) } }
                        }
                    }
                    before += m.bytes
                }
                null
            } catch (_: UnknownHostException) {
                "no internet connection"
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            main.post {
                progress = null
                if (error == null) onReady()
                listener?.invoke(error)
            }
        }, "speech-models").start()
    }

    /** Unpacks the download as it arrives; the file gets its name only once the whole download matches its hash. */
    private fun fetch(context: Context, m: Model, onRead: (Long) -> Unit) {
        val out = path(context, m)
        val part = File(out.path + ".part")
        out.parentFile!!.mkdirs()
        val c = URL("$BASE/${m.name}.gz").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Accept-Encoding", "identity") // or Android may unpack the .gz itself, and its hash is gone
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val sha = MessageDigest.getInstance("SHA-256")
            val raw = Counted(c.inputStream, sha, onRead)
            part.outputStream().use { file ->
                GZIPInputStream(raw, 1 shl 16).copyTo(file, 1 shl 16)
                file.fd.sync()
            }
            raw.copyTo(object : java.io.OutputStream() { override fun write(b: Int) = Unit }) // hash to the very end
            if (sha.digest().joinToString("") { "%02x".format(it) } != m.sha256) throw IOException("the download was damaged")
            if (!part.renameTo(out)) throw IOException("couldn't save ${m.name}")
        } finally {
            c.disconnect()
            part.delete()
        }
    }

    private class Counted(input: InputStream, private val sha: MessageDigest, private val onRead: (Long) -> Unit) : FilterInputStream(input) {
        private var total = 0L

        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
            if (it > 0) {
                sha.update(b, off, it)
                total += it
                onRead(total)
            }
        }
    }

    private fun dir(context: Context) = File(context.noBackupFilesDir, "speech")
    private fun path(context: Context, m: Model) = File(dir(context), m.name)
}
