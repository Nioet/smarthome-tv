@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package de.oettlin.smarthometv.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.foundation.focusable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.composed
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.Hvac
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.DeviceRef
import de.oettlin.smarthometv.deviceCatalog
import de.oettlin.smarthometv.roomFor
import de.oettlin.smarthometv.hue.HueKind
import de.oettlin.smarthometv.hue.HueLight
import de.oettlin.smarthometv.midea.ComfeeState
import de.oettlin.smarthometv.midea.DehumidifierProtocol as P
import de.oettlin.smarthometv.service.BridgeService
import kotlinx.coroutines.delay
import java.util.Locale

/** Was im Detailfenster gezeigt wird (langes OK auf einer Kachel). */
private sealed interface Detail {
    data object Comfee : Detail
    data object Coffee : Detail
    data object Tibber : Detail
    data object Anker : Detail
    data class Device(val haId: String) : Detail
    data class Homee(val id: Int) : Detail
    data class Robo(val duid: String) : Detail
    data class Bambu(val serial: String) : Detail
    data class Light(val id: String) : Detail
    data class Room(val name: String, val lightIds: List<String>) : Detail
}

/**
 * Startseite im Stil von Apple Home: Geräte als Kacheln, nach Räumen gruppiert.
 * OK schaltet, langes OK öffnet die Feinsteuerung. Einstellungen über das Zahnrad oben rechts oder die Menütaste.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(app: App, onOpenSettings: () -> Unit) {
    val comfeeLive by app.comfee.state.collectAsStateWithLifecycle()
    val hueLive by app.hue.state.collectAsStateWithLifecycle()
    val coffeeLive by app.homeConnect.state.collectAsStateWithLifecycle()
    val modules by app.modules.collectAsStateWithLifecycle()
    val tibberLive by app.tibber.state.collectAsStateWithLifecycle()
    val ankerLive by app.anker.state.collectAsStateWithLifecycle()
    val homeeLive by app.homee.state.collectAsStateWithLifecycle()
    val roboLive by app.roborock.state.collectAsStateWithLifecycle()
    val shellyLive by app.shelly.state.collectAsStateWithLifecycle()
    val merossLive by app.meross.state.collectAsStateWithLifecycle()
    val sonoffLive by app.sonoff.state.collectAsStateWithLifecycle()
    val bambuLive by app.bambu.state.collectAsStateWithLifecycle()
    val roomTick by app.roomChanges.collectAsStateWithLifecycle()
    val perRow by app.tilesPerRow.collectAsStateWithLifecycle()
    // Was ein Dienst noch nicht geliefert hat, kommt gedimmt aus dem gespeicherten Stand
    val live = de.oettlin.smarthometv.HomeSnapshot(comfeeLive, hueLive, coffeeLive, tibberLive, ankerLive, homeeLive, roboLive, shellyLive, merossLive, sonoffLive, bambuLive)
    val (snap, stale) = remember(live) { app.homeCache.fill(live) }
    val comfee = snap.comfee; val hue = snap.hue; val coffee = snap.hc; val tibber = snap.tibber; val anker = snap.anker; val homee = snap.homee
    val robo = snap.robo; val shelly = snap.shelly; val meross = snap.meross; val sonoff = snap.sonoff; val bambu = snap.bambu
    var detail by remember { mutableStateOf<Detail?>(null) }
    // Räume anordnen: "arranging" zeigt die Raumnamen als Griffe, "grabbed" ist der gerade aufgenommene Raum
    var arranging by remember { mutableStateOf(false) }
    var grabbed by remember { mutableStateOf<String?>(null) }
    var roomOrder by remember(roomTick) { mutableStateOf(app.prefs.roomOrder) } // neu lesen, wenn die Einstellungen Räume ändern
    androidx.activity.compose.BackHandler(enabled = arranging) { if (grabbed != null) grabbed = null else arranging = false }
    val gear = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Start auf der zuletzt benutzten Kachel; gibt es sie (noch) nicht, auf der ersten. Sobald jemand selbst navigiert, nicht mehr eingreifen.
    val navigated = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) {
        val want = TileFocus.last.ifEmpty { app.prefs.lastTile }
        delay(60)
        var fallback = false
        for (i in 0 until 40) {
            if (navigated[0]) return@LaunchedEffect
            if (want.isNotEmpty() && TileFocus.request(want)) return@LaunchedEffect
            if (!fallback && (want.isEmpty() || i >= 5)) fallback = TileFocus.requestFirst()
            if (fallback && want.isEmpty()) return@LaunchedEffect
            delay(100)
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { app.prefs.lastTile = TileFocus.last } }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { navigated[0] = true; false }
            .bestSeatBackground(),
    ) {
        val layoutKey = listOf(modules, hue.rooms.map { it.lightIds.size }, coffee.devices.size, coffee.hidden, tibber.liveEnabled, anker.homeLoad != null, homee.nodes.size, robo.devices.size, shelly.channels.size, meross.channels.size, sonoff.devices.size, bambu.printers.size, roomTick)
        // Erst zeigen, wenn alle eingeschalteten Dienste ihre ersten Daten haben (höchstens 4 s): sonst ordnet sich die Seite beim Öffnen mehrfach neu
        var timeUp by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(4_000); timeUp = true }
        val ready = timeUp || (
            (!modules.comfee || comfee.status != null || comfee.error != null || !comfee.configured) &&
            (!modules.hue || !hue.configured || hue.lights.isNotEmpty() || hue.error != null) &&
            (!modules.homeConnect || !coffee.loggedIn || coffee.appliance != null || coffee.error != null) &&
            (!modules.tibber || !tibber.configured || tibber.prices.isNotEmpty() || tibber.error != null) &&
            (!modules.anker || !anker.configured || anker.updated > 0 || anker.error != null) &&
            (!modules.homee || !homee.configured || homee.nodes.isNotEmpty() || homee.error != null) &&
            (!modules.roborock || !robo.loggedIn || robo.devices.isNotEmpty() || robo.error != null) &&
            (!modules.shelly || !shelly.configured || shelly.channels.isNotEmpty() || shelly.error != null) &&
            (!modules.meross || !meross.configured || meross.channels.isNotEmpty() || meross.error != null) &&
            (!modules.sonoff || !sonoff.configured || sonoff.updated > 0 || sonoff.error != null) &&
            (!modules.bambu || !bambu.loggedIn || bambu.printers.isNotEmpty() || bambu.error != null))
        // Oben/unten kein Rand außerhalb des Scrollbereichs: sonst schneidet er die Räume 24 dp vor dem Bildschirmrand ab
        FitToScreen(Modifier.fillMaxSize().padding(horizontal = 36.dp), app.prefs, layoutKey, ready, perRow) {
        Column(Modifier.padding(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Header(comfee, hue.lights.values.toList(), coffee, if (modules.tibber) priceSummary(tibber) else null, tibber.current?.level, gear, onOpenSettings,
                arranging, onAllOff = if (modules.hue && hue.configured && "hue" !in stale) ({ app.hue.setLights(hue.lights.values.filter { it.on && it.reachable && it.kind == HueKind.LIGHT }.map { it.id }, false); Unit }) else null)
                { arranging = !arranging; grabbed = null }

            // Luftentfeuchter und Räume nebeneinander, bei Bedarf umbrechend – so passt alles auf einen Bildschirm
            // Hoch aus dem obersten Raum und Links aus der ersten Kachel führen aufs Zahnrad: kürzester Weg in die Einstellungen
            RoomFlow(
                Modifier.onPreviewKeyEvent { e ->
                    if (!arranging && e.type == KeyEventType.KeyDown && (e.key == Key.DirectionUp || e.key == Key.DirectionLeft)) {
                        val dir = if (e.key == Key.DirectionUp) FocusDirection.Up else FocusDirection.Left
                        if (!focusManager.moveFocus(dir)) runCatching { gear.requestFocus() }
                        true
                    } else false
                },
            ) {
                if (modules.hue && !hue.configured) {
                    Section("Licht") {
                        AccessoryTile(Icons.Rounded.Lightbulb, BS.Lamp, "Hue", "Einrichten", on = false, onClick = onOpenSettings)
                    }
                }
                // Jedes Gerät hat einen Raum (Standard oder vom Nutzer gewählt); die Räume in der Reihenfolge ihres ersten Geräts
                @Suppress("UNUSED_VARIABLE") val rc = roomTick
                val catalog = deviceCatalog(app, snap)
                val byRoom = LinkedHashMap<String, MutableList<DeviceRef>>()
                // Ausgeblendete Räume und Geräte erscheinen nicht (Einstellungen → Räume / Geräte)
                val hiddenRooms = app.prefs.hiddenRooms; val hiddenDevices = app.prefs.hiddenDevices
                catalog.filter { it.key !in hiddenDevices }.forEach { d ->
                    val r = roomFor(app, d)
                    if (r !in hiddenRooms) byRoom.getOrPut(r) { mutableListOf() } += d
                }
                // Gespeicherte Reihenfolge zuerst; unbekannte (neue) Räume folgen in der Standardreihenfolge (sortedBy ist stabil)
                val order = roomOrder
                val rooms = byRoom.keys.sortedBy { r -> order.indexOf(r).let { if (it < 0) Int.MAX_VALUE else it } }
                fun moveRoom(room: String, delta: Int) {
                    val i = rooms.indexOf(room)
                    val j = i + delta
                    if (i < 0 || j !in rooms.indices) return
                    val next = rooms.toMutableList()
                    next[i] = rooms[j]; next[j] = rooms[i]
                    app.prefs.roomOrder = next
                    roomOrder = next // Compose-State: die Startseite ordnet sofort neu
                }
                rooms.forEach { room ->
                    val refs = byRoom.getValue(room)
                    key(room) {
                        Section(room, arranging, grabbed == room, Modifier.animatePlacement(arranging), onGrab = { grabbed = if (grabbed == room) null else room }, onMove = { moveRoom(room, it) }) {
                            refs.forEach { d ->
                                androidx.compose.runtime.CompositionLocalProvider(LocalTileKey provides d.key, LocalStale provides (stale[d.key] ?: stale[d.key.substringBefore(':')])) {
                                    DeviceTiles(app, d, coffee, comfee, hue, tibber, anker, homee, robo, shelly, meross, sonoff, bambu, onOpenSettings) { detail = it }
                                }
                            }
                            // Ab zwei Hue-Lampen im Raum: alle zusammen schalten, langes OK für Helligkeit und Szenen
                            val lamps = refs.filter { it.key.startsWith("hue:") }.mapNotNull { hue.lights[it.key.substringAfter(':')] }.filter { it.kind == HueKind.LIGHT }
                            if (lamps.size > 1 && app.prefs.roomLightTile)
                                androidx.compose.runtime.CompositionLocalProvider(LocalTileKey provides "room:$room", LocalStale provides stale["hue"]) {
                                    RoomLightTile(app, lamps) { detail = Detail.Room(room, lamps.map { it.id }) }
                                }
                        }
                    }
                }
            }
            hue.error?.takeIf { modules.hue }?.let { e -> Text("Hue: $e", fontSize = 14.sp, color = BS.Warn) }
            if (!modules.any) EmptyState(onOpenSettings)
        }
        }

        when (val d = detail) {
            Detail.Comfee -> ComfeeDialog(app, comfee) { detail = null }
            Detail.Coffee -> CoffeeDialog(app, coffee) { detail = null }
            Detail.Tibber -> TibberDialog(tibber) { detail = null }
            Detail.Anker -> AnkerDialog(anker) { detail = null }
            is Detail.Device -> coffee.devices[d.haId]?.let { dev -> DeviceDialog(app, dev) { detail = null } }
            is Detail.Homee -> homee.nodes[d.id]?.let { n -> HomeeDialog(app, n) { detail = null } }
            is Detail.Bambu -> bambu.printers.firstOrNull { it.serial == d.serial }?.let { p -> BambuDialog(app, p) { detail = null } }
            is Detail.Robo -> robo.devices.firstOrNull { it.duid == d.duid }?.let { r -> RoborockDialog(app, r) { detail = null } }
            is Detail.Light -> hue.lights[d.id]?.let { l -> LightDialog(app, l) { detail = null } }
            is Detail.Room -> RoomDialog(app, d.name, d.lightIds.mapNotNull { hue.lights[it] }, hue) { detail = null }
            null -> Unit
        }
        if (coffee.login != null) HomeConnectLoginDialog(coffee) { }
    }
}

// ---------------------------------------------------------------- Kopfzeile

@Composable
private fun Header(comfee: ComfeeState, lights: List<HueLight>, coffee: de.oettlin.smarthometv.homeconnect.HcState, price: String?, priceLevel: String?, gear: FocusRequester, onOpenSettings: () -> Unit,
    arranging: Boolean, onAllOff: (() -> Unit)?, onToggleArrange: () -> Unit) {
    var hint by remember { mutableStateOf("") }   // Name des markierten Knopfs
    // Links bündig mit den Kacheln (die sitzen PANEL_PADDING im Raum)
    Column(Modifier.padding(horizontal = PANEL_PADDING), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Zuhause", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = BS.Text)
            Spacer(Modifier.weight(1f))
            Text(if (arranging) "Räume anordnen – Zurück zum Beenden" else hint, fontSize = 15.sp, color = BS.TextDim)
            Spacer(Modifier.width(16.dp))
            fun named(name: String) = Modifier.onFocusChanged { if (it.isFocused) hint = name else if (hint == name) hint = "" }
            // Von den Kacheln kommend zuerst aufs Zahnrad, nicht auf „Alle Lichter aus“
            Row(Modifier.focusProperties { enter = { gear } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onAllOff != null) {
                    // Schaltet das ganze Haus: erst beim zweiten OK
                    var sure by remember { mutableStateOf(false) }
                    LaunchedEffect(sure) { if (sure) { delay(4_000); sure = false; if (hint == ASK_OFF) hint = "Alle Lichter aus" } }
                    RoundIconButton(Icons.Rounded.PowerSettingsNew, Modifier.onFocusChanged {
                        if (it.isFocused) hint = "Alle Lichter aus" else { sure = false; if (hint == "Alle Lichter aus" || hint == ASK_OFF) hint = "" }
                    }, "Alle Lichter aus") {
                        if (sure) { sure = false; hint = "Alle Lichter aus"; onAllOff() } else { sure = true; hint = ASK_OFF }
                    }
                }
                RoundIconButton(Icons.Rounded.Edit, named("Räume anordnen"), "Räume anordnen", onToggleArrange)
                RoundIconButton(Icons.Rounded.Settings, named("Einstellungen").focusRequester(gear), "Einstellungen", onOpenSettings)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            comfee.status?.let { s ->
                SummaryPill(Icons.Rounded.DeviceThermostat, temperatureTone(s.temperature), "${fmt1(s.temperature)} °C")
                SummaryPill(Icons.Rounded.WaterDrop, humidityTone(s.currentHumidity), "${s.currentHumidity} %")
                if (s.tankFull) SummaryPill(Icons.Rounded.LocalDrink, Tone.BAD, "Wassertank voll")
            }
            val lampsOn = lights.count { it.on && it.kind == HueKind.LIGHT }
            if (lights.isNotEmpty()) {
                SummaryPill(Icons.Rounded.Lightbulb, if (lampsOn > 0) Tone.LIGHT else Tone.OFF, if (lampsOn == 0) "Alle Lichter aus" else "$lampsOn ${if (lampsOn == 1) "Licht" else "Lichter"} an")
            }
            price?.let { SummaryPill(Icons.Rounded.Bolt, priceTone(priceLevel), it) }
            coffee.problems.firstOrNull()?.let { SummaryPill(Icons.Rounded.LocalCafe, Tone.BAD, alertName(it)) }
            lights.filter { it.kind == HueKind.FAN && it.on }.forEach { SummaryPill(Icons.Rounded.Air, Tone.AIR, "${it.name} an") }
        }
    }
}

private const val ASK_OFF = "Nochmal OK: im ganzen Haus aus"

@Composable
private fun RoundIconButton(icon: ImageVector, modifier: Modifier, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(42.dp),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BS.TileOff,
            focusedContainerColor = BS.TileOn,
            contentColor = BS.TextDim,
            focusedContentColor = BS.TextOnLight,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp))
        }
    }
}

/** Raum als eigene, leicht abgehobene Fläche (wie in Apple Home): Überschrift und eine Reihe Kacheln. */
@Composable
private fun Section(
    title: String,
    arranging: Boolean = false,
    grabbed: Boolean = false,
    modifier: Modifier = Modifier,
    onGrab: () -> Unit = {},
    onMove: (Int) -> Unit = {},
    tiles: @Composable RowScope.() -> Unit,
) {
    // Wie in Apple Home: Räume ohne Fläche und ohne Vergrößerung, nur Titel und Kacheln (bei Bedarf mehrzeilig).
    // Beim Anordnen ist der ganze Raum das auswählbare Element: OK nimmt ihn auf, Pfeiltasten verschieben ihn
    // (links/oben = früher, rechts/unten = später), OK legt ihn ab. Die Kacheln sind dann gesperrt.
    var hasFocus by remember { mutableStateOf(false) }
    // Beim Scrollen den ganzen Raum ins Bild holen, nicht nur die ausgewählte Kachel
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(hasFocus) { if (hasFocus) runCatching { bring.bringIntoView() } }
    val bg by androidx.compose.animation.animateColorAsState(
        when {
            arranging && grabbed -> (if (BS.light) Color.Black else Color.White).copy(alpha = 0.30f)
            arranging && hasFocus -> (if (BS.light) Color.Black else Color.White).copy(alpha = 0.18f)
            arranging -> (if (BS.light) Color.Black else Color.White).copy(alpha = 0.06f)
            else -> Color.Transparent
        }, label = "roomBg")
    Box(
        modifier
            .bringIntoViewRequester(bring)
            .onFocusChanged { hasFocus = it.hasFocus }
            .then(if (arranging) Modifier.onPreviewKeyEvent { e ->
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (e.type == KeyEventType.KeyUp) onGrab(); true }
                    Key.DirectionLeft, Key.DirectionUp, Key.DirectionRight, Key.DirectionDown -> {
                        if (!grabbed) return@onPreviewKeyEvent false
                        val delta = if (e.key == Key.DirectionLeft || e.key == Key.DirectionUp) -1 else 1
                        if (e.type == KeyEventType.KeyDown) onMove(delta)
                        true
                    }
                    else -> false
                }
            }.focusable() else Modifier),
    ) {
    Column(
        Modifier
            .background(bg, RoundedCornerShape(PANEL_RADIUS))
            // waagerecht weniger Innenabstand, dafür Luft in der scrollenden Reihe: sonst schneidet sie vergrößerte Kacheln ab
            .padding(start = PANEL_PADDING - TILE_BLEED, end = PANEL_PADDING - TILE_BLEED, top = PANEL_PADDING, bottom = PANEL_PADDING - TILE_BLEED),
        // sichtbar: rundum 14 dp bis zur Kachel, Titel→Kachel 14 dp
        verticalArrangement = Arrangement.spacedBy(14.dp - TILE_BLEED),
    ) {
        Box(Modifier.height(28.dp), contentAlignment = Alignment.CenterStart) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = BS.Text, modifier = Modifier.padding(start = 10.dp + TILE_BLEED))
        }
        // Mehr Kacheln als in die Zeile passen: der Raum wird mehrzeilig
        androidx.compose.runtime.CompositionLocalProvider(LocalTilesLocked provides arranging) {
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = TILE_BLEED, vertical = TILE_BLEED),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = tiles)
        }
    }
    if (arranging && grabbed) {
        MoveArrow(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Modifier.align(Alignment.CenterStart).offset(x = (-15).dp))
        MoveArrow(Icons.AutoMirrored.Rounded.KeyboardArrowRight, Modifier.align(Alignment.CenterEnd).offset(x = 15.dp))
    }
    }
}

