package app.ludus

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ludus.core.Far
import app.ludus.core.Friend
import app.ludus.core.Knock
import app.ludus.core.Message
import app.ludus.core.Node
import app.ludus.core.Streams

/** A friend, and how they're getting on. */
data class Pal(val friend: Friend, val online: Boolean, val here: Message.Here?, val invited: Boolean, val stranger: Boolean) {
    val key: String get() = friend.key
    /** What they're called in games. Until they've been heard from there's nothing else to go on. */
    val name: String get() = friend.name.ifEmpty { friend.real.ifEmpty { "Somebody new" } }
}

/**
 * The people on this phone's list, for the screens. Nothing here touches the internet until [go], which only ever happens
 * because somebody asked for it.
 */
class Friends(app: Application, private val store: Store, node: Node, post: (() -> Unit) -> Unit, private val onGuest: (Friend, Streams, String?) -> Unit, private val onMoved: () -> Unit) : Far.Events {
    data class Invite(val from: Friend, val game: String)

    var list by mutableStateOf(emptyList<Pal>())
        private set
    var requests by mutableStateOf(emptyList<Far.Request>())
        private set
    var online by mutableStateOf(false)
        private set
    /** How far the way out is, up to 100. */
    var percent by mutableStateOf(0)
        private set
    var invite by mutableStateOf<Invite?>(null)
        private set
    var code by mutableStateOf("")
        private set

    val far: Far = store.me().let { Far(Far.unhex(it.seed), it.key, it.token, store.friends, node, post, this) }

    init { onChange() }

    override fun onChange() {
        online = far.open
        percent = far.percent
        requests = far.requests
        code = far.code
        list = far.friends.map { Pal(it, far.online(it.key) && !it.waiting, far.here(it.key), far.invited(it.key), far.stranger(it.key)) }
            .sortedWith(compareBy({ !it.online }, { it.friend.waiting }, { it.name.lowercase() }))
        // Their table's gone, so there's nothing left to go to.
        invite?.let { i -> if (far.friends.none { it.key == i.from.key } || far.here(i.from.key)?.open == false) invite = null }
    }

    override fun onKeep() { store.friends = far.friends; store.token = far.token }
    override fun onInvite(from: Friend, game: String) { invite = Invite(from, game); Feel.arrive() }
    override fun onGuest(from: Friend, streams: Streams, rope: String?) = onGuest.invoke(from, streams, rope)
    fun decline() { invite = null }

    /** Goes online, or stops. */
    fun go(yes: Boolean) {
        if (yes == far.open) return
        if (yes) { watch(); far.open() } else { unwatch(); far.close(); invite = null }
    }

    /** Ludus is on the screen again. It may have been asleep, so see who's still there. */
    fun back() { if (far.open) far.hurry() }

    fun visit(key: String, rope: ByteArray? = null, onDone: (Streams?, Knock.Reply?) -> Unit) = far.visit(key, rope, onDone)

    // --- Changing networks, like from Wi-Fi to mobile data, which Tor doesn't notice by itself ---

    private val networks = app.getSystemService(ConnectivityManager::class.java)
    private var watching: ConnectivityManager.NetworkCallback? = null
    private var on: Network? = null

    private fun watch() {
        if (watching != null) return
        on = networks?.activeNetwork
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                val before = on
                on = n
                if (before == n || !far.open) return
                far.moved()
                onMoved()
            }
        }
        watching = watch
        runCatching { networks?.registerDefaultNetworkCallback(watch, Handler(Looper.getMainLooper())) }.onFailure { watching = null }
    }

    private fun unwatch() {
        watching?.let { w -> runCatching { networks?.unregisterNetworkCallback(w) } }
        watching = null
    }
}
