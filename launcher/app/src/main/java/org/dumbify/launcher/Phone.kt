@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package org.dumbify.launcher

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.Telephony
import android.telephony.PhoneNumberUtils
import android.telephony.SmsManager
import android.text.format.DateUtils
import android.app.role.RoleManager
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Recent(val name: String, val number: String, val type: Int, val at: Long, val seconds: Long)

private fun recents(context: Context): List<Recent> {
    if (!context.can(Manifest.permission.READ_CALL_LOG)) return emptyList()
    val out = ArrayList<Recent>()
    context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION), null, null, "${CallLog.Calls.DATE} DESC")
        ?.use { c -> while (c.moveToNext() && out.size < 200) { val n = c.getString(1).orEmpty(); out += Recent(c.getString(0)?.ifBlank { null } ?: Calls.nameFor(context, n) ?: n.ifEmpty { "Private number" }, n, c.getInt(2), c.getLong(3), c.getLong(4)) } }
    return out
}

private val phoneTabs = listOf(Tab("clock", "History"), Tab("dialpad", "Dialer"), Tab("users", "Contacts"))

/** Three pages, each with the whole screen to itself. */
@Composable
fun PhoneScreen(state: Launcher) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(1) }
    LaunchedEffect(state.dial) { if (state.dial.isNotEmpty()) tab = 1 }
    var number by rememberSaveable(state.dial) { mutableStateOf(state.dial) }
    var look by rememberSaveable { mutableStateOf("") }
    var list by remember { mutableStateOf<List<Recent>?>(null) }
    LaunchedEffect(state.now, Calls.list.size) { list = withContext(Dispatchers.IO) { recents(context) } }
    val side = sideways
    Column(Modifier.fillMaxSize().padding(16.dp, if (side) 4.dp else 18.dp, 16.dp, if (side) 6.dp else 14.dp)) {
        AnimatedContent(tab, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
            // Pages lie side by side, in the order of the bar.
            val way = if (targetState > initialState) 1 else -1
            (slideInHorizontally(spring(0.86f, 380f)) { it / 4 * way } + fadeIn(tween(220, 40))) togetherWith (slideOutHorizontally(spring(1f, 380f)) { -it / 5 * way } + fadeOut(tween(130))) using SizeTransform(false)
        }, label = "page") { page ->
            when (page) {
                0 -> History(state, list)
                1 -> Dialer(state, number, { number = it }) { list?.firstOrNull { it.type == CallLog.Calls.OUTGOING_TYPE && it.number.isNotEmpty() }?.number }
                else -> ContactsPage(state, look) { look = it }
            }
        }
        // While someone types a name, the keyboard is there instead.
        if (!WindowInsets.isImeVisible) TabBar(phoneTabs, tab, Modifier.align(Alignment.CenterHorizontally).widthIn(max = 420.dp).padding(top = if (side) 4.dp else 10.dp)) { tab = it }
    }
}

@Composable
private fun History(state: Launcher, list: List<Recent>?) = Column(Modifier.fillMaxSize()) {
    Title("History", Modifier.padding(start = 10.dp))
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 12.dp)) {
        if (list?.isEmpty() == true) item { T("No calls yet.", 18, Modifier.padding(12.dp, 16.dp), 500) }
        items(list.orEmpty()) { r ->
            val missed = r.type == CallLog.Calls.MISSED_TYPE
            Person(r.name, if (missed) "Missed call" else if (r.type == CallLog.Calls.OUTGOING_TYPE && r.seconds == 0L) "No answer" else if (r.seconds < 60) "${r.seconds} seconds" else "${r.seconds / 60} min", r.at, missed) { if (r.number.isNotEmpty()) state.call(r.number) }
        }
    }
}

