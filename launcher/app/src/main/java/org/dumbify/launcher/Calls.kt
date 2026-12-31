package org.dumbify.launcher

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.lerp
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The call on screen, copied into Compose state whenever Telecom changes something. */
object Calls {
    var service: CallService? = null
    var list by mutableStateOf<List<Call>>(emptyList())
    var version by mutableStateOf(0)
    var muted by mutableStateOf(false)
    var speaker by mutableStateOf(false)
    val front get() = list.firstOrNull { it.now == Call.STATE_RINGING } ?: list.firstOrNull { it.now == Call.STATE_ACTIVE || it.now == Call.STATE_DIALING || it.now == Call.STATE_CONNECTING } ?: list.firstOrNull()

    fun number(call: Call): String = call.details?.handle?.schemeSpecificPart.orEmpty()

    fun place(context: Context, number: String) {
        val uri = Uri.fromParts("tel", number, null)
        if (context.can(Manifest.permission.CALL_PHONE)) runCatching { context.getSystemService(TelecomManager::class.java).placeCall(uri, null) }.onFailure { context.go(Intent(Intent.ACTION_DIAL, uri)) }
        else context.go(Intent(Intent.ACTION_DIAL, uri))
    }

    fun nameFor(context: Context, number: String): String? {
        if (number.isBlank() || !context.can(Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching { context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
    }
}

private val Call.now get() = details?.state ?: Call.STATE_DISCONNECTED

/** Android binds this only after the owner makes Dumbify the phone app. If it fails, Android falls back to its own call screen. */
class CallService : InCallService() {
    private val banner by lazy { CallBanner(this) }
    /** True when Android is hiding our banner, so its own has to step in. */
    private var covered = false
    private val watch = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) { Calls.version++; notice() }
        override fun onDetailsChanged(call: Call, details: Call.Details) { Calls.version++ }
    }

    override fun onCallAdded(call: Call) {
        Calls.service = this; Calls.list = calls.toList(); call.registerCallback(watch); notice()
        // Over another app a call arrives as a banner. On the home screen there is nothing to interrupt.
        if (call.now != Call.STATE_RINGING || MainActivity.inFront) go(screen())
    }
    override fun onCallRemoved(call: Call) { call.unregisterCallback(watch); Calls.list = calls.toList(); notice(); if (calls.isEmpty()) { Calls.service = null; banner.hide() } }
    override fun onDestroy() { banner.hide(); super.onDestroy() }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(state: CallAudioState) { Calls.muted = state.isMuted; Calls.speaker = state.route == CallAudioState.ROUTE_SPEAKER }

    private fun screen() = Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The required ongoing notification. For an incoming call it also lights the screen. */
    private fun notice() {
        val nm = getSystemService(NotificationManager::class.java)
        val call = Calls.front ?: run { banner.hide(); return nm.cancel(1) }
        val ringing = call.now == Call.STATE_RINGING
        val awake = getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val ours = MainActivity.inFront || CallActivity.inFront
        // Android's banner is only for when ours can't be shown. A locked phone gets the full call screen.
        val quiet = !ringing || ours || (awake && !covered && CallBanner.allowed(this))
        val name = Calls.nameFor(this, Calls.number(call)) ?: Calls.number(call).ifEmpty { "Private number" }
        if (!ringing) covered = false
        if (ringing && awake && !ours && !covered && CallBanner.allowed(this)) banner.show(name, { startActivity(screen()) }) { covered = true; banner.hide(); notice() } else banner.hide()
        nm.createNotificationChannel(NotificationChannel("call", "Call in progress", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("calls", "Calls", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) })
        val open = PendingIntent.getActivity(this, 0, screen(), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, if (quiet) "call" else "calls").setSmallIcon(R.drawable.ic_ripple).setContentTitle(name)
            .setContentText(if (ringing) "Incoming call" else "On a call").setCategory(Notification.CATEGORY_CALL).setOngoing(true).setContentIntent(open)
        val who = Person.Builder().setName(name).setImportant(true).build()
        val end = PendingIntent.getBroadcast(this, 3, Intent(this, EndReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        if (ringing) {
            val answer = PendingIntent.getActivity(this, 4, screen().putExtra("answer", true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            n.setFullScreenIntent(open, !quiet).setStyle(Notification.CallStyle.forIncomingCall(who, end, answer))
        } else n.setFullScreenIntent(open, false).setStyle(Notification.CallStyle.forOngoingCall(who, end))
        if (covered) nm.cancel(1)
        nm.notify(1, n.build())
    }
}

/** Declines or ends from the banner. */
class EndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { Calls.front?.let { if (it.now == Call.STATE_RINGING) it.reject(false, null) else it.disconnect() } }
}

class CallActivity : ComponentActivity() {
    private fun answer(intent: Intent) { if (intent.getBooleanExtra("answer", false)) Calls.front?.takeIf { it.now == Call.STATE_RINGING }?.answer(VideoProfile.STATE_AUDIO_ONLY) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); answer(intent) }
    override fun onResume() { super.onResume(); inFront = true }
    override fun onPause() { inFront = false; super.onPause() }
    companion object { var inFront = false; private set }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setShowWhenLocked(true); setTurnScreenOn(true)
        Store.init(this); Accent.load(this)
        answer(intent)
        setContent { Stage(remember { Wallpapers.load(this, Store.wall) }, { Offset(-66f, -76f) }) { CallScreen { finish() } } }
    }
}

@Composable
private fun CallScreen(close: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Calls.version
    val live = Calls.front
    var last by remember { mutableStateOf(live) }
    if (live != null) last = live
    LaunchedEffect(live == null) { if (live == null) { delay(700); close() } }
    val call = last ?: return
    val number = Calls.number(call)
    val name = remember(number) { Calls.nameFor(context, number) ?: number.ifEmpty { "Private number" } }
    val ringing = live != null && call.now == Call.STATE_RINGING
    var pad by rememberSaveable { mutableStateOf(false) }
    var clock by remember { mutableStateOf(0L) }
    LaunchedEffect(call) { while (true) { clock = System.currentTimeMillis(); delay(500) } }
    val since = call.details?.connectTimeMillis ?: 0
    val status = when {
        live == null -> "Call ended"
        ringing -> "Incoming call"
        call.now == Call.STATE_HOLDING -> "On hold"
        call.now == Call.STATE_ACTIVE && since > 0 -> ((clock - since).coerceAtLeast(0) / 1000).let { if (it >= 3600) "%d:%02d:%02d".format(it / 3600, it / 60 % 60, it % 60) else "%d:%02d".format(it / 60, it % 60) }
        else -> "Calling"
    }
    val wave = rememberInfiniteTransition(label = "ring").animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "wave")

    val side = sideways
    val disc = if (side) 58 else 76
    // The keypad needs the room, so the picture and name draw in while it is open.
    val small by animateFloatAsState(if (pad && !side) 1f else 0f, spring(0.85f, 320f), label = "small")
    val face = if (side) 124.dp else lerp(172.dp, 84.dp, small)
    val who = @Composable {
        Box(
            Modifier.size(face).drawBehind {
                // Quiet rings while it is still ringing out or in.
                if (ringing || status == "Calling") for (i in 0..1) { val p = (wave.value + i / 2f) % 1f; drawCircle(Color.White, size.width / 2 + p * 60.dp.toPx(), alpha = 0.22f * (1 - p), style = Stroke(1.5.dp.toPx())) }
            }.glass(86.dp, Accent.now.glass.copy(alpha = 0.2f)), Alignment.Center,
        ) { if (name.first().isLetter()) T(name.take(1).uppercase(), if (side) 56 else (76 - 38 * small).toInt(), weight = 500) else Glyph("phone", face * 0.35f) }
        T(name, if (side) 34 else (42 - 10 * small).toInt(), Modifier.padding(top = if (side) 14.dp else lerp(26.dp, 10.dp, small)), 600, lines = 1, center = true, tight = -0.02f)
        T(status, 20, Modifier.padding(top = 4.dp), 500)
    }
    val controls = @Composable {
        AnimatedContent(if (ringing) 0 else if (pad) 2 else 1, label = "controls") { mode ->
            when (mode) {
                0 -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    Round("phone-off", "Decline", 84, Color(0xDBB03028)) { call.reject(false, null) }
                    Round("phone", "Answer", 84, Color(0xDB37775A)) { call.answer(VideoProfile.STATE_AUDIO_ONLY) }
                }
                2 -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Keys(if (side) 48.dp else 76.dp) { call.playDtmfTone(it); call.stopDtmfTone() }
                    Box(Modifier.tap { pad = false }.height(if (side) 36.dp else 52.dp).padding(horizontal = 24.dp), Alignment.Center) { T("Hide keypad", 17, weight = 600) }
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(if (side) 10.dp else 20.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Round("mic-off", "Mute", disc, on = Calls.muted) { Calls.service?.setMuted(!Calls.muted) }
                        Round("keyboard", "Keypad", disc) { pad = true }
                        @Suppress("DEPRECATION")
                        Round("volume-2", "Speaker", disc, on = Calls.speaker) { Calls.service?.setAudioRoute(if (Calls.speaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER) }
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        val more = Calls.list.size > 1
                        val merge = call.details?.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) == true
                        Round("user-plus", if (merge) "Merge" else if (more) "Swap" else "Add", disc) {
                            if (merge) call.mergeConference() else if (more) Calls.list.firstOrNull { it.now == Call.STATE_HOLDING }?.unhold() else context.go(MainActivity.phone(context, ""))
                        }
                        Round("pause", "Hold", disc, on = call.now == Call.STATE_HOLDING) { if (call.now == Call.STATE_HOLDING) call.unhold() else call.hold() }
                        Round("message-circle", "Message", disc) { context.go(MainActivity.chat(context, number)) }
                    }
                }
            }
        }
        if (!ringing) Row(
            Modifier.padding(top = if (side) 12.dp else lerp(30.dp, 8.dp, small)).widthIn(max = 316.dp).fillMaxWidth().tap(36.dp) { call.disconnect() }.glass(36.dp, Color(0xDBB03028)).height(if (side) 56.dp else 72.dp),
            Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) { Glyph("phone-off", 26.dp); T("End call", 20, weight = 600) }
    }
    if (side) Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { who() }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { controls() }
    } else Column(Modifier.fillMaxSize().padding(horizontal = 32.dp).padding(top = 40.dp, bottom = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        who(); Spacer(Modifier.weight(1f)); controls()
    }
}

