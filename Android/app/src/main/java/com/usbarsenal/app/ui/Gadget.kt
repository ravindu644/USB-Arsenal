package com.usbarsenal.app.ui

import android.content.Context
import android.icu.text.ListFormatter
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.core.content.edit
import com.usbarsenal.app.R
import com.usbarsenal.app.plural
import com.usbarsenal.app.str
import com.usbarsenal.app.backend.Backend
import com.usbarsenal.app.backend.BackendState
import com.usbarsenal.app.backend.CHANGE_TIMEOUT_MS
import com.usbarsenal.app.backend.Cache
import com.usbarsenal.app.backend.Capabilities
import com.usbarsenal.app.backend.Controller
import com.usbarsenal.app.backend.Droidspaces
import com.usbarsenal.app.backend.GadgetStatus
import com.usbarsenal.app.backend.LOG
import com.usbarsenal.app.backend.Probe
import com.usbarsenal.app.backend.Root
import com.usbarsenal.app.backend.UA
import com.usbarsenal.app.backend.backendState
import com.usbarsenal.app.backend.plain
import com.usbarsenal.app.backend.readCheck
import com.usbarsenal.app.backend.readLog
import com.usbarsenal.app.backend.readDroidspaces
import com.usbarsenal.app.backend.readProfile
import com.usbarsenal.app.backend.readStatus
import com.usbarsenal.app.backend.shellQuote
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// A failed command, where it was acted on (null: the whole gadget), with stderr's last line;
// [identity] is an identity command's, which Identity shows and Home does not
data class Fault(val where: Fn?, val message: String, val identity: Boolean = false)

// The command running, as typed after `usb-arsenal`, for which function, whether it stops it,
// and what it does in a few words (the bottom bar's line; the typed one goes to the log);
// [fns] are the rows it starts or stops, every one a `start` names; [keepsLink]: a change the
// backend said it makes without a replug, decided as it starts so the bar never changes its mind
data class Busy(val fn: Fn?, val typed: String, val stopping: Boolean, val says: String = typed, val fns: Set<Fn> = setOfNotNull(fn), val keepsLink: Boolean = false)

// Whole phrases, so a translation can inflect the function's name
private val SAYS = mapOf(
    "storage start" to R.string.gadget_says_storage_start,
    "storage apply" to R.string.gadget_says_storage_apply,
    "storage stop" to R.string.gadget_says_storage_stop,
    "tether start" to R.string.gadget_says_tether_start,
    "tether apply" to R.string.gadget_says_tether_apply,
    "tether stop" to R.string.gadget_says_tether_stop,
    "hid start" to R.string.gadget_says_hid_start,
    "hid apply" to R.string.gadget_says_hid_apply,
    "hid stop" to R.string.gadget_says_hid_stop,
)

// The functions a `start` names, in Home's order
private fun named(args: List<String>) = Fn.entries.filter { it.name.lowercase() in args.drop(1) }

// A command in a few words. Read from its first two words, never from a path after them
fun says(args: List<String>): String {
    val what = args.firstOrNull().orEmpty()
    val verb = args.getOrNull(1)
    return when {
        what == "stop" -> str(R.string.gadget_says_stop_all)
        // The list in the language's own form ("storage, tether and HID"); ICU ListFormatter is API 26, our minSdk
        what == "start" -> str(R.string.gadget_says_start, ListFormatter.getInstance().format(named(args).map { str(it.saysRes) }))
        what == "identity" && verb == "unset" -> str(R.string.gadget_says_identity_unset)
        what == "identity" -> str(R.string.gadget_says_identity_set)
        verb == "eject" -> str(R.string.gadget_says_eject)
        else -> SAYS["$what $verb"]?.let { str(it) } ?: args.joinToString(" ")
    }
}

// The functions Home lists, in its order; [prefix] is their keys' in the setup
// [saysRes] is its name inside a sentence (`starting storage, tether and HID`)
enum class Fn(@StringRes val labelRes: Int, val prefix: String, @StringRes val saysRes: Int) {
    STORAGE(R.string.gadget_fn_storage, "storage_", R.string.gadget_says_name_storage),
    TETHER(R.string.gadget_fn_tether, "tether_", R.string.gadget_says_name_tether),
    HID(R.string.gadget_fn_hid, "hid_", R.string.gadget_says_name_hid);

    val label: String get() = str(labelRes)
}

// What a log on screen keeps; the file keeps the rest, and the cache the newest few hundred
const val LOG_KEEP = 2_000
const val LOG_CACHE = 300

