package de.oettlin.smarthometv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.homeconnect.HcState
import kotlinx.coroutines.delay

/** Getränke, die die Kachel anbietet (wenn das Gerät sie kann), mit deutschem Namen. */
private val DRINKS = listOf(
    "Beverage.Espresso" to "Espresso",
    "Beverage.Coffee" to "Kaffee",
    "Beverage.Cappuccino" to "Cappuccino",
    "Beverage.LatteMacchiato" to "Latte Macchiato",
    "Beverage.CaffeLatte" to "Milchkaffee",
    "CoffeeWorld.Americano" to "Americano",
    "Beverage.HotWater" to "Heißwasser",
    "Beverage.MilkFroth" to "Milchschaum",
).map { "ConsumerProducts.CoffeeMaker.Program.${it.first}" to it.second }

private val ALERT_NAMES = mapOf(
    "BeanContainerEmpty" to "Bohnenbehälter leer",
    "WaterTankEmpty" to "Wassertank leer",
    "DripTrayFull" to "Tropfschale voll",
    "EmptyMilkTank" to "Milchbehälter leer",
    "KeepMilkTankCool" to "Milch kühl stellen",
    "DeviceDescalingOverdue" to "Entkalken überfällig",
    "DeviceDescalingBlockage" to "Entkalken nötig",
    "DeviceCleaningOverdue" to "Reinigen überfällig",
    "DeviceCalcNCleanOverdue" to "Calc'nClean überfällig",
    "DeviceCalcNCleanBlockage" to "Calc'nClean nötig",
    "DeviceShouldBeCleaned" to "Bitte reinigen",
    "DeviceShouldBeDescaled" to "Bitte entkalken",
    "DeviceShouldBeCalcNCleaned" to "Bitte Calc'nClean",
    "CleanBrewingUnit" to "Brühgruppe reinigen",
    "CleanMilkTank" to "Milchsystem reinigen",
    "WaterFilterShouldBeChanged" to "Wasserfilter wechseln",
)

fun alertName(key: String): String {
    val suffix = key.substringAfterLast('.')
    ALERT_NAMES[suffix]?.let { return it }
    if (suffix.startsWith("DescalingIn")) return "Bald entkalken"
    if (suffix.startsWith("CleaningIn")) return "Bald reinigen"
    if (suffix.startsWith("CalcNCleanIn")) return "Bald Calc'nClean"
    // Unbekannt: CamelCase lesbar machen
    return suffix.replace(Regex("([a-z])([A-Z])"), "$1 $2")
}

fun drinkName(key: String?): String {
    DRINKS.firstOrNull { it.first == key }?.second?.let { return it }
    val k = key?.substringAfterLast('.') ?: return ""
    return when {
        "Rinsing" in k -> "Spült"
        "Descaling" in k -> "Entkalkt"
        "Cleaning" in k || "CalcNClean" in k -> "Reinigt"
        else -> k.replace(Regex("([a-z])([A-Z])"), "$1 $2")
    }
}

/** Zustand für die Kachel. */
fun coffeeStatus(s: HcState): String = when {
    !s.configured -> "Einrichten"
    s.login != null -> "Code: ${s.login.userCode}"
    !s.loggedIn -> "Anmelden"
    s.appliance == null -> s.error ?: "Verbinde …"
    !s.appliance.connected -> "Nicht verbunden (WLAN?)"
    s.problems.isNotEmpty() -> alertName(s.problems.first())
    else -> {
        val base = when {
            s.running -> "${drinkName(s.activeProgram).ifBlank { "Bereitet zu" }}${s.progress?.let { " · $it %" } ?: " …"}"
            s.isOn -> "Bereit"
            s.power?.endsWith(".Standby") == true -> "Standby"
            s.power?.endsWith(".Off") == true -> "Aus"
            else -> "Verbunden"
        }
        s.hints.firstOrNull()?.let { "$base · ${alertName(it)}" } ?: base
    }
}

/** Rohzustand für die Einstellungen (Fehlersuche). */
fun coffeeDiagnosis(s: HcState): String = listOf(
    "verbunden=" + (s.appliance?.connected ?: "?"),
    "Strom=" + (s.power?.substringAfterLast('.') ?: "?"),
    "Betrieb=" + (s.operation?.substringAfterLast('.') ?: "?"),
    "Fernstart=" + if (s.remoteStart) "ja" else "nein",
    "Programme=${s.programs.size}",
).joinToString(" · ")