@Composable
private fun Round(glyph: String, label: String, size: Int = 76, tint: Color = Tint, on: Boolean = false, onClick: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    GlassButton(glyph, label, size.dp, if (on) Color(0xE6F2F8F8) else tint, if (on) Color(0xFF06303D) else Color.White, onClick); T(label, 15, Modifier.padding(top = 8.dp), 500)
}

/** Round glass number keys, for dialling and during calls. */
@Composable
fun Keys(key: Dp = 76.dp, wide: Dp = 316.dp, gap: Dp = if (key < 60.dp) 4.dp else 8.dp, letters: Boolean = false, press: (Char) -> Unit) {
    Column(Modifier.widthIn(max = wide).fillMaxWidth(), Arrangement.spacedBy(gap)) {
        for (row in listOf("123", "456", "789", "*0#")) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for (k in row) {
                val under = if (!letters || key < 60.dp) null else if (k == '0') "+" else if (k in '2'..'9') listOf("ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")[k - '2'] else null
                Box(Modifier.size(key).tap(key / 2, long = if (letters && k == '0') ({ press('+') }) else null, longLabel = "Plus") { press(k) }.glass(key / 2), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        T("$k", if (key < 60.dp) 24 else (key.value * 0.43f).toInt(), weight = 500, line = 1f)
                        if (letters && key >= 60.dp && k.isDigit()) T(under ?: " ", 12, weight = 600, line = 1.1f, tight = if (under == "+") 0f else 0.12f)
                    }
                }
            }
        }
    }
}
