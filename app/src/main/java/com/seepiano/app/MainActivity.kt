package com.seepiano.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.seepiano.app.audio.AudioEngine
import com.seepiano.app.audio.BuiltinSoundFont
import com.seepiano.app.audio.PlaybackService
import com.seepiano.app.audio.PresetInfo
import com.seepiano.app.core.demo.DemoSong
import com.seepiano.app.core.document.Song
import com.seepiano.app.core.document.SongBuilder
import com.seepiano.app.core.document.SongDocument
import com.seepiano.app.core.hand.HandAssigner
import com.seepiano.app.core.hand.HandsSidecar
import com.seepiano.app.core.midi.MidiExport
import com.seepiano.app.core.midi.SmfParser
import com.seepiano.app.data.AppSettings
import com.seepiano.app.data.SettingsRepository
import com.seepiano.app.ui.home.HomeScreen
import com.seepiano.app.ui.player.PlayerScreen
import com.seepiano.app.ui.settings.SettingsScreen
import com.seepiano.app.ui.theme.SeepianoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class AppScreen { HOME, PLAYER, SETTINGS }

class MainActivity : ComponentActivity() {
    private lateinit var audioEngine: AudioEngine
    private lateinit var settingsRepo: SettingsRepository
    private var incomingMidiUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        audioEngine = AudioEngine.create(48000)
        settingsRepo = SettingsRepository(File(filesDir, "settings.json"))
        incomingMidiUri = extractMidiUri(intent)