fun MutableList<String>.keepLast() {
    if (size > LOG_KEEP) subList(0, size - LOG_KEEP).clear()
}

/*
 * The gadget as the screens see it, cache-first: every value starts as the last read (Cache),
 * one status loop and each command's own post-read replace it, and a failed read leaves it. The
 * setup (what each function starts with) is the backend's; the screens edit it through [set],
 * which shows the edit at once and sends it on the change lane a beat later. Commands run on
 * that lane one after another; status reads never wait on them.
 */
object Gadget {
    var status by mutableStateOf(Cache.status)
    var caps by mutableStateOf(Cache.caps)

    // The active identity profile's keys, as `identity show` prints them
    var profile by mutableStateOf(Cache.profile)
    var busy by mutableStateOf<Busy?>(null)

    // The installer's verdict on the backend, as last read
    var backend by mutableStateOf(Cache.backend)

    // Whether Droidspaces is there, and its running containers, for Tether's gateway
    var droidspaces by mutableStateOf(Cache.droidspaces)

    // Status reads that failed in a row; the bar says so after a few
    var misses by mutableIntStateOf(0)
        private set

    // How many times the port went from Android to the gadget: each one plugs Pin in with a thud
    var binds by mutableIntStateOf(0)
        private set

    // How many commands failed: each one runs Pin into the port's edge
    var fails by mutableIntStateOf(0)
        private set

    // Settled reads in a row that saw the port Android's since it was last seen bound; null
    // until the first read, so a launch onto a gadget already bound plays nothing
    private var down: Int? = null

    // Commands finished so far, and the status reads begun and applied: a read is applied only
    // when nothing newer has been and no command finished since it began
    private var finished = 0
    private var reads = 0
    private var applied = 0

    // An apply at work, so Back does not ask again meanwhile
    var applying by mutableStateOf<Fn?>(null)

    // What Home's switches picked while Android holds the port, for one `start` of all of them.
    // A selection for one command, not a setup: kept for as long as the app runs
    var picked by mutableStateOf(emptySet<Fn>())
    var fault by mutableStateOf<Fault?>(null)

    // The backend's log as last read: every run, the app's or a shell's, and tether's daemon
    val log = mutableStateListOf<String>().also { it.addAll(Cache.log.orEmpty()) }
    private var logAt = 0L

    private val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    // A line of the app's own, in the log's form, where no backend run wrote one: into the same
    // file, so it keeps its place in time and outlives the process like every other line
    fun note(line: String) {
        val stamped = "${stamp.format(Date())} app[0] $line"
        scope.launch { Root.read("mkdir -p ${LOG.substringBeforeLast('/')} && echo ${shellQuote(stamped)} >> $LOG") }
    }

    // The log since the last read; its newest lines the first time, and again after it was
    // emptied or stepped aside (the file smaller than what was read)
    suspend fun readLogTail() {
        var tail = readLog(logAt, LOG_KEEP) ?: return
        if (tail.size < logAt) {
            logAt = 0
            tail = readLog(0, LOG_KEEP) ?: return
        }
        if (logAt > 0 && tail.lines.isEmpty()) return
        if (logAt == 0L) log.clear()
        logAt = tail.end
        log += tail.lines
        log.keepLast()
        Cache.log = log.takeLast(LOG_CACHE)
    }

    suspend fun clearLog() {
        Root.read(": > $LOG")
        log.clear()
        logAt = 0
        Cache.log = null
    }

    // Commands outlive the screen that started them, as the install does
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Setup edits not sent yet, over the setup the last status read (the first frame shows them)
    private val edits = mutableStateMapOf<String, String>().also { it.putAll(Cache.edits) }
    private var flushJob: Job? = null

    val setup: Map<String, String> get() = status?.setup.orEmpty() + edits

    fun setupValue(key: String) = edits[key] ?: status?.setup?.get(key).orEmpty()

    // Whether an edit of [fn]'s keys has not reached the backend yet
    fun unsent(fn: Fn) = edits.keys.any { it.startsWith(fn.prefix) }

    // Edits the setup: shown at once, sent as one `setup set` a beat later (or before the next
    // command). A kill in that beat keeps them in the cache for the next launch
    fun set(vararg kv: Pair<String, String>) {
        kv.forEach { (k, v) -> if (setupValue(k) != v) edits[k] = v }
        Cache.edits = edits
        flushJob?.cancel()
        flushJob = scope.launch {
            delay(400)
            flush()
        }
    }

