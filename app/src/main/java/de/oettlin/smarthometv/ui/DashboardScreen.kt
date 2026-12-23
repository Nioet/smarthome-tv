@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package de.oettlin.smarthometv.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusRequester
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
import de.oettlin.smarthometv.hue.HueKind
import de.oettlin.smarthometv.hue.HueLight
import de.oettlin.smarthometv.midea.ComfeeState
import de.oettlin.smarthometv.midea.DehumidifierProtocol as P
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
    data class Room(val name: String) : Detail
    data class Menu(val key: String) : Detail
    data class Tado(val id: Int) : Detail
    data class Nuki(val id: Long) : Detail
    data class Ring(val id: Long) : Detail
}

/**
 * Startseite im Stil von Apple Home: Geräte als Kacheln, nach Räumen gruppiert.
 * OK schaltet, langes OK öffnet die Feinsteuerung. Einstellungen über das Zahnrad oben rechts oder die Menütaste.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(app: App, onOpenSettings: () -> Unit) {
    // Bearbeiten ist eine eigene Ansicht; "" = ohne aufgenommene Kachel
    var edit by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val grab = edit
    if (grab != null) HomeEditor(app, grab) { edit = null } else Home(app, onOpenSettings) { edit = it }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Home(app: App, onOpenSettings: () -> Unit, onEdit: (String) -> Unit) {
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
    val tadoLive by app.tado.state.collectAsStateWithLifecycle()
    val ringLive by app.ring.state.collectAsStateWithLifecycle()
    val nukiLive by app.nuki.state.collectAsStateWithLifecycle()
    val roomTick by app.roomChanges.collectAsStateWithLifecycle()
    val perRow by app.tilesPerRow.collectAsStateWithLifecycle()
    // Was ein Dienst noch nicht geliefert hat, kommt gedimmt aus dem gespeicherten Stand
    val live = de.oettlin.smarthometv.HomeSnapshot(comfeeLive, hueLive, coffeeLive, tibberLive, ankerLive, homeeLive, roboLive, shellyLive, merossLive, sonoffLive, bambuLive, tadoLive, nukiLive, ringLive)
    val (snap, stale) = remember(live) { app.homeCache.fill(live) }
    val comfee = snap.comfee; val hue = snap.hue; val coffee = snap.hc; val tibber = snap.tibber; val anker = snap.anker; val homee = snap.homee
    val robo = snap.robo; val shelly = snap.shelly; val meross = snap.meross; val sonoff = snap.sonoff; val bambu = snap.bambu
    var detail by remember { mutableStateOf<Detail?>(null) }
    // Räume und Kacheln in der Reihenfolge des Nutzers (roomTick: im Menü oder in den Einstellungen geändert)
    val all = remember(snap, roomTick, modules) { de.oettlin.smarthometv.homeRooms(app, snap) }
    val hiddenKeys = remember(roomTick) { app.prefs.hiddenDevices }
    val shownAs = remember(roomTick) { de.oettlin.smarthometv.showAsChoices(app) }
    val rooms = remember(all, hiddenKeys) { all.filter { !it.hidden }.map { r -> r.copy(devices = r.devices.filter { it.key !in hiddenKeys }) }.filter { it.devices.isNotEmpty() } }
    // snap gehört in den Schlüssel: all enthält nur Namen und Reihenfolge und bleibt beim Schalten gleich
    val lamps = remember(snap, all, shownAs) { all.associate { r -> r.name to r.devices.mapNotNull { de.oettlin.smarthometv.lampOf(app, snap, it) } } }
    val gear = remember { FocusRequester() }
    var overview by remember { mutableStateOf(app.prefs.homeOverview) }
    var sheet by remember { mutableStateOf<OverviewTarget.Tiles?>(null) }   // Kacheln eines Raums, aus der Übersicht geöffnet
    LaunchedEffect(Unit) { app.tado.wake() }
    // Zurück führt von den Kacheln zur Übersicht, erst von dort aus der App
    androidx.activity.compose.BackHandler(enabled = !overview && modules.any) { overview = true; app.prefs.homeOverview = true }
    val focusManager = LocalFocusManager.current
    // Start auf der zuletzt benutzten Kachel; gibt es sie (noch) nicht, auf der ersten. Sobald jemand selbst navigiert, nicht mehr eingreifen.
    val navigated = remember { booleanArrayOf(false) }
    LaunchedEffect(overview) {
        if (overview) return@LaunchedEffect   // die Übersicht setzt ihren Fokus selbst
        navigated[0] = false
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
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (TileFocus.last.isNotEmpty()) app.prefs.lastTile = TileFocus.last } }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { navigated[0] = true; false }
            .bestSeatBackground(),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalTileMenu provides { k -> detail = Detail.Menu(k) }, LocalShowAs provides shownAs) {
        val layoutKey = rooms.map { it.name to it.devices.size }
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
            (!modules.bambu || !bambu.loggedIn || bambu.printers.isNotEmpty() || bambu.error != null) &&
            (!modules.tado || !tadoLive.loggedIn || snap.tado.rooms.isNotEmpty() || tadoLive.error != null))
        val everyLamp = lamps.values.flatten()
        val header: @Composable () -> Unit = {
            val fansOn = remember(snap, shownAs) { de.oettlin.smarthometv.fans(app, snap).filter { it.on && it.reachable }.map { it.name } }
            Header(comfee, everyLamp, fansOn, coffee, if (modules.tibber) priceSummary(tibber) else null, tibber.current?.level, gear, onOpenSettings,
                onAllOff = if (everyLamp.isNotEmpty() && "hue" !in stale) ({ de.oettlin.smarthometv.switchLamps(app, everyLamp, false) }) else null, onEdit = if (overview) null else ({ onEdit("") }),
                overview = overview, onSwitch = if (modules.any) ({ overview = !overview; app.prefs.homeOverview = overview }) else null)
        }
        if (overview && modules.any) {
            val own = remember(roomTick) { FloorPlan.saved(app) }
            val names = remember(snap, all, shownAs) { gridRooms(app, snap, all) }
            val plan = remember(own, names) { own ?: FloorPlan.grid(names) }
            val contents = remember(snap, all, shownAs, plan) { planContents(app, snap, all, plan) }
            Overview(app, snap, plan, contents, "hue" !in stale, header) { t ->
                when (t) {
                    is OverviewTarget.Tiles -> sheet = t.takeIf { it.keys.isNotEmpty() }
                    OverviewTarget.Tibber -> detail = Detail.Tibber
                    OverviewTarget.Anker -> detail = Detail.Anker
                    is OverviewTarget.Robo -> detail = Detail.Robo(t.duid)
                    is OverviewTarget.Printer -> detail = Detail.Bambu(t.serial)
                    OverviewTarget.Settings -> onOpenSettings()
                }
            }
        } else
        // Oben/unten kein Rand außerhalb des Scrollbereichs: sonst schneidet er die Räume 24 dp vor dem Bildschirmrand ab
        FitToScreen(Modifier.fillMaxSize().padding(horizontal = 32.dp - TILE_BLEED), app.prefs, layoutKey, ready, perRow) {
        Column(Modifier.padding(horizontal = TILE_BLEED, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            header()

            // Luftentfeuchter und Räume nebeneinander, bei Bedarf umbrechend – so passt alles auf einen Bildschirm
            // Hoch aus dem obersten Raum und Links aus der ersten Kachel führen aufs Zahnrad: kürzester Weg in die Einstellungen
            RoomFlow(
                Modifier.onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionUp || e.key == Key.DirectionLeft)) {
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
                rooms.forEach { room ->
                    key(room.name) {
                        Section(room.name) {
                            room.devices.forEach { d -> key(d.key) {
                                val kind = d.key.substringBefore(':').substringBefore('#')
                                androidx.compose.runtime.CompositionLocalProvider(LocalTileKey provides d.key, LocalStale provides (stale[d.key] ?: stale[if (kind == "lights") "hue" else kind])) {
                                    if (kind == "lights") RoomLightTile(app, lamps[room.name].orEmpty()) { detail = Detail.Room(room.name) }
                                    else DeviceTiles(app, d, coffee, comfee, hue, tibber, anker, homee, robo, shelly, meross, sonoff, bambu, snap.tado, snap.nuki, snap.ring, onOpenSettings) { detail = it }
                                }
                            } }
                        }
                    }
                }
            }
            val hiddenRooms = all.count { it.hidden }
            if (hiddenRooms > 0 && rooms.isNotEmpty()) Text(if (hiddenRooms == 1) "1 Raum ist ausgeblendet (Stift oben rechts)." else "$hiddenRooms Räume sind ausgeblendet (Stift oben rechts).", fontSize = 14.sp, color = BS.TextDim)
            if (rooms.isEmpty() && all.isNotEmpty()) Text("Alle Kacheln sind ausgeblendet. Mit dem Stift oben rechts holst du sie zurück.", fontSize = 16.sp, color = BS.TextDim)
            hue.error?.takeIf { modules.hue }?.let { e -> Text("Hue: $e", fontSize = 14.sp, color = BS.Warn) }
            if (!modules.any) EmptyState(onOpenSettings)
        }
        }

        sheet?.let { t ->
            // Alle Kacheln eines Raums oder Themas: schalten und öffnen wie auf der Startseite
            DetailPanel(t.title, "OK schaltet, OK halten öffnet mehr", { sheet = null }) {
                val first = remember { FocusRequester() }
                LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
                val byKey = all.flatMap { it.devices }.associateBy { it.key }
                Box(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(4.dp)) {
                    androidx.compose.foundation.layout.FlowRow(Modifier.focusRequester(first).focusGroup(), horizontalArrangement = Arrangement.spacedBy(TILE_GAP), verticalArrangement = Arrangement.spacedBy(TILE_GAP)) {
                        t.keys.mapNotNull { byKey[it] }.forEach { d -> key(d.key) {
                            val kind = d.key.substringBefore(':').substringBefore('#')
                            androidx.compose.runtime.CompositionLocalProvider(LocalTileKey provides d.key, LocalStale provides (stale[d.key] ?: stale[kind])) {
                                DeviceTiles(app, d, coffee, comfee, hue, tibber, anker, homee, robo, shelly, meross, sonoff, bambu, snap.tado, snap.nuki, snap.ring, onOpenSettings) { detail = it }
                            }
                        } }
                    }
                }
            }
        }
        when (val d = detail) {
            Detail.Comfee -> ComfeeDialog(app, comfee) { detail = null }
            Detail.Coffee -> CoffeeDialog(app, coffee) { detail = null }
            Detail.Tibber -> TibberDialog(tibber) { detail = null }
            is Detail.Tado -> snap.tado.rooms.firstOrNull { it.id == d.id }?.let { r -> TadoDialog(app, r) { detail = null } }
            is Detail.Ring -> snap.ring.devices.firstOrNull { it.id == d.id }?.let { r -> RingDialog(app, r) { detail = null } }
            is Detail.Nuki -> snap.nuki.locks.firstOrNull { it.id == d.id }?.let { l -> NukiDialog(app, l) { detail = null } }
            Detail.Anker -> AnkerDialog(anker) { detail = null }
            is Detail.Device -> coffee.devices[d.haId]?.let { dev -> DeviceDialog(app, dev) { detail = null } }
            is Detail.Homee -> homee.nodes[d.id]?.let { n -> HomeeDialog(app, n) { detail = null } }
            is Detail.Bambu -> bambu.printers.firstOrNull { it.serial == d.serial }?.let { p -> BambuDialog(app, p) { detail = null } }
            is Detail.Robo -> robo.devices.firstOrNull { it.duid == d.duid }?.let { r -> RoborockDialog(app, r) { detail = null } }
            is Detail.Light -> hue.lights[d.id]?.let { l -> LightDialog(app, l) { detail = null } }
            is Detail.Room -> RoomDialog(app, d.name, lamps[d.name].orEmpty(), hue) { detail = null }
            is Detail.Menu -> all.firstOrNull { r -> r.devices.any { it.key == d.key } }?.let { r ->
                val ref = r.devices.first { it.key == d.key }
                TileMenu(app, ref, r.name, if (de.oettlin.smarthometv.isSwitch(snap, d.key)) de.oettlin.smarthometv.showAs(app, snap, d.key) else null, onMove = { onEdit(d.key) }) { detail = null }
            }
            null -> Unit
        }
        if (coffee.login != null) HomeConnectLoginDialog(coffee) { }
        }
    }
}

// ---------------------------------------------------------------- Kopfzeile

@Composable
private fun Header(comfee: ComfeeState, lights: List<de.oettlin.smarthometv.Lamp>, fansOn: List<String>, coffee: de.oettlin.smarthometv.homeconnect.HcState, price: String?, priceLevel: String?, gear: FocusRequester, onOpenSettings: () -> Unit,
    onAllOff: (() -> Unit)?, onEdit: (() -> Unit)?, overview: Boolean, onSwitch: (() -> Unit)?) {
    var hint by remember { mutableStateOf("") }   // Name des markierten Knopfs
    // Alles in einer Zeile: spart Höhe für die Kacheln und nutzt die Breite
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Zuhause", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = BS.Text, modifier = Modifier.padding(end = 10.dp))
            // Die Übersicht zeigt Klima, Preis und Lüfter schon groß
            FittingRow(Modifier.weight(1f)) { if (overview) HeaderPills(ComfeeState(), lights, emptyList(), coffee, null, null) else HeaderPills(comfee, lights, fansOn, coffee, price, priceLevel) }
            Text(hint, fontSize = 15.sp, color = BS.TextDim, maxLines = 1)
            fun named(name: String) = Modifier.onFocusChanged { if (it.isFocused) hint = name else if (hint == name) hint = "" }
            // Von unten kommend zuerst auf den Wechsel Übersicht/Kacheln, nicht auf „Alle Lichter aus“
            Row(Modifier.focusProperties { enter = { gear } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onSwitch != null) Surface(
                    onClick = onSwitch, modifier = Modifier.focusRequester(gear).height(42.dp),
                    shape = ClickableSurfaceDefaults.shape(CircleShape),
                    colors = ClickableSurfaceDefaults.colors(containerColor = BS.TileOff, focusedContainerColor = BS.TileOn, contentColor = BS.Text, focusedContentColor = BS.TextOnLight),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp).height(42.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (overview) Icons.Rounded.GridView else Icons.Rounded.SpaceDashboard, null, modifier = Modifier.size(20.dp))
                        Text(if (overview) "Kacheln" else "Übersicht", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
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
                if (onEdit != null) RoundIconButton(Icons.Rounded.Edit, named("Startseite bearbeiten"), "Startseite bearbeiten", onEdit)
                RoundIconButton(Icons.Rounded.Settings, (if (onSwitch == null) Modifier.focusRequester(gear) else Modifier).then(named("Einstellungen")), "Einstellungen", onOpenSettings)
            }
    }
}

@Composable
private fun HeaderPills(comfee: ComfeeState, lights: List<de.oettlin.smarthometv.Lamp>, fansOn: List<String>, coffee: de.oettlin.smarthometv.homeconnect.HcState, price: String?, priceLevel: String?) {
    comfee.status?.let { s ->
        SummaryPill(Icons.Rounded.DeviceThermostat, temperatureTone(s.temperature), "${fmt1(s.temperature)} °C")
        SummaryPill(Icons.Rounded.WaterDrop, humidityTone(s.currentHumidity), "${s.currentHumidity} %")
        if (s.tankFull) SummaryPill(Icons.Rounded.LocalDrink, Tone.BAD, "Wassertank voll")
    }
    val lampsOn = lights.count { it.on && it.reachable }
    if (lights.isNotEmpty()) SummaryPill(Icons.Rounded.Lightbulb, if (lampsOn > 0) Tone.LIGHT else Tone.OFF, if (lampsOn == 0) "Alle Lichter aus" else "$lampsOn ${if (lampsOn == 1) "Licht" else "Lichter"} an")
    price?.let { SummaryPill(Icons.Rounded.Bolt, priceTone(priceLevel), it) }
    coffee.problems.firstOrNull()?.let { SummaryPill(Icons.Rounded.LocalCafe, Tone.BAD, alertName(it)) }
    if (fansOn.isNotEmpty()) SummaryPill(Icons.Rounded.Air, Tone.AIR, if (fansOn.size == 1) "${fansOn[0]} an" else "${fansOn.size} Lüfter an")
}

/** Reihe, die nur zeigt, was ganz hineinpasst: Anzeigen dürfen die Knöpfe daneben nie aus dem Bild schieben. */
@Composable
private fun FittingRow(modifier: Modifier, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, modifier) { m, c ->
        val gap = 10.dp.roundToPx()
        val p = m.map { it.measure(androidx.compose.ui.unit.Constraints()) }
        var x = 0
        val shown = p.takeWhile { x += it.width + gap; x - gap <= c.maxWidth }
        val h = p.maxOfOrNull { it.height } ?: 0
        layout(c.maxWidth, h) { var at = 0; shown.forEach { it.place(at, (h - it.height) / 2); at += it.width + gap } }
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

private val TILE_BLEED = 10.dp   // Platz am Rand für Rahmen und Vergrößerung der markierten Kachel
private val TILE_GAP = 10.dp

/** Raum: Titel und darunter seine Kacheln (bei Bedarf mehrzeilig). Der Titel macht den Raum nie breiter als die Kacheln, so bleibt das Raster gerade. */
@Composable
private fun Section(title: String, tiles: @Composable RowScope.() -> Unit) {
    var hasFocus by remember { mutableStateOf(false) }
    // Beim Scrollen den ganzen Raum ins Bild holen, nicht nur die ausgewählte Kachel
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(hasFocus) { if (hasFocus) runCatching { bring.bringIntoView() } }
    androidx.compose.ui.layout.Layout(
        content = {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = BS.Text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(TILE_GAP), verticalArrangement = Arrangement.spacedBy(TILE_GAP), content = tiles)
        },
        modifier = Modifier.bringIntoViewRequester(bring).onFocusChanged { hasFocus = it.hasFocus },
    ) { m, c ->
        val body = m[1].measure(c.copy(minWidth = 0, minHeight = 0))
        val head = m[0].measure(androidx.compose.ui.unit.Constraints(maxWidth = body.width))
        val gap = 7.dp.roundToPx()
        layout(body.width, head.height + gap + body.height) { head.place(0, 0); body.place(0, head.height + gap) }
    }
}

