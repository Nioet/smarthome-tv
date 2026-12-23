package de.oettlin.smarthometv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Blinds
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.Doorbell
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.SolarPower
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import de.oettlin.smarthometv.App
import de.oettlin.smarthometv.Climate
import de.oettlin.smarthometv.DeviceRef
import de.oettlin.smarthometv.HomeRoom
import de.oettlin.smarthometv.HomeSnapshot
import de.oettlin.smarthometv.Lamp
import java.util.Locale
import kotlin.math.roundToInt

/** Was die Übersicht öffnen kann. */
sealed interface OverviewTarget {
    data class Tiles(val title: String, val keys: List<String>) : OverviewTarget
    data object Tibber : OverviewTarget
    data object Anker : OverviewTarget
    data class Robo(val duid: String) : OverviewTarget
    data class Printer(val serial: String) : OverviewTarget
    data object Settings : OverviewTarget
}

/** Ein Raum des Grundrisses mit allem, was die App dort kennt. */
class PlanContent(val room: PlanRoom, val devices: List<DeviceRef>, val lamps: List<Lamp>, val climate: List<Climate>, val fans: List<de.oettlin.smarthometv.Fan>, val heating: Boolean, val covers: List<de.oettlin.smarthometv.Cover>) {
    val fanOn = fans.any { it.on }
    val fanStage = fans.mapNotNull { it.stage }.maxOrNull()?.takeIf { it > 0 }
    val lampsOn = lamps.count { it.on && it.reachable }
    val temperature = climate.mapNotNull { it.temperature }.ifEmpty { null }?.average()
    val humidity = climate.mapNotNull { it.humidity }.ifEmpty { null }?.average()
}

/** Räume für das Raster ohne eigenen Plan: dort, wo es Licht, Lüfter oder Messwerte gibt; Sammelräume wie „Strom“ nicht. */
fun gridRooms(app: App, s: HomeSnapshot, all: List<HomeRoom>): List<String> {
    val keys = de.oettlin.smarthometv.climates(app, s).map { it.key }.toSet() + de.oettlin.smarthometv.fans(app, s).map { it.key }
    return all.filter { r -> !r.hidden && r.devices.any { it.key in keys || de.oettlin.smarthometv.lampOf(app, s, it) != null } }.map { it.name }.take(18)
}

/** Geräte den Räumen des Plans zuordnen: nach ihrem Raum; steht der nicht im Plan („Schalter“), nach ihrem Namen („Esszimmer Decke“). */
fun planContents(app: App, s: HomeSnapshot, all: List<HomeRoom>, plan: FloorPlan): List<PlanContent> {
    val by = HashMap<PlanRoom, MutableList<DeviceRef>>()
    all.forEach { r ->
        val room = plan.match(r.name)
        r.devices.forEach { d -> if (!d.key.startsWith("lights:")) (room ?: plan.match(d.name))?.let { by.getOrPut(it) { mutableListOf() } += d } }
    }
    val climate = de.oettlin.smarthometv.climates(app, s).associateBy { it.key }
    val fans = de.oettlin.smarthometv.fans(app, s).filter { it.on && it.reachable }.associateBy { it.key }
    val warm = s.tado.rooms.filter { it.heating > 0 }.map { "tado:${it.id}" }.toSet()
    val covers = de.oettlin.smarthometv.covers(app, s).associateBy { it.key }
    return plan.rooms.map { p ->
        val d = by[p].orEmpty()
        PlanContent(p, d, d.mapNotNull { de.oettlin.smarthometv.lampOf(app, s, it) }, d.mapNotNull { climate[it.key] }, d.mapNotNull { fans[it.key] }, d.any { it.key in warm }, d.mapNotNull { covers[it.key] })
    }
}

/** Wie weit die Rollläden je Fenster zu sind; null, wo keiner bekannt ist. */
fun windowsClosed(plan: FloorPlan, rooms: List<PlanContent>): List<Float?> = plan.windows.mapIndexed { i, w ->
    val list = if (w.shutter != null) rooms.flatMap { it.covers }.filter { w.shutter in it.name.lowercase() } else rooms.firstOrNull { it.room == plan.windowRooms[i] }?.covers.orEmpty()
    list.map { it.closed }.ifEmpty { null }?.average()?.toFloat()
}

