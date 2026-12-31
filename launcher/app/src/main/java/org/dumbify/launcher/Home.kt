package org.dumbify.launcher

import androidx.compose.runtime.getValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TileSize = 66.dp
private val Inset = 15.dp
private val RowGap = 6.dp
/** The dock's corners share a centre with the icons inside it: icon radius plus the gap around it. */
private val DockRadius = TileSize * 0.3f + Inset

@Composable
fun Home(state: Launcher) = if (sideways) NightStand(state) else Upright(state)

@Composable
private fun Upright(state: Launcher) {
    // Containers first, content after. The dock's glass is behind every icon, not wrapped around its own.
    Box(Modifier.fillMaxSize().padding(16.dp, 0.dp, 16.dp, 20.dp), Alignment.BottomCenter) { Box(Modifier.arrive(5).fillMaxWidth().height(TileSize + Inset * 2).glass(DockRadius)) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        // The two cards are always square. Only where a short screen has no room for everything are they a little smaller.
        val words = LocalDensity.current.fontScale
        val rows = state.rows.size - 1
        val rest = 20.dp + (if (Store.showTime) 28.dp + 108.dp * words else 80.dp) + (if (!Store.showPeople) 0.dp else if (state.people.isEmpty()) 48.dp else 58.dp + 19.dp * words) +
            (TileSize + 7.dp + 18.dp * words) * rows + RowGap * (rows - 1) + 44.dp + TileSize + Inset * 2 + 20.dp + 12.dp
        // What is left over goes between the rows first, as far as that looks good.
        val spare = (maxHeight - rest - (maxWidth - 12.dp) / 2).coerceAtLeast(0.dp)
        val between = (RowGap + spare * 0.45f).coerceAtMost(24.dp)
        val card by animateDpAsState((maxHeight - rest).coerceIn(92.dp, (maxWidth - 12.dp) / 2), spring(0.9f, 300f), label = "card")
        val low by animateFloatAsState(if (rows > 1) 1f else 0f, spring(0.9f, 300f), label = "low")
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().arrive(0).padding(start = 10.dp, top = 18.dp, end = 4.dp)) {
                Box(Modifier.weight(1f)) { if (Store.showTime) TimeAndDate(state, 84) }
                Box(Modifier.padding(top = 10.dp)) { GlassButton("settings", "Settings") { state.go(Screen.Settings) } }
            }
            if (Store.showWeather || Store.showEvent) Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth().arrive(1), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) { Cards(state, card) }
            Spacer(Modifier.weight(1f))
            if (Store.showPeople) {
                Box(Modifier.arrive(2)) { People(state) }
                Spacer(Modifier.weight(1f))
            }
            Column(Modifier.arrive(3), Arrangement.spacedBy(between)) { 
                Four(Store.first.toList()) { _, i -> Slot(state, i, true) }
                AnimatedVisibility(rows > 1, enter = fadeIn(tween(240)) + expandVertically(spring(0.9f, 300f)), exit = fadeOut(tween(160)) + shrinkVertically(spring(0.9f, 300f))) { Four(Store.more.toList()) { _, i -> Slot(state, i, true) } }
            }
            // Two rows sit low, close to each other and to the dock, and leave the space above them.
            Spacer(Modifier.weight(1.2f - 0.95f * low.coerceIn(0f, 1f)))
            // Only here when something is waiting. The space stays, so nothing jumps.
            Box(Modifier.arrive(4).height(44.dp)) { Waiting(state) }
            Spacer(Modifier.weight(0.6f - 0.45f * low.coerceIn(0f, 1f)))
            Box(Modifier.arrive(5).fillMaxWidth().height(TileSize + Inset * 2), Alignment.Center) { Four(Store.dock.toList()) { _, i -> Slot(state, i, false) } }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** On its side the phone is a night stand clock: time and the two cards on the left, every icon in one block on the right. */