/** The number large at the top, and keys as big as the screen allows. */
@Composable
private fun Dialer(state: Launcher, number: String, change: (String) -> Unit, last: () -> String?) {
    val context = LocalContext.current
    val side = sideways
    var who by remember { mutableStateOf("") }
    LaunchedEffect(number) { who = if (number.count { it.isDigit() } < 3) "" else withContext(Dispatchers.IO) { Calls.nameFor(context, number) }.orEmpty() }
    val shown = @Composable { shape: Modifier ->
        Column(shape.fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
            T(if (number.isEmpty()) " " else PhoneNumberUtils.formatNumber(number, java.util.Locale.getDefault().country.ifEmpty { "US" }) ?: number, 50, Modifier.fillMaxWidth().padding(horizontal = 6.dp), 600, lines = 1, center = true, least = 24, tight = -0.01f)
            AnimatedContent(who, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, label = "who") { T(it.ifEmpty { " " }, 20, Modifier.fillMaxWidth(), 500, Peach, lines = 1, center = true) }
        }
    }
    // Call stays in the middle, under the 0. Delete appears beside it once there is something to delete.
    val send = @Composable { key: Dp, wide: Dp ->
        Row(Modifier.widthIn(max = wide).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Spacer(Modifier.size(key))
            Box(Modifier.size(key).tap(key / 2) { if (number.isNotEmpty()) state.call(number) else last()?.let(change) }.says(if (number.isEmpty()) "Last number" else "Call").glass(key / 2, Color(0xE6388A5E)), Alignment.Center) { Glyph("phone", key * 0.42f) }
            Box(Modifier.size(key), Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(number.isNotEmpty(), enter = fadeIn(tween(160)) + scaleIn(spring(0.6f, 420f), 0.6f), exit = fadeOut(tween(120)) + scaleOut(tween(140), 0.7f)) {
                    Box(Modifier.size(key).tap(key / 2, long = { change("") }, longLabel = "Clear") { change(number.dropLast(1)) }.says("Delete"), Alignment.Center) { Glyph("backspace", key * 0.38f) }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (side) {
            val gap = 6.dp
            val key = ((maxHeight - gap * 3) / 4).coerceAtMost(76.dp); val wide = key * 3 + 48.dp
            Row(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { shown(Modifier); Spacer(Modifier.height(14.dp)); send(key, wide) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Keys(key, wide, gap, true) { change(number + it) } }
            }
        } else {
            val top = 116.dp; val gap = 14.dp
            val key = minOf((maxHeight - top - gap * 5) / 5, (maxWidth - 72.dp) / 3).coerceIn(48.dp, 98.dp); val wide = key * 3 + 56.dp
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                shown(Modifier.weight(1f)); Keys(key, wide, gap, true) { change(number + it) }; Spacer(Modifier.height(gap)); send(key, wide); Spacer(Modifier.height(gap))
            }
        }
    }
}

/** Everyone, or whoever matches. Reloads when a contact changes. */
@Composable
private fun everyone(state: Launcher): List<Contact>? = watched(state.now.hour, null as List<Contact>?, Contacts.uri) { Contacts.load(it) }

@Composable
private fun AllowContacts(state: Launcher) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { state.reload() }
    T("Dumbify needs to see your contacts to show them here. They stay on this phone.", 18, Modifier.padding(12.dp, 16.dp), 500, line = 1.4f)
    PillButton("Allow contacts", Modifier.fillMaxWidth()) { ask.launch(Manifest.permission.READ_CONTACTS) }
}

@Composable
private fun ContactsPage(state: Launcher, look: String, change: (String) -> Unit) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val hands = LocalFocusManager.current
    val all = everyone(state)
    val shown = remember(all, look) { Contacts.find(all.orEmpty(), look) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Title("Contacts", Modifier.padding(start = 10.dp))
            GlassButton("user-plus", "New contact", 52.dp) { context.go(Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)) }
        }
        Spacer(Modifier.height(12.dp))
        Field(look, "Search", focus, { hands.clearFocus() }, change)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 12.dp)) {
            if (all != null && !context.can(Manifest.permission.READ_CONTACTS)) item { AllowContacts(state) }
            else if (all != null && shown.isEmpty()) item { T(if (look.isBlank()) "No contacts with a number yet." else "Nobody by that name.", 18, Modifier.padding(12.dp, 16.dp), 500) }
            items(shown, key = { it.id }) { c ->
                Row(Modifier.animateItem().fillMaxWidth().tap { hands.clearFocus(); state.sheet = reach(context, state, c) }.height(68.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Avatar(c.name, 46.dp)
                    Column(Modifier.weight(1f)) { T(c.name, 18, weight = 500, lines = 1); T(if (c.numbers.size == 1) c.numbers[0].second else "${c.numbers.size} numbers", 15, lines = 1) }
                }
            }
        }
    }
}

