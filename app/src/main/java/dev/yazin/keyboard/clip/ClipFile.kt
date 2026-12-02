package dev.yazin.keyboard.clip

import android.content.Context
import android.util.AtomicFile
import dev.yazin.keyboard.chat.ChatFiles
import dev.yazin.keyboard.engine.clip.ClipStore
import java.io.File
import java.io.IOException

/** The clipboard history (spec §8), one per process, in no-backup storage. */
object ClipFile {
    private var store: ClipStore? = null

    @Synchronized
    fun get(context: Context): ClipStore = store ?: ClipStore().also { s ->
        val f = AtomicFile(file(context))
        if (f.baseFile.exists()) f.openRead().bufferedReader().useLines { s.read(it) }
        store = s
    }

    /** Takes the text on the caller's thread (the store isn't thread-safe) and writes it on the Chat thread, off the main one. */
    @Synchronized
    fun save(context: Context) {
        val text = store?.takeIf { it.dirty }?.let { s -> buildString { s.write(this) } } ?: return
        val f = AtomicFile(file(context))
        ChatFiles.later {
            val out = f.startWrite()
            try {
                out.writer().apply { write(text); flush() }
                f.finishWrite(out)
            } catch (_: IOException) {
                f.failWrite(out)
            }
        }
    }

    private fun file(context: Context) = File(context.noBackupFilesDir, "clipboard.tsv")
}