    suspend fun flush() {
        val batch = edits.toMap().ifEmpty { return }
        val r = Root.change("$UA setup set " + batch.entries.joinToString(" ") { shellQuote("${it.key}=${it.value}") })
        if (r.ok) {
            // They stay unsent until a read taken after the set says what is pending, or Back in
            // that beat would not ask; a poll begun before the set is dropped, as after a command
            finished++
            refresh(command = true)
            // The backend has them: the status map takes them, so dropping the edits moves nothing
            status = status?.copy(setup = status!!.setup + batch)
            batch.forEach { (k, v) -> if (edits[k] == v) edits.remove(k) }
            Cache.edits = edits
        } else {
            fault = Fault(null, r.err.lastOrNull()?.let(::plain) ?: ("[-] " + str(R.string.gadget_setup_set_failed, r.code)))
            if (r.err.isEmpty()) note(fault!!.message)
            fails++
            // Refused, they are dropped: the setup stays what the backend holds, and a batch it
            // refused would otherwise fail every flush after it, the one before a start too
            batch.forEach { (k, v) -> if (edits[k] == v) edits.remove(k) }
            Cache.edits = edits
        }
    }

    // After an identity command, so every screen shows the profile now in force
    fun reloadProfile() {
        // A read that fails keeps what was known, rather than showing Built-in for it
        scope.launch { readProfile().takeIf { it.isNotEmpty() }?.let { profile = it; Cache.profile = it } }
    }

    /*
     * One status read. A poll begun while a command runs would read the kernel mid-change, so it
     * is skipped; a result is dropped when a newer one was applied already or a command finished
     * since it began. A failed read keeps the last status and counts.
     */
    suspend fun refresh(command: Boolean = false) {
        if (!command && busy != null) return
        val n = ++reads
        val seen = finished
        val idle = busy == null
        val r = readStatus()
        if (n < applied || (!command && seen != finished)) return
        applied = n
        r.onSuccess { s ->
            misses = 0
            status = s
            Cache.status = s
            Controller.mirror(s.setup)
            // A running keyboard shows whether its interval took, which outranks check's probe
            // Kept once seen, so it never flips back with HID's run state on a backend without the probe
            s.hid.firstOrNull { it.function == "keyboard" }?.let { HidSetup.keyboardFixed = it.interval < 0 }
            if (idle && busy == null) settle(sure = false)
        }.onFailure { misses++ }
    }

    // Only settled states count: a replug unbinds and binds inside its command, which is never
    // seen as the port leaving Android. A command's own read is [sure]; a replug from the command
    // line can show a poll one unbound read, so polls need two in a row before a bind thuds
    private fun settle(sure: Boolean) {
        val now = status?.bound ?: return
        val d = down
        if (now) {
            if (d != null && d >= 2) binds++
            down = 0
        } else {
            down = if (d == null || sure) 2 else d + 1
        }
    }

    // Once a launch: the backend's state, what the kernel can do, the profile, Droidspaces. Each
    // replaces its cached value only when it was read
    suspend fun launchReads(context: Context) {
        backendState(context).let { backend = it; Cache.backend = it }
        if (backend?.state == BackendState.NO_ROOT || backend?.state == BackendState.NOT_INSTALLED) return
        readCheckOnce()
        readProfile().takeIf { it.isNotEmpty() }?.let { profile = it; Cache.profile = it }
        readDroidspaces().let { droidspaces = it; Cache.droidspaces = it }
    }

    // check probes configfs, so it goes through the change lane and runs once per ask
    suspend fun readCheckOnce() {
        readCheck().onSuccess { caps = it; Cache.caps = it }
    }