/**
 * Räume in einem dichten Raster: gleicher Abstand wie zwischen den Kacheln, alle Kacheln stehen bündig untereinander.
 * Bleibt am Ende einer Reihe Platz, rückt der nächste Raum hinein, der passt; so bleibt rechts nichts leer.
 */
@Composable
private fun RoomFlow(modifier: Modifier, content: @Composable () -> Unit) {
    val grid = remember { TileGrid() }
    androidx.compose.ui.layout.Layout({ androidx.compose.runtime.CompositionLocalProvider(LocalTileGrid provides grid, content = content) }, modifier) { measurables, constraints ->
        val gapX = TILE_GAP.roundToPx(); val gapY = 16.dp.roundToPx()
        val columns = ((constraints.maxWidth + gapX) / (TILE_W.roundToPx() + gapX)).coerceAtLeast(1)
        grid.width = (constraints.maxWidth - gapX * (columns - 1)) / columns
        val p = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val at = arrayOfNulls<androidx.compose.ui.unit.IntOffset>(p.size)
        val left = p.indices.toMutableList()
        var y = 0
        while (left.isNotEmpty()) {
            var x = 0; var h = 0
            val it = left.iterator()
            while (it.hasNext()) {
                val i = it.next()
                if (x > 0 && x + p[i].width > constraints.maxWidth) continue
                at[i] = androidx.compose.ui.unit.IntOffset(x, y)
                x += p[i].width + gapX; h = maxOf(h, p[i].height); it.remove()
            }
            y += h + gapY
        }
        layout(constraints.maxWidth, (y - gapY).coerceAtLeast(0)) { p.forEachIndexed { i, pl -> pl.place(at[i]!!) } }
    }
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

/** Breite von n Kacheln (Kachel 156, Abstand 10) samt Rand; 2 dp Reserve gegen Rundung. */
private fun rowWidthDp(n: Int) = n * 156 + (n - 1) * 10 + 22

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
    // Wächst der Inhalt später noch etwas (Geräte melden sich), hier nachziehen: im Messen selbst geht eine Änderung verloren.
    LaunchedEffect(key, tilesPerRow) {
        androidx.compose.runtime.snapshotFlow { if (scroll) scrollState.maxValue to scrollState.viewportSize else 0 to 0 }.collect { (over, view) ->
            if (view > 0 && over in 1..(view / 10) && squeeze > 0.88f) squeeze *= view.toFloat() / (view + over)
        }
    }
    Box(modifier.layout { measurable, constraints ->
        val maxW = constraints.maxWidth
        val maxH = constraints.maxHeight
        val minScale = (maxW / rowWidthDp(7).dp.toPx()).coerceAtMost(1f) // auf 4K-TVs wären 7 Kacheln schon bei >1 voll: nie min > max
        val s = if (tilesPerRow > 0) (maxW / rowWidthDp(tilesPerRow).dp.toPx()).coerceIn(0.4f, 1.4f) else scale
        // Im Scroll-Modus auf Bildschirmhöhe begrenzen. Sonst sehr hoch, aber endlich: verticalScroll (immer in der Kette, siehe unten)
        // wirft bei unendlicher Höhe; so misst es den ganzen Inhalt und FitToScreen sieht die echte Höhe.
        val inner = androidx.compose.ui.unit.Constraints(maxWidth = (maxW / (if (scroll) s * squeeze else s)).toInt(), maxHeight = if (scroll) (maxH / (s * squeeze)).toInt() else (maxH / s).toInt() * 20)
        val p = measurable.measure(inner)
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
                scaleX = drawS; scaleY = drawS
                alpha = if (settled) 1f else 0f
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
    bambu: de.oettlin.smarthometv.bambu.BambuState, tado: de.oettlin.smarthometv.tado.TadoState, nuki: de.oettlin.smarthometv.nuki.NukiState, ring: de.oettlin.smarthometv.ring.RingState, onOpenSettings: () -> Unit,
    open: (Detail) -> Unit,
) {
    val kind = d.key.substringBefore(':').substringBefore('#'); val id = d.key.substringAfter(':'); val part = d.key.substringAfter('#', "")
    when (kind) {
        "comfee" -> ComfeeTiles(comfee, part, onOpenSettings, toggle = { s -> app.comfee.setPower(!s.on) }, details = { open(Detail.Comfee) })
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
        "tado" -> tado.rooms.firstOrNull { "${it.id}" == id }?.let { r -> TadoTile(r) { open(Detail.Tado(r.id)) } }
        "ring" -> ring.devices.firstOrNull { "${it.id}" == id }?.let { r -> RingTile(r, ring.dings[r.id]) { open(Detail.Ring(r.id)) } }
        "nuki" -> nuki.locks.firstOrNull { "${it.id}" == id }?.let { l -> NukiTile(l) { open(Detail.Nuki(l.id)) } }
        "tibber" -> TibberTiles(tibber, part, { open(Detail.Tibber) }, onOpenSettings)
        "anker" -> AnkerTiles(anker, part, { open(Detail.Anker) }, onOpenSettings)
    }
}

// ---------------------------------------------------------------- Kacheln

@Composable
private fun ComfeeTiles(
    state: ComfeeState,
    part: String,
    onOpenSettings: () -> Unit,
    toggle: (P.Status) -> Unit,
    details: () -> Unit,
) {
    val s = state.status
    if (part.isEmpty()) {
        val status = when {
            !state.configured -> "Einrichten"
            s == null -> if (state.error != null) "Nicht erreichbar" else "Verbinde …"
            !state.online -> "Keine Verbindung"
            s.on -> "Läuft · Ziel ${s.targetHumidity} %"
            else -> "Aus · Ziel ${s.targetHumidity} %"
        }
        AccessoryTile(
            Icons.Rounded.Hvac, BS.Water, "Luftentfeuchter", status, on = s?.on == true, tone = if (s?.on == true) Tone.AIR else Tone.OFF,
            onLongClick = if (s != null) details else null,
            onClick = { if (s != null) toggle(s) else onOpenSettings() },
        )
    }
    if (s == null) return
    if (part == "humidity") {
        AccessoryTile(Icons.Rounded.WaterDrop, BS.Water, "Luftfeuchtigkeit", "${s.currentHumidity} %", on = false, tone = humidityTone(s.currentHumidity),
            effect = TileEffect.Water(s.currentHumidity / 100f), showsFailure = false, onClick = details)
    }
    if (part == "temperature") {
        AccessoryTile(Icons.Rounded.DeviceThermostat, BS.Warm, "Temperatur", "${fmt1(s.temperature)} °C", on = false, tone = temperatureTone(s.temperature), showsFailure = false, onClick = details)
    }
    if (part == "tank") {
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
            TileMenuChip("comfee")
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
            TileMenuChip("hue:${l.id}")
        }
        ControlRow("Helligkeit") {
            LevelSlider(if (l.on) percent(l.brightness) else 0) { p -> app.hue.setLightBrightness(l.id, (p * 254 / 100).coerceAtLeast(1)) }
        }
        Text("Links und rechts regelt, gedrückt halten geht schneller.", fontSize = 13.sp, color = BS.TextDim)
    }
}

/** Alle Lichter eines Raums: OK schaltet zusammen (brennt eines, gehen alle aus). */
@Composable
private fun RoomLightTile(app: App, lamps: List<de.oettlin.smarthometv.Lamp>, onDetail: () -> Unit) {
    val on = lamps.count { it.on && it.reachable }
    AccessoryTile(Icons.Rounded.Lightbulb, BS.Lamp, "Alle Lichter", if (on == 0) "Aus" else "$on von ${lamps.size} an", on = on > 0, onLongClick = onDetail,
        effect = if (on > 0) TileEffect.Light(on / lamps.size.toFloat()) else null,
        onClick = { de.oettlin.smarthometv.switchLamps(app, lamps, on == 0) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomDialog(app: App, room: String, all: List<de.oettlin.smarthometv.Lamp>, hue: de.oettlin.smarthometv.hue.HueState, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    val lamps = all.mapNotNull { it.hue }
    val usable = lamps.filter { it.reachable }
    val on = usable.filter { it.on }
    val count = all.count { it.on && it.reachable }
    DetailPanel(room, if (count == 0) "Alle Lichter aus" else "$count von ${all.size} Lichtern an", onDismiss) {
        ControlRow("") {
            ChipButton(if (count == 0) "Alle einschalten" else "Alle ausschalten", selected = count > 0, modifier = Modifier.focusRequester(focus)) {
                de.oettlin.smarthometv.switchLamps(app, all, count == 0)
            }
            TileMenuChip(de.oettlin.smarthometv.lightsKey(room))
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
