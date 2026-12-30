package com.seepiano.app.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.seepiano.app.audio.AudioEngine
import com.seepiano.app.audio.PresetInfo
import com.seepiano.app.core.document.AddNoteCommand
import com.seepiano.app.core.document.AssignHandFingerCommand
import com.seepiano.app.core.document.AssignTrackCommand
import com.seepiano.app.core.document.DeleteNoteCommand
import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.MoveNoteCommand
import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.SongDocument
import com.seepiano.app.data.AppSettings
import com.seepiano.app.render.WaterfallCanvas
import com.seepiano.app.render.WaterfallConfig
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    title: String,
    document: SongDocument,
    engine: AudioEngine,
    settings: AppSettings,
    presets: List<PresetInfo>,
    onUpdateSettings: (AppSettings) -> Unit,
    onExportMidi: () -> Unit,
    onSaveHandsSidecar: () -> Unit,
    onPlaybackStateChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val song = document.song
    var nowSeconds by remember(song) { mutableDoubleStateOf(engine.positionSeconds) }
    var isPlaying by remember(song) { mutableStateOf(engine.isPlaying) }
    var editMode by remember { mutableStateOf(false) }
    var selectedNote by remember { mutableStateOf<Note?>(null) }
    var docVersion by remember { mutableIntStateOf(0) }
    var showControlsSheet by remember { mutableStateOf(false) }
    var showPresetDialog by remember { mutableStateOf(false) }
    var showFingerDialog by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var degraded by remember { mutableStateOf(false) }

    var waterfallConfig by remember(settings.pixelsPerSecond) {
        mutableStateOf(WaterfallConfig(pixelsPerSecond = settings.pixelsPerSecond))
    }

    // 音频时钟驱动渲染循环 + 帧耗时 EMA 自动降级（>33ms 关光晕，<22ms 恢复）
    LaunchedEffect(song, engine, settings.appearance.autoDegrade) {
        var lastNanos = 0L
        var emaMs = 16.0
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dtMs = (frameNanos - lastNanos) / 1_000_000.0
                    emaMs = emaMs * 0.9 + dtMs * 0.1
                    if (settings.appearance.autoDegrade) {
                        if (!degraded && emaMs > 33.0) degraded = true
                        else if (degraded && emaMs < 22.0) degraded = false
                    } else if (degraded) {
                        degraded = false
                    }
                }
                lastNanos = frameNanos
                nowSeconds = engine.positionSeconds
                val p = engine.isPlaying
                if (p != isPlaying) {
                    isPlaying = p
                    onPlaybackStateChanged(p)
                }
            }
        }
    }

    fun syncSongEdits() {
        docVersion++
        engine.updateSong(song)
    }

    val duration = song.durationSeconds.coerceAtLeast(0.001)
    val nowTick = song.tempoMap.secondsToTick(nowSeconds)
    val liveBpm = (song.tempoMap.bpmAtTick(nowTick) * (settings.speedPercent / 100.0)).roundToInt()

    Scaffold(
        topBar = {
            Column {
                // 顶部进度条（最顶端，随时拖拽 seek）
                Slider(
                    value = (nowSeconds / duration).toFloat().coerceIn(0f, 1f),
                    onValueChange = { frac ->
                        val target = frac * duration
                        engine.seek(target)
                        nowSeconds = target
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .padding(horizontal = 8.dp),
                )
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = {
                            if (document.dirty) showUnsavedDialog = true else onBack()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${formatTime(nowSeconds)} / ${formatTime(duration)} · ${liveBpm} BPM (${settings.speedPercent.roundToInt()}%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        FilledIconButton(
                            onClick = {
                                if (isPlaying) {
                                    engine.pause()
                                    isPlaying = false
                                    onPlaybackStateChanged(false)
                                } else {
                                    engine.play()
                                    isPlaying = true
                                    onPlaybackStateChanged(true)
                                }
                            },
                            shape = RoundedCornerShape(if (isPlaying) 12.dp else 24.dp),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                            )
                        }
                        IconButton(onClick = { editMode = !editMode }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "编辑模式",
                                tint = if (editMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        IconButton(onClick = { showControlsSheet = !showControlsSheet }) {
                            Icon(Icons.Default.Tune, contentDescription = "播放与显示调节")
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (editMode) {
                Surface(tonalElevation = 4.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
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
                            Icon(Icons.Default.SwapHoriz, contentDescription = "切换轨道颜色")
                        }
                        IconButton(
                            onClick = { if (selectedNote != null) showFingerDialog = true },
                            enabled = selectedNote != null,
                        ) {
                            Icon(Icons.Default.PanTool, contentDescription = "调整手/指")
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
                            Icon(Icons.Default.Delete, contentDescription = "删除音符")
                        }
                        IconButton(onClick = onExportMidi) {
                            Icon(Icons.Default.Save, contentDescription = "导出 MIDI")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // 引用 docVersion 确保编辑后立即重绘
            @Suppress("UNUSED_VARIABLE")
            val v = docVersion

            WaterfallCanvas(
                song = song,
                config = waterfallConfig,
                nowSeconds = nowSeconds,
                appearance = settings.appearance,
                showLeftHand = settings.showLeftHand,
                showRightHand = settings.showRightHand,
                showFingering = settings.showFingering,
                editMode = editMode,
                selectedNoteId = selectedNote?.id,
                degraded = degraded,
                leftHandColor = MaterialTheme.colorScheme.primary,
                rightHandColor = MaterialTheme.colorScheme.secondary,
                onTapNote = { hit ->
                    selectedNote = hit
                    if (hit != null) {
                        engine.previewNote(hit.key, hit.velocity)
                    }
                },
                onDragNote = { note, dx, dy, width, _ ->
                    // 1/16 音符网格吸附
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
                },
                onZoomPan = { zoomFactor, panX, width ->
                    val newZoom = (waterfallConfig.zoom * zoomFactor).coerceIn(1f, 8f)
                    val whiteW = waterfallConfig.copy(zoom = newZoom).whiteKeyWidth(width).coerceAtLeast(1f)
                    val maxScroll = waterfallConfig.copy(zoom = newZoom).maxScrollKeys.coerceAtLeast(0f)
                    val newScroll = (waterfallConfig.scrollKeys - panX / whiteW).coerceIn(0f, maxScroll)
                    waterfallConfig = waterfallConfig.copy(zoom = newZoom, scrollKeys = newScroll)
                },
            )

            // 浮动快捷调节面板（变速 / 下落速度 / 双手 / 指法 / 音色）
            if (showControlsSheet) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .width(290.dp),
                    shape = RoundedCornerShape(20.dp),
                    tonalElevation = 8.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("播放与显示", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                        Text("播放速度：${settings.speedPercent.roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = settings.speedPercent,
                            onValueChange = { pct ->
                                val rounded = (pct / 5f).roundToInt() * 5f
                                engine.setRate(rounded / 100.0)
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
                            valueRange = 60f..400f,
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
        }
    }

    if (showPresetDialog) {
        AlertDialog(
            onDismissRequest = { showPresetDialog = false },
            title = { Text("选择 SF2 音色 Preset") },
            text = {
                if (presets.isEmpty()) {
                    Text("当前未加载 SF2（使用内置占位正弦合成音色）。可在首页导入 .sf2 音色库。")
                } else {
                    LazyColumn(modifier = Modifier.height(260.dp)) {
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
                    docVersion++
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