    /*
     * Runs `usb-arsenal ARGS` for [fn] (null: the whole gadget). Its output goes to the CLI log
     * as printed; a failure leaves stderr's last line as the fault under [fn]'s row.
     * [onDone] hears whether it worked. False when refused because another runs: it never
     * starts, and [onDone] is never called. [quiet] commands change no gadget, so the bar says
     * nothing while they run.
     */
    fun run(fn: Fn?, vararg args: String, quiet: Boolean = false, onDone: (Boolean) -> Unit = {}): Boolean {
        if (busy != null) {
            // Refused, as a tap that lands in the beat before the keys are held: say so
            fault = Fault(fn, "[-] " + str(R.string.gadget_another_running), identity = args.firstOrNull() == "identity")
            note(fault!!.message)
            fails++
            return false
        }
        val typed = args.joinToString(" ")
        // `stop` and `<function> stop`; never read from the typed line, whose path could end in it
        val fns = if (args.firstOrNull() == "start") named(args.toList()).toSet() else setOfNotNull(fn)
        // An edit not sent yet could make it replug, so only a setup the backend has judged counts
        val keepsLink = typed == "tether apply" && status?.replug?.get("tether") == false && !unsent(Fn.TETHER)
        if (!quiet) busy = Busy(fn, typed, stopping = args.firstOrNull() == "stop" || args.getOrNull(1) == "stop", says = says(args.toList()), fns = fns, keepsLink = keepsLink)
        fault = null
        scope.launch {
            // The setup lands before the command that may start from it
            flushJob?.cancel()
            flush()
            val r = Root.change("$UA " + args.joinToString(" ", transform = ::shellQuote))
            if (!r.ok) {
                // The backend logged what it said itself; what it could not say is noted here
                val why = when {
                    r.timedOut -> ("[-] " + str(R.string.gadget_timed_out_after, CHANGE_TIMEOUT_MS / 1000)).also(::note)
                    else -> r.err.lastOrNull()?.let(::plain) ?: ("[-] " + str(R.string.common_failed_exit, r.code)).also(::note)
                }
                fault = Fault(fn, why, identity = args.firstOrNull() == "identity")
                fails++
            }
            refresh(command = true)
            busy = null
            finished++
            settle(sure = true)
            onDone(r.ok)
        }
        return true
    }
}

// Whether what runs is not what the setup says: the backend compares the two files, and an edit
// not sent yet counts while the function runs
fun pending(fn: Fn) = Gadget.status?.pending?.get(fn.name.lowercase()) == true || (Gadget.status.isOn(fn) && Gadget.unsent(fn))

// While Android holds the port a flip only picks: every function picked starts in one bind,
// as adding one later replugs the host. Bound, it starts or stops the function at once
fun flip(fn: Fn, on: Boolean) {
    val bound = Gadget.status?.bound ?: return
    if (!bound) {
        Gadget.picked = if (on) Gadget.picked + fn else Gadget.picked - fn
        return
    }
    Gadget.run(fn, fn.name.lowercase(), if (on) "start" else "stop")
}

// Every picked function with its setup, in one bind; the picks go once it has run
fun startPicked(picked: Set<Fn>) {
    val names = Fn.entries.filter { it in picked }.map { it.name.lowercase() }
    Gadget.run(null, "start", *names.toTypedArray()) { ok -> if (ok) Gadget.picked = emptySet() }
}

// The setup back to what runs, so nothing waits any more
fun discard(fn: Fn) {
    Gadget.run(fn, "setup", "revert", fn.name.lowercase(), quiet = true)
}

// Bring what runs to the setup: the backend decides against the kernel
fun apply(fn: Fn) {
    Gadget.applying = fn
    if (!Gadget.run(fn, fn.name.lowercase(), "apply") { Gadget.applying = null }) Gadget.applying = null
}

// A setup that cannot start holds the apply, as Home's switches are held, except storage with
// nothing picked: that stops it
fun canApply(fn: Fn) = Gadget.busy == null && !Gadget.backend.holds() && (startable(fn) || fn == Fn.STORAGE)

// What applying does, for the sheet that asks: the consequence on the host, which with a drive
// served is a system it booted from one stopping
private fun applyNote(fn: Fn): String {
    val drives = Gadget.status.drives()
    return str(when (fn) {
        Fn.STORAGE -> R.string.gadget_apply_note_storage
        // The backend says whether this change replugs; an edit it has not seen yet says it may
        Fn.TETHER -> when {
            Gadget.status?.replug?.get("tether") == false && !Gadget.unsent(Fn.TETHER) -> R.string.gadget_apply_note_tether_link
            drives -> R.string.gadget_apply_note_tether_drives
            else -> R.string.gadget_apply_note_tether
        }
        Fn.HID -> if (drives) R.string.gadget_apply_note_hid_drives else R.string.gadget_apply_note_hid
    })
}

/*
 * Back with a change not applied, while the function runs: the screen would be left showing a
 * setup that is not what runs, so it asks, and only here is a change applied. Apply leaves
 * with it applied (Home's bar shows it replugging); Discard puts the setup back as it started.
 * Goes in the screen's root after its own BackHandler, and before its other sheets, so theirs
 * win while they are open.
 */
@Composable
fun UnappliedSheet(fn: Fn, back: () -> Unit) {
    NotAppliedSheet(pending(fn) && Gadget.applying != fn, applyNote(fn), canApply(fn), { discard(fn) }, { apply(fn) }, back)
}

