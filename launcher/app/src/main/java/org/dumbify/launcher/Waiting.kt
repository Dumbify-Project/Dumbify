package org.dumbify.launcher

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One notification, in our own words. Some apps, clocks above all, draw their own layout instead of saying anything, so that is read too. */
class Notice(context: Context, val of: StatusBarNotification, /** Important enough to be shown at once. */ val loud: Boolean) {
    private val it = of.notification
    val key: String = of.key
    val title: String
    val body: String
    /** A clock that runs: when it started or will end, in elapsedRealtime. */
    val clock: Long?
    val down: Boolean
    /** Our own sign for what everyone has a sign for, whichever app it comes from. */
    val glyph: String?
    val picture: Drawable?
    val clearable = of.isClearable
    /** Something that plays. Its buttons are signs everyone knows, so those are shown instead of words. */
    val plays = it.category == Notification.CATEGORY_TRANSPORT || it.extras.getString(Notification.EXTRA_TEMPLATE)?.endsWith("MediaStyle") == true
    /** A player says itself which three matter most. */
    val actions: List<Notification.Action> = it.actions.orEmpty().let { all ->
        val best = if (plays) it.extras.getIntArray(Notification.EXTRA_COMPACT_ACTIONS)?.toList()?.mapNotNull { i -> all.getOrNull(i) }.orEmpty() else emptyList()
        best.ifEmpty { all.toList() }
    }.filter { a -> !a.title.isNullOrEmpty() && a.actionIntent != null }.take(3)
    /** The sign on each of [actions], for a player. */
    val signs: List<Drawable?> = actions.map { a -> if (plays) runCatching { a.getIcon()?.loadDrawable(context) }.getOrNull() else null }
    /** A ringing call: the first button says no, the second yes. */
    val ringing = it.fullScreenIntent != null && it.category == Notification.CATEGORY_CALL && actions.size > 1

    init {
        val x = it.extras
        var t = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        var b = x.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        var runs = x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        var falls = x.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        var at = SystemClock.elapsedRealtime() + it.`when` - System.currentTimeMillis()
        // Android 17's clocks and counters send their numbers as data: "Timer", ends at such a time.
        val metric = x.getParcelableArrayList("android.metrics", Bundle::class.java)?.firstOrNull()
        if (b.isEmpty() && metric != null) {
            t = metric.getCharSequence("label")?.toString().orEmpty()
            val v = metric.getBundle("value")
            when {
                v == null -> {}
                v.containsKey("zeroTime") -> { runs = true; falls = v.getBoolean("countDown"); at = SystemClock.elapsedRealtime() + v.getLong("zeroTime") - System.currentTimeMillis() }
                v.containsKey("zeroElapsedRealtime") -> { runs = true; falls = v.getBoolean("countDown"); at = v.getLong("zeroElapsedRealtime") }
                v.containsKey("pausedDuration") -> b = "Paused at " + DateUtils.formatElapsedTime(abs(v.getLong("pausedDuration")) / 1000)
            }
        } else if (b.isEmpty()) {
            @Suppress("DEPRECATION") // still how apps hand over their own layout
            val own = it.contentView ?: it.bigContentView ?: it.headsUpContentView
            if (own != null) {
                val said = ArrayList<String>()
                runCatching { read(own.apply(context.createPackageContext(of.packageName, 0), FrameLayout(context)), said) }.onFailure { said.clear() }.getOrNull()
                    ?.let { c -> runs = true; falls = c.isCountDown; at = c.base }
                said.getOrNull(0)?.let { s -> t = s }
                said.getOrNull(1)?.let { s -> b = s }
            }
        }
        title = t.ifEmpty { runCatching { context.packageManager.let { m -> m.getApplicationLabel(m.getApplicationInfo(of.packageName, 0)).toString() } }.getOrDefault(of.packageName) }
        body = b
        clock = if (runs) at else null
        down = falls
        val missed = it.category == Notification.CATEGORY_MISSED_CALL || it.channelId.orEmpty().endsWith("missed_call")
        glyph = when {
            missed || it.category == Notification.CATEGORY_CALL -> "phone"
            it.category == Notification.CATEGORY_MESSAGE -> "message-circle"
            it.category == Notification.CATEGORY_ALARM -> "clock"
            else -> null
        }
        // Someone's face says more than a sign, except the blank one Android draws for a missed call.
        picture = runCatching { it.getLargeIcon()?.takeIf { !missed }?.loadDrawable(context) ?: if (glyph == null) it.smallIcon?.loadDrawable(context) else null }.getOrNull()
    }
    val face = picture != null && it.getLargeIcon() != null

