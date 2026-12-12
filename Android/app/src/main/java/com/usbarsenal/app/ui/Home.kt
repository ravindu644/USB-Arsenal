package com.usbarsenal.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.usbarsenal.app.lcd.LocalLcd
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.usbarsenal.app.BuildConfig
import com.usbarsenal.app.R
import com.usbarsenal.app.plural
import com.usbarsenal.app.str
import com.usbarsenal.app.backend.Backend
import com.usbarsenal.app.backend.BackendState
import com.usbarsenal.app.lcd.Lcd
import com.usbarsenal.app.lcd.FRAME_MS
import com.usbarsenal.app.lcd.LcdType
import com.usbarsenal.app.lcd.Pin
import com.usbarsenal.app.lcd.Sprites
import kotlinx.coroutines.delay

// The attention key's words for a backend that needs something: what is wrong, and the fix
private fun attention(b: Backend): Pair<String, String>? = when (b.state) {
    BackendState.READY -> null
    // The same version rebuilt is still an update, but "1.2.0 → 1.2.0" would read as nothing
    BackendState.UPDATE_AVAILABLE ->
        str(R.string.home_backend_update) to (b.installed?.takeIf { it != BuildConfig.VERSION_NAME }?.let { "$it → ${BuildConfig.VERSION_NAME}" } ?: str(R.string.home_fix_update))
    BackendState.NOT_INSTALLED -> str(R.string.home_not_installed) to str(R.string.home_fix_install)
    BackendState.MODULE_MISSING -> str(R.string.home_module_missing) to str(R.string.home_fix_reinstall)
    BackendState.CORRUPTED -> str(R.string.home_backend_broken) to str(R.string.home_fix_reinstall)
    // The shade over every screen says it
    BackendState.NO_ROOT -> null
}

private const val APPLY_SHOW_MS = 10L * FRAME_MS
private const val APPLY_MIN_MS = 25L * FRAME_MS

// The bar's detail once status has not answered for a while; the rows keep the last answer
val NO_ANSWER: String get() = str(R.string.home_no_answer)

/*
 * Home is the gadget: each function a row with its live facts and its switch; the bottom bar
 * says who holds the port. While Android holds it a switch only picks, and Start starts every
 * pick in one bind, since a function added later replugs the host. Bound, a switch starts or
 * stops its function at once, after a sheet asks when that replug would take the host's drives
 * away. A backend that needs something says so in one key above Log and Settings, and holds the
 * switches here and on every function's screen until it is fixed (an update does not hold them).
 */