// The sheet itself, for anything whose change waits on the gadget: Identity's profile too
@Composable
fun NotAppliedSheet(pending: Boolean, note: String, canApply: Boolean, onDiscard: () -> Unit, onApply: () -> Unit, back: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val discardKey = remember { FocusRequester() }
    BackHandler(enabled = pending) { asking = true }
    Sheet(
        asking,
        onDismiss = { asking = false },
        entry = discardKey,
        footer = {
            Key(str(R.string.common_discard), Modifier.weight(1f).focusRequester(discardKey)) {
                asking = false
                onDiscard()
                back()
            }
            Key(str(R.string.common_apply), Modifier.weight(1f), primary = true, enabled = canApply) {
                asking = false
                onApply()
                back()
            }
        },
    ) {
        Title(str(R.string.gadget_not_applied))
        Note(note)
    }
}

// Whether a start has anything to start: storage needs a pick, tether a setup the backend takes
fun startable(fn: Fn) = when (fn) {
    Fn.STORAGE -> picks().isNotEmpty()
    Fn.TETHER -> tetherPlan().ready(Gadget.caps)
    Fn.HID -> true
}

// Whether the backend stops the switches: until it is known, and while it needs a fix other
// than an update
fun Backend?.holds() = this == null || (state != BackendState.READY && state != BackendState.UPDATE_AVAILABLE)

// Whether the kernel has the function at all; null caps (not read yet) counts as yes
fun Capabilities?.has(fn: Fn) = this == null || when (fn) {
    Fn.STORAGE -> massStorage != Probe.MISSING
    Fn.TETHER -> ncm != Probe.MISSING || rndis != Probe.MISSING
    Fn.HID -> hid != Probe.MISSING
}

// On means linked in the gadget: storage with every drive empty is still on, and `storage
// stop` is what turns it off
fun GadgetStatus?.isOn(fn: Fn) = this != null && when (fn) {
    Fn.STORAGE -> storage.isNotEmpty()
    Fn.TETHER -> tether != null
    Fn.HID -> hid.isNotEmpty()
}

// A drive the host may be running from: a replug then stops a system it booted from one
fun GadgetStatus?.drives() = this != null && bound && storage.any { it.file.isNotEmpty() }

/*
 * A row's two status lines: live facts while on, what the function does while off (the
 * switch already says off), why while the kernel lacks it, and the command while it runs.
 */
fun rowLines(fn: Fn, status: GadgetStatus?, caps: Capabilities?, busy: Busy?, picked: Boolean = false): Pair<String, String> {
    if (!caps.has(fn)) {
        return when (fn) {
            Fn.STORAGE -> str(R.string.gadget_row_no_storage) to "CONFIG_USB_CONFIGFS_MASS_STORAGE"
            Fn.TETHER -> str(R.string.gadget_row_no_tether) to "CONFIG_USB_CONFIGFS_NCM"
            Fn.HID -> str(R.string.gadget_row_no_hid) to "CONFIG_USB_CONFIGFS_F_HID"
        }
    }
    if (busy != null && fn in busy.fns) return str(if (busy.stopping) R.string.gadget_row_stopping else R.string.gadget_row_starting) to busy.typed
    // Picked, it says what it will start with, and that it has not
    if (picked) return pickedLine(fn) to str(R.string.gadget_row_not_started)
    val on = status.isOn(fn)
    return when (fn) {
        Fn.STORAGE -> if (on) {
            val luns = status!!.storage.filter { it.file.isNotEmpty() }.map { "LUN${it.lun} ${it.file.substringAfterLast('/')} · ${it.mode}" }
            if (luns.isEmpty()) plural(R.plurals.gadget_row_empty_drives, status.storage.size) to str(R.string.gadget_row_no_medium) else luns[0] to luns.drop(1).joinToString("  ")
        } else {
            str(R.string.gadget_row_storage_off_1) to str(R.string.gadget_row_storage_off_2)
        }
        Fn.TETHER -> {
            val t = status?.tether
            if (t == null) {
                str(R.string.gadget_row_tether_off_1) to str(R.string.gadget_row_tether_off_2)
            } else {
                val ip = t.address.substringBefore('/')
                val line1 = hostOf(t.address)?.let { "${t.function} $ip → .${it.substringAfterLast('.')}" } ?: "${t.function} ${t.iface}"
                val line2 = when {
                    t.gateway -> str(R.string.gadget_row_gateway, t.gatewayContainer).trimEnd()
                    !t.running -> str(R.string.gadget_row_no_network_side)
                    t.upstream.isNotEmpty() -> str(R.string.gadget_row_via, t.upstream)
                    else -> str(R.string.gadget_row_no_upstream)
                }
                line1 to line2
            }
        }
        Fn.HID -> if (on) {
            val node = { f: String -> status!!.hid.firstOrNull { it.function == f }?.node.orEmpty() }
            str(R.string.gadget_row_keyboard, node("keyboard")) to str(R.string.gadget_row_mouse, node("mouse"))
        } else {
            str(R.string.gadget_row_hid_off_1) to str(R.string.gadget_row_hid_off_2)
        }
    }
}