    fun open(context: Context) {
        (it.contentIntent ?: it.fullScreenIntent)?.let { i -> send(context, i) }
        if (it.flags and Notification.FLAG_AUTO_CANCEL != 0) dismiss()
    }
    fun dismiss() { HoldService.live?.cancelNotification(key) }

    fun press(context: Context, a: Notification.Action) = send(context, a.actionIntent)

    fun answer(context: Context, a: Notification.Action, words: String) {
        val b = Bundle().apply { putCharSequence(typed(a)!!.resultKey, words) }
        val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(a.remoteInputs, fill, b)
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        send(context, a.actionIntent, fill)
        dismiss() // answered, so no longer waiting
    }

    private fun send(context: Context, what: PendingIntent, fill: Intent? = null) {
        val may = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS).toBundle()
        runCatching { what.send(context, 0, fill, null, null, null, may) } // or the app took it back
    }

    companion object {
        /** The part of a button that takes typed words, or null. */
        fun typed(a: Notification.Action): RemoteInput? = a.remoteInputs?.firstOrNull { it.allowFreeFormInput }

        private fun read(v: View, said: MutableList<String>): Chronometer? {
            if (v.visibility != View.VISIBLE) return null
            if (v is Chronometer) return v
            if (v is TextView) { if (!v.text.isNullOrEmpty()) said += v.text.toString(); return null }
            return (v as? ViewGroup)?.let { g -> (0 until g.childCount).mapNotNull { i -> read(g.getChildAt(i), said) }.lastOrNull() }
        }

        /** What waits now, without group headings and without what Android itself keeps out of sight. */
        fun all(service: NotificationListenerService): List<Notice> {
            val rank = NotificationListenerService.Ranking()
            val map = service.currentRanking ?: return emptyList()
            return service.activeNotifications.orEmpty().filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.mapNotNull { n ->
                if (!map.getRanking(n.key, rank) || rank.isSuspended || rank.importance <= NotificationManager.IMPORTANCE_MIN) null
                else runCatching { Notice(service, n, rank.importance >= NotificationManager.IMPORTANCE_DEFAULT || n.notification.category == Notification.CATEGORY_TRANSPORT) }.getOrNull()
            }
        }
    }
}

/** Below the switches: what is waiting, what is held for later, and the quiet ones behind one line. */
@Composable
fun Waiting(state: Launcher, /** Answer this one at once: it came from a banner. */ answer: String? = null, close: () -> Unit) {
    val context = LocalContext.current
    var more by remember { mutableStateOf(false) }
    val all = HoldService.waiting
    val loud = all.filter { it.loud }; val quiet = all.filter { !it.loud }
    val held = HoldService.held.size
    // It clips while it changes size, so the margin is inside: cards stretch and slide to the very edge of the screen.
    Column(Modifier.fillMaxWidth().animateContentSize(spring(0.9f, 500f)).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 20.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T(if (loud.isEmpty()) "Nothing waiting" else "Waiting", 16, Modifier.semantics { heading() }, 600, Peach)
            if (loud.any { it.clearable }) Box(Modifier.tap { loud.forEach { if (it.clearable) it.dismiss() } }.height(48.dp).widthIn(min = 64.dp), Alignment.Center) { T("Clear", 15, weight = 550) }
        }
        if (HoldService.live == null) QuietLine("Let Dumbify see notifications") { state.go(Screen.Held) }
        for (n in loud + if (more) quiet else emptyList()) key(n.key) { Card(n, n.key == answer, context, close) }
        if (held > 0) QuietLine(if (held == 1) "1 held for later" else "$held held for later") { state.go(Screen.Held) }
        if (quiet.isNotEmpty() && !more) QuietLine(if (quiet.size == 1) "1 quiet one" else "${quiet.size} quiet ones") { more = true }
    }
}

@Composable
private fun QuietLine(words: String, onClick: () -> Unit) = Box(Modifier.fillMaxWidth().tap(onClick = onClick).height(48.dp), Alignment.Center) { T(words, 15, weight = 500, color = Color(0xB3FFFFFF)) }

