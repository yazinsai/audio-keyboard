package dev.yazin.keyboard.emoji

import android.content.Context
import android.util.AtomicFile
import dev.yazin.keyboard.chat.ChatFiles
import dev.yazin.keyboard.engine.emoji.EmojiPrefs
import java.io.File
import java.io.IOException

/** Emoji recents and skin tones (spec §8), one per process, in no-backup storage. */
object EmojiStore {
    private var prefs: EmojiPrefs? = null

    @Synchronized
    fun get(context: Context): EmojiPrefs = prefs ?: EmojiPrefs().also { p ->
        val f = AtomicFile(file(context))
        if (f.baseFile.exists()) f.openRead().bufferedReader().useLines { p.read(it) }
        prefs = p
    }

    /** Takes the text on the caller's thread (the store isn't thread-safe) and writes it on the Chat thread, off the main one. */
    @Synchronized
    fun save(context: Context) {
        val text = prefs?.takeIf { it.dirty }?.let { s -> buildString { s.write(this) } } ?: return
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

    private fun file(context: Context) = File(context.noBackupFilesDir, "emoji.tsv")
}
