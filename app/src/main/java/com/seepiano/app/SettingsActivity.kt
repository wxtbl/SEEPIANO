package com.seepiano.app

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.seepiano.app.data.SettingsRepository
import com.seepiano.app.ui.settings.SettingsScreen
import com.seepiano.app.ui.theme.SeepianoTheme
import java.io.File

/**
 * 独立设置 Activity：支持 Android 预测性返回手势，修改设置实时落盘，返回后自动同步主界面。
 */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

        val settingsRepo = SettingsRepository(File(filesDir, "settings.json"))

        setContent {
            var settings by remember { mutableStateOf(settingsRepo.load()) }

            SeepianoTheme(
                seedIndex = settings.seedIndex,
                themeModeIndex = settings.themeModeIndex,
            ) {
                SettingsScreen(
                    settings = settings,
                    onUpdateSettings = { next ->
                        settings = next
                        settingsRepo.save(next)
                        setResult(RESULT_OK)
                    },
                    onBack = { finish() },
                )
            }
        }
    }
}