/** Ob das Fenster oder die Tür laut Kontakt offen ist; null ohne (erreichbaren) Kontakt. */
fun windowsOpen(plan: FloorPlan, s: HomeSnapshot): List<Boolean?> = plan.windows.map { w ->
    if (w.contact == null) null else s.homee.nodes.values.firstOrNull { w.contact in it.name.lowercase() && it.available }
        ?.attr(de.oettlin.smarthometv.homee.HomeeType.OPEN_CLOSE)?.let { it.value > 0 }
}

@Composable
fun Overview(app: App, s: HomeSnapshot, plan: FloorPlan, rooms: List<PlanContent>, canSwitch: Boolean, header: @Composable () -> Unit, open: (OverviewTarget) -> Unit) {
    val modules = app.modules.value
    val start = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { start.requestFocus() } }
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    LaunchedEffect(Unit) { activity?.reportFullyDrawn() }
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        header()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val gap = 12.dp
            val planW = minOf(maxWidth - 224.dp - gap, (maxHeight - 72.dp - gap) * (plan.width / plan.height))
            val planH = planW * (plan.height / plan.width)
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                Column(Modifier.width(planW).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Plan(app, s, plan, rooms, canSwitch, Modifier.size(planW, planH), start) { r -> val hidden = app.prefs.hiddenDevices; open(OverviewTarget.Tiles(r.room.name, r.devices.map { it.key }.filter { it !in hidden })) }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        if (modules.roborock) s.robo.devices.firstOrNull().let { r ->
                            StatusCard(Icons.Rounded.CleaningServices, if (r != null && r.online && roborockBusy(r)) Tone.ACTIVE else Tone.OFF, "Saugroboter", r?.let { roborockStatus(it) } ?: "Lade …", Modifier.weight(1f)) {
                                r?.let { open(OverviewTarget.Robo(it.duid)) }
                            }
                        }
                        if (modules.bambu) s.bambu.printers.firstOrNull().let { p ->
                            StatusCard(Icons.Rounded.Print, when { p == null -> Tone.OFF; p.printing -> Tone.ACTIVE; p.finished -> Tone.DONE; else -> Tone.OFF }, "3D-Druck", p?.let { bambuStatus(it) } ?: "Lade …", Modifier.weight(1.3f),
                                progress = p?.takeIf { it.printing }?.percent, detail = p?.takeIf { it.online }?.let { bambuTempsShort(it) }.orEmpty()) { p?.let { open(OverviewTarget.Printer(it.serial)) } }
                        }
                        if (modules.nuki || modules.ring) DoorCard(s, modules.nuki, modules.ring, Modifier.weight(0.9f)) { keys ->
                            open(if (keys.isEmpty()) OverviewTarget.Settings else OverviewTarget.Tiles("Türen", keys))
                        }
                        val fans = remember(s, rooms) { de.oettlin.smarthometv.fans(app, s) }
                        val on = fans.filter { it.on && it.reachable }
                        StatusCard(Icons.Rounded.Air, if (on.isNotEmpty()) Tone.AIR else Tone.OFF, "Lüfter",
                            when { fans.isEmpty() -> "Keiner eingerichtet"; on.isEmpty() -> if (fans.size == 1) "Aus" else "Alle aus"; on.size == 1 -> "${on[0].shortName} an"; else -> "${on.size} von ${fans.size} an" },
                            Modifier.weight(1f), detail = on.filter { it.stage == 2 }.joinToString { it.shortName }, detailSign = { FanSign(2, Color.White); Spacer(Modifier.width(4.dp)) }) { open(OverviewTarget.Tiles("Lüfter", fans.map { it.key })) }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    if (modules.tibber) PriceCard(s, Modifier.weight(1f)) { open(OverviewTarget.Tibber) }
                    if (modules.anker) EnergyCard(s, Modifier.weight(1f)) { open(OverviewTarget.Anker) }
                    ClimateCard(rooms, de.oettlin.smarthometv.climates(app, s), Modifier.weight(1f)) { keys ->
                        open(if (keys.isEmpty()) OverviewTarget.Settings else OverviewTarget.Tiles("Raumklima", keys))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Grundriss

@Composable
private fun Plan(app: App, s: HomeSnapshot, plan: FloorPlan, rooms: List<PlanContent>, canSwitch: Boolean, modifier: Modifier, start: FocusRequester, onOpen: (PlanContent) -> Unit) {
    var marked by remember { mutableStateOf<String?>(null) }
    BoxWithConstraints(modifier) {
        val scale = with(LocalDensity.current) { maxWidth.toPx() } / plan.width
        val unit = maxWidth / plan.width
        val paths = remember(scale, plan) { plan.Paths(scale) }
        val lit = remember(rooms) { rooms.filter { it.lampsOn > 0 }.map { it.room }.toSet() }
        val closed = remember(rooms, plan) { windowsClosed(plan, rooms) }
        val modules = app.modules.value
        val locks = if (modules.nuki) s.nuki.locks.filter { !it.opener } else emptyList()
        val lock = doorLock(locks)
        val solar = s.anker.solarPower.takeIf { modules.anker }; val soc = s.anker.batterySoc.takeIf { modules.anker }
        val opened = remember(plan, s.homee) { windowsOpen(plan, s) }
        val drawn = remember(lit, closed, opened, lock, solar, soc) { PlanLive(lit, closed, opened, lock?.color, (solar ?: 0.0) >= 5, soc?.let { (it / 100).toFloat() }) }
        val windowed = remember(plan) { plan.windowRooms.filterNotNull().toSet() }
        Canvas(Modifier.fillMaxSize()) { with(plan) { drawPlan(paths, drawn) } }
        // Die Markierung eigens zeichnen: beim Navigieren bleibt der Plan darunter unverändert
        Canvas(Modifier.fillMaxSize()) {
            val i = plan.rooms.indexOfFirst { it.name == marked }
            if (i >= 0) {
                drawPath(paths.rooms[i], (if (BS.light) BS.Accent else Color.White).copy(alpha = 0.14f))
                drawPath(paths.rooms[i], if (BS.light) BS.Accent else Color.White, style = Stroke(3.dp.toPx()))
            }
        }
        val shared = remember(plan) { plan.zones.flatMap { it.rooms }.toSet() }   // zeigen ihre Temperatur gemeinsam
        val first = remember(plan) { (plan.rooms.firstOrNull { it.name.startsWith("Wohn", true) } ?: plan.rooms.firstOrNull())?.name }
        rooms.forEach { r -> androidx.compose.runtime.key(r.room.name) {
            val b = r.room.box
            val ok = remember { OkPress() }
            val narrow = unit * b.width < 96.dp
            val below = narrow || unit * b.width < (r.room.name.length * 7 + 46).dp   // Symbole passen hier nicht neben den Namen
            val live by androidx.compose.runtime.rememberUpdatedState(canSwitch)   // mit dem gespeicherten Stand nicht schalten
            val current by androidx.compose.runtime.rememberUpdatedState(r)
            Column(
                Modifier.offset(unit * b.left, unit * b.top).size(unit * b.width, unit * b.height)
                    .then(if (r.room.name == first) Modifier.focusRequester(start) else Modifier)
                    .onFocusChanged { if (it.isFocused) marked = r.room.name else if (marked == r.room.name) marked = null }
                    // Wie bei „Alle Lichter“: halten schaltet hier das Licht des Raums, OK öffnet den Raum
                    .onPreviewKeyEvent { e -> ok.handle(e, short = { if (current.devices.isNotEmpty()) onOpen(current) },
                        long = { if (live && current.lamps.isNotEmpty()) de.oettlin.smarthometv.switchLamps(app, current.lamps, current.lampsOn == 0) }) }
                    .focusable()
                    .padding(horizontal = if (narrow) 4.dp else 7.dp, vertical = 5.dp),
            ) {
                val ink = BS.Text
                val signs: @Composable () -> Unit = {
                    if (r.lamps.isNotEmpty()) Icon(Icons.Rounded.Lightbulb, if (r.lampsOn > 0) "Licht an" else "Licht aus", tint = if (r.lampsOn > 0) Tone.LIGHT.color else BS.TextDim.copy(alpha = 0.6f), modifier = Modifier.size(12.dp))
                    if (r.fanOn) FanSign(r.fanStage, BS.Fan)
                    if (r.heating) HeatSign()
                    if (r.room in plan.entranceRooms && lock != null) Icon(if (lock == DoorLock.LOCKED) Icons.Rounded.Lock else Icons.Rounded.LockOpen, lock.title, tint = lock.color, modifier = Modifier.size(13.dp))
                    // Ohne gezeichnete Fenster (Raster) steht der Rollladen als Symbol beim Namen
                    if (r.room !in windowed && r.covers.any { it.closed > 0.5f }) Icon(Icons.Rounded.Blinds, "Rollladen zu", tint = BS.TextDim, modifier = Modifier.size(12.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(r.room.name, fontSize = if (narrow) 11.sp else 12.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, softWrap = false)
                    if (!below) signs()
                }
                if (below) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { signs() }
                if (r.room.name !in shared) r.temperature?.let { Text(degrees(it), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1) }
                // Im schmalen Flur ist für die dritte Zeile kein Platz
                if (r.room.name !in shared && unit * b.height > 60.dp) r.humidity?.let { Text("${it.roundToInt()} %", fontSize = 11.sp, color = BS.TextDim, maxLines = 1) }
            }
        } }
        plan.zones.forEach { z ->
            val c = rooms.filter { it.room.name in z.rooms }.flatMap { it.climate }
            val t = c.mapNotNull { it.temperature }; val h = c.mapNotNull { it.humidity }
            if (t.isNotEmpty() || h.isNotEmpty()) Box(Modifier.offset(unit * z.x - 70.dp, unit * z.y - 16.dp).size(140.dp, 32.dp), contentAlignment = Alignment.Center) {
                Row(Modifier.background(BS.Panel, CircleShape).padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (t.isNotEmpty()) Text(degrees(t.average()), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BS.Text, maxLines = 1)
                    if (h.isNotEmpty()) Text("${h.average().roundToInt()} %", fontSize = 12.sp, color = BS.TextDim, maxLines = 1)
                }
            }
        }
    }
}

/** Wohnungstür im Plan. Unbekannt (nicht erreichbar) zeigt nichts, statt etwas Falsches. */
private enum class DoorLock(val title: String, val color: Color) {
    LOCKED("Verriegelt", Color(0xFF3DBB6C)), UNLOCKED("Nicht verriegelt", Color(0xFFF0912B)), TROUBLE("Schloss prüfen", Color(0xFFE5534B))
}

private fun doorLock(locks: List<de.oettlin.smarthometv.nuki.NukiLock>): DoorLock? = when {
    locks.isEmpty() || locks.any { !it.online } -> null
    locks.any { it.trouble } -> DoorLock.TROUBLE
    locks.all { it.locked && !it.doorOpen } -> DoorLock.LOCKED
    else -> DoorLock.UNLOCKED
}

/** Lüfter an: klein und blass bei Grundlast (1), groß und kräftig bei starker Stufe (2), dazwischen ohne Stufen (null). */
@Composable
private fun FanSign(stage: Int?, color: Color) = Icon(Icons.Rounded.Air, when (stage) { 1 -> "Lüfter Grundlast"; 2 -> "Lüfter stark"; else -> "Lüfter an" },
    tint = if (stage == 1) color.copy(alpha = 0.55f) else color, modifier = Modifier.size(when (stage) { 1 -> 11.dp; 2 -> 18.dp; else -> 13.dp }))

/** Heizkörper mit aufsteigender Wärme: Hier heizt es gerade. */
@Composable
private fun HeatSign() = Canvas(Modifier.size(15.dp)) {
    val u = size.width / 15f; val c = BS.Warm; val w = 1.5f * u
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(c, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w, androidx.compose.ui.graphics.StrokeCap.Round)
    for (x in listOf(3f, 6f, 9f, 12f)) line(x, 7.5f, x, 13.5f)
    line(1.5f, 9f, 13.5f, 9f); line(1.5f, 12f, 13.5f, 12f)
    for (x in listOf(4.5f, 7.5f, 10.5f)) { line(x, 5f, x + 0.9f, 3.4f); line(x + 0.9f, 3.4f, x, 1.5f) }
}

// ---------------------------------------------------------------- Karten

@Composable
private fun Card(modifier: Modifier, tone: Tone = Tone.OFF, onClick: () -> Unit, vertical: androidx.compose.ui.unit.Dp = 10.dp, content: @Composable ColumnScope.(ink: Color) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(BS.tileRadius)
    val neutral = tone == Tone.OFF || tone.calm
    Surface(
        onClick = onClick, modifier = modifier.fillMaxWidth().fillMaxHeight().onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = if (neutral) ClickableSurfaceDefaults.colors(containerColor = BS.TileOff, focusedContainerColor = BS.TileOffFocused, pressedContainerColor = BS.TileOffFocused)
            else ClickableSurfaceDefaults.colors(containerColor = tone.color, focusedContainerColor = tone.color, pressedContainerColor = tone.color),
        border = ClickableSurfaceDefaults.border(border = BS.glassEdge?.let { Border(it, shape = shape) } ?: Border.None,
            focusedBorder = Border(androidx.compose.foundation.BorderStroke(3.dp, if (BS.light) BS.Accent else Color.White), shape = shape)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
    ) { Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = vertical)) { content(if (neutral) BS.Text else Color.White) } }
}

@Composable
private fun CardTitle(icon: ImageVector, tint: Color, title: String, ink: Color, right: String = "") {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
        Spacer(Modifier.weight(1f))
        if (right.isNotEmpty()) Text(right, fontSize = 12.sp, color = ink.copy(alpha = 0.72f), maxLines = 1)
    }
}

@Composable
private fun StatusCard(icon: ImageVector, tone: Tone, title: String, status: String, modifier: Modifier, progress: Int? = null, detail: String = "", detailSign: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Card(modifier, tone, onClick, if (detail.isEmpty()) 10.dp else 7.dp) { ink ->
        CardTitle(icon, ink, title, ink)
        Spacer(Modifier.weight(1f))
        Text(status, fontSize = 14.sp, lineHeight = 17.sp, color = ink.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail.isNotEmpty()) Row(Modifier.height(14.dp), verticalAlignment = Alignment.CenterVertically) { detailSign(); Text(detail, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp, color = ink.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (progress != null) Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0, 100) / 100f).height(4.dp).background(Color.White))
        }
    }
}