        setContent {
            val scope = rememberCoroutineScope()
            var settings by remember { mutableStateOf(settingsRepo.load()) }
            var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
            var currentDocument by remember { mutableStateOf<SongDocument?>(null) }
            var currentTitle by remember { mutableStateOf("演示曲") }
            var presets by remember { mutableStateOf<List<PresetInfo>>(emptyList()) }
            var sf2Label by remember { mutableStateOf("内置 UprightPianoKW") }

            fun updateSettings(next: AppSettings) {
                settings = next
                settingsRepo.save(next)
            }

            fun openSong(song: Song, title: String) {
                val sidecarDir = File(filesDir, "hands")
                val cached = HandsSidecar.load(song, sidecarDir)
                if (cached != null) {
                    for (n in song.notes) {
                        val hf = cached[n.id]
                        if (hf != null) {
                            n.hand = hf.hand
                            n.finger = hf.finger
                        }
                    }
                } else {
                    HandAssigner.assign(song)
                }
                audioEngine.setRate(settings.speedPercent / 100.0)
                audioEngine.setSong(song)
                currentDocument = SongDocument(song)
                currentTitle = title
                currentScreen = AppScreen.PLAYER
            }

            fun loadMidiFromUri(uri: Uri) {
                scope.launch {
                    try {
                        val (name, bytes) = withContext(Dispatchers.IO) {
                            val displayName = queryDisplayName(uri) ?: "imported.mid"
                            val data = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                ?: error("无法读取所选 MIDI 文件")
                            // 缓存到本地以便最近打开列表复用
                            val cacheDir = File(filesDir, "midis").apply { mkdirs() }
                            val localFile = File(cacheDir, displayName)
                            localFile.writeBytes(data)
                            localFile.absolutePath to data
                        }
                        val song = withContext(Dispatchers.Default) {
                            SongBuilder.build(SmfParser.parse(bytes))
                        }
                        val updatedRecents = (listOf(name) + settings.recentMidis.filterNot { it == name }).take(15)
                        updateSettings(settings.copy(recentMidis = updatedRecents))
                        openSong(song, File(name).name)
                    } catch (e: Throwable) {
                        Toast.makeText(this@MainActivity, "MIDI 解析失败：${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }

            // 启动时加载用户自定义 SF2 或内置 UprightPianoKW SF2
            LaunchedEffect(Unit) {
                val customPath = settings.sf2Path
                val sf2ToLoad = if (customPath.isNotEmpty() && File(customPath).exists()) {
                    customPath
                } else {
                    BuiltinSoundFont.ensureExtracted(this@MainActivity)
                }
                if (sf2ToLoad != null && audioEngine.isNative) {
                    val count = audioEngine.loadSf2(sf2ToLoad)
                    if (count > 0) {
                        val pList = audioEngine.presets()
                        presets = pList
                        val idx = settings.sf2Preset.coerceIn(0, (count - 1).coerceAtLeast(0))
                        audioEngine.selectPreset(idx)
                        sf2Label = File(sf2ToLoad).name
                    }
                }
            }

            // 响应外部应用分享/打开 MIDI
            LaunchedEffect(incomingMidiUri) {
                val uri = incomingMidiUri ?: return@LaunchedEffect
                incomingMidiUri = null
                loadMidiFromUri(uri)
            }

            val midiPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) loadMidiFromUri(uri)
            }

            val sf2Picker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    scope.launch {
                        try {
                            val localPath = withContext(Dispatchers.IO) {
                                val name = queryDisplayName(uri) ?: "custom.sf2"
                                val dir = File(filesDir, "soundfonts").apply { mkdirs() }
                                val target = File(dir, name)
                                contentResolver.openInputStream(uri)?.use { input ->
                                    target.outputStream().use { output -> input.copyTo(output) }
                                } ?: error("无法读取 SF2 文件")
                                target.absolutePath
                            }
                            val count = audioEngine.loadSf2(localPath)
                            if (count > 0) {
                                presets = audioEngine.presets()
                                audioEngine.selectPreset(0)
                                sf2Label = File(localPath).name
                                updateSettings(settings.copy(sf2Path = localPath, sf2Preset = 0))
                                Toast.makeText(this@MainActivity, "已加载 $sf2Label（$count 个音色）", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(this@MainActivity, "SF2 加载失败（错误码 $count）", Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Throwable) {
                            Toast.makeText(this@MainActivity, "SF2 导入失败：${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }

            val midiExporter = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("audio/midi")
            ) { uri ->
                val doc = currentDocument ?: return@rememberLauncherForActivityResult
                if (uri != null) {
                    scope.launch {
                        try {
                            val bytes = withContext(Dispatchers.Default) {
                                MidiExport.exportEditedMidiBytes(doc.song)
                            }
                            withContext(Dispatchers.IO) {
                                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                            }
                            doc.markClean()
                            Toast.makeText(this@MainActivity, "MIDI 导出成功", Toast.LENGTH_SHORT).show()
                        } catch (e: Throwable) {
                            Toast.makeText(this@MainActivity, "导出失败：${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }

            SeepianoTheme(
                seedIndex = settings.seedIndex,
                themeModeIndex = settings.themeModeIndex,
            ) {
                when (currentScreen) {
                    AppScreen.HOME -> HomeScreen(
                        recentMidis = settings.recentMidis,
                        sf2Label = sf2Label,
                        isNativeAudio = audioEngine.isNative,
                        onPickMidi = { midiPicker.launch(arrayOf("audio/midi", "audio/x-midi", "application/octet-stream", "*/*")) },
                        onOpenDemo = { openSong(DemoSong.build(), "欢乐颂（内置演示曲）") },
                        onOpenRecent = { path ->
                            scope.launch {
                                try {
                                    val f = File(path)
                                    val song = withContext(Dispatchers.Default) {
                                        SongBuilder.build(SmfParser.parse(f.readBytes()))
                                    }
                                    openSong(song, f.name)
                                } catch (e: Throwable) {
                                    Toast.makeText(this@MainActivity, "打开失败：${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        onPickSoundFont = { sf2Picker.launch(arrayOf("application/octet-stream", "*/*")) },
                        onOpenSettings = { currentScreen = AppScreen.SETTINGS },
                    )

                    AppScreen.PLAYER -> {
                        val doc = currentDocument
                        if (doc != null) {
                            PlayerScreen(
                                title = currentTitle,
                                document = doc,
                                engine = audioEngine,
                                settings = settings,
                                presets = presets,
                                onUpdateSettings = ::updateSettings,
                                onExportMidi = {
                                    midiExporter.launch(MidiExport.suggestedExportName(currentTitle))
                                },
                                onSaveHandsSidecar = {
                                    HandsSidecar.save(doc.song, File(filesDir, "hands"))
                                },
                                onPlaybackStateChanged = { playing ->
                                    if (playing) PlaybackService.start(this@MainActivity)
                                    else PlaybackService.stop(this@MainActivity)
                                },
                                onBack = {
                                    audioEngine.pause()
                                    PlaybackService.stop(this@MainActivity)
                                    currentScreen = AppScreen.HOME
                                },
                            )
                        } else {
                            currentScreen = AppScreen.HOME
                        }
                    }

                    AppScreen.SETTINGS -> SettingsScreen(
                        settings = settings,
                        onUpdateSettings = ::updateSettings,
                        onBack = { currentScreen = AppScreen.HOME },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractMidiUri(intent)?.let { incomingMidiUri = it }
    }

    override fun onDestroy() {
        PlaybackService.stop(this)
        audioEngine.shutdown()
        super.onDestroy()
    }

    private fun extractMidiUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment
    }
}
