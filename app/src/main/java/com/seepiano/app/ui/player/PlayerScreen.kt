package com.seepiano.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.seepiano.app.audio.AudioEngine
import com.seepiano.app.audio.PresetInfo
import com.seepiano.app.audio.SmoothAudioClock
import com.seepiano.app.core.document.AddNoteCommand
import com.seepiano.app.core.document.AssignHandFingerCommand
import com.seepiano.app.core.document.AssignTrackCommand
import com.seepiano.app.core.document.DeleteNoteCommand
import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.MoveNoteCommand
import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.SongDocument
import com.seepiano.app.data.AppSettings
import com.seepiano.app.data.PlaylistItem
import com.seepiano.app.render.WaterfallConfig
import com.seepiano.app.render.WaterfallSurfaceView
import com.seepiano.app.ui.components.PredictiveBackContainer
import com.seepiano.app.ui.components.WavySeekBar
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(
    title: String,
    document: SongDocument,
    engine: AudioEngine,
    settings: AppSettings,
    presets: List<PresetInfo>,
    playlist: List<PlaylistItem>,
    currentPlaylistIndex: Int,
    onSelectPlaylistIndex: (Int) -> Unit,
    onAddMidiToPlaylist: () -> Unit,
    onRemovePlaylistItem: (Int) -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onExportMidi: () -> Unit,
    onSaveHandsSidecar: () -> Unit,
    onPlaybackStateChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val song = document.song
    val clock = remember(engine) { SmoothAudioClock(engine) }

    var uiSeconds by remember(song) { mutableDoubleStateOf(engine.positionSeconds) }
    var fpsDisplay by remember { mutableIntStateOf(120) }
    var isPlaying by remember(song) { mutableStateOf(engine.isPlaying) }
    var editMode by remember { mutableStateOf(false) }
    var selectedNote by remember { mutableStateOf<Note?>(null) }
    var showControlsSheet by remember { mutableStateOf(false) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var showPresetDialog by remember { mutableStateOf(false) }
    var showFingerDialog by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }

    var waterfallConfig by remember(settings.pixelsPerSecond) {
        mutableStateOf(WaterfallConfig(pixelsPerSecond = settings.pixelsPerSecond))
    }

    LaunchedEffect(song) {
        clock.reset(
            seconds = engine.positionSeconds,
            playing = engine.isPlaying,
            rate = settings.speedPercent / 100.0,
        )
        uiSeconds = engine.positionSeconds
        isPlaying = engine.isPlaying
    }

    val playCorner by animateDpAsState(
        targetValue = if (isPlaying) 12.dp else 24.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "playMorph",
    )

    val leftHandArgb = MaterialTheme.colorScheme.primary.toArgb()
    val rightHandArgb = MaterialTheme.colorScheme.tertiary.toArgb()

    val duration = song.durationSeconds.coerceAtLeast(0.001)
    val uiTick = song.tempoMap.secondsToTick(uiSeconds)
    val liveBpm = (song.tempoMap.bpmAtTick(uiTick) * (settings.speedPercent / 100.0)).roundToInt()

    var surfaceViewRef by remember { mutableStateOf<WaterfallSurfaceView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            surfaceViewRef?.stopLoop()
        }
    }

    fun syncSongEdits() {
        engine.updateSong(song)
    }

    PredictiveBackContainer(
        onBack = { if (document.dirty) showUnsavedDialog = true else onBack() },
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .displayCutoutPadding(),
    ) {
        // MD3 Expressive 横屏紧凑控制顶栏（彻底与状态栏、挖孔屏安全隔离）
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalIconButton(
                    onClick = { if (document.dirty) showUnsavedDialog = true else onBack() },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", modifier = Modifier.size(20.dp))
                }

                Column(modifier = Modifier.width(156.dp)) {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${formatTime(uiSeconds)}/${formatTime(duration)} · ${liveBpm}BPM · ${fpsDisplay}FPS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }

                // MD3 Expressive 波浪进度条
                WavySeekBar(
                    progress = (uiSeconds / duration).toFloat().coerceIn(0f, 1f),
                    isPlaying = isPlaying,
                    onSeek = { frac ->
                        val target = frac * duration
                        engine.seek(target)
                        clock.onSeek(target)
                        uiSeconds = target
                    },
                    modifier = Modifier.weight(1f),
                )

                // MD3 Expressive 胶囊播放控制组
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (playlist.size > 1) {
                            IconButton(
                                onClick = {
                                    val prev = if (currentPlaylistIndex > 0) currentPlaylistIndex - 1 else playlist.lastIndex
                                    onSelectPlaylistIndex(prev)
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.Default.SkipPrevious, contentDescription = "上一首", modifier = Modifier.size(20.dp))
                            }
                        }

                        FilledIconButton(
                            onClick = {
                                if (isPlaying) {
                                    engine.pause()
                                    clock.onPause()
                                    isPlaying = false
                                    onPlaybackStateChanged(false)
                                } else {
                                    engine.play()
                                    clock.onPlay()
                                    isPlaying = true
                                    onPlaybackStateChanged(true)
                                }
                            },
                            shape = RoundedCornerShape(playCorner),
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                            )
                        }

                        if (playlist.size > 1) {
                            IconButton(
                                onClick = {
                                    val next = (currentPlaylistIndex + 1) % playlist.size
                                    onSelectPlaylistIndex(next)
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.Default.SkipNext, contentDescription = "下一首", modifier = Modifier.size(20.dp))
                            }
                        }

                        IconButton(
                            onClick = { showPlaylistDialog = true },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Default.QueueMusic, contentDescription = "播放列表", modifier = Modifier.size(20.dp))
                        }

                        IconButton(
                            onClick = { editMode = !editMode },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "编辑模式",
                                tint = if (editMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        IconButton(
                            onClick = { showControlsSheet = !showControlsSheet },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "调节",
                                tint = if (showControlsSheet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        // 120 FPS 原生硬件加速 SurfaceView 瀑布流主体
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WaterfallSurfaceView(ctx).also { view ->
                        surfaceViewRef = view
                    }
                },
                update = { view ->
                    view.song = song
                    view.clock = clock
                    view.config = waterfallConfig
                    view.appearance = settings.appearance
                    view.showLeftHand = settings.showLeftHand
                    view.showRightHand = settings.showRightHand
                    view.showFingering = settings.showFingering
                    view.editMode = editMode
                    view.selectedNoteId = selectedNote?.id
                    view.leftHandColorInt = leftHandArgb
                    view.rightHandColorInt = rightHandArgb

                    view.onStatusUpdate = { sec, fps, playingNow, finishedNaturally ->
                        uiSeconds = sec
                        fpsDisplay = fps
                        if (playingNow != isPlaying) {
                            isPlaying = playingNow
                            onPlaybackStateChanged(playingNow)
                        }
                        if (finishedNaturally && playlist.size > 1 && currentPlaylistIndex in 0 until playlist.lastIndex) {
                            onSelectPlaylistIndex(currentPlaylistIndex + 1)
                        }
                    }

                    view.onTapNote = { hit ->
                        selectedNote = hit
                        if (hit != null) engine.previewNote(hit.key, hit.velocity)
                    }

                    view.onConfigChanged = { updated ->
                        waterfallConfig = updated
                    }

                    view.onDragNote = { note, dx, dy, width, _ ->
                        val snapTicks = (song.ppq / 4).coerceAtLeast(1)
                        val deltaSec = -dy / waterfallConfig.pixelsPerSecond
                        val rawTick = song.tempoMap.secondsToTick(
                            (song.tempoMap.tickToSeconds(note.tickOn) + deltaSec).coerceAtLeast(0.0)
                        )
                        val snappedTick = ((rawTick + snapTicks / 2) / snapTicks) * snapTicks
                        val deltaTick = snappedTick - note.tickOn

                        val currentX = waterfallConfig.keyCenterX(note.key, width) + dx
                        val targetKey = waterfallConfig.xToKey(currentX, width).coerceIn(21, 108)
                        val deltaKey = targetKey - note.key

                        if (deltaTick != 0 || deltaKey != 0) {
                            document.apply(MoveNoteCommand(note, deltaTick, deltaKey))
                            if (deltaKey != 0) engine.previewNote(note.key, note.velocity)
                            syncSongEdits()
                        }
                    }
                },
            )

            // MD3 Expressive 浮动调节卡片
            androidx.compose.animation.AnimatedVisibility(
                visible = showControlsSheet,
                enter = fadeIn() + slideInVertically { -it / 3 },
                exit = fadeOut() + slideOutVertically { -it / 3 },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp),
            ) {
                Surface(
                    modifier = Modifier.width(300.dp),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 8.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("播放与显示", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                        Text("播放速度：${settings.speedPercent.roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = settings.speedPercent,
                            onValueChange = { pct ->
                                val rounded = (pct / 5f).roundToInt() * 5f
                                val rate = rounded / 100.0
                                engine.setRate(rate)
                                clock.onRateChanged(rate)
                                onUpdateSettings(settings.copy(speedPercent = rounded))
                            },
                            valueRange = 25f..200f,
                        )

                        Text("下落速度：${settings.pixelsPerSecond.roundToInt()} px/s", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = settings.pixelsPerSecond,
                            onValueChange = { pps ->
                                waterfallConfig = waterfallConfig.copy(pixelsPerSecond = pps)
                                onUpdateSettings(settings.copy(pixelsPerSecond = pps))
                            },
                            valueRange = 80f..480f,
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = settings.showLeftHand,
                                onClick = { onUpdateSettings(settings.copy(showLeftHand = !settings.showLeftHand)) },
                                label = { Text("左手") },
                            )
                            FilterChip(
                                selected = settings.showRightHand,
                                onClick = { onUpdateSettings(settings.copy(showRightHand = !settings.showRightHand)) },
                                label = { Text("右手") },
                            )
                            FilterChip(
                                selected = settings.showFingering,
                                onClick = { onUpdateSettings(settings.copy(showFingering = !settings.showFingering)) },
                                label = { Text("指法") },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextButton(onClick = { showPresetDialog = true }) {
                                Icon(Icons.Default.MusicNote, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("切换音色")
                            }
                            TextButton(onClick = {
                                waterfallConfig = waterfallConfig.copy(zoom = 1f, scrollKeys = 0f)
                            }) {
                                Text("重置缩放")
                            }
                        }
                    }
                }
            }

            // MD3 Expressive 底部悬浮胶囊编辑栏
            androidx.compose.animation.AnimatedVisibility(
                visible = editMode,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    tonalElevation = 8.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { if (document.undo()) syncSongEdits() },
                            enabled = document.history.canUndo,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "撤销")
                        }
                        IconButton(
                            onClick = { if (document.redo()) syncSongEdits() },
                            enabled = document.history.canRedo,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "重做")
                        }
                        IconButton(onClick = {
                            val nowTick = song.tempoMap.secondsToTick(clock.displaySeconds)
                            val newNote = Note(
                                id = song.nextNoteId(),
                                track = 0,
                                channel = 0,
                                key = 60,
                                tickOn = nowTick,
                                tickOff = nowTick + (song.ppq / 2).coerceAtLeast(120),
                                velocity = 96,
                                hand = Hand.RIGHT,
                                finger = 1,
                            )
                            document.apply(AddNoteCommand(song, newNote))
                            selectedNote = newNote
                            engine.previewNote(newNote.key, newNote.velocity)
                            syncSongEdits()
                        }) {
                            Icon(Icons.Default.Add, contentDescription = "添加音符")
                        }
                        IconButton(
                            onClick = {
                                val n = selectedNote ?: return@IconButton
                                document.apply(AssignTrackCommand(n, if (n.track == 0) 1 else 0))
                                syncSongEdits()
                            },
                            enabled = selectedNote != null,
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = "切换轨道")
                        }
                        IconButton(
                            onClick = { if (selectedNote != null) showFingerDialog = true },
                            enabled = selectedNote != null,
                        ) {
                            Icon(Icons.Default.PanTool, contentDescription = "指法")
                        }
                        IconButton(
                            onClick = {
                                val n = selectedNote ?: return@IconButton
                                document.apply(DeleteNoteCommand(song, n))
                                selectedNote = null
                                syncSongEdits()
                            },
                            enabled = selectedNote != null,
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "删除")
                        }
                        IconButton(onClick = onExportMidi) {
                            Icon(Icons.Default.Save, contentDescription = "导出 MIDI")
                        }
                    }
                }
            }
        }
    }
    }

    if (showPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showPlaylistDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("播放列表（${playlist.size}）")
                    TextButton(onClick = {
                        showPlaylistDialog = false
                        onAddMidiToPlaylist()
                    }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加")
                    }
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier.height(220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(playlist, key = { _, item -> item.id }) { idx, item ->
                        val isCurrent = idx == currentPlaylistIndex
                        Surface(
                            onClick = {
                                showPlaylistDialog = false
                                onSelectPlaylistIndex(idx)
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (isCurrent) Icons.Default.PlayArrow else Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = item.title,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                )
                                if (!item.isDemo) {
                                    IconButton(
                                        onClick = { onRemovePlaylistItem(idx) },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "移除",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlaylistDialog = false }) { Text("关闭") }
            },
        )
    }

    if (showPresetDialog) {
        AlertDialog(
            onDismissRequest = { showPresetDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("选择 SF2 音色 Preset") },
            text = {
                if (presets.isEmpty()) {
                    Text("当前未加载 SF2（使用内置占位正弦合成音色）。可在首页导入 .sf2 音色库。")
                } else {
                    LazyColumn(modifier = Modifier.height(220.dp)) {
                        items(presets) { p ->
                            TextButton(
                                onClick = {
                                    engine.selectPreset(p.index)
                                    onUpdateSettings(settings.copy(sf2Preset = p.index))
                                    showPresetDialog = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("${p.index}: ${p.name} (B${p.bank}/P${p.program})")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPresetDialog = false }) { Text("关闭") }
            },
        )
    }

    if (showFingerDialog && selectedNote != null) {
        val target = selectedNote!!
        var chosenHand by remember(target) { mutableStateOf(target.hand ?: Hand.RIGHT) }
        var chosenFinger by remember(target) { mutableIntStateOf(target.finger ?: 1) }
        AlertDialog(
            onDismissRequest = { showFingerDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("音符指法设置（MIDI ${target.key}）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = chosenHand == Hand.LEFT,
                            onClick = { chosenHand = Hand.LEFT },
                            label = { Text("左手") },
                        )
                        FilterChip(
                            selected = chosenHand == Hand.RIGHT,
                            onClick = { chosenHand = Hand.RIGHT },
                            label = { Text("右手") },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (f in 1..5) {
                            FilterChip(
                                selected = chosenFinger == f,
                                onClick = { chosenFinger = f },
                                label = { Text("$f") },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    document.apply(AssignHandFingerCommand(target, chosenHand, chosenFinger))
                    onSaveHandsSidecar()
                    showFingerDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showFingerDialog = false }) { Text("取消") }
            },
        )
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text("存在未保存的编辑") },
            text = { Text("是否将修改后的乐谱导出为标准 MIDI 文件？") },
            confirmButton = {
                TextButton(onClick = {
                    showUnsavedDialog = false
                    onExportMidi()
                }) { Text("导出 MIDI") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showUnsavedDialog = false
                    onBack()
                }) { Text("丢弃并返回") }
            },
        )
    }
}

private fun formatTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}
