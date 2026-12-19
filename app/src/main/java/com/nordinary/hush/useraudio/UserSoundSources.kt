package com.nordinary.hush.useraudio

import android.content.Context
import java.io.File
import kotlin.time.Duration.Companion.days

/**
 * The audio file that an import or a recording session prepares for the user sound editor.
 */
fun userSoundSource(context: Context, sessionId: String): File = File(sourcesDir(context).apply { mkdirs() }, sessionId)

/**
 * Deletes the files of sessions that ended without the editor. Younger files can belong to a session that returns when
 * the user reopens the app.
 */
fun deleteOldUserSoundSources(context: Context) {
  val oldest = System.currentTimeMillis() - MAX_AGE.inWholeMilliseconds
  sourcesDir(context).listFiles().orEmpty().filter { it.lastModified() < oldest }.forEach { it.delete() }
}

private fun sourcesDir(context: Context) = File(context.cacheDir, "user_sound_sources")

private val MAX_AGE = 2.days