@Composable
fun CoffeeTile(s: HcState, onClick: () -> Unit, onLongClick: () -> Unit) {
    AccessoryTile(
        Icons.Rounded.LocalCafe, Color(0xFFC08552),
        s.appliance?.name?.ifBlank { null } ?: "Kaffeevollautomat",
        coffeeStatus(s),
        on = (s.isOn || s.running) && s.appliance?.connected == true,
        tone = if ((s.isOn || s.running) && s.appliance?.connected == true) Tone.COFFEE else Tone.OFF,
        warn = s.problems.isNotEmpty() && s.appliance?.connected == true,
        onLongClick = onLongClick,
        onClick = onClick,
    )
}

@Composable
fun CoffeeDialog(app: App, s: HcState, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.popIn().width(760.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column {
                Text(s.appliance?.name ?: "Kaffeevollautomat", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
                Text(listOfNotNull(s.appliance?.brand?.ifBlank { null }, coffeeStatus(s)).joinToString(" · "), fontSize = 15.sp, color = BS.TextDim)
            }
            s.problems.forEach { Text("⚠ ${alertName(it)}", fontSize = 16.sp, color = BS.Warn) }
            s.hints.forEach { Text("Hinweis: ${alertName(it)}", fontSize = 15.sp, color = BS.TextDim) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                ChipButton("Meldungen ausblenden") { app.homeConnect.dismissAlerts() }
                Text(if (s.activeAlerts.isEmpty()) "Gerade keine Meldung" else "${s.activeAlerts.size} Meldung(en)",
                    fontSize = 14.sp, color = BS.TextDim)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton(if (s.isOn) "Standby" else "Einschalten", selected = s.isOn, modifier = Modifier.focusRequester(focus)) {
                    app.homeConnect.setPower(!s.isOn)
                }
                s.appliance?.haId?.let { TileMenuChip("hc:$it") }
            }
            val drinks = DRINKS.filter { s.programs.isEmpty() || it.first in s.programs }
            if (drinks.isNotEmpty()) {
                Text("Getränk starten", fontSize = 15.sp, color = BS.TextDim)
                // Vier je Zeile, damit nichts abgeschnitten wird
                drinks.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (key, name) ->
                            ChipButton(name, selected = s.activeProgram == key) { app.homeConnect.startProgram(key) }
                        }
                    }
                }
                if (!s.remoteStart) Text("Zum Starten am Gerät „Fernstart“ erlauben (Home-Connect-Taste).", fontSize = 14.sp, color = BS.TextDim)
            }
            s.error?.let { Text(it, fontSize = 14.sp, color = BS.Warn) }
        }
    }
}

/** Anmeldung: QR-Code zum Scannen und Code zum Abtippen. */
@Composable
fun HomeConnectLoginDialog(s: HcState, onDismiss: () -> Unit) {
    val l = s.login ?: return
    CodeLoginDialog("Bei Home Connect anmelden", l.verifyUri, l.verifyUriComplete, l.userCode, "Dann mit deinem Home-Connect-Konto anmelden und zustimmen. Der TV wartet hier.", onDismiss)
}

/** [complete]: Adresse samt Code für den QR-Code. */
@Composable
fun CodeLoginDialog(title: String, uri: String, complete: String, code: String, note: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Row(
            Modifier.popIn().width(760.dp).background(BS.Panel, RoundedCornerShape(28.dp)).padding(32.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QrCode(complete, Modifier.size(220.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = BS.Text)
                Text("QR-Code mit dem Handy scannen oder diese Seite öffnen:", fontSize = 15.sp, color = BS.TextDim)
                Text(uri, fontSize = 16.sp, color = BS.Text)
                Text("Code", fontSize = 15.sp, color = BS.TextDim)
                Text(code, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = BS.Accent)
                Text(note, fontSize = 14.sp, color = BS.TextDim)
            }
        }
    }
}

@Composable
private fun QrCode(text: String, modifier: Modifier) {
    val matrix = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0) }
    Canvas(modifier.background(Color.White, RoundedCornerShape(12.dp)).padding(12.dp)) {
        val n = matrix.width
        val cell = size.minDimension / n
        for (y in 0 until n) for (x in 0 until n) {
            if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
