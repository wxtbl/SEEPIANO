package com.seepiano.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
import com.seepiano.app.data.PlaylistItem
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
        enableHighRefreshRate()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

        audioEngine = AudioEngine.create(48000)
        settingsRepo = SettingsRepository(File(filesDir, "settings.json"))
        incomingMidiUri = extractMidiUri(intent)

        setContent {
            val scope = rememberCoroutineScope()
            var settings by remember { mutableStateOf(settingsRepo.load()) }
            var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
            var currentDocument by remember { mutableStateOf<SongDocument?>(null) }
            var currentTitle by remember { mutableStateOf("演示曲") }
            var currentPlaylistIndex by remember { mutableIntStateOf(0) }
            var presets by remember { mutableStateOf<List<PresetInfo>>(emptyList()) }
            var sf2Label by remember { mutableStateOf("内置 UprightPianoKW") }

            // 进入瀑布流强制横屏 + 沉浸式导航栏；退出强制恢复竖屏
            LaunchedEffect(currentScreen) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                if (currentScreen == AppScreen.PLAYER) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.navigationBars())
                } else {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
                enableHighRefreshRate()
            }

            fun updateSettings(next: AppSettings) {
                settings = next
                settingsRepo.save(next)
            }

            fun openSong(song: Song, title: String, autoPlay: Boolean = false) {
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
                audioEngine.pause()
                audioEngine.setRate(settings.speedPercent / 100.0)
                audioEngine.setSong(song)
                if (autoPlay) {
                    audioEngine.play()
                    PlaybackService.start(this@MainActivity)
                }
                currentDocument = SongDocument(song)
                currentTitle = title
                currentScreen = AppScreen.PLAYER
            }

            fun playPlaylistItem(index: Int, autoPlay: Boolean = true) {
                val list = settings.playlist
                if (index !in list.indices) return
                val item = list[index]
                currentPlaylistIndex = index
                if (item.isDemo) {
                    openSong(DemoSong.build(), item.title, autoPlay = autoPlay)
                    return
                }
                scope.launch {
                    try {
                        val f = File(item.path)
                        val song = withContext(Dispatchers.Default) {
                            SongBuilder.build(SmfParser.parse(f.readBytes()))
                        }
                        openSong(song, item.title, autoPlay = autoPlay)
                    } catch (e: Throwable) {
                        Toast.makeText(this@MainActivity, "打开失败：${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }

            fun importMidiFromUri(uri: Uri, openImmediately: Boolean) {
                scope.launch {
                    try {
                        val (localPath, displayName, bytes) = withContext(Dispatchers.IO) {
                            val name = queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.mid"
                            val data = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                ?: error("无法读取所选 MIDI 文件")
                            val cacheDir = File(filesDir, "midis").apply { mkdirs() }
                            val localFile = File(cacheDir, name)
                            localFile.writeBytes(data)
                            Triple(localFile.absolutePath, name, data)
                        }
                        val song = withContext(Dispatchers.Default) {
                            SongBuilder.build(SmfParser.parse(bytes))
                        }

                        val existingIdx = settings.playlist.indexOfFirst { !it.isDemo && it.path == localPath }
                        val updatedPlaylist: List<PlaylistItem>
                        val targetIdx: Int
                        if (existingIdx >= 0) {
                            updatedPlaylist = settings.playlist
                            targetIdx = existingIdx
                        } else {
                            val newItem = PlaylistItem(
                                id = "midi_${System.currentTimeMillis()}_${displayName.hashCode()}",
                                title = displayName,
                                path = localPath,
                                isDemo = false,
                            )
                            updatedPlaylist = settings.playlist + newItem
                            targetIdx = updatedPlaylist.lastIndex
                        }

                        val updatedRecents = (listOf(localPath) + settings.recentMidis.filterNot { it == localPath }).take(15)
                        updateSettings(settings.copy(recentMidis = updatedRecents, playlist = updatedPlaylist))

                        if (openImmediately) {
                            currentPlaylistIndex = targetIdx
                            openSong(song, displayName, autoPlay = true)
                        } else {
                            Toast.makeText(this@MainActivity, "已添加到播放列表：$displayName", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Throwable) {
                        Toast.makeText(this@MainActivity, "MIDI 解析失败：${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }

            fun removePlaylistItem(index: Int) {
                val list = settings.playlist
                if (index !in list.indices || list[index].isDemo) return
                val nextList = list.toMutableList().apply { removeAt(index) }
                if (currentPlaylistIndex >= nextList.size) {
                    currentPlaylistIndex = (nextList.size - 1).coerceAtLeast(0)
                }
                updateSettings(settings.copy(playlist = nextList))
            }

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
                        presets = audioEngine.presets()
                        val idx = settings.sf2Preset.coerceIn(0, (count - 1).coerceAtLeast(0))
                        audioEngine.selectPreset(idx)
                        sf2Label = File(sf2ToLoad).name
                    }
                }
            }

            LaunchedEffect(incomingMidiUri) {
                val uri = incomingMidiUri ?: return@LaunchedEffect
                incomingMidiUri = null
                importMidiFromUri(uri, openImmediately = true)
            }

            val midiPickerAndOpen = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) importMidiFromUri(uri, openImmediately = true)
            }

            val midiPickerAddToPlaylist = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) importMidiFromUri(uri, openImmediately = false)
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
                AnimatedContent(
                    targetState = currentScreen,
                    transitionSpec = {
                        val enteringForward = targetState != AppScreen.HOME
                        val slideOffset: (Int) -> Int = { fullWidth ->
                            if (enteringForward) fullWidth / 6 else -fullWidth / 6
                        }
                        val exitOffset: (Int) -> Int = { fullWidth ->
                            if (enteringForward) -fullWidth / 8 else fullWidth / 6
                        }
                        (fadeIn(tween(240)) +
                            slideInHorizontally(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                                initialOffsetX = slideOffset,
                            ) +
                            scaleIn(
                                initialScale = if (enteringForward) 0.96f else 1.03f,
                                animationSpec = tween(260),
                            ))
                            .togetherWith(
                                fadeOut(tween(180)) +
                                    slideOutHorizontally(
                                        animationSpec = tween(220),
                                        targetOffsetX = exitOffset,
                                    ) +
                                    scaleOut(
                                        targetScale = if (enteringForward) 0.97f else 0.94f,
                                        animationSpec = tween(200),
                                    )
                            )
                    },
                    label = "screenTransition",
                ) { screen ->
                    when (screen) {
                        AppScreen.HOME -> HomeScreen(
                            playlist = settings.playlist,
                            sf2Label = sf2Label,
                            isNativeAudio = audioEngine.isNative,
                            onPickMidi = { midiPickerAndOpen.launch(arrayOf("audio/midi", "audio/x-midi", "application/octet-stream", "*/*")) },
                            onAddMidiToPlaylist = { midiPickerAddToPlaylist.launch(arrayOf("audio/midi", "audio/x-midi", "application/octet-stream", "*/*")) },
                            onPlayPlaylistItem = { idx -> playPlaylistItem(idx, autoPlay = true) },
                            onRemovePlaylistItem = ::removePlaylistItem,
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
                                    playlist = settings.playlist,
                                    currentPlaylistIndex = currentPlaylistIndex,
                                    onSelectPlaylistIndex = { idx -> playPlaylistItem(idx, autoPlay = true) },
                                    onAddMidiToPlaylist = { midiPickerAddToPlaylist.launch(arrayOf("audio/midi", "audio/x-midi", "application/octet-stream", "*/*")) },
                                    onRemovePlaylistItem = ::removePlaylistItem,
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
    }

    /**
     * 主动向系统请求最高屏幕刷新率（支持 90Hz / 120Hz / 144Hz 机型）。
     */
    private fun enableHighRefreshRate() {
        try {
            val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            } ?: return
            val currentMode = currentDisplay.mode
            val bestMode = currentDisplay.supportedModes
                .filter { it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight }
                .maxByOrNull { it.refreshRate }
                ?: return
            if (bestMode.refreshRate > currentMode.refreshRate) {
                val lp = window.attributes
                lp.preferredDisplayModeId = bestMode.modeId
                window.attributes = lp
            }
        } catch (_: Throwable) {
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