/** Pfeil am Rand des aufgenommenen Raums: zeigt, dass er sich mit links/rechts verschieben lässt. */
@Composable
private fun MoveArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Box(modifier.size(30.dp).background(Color.White, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = BS.TextOnLight, modifier = Modifier.size(22.dp))
    }
}

/**
 * Passt den Inhalt immer ganz auf den Bildschirm: Ist er zu hoch, wird er verkleinert und dabei
 * entsprechend breiter umbrochen (mehr Räume nebeneinander). Kein Scrollen auf der Startseite.
 */
/** Abstand zwischen den Räumen; groß genug, dass ein vergrößerter Raum nicht an den Nachbarn stößt. */
private val TILE_BLEED = 10.dp   // Platz für die Fokus-Vergrößerung (1,08×) der Kacheln
private val ROOM_GAP = 16.dp

/**
 * Räume nebeneinander, bei Bedarf umbrechend (wie FlowRow). Eigenes Layout, weil FlowRow verschobene Räume nicht neu
 * anordnete: so bleiben die Räume beim Umsortieren bestehen (Fokus, Vergrößerung) und werden nur neu platziert.
 */
@Composable
private fun RoomFlow(modifier: Modifier, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, modifier) { measurables, constraints ->
        val gap = ROOM_GAP.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val positions = ArrayList<androidx.compose.ui.unit.IntOffset>(placeables.size)
        var x = 0; var y = 0; var lineH = 0; var width = 0
        placeables.forEach { p ->
            if (x > 0 && x + p.width > constraints.maxWidth) { x = 0; y += lineH + gap; lineH = 0 }
            positions += androidx.compose.ui.unit.IntOffset(x, y)
            width = maxOf(width, x + p.width)
            x += p.width + gap; lineH = maxOf(lineH, p.height)
        }
        val height = if (placeables.isEmpty()) 0 else y + lineH
        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            placeables.forEachIndexed { i, p -> p.place(positions[i]) }
        }
    }
}