/** Schlösser und Klingel zusammen: Klingeln geht vor, dann das Schloss, sonst der Zustand der Klingel. */
@Composable
private fun DoorCard(s: HomeSnapshot, nuki: Boolean, ring: Boolean, modifier: Modifier, onClick: (List<String>) -> Unit) {
    val locks = if (nuki) s.nuki.locks else emptyList()
    val bells = if (ring) s.ring.devices else emptyList()
    val ringing = bells.firstOrNull { ringsNow(s.ring.dings[it.id]) }
    val tone = when {
        ringing != null -> Tone.ACTIVE
        locks.isEmpty() -> Tone.OFF
        locks.all { nukiTone(it) == Tone.GOOD || it.opener } -> Tone.GOOD
        else -> locks.map { nukiTone(it) }.let { t -> listOf(Tone.BAD, Tone.WARN, Tone.ACTIVE).firstOrNull { it in t } ?: Tone.OFF }
    }
    val text = when {
        ringing != null -> "Es klingelt"
        locks.isNotEmpty() -> nukiSummary(locks)
        nuki && !s.nuki.configured -> "Nuki: Token fehlt"
        nuki && !s.nuki.loaded -> s.nuki.error ?: "Lade …"
        bells.isNotEmpty() -> if (bells.size == 1) ringStatus(bells[0], null) else "${bells.size} Geräte"
        ring && !s.ring.loggedIn -> "Ring: anmelden"
        ring && s.ring.loaded && s.ring.places.size > 1 -> "Standort wählen"
        ring && !s.ring.loaded -> s.ring.error ?: "Lade …"
        else -> "Keine Geräte"
    }
    StatusCard(if (ringing != null || locks.isEmpty()) Icons.Rounded.Doorbell else if (tone == Tone.GOOD) Icons.Rounded.Lock else Icons.Rounded.LockOpen, tone, "Türen", text, modifier) {
        onClick(locks.map { "nuki:${it.id}" } + bells.map { "ring:${it.id}" })
    }
}