/** Tap to open, slide aside to let go. */
@Composable
private fun Card(n: Notice, answering: Boolean, context: Context, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val aside = remember { Animatable(0f) }
    var typing by remember { mutableStateOf<Notification.Action?>(null) }
    LaunchedEffect(answering) { if (answering) { delay(420); typing = n.actions.firstOrNull { Notice.typed(it) != null } } }
    val slide = if (typing != null) Modifier else Modifier.pointerInput(n.key) {
        val rest = { scope.launch { aside.animateTo(0f, spring(0.8f, 500f)) }; Unit }
        val speed = VelocityTracker()
        detectHorizontalDragGestures(
            onDragStart = { speed.resetTracking() },
            onDragCancel = rest,
            onDragEnd = {
                // Far enough, or thrown.
                val v = speed.calculateVelocity().x; val thrown = abs(v) > 500.dp.toPx() && (v > 0) == (aside.value > 0)
                if (n.clearable && (abs(aside.value) > size.width * 0.3f || thrown)) scope.launch { aside.animateTo(size.width * if (aside.value > 0) 1.15f else -1.15f, spring(1f, 700f), v); n.dismiss() } else rest()
            },
        ) { c, x ->
            c.consume(); speed.addPosition(c.uptimeMillis, c.position)
            // What must stay, such as a running timer, gives a little and comes back.
            val to = aside.value + x
            scope.launch { aside.snapTo(if (n.clearable) to else rubber(to, 40.dp.toPx())) }
        }
    }
    // The finger is measured on what stands still, outside the part that moves. Inside it, every step would take back half of itself.
    val base = Modifier.fillMaxWidth().then(slide).graphicsLayer { translationX = aside.value; alpha = 1f - (abs(aside.value) / size.width).coerceIn(0f, 1f) }
        .semantics { if (n.clearable) customActions = listOf(CustomAccessibilityAction("Clear") { n.dismiss(); true }) }
    // A tap beside the send button must not lose the words.
    Column((if (typing == null) base.tap(28.dp) { n.open(context); close() } else base).glass(28.dp).padding(18.dp, 13.dp).animateContentSize(spring(0.9f, 500f))) {
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x2EFFFFFF)), Alignment.Center) {
                if (n.picture != null) Image(remember(n) { n.picture.toBitmap(120, 120).asImageBitmap() }, null, Modifier.size(if (n.face) 40.dp else 20.dp), colorFilter = if (n.face) null else ColorFilter.tint(Color.White))
                else Glyph(n.glyph ?: "message-circle", 20.dp)
            }
            Column(Modifier.weight(1f)) { T(n.title, 16, weight = 600, lines = 1); if (n.body.isNotEmpty()) T(n.body, 15, weight = 450, color = Color(0xD9FFFFFF), lines = if (typing != null) 4 else 1) }
            if (n.clock != null) Ticking(n)
        }
        val reply = typing
        if (reply != null) Reply(reply) { words -> n.answer(context, reply, words); typing = null }
        else if (n.actions.isNotEmpty()) Row(Modifier.padding(top = 11.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            n.actions.forEachIndexed { i, a ->
                val types = Notice.typed(a) != null
                val fill = if (!n.ringing) Color(0x24FFFFFF) else if (i == 0) Color(0xDBB03028) else Color(0xDB37775A)
                Box(Modifier.weight(1f).tap(24.dp) { if (types) typing = a else n.press(context, a) }.height(48.dp).clip(RoundedCornerShape(24.dp)).background(fill).padding(horizontal = 12.dp), Alignment.Center) {
                    val sign = n.signs[i]
                    if (sign != null) androidx.compose.animation.Crossfade(sign to a.title.toString(), label = "sign") { (d, says) -> Image(remember(d) { d.toBitmap(96, 96).asImageBitmap() }, says, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Color.White)) }
                    else T(if (types) "Reply" else a.title.toString(), 15, weight = 600, lines = 1, least = 12)
                }
            }
        }
    }
}

@Composable
private fun Ticking(n: Notice) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(n.key) { while (true) { now = SystemClock.elapsedRealtime(); delay(1000 - abs(now - n.clock!!) % 1000 + 5) } }
    val s = (if (n.down) n.clock!! - now + 999 else now - n.clock!!) / 1000
    T((if (s < 0) "-" else "") + DateUtils.formatElapsedTime(abs(s)), 17, weight = 600)
}

@Composable
private fun Reply(a: Notification.Action, send: (String) -> Unit) {
    var words by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val see = remember { BringIntoViewRequester() }
    LaunchedEffect(a) { focus.requestFocus(); delay(350); see.bringIntoView() } // above the keyboard, once that is up
    Row(Modifier.padding(top = 11.dp).bringIntoViewRequester(see), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        BasicTextField(
            words, { words = it }, Modifier.weight(1f).focusRequester(focus).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x33000000)).padding(18.dp, 13.dp), maxLines = 4,
            textStyle = TextStyle(color = Color.White, fontSize = 16.sp, fontFamily = Figtree), cursorBrush = SolidColor(Peach), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (words.isEmpty()) T("Reply", 16, color = Color(0x99FFFFFF)); inner() } },
        )
        GlassButton("arrow-up", "Send", 48.dp, Accent.now.main.copy(alpha = 0.9f)) { if (words.isNotBlank()) send(words.trim()) }
    }
}
