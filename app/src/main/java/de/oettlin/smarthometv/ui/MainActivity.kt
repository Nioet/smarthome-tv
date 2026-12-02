package de.oettlin.smarthometv.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.darkColorScheme
import de.oettlin.smarthometv.App

class MainActivity : ComponentActivity() {

    /** "home" oder "settings"; auf Activity-Ebene, damit die Menütaste umschalten kann. */
    private val screen = mutableStateOf("home")

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            screen.value = if (screen.value == "settings") "home" else "settings"
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Damit die App merkt, wann die Bildschirmtastatur geschlossen wird (Einstellungen)
        enableEdgeToEdge()
        val app = application as App
        setContent {
            MaterialTheme(colorScheme = Colors, typography = interTypography()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    colors = SurfaceDefaults.colors(containerColor = Colors.background),
                ) {
                    when (screen.value) {
                        "settings" -> {
                            BackHandler { screen.value = "home" }
                            SettingsScreen(app, onBack = { screen.value = "home" })
                        }
                        else -> DashboardScreen(app, onOpenSettings = { screen.value = "settings" })
                    }
                }
            }
        }
    }

    companion object {
        val Colors = darkColorScheme(
            primary = Color(0xFF4A90FF),
            onPrimary = Color.White,
            background = Color(0xFF0A0B0E),
            surface = Color(0xFF1A1E21),
            surfaceVariant = Color(0xFF232A2E),
            onSurface = Color(0xFFE8ECEE),
            onSurfaceVariant = Color(0xFFA9B4BA),
            error = Color(0xFFFF8A80),
        )
    }
}
