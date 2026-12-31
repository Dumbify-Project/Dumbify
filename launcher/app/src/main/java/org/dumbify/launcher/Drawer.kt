package org.dumbify.launcher

import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round
import androidx.compose.ui.util.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.absoluteValue

private val Chip = 62.dp

/** An icon being moved around the drawer: where it is, what it is over, and the order it would leave behind. */
class Shelving {
    val drag = Dragging()
    private var shown by mutableStateOf<List<Entry>>(emptyList())
    /** Every change to the drawer comes through here, so a folder can never just vanish. */
    var list: List<Entry>
        get() = shown
        set(next) {
            if (next == shown) return
            val i = shown.indexOfFirst { old -> old is Folder && next.none { it.id == old.id } }
            if (i >= 0 && cell.width > 0f) { leaving = Leaving(shown[i] as Folder, i, open != (shown[i] as Folder).id && grown.value == 0f); left = 0f }
            shown = next
        }
    /** A folder on its way out: its glass shrinks away while its apps grow back out of it. */
    class Leaving(val folder: Folder, val index: Int, val ghost: Boolean)
    var leaving by mutableStateOf<Leaving?>(null)
    var left by mutableFloatStateOf(1f)
    var carried by mutableStateOf<String?>(null)
    /** The icon that would become, or already is, the folder this would drop into. */
    var into by mutableStateOf<String?>(null)
    var open by mutableStateOf<String?>(null)
    /** Set while the carried app is still inside the open folder. */
    var inside by mutableStateOf(false)
    /** 0 is the folder icon, 1 is the open folder. */
    val grown = Animatable(0f)
    /** The folder whose icon is currently away being a panel. */
    val away get() = if (grown.value > 0f) shownFolder else null
    var shownFolder by mutableStateOf<String?>(null)
    /** A folder that has just been dropped into: its icons shrink in from where they were. */
    var forming by mutableStateOf<String?>(null)
    val formed = Animatable(1f)
    /** Which side is about to turn the page, -1 or 1, and how soon, from 0 to 1. */
    var turning by mutableStateOf(0); var turn by mutableFloatStateOf(0f)
    var fresh = false; var droppedFrom = Offset.Zero; var cameFrom = Offset.Zero

    // Measured while drawing. All in window pixels.
    /** Asked for fresh each time, and never clipped: the drawer spends most of its life off-screen. */
    var place: LayoutCoordinates? = null
    val area get() = place?.takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), it.size.toSize()) } ?: Rect.Zero
    var cell by mutableStateOf(Size.Zero); var rows by mutableStateOf(1); var columns by mutableStateOf(4); /** Columns in the open folder. */ var across by mutableStateOf(4); var chip by mutableStateOf(0f); var page = 0
    var panel by mutableStateOf(Rect.Zero); var panelCell by mutableStateOf(Size.Zero)

    /** The home screen's places, held out while an app is carried: whether they are open, which one it is over, and where they are. */
    var near by mutableStateOf(false); var slot by mutableStateOf(-1); var landed by mutableStateOf(-1)
    var bar: LayoutCoordinates? = null
    val slots = HashMap<Int, LayoutCoordinates>()
    var places by mutableStateOf(listOf(Store.first, Store.dock))
    fun slotAt(i: Int) = slots[i]?.takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), it.size.toSize()) }
    /** The order from before the drag. An app that goes home keeps its place in the drawer. */
    var before = emptyList<Entry>()
    /** Only an app can go home, and only once it is out of its folder. */
    val offers get() = carried != null && drag.by != Offset.Zero && !inside && list.firstOrNull { it.id == carried } is Icon

    /** The row of page dots. Carrying an icon down onto it turns the page too. */
    var dots: LayoutCoordinates? = null
    val center get() = drag.home.center + drag.by
    val per get() = rows * columns
    fun chipAt(index: Int): Rect {
        val i = index - page * per
        val left = area.left + (i % columns) * cell.width + (cell.width - chip) / 2
        return Rect(Offset(left, area.top + Math.floorDiv(i, columns) * cell.height), Size(chip, chip))
    }
    fun indexAt(p: Offset): Int? {
        if (p.y < area.top || p.x < area.left || p.x >= area.right) return null
        val row = ((p.y - area.top) / cell.height).toInt()
        return if (row >= rows) null else page * per + row * columns + ((p.x - area.left) / cell.width).toInt().coerceIn(0, columns - 1)
    }
    fun insideChip(key: Int) = Rect(Offset(panel.left + (key % across) * panelCell.width + (panelCell.width - chip) / 2, panel.top + key / across * panelCell.height), Size(chip, chip))
    fun insideAt(p: Offset): Int? = if (!panel.contains(p)) null else ((p.y - panel.top) / panelCell.height).toInt() * across + ((p.x - panel.left) / panelCell.width).toInt().coerceIn(0, across - 1)
    val folder get() = list.firstOrNull { it.id == open } as? Folder
    fun done() { turning = 0; turn = 0f; drag.clear(); carried = null; into = null; inside = false; near = false; slot = -1 }
}

