package com.seepiano.app.audio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 将内置 CC0 UprightPianoKW SoundFont 从 APK assets 解压到应用私有目录，供 TinySoundFont 加载。
 */
object BuiltinSoundFont {
    private const val ASSET_PATH = "soundfonts/UprightPianoKW-small-20190703.sf2"
    private const val LOCAL_NAME = "UprightPianoKW-small-20190703.sf2"

    suspend fun ensureExtracted(context: Context): String? = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.filesDir, "soundfonts").apply { mkdirs() }
            val target = File(dir, LOCAL_NAME)
            if (target.exists() && target.length() > 1024) {
                return@withContext target.absolutePath
            }
            context.assets.open(ASSET_PATH).use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            target.absolutePath
        } catch (_: Throwable) {
            null
        }
    }
}