/** What can be done with one person. A tap on a name never calls by itself. */
private fun reach(context: Context, state: Launcher, c: Contact): Sheet {
    val several = c.numbers.size > 1
    return Sheet(c.name, buildList {
        for ((kind, n) in c.numbers.take(4)) add(Action("phone", if (several) "Call $kind, $n" else "Call $n") { state.call(n) })
        for ((kind, n) in c.numbers.take(4)) add(Action("message-circle", if (several) "Text $kind, $n" else "Text") { state.chat(n, c.name) })
        add(Action("users", "Open contact") { context.go(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, c.id))) })
    })
}

/** Shown once, when Dumbify has just become the home screen but Android still sends calls elsewhere. */
@Composable
fun CallSetupScreen(state: Launcher) {
    val context = LocalContext.current
    val roles = remember { context.getSystemService(RoleManager::class.java) }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { state.reload() }
    // Only an answer counts. Seen behind the lock screen, or left with the home gesture, it comes back.
    val later = { Store.askedPhone(); state.go(Screen.Home) }
    BackHandler(onBack = later)
    LaunchedEffect(state.isDialer) { if (state.isDialer) later() }
    Column(Modifier.fillMaxSize().padding(16.dp, 18.dp, 16.dp, 24.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
            Box(Modifier.arrive(0)) { Tile("phone", 96.dp) }
            Spacer(Modifier.height(28.dp))
            T("Calls in Dumbify", 34, Modifier.arrive(1).padding(horizontal = 10.dp), 600, center = true, tight = -0.02f, line = 1.1f)
            T("Make Dumbify your phone app. Calls, your history and your contacts then open here, in the same calm glass.", 18, Modifier.arrive(2).padding(20.dp, 14.dp), 500, center = true, line = 1.4f)
            T("Android asks you to confirm. Emergency calls keep Android's own screen.", 16, Modifier.arrive(3).padding(horizontal = 20.dp), 500, center = true, line = 1.4f)
        }
        Box(Modifier.arrive(4)) { PillButton("Use Dumbify for calls", Modifier.fillMaxWidth()) { role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER)) } }
        Box(Modifier.arrive(5).fillMaxWidth().tap(onClick = later).height(60.dp), Alignment.Center) { T("Not now", 18, weight = 600) }
    }
}

@Composable
private fun Person(name: String, line: String, at: Long, hot: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().tap(onClick = onClick).height(74.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Avatar(if (name.firstOrNull()?.isLetter() == true) name else "#", 46.dp, tintFor(name))
        Column(Modifier.weight(1f)) { T(name, 18, weight = if (hot) 600 else 500, lines = 1); T(line, 16, lines = 1) }
        T(if (System.currentTimeMillis() - at < 60_000) "Now" else DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), 60_000, DateUtils.FORMAT_ABBREV_ALL).toString(), 14, weight = 500, color = if (hot) Peach else Color.White)
    }

class Thread(val id: Long, val name: String, val numbers: List<String>, val snippet: String, val at: Long, val unread: Boolean)
class Text(val body: String, val mine: Boolean, val at: Long, val failed: Boolean)

/**
 * A second window onto Android's own message store. The current messages app keeps receiving, so nothing
 * is lost if this is removed. Pictures and group sending stay with that app.
 */