/** Beim Anordnen gleitet ein Raum an seinen neuen Platz, statt zu springen; sonst steht er sofort richtig. */
private fun Modifier.animatePlacement(enabled: Boolean): Modifier = composed {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }
    val anim = remember { androidx.compose.animation.core.Animatable(androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntOffset.VectorConverter) }
    this
        .onPlaced { c ->
            val p = c.positionInParent().let { androidx.compose.ui.unit.IntOffset(it.x.roundToInt(), it.y.roundToInt()) }
            val old = target
            target = p
            if (old != null && old != p) {
                // Bisherige Verschiebung beibehalten, damit der Raum optisch am alten Platz startet
                val start = anim.value + (old - p)
                scope.launch {
                    anim.snapTo(start)
                    if (enabled) anim.animateTo(androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 400f))
                    else anim.snapTo(androidx.compose.ui.unit.IntOffset.Zero)
                }
            }
        }
        .offset { anim.value }
}

/** Scrollt nur so weit, dass das Ziel mit [pad] Abstand zum Rand sichtbar ist; passt es nicht, an den Anfang. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class PaddedBringIntoView(private val pad: Float) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val lead = offset - pad
        val trail = offset + size + pad
        return when {
            lead >= 0 && trail <= containerSize -> 0f
            size + 2 * pad > containerSize -> lead
            lead < 0 -> lead
            else -> trail - containerSize
        }
    }
}

/** Breite einer Raumfläche mit n Kacheln (Kachel 156, Abstand 10, Rand 2×14). */
private fun rowWidthDp(n: Int) = n * 156 + (n - 1) * 10 + 28