@Composable
private fun NightStand(state: Launcher) = BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp, 8.dp, 16.dp, 14.dp)) {
    val rows = state.rows.size
    val tile = ((maxHeight - Inset * 2 - 24.dp) / 3).coerceIn(44.dp, 72.dp)
    val gap = ((maxHeight - Inset * 2 - tile * 3) / 2).coerceIn(8.dp, 18.dp)
    // What waits is told under the apps where they leave room for it, and otherwise under the cards.
    val waiting = @Composable { if (Store.holding && HoldService.held.isNotEmpty()) Box(Modifier.arrive(4)) { Waiting(state) } }
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().arrive(0).padding(start = 8.dp, bottom = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (Store.showTime) TimeAndDate(state, 72)
                if (Store.showPeople && state.people.isNotEmpty()) Box(Modifier.width(200.dp).arrive(2)) { People(state, 44.dp) }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val card = minOf(maxHeight, (maxWidth - 12.dp) / 2)
                Row(Modifier.fillMaxSize().arrive(1), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Cards(state, card) }
            }
            if (rows > 2) waiting()
        }
        Column(Modifier.width(tile * 4 + gap * 3 + Inset * 2)) {
            Box(Modifier.fillMaxWidth().height(tile * rows + gap * (rows - 1) + Inset * 2)) {
                Box(Modifier.fillMaxSize().arrive(2).glass(tile * 0.3f + Inset))
                Column(Modifier.fillMaxSize().padding(Inset), Arrangement.SpaceBetween) {
                    state.rows.forEachIndexed { n, row -> Row(Modifier.fillMaxWidth().arrive(3 + n), Arrangement.SpaceBetween) { for (i in row) Box(Modifier.size(tile)) { Slot(state, i, false, tile) } } }
                }
            }
            if (rows < 3) waiting()
        }
        // At the very edge, level with the clock.
        Box(Modifier.fillMaxHeight().arrive(5).padding(top = 14.dp)) { GlassButton("settings", "Settings", 48.dp) { state.go(Screen.Settings) } }
    }
}

@Composable
private fun TimeAndDate(state: Launcher, size: Int) = Column {
    val face = rememberClock(bare = true)
    Rolling(face(state.now.toLocalTime()), size, tight = -0.045f)
    T(state.now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), 18, Modifier.padding(start = 3.dp, top = 6.dp), 500, lines = 1)
}

/** Weather and the next event, in whichever order they were left. */
@Composable
private fun Cards(state: Launcher, side: Dp) {
    val place = Modifier.size(side); val shape = Modifier.fillMaxSize()
    // The corners belong to the size, so that a smaller card is the same shape and not a rounder one.
    val corner = side * 0.25f
    val clock = rememberClock()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { state.reload() }
    Store.cards.filter { if (it == "weather") Store.showWeather else Store.showEvent }.forEachIndexed { i, card ->
        Movable(state.drag, "cards", i, place, { state.go(if (card == "weather") Screen.Weather else Screen.Home) }, { _, _ -> Store.swapCards() }) {
            if (card == "weather") WeatherCard(state, shape, corner) else EventCard(state, shape, corner, clock) { ask.launch(Manifest.permission.READ_CALENDAR) }
        }
    }
}

@Composable
private fun People(state: Launcher, size: Dp = 52.dp) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { state.reload() }
    when {
        !context.can(Manifest.permission.READ_CONTACTS) -> Quiet("users", "Show favorite people") { ask.launch(Manifest.permission.READ_CONTACTS) }
        state.people.isEmpty() -> Quiet("user-plus", "Star a contact to see them here") { context.go(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)) }
        else -> {
            val people = state.people.sortedBy { p -> Store.order.indexOf(p.name).let { if (it < 0) 99 else it } }.take(4)
            Four(people, if (size < 52.dp) size + 4.dp else TileSize, if (size < 52.dp) 0.dp else Inset) { i, p ->
                val menu = { state.sheet = Sheet(p.name, listOf(Action("phone", "Call") { state.call(p.number) }, Action("message-circle", "Send a message") { state.chat(p.number, p.name) })) }
                Movable(state.drag, "people", i, onHold = menu, onSwap = { a, b ->
                    Store.arrange(people.map { it.name }.toMutableList().also { it[a] = it[b].also { _ -> it[b] = it[a] } })
                }) {
                    Column(Modifier.tap(label = "Call or message ${p.name}", onClick = menu), horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(p.name, size); T(p.name.substringBefore(' '), 15, Modifier.padding(top = 6.dp), 500, lines = 1, least = 12)
                    }
                }
            }
        }
    }
}

@Composable
private fun Waiting(state: Launcher) {
    val clock = rememberClock()
    val waiting = if (Store.holding) HoldService.held.size else 0
    if (waiting > 0) Quiet("hourglass", "$waiting held until " + clock(nextDelivery(LocalDateTime.now(), Store.times).toLocalTime())) { state.go(Screen.Held) }
}

/** Four across, on the same columns everywhere: people, apps and dock. */
@Composable
private fun <X> Four(items: List<X>, width: Dp = TileSize, inset: Dp = Inset, cell: @Composable (Int, X) -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = inset), Arrangement.SpaceBetween) {
    items.forEachIndexed { i, it -> Box(Modifier.width(width), Alignment.TopCenter) { cell(i, it) } }
    repeat(4 - items.size) { Spacer(Modifier.width(width)) }
}