object Texts {
    val needs = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS)
    var note by mutableStateOf("")

    fun threads(context: Context): List<Thread> {
        val out = ArrayList<Thread>()
        context.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "date", "snippet", "recipient_ids", "read"), null, null, "date DESC")?.use { c ->
            while (c.moveToNext() && out.size < 60) {
                val numbers = c.getString(3).orEmpty().split(' ').mapNotNull { it.toLongOrNull() }.mapNotNull { address(context, it) }
                out += Thread(c.getLong(0), numbers.joinToString { Calls.nameFor(context, it) ?: it }.ifEmpty { "Unknown" }, numbers, c.getString(2) ?: "Picture or attachment", c.getLong(1), c.getInt(4) == 0)
            }
        }
        return out
    }

    private fun address(context: Context, id: Long) = context.contentResolver.query(ContentUris.withAppendedId(Uri.parse("content://mms-sms/canonical-address"), id), null, null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    fun find(context: Context, number: String) = threads(context).firstOrNull { it.numbers.size == 1 && PhoneNumberUtils.areSamePhoneNumber(it.numbers[0], number, "US") }

    fun load(context: Context, thread: Long): List<Text> {
        val out = ArrayList<Text>()
        context.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("body", "type", "date"), "thread_id=$thread", null, "date DESC LIMIT 300")
            ?.use { c -> while (c.moveToNext()) { val t = c.getInt(1); out += Text(c.getString(0).orEmpty(), t != Telephony.Sms.MESSAGE_TYPE_INBOX, c.getLong(2), t == Telephony.Sms.MESSAGE_TYPE_FAILED) } }
        context.contentResolver.query(Telephony.Mms.CONTENT_URI, arrayOf("_id", "date", "msg_box"), "thread_id=$thread", null, "date DESC LIMIT 60")
            ?.use { c -> while (c.moveToNext()) out += Text(part(context, c.getLong(0)), c.getInt(2) != Telephony.Mms.MESSAGE_BOX_INBOX, c.getLong(1) * 1000, false) }
        return out.sortedByDescending { it.at }
    }

    private fun part(context: Context, id: Long) = context.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("ct", "text"), "mid=$id", null, null)
        ?.use { c -> buildList { while (c.moveToNext()) if (c.getString(0) == "text/plain") add(c.getString(1).orEmpty()) }.joinToString("\n") }.orEmpty().ifBlank { "Picture or attachment" }

    fun send(context: Context, number: String, body: String): Boolean = runCatching {
        note = ""
        val sms = context.getSystemService(SmsManager::class.java)
        val parts = sms.divideMessage(body)
        val sent = PendingIntent.getBroadcast(context, 2, Intent(context, SentReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        sms.sendMultipartTextMessage(number, null, parts, ArrayList(parts.map { sent }), null)
    }.onFailure { note = "Not sent. Check your signal and try again." }.isSuccess
}

class SentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { if (resultCode != Activity.RESULT_OK) Texts.note = "Not sent. Check your signal and try again." }
}

/** Reloads whenever what is stored there changes. */
@Composable
private fun <T> watched(key: Any?, first: T, uri: Uri = Uri.parse("content://mms-sms/"), load: (Context) -> T): T {
    val context = LocalContext.current
    var version by remember { mutableStateOf(0) }
    var value by remember(if (key is Int) Unit else key) { mutableStateOf(first) }
    DisposableEffect(Unit) {
        val seen = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { version++ } }
        runCatching { context.contentResolver.registerContentObserver(uri, true, seen) }
        onDispose { context.contentResolver.unregisterContentObserver(seen) }
    }
    LaunchedEffect(key, version) { value = withContext(Dispatchers.IO) { runCatching { load(context) }.getOrDefault(value) } }
    return value
}

@Composable
fun MessagesScreen(state: Launcher) {
    val list = watched(Unit, null as List<Thread>?) { Texts.threads(it) }
    var writing by rememberSaveable { mutableStateOf(false) }
    AnimatedContent(writing, Modifier.fillMaxSize(), transitionSpec = {
        if (targetState) (slideInVertically(spring(0.86f, 380f)) { it / 6 } + fadeIn(tween(220, 40))) togetherWith fadeOut(tween(130))
        else fadeIn(tween(220, 40)) togetherWith (slideOutVertically(tween(200)) { it / 6 } + fadeOut(tween(150)))
    }, label = "writing") { new ->
        if (new) Recipient(state) { writing = false }
        else Column(Modifier.fillMaxSize().padding(16.dp, 18.dp, 16.dp, 20.dp)) {
            Title("Messages", Modifier.padding(start = 10.dp))
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
                if (list?.isEmpty() == true) item { T("No messages yet.", 18, Modifier.padding(12.dp, 16.dp), 500) }
                items(list.orEmpty(), key = { it.id }) { t -> Person(t.name, t.snippet, t.at, t.unread) { state.chat(t) } }
            }
            PillButton("New message", Modifier.fillMaxWidth()) { writing = true }
        }
    }
}