@Composable
fun HomeScreen(open: (Fn) -> Unit, openLog: () -> Unit, openSettings: () -> Unit, fix: (Backend) -> Unit) {
    val backend = Gadget.backend
    val status = Gadget.status
    val caps = Gadget.caps
    val busy = Gadget.busy
    val needs = backend?.takeIf { it.state != BackendState.READY }
    // Held until the backend is known to be there, and while it needs fixing (an update does not)
    // ...and until a status says whether the port is bound, which decides what a flip does
    val held = busy != null || backend.holds() || status == null
    val up = Fn.entries.count { status.isOn(it) }
    val bound = status?.bound == true
    // Picks only mean something while nothing is bound, and only for what this kernel has: a
    // pick made before check was read can turn out to be a function it lacks
    val picked = if (bound) emptySet() else Gadget.picked.filter { caps.has(it) }.toSet()
    // A drive the host may be running from: a flip that replugs asks first
    val drives = bound && status!!.storage.any { it.file.isNotEmpty() }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    // The sheet is about a drive the host may be using: with none any more, it has nothing to ask
    LaunchedEffect(drives) { if (!drives) asking = null }
    val shown = rememberTyped(Fn.entries.size, 1)
    val first = remember { FocusRequester() }
    // A row Back is returning to asks after this, so it wins; one that is gone leaves this
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    // Three failed reads in a row: what is shown is the last answer, and the bar says so
    val silent = Gadget.misses >= 3
    // An apply that keeps the link often ends in a frame or two, and Applying would flash past
    // unread. So it shows only once the command has run APPLY_SHOW_MS, keyed on the command
    // itself (Home may be drawn mid-apply, back from Tether), and then stays APPLY_MIN_MS. One
    // that ends sooner shows nothing: Pin never leaving the port is the whole story
    val keepsLink = busy?.keepsLink == true
    var applyShownAt by remember { mutableLongStateOf(0L) }
    var applySays by remember { mutableStateOf("") }
    // Another command ends Applying's tail at once, so it never shows over that command's end
    LaunchedEffect(busy) { if (busy != null && !busy.keepsLink) applyShownAt = 0 }
    LaunchedEffect(keepsLink) {
        if (keepsLink) {
            applySays = busy!!.says
            delay(APPLY_SHOW_MS)
            applyShownAt = SystemClock.uptimeMillis()
        } else if (applyShownAt > 0) {
            delay(APPLY_MIN_MS - (SystemClock.uptimeMillis() - applyShownAt))
            applyShownAt = 0
        }
    }
    val port = when {
        busy?.stopping == true -> Port.Stopping(busy.says)
        // An identity set with nothing bound replugs nothing: the port stays Android's
        busy != null && busy.fn == null && busy.typed.startsWith("identity ") && status?.bound != true -> Port.Android(busy.says)
        busy != null && !busy.keepsLink -> Port.Replugging(busy.says)
        // The backend said this change keeps the link: the host keeps every function. Any other
        // command, above, wins over Applying's tail at once
        applyShownAt > 0 -> Port.Applying(applySays)
        keepsLink -> Port.Bound(if (silent) NO_ANSWER else status?.udc.orEmpty())
        status?.bound == true -> Port.Bound(if (silent) NO_ANSWER else status.udc)
        else -> Port.Android(if (silent) NO_ANSWER else "")
    }

    // A fault sits at the end, above the bar, so nothing above it moves; the row that failed
    // shakes, or the bar for the whole gadget
    val barShake = rememberShake()
    val fault = Gadget.fault?.takeUnless { it.identity }
    LaunchedEffect(fault) { if (fault != null && fault.where == null) barShake.fire() }
    val stopAll = { Gadget.run(null, "stop") }
    // Live once something is picked and every pick can start
    val start = if (!held && picked.isNotEmpty() && picked.all(::startable)) ({ startPicked(picked) }) else null
    Box(Modifier.fillMaxSize()) {
        Screen(bottomBar = { BottomBar(port, { stopAll() }, start, Modifier.shake(barShake), Gadget.binds, Gadget.fails, working = busy != null) }) {
            Top {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pin(2.dp)
                    Text(str(R.string.app_name), LcdType.labelStrong)
                }
                Text("v${BuildConfig.VERSION_NAME}", LcdType.data)
            }
            Text(
                when {
                    up > 0 -> plural(R.plurals.home_up, up)
                    picked.isNotEmpty() -> plural(R.plurals.home_set, picked.size)
                    else -> str(R.string.home_idle)
                },
                LcdType.hero,
            )
            val ink = LocalLcd.current.ink
            Column(Modifier.bleed(10.dp)) {
                Fn.entries.forEachIndexed { i, fn ->
                    val shake = rememberShake()
                    val mine = fault?.takeIf { it.where == fn }
                    LaunchedEffect(mine) { if (mine != null) shake.fire() }
                    val (l1, l2) = rowLines(fn, status, caps, busy, picked = fn in picked)
                    // A pick shows on, as it will be; its lines say it has not started
                    val on = status.isOn(fn) || fn in picked
                    val asks = drives && fn != Fn.STORAGE
                    FunctionRow(
                        icon = when (fn) {
                            Fn.STORAGE -> Sprites.Storage
                            Fn.TETHER -> Sprites.Tether
                            Fn.HID -> Sprites.Hid
                        },
                        label = fn.label,
                        line1 = l1,
                        line2 = l2,
                        on = on,
                        onToggle = { if (asks) asking = "${fn.name}:$it" else flip(fn, it) },
                        onOpen = { open(fn) },
                        modifier = Modifier
                            .drawnFrom(i, shown)
                            // A rule over every row but the first; inside drawnFrom, so it comes in with its row
                            .then(if (i > 0) Modifier.drawWithContent { drawContent(); drawRect(ink, size = Size(size.width, Lcd.pixel.toPx())) } else Modifier)
                            .shake(shake)
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .opener("home/${fn.name}"),
                        available = caps.has(fn),
                        // Storage starts from its picks; with none there is nothing to serve
                        enabled = !held && (on || startable(fn)),
                        asks = asks,
                    )
                }
            }
            // Under the rows, as the board has them; a short window scrolls to them
            needs?.let { b -> attention(b)?.let { (label, fixLabel) -> Alert(label, fixLabel, onClick = { fix(b) }, Modifier.opener("home/fix")) } }
            KeyRow {
                Key(str(R.string.common_log), Modifier.weight(1f).opener("home/log"), onClick = openLog)
                Key(str(R.string.common_settings), Modifier.weight(1f).opener("home/settings"), onClick = openSettings)
            }
            if (fault != null) Fault(fault.message, onLog = openLog, modifier = Modifier.opener("home/fault"))
        }
        ReplugSheet(asking, onDismiss = { asking = null })
    }
}

/*
 * Bound, with a drive served: a tether or HID flip replugs the whole device, and the host loses
 * its drives for a moment, a system it booted from one with them. [asking] is "FN:on".
 */
@Composable
private fun ReplugSheet(asking: String?, onDismiss: () -> Unit) {
    val cancelKey = remember { FocusRequester() }
    val ask = asking?.split(':')?.let { Fn.valueOf(it[0]) to (it[1] == "true") }
    // Kept while the sheet goes, so its words do not vanish under it
    var last by remember { mutableStateOf(ask) }
    if (ask != null) last = ask
    val (fn, on) = last ?: return
    Sheet(
        ask != null,
        onDismiss = onDismiss,
        entry = cancelKey,
        footer = {
            Key(str(R.string.common_cancel), Modifier.weight(1f).focusRequester(cancelKey), onClick = onDismiss)
            Key(str(if (on) R.string.home_replug_add else R.string.home_replug_stop), Modifier.weight(1f), primary = true) {
                onDismiss()
                // What the sheet asked, not a flip, which would only pick were the port Android's by now
                Gadget.run(fn, fn.name.lowercase(), if (on) "start" else "stop")
            }
        },
    ) {
        Title(str(if (on) R.string.home_replug_add_title else R.string.home_replug_stop_title, fn.label))
        Note(str(R.string.home_replug_note))
    }
}

