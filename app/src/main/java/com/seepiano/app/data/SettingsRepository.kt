package com.seepiano.app.data

import com.seepiano.app.render.AppearanceConfig
import com.seepiano.app.render.NoteColorRule
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class AppSettings(
    val seedIndex: Int = 0,
    val themeModeIndex: Int = 0, // 0 = system, 1 = light, 2 = dark
    val pixelsPerSecond: Float = 150f,
    val speedPercent: Float = 100f,
    val showLeftHand: Boolean = false,
    val showRightHand: Boolean = false,
    val showFingering: Boolean = false,
    val sf2Path: String = "",
    val sf2Preset: Int = 0,
    val recentMidis: List<String> = emptyList(),
    val appearance: AppearanceConfig = AppearanceConfig(),
)

/**
 * 本地 JSON 设置持久化（与原版 settings.json 字段对齐）。
 */
class SettingsRepository(private val file: File) {
    fun load(): AppSettings {
        if (!file.exists()) return AppSettings()
        return try {
            val j = JSONObject(file.readText())
            val recent = mutableListOf<String>()
            val recentArr = j.optJSONArray("recentMidis")
            if (recentArr != null) {
                for (i in 0 until recentArr.length()) {
                    val s = recentArr.optString(i)
                    if (s.isNotEmpty()) recent.add(s)
                }
            }
            val appObj = j.optJSONObject("appearance")
            val rules = mutableListOf<NoteColorRule>()
            val rulesArr = appObj?.optJSONArray("rules")
            if (rulesArr != null) {
                for (i in 0 until rulesArr.length()) {
                    val r = rulesArr.optJSONObject(i) ?: continue
                    rules.add(
                        NoteColorRule(
                            hand = r.optString("hand").ifEmpty { null },
                            track = if (r.has("track")) r.optInt("track") else null,
                            minKey = if (r.has("minKey")) r.optInt("minKey") else null,
                            maxKey = if (r.has("maxKey")) r.optInt("maxKey") else null,
                            color = r.optLong("color", 0xFF42A5F5),
                        )
                    )
                }
            }
            AppSettings(
                seedIndex = j.optInt("seedIndex", 0),
                themeModeIndex = j.optInt("themeModeIndex", 0).coerceIn(0, 2),
                pixelsPerSecond = j.optDouble("pixelsPerSecond", 150.0).toFloat().coerceIn(50f, 500f),
                speedPercent = j.optDouble("speedPercent", 100.0).toFloat().coerceIn(25f, 200f),
                showLeftHand = j.optBoolean("showLeftHand", false),
                showRightHand = j.optBoolean("showRightHand", false),
                showFingering = j.optBoolean("showFingering", false),
                sf2Path = j.optString("sf2Path", ""),
                sf2Preset = j.optInt("sf2Preset", 0),
                recentMidis = recent,
                appearance = AppearanceConfig(
                    rules = rules,
                    glow = appObj?.optBoolean("glow", true) ?: true,
                    glowStrength = (appObj?.optDouble("glowStrength", 1.0) ?: 1.0).toFloat().coerceIn(0.5f, 3.0f),
                    autoDegrade = appObj?.optBoolean("autoDegrade", true) ?: true,
                ),
            )
        } catch (_: Throwable) {
            AppSettings()
        }
    }

    fun save(settings: AppSettings) {
        try {
            file.parentFile?.mkdirs()
            val root = JSONObject().apply {
                put("seedIndex", settings.seedIndex)
                put("themeModeIndex", settings.themeModeIndex)
                put("pixelsPerSecond", settings.pixelsPerSecond.toDouble())
                put("speedPercent", settings.speedPercent.toDouble())
                put("showLeftHand", settings.showLeftHand)
                put("showRightHand", settings.showRightHand)
                put("showFingering", settings.showFingering)
                put("sf2Path", settings.sf2Path)
                put("sf2Preset", settings.sf2Preset)
                put("recentMidis", JSONArray(settings.recentMidis))
                put("appearance", JSONObject().apply {
                    put("glow", settings.appearance.glow)
                    put("glowStrength", settings.appearance.glowStrength.toDouble())
                    put("autoDegrade", settings.appearance.autoDegrade)
                    put("rules", JSONArray().apply {
                        for (r in settings.appearance.rules) {
                            put(JSONObject().apply {
                                if (r.hand != null) put("hand", r.hand)
                                if (r.track != null) put("track", r.track)
                                if (r.minKey != null) put("minKey", r.minKey)
                                if (r.maxKey != null) put("maxKey", r.maxKey)
                                put("color", r.color)
                            })
                        }
                    })
                })
            }
            file.writeText(root.toString(2))
        } catch (_: Throwable) {
            // 写失败不影响当前会话
        }
    }
}