/** Who the new message is for: someone from the contacts, or any number typed by hand. */
@Composable
private fun Recipient(state: Launcher, close: () -> Unit) {
    val context = LocalContext.current
    var who by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val all = everyone(state)
    val shown = remember(all, who) { Contacts.find(all.orEmpty(), who) }
    val number = who.trim().takeIf { t -> t.count { it.isDigit() } >= 3 && t.all { it.isDigit() || it in "+-(). *#" } }
    val hands = LocalFocusManager.current
    val write = { to: String, name: String -> hands.clearFocus(); state.chat(to, name) }
    BackHandler(onBack = close)
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().imePadding().padding(16.dp, 14.dp, 16.dp, 12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { GlassButton("chevron-left", "Back", 56.dp, onClick = close); T("New message", 26, weight = 600, lines = 1) }
        Spacer(Modifier.height(14.dp))
        // Done picks whoever is meant without a doubt: the number itself, or the only match.
        Field(who, "Name or number", focus, { if (number != null) write(number, Calls.nameFor(context, number) ?: number) else shown.singleOrNull()?.takeIf { it.numbers.size == 1 }?.let { write(it.numbers[0].second, it.name) } }) { who = it }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 10.dp)) {
            if (number != null) item(key = "number") { Pick("#", "Text $number", "This number", Modifier.animateItem()) { write(number, Calls.nameFor(context, number) ?: number) } }
            if (all != null && !context.can(Manifest.permission.READ_CONTACTS)) item { AllowContacts(state) }
            else if (all != null && shown.isEmpty() && number == null) item { T(if (who.isBlank()) "Type a number to begin." else "Nobody by that name. You can also type a number.", 18, Modifier.padding(12.dp, 16.dp), 500, line = 1.4f) }
            for (c in shown) items(c.numbers, key = { "${c.id} ${it.second}" }) { (kind, n) -> Pick(c.name, c.name, "$kind, $n", Modifier.animateItem()) { write(n, c.name) } }
        }
    }
}

@Composable
private fun Pick(face: String, name: String, line: String, modifier: Modifier, onClick: () -> Unit) =
    Row(modifier.fillMaxWidth().tap(onClick = onClick).height(66.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Avatar(face, 44.dp)
        Column(Modifier.weight(1f)) { T(name, 18, weight = 500, lines = 1); T(line, 15, lines = 1) }
    }

@Composable
fun ChatScreen(state: Launcher) {
    val context = LocalContext.current
    val chat = state.chatting ?: return
    val list = watched(chat.id to chat.name, emptyList<Text>()) { c -> (if (chat.id >= 0) chat.id else Texts.find(c, chat.numbers[0])?.id)?.let { Texts.load(c, it) }.orEmpty() }
    var draft by remember(chat.name) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val group = chat.numbers.size != 1
    Column(Modifier.fillMaxSize().imePadding().padding(16.dp, 14.dp, 16.dp, 20.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            GlassButton("chevron-left", "Back", 56.dp) { state.go(Screen.Messages) }
            Row(Modifier.weight(1f).glass(28.dp).height(56.dp).padding(horizontal = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Avatar(if (chat.name.first().isLetter()) chat.name else "#", 38.dp, tintFor(chat.name)); T(chat.name, 19, Modifier.weight(1f), 600, lines = 1) }
            if (!group) GlassButton("phone", "Call", 56.dp) { state.call(chat.numbers[0]) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true, contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom)) {
            items(list, key = { "${it.at}${it.mine}${it.body.hashCode()}" }) { m ->
                Column(Modifier.animateItem().fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                    Box(Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(22.dp)).background(if (m.mine) Accent.now.mine else Color(0xE612404C)).padding(17.dp, 11.dp)) { T(m.body, 17, line = 1.35f) }
                    if (m.failed) T("Not sent", 14, Modifier.padding(8.dp, 4.dp), 500, Peach)
                }
            }
        }
        if (Texts.note.isNotEmpty()) T(Texts.note, 15, Modifier.padding(12.dp, 0.dp, 12.dp, 10.dp), 500, Peach)
        if (group) PillButton("Reply in your messages app", Modifier.fillMaxWidth()) { context.go(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING)) }
        else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            val send = { if (draft.isNotBlank() && Texts.send(context, chat.numbers[0], draft.trim())) draft = "" }
            Box(Modifier.weight(1f)) { Field(draft, "Write a message", focus, send) { draft = it } }
            GlassButton("arrow-up", "Send", 56.dp, Accent.now.mine.copy(alpha = 0.86f), onClick = send)
        }
    }
}
