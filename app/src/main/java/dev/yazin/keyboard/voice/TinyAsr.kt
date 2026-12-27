package dev.yazin.keyboard.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.yazin.keyboard.engine.voice.Outcome
import dev.yazin.keyboard.engine.voice.SpokenWord
import dev.yazin.keyboard.engine.voice.Wav
import java.io.IOException

/** Dictation transcribed on this phone by TinyASR (speech/). Worker threads; one call at a time. */
object TinyAsr {
    private const val IDLE_MS = 60_000L
    private const val THREADS = 2 // the makers measured no gain from more on a phone

    /** Language → native handle. */
    private val loaded = HashMap<String, Long>()
    private val main = Handler(Looper.getMainLooper())
    private val idle = Runnable { Thread({ release() }, "speech-release").start() }
    private var lastUsed = 0L

    /** [languages] as in a chunk: "ar", "en" or "ar,en". Every one is read, and [SpokenWord.text] settles them. */
    @Synchronized
    fun transcribe(context: Context, wav: ByteArray, languages: String): Outcome = try {
        val pcm = Wav.decode(wav)
        Outcome.Text(SpokenWord.text(languages.split(',').map { language ->
            // Every Arabic is understood; the Gulf setting did best on short replies (docs/voice.md).
            SpokenWord.parse(transcribe(model(context, language), if (language == "ar") "ar-Gulf" else language, pcm))
        }))
    } catch (e: IOException) {
        Outcome.Failed(e.message ?: "speech model error")
    } finally {
        releaseLater()
    }

    /** Loads the models while the user is still talking. */
    @Synchronized
    fun preload(context: Context, languages: String) {
        try {
            languages.split(',').forEach { model(context, it) }
        } catch (_: IOException) { // transcribe says so
        }
        releaseLater()
    }

    /** Frees the models' memory, about 90 MB; when only [ifIdle], not if they were used while this waited its turn. */
    @Synchronized
    fun release(ifIdle: Boolean = true) {
        if (ifIdle && SystemClock.elapsedRealtime() - lastUsed < IDLE_MS) return
        loaded.values.forEach(::free)
        loaded.clear()
    }

    private fun model(context: Context, language: String): Long = loaded.getOrPut(language) {
        if (!SpeechModels.ready(context)) throw IOException("Speech models missing: turn Transcribe on this phone off and on")
        try {
            System.loadLibrary("speech") // does nothing once loaded
        } catch (_: UnsatisfiedLinkError) {
            throw IOException("not available on this kind of phone")
        }
        load(SpeechModels.file(context, language).path, SpeechModels.vad(context).path, THREADS)
    }

    private fun releaseLater() {
        lastUsed = SystemClock.elapsedRealtime()
        main.removeCallbacks(idle)
        main.postDelayed(idle, IDLE_MS)
    }

    @JvmStatic private external fun load(asr: String, vad: String, threads: Int): Long
    @JvmStatic private external fun transcribe(handle: Long, language: String, pcm: ShortArray): String
    @JvmStatic private external fun free(handle: Long)
}