/**
 * Größe der Startseite:
 *  - tilesPerRow > 0: feste Größe, bei der so viele Kacheln in eine Reihe passen; zu viel Inhalt wird gescrollt.
 *  - 0 (automatisch): alles auf einen Bildschirm einpassen, aber nie kleiner als 7 Kacheln pro Reihe; sonst scrollen.
 * Startet mit der zuletzt passenden Größe und bleibt unsichtbar, bis die Größe feststeht (kein Springen beim Öffnen).
 */
@Composable
private fun FitToScreen(modifier: Modifier, prefs: de.oettlin.smarthometv.Prefs, key: Any, ready: Boolean, tilesPerRow: Int, content: @Composable () -> Unit) {
    var scale by remember { mutableStateOf(prefs.uiScale.coerceIn(0.4f, 1.4f)) }
    var settled by remember { mutableStateOf(false) }
    // Meldet dem System, wann die Kacheln wirklich zu sehen sind (Startzeit messen: logcat „Fully drawn“)
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    LaunchedEffect(settled) { if (settled) activity?.reportFullyDrawn() }
    var ups by remember(key, tilesPerRow) { mutableStateOf(0) }
    var scroll by remember(key, tilesPerRow) { mutableStateOf(tilesPerRow > 0) }
    // Ragt der Inhalt nur knapp (bis 10 %) über den Bildschirm, wird er minimal verkleinert statt zu scrollen:
    // sonst rutscht die Seite beim Wechsel in eine untere Reihe ein Stück nach oben.
    var squeeze by remember(key, tilesPerRow) { mutableStateOf(1f) }
    val scrollState = rememberScrollState()
    // Weich erscheinen, sobald die Größe feststeht; nur in der Zeichenebene gelesen
    val shown = androidx.compose.animation.core.animateFloatAsState(if (settled) 1f else 0f, androidx.compose.animation.core.tween(240, easing = EaseOut), label = "home")
    Box(modifier.layout { measurable, constraints ->
        val maxW = constraints.maxWidth
        val maxH = constraints.maxHeight
        val minScale = (maxW / rowWidthDp(7).dp.toPx()).coerceAtMost(1f) // auf 4K-TVs wären 7 Kacheln schon bei >1 voll: nie min > max
        val s = if (tilesPerRow > 0) (maxW / rowWidthDp(tilesPerRow).dp.toPx()).coerceIn(0.4f, 1.4f) else scale
        // Im Scroll-Modus auf Bildschirmhöhe begrenzen. Sonst sehr hoch, aber endlich: verticalScroll (immer in der Kette, siehe unten)
        // wirft bei unendlicher Höhe; so misst es den ganzen Inhalt und FitToScreen sieht die echte Höhe.
        val inner = androidx.compose.ui.unit.Constraints(maxWidth = (maxW / s).toInt(), maxHeight = if (scroll) (maxH / (s * squeeze)).toInt() else (maxH / s).toInt() * 20)
        val p = measurable.measure(inner)
        if (scroll) {
            val over = scrollState.maxValue
            if (over > 0 && over <= p.height * 0.1f) squeeze *= p.height.toFloat() / (p.height + over)
        }
        val drawS = if (scroll) s * squeeze else s
        val needed = p.height * s
        if (tilesPerRow > 0) {
            if (!settled && ready) settled = true
        } else when {
            !scroll && needed > maxH + 1 && s > minScale + 0.005f -> scale = (s * maxH / needed * 0.97f).coerceIn(minScale, 1f)
            !scroll && needed > maxH + 1 -> scroll = true // kleiner als 7 pro Reihe wird es nicht: scrollen
            !scroll && s < 1f && ups < 4 && needed < maxH * 0.88f -> { ups++; scale = (s * kotlin.math.sqrt(maxH * 0.97f / needed)).coerceIn(minScale, 1f) }
            !settled && ready -> { settled = true; prefs.uiScale = s }
            else -> if (kotlin.math.abs(prefs.uiScale - s) > 0.01f) prefs.uiScale = s
        }
        layout(maxW, maxH) {
            p.placeRelativeWithLayer(0, 0) {
                val z = 0.97f + 0.03f * shown.value
                scaleX = drawS * z; scaleY = drawS * z
                translationX = maxW * (1 - z) / 2; translationY = maxH * (1 - z) / 2
                alpha = shown.value
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
            }
        }
    }) {
        // Immer dieselbe Modifier-Kette: Wechselte sie mitten im Betrieb (Automatisch schaltet erst nach dem Messen aufs Scrollen),
        // verlor Compose den Fokus-Zustand und die nächste Pfeiltaste warf "ActiveParent must have a focusedChild".
        // Eigene Scroll-Regel: nur so weit wie nötig und mit Abstand zum Rand. Die TV-Vorgabe hält das Ziel bei 30 % der Höhe
        // (Seite rutscht) und setzt Kacheln bündig an den Rand (vergrößerte Kachel wird abgeschnitten).
        val pad = with(androidx.compose.ui.platform.LocalDensity.current) { 18.dp.toPx() }
        val spec = remember(pad) { PaddedBringIntoView(pad) }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
            Box(Modifier.verticalScroll(scrollState, enabled = scroll)) { content() }
        }
    }
}

