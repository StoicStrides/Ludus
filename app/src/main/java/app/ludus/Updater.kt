package app.ludus

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import app.ludus.core.Copy
import app.ludus.core.Message
import app.ludus.core.Update
import app.ludus.core.Wire
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.concurrent.thread

/**
 * Gets a newer Ludus from another player's phone, or gives them this one, over the same encrypted Bluetooth as the game.
 * Nothing's looked up anywhere, and nothing's installed without Android asking first. Call it all from the main thread.
 */
class Updater(private val context: Context, private val post: (() -> Unit) -> Unit) {
    enum class State { NONE, OFFERED, FETCHING, CHECKING, READY, BAD }

    var state by mutableStateOf(State.NONE)
        private set
    /** How much of it has arrived, from 0 to 1. */
    var got by mutableFloatStateOf(0f)
        private set
    /** How much of this phone's copy somebody else has taken, or -1 if nobody's asked. */
    var given by mutableFloatStateOf(-1f)
        private set
    var size = 0
        private set

    private val packages = context.packageManager
    private val dir = File(context.filesDir, "updates")
    private val mine: PackageInfo = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    private val app: File? = mine.applicationInfo?.takeIf { it.splitSourceDirs.isNullOrEmpty() }?.sourceDir?.let(::File)?.takeIf { it.canRead() }

    /** What this phone can give away. An app that was installed in several parts can't be passed on as one file. */
    val copy = Copy(mine.longVersionCode.toInt(), app?.length()?.toInt() ?: 0) { from, n ->
        given = (from + n) / app!!.length().toFloat()
        RandomAccessFile(app, "r").use { f -> f.seek(from.toLong()); ByteArray(n).also(f::readFully) }
    }

    private var wire: Wire? = null
    private var fetch: Update.Fetch? = null
    private var out: FileOutputStream? = null
    private var ready: File? = null

    init {
        // One that was fetched but never installed is still good, and anything else is rubbish.
        for (file in dir.listFiles().orEmpty()) {
            if (file.name.endsWith(".apk") && ready == null && trouble(file, null) == null) { ready = file; state = State.READY } else file.delete()
        }
    }

    /** Whether there's a game on, which comes first. */
    var playing = false
        set(value) { field = value; fetch?.ahead = ahead(wire) }
    /** Several ways there can each carry some, and then no card has to wait behind them either. */
    private fun ahead(from: Wire?) = if (from is app.ludus.core.Rope) (if (playing) 4 else 20) else if (playing) 1 else Update.AHEAD

    /** Another phone says what it's got. */
    fun offered(from: Wire, it: Message.Other) {
        if (it.build <= copy.build || it.size !in 1..Update.MOST || state == State.READY || state == State.CHECKING) return
        wire = from
        val going = fetch
        if (going != null && going.build == it.build && going.size == it.size) { state = State.FETCHING; return going.begin(from::send) }
        drop()
        size = it.size
        fetch = Update.Fetch(it.build, it.size) { bytes -> out?.write(bytes) }.also { f -> f.ahead = ahead(from) }
        state = State.OFFERED
    }

    fun get() {
        val f = fetch ?: return
        val w = wire ?: return
        if (state != State.OFFERED) return
        dir.mkdirs()
        out = FileOutputStream(part(f.build))
        got = 0f
        state = State.FETCHING
        f.begin(w::send)
    }

    fun piece(from: Wire, it: Message.Piece) {
        val f = fetch ?: return
        if (from !== wire || state != State.FETCHING || !f.take(it, from::send)) return
        got = f.got / f.size.toFloat()
        if (!f.done) return
        out?.close(); out = null
        state = State.CHECKING
        thread(name = "ludus-check") {
            val file = part(f.build)
            val wrong = trouble(file, f.build)
            val done = File(dir, "ludus-${f.build}.apk")
            val ok = wrong == null && file.renameTo(done)
            if (!ok) file.delete()
            post { fetch = null; if (ok) { ready = done; state = State.READY } else state = State.BAD }
        }
    }

    /** The other phone has gone. What's here already is kept, in case it comes back. */
    fun lost(from: Wire) { if (from === wire) { wire = null; if (state == State.OFFERED) { drop(); state = State.NONE } } }
    val waiting: Boolean get() = state == State.FETCHING && wire == null

    /** Nobody's being given anything any more. */
    fun rest() { given = -1f; wire = null; if (state == State.OFFERED || state == State.BAD) { drop(); state = State.NONE } }

    private fun drop() { out?.close(); out = null; fetch?.let { part(it.build).delete() }; fetch = null }
    private fun part(build: Int) = File(dir, "ludus-$build.part")

    /** Says what's wrong with a file, or null if it's really a newer Ludus that was signed with the same key as this one. */
    private fun trouble(file: File, build: Int?): String? {
        val new = runCatching { packages.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) }.getOrNull() ?: return "not an app"
        if (new.packageName != context.packageName) return "a different app"
        if (new.longVersionCode <= mine.longVersionCode || build != null && new.longVersionCode != build.toLong()) return "not the version it should be"
        // Some versions of Android can't read this from a file. The installer always checks it as well.
        val signed = signers(new)
        return if (signed.isNotEmpty() && signed != signers(mine)) "signed by someone else" else null
    }

    private fun signers(info: PackageInfo) = info.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()

    /** Hands it to Android, which asks before it does anything. */
    fun install(from: Context) {
        val file = ready ?: return
        from.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", file), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
