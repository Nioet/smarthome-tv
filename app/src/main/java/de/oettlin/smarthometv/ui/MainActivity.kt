package de.oettlin.smarthometv.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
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
import de.oettlin.smarthometv.PinLock
import de.oettlin.smarthometv.service.BackgroundAccess

class MainActivity : ComponentActivity() {

    /** "home" oder "settings"; auf Activity-Ebene, damit die Menütaste umschalten kann. */
    private val screen = mutableStateOf("home")

    /** True after the PIN was entered; reset whenever the dashboard is shown. */
    private val pinUnlocked = mutableStateOf(false)

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            screen.value = if (screen.value == "settings") "home" else "settings"
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** Background-access prompt at startup; re-evaluated in onResume after the system screen. */
    private val showBgPrompt = mutableStateOf(false)

    override fun onPause() {
        super.onPause()
        if (TileFocus.last.isNotEmpty()) (application as App).prefs.lastTile = TileFocus.last
        (application as App).let { a -> a.scope.launch { a.homeCache.save() } }
        de.oettlin.smarthometv.bambu.PrinterOverlay.appInFront = false
        (application as App).nuki.setVisible(false)
        (application as App).ring.setVisible(false)
    }

    override fun onResume() {
        super.onResume()
        // Bild-in-Bild des Druckers ausblenden, solange die App selbst vorne ist (dort gibt es die Kachel)
        de.oettlin.smarthometv.bambu.PrinterOverlay.appInFront = true
        (application as App).nuki.setVisible(true)
        (application as App).ring.setVisible(true)
        // Design von Best Seat übernehmen (hell/dunkel, Glass): bei jedem Öffnen neu, falls es dort geändert wurde
        BestSeatLook.apply(this)
        val app = application as App
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { FloorPlan.import(app) }
        if (BackgroundAccess.isAllowed(this)) showBgPrompt.value = false
        else if (!app.prefs.backgroundPromptDismissed) showBgPrompt.value = true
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
                    if (showBgPrompt.value) BackgroundPrompt(
                        onAllow = {
                            showBgPrompt.value = false
                            lifecycleScope.launch {
                                BackgroundAccess.grant(this@MainActivity)
                                if (!BackgroundAccess.isAllowed(this@MainActivity)) app.prefs.backgroundPromptDismissed = true
                            }
                        },
                        onLater = { app.prefs.backgroundPromptDismissed = true; showBgPrompt.value = false },
                    )
                    when (screen.value) {
                        "settings" -> {
                            BackHandler { screen.value = "home" }
                            if (PinLock.isSet(app.prefs) && !pinUnlocked.value) {
                                PinGate(app, onUnlocked = { pinUnlocked.value = true }, onCancel = { screen.value = "home" })
                            } else SettingsScreen(app, onBack = { screen.value = "home" })
                        }
                        else -> {
                            pinUnlocked.value = false
                            DashboardScreen(app, onOpenSettings = { screen.value = "settings" })
                        }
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

@androidx.compose.runtime.Composable
private fun BackgroundPrompt(onAllow: () -> Unit, onLater: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onLater, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.popIn().width(680.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text("Im Hintergrund laufen?", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Text(
                "Damit die Apple-Home-Brücke und die Meldungen auch bei geschlossener App weiterlaufen, " +
                    "braucht Smarthome TV eine Ausnahme von der Akku-Optimierung.",
                fontSize = 16.sp, color = BS.TextDim,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton("Erlauben", selected = true, modifier = Modifier.focusRequester(focus)) { onAllow() }
                ChipButton("Später", selected = false) { onLater() }
            }
        }
    }
}