/** Noch nichts eingerichtet: Hinweis mit Weg zu den Einstellungen. */
@Composable
private fun EmptyState(onOpenSettings: () -> Unit) {
    Column(
        Modifier.padding(top = 40.dp).width(560.dp).background(BS.Panel, RoundedCornerShape(24.dp)).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Willkommen", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = BS.Text)
        Text("Noch sind keine Geräte eingerichtet. In den Einstellungen wählst du, was du nutzt: " +
            "Philips Hue, Comfee-Luftentfeuchter, Home Connect (Bosch/Siemens) – und ob die App sich mit Apple Home verbindet.",
            fontSize = 15.sp, color = BS.TextDim)
        ChipButton("Einstellungen öffnen", selected = true, onClick = onOpenSettings)
    }
}

/** Die Kachel(n) eines Geräts aus dem Katalog. */
@Composable
private fun RowScope.DeviceTiles(
    app: App, d: DeviceRef, coffee: de.oettlin.smarthometv.homeconnect.HcState, comfee: ComfeeState,
    hue: de.oettlin.smarthometv.hue.HueState, tibber: de.oettlin.smarthometv.tibber.TibberState,
    anker: de.oettlin.smarthometv.anker.AnkerState, homee: de.oettlin.smarthometv.homee.HomeeState,
    robo: de.oettlin.smarthometv.roborock.RoborockState, shelly: de.oettlin.smarthometv.shelly.ShellyState,
    meross: de.oettlin.smarthometv.meross.MerossState, sonoff: de.oettlin.smarthometv.sonoff.SonoffState,
    bambu: de.oettlin.smarthometv.bambu.BambuState, onOpenSettings: () -> Unit,
    open: (Detail) -> Unit,
) {
    val kind = d.key.substringBefore(':'); val id = d.key.substringAfter(':')
    when (kind) {
        "comfee" -> ComfeeTiles(comfee, onOpenSettings, toggle = { s -> app.comfee.setPower(!s.on) }, details = { open(Detail.Comfee) })
        "hue" -> hue.lights[id]?.let { l ->
            HueTile(l, onClick = { app.hue.setLightOn(l.id, !l.on) }, onLongClick = if (l.dimmable) ({ open(Detail.Light(l.id)) }) else null)
        }
        "hc" -> if (id == coffee.appliance?.haId) {
            CoffeeTile(coffee,
                onClick = {
                    when {
                        !coffee.configured -> onOpenSettings()
                        !coffee.loggedIn -> app.homeConnect.startLogin()
                        coffee.appliance?.connected == true -> app.homeConnect.setPower(!coffee.isOn)
                        else -> open(Detail.Coffee)
                    }
                },
                onLongClick = { if (coffee.loggedIn) open(Detail.Coffee) else onOpenSettings() })
        } else coffee.devices[id]?.let { dev -> DeviceTile(dev) { open(Detail.Device(id)) } }
        "homee" -> homee.nodes[id.toIntOrNull()]?.let { n -> HomeeTile(app, n) { open(Detail.Homee(n.id)) } }
        "roborock" -> robo.devices.firstOrNull { it.duid == id }?.let { r -> RoborockTile(r) { open(Detail.Robo(r.duid)) } }
        "shelly" -> shelly.channels.firstOrNull { it.key == id }?.let { c -> ShellyTile(app, c) }
        "meross" -> meross.channels.firstOrNull { it.key == id }?.let { c -> MerossTile(app, c) }
        "bambu" -> bambu.printers.firstOrNull { it.serial == id }?.let { p -> BambuTile(p) { open(Detail.Bambu(p.serial)) } }
        "sonoff" -> sonoff.devices.firstOrNull { it.id == id }?.let { a -> AirGuardTile(a) }
        "tibber" -> TibberTiles(tibber, { open(Detail.Tibber) }, onOpenSettings)
        "anker" -> AnkerTiles(anker, { open(Detail.Anker) }, onOpenSettings)
    }
}