@Composable
private fun PriceCard(s: HomeSnapshot, modifier: Modifier, onClick: () -> Unit) {
    val t = s.tibber
    Card(modifier, onClick = onClick) { ink ->
        val now = t.current
        val tone = priceTone(now?.level)
        CardTitle(Icons.Rounded.Bolt, if (tone == Tone.OFF) ink else tone.color, "Strom", ink, now?.let { levelName(it.level) } ?: "")
        Text(now?.let { cents(it.total) } ?: t.error ?: "Lade …", fontSize = 24.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
        val coming = remember(t) { val from = java.time.OffsetDateTime.now().minusHours(1); t.prices.filter { it.startsAt.isAfter(from) }.take(96) }
        Canvas(Modifier.fillMaxWidth().weight(1f).padding(vertical = 4.dp)) {
            if (coming.size > 1) {
                val max = coming.maxOf { it.total }.coerceAtLeast(0.01); val w = size.width / coming.size
                coming.forEachIndexed { i, p ->
                    val h = (p.total.coerceAtLeast(0.0) / max * size.height).toFloat().coerceAtLeast(2f)
                    drawRect(if (i == 0) ink else levelColor(p.level).copy(alpha = 0.8f), androidx.compose.ui.geometry.Offset(i * w, size.height - h), androidx.compose.ui.geometry.Size(maxOf(w - 1f, 1f), h))
                }
            }
        }
        val best = t.cheapestAhead?.let { "Günstig ${if (it.isTomorrow) "morgen " else ""}${it.startsAt.toLocalTime().toString().take(5)} Uhr" }
        val live = t.power?.takeIf { t.liveEnabled }?.let { watts(it) }
        Text(listOfNotNull(live, best).joinToString(" · "), fontSize = 12.sp, color = BS.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EnergyCard(s: HomeSnapshot, modifier: Modifier, onClick: () -> Unit) {
    val a = s.anker
    Card(modifier, onClick = onClick) { ink ->
        CardTitle(Icons.Rounded.SolarPower, BS.Lamp, "Energie", ink)
        if (a.updated == 0L) { Text(a.error ?: "Lade …", fontSize = 14.sp, color = BS.TextDim, maxLines = 2); return@Card }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth()) {
            Value("Solar", a.solarPower?.let { watts(it) } ?: "–", ink, Modifier.weight(1f))
            Value("Haus", a.homeLoad?.let { watts(it) } ?: "–", ink, Modifier.weight(1f))
        }
        Spacer(Modifier.weight(1f))
        val soc = a.batterySoc?.toInt()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Akku", fontSize = 12.sp, color = BS.TextDim)
            Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(ink.copy(alpha = 0.14f))) {
                Box(Modifier.fillMaxWidth((soc ?: 0).coerceIn(0, 100) / 100f).height(8.dp).background(if ((soc ?: 0) < 20) Tone.BAD.color else Tone.GOOD.color))
            }
            Text(soc?.let { "$it %" } ?: "–", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ink)
        }
        a.gridPower?.let { g -> Text(if (g < -5) "Speist ${watts(-g)} ein" else "Netz ${watts(g.coerceAtLeast(0.0))}", fontSize = 12.sp, color = BS.TextDim, maxLines = 1, modifier = Modifier.padding(top = 4.dp)) }
    }
}

@Composable
private fun Value(label: String, value: String, ink: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = BS.TextDim, maxLines = 1)
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
    }
}