// The setup a picked function starts with, in a line
private fun pickedLine(fn: Fn): String = when (fn) {
    Fn.STORAGE -> picks().firstOrNull()?.let { "LUN${it.lun} ${it.path.substringAfterLast('/')} · ${it.mode}" } ?: str(R.string.gadget_row_storage_off_1)
    Fn.TETHER -> tetherPlan().let { p ->
        when {
            p.gateway -> str(R.string.gadget_row_gateway, p.container).trimEnd()
            !p.net -> str(R.string.gadget_row_no_network_side)
            else -> p.address.ifBlank { DEFAULT_ADDRESS }
        }
    }
    Fn.HID -> str(R.string.gadget_row_hid_off_1)
}

// An image set up for a LUN: the setup's `storage_lunN=MODE:PATH`
data class Pick(val lun: Int, val mode: String, val path: String) {
    val spec get() = "$mode:$path"
}

const val LUNS = 8

// The picks a setup holds, by LUN
fun picksOf(setup: Map<String, String>): List<Pick> = (0 until LUNS).mapNotNull { lun ->
    val spec = setup["storage_lun$lun"].orEmpty()
    val colon = spec.indexOf(':').takeIf { it > 0 } ?: return@mapNotNull null
    Pick(lun, spec.substring(0, colon), spec.substring(colon + 1))
}

fun picks() = picksOf(Gadget.setup)

fun setPick(pick: Pick) = Gadget.set("storage_lun${pick.lun}" to pick.spec)

fun dropPick(lun: Int) = Gadget.set("storage_lun$lun" to "")

/*
 * What Tether sets up for the next start, as the setup's `tether_*` keys read: the function is
 * null for the profile's; a gateway is a container's name; an empty address, DNS or upstream
 * leaves it to the profile; [net] false is --no-net.
 */
data class TetherPlan(
    val function: String? = null,
    val container: String = "",
    // Empty is the container's usb0, as tether.c takes it
    val iface: String = "",
    val address: String = "",
    val dns: String = "",
    val upstream: String = "",
    val net: Boolean = true,
) {
    val gateway get() = container.isNotEmpty()

    // Whether the backend takes it as it stands, so a start cannot fail on the setup itself
    // (--no-net sends none of the network fields, so they cannot stop it; NAT needs the kernel's)
    fun ready(caps: Capabilities?) = when {
        gateway -> iface.isBlank() || validIface(iface)
        !net -> true
        else -> caps.natOk() && (address.isBlank() || validAddress(address)) && (dns.isBlank() || validDns(dns)) && (upstream.isBlank() || validIface(upstream))
    }

    // The setup's keys for it
    fun keys() = listOf(
        "tether_function" to function.orEmpty(),
        "tether_gateway" to container,
        "tether_gateway_iface" to iface.trim(),
        "tether_address" to address.trim(),
        "tether_dns" to dns.trim(),
        "tether_upstream" to upstream.trim(),
        "tether_net" to if (net) "1" else "0",
    )
}

fun tetherPlanOf(setup: Map<String, String>) = TetherPlan(
    function = setup["tether_function"]?.ifEmpty { null },
    container = setup["tether_gateway"].orEmpty(),
    iface = setup["tether_gateway_iface"].orEmpty(),
    address = setup["tether_address"].orEmpty(),
    dns = setup["tether_dns"].orEmpty(),
    upstream = setup["tether_upstream"].orEmpty(),
    net = setup["tether_net"] != "0",
)

fun tetherPlan() = tetherPlanOf(Gadget.setup)

fun setPlan(next: TetherPlan) = Gadget.set(*next.keys().toTypedArray())

const val DEFAULT_ADDRESS = "192.168.42.129/24"

// Whether this kernel can run NCM: missing, or unsafe as Samsung's f_ncm is, means RNDIS
fun Capabilities?.ncmOk() = this == null || ncm == Probe.OK

// RNDIS left GKI after 5.10, so a kernel can have NCM alone
fun Capabilities?.rndisOk() = this == null || rndis != Probe.MISSING