// ---------------------------------------------------------------- Kacheln

@Composable
private fun ComfeeTiles(
    state: ComfeeState,
    onOpenSettings: () -> Unit,
    toggle: (P.Status) -> Unit,
    details: () -> Unit,
) {
    val s = state.status
    run {
        val status = when {
            !state.configured -> "Einrichten"
            s == null -> if (state.error != null) "Nicht erreichbar" else "Verbinde …"
            !state.online -> "Keine Verbindung"
            s.on -> "Läuft · Ziel ${s.targetHumidity} %"
            else -> "Aus · Ziel ${s.targetHumidity} %"
        }
        AccessoryTile(
            Icons.Rounded.Hvac, BS.Water, "Luftentfeuchter", status, on = s?.on == true, tone = if (s?.on == true) Tone.AIR else Tone.OFF,
            effect = if (s?.on == true) TileEffect.Air else null,
            onLongClick = if (s != null) details else null,
            onClick = { if (s != null) toggle(s) else onOpenSettings() },
        )
    }
    if (s == null) return
    run {
        AccessoryTile(Icons.Rounded.WaterDrop, BS.Water, "Luftfeuchtigkeit", "${s.currentHumidity} %", on = false, tone = humidityTone(s.currentHumidity),
            effect = TileEffect.Water(s.currentHumidity / 100f), showsFailure = false, onClick = details)
    }
    run {
        AccessoryTile(Icons.Rounded.DeviceThermostat, BS.Warm, "Temperatur", "${fmt1(s.temperature)} °C", on = false, tone = temperatureTone(s.temperature), showsFailure = false, onClick = details)
    }
    run {
        AccessoryTile(
            Icons.Rounded.LocalDrink, BS.Water, "Wassertank", if (s.tankFull) "Voll – bitte leeren" else "OK",
            on = false, warn = s.tankFull, tone = Tone.GOOD, effect = TileEffect.Water(if (s.tankFull) 0.9f else 0.22f), showsFailure = false, onClick = details,
        )
    }
}