@Composable
private fun Slot(state: Launcher, i: Int, label: Boolean, size: Dp = TileSize) {
    val context = LocalContext.current
    val app = state.slot(i)
    val tools = Store.slots[i] == Store.TOOLS
    val extra = i in Store.more
    val change = Action("layout-grid", if (app == null) "Choose an app" else "Change this app") { state.pick(i) }
    val menu = { state.sheet = Sheet(if (tools) "Tools" else app?.label ?: "Empty space", listOf(change) + if (app == null || tools) emptyList() else listOfNotNull(Action("settings", "App info") { Apps.info(context, app) }, if (extra) Action("close", "Remove from the home screen") { Store.setSlot(i, "") } else null)) }
    val d = state.drag
    val quiet = d.group == "apps" && ((d.from == i && d.over in Store.dock) || (d.from in Store.dock && d.over == i))
    Movable(d, "apps", i, onHold = menu, onSwap = { a, b -> Store.swapSlots(a, b) { state.slot(it)?.key.orEmpty() } }) {
        if (app != null) AppCell(app, size, label = label, quiet = quiet) { state.open(app) }
        else if (extra) Spacer(Modifier.size(size))                               // a free place, which something can be moved to
        else Column(Modifier.tap(label = if (tools) "Open" else "Choose an app") { if (tools) state.go(Screen.Tools) else state.pick(i) }.says(if (tools) "Tools" else "Empty space"), horizontalAlignment = Alignment.CenterHorizontally) {
            if (tools) Tile("layout-grid", size) else Box(Modifier.size(size).glass(size * 0.3f), Alignment.Center) { Glyph(Apps.defaults.getOrElse(i) { "layout-grid" }, 28.dp) }
            if (label) T(if (tools) "Tools" else "Choose", 14, Modifier.padding(top = 7.dp).graphicsLayer { alpha = if (quiet) 0f else 1f }, 500)
        }
    }
}

@Composable
private fun Quiet(glyph: String, text: String, onClick: () -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
    Row(Modifier.tap(onClick = onClick).height(48.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        Glyph(glyph, 17.dp)
        AnimatedContent(text, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) }, label = "quiet") { T(it, 16, weight = 500) }
    }
}

/**
 * Lays a card out at one size and scales it to the space there is, text and gaps together, so nothing is cut off
 * on a narrow phone, with large text, or with the phone on its side.
 */
@Composable
private fun Fitted(content: @Composable ColumnScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val d = LocalDensity.current
    val room = minOf(maxWidth / 184.dp, maxHeight / 168.dp)
    val scale = room.coerceIn(0.5f, 1.5f) * minOf(1f, 1.25f / d.fontScale)
    CompositionLocalProvider(LocalDensity provides Density(d.density * scale, d.fontScale)) { Column(Modifier.fillMaxSize().padding(22.dp), content = content) }
}

@Composable
private fun WeatherCard(state: Launcher, shape: Modifier, corner: Dp) = Box(shape.tap(corner) { state.go(Screen.Weather) }.glass(corner)) {
    val sky = state.sky
    Fitted {
        Glyph(if (sky?.wet != false) "cloud-rain" else "sun", 34.dp)
        Spacer(Modifier.weight(1f))
        when {
            Store.latLon.isEmpty() -> T("Set up weather", 20, weight = 600, lines = 2)
            sky == null -> T(if (state.skyFailed) "Weather is offline" else "Checking the sky", 18, weight = 500, lines = 2)
            else -> { Rolling("${sky.temperature}°", 50, tight = -0.04f); T(sky.line, 16, Modifier.padding(top = 6.dp), 500, lines = 1, least = 11) }
        }
    }
}

@Composable
private fun EventCard(state: Launcher, shape: Modifier, corner: Dp, clock: (java.time.LocalTime) -> String, ask: () -> Unit) {
    val context = LocalContext.current
    val event = state.event
    val allowed = context.can(Manifest.permission.READ_CALENDAR)
    Box(
        shape.tap(corner) {
            if (!allowed) ask()
            else if (event != null) context.go(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id)))
            else context.go(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR))
        }.glass(corner),
    ) {
        Fitted {
            if (!allowed) { Glyph("calendar", 34.dp); Spacer(Modifier.weight(1f)); T("Show your next event", 20, weight = 600, lines = 3) }
            else if (event == null) {
                T("Next", 16, weight = 600, color = Peach); T("Nothing planned", 25, Modifier.padding(top = 8.dp), 600, line = 1.15f, lines = 2, least = 18)
                Spacer(Modifier.weight(1f)); T("For the next 24 hours", 16, weight = 500, lines = 1, least = 11)
            } else {
                val at = Instant.ofEpochMilli(event.begin).atZone(ZoneId.systemDefault())
                T("Next, " + clock(at.toLocalTime()), 16, weight = 600, color = Peach, lines = 1, least = 11)
                T(event.title, 25, Modifier.padding(top = 8.dp), 600, line = 1.15f, lines = 2, least = 16)
                Spacer(Modifier.weight(1f))
                T(if (at.toLocalDate() == state.now.toLocalDate()) "Today" else "Tomorrow", 16, weight = 500, lines = 1)
            }
        }
    }
}