// Whether the kernel can NAT at all; without it only --no-net and a gateway start
fun Capabilities?.natOk() = this == null || nat != Probe.MISSING

// The function a start brings up: Tether's pick, else the profile's, else NCM, and the other
// one where the kernel cannot run it (the backend falls back from NCM the same way, tether.c)
fun tetherFunction(plan: TetherPlan, profile: Map<String, String>, caps: Capabilities?): String {
    val wanted = plan.function ?: profile["tether_function"] ?: "ncm"
    return when {
        wanted == "ncm" && !caps.ncmOk() -> "rndis"
        wanted == "rndis" && !caps.rndisOk() && caps.ncmOk() -> "ncm"
        else -> wanted
    }
}

private val OCTET = Regex("0|[1-9][0-9]?|1[0-9]{2}|2[0-4][0-9]|25[0-5]")

// An IPv4 address as inet_pton reads it: four decimal octets, no leading zeros
fun validIp(s: String) = s.split('.').let { p -> p.size == 4 && p.all { OCTET.matches(it) } }

// As tether.c's parse_address: a host address with a /8 to /30 prefix (24 when left out)
fun validAddress(cidr: String) = hostOf(cidr.trim()) != null

// As config.c's ua_valid_dns: IPv4 addresses, comma-separated, in the 127 characters its field holds
fun validDns(s: String) = s.trim().length <= 127 && s.split(',').filter { it.isNotEmpty() }.let { p -> p.isNotEmpty() && p.all { validIp(it.trim()) } }

// An interface name the kernel takes, as dev_valid_name: 1 to 15 characters, not . or .., no
// slash, colon or space
fun validIface(s: String) = s.trim().let { n -> n.length in 1..15 && n != "." && n != ".." && n.none { it == '/' || it == ':' || it.isWhitespace() } }

// What an interface field keeps as it is typed or pasted: Droidspaces' ifaceNameInput, ASCII only
fun ifaceInput(s: String) = s.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "_-." }.take(15)

// What a USB string field keeps: config.c's printable ASCII, without the '#' it reads as a comment
fun usbText(s: String) = s.filter { it in ' '..'~' && it != '#' }.take(126)

/*
 * Identity's pick: the profile the screen has chosen, a canonical path, or null for the built-in
 * defaults; and whether the running profile's file was edited since it was set. Not stored: the
 * backend's link is what persists, and [chosen] starts at it.
 */
object IdentitySetup {
    // From the cached profile, so the first frame picks what was last seen in force
    var chosen by mutableStateOf(activeProfile(Cache.profile))
    var edited by mutableStateOf(false)

    // The running profile's file as it was before an edit made while bound, for Discard
    var undo: Pair<String, String>? = null

    // Discard's write outlives the screen, which Back leaves at once
    fun restore(path: String, text: String) {
        Gadget.scope.launch { com.usbarsenal.app.backend.writeText(path, text) }
    }
}

// The profile `identity show` says is in force; null for the built-in defaults
fun activeProfile(profile: Map<String, String>): String? = profile["profile"]?.ifEmpty { null }

// The name Settings shows for it: the file's, without .conf
fun profileName(profile: Map<String, String>) = activeProfile(profile)?.substringAfterLast('/')?.removeSuffix(".conf") ?: str(R.string.common_built_in)

// A pick waits only while the host sees the gadget: otherwise it is set at once, with no replug
fun identityPending(bound: Boolean, chosen: String?, active: String?, edited: Boolean) = bound && (chosen != active || edited)

const val DEFAULT_INTERVAL = 4

/*
 * HID's setup: the keyboard's poll interval exponent, 1 to 16 (4 is the kernel's 1 ms), as the
 * setup's `hid_interval` (0 there is the kernel's default). Speed and Natural scroll are the
 * trackpad's, app-side, in prefs.
 */