@Composable
private fun HueTile(l: HueLight, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    val (icon, tint) = when (l.kind) {
        HueKind.FAN -> Icons.Rounded.Air to BS.Fan
        HueKind.SWITCH -> Icons.Rounded.Power to BS.Accent
        HueKind.LIGHT -> Icons.Rounded.Lightbulb to BS.Lamp
    }
    val status = when {
        !l.reachable -> "Nicht erreichbar"
        !l.on -> "Aus"
        l.dimmable -> "An · ${percent(l.brightness)} %"
        else -> "An"
    }
    val tone = when { !(l.on && l.reachable) -> Tone.OFF; l.kind == HueKind.LIGHT -> Tone.LIGHT; l.kind == HueKind.FAN -> Tone.AIR; else -> Tone.ACTIVE }
    val effect = when {
        !(l.on && l.reachable) -> null
        l.kind == HueKind.LIGHT -> TileEffect.Light(if (l.dimmable) l.brightness / 254f else 1f)
        l.kind == HueKind.FAN -> TileEffect.Air
        else -> null
    }
    AccessoryTile(icon, tint, l.name, status, on = l.on && l.reachable, tone = tone, onLongClick = onLongClick, effect = effect, onClick = onClick)
}

// ---------------------------------------------------------------- Detailfenster

@Composable
private fun DetailPanel(title: String, subtitle: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .popIn()
                .width(720.dp)
                .background(BS.Panel, RoundedCornerShape(28.dp))
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column {
                Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BS.Text)
                Text(subtitle, fontSize = 15.sp, color = BS.TextDim)
            }
            content()
        }
    }
}

@Composable
private fun ControlRow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (label.isNotEmpty()) Text(label, fontSize = 15.sp, color = BS.TextDim, modifier = Modifier.width(90.dp))
        content()
    }
}