@Composable
private fun ClimateCard(rooms: List<PlanContent>, all: List<Climate>, modifier: Modifier, onClick: (List<String>) -> Unit) {
    val outdoor = remember(rooms) { rooms.filter { it.room.outdoor }.flatMap { r -> r.climate.map { it.key } }.toSet() }
    val inside = all.filter { it.key !in outdoor }
    Card(modifier, onClick = { onClick(all.map { it.key }) }) { ink ->
        CardTitle(Icons.Rounded.DeviceThermostat, BS.Warm, "Raumklima", ink, if (inside.size > 1) "Mittelwert" else "")
        if (all.isEmpty()) {
            Spacer(Modifier.weight(1f))
            Text("Noch keine Messwerte. OK öffnet die Einstellungen, dort tado° anmelden.", fontSize = 13.sp, color = BS.TextDim)
            Spacer(Modifier.weight(1f))
            return@Card
        }
        val t = inside.mapNotNull { it.temperature }; val h = inside.mapNotNull { it.humidity }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth()) {
            Value("Temperatur", if (t.isEmpty()) "–" else degrees(t.average()), ink, Modifier.weight(1f))
            Value("Feuchtigkeit", if (h.isEmpty()) "–" else "${h.average().roundToInt()} %", ink, Modifier.weight(1f))
        }
        Spacer(Modifier.weight(1f))
        fun span(label: String, c: Climate?, v: String) = c?.let { "$label: ${it.room} $v" }
        val cold = inside.filter { it.temperature != null }.takeIf { it.size > 1 }?.minByOrNull { it.temperature!! }
        val damp = inside.filter { it.humidity != null }.takeIf { it.size > 1 }?.maxByOrNull { it.humidity!! }
        span("Kühlster", cold, cold?.temperature?.let(::degrees) ?: "")?.let { Text(it, fontSize = 12.sp, color = BS.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        span("Feuchtester", damp, damp?.humidity?.let { "${it.roundToInt()} %" } ?: "")?.let { Text(it, fontSize = 12.sp, color = if (damp!!.humidity!! > 65) BS.Warn else BS.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}