object HidSetup {
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        val p = context.getSharedPreferences("hid", Context.MODE_PRIVATE)
        prefs = p
        speed = p.getInt("speed", 4).coerceIn(1, 16)
        natural = p.getBoolean("natural", true)
    }

    val interval: Int get() = Gadget.setupValue("hid_interval").toIntOrNull()?.takeIf { it > 0 }?.coerceIn(1, 16) ?: DEFAULT_INTERVAL

    // This kernel keeps the stock 1 ms whatever is asked (no f_hid interval control); the
    // interval is then not a setting at all. A running keyboard shows it; before HID runs,
    // check's probe does (a backend older than the probe knows nothing until then)
    val fixed get() = keyboardFixed ?: Gadget.caps?.hidInterval?.let { it != Probe.OK } ?: false
    var keyboardFixed by mutableStateOf<Boolean?>(null)

    // The trackpad's speed in quarters: 4 is 1.0x, half a host pixel per pixel of drag
    var speed by mutableIntStateOf(4)
        private set

    // The wheel strip moves content with the finger, as a touchscreen does
    var natural by mutableStateOf(true)
        private set

    // The kernel's default is written as 0, so the file and what runs compare equal at 1 ms
    fun set(next: Int) = Gadget.set("hid_interval" to next.coerceIn(1, 16).let { if (it == DEFAULT_INTERVAL) "0" else "$it" })

    fun speed(next: Int) {
        speed = next.coerceIn(1, 16)
        prefs?.edit { putInt("speed", speed) }
    }

    fun natural(next: Boolean) {
        natural = next
        prefs?.edit { putBoolean("natural", next) }
    }
}

/*
 * Quacky's app-side setup, in prefs so it outlives a launch: the run speed (0 Normal, 1 Fast, 2
 * Ultra), the pace in ms, the host's keyboard layout, and the last .qk file edited with its
 * content, so the editor opens straight onto it with no flash while the folder is read. Unsaved
 * edits ride rememberSaveable.
 */
object QuackySetup {
    private var prefs: android.content.SharedPreferences? = null

    // Each speed's default pace in ms when the box is left empty: Normal 5, Fast 0, Ultra 0
    private val DEFAULT_PACE = intArrayOf(5, 0, 0)

    // quacky's --layout values, US (its default) first. The Options sheet shows them as segments,
    // which hold four; a fifth wants the sheet's rows instead
    val LAYOUTS = listOf("US", "DE")

    fun init(context: Context) {
        val p = context.getSharedPreferences("quacky", Context.MODE_PRIVATE)
        prefs = p
        mode = p.getInt("mode", 0).coerceIn(0, 2)
        // runCatching tolerates an older build's Int under this key; the next change rewrites it
        pace = runCatching { p.getString("pace", "") }.getOrNull() ?: ""
        layout = p.getString("layout", null)?.takeIf { it in LAYOUTS } ?: LAYOUTS[0]
        file = p.getString("file", "") ?: ""
        text = p.getString("text", "") ?: ""
    }

    // 0 Normal, 1 Fast, 2 Ultra
    var mode by mutableIntStateOf(0)
        private set

    // The pace the user typed, or empty to take the speed's default; the box shows this with the
    // default as its placeholder, and a run uses effectivePace
    var pace by mutableStateOf("")
        private set

    var layout by mutableStateOf(LAYOUTS[0])
        private set

    val defaultPace get() = DEFAULT_PACE[mode]
    val effectivePace get() = pace.trim().toIntOrNull()?.coerceIn(0, 999) ?: defaultPace

    // The last file edited and its content, cached so the next launch opens onto it
    var file by mutableStateOf("")
        private set

    var text by mutableStateOf("")
        private set

    // Switching speed clears the override, so the new speed's default shows again
    fun mode(next: Int) {
        mode = next.coerceIn(0, 2)
        pace = ""
        prefs?.edit {
            putInt("mode", mode)
            putString("pace", "")
        }
    }

    fun pace(next: String) {
        pace = next.filter(Char::isDigit).take(3)
        prefs?.edit { putString("pace", pace) }
    }

    fun layout(next: String) {
        layout = next
        prefs?.edit { putString("layout", layout) }
    }

    fun open(name: String, content: String) {
        file = name
        text = content
        prefs?.edit {
            putString("file", name)
            putString("text", content)
        }
    }
}

/*
 * The address the phone offers the host for its own CIDR, as tether.c picks it: the next one,
 * or the one before when the next is the broadcast. Null for no address (gateway, --no-net).
 */
fun hostOf(cidr: String): String? {
    val addr = cidr.substringBefore('/')
    if (!validIp(addr)) return null
    // No prefix is a /24, as parse_address takes it
    val prefix = (if ('/' in cidr) cidr.substringAfter('/').toIntOrNull() else 24)?.takeIf { it in 8..30 } ?: return null
    val n = addr.split('.').fold(0L) { a, b -> a * 256 + b.toLong() }
    val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
    val net = n and mask
    val bcast = net or (mask.inv() and 0xffffffffL)
    // The phone cannot be the network or the broadcast, and the host's offer cannot be the network
    val offer = if (n + 1 < bcast) n + 1 else n - 1
    if (n == net || n == bcast || offer == net) return null
    return (3 downTo 0).joinToString(".") { "${(offer shr (8 * it)) and 0xff}" }
}