@Composable
private fun ComfeeDialog(app: App, state: ComfeeState, onDismiss: () -> Unit) {
    val s = state.status ?: return onDismiss()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    DetailPanel("Luftentfeuchter", if (s.on) "Läuft" else "Aus", onDismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            Stat("Raumluft", "${s.currentHumidity}", "%")
            Stat("Ziel", "${s.targetHumidity}", "%")
            Stat("Temperatur", fmt1(s.temperature), "°C")
        }
        ControlRow("") {
            ChipButton(if (s.on) "Ausschalten" else "Einschalten", selected = s.on, modifier = Modifier.focusRequester(focus)) {
                app.comfee.setPower(!s.on)
            }
            ChipButton("Ziel −") { app.comfee.setTarget(s.targetHumidity - 5) }
            ChipButton("Ziel +") { app.comfee.setTarget(s.targetHumidity + 5) }
        }
        ControlRow("Modus") {
            ChipButton("Zielfeuchte", s.on && s.mode == P.MODE_TARGET) { app.comfee.setMode(P.MODE_TARGET) }
            ChipButton("Dauer", s.on && s.mode == P.MODE_CONTINUOUS) { app.comfee.setMode(P.MODE_CONTINUOUS) }
            ChipButton("Auto", s.on && s.mode == P.MODE_SMART) { app.comfee.setMode(P.MODE_SMART) }
            ChipButton("Wäsche", s.on && s.mode == P.MODE_DRY) { app.comfee.setMode(P.MODE_DRY) }
        }
        ControlRow("Lüfter") {
            ChipButton("Leise", s.fanSpeed in 1..49) { app.comfee.setFan(P.FAN_LOW) }
            ChipButton("Mittel", s.fanSpeed in 50..69) { app.comfee.setFan(P.FAN_MEDIUM) }
            ChipButton("Stark", s.fanSpeed >= 70) { app.comfee.setFan(P.FAN_HIGH) }
        }
    }
}

@Composable
private fun LightDialog(app: App, l: HueLight, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    DetailPanel(l.name, if (l.on) "An · ${percent(l.brightness)} %" else "Aus", onDismiss) {
        ControlRow("") {
            ChipButton(if (l.on) "Ausschalten" else "Einschalten", selected = l.on, modifier = Modifier.focusRequester(focus)) {
                app.hue.setLightOn(l.id, !l.on)
            }
        }
        ControlRow("Helligkeit") {
            LevelSlider(if (l.on) percent(l.brightness) else 0) { p -> app.hue.setLightBrightness(l.id, (p * 254 / 100).coerceAtLeast(1)) }
        }
        Text("Links und rechts regelt, gedrückt halten geht schneller.", fontSize = 13.sp, color = BS.TextDim)
    }
}

/** Alle Hue-Lampen eines Raums: OK schaltet zusammen (brennt eine, gehen alle aus). */
@Composable
private fun RoomLightTile(app: App, lamps: List<HueLight>, onDetail: () -> Unit) {
    val on = lamps.count { it.on && it.reachable }
    AccessoryTile(Icons.Rounded.Lightbulb, BS.Lamp, "Alle Lichter", if (on == 0) "Aus" else "$on von ${lamps.size} an", on = on > 0, onLongClick = onDetail,
        effect = if (on > 0) TileEffect.Light(on / lamps.size.toFloat()) else null,
        onClick = { app.hue.setLights(lamps.filter { it.reachable }.map { it.id }, on == 0) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomDialog(app: App, room: String, lamps: List<HueLight>, hue: de.oettlin.smarthometv.hue.HueState, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    val usable = lamps.filter { it.reachable }
    val on = usable.filter { it.on }
    DetailPanel(room, if (on.isEmpty()) "Alle Lichter aus" else "${on.size} von ${lamps.size} Lichtern an", onDismiss) {
        ControlRow("") {
            ChipButton(if (on.isEmpty()) "Alle einschalten" else "Alle ausschalten", selected = on.isNotEmpty(), modifier = Modifier.focusRequester(focus)) {
                app.hue.setLights(usable.map { it.id }, on.isEmpty())
            }
        }
        if (usable.any { it.dimmable }) ControlRow("Helligkeit") {
            val level = on.filter { it.dimmable }.map { percent(it.brightness) }.let { if (it.isEmpty()) 0 else it.average().roundToInt() }
            // Regelt die Lampen, die brennen; sind alle aus, gehen alle an
            LevelSlider(level) { p -> app.hue.setLights((on.ifEmpty { usable }).filter { it.dimmable }.map { it.id }, true, (p * 254 / 100).coerceAtLeast(1)) }
        }
        // Szenen des Hue-Raums, aus dem die meisten Lampen kommen
        val group = hue.rooms.filter { it.id != "rest" }.maxByOrNull { r -> lamps.count { it.id in r.lightIds } }?.takeIf { r -> lamps.any { it.id in r.lightIds } }
        val scenes = hue.scenes.filter { it.group == group?.id }.distinctBy { it.name }.take(12)
        if (scenes.isNotEmpty()) {
            Text("Szenen", fontSize = 15.sp, color = BS.TextDim)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                scenes.forEach { sc -> ChipButton(sc.name) { app.hue.recallScene(sc) } }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, unit: String) {
    Column {
        Text(label, fontSize = 14.sp, color = BS.TextDim)
        BigValue(value, unit)
    }
}

private fun fmt1(v: Double) = String.format(Locale.GERMANY, "%.1f", v)
private fun percent(bri: Int) = (bri * 100 + 127) / 254