/** Every app that isn't a distraction, a page at a time. Hold to move, drop one on another to make a folder. */
@Composable
fun Drawer(state: Launcher, open: Boolean) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val picking = state.picking
    val s = remember { Shelving() }
    val wide = sideways
    val cellHeight = if (wide) 92.dp else 104.dp
    s.columns = if (wide) 8 else 4
    var query by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    // The field glides open under the title, and everything below makes room as it comes.
    val look by animateFloatAsState(if (query != null) 1f else 0f, spring(0.82f, 340f), label = "look")
    BackHandler(open && query != null) { query = null }
    val apps = state.apps.filter { it.visible }
    val byKey = remember(state.apps) { state.apps.associateBy { it.key } }
    LaunchedEffect(open) { if (!open) { query = null; s.open = null; s.done() } }
    // Everyday apps first, then games, until the owner arranges it.
    val saved = Shelf.show(Store.shelf, apps.sortedBy { it.game }.map { it.key })
    if (s.carried == null) s.list = saved
    val found = query?.trim().orEmpty()
    val entries = if (found.isEmpty()) s.list else apps.filter { it.label.contains(found, true) }.map { Icon(it.key) }
    val launch = { app: App -> if (picking != null) { Store.setSlot(picking, app.key); state.go(Screen.Home) } else state.open(app) }
    val movable by rememberUpdatedState(open && picking == null && found.isEmpty())
    val options by rememberUpdatedState { id: String ->
        val f = s.list.firstOrNull { it.id == id } as? Folder
        if (f != null) state.sheet = Sheet(f.name, listOf(Action("folder", "Open") { s.shownFolder = f.id; s.open = f.id }, Action("layout-grid", "Take everything out") { Store.arrangeShelf(s.list.flatMap { if (it.id == f.id) f.keys.map(::Icon) else listOf(it) }) }))
        else byKey[id]?.let { app -> state.manage(app, s.folder?.takeIf { id in it.keys }?.let { box -> Action("layout-grid", "Take out of ${box.name}") { Store.arrangeShelf(Shelf.takeOut(s.list, box.id, id, s.list.indexOfFirst { it.id == box.id } + 1)); s.open = null } }) }
    }

    fun pageCount() = ((entries.size + s.per - 1) / s.per).coerceAtLeast(1)
    val pager = rememberPagerState { pageCount() }
    s.page = pager.currentPage
    LaunchedEffect(open) { if (!open) pager.scrollToPage(0) }
    Pondering(s, pager, haptics::performHapticFeedback)
    LaunchedEffect(s.leaving) { if (s.leaving != null) { animate(0f, 1f, animationSpec = spring(0.86f, 240f)) { v, _ -> s.left = v }; s.leaving = null } }

    Box(Modifier.fillMaxSize().carrying(s, scope, { movable }, haptics::performHapticFeedback, { id -> { Face(s.list.firstOrNull { it.id == id } ?: Icon(id), byKey) } }, { options(it) }, { slot, id ->
        // If it was on the home screen already, the two trade places.
        val old = Store.slots[slot].ifEmpty { state.slot(slot)?.key.orEmpty() }
        val twin = (0 until Store.SLOTS).firstOrNull { it != slot && Store.slots[it] != Store.TOOLS && state.slot(it)?.key == id }
        Store.setSlot(slot, id); if (twin != null) Store.setSlot(twin, old)
    })) {
        // Light gathers at the side that is about to turn the page.
        val edge by animateFloatAsState(if (s.turning != 0) 0.25f + 0.75f * s.turn else 0f, spring(0.9f, 260f), label = "edge")
        var side by remember { mutableStateOf(1) }
        if (s.turning != 0) side = s.turning
        Box(Modifier.fillMaxSize().drawBehind {
            if (edge < 0.01f) return@drawBehind
            val w = 46.dp.toPx(); val x = if (side > 0) size.width else 0f
            drawRect(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.34f * edge.coerceIn(0f, 1f)), Color.Transparent), x, x - side * w), Offset(if (side > 0) x - w else 0f, 0f), Size(w, size.height))
        })
        Carry(s.drag, { s.open != null || s.grown.value > 0f }, { below -> OpenFolder(s, byKey, launch) { content -> CompositionLocalProvider(LocalBelow provides below) { content() } } }) {
            // The drawer steps back while a folder is open, so the folder's own icons and names stand clear of it.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - 0.62f * s.grown.value.coerceIn(0f, 1f) }) {
            Column(Modifier.fillMaxSize().padding(top = if (wide) 2.dp else 18.dp).imePadding()) {
                Row(Modifier.padding(start = 26.dp, end = 20.dp, bottom = if (wide) 8.dp else 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    AnimatedContent(if (picking != null) "Choose" else "Tools", Modifier.weight(1f), { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "title") { Title(it) }
                    Box(Modifier.size(56.dp).tap(28.dp) { query = if (query == null) "" else null }.says(if (query == null) "Search" else "Close search").glass(28.dp), Alignment.Center) {
                        AnimatedContent(query != null, transitionSpec = { (fadeIn(tween(180, 60)) + scaleIn(spring(0.6f, 420f), 0.6f)) togetherWith (fadeOut(tween(110)) + scaleOut(tween(140), 0.6f)) }, label = "sign") { Glyph(if (it) "close" else "search", 21.dp) }
                    }
                }
                if (query != null || look > 0.002f) Box(Modifier.fillMaxWidth().height((56.dp + if (wide) 8.dp else 18.dp) * look.coerceAtLeast(0f))) {
                    // The words stay while it leaves. The layer is as large as the field, so its lower edge is never cut.
                    var words by remember { mutableStateOf("") }
                    if (query != null) words = query!!
                    Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer {
                    alpha = ((look - 0.15f) / 0.6f).coerceIn(0f, 1f); scaleX = 0.94f + 0.06f * look; scaleY = scaleX; translationY = -(1f - look) * 14.dp.toPx(); transformOrigin = TransformOrigin(0.5f, 0f)
                    }.padding(horizontal = 20.dp)) {
                        LaunchedEffect(query != null) { if (query != null) focus.requestFocus() }
                        Field(words, "Find an app", focus, { (entries.singleOrNull() as? Icon)?.let { byKey[it.key] }?.let(launch) }) { if (query != null) query = it }
                    }
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp).onGloballyPositioned {
                        s.place = it
                        s.chip = with(density) { Chip.toPx() }
                        s.rows = (it.size.height / with(density) { cellHeight.toPx() }).toInt().coerceIn(1, 6)
                        s.cell = Size(it.size.width.toFloat() / s.columns, with(density) { cellHeight.toPx() })
                    },
                )
                Row(Modifier.fillMaxWidth().height(36.dp).onGloballyPositioned { s.dots = it }, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    if (pageCount() > 1) repeat(pageCount()) { i ->
                        val on = pager.targetPage == i
                        val w by animateDpAsState(if (on) 22.dp else 8.dp, label = "dot")
                        Box(Modifier.tap(label = "Page ${i + 1}") { scope.launch { pager.animateScrollToPage(i) } }.width(w).height(8.dp).clip(CircleShape).background(if (on) Color.White else Color(0x59FFFFFF)))
                    }
                }
                if (picking != null) PillButton("Leave it automatic", Modifier.padding(20.dp, 8.dp).fillMaxWidth()) { Store.setSlot(picking, if (picking == Store.TOOLS_AT) Store.TOOLS else ""); state.go(Screen.Home) }
                Spacer(Modifier.height(14.dp))
            }
            // Until the space is measured there is nowhere to put anything, and guessing makes icons slide into place.
            if (s.cell.width > 0f) Pages(s, pager, entries, byKey, query != null, look, launch)
            HomeBar(state, s, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** Rises while an app is carried. Bring the app close and it opens into the home screen's places, laid out as they are there. */
@Composable
private fun HomeBar(state: Launcher, s: Shelving, modifier: Modifier) {
    val density = LocalDensity.current
    val up by remember { androidx.compose.runtime.derivedStateOf { s.offers || s.landed >= 0 } }
    val rise by animateFloatAsState(if (up) 1f else 0f, spring(0.78f, 300f), label = "rise")
    val wide by animateFloatAsState(if (s.near || s.landed >= 0) 1f else 0f, spring(0.8f, 340f), label = "near")
    if (rise < 0.005f && !up) return
    // Kept as they were while the bar is open, so that a drop into the last free place doesn't add a row on its way out.
    if (s.landed < 0 && s.carried != null) s.places = state.places(s.carried)
    val high = lerp(BarLow.value, barHigh(s.places.size).value, wide).dp
    Box(
        modifier.padding(16.dp, 0.dp, 16.dp, 10.dp).widthIn(max = 420.dp).fillMaxWidth().graphicsLayer { translationY = (1f - rise) * (BarLow + 60.dp).toPx(); alpha = (rise * 1.5f).coerceIn(0f, 1f) }
            .onGloballyPositioned { s.bar = it }.height(high.coerceAtLeast(1.dp)).glass(30.dp, Accent.now.glass.copy(alpha = 0.55f)).says("Home screen"),
        Alignment.Center,
    ) {
        Row(Modifier.graphicsLayer { alpha = (1f - wide * 2.2f).coerceIn(0f, 1f) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph("layout-grid", 22.dp); T("Home screen", 18, weight = 600, lines = 1) }
        if (wide > 0.02f) Column(Modifier.fillMaxWidth().graphicsLayer { val v = ((wide - 0.35f) / 0.65f).coerceIn(0f, 1f); alpha = v; scaleX = 0.86f + 0.14f * v; scaleY = scaleX }.padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp)) {
            for (row in s.places) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                for (i in row) {
                    val over = s.slot == i
                    val swell by animateFloatAsState(if (over) 1.16f else 1f, spring(0.55f, 420f), label = "slot")
                    val app = state.slot(i)
                    Box(Modifier.onGloballyPositioned { s.slots[i] = it }.graphicsLayer { scaleX = swell; scaleY = swell }.drawBehind {
                        if (swell > 1.01f) { val c = size.width + 9.dp.toPx(); drawRoundRect(Color.White, Offset(-4.5.dp.toPx(), -4.5.dp.toPx()), Size(c, c), CornerRadius(c * 0.3f), Stroke(1.5.dp.toPx()), alpha = ((swell - 1f) * 5f).coerceIn(0f, 0.8f)) }
                    }.graphicsLayer { alpha = 1f - 0.55f * ((swell - 1f) / 0.16f).coerceIn(0f, 1f) * (if (s.landed >= 0) 0f else 1f) }) {
                        if (app != null) AppTile(app, SlotTile) else if (Store.slots[i] == Store.TOOLS) Tile("layout-grid", SlotTile) else Box(Modifier.size(SlotTile).glass(SlotTile * 0.3f), Alignment.Center) { Glyph(Apps.defaults.getOrElse(i) { "plus" }, 22.dp) }
                    }
                }
            }
        }
    }
    LaunchedEffect(s.landed) { if (s.landed >= 0) { delay(650); s.landed = -1 } }
}
private val BarLow = 60.dp
private fun barHigh(rows: Int) = (18 + 62 * rows).dp
private val SlotTile = 50.dp

/** The pages themselves, drawn over the space the column leaves for them, so icons can slide between places. */
@Composable
private fun Pages(s: Shelving, pager: PagerState, entries: List<Entry>, apps: Map<String, App>, searching: Boolean, look: Float, launch: (App) -> Unit) {
    val density = LocalDensity.current
    val top = (if (sideways) 66.dp + 64.dp * look else 92.dp + 74.dp * look).coerceAtLeast(0.dp)
    androidx.compose.animation.AnimatedVisibility(entries.isEmpty(), Modifier.fillMaxWidth().padding(top = top + 40.dp), fadeIn(tween(220, 120)), fadeOut(tween(110))) {
        T(if (searching) "Nothing by that name." else "No apps yet.", 18, Modifier.fillMaxWidth(), 500, center = true)
    }
    HorizontalPager(pager, Modifier.fillMaxWidth().padding(top = top).height(with(density) { (s.rows * s.cell.height).toDp() }.coerceAtLeast(92.dp)), key = { it }) { page ->
        // Neighbouring pages ease back slightly as they slide past.
        Box(Modifier.fillMaxSize().padding(horizontal = 20.dp).graphicsLayer {
            val away = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
            alpha = 1f - away * 0.7f; scaleX = 1f - away * 0.07f; scaleY = scaleX
        }) {
            val out = s.leaving
            if (out != null && out.ghost && out.index / s.per == page) {
                val i = out.index % s.per
                Column(Modifier.offset { IntOffset((i % s.columns * s.cell.width).toInt(), (i / s.columns * s.cell.height).toInt()) }.width(with(density) { s.cell.width.toDp() }), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.graphicsLayer { alpha = (1f - s.left).coerceIn(0f, 1f); scaleX = 1f - 0.7f * s.left; scaleY = scaleX }.size(Chip).glass(Chip * 0.3f))
                    Spacer(Modifier.height(7.dp)); T(out.folder.name, 14, Modifier.graphicsLayer { alpha = (1f - s.left * 2f).coerceIn(0f, 1f) }, weight = 500, lines = 1, center = true)
                }
            }
            // While searching, what no longer matches shrinks away, and what matches again grows back.
            val now = entries.drop(page * s.per).take(s.per)
            val last = remember { HashMap<String, Pair<Entry, Int>>() }
            val going = remember { androidx.compose.runtime.mutableStateMapOf<String, Pair<Entry, Int>>() }
            val finding = searching || look > 0.01f
            androidx.compose.runtime.SideEffect {
                val here = now.map { it.id }.toSet()
                if (finding) last.forEach { (id, was) -> if (id !in here) going[id] = was }
                here.forEach { going.remove(it) }
                last.clear(); now.forEachIndexed { i, e -> last[e.id] = e to i }
            }
            going.forEach { (id, was) ->
                key("gone $id") {
                    val left = remember { Animatable(1f) }
                    LaunchedEffect(Unit) { left.animateTo(0f, tween(150)); going.remove(id) }
                    Box(Modifier.offset { IntOffset((was.second % s.columns * s.cell.width).toInt(), (was.second / s.columns * s.cell.height).toInt()) }.width(with(density) { s.cell.width.toDp() })
                        .graphicsLayer { alpha = left.value; scaleX = 0.8f + 0.2f * left.value; scaleY = scaleX }, Alignment.TopCenter) { CompositionLocalProvider(LocalAbsent provides false) { apps[id]?.let { AppCell(it, Chip) {} } } }
                }
            }
            now.forEachIndexed { i, e ->
                key(e.id) {
                    val come = remember { Animatable(if (finding && last.isNotEmpty()) 0f else 1f) }
                    LaunchedEffect(Unit) { if (come.value < 1f) come.animateTo(1f, spring(0.8f, 380f)) }
                    val freed = out != null && e.id in out.folder.keys
                    val at by animateIntOffsetAsState(IntOffset((i % s.columns * s.cell.width).toInt(), (i / s.columns * s.cell.height).toInt()), if (freed) snap() else spring(0.82f, 420f), label = "place")
                    val gone = s.carried == e.id && !s.inside
                    val target = s.into == e.id
                    val swell by animateFloatAsState(if (target) 1.14f else 1f, spring(0.6f, 420f), label = "swell")
                    Box(Modifier.offset { at }.width(with(density) { s.cell.width.toDp() }).graphicsLayer {
                        val c = come.value
                        alpha = if (gone) 0f else c.coerceIn(0f, 1f); scaleX = swell * (0.8f + 0.2f * c); scaleY = scaleX
                        if (s.forming == e.id) { val left = 1f - s.formed.value; translationX = s.cameFrom.x * left; translationY = s.cameFrom.y * left }
                        if (freed) {
                            val v = s.left; val away = s.chipAt(out!!.index).center - s.chipAt(page * s.per + i).center
                            transformOrigin = TransformOrigin(0.5f, s.chip / 2 / size.height.coerceAtLeast(1f))
                            scaleX = lerp(20f / Chip.value, 1f, v); scaleY = scaleX; translationX = away.x * (1f - v); translationY = away.y * (1f - v)
                            if (!gone) alpha = (v * 2.5f).coerceIn(0f, 1f)
                        }
                    }.drawBehind {
                        // A ring says "let go and this becomes a folder".
                        if (swell > 1.01f) { val c = Chip.toPx() + 14.dp.toPx(); drawRoundRect(Color.White, Offset((size.width - c) / 2, -7.dp.toPx()), Size(c, c), CornerRadius(c * 0.3f), Stroke(1.5.dp.toPx()), alpha = ((swell - 1f) * 5f).coerceIn(0f, 0.7f)) }
                    }, Alignment.TopCenter) {
                        CompositionLocalProvider(LocalAbsent provides gone) {
                            if (e is Folder) FolderCell(e, apps, s) { s.shownFolder = e.id; s.open = e.id } else apps[e.id]?.let { app -> AppCell(app, Chip, long = null) { launch(app) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Face(e: Entry, apps: Map<String, App>) = if (e is Folder) FolderFace(e, apps) else apps[e.id]?.let { AppTile(it, Chip) } ?: Unit

@Composable
private fun FolderCell(f: Folder, apps: Map<String, App>, s: Shelving, onClick: () -> Unit) =
    Column(Modifier.tap(label = "Open folder", onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        // While the folder is open its icon is away being the panel, but the name fades rather than vanishing.
        val away = s.away == f.id
        CompositionLocalProvider(LocalAbsent provides (away || LocalAbsent.current)) { Box(Modifier.graphicsLayer { alpha = if (away) 0f else 1f }) { FolderFace(f, apps, s) } }
        Spacer(Modifier.height(7.dp))
        T(f.name, 14, Modifier.graphicsLayer {
            alpha = when { s.shownFolder == f.id && s.grown.value > 0f -> 1f - s.grown.value * 1.6f; s.forming == f.id && s.fresh -> s.formed.value * 1.6f - 0.6f; else -> 1f }.coerceIn(0f, 1f)
        }, weight = 500, lines = 1, center = true)
    }

/** A clear glass box holding small versions of its first four apps. */
@Composable
private fun FolderFace(f: Folder, apps: Map<String, App>, s: Shelving? = null) = Box(Modifier.size(Chip), Alignment.Center) {
    val forming = s != null && s.forming == f.id
    Box(Modifier.fillMaxSize().graphicsLayer { if (forming && s!!.fresh) { val v = s.formed.value; alpha = (v * 2f).coerceIn(0f, 1f); scaleX = 1.12f - 0.12f * v; scaleY = scaleX } }.glass(Chip * 0.3f))
    val count = f.keys.size
    // The newest one is drawn while it lands, even if the folder is too full to keep showing it.
    f.keys.mapIndexedNotNull { i, k -> apps[k]?.takeIf { i < 4 || (forming && i == count - 1) }?.let { i to it } }.forEach { (i, app) ->
        key(app.key) {
            val step = with(LocalDensity.current) { 25.dp.toPx() }
            val at = if (i < 4) miniature(i, count, step) else Offset.Zero
            Box(Modifier.offset { at.round() }.graphicsLayer {
                if (!forming) return@graphicsLayer
                val v = s!!.formed.value; val full = Chip.value / 20f
                val landing = i == count - 1
                val start = if (landing) s.droppedFrom else if (s.fresh) Offset.Zero else miniature(i, count - 1, step)
                val size = if (landing) full * 1.12f else if (s.fresh) full else 1f
                scaleX = lerp(size, 1f, v); scaleY = scaleX
                translationX = (start.x - at.x) * (1f - v); translationY = (start.y - at.y) * (1f - v)
                if (i >= 4) alpha = (1f - v).coerceIn(0f, 1f)
            }) { CompositionLocalProvider(LocalBelow provides null) { AppTile(app, 20.dp) } }
        }
    }
}

/**
 * The folder icon becomes the open folder: its glass stretches into the pane, and the small icons in it fly
 * out to full size. Closing runs the same thing backwards.
 */
@Composable
private fun OpenFolder(s: Shelving, apps: Map<String, App>, launch: (App) -> Unit, overDrawer: @Composable (@Composable () -> Unit) -> Unit) {
    val density = LocalDensity.current
    val keyboard = LocalFocusManager.current
    val p = s.grown
    val now = s.folder
    var last by remember { mutableStateOf<Folder?>(null) }
    if (now != null) last = now
    var pane by remember { mutableStateOf(Rect.Zero) }
    var root by remember { mutableStateOf(Offset.Zero) }
    val seen = pane.width > 0f
    LaunchedEffect(now != null, seen) {
        if (now != null && seen) p.animateTo(1f, spring(0.8f, 260f))
        else if (now == null) { p.animateTo(0f, spring(0.95f, 420f)); last = null; pane = Rect.Zero }
    }
    val f = last ?: return
    val close = { keyboard.clearFocus(); s.open = null }
    val wide = sideways
    s.across = if (wide) f.keys.size.coerceIn(4, 8) else 4
    val rowHeight = if (wide) 90.dp else 100.dp
    BackHandler(now != null, close)
    // Where the icon is now. A folder that has just dissolved closes toward where it was.
    var from by remember(f.id) { mutableStateOf(Rect.Zero) }
    s.list.indexOfFirst { it.id == f.id }.let { if (it >= 0) from = s.chipAt(it) }

    Box(Modifier.fillMaxSize().onGloballyPositioned { root = it.boundsInWindow().topLeft }.drawBehind { drawRect(Color(0xFF04161E), Offset(-200f, -400f), Size(size.width + 400f, size.height + 800f), 0.42f * p.value.coerceIn(0f, 1f)) }.then(if (now != null) Modifier.pointerInput(Unit) { detectTapGestures { close() } } else Modifier)) {
        Layer(motion = { p.value }) {
            if (seen) {
                val v = p.value
                val box = Rect(lerp(from.left, pane.left, v), lerp(from.top, pane.top, v), lerp(from.right, pane.right, v), lerp(from.bottom, pane.bottom, v)).translate(-root)
                // If the folder is gone by the time it closes, there is no icon to return to, so it fades as it shrinks.
                val lost = s.list.none { it.id == f.id }
                overDrawer {
                    Box(Modifier.offset { box.topLeft.round() }.graphicsLayer { alpha = if (lost) v.coerceIn(0f, 1f) else 1f }.size(with(density) { box.width.coerceAtLeast(1f).toDp() }, with(density) { box.height.coerceAtLeast(1f).toDp() }).glass(lerp(Chip.value * 0.3f, 40f, v.coerceIn(0f, 1f)).dp, least = 0.28f * v.coerceIn(0f, 1f)))
                }
            }
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Column(Modifier.padding(horizontal = 14.dp).widthIn(max = if (wide) 84.dp * s.across + 20.dp else 460.dp).fillMaxWidth().onGloballyPositioned { pane = it.boundsInWindow() }.graphicsLayer {
                    // Fade each piece on its own. Fading them as one picture would crop icons flying past its edge.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = if (!seen) 0f else if (s.list.none { it.id == f.id }) p.value.coerceIn(0f, 1f) else 1f
                }.pointerInput(Unit) { detectTapGestures { keyboard.clearFocus() } }.padding(10.dp, if (wide) 12.dp else 20.dp, 10.dp, if (wide) 8.dp else 18.dp)) {
                    var name by remember(f.id) { mutableStateOf(f.name) }
                    BasicTextField(
                        name, { name = it.take(24); if (name.isNotBlank()) Store.arrangeShelf(Shelf.edit(s.list, f.id) { x -> x.copy(name = name.trim()) }) },
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp).graphicsLayer { alpha = ((p.value - 0.55f) / 0.45f).coerceIn(0f, 1f) }.says("Folder name").onFocusChanged {
                            // A folder nobody has named yet starts blank, and keeps its name if left that way.
                            if (it.isFocused && name == "Folder") name = "" else if (!it.isFocused && name.isBlank()) name = f.name
                        }, singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontFamily = Figtree, fontSize = 24.sp, fontWeight = FontWeight(600), textAlign = TextAlign.Center), cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { keyboard.clearFocus() }),
                    )
                    Spacer(Modifier.height(if (wide) 10.dp else 20.dp))
                    val rows = (f.keys.size + s.across - 1) / s.across
                    Box(Modifier.fillMaxWidth().height(rowHeight * rows).onGloballyPositioned { s.panelCell = Size(it.size.width.toFloat() / s.across, with(density) { rowHeight.toPx() }); s.panel = it.boundsInWindow() }) {
                        f.keys.forEachIndexed { i, k ->
                            key(k) {
                                val at by animateIntOffsetAsState(IntOffset((i % s.across * s.panelCell.width).toInt(), (i / s.across * s.panelCell.height).toInt()), if (p.value < 0.98f) snap() else spring(0.82f, 420f), label = "place")
                                val gone = s.carried == k
                                Box(
                                    Modifier.offset { at }.width(with(density) { s.panelCell.width.toDp() }).graphicsLayer {
                                        val v = p.value; val small = 20f / Chip.value
                                        val home = s.insideChip(i)
                                        // The first four start exactly where the folder icon shows them.
                                        val start = from.center + if (i < 4) miniature(i, f.keys.size, 25.dp.toPx()) else Offset.Zero
                                        val scale = lerp(if (i < 4) small else 0.05f, 1f, v)
                                        transformOrigin = TransformOrigin(0.5f, home.height / 2 / size.height.coerceAtLeast(1f))
                                        scaleX = scale; scaleY = scale
                                        translationX = (start.x - home.center.x) * (1f - v); translationY = (start.y - home.center.y) * (1f - v)
                                        alpha = if (gone) 0f else if (i < 4) 1f else v.coerceIn(0f, 1f)
                                    }, Alignment.TopCenter,
                                ) { CompositionLocalProvider(LocalAbsent provides gone) { apps[k]?.let { app -> AppCell(app, Chip, quiet = p.value < 0.6f, long = null) { launch(app) } } } }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Where the folder icon draws its nth small app, measured from its centre. */
private fun miniature(i: Int, count: Int, step: Float): Offset {
    val rows = (minOf(count, 4) + 1) / 2
    return Offset((i % 2 - 0.5f) * step, (i / 2 - (rows - 1) / 2f) * step)
}

/** Watches the whole drawer, so a carried icon survives its page changing underneath it. */
@Composable
private fun Modifier.carrying(s: Shelving, scope: CoroutineScope, on: () -> Boolean, buzz: (HapticFeedbackType) -> Unit, face: (String) -> (@Composable () -> Unit), options: (String) -> Unit, home: (Int, String) -> Unit): Modifier {
    var root by remember { mutableStateOf(Offset.Zero) }
    fun start(at: Offset): Boolean {
        val f = s.folder
        val id: String; val box: Rect
        if (f != null) { val i = s.insideAt(at) ?: return false; id = f.keys.getOrNull(i) ?: return false; box = s.insideChip(i) }
        else { val i = s.indexAt(at) ?: return false; id = s.list.getOrNull(i)?.id ?: return false; box = s.chipAt(i) }
        if (!box.inflate(s.chip * 0.35f).contains(at)) return false
        s.before = s.list; s.inside = f != null; s.carried = id
        s.drag.spots["drawer" to 0] = box; s.drag.group = "drawer"; s.drag.from = 0; s.drag.item = face(id)
        buzz(HapticFeedbackType.LongPress)
        return true
    }
    fun drop() {
        val id = s.carried ?: return
        if (!s.drag.moved) { s.done(); options(id); return }
        val to = s.slot
        val at = if (to >= 0) s.slotAt(to) else null
        if (at != null) {
            s.drag.settling = true
            scope.launch {
                Animatable(s.drag.by, Offset.VectorConverter).animateTo(at.center - s.drag.home.center, spring(0.82f, 620f)) { s.drag.by = value }
                home(to, id); s.landed = to; s.list = s.before; s.done(); buzz(HapticFeedbackType.LongPress)
            }
            return
        }
        val into = s.into
        if (into != null) {
            // No settling first: both icons shrink straight from where they are into the folder's glass.
            val old = s.chipAt(s.list.indexOfFirst { it.id == into }).center
            val drop = s.center
            val made = "folder:" + UUID.randomUUID()
            s.fresh = s.list.first { it.id == into } is Icon
            s.list = Shelf.merge(s.list, id, into, made, "Folder")
            val folder = if (s.fresh) made else into
            s.droppedFrom = drop - old; s.cameFrom = if (s.fresh) old - s.chipAt(s.list.indexOfFirst { it.id == folder }).center else Offset.Zero
            scope.launch {
                s.formed.snapTo(0f); s.forming = folder
                Store.arrangeShelf(s.list); s.done(); buzz(HapticFeedbackType.LongPress)
                s.formed.animateTo(1f, spring(0.76f, 210f)); s.forming = null
            }
            return
        }
        val rest = if (s.inside) s.insideChip(s.folder?.keys?.indexOf(id) ?: 0) else s.chipAt(s.list.indexOfFirst { it.id == id })
        s.drag.settling = true
        scope.launch {
            Animatable(s.drag.by, Offset.VectorConverter).animateTo(rest.center - s.drag.home.center, spring(0.85f, 560f)) { s.drag.by = value }
            Store.arrangeShelf(s.list); s.done()
        }
    }
    return onGloballyPositioned { root = it.boundsInWindow().topLeft }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(false, PointerEventPass.Initial)
            if (!on() || s.drag.settling || s.carried != null) return@awaitEachGesture
            val left = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (left != null || !start(down.position + root)) return@awaitEachGesture
            var done = false
            try {
                while (!done) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    val by = c.positionChange(); c.consume()
                    if (!c.pressed) { done = true; drop() } else if (by != Offset.Zero) s.drag.pull(by, viewConfiguration.touchSlop)
                }
            } finally { if (!done) s.done() }
        }
    }
}

/** Decides what a carried icon means by where it lingers: a folder, a new place, or the next page. */
@Composable
private fun Pondering(s: Shelving, pager: PagerState, buzz: (HapticFeedbackType) -> Unit) {
    val density = LocalDensity.current
    val tall = { open: Boolean -> with(density) { (if (open) barHigh(s.places.size) else BarLow).toPx() } }
    LaunchedEffect(s.carried) {
    if (s.carried == null) return@LaunchedEffect
    var idea = ""; var since = 0; var turns = 0
    while (s.carried != null) {
        delay(30)
        if (!s.drag.moved || s.drag.settling || pager.isScrollInProgress) continue
        val id = s.carried ?: break
        val at = s.center
        // Leaving the open folder takes the app out with it.
        if (s.inside) {
            val f = s.folder ?: continue
            if (!s.panel.inflate(s.chip * 0.55f).contains(at)) {
                s.list = Shelf.takeOut(s.list, f.id, id, s.indexAt(at) ?: s.list.size); s.inside = false; s.open = null; buzz(HapticFeedbackType.TextHandleMove)
            } else s.insideAt(at)?.let { i -> if (i != f.keys.indexOf(id) && i < f.keys.size) { s.list = Shelf.edit(s.list, f.id) { it.copy(keys = Shelf.reorder(it.keys, id, i)) }; buzz(HapticFeedbackType.TextHandleMove); delay(160) } }
            continue
        }
        // Close to the home screen's places, it only means one of those.
        val bar = s.bar?.takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), it.size.toSize()) }
        if (s.offers && bar != null) {
            val near = at.y > bar.bottom - tall(s.near) - s.chip * 0.25f
            if (near != s.near) { s.near = near; buzz(HapticFeedbackType.TextHandleMove) }
            if (near) {
                val slot = (0 until Store.SLOTS).minByOrNull { i -> s.slotAt(i)?.let { (it.center - at).getDistanceSquared() } ?: Float.MAX_VALUE }?.takeIf { i -> s.slotAt(i)?.inflate(s.chip * 0.3f)?.contains(at) == true } ?: -1
                if (slot != s.slot) { s.slot = slot; if (slot >= 0) buzz(HapticFeedbackType.SegmentTick) }
                s.into = null; s.turning = 0; s.turn = 0f; idea = ""; since = 0
                continue
            }
            s.slot = -1
        }
        val index = s.indexAt(at)
        val over = index?.let { s.list.getOrNull(it) }
        // The outer columns sit close to the screen's edge, so a small nudge past them is enough to mean "next page".
        val first = s.area.left + s.cell.width / 2; val last = s.area.right - s.cell.width / 2; val nudge = s.chip * 0.17f
        val low = s.dots?.takeIf { it.isAttached }?.let { at.y > it.positionInWindow().y - s.chip * 0.1f } == true
        val middle = (first + last) / 2
        val near = index != null && (s.chipAt(index).center - at).getDistance() < s.chip * 0.40f
        val next = when {
            (at.x < first - nudge || low && at.x < middle) && pager.currentPage > 0 -> "back"
            (at.x > last + nudge || low && at.x >= middle) && pager.currentPage < pager.pageCount - 1 -> "on"
            over != null && over.id != id && near && Shelf.canMerge(s.list, id, over.id) -> "into " + over.id
            index != null && over?.id != id -> "place $index"
            else -> ""
        }
        if (next != idea) { idea = next; since = 0 } else since += 30
        if (!idea.startsWith("into")) s.into = null
        // The first turn comes quickly. After that there is time to see the new page before another.
        val wait = if (turns == 0) 330 else 750
        val going = idea == "back" || idea == "on"
        s.turning = if (idea == "back") -1 else if (idea == "on") 1 else 0
        s.turn = if (going) (since / wait.toFloat()).coerceAtMost(1f) else 0f
        if (!going) turns = 0
        when {
            going && since > wait -> {
                val to = pager.currentPage + s.turning
                buzz(HapticFeedbackType.TextHandleMove); turns++; since = 0; s.turning = 0; s.turn = 0f
                // On its own, so if anything interrupts the scroll the icon still knows what it is over.
                launch { pager.animateScrollToPage(to) }.join()
            }
            idea.startsWith("into") && since > 220 && s.into == null -> { s.into = over!!.id; buzz(HapticFeedbackType.TextHandleMove) }
            idea.startsWith("place") && since > 150 -> { s.list = Shelf.move(s.list, id, index!!); idea = ""; buzz(HapticFeedbackType.TextHandleMove) }
        }
    }
    }
}
