# SEEPIANO（Android 原生版）

本项目是基于 [Lrs2233/SEEPIANO](https://github.com/Lrs2233/SEEPIANO)（原 Flutter 钢琴 MIDI 瀑布流练习器）复刻并完全转换为 **Android 原生开发** 的版本：

- **UI 与渲染**：Kotlin + Jetpack Compose + Material 3（Material You 8 套种子配色）+ 高帧率 `Canvas` 瀑布流渲染
- **音频引擎**：完整复用原仓库 C11 原生音频引擎（`TinySoundFont` + `stb_vorbis` + `miniaudio`），通过 Android NDK / CMake + **JNI (`mw_jni.c`)** 直接桥接，去除所有 Flutter 引擎与 Dart FFI 依赖
- **系统集成**：Android Storage Access Framework (`OpenDocument` / `CreateDocument`) 导入 MIDI / SF2 与导出标准 MIDI、前台媒体播放服务 `PlaybackService`、支持从其他应用直接打开/分享 MIDI 文件

## 目录结构

```text
app/src/main/
├── cpp/
│   ├── CMakeLists.txt           # Android NDK 构建配置（生成 libmidi_waterfall_native.so）
│   ├── mw_jni.c                 # Kotlin <-> C11 音频引擎 JNI 桥接层
│   ├── mw_audio.c / tsf_impl.c / miniaudio_impl.c / mw_tsf_bridge.h
│   └── third_party/             # TinySoundFont / miniaudio / stb_vorbis
├── assets/soundfonts/
│   └── UprightPianoKW-small-20190703.sf2   # 内置 CC0 钢琴音色库
└── java/com/seepiano/app/
    ├── MainActivity.kt          # 原生入口、SAF 文件读写与 Intent 接收
    ├── core/
    │   ├── midi/                # SmfTypes / SmfParser / SmfWriter / MidiExport
    │   ├── time/                # TempoMap（分段积分 tick <-> 秒 / 小节 / BPM）
    │   ├── document/            # Song（含 CC64 延音踏板）/ EditCommands（Command 模式撤销重做）
    │   ├── hand/                # HandAssigner（左右手/指法分配）/ HandsSidecar（持久化）
    │   └── demo/                # DemoSong（内置欢乐颂演示曲）
    ├── audio/                   # NativeAudioEngine（JNI + 模拟时钟回退）/ BuiltinSoundFont / PlaybackService
    ├── render/                  # WaterfallConfig / LayoutStrategy / NoteWindow / AppearanceConfig / HandPose / WaterfallCanvas
    ├── data/                    # SettingsRepository（JSON 持久化）
    └── ui/                      # AppTheme / HomeScreen / PlayerScreen / SettingsScreen
```

## 构建与运行

需要安装 **Android Studio（Ladybug 或更新）**、**JDK 17**、**Android SDK 35**、**NDK** 与 **CMake 3.22.1**：

```bash
# 编译 Debug APK（arm64-v8a + x86_64）
gradle assembleDebug

# 编译 Release APK
gradle assembleRelease
```

生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。
仓库同时内置了 `.github/workflows/android-native.yml`，推送到 GitHub 后会自动触发云端构建并产出 APK Artifact。
