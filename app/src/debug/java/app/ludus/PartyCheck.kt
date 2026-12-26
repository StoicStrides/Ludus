package app.ludus

import android.app.Activity
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.ludus.core.Game
import app.ludus.core.Streams

/** Three copies of Ludus's model in one app: a host and two guests. The encryption is real, and only the radio is pretend. */
class PartyCheck : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var open: Pair<Found, (Streams) -> Unit>? = null
    private val links = ArrayList<LocalSocket>()
    private var broken = false
    private val phones = ArrayList<Phone>()

    private inner class Phone : Radio {
        var looking: ((List<Found>) -> Unit)? = null
        init { phones += this }
        override fun host(number: Int, onGuest: (Streams) -> Unit) { open = Found("t$number", number) to onGuest; hear() }
        override fun look(onGames: (List<Found>) -> Unit) { looking = onGames; hear() }
        fun hear() { main.post { for (p in phones) if (!broken) p.looking?.invoke(listOfNotNull(open?.first)) } }
        override fun join(game: Found, onDone: (Streams?) -> Unit) {
            looking = null
            val there = open?.takeIf { !broken } ?: return onDone(null)
            val name = "ludus-check-${links.size}"
            val door = LocalServerSocket(name)
            val near = LocalSocket().apply { connect(LocalSocketAddress(name)) }
            val far = door.accept()
            door.close()
            links += far
            there.second(far.streams())
            onDone(near.streams())
        }
        override fun rest() { looking = null }
    }

    private fun LocalSocket.streams() = Streams(inputStream, outputStream) { runCatching { shutdownInput() }; runCatching { shutdownOutput() }; close() }

    private fun wait(what: String, seconds: Int, then: () -> Unit, until: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000L
        fun look() {
            if (until()) { Log.i("Party", "ok: $what"); then() } else if (System.currentTimeMillis() > end) Log.e("Party", "FAILED: $what") else main.postDelayed(::look, 100)
        }
        look()
    }

    /** Joins a table whose host has [file], gets it across with a dropped connection in the middle, and hands it to Android. */
    private fun update(file: java.io.File) {
        val new = packageManager.getPackageArchiveInfo(file.path, 0)!!
        val apk = file.readBytes()
        val radio = Phone()
        var hosted: app.ludus.core.Host? = null
        val copy = app.ludus.core.Copy(new.longVersionCode.toInt(), apk.size) { from, n -> apk.copyOfRange(from, from + n) }
        val host = app.ludus.core.Host(42, "host", "Host", android.os.SystemClock::elapsedRealtime, copy = copy) {}
        hosted = host
        host.choose(Game.TASTE, emptySet())
        fun tick() { hosted?.tick(); main.postDelayed(::tick, 33) }
        tick()
        radio.host(42) { s -> app.ludus.core.Line(s, first = false, { main.post(it) }, {}, { l, m -> host.hear(l, m) }, { host.lost(it) }).start() }
        val guest = LudusModel(application, { Phone() }, Tor(application))
        val u = guest.updater
        guest.look()
        val began = System.currentTimeMillis()
        wait("the table can be seen", 20, {
            guest.join(guest.games[0])
            wait("the newer version is offered", 60, {
                u.get()
                wait("some of it has come across", 60, {
                    val some = u.got
                    links.last().let { runCatching { it.shutdownInput() }; runCatching { it.shutdownOutput() }; it.close() }
                    wait("it carries on after a break", 120, {
                        wait("all of it is here, and it's really ours", 240, {
                            Log.i("Party", "took ${(System.currentTimeMillis() - began) / 1000} s for ${apk.size} bytes")
                            u.install(this)
                        }) { u.state == Updater.State.READY }
                    }) { u.got > some }
                }) { u.got > 0.2f }
            }) { u.state == Updater.State.OFFERED && guest.step == Step.IN }
        }) { guest.games.isNotEmpty() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        android.os.StrictMode.setThreadPolicy(android.os.StrictMode.ThreadPolicy.LAX) // Only the pretend radio connects on this thread.
        intent.getStringExtra("update")?.let { return update(java.io.File(getExternalFilesDir(null), it)) }
        val host = LudusModel(application, { Phone() }, Tor(application))
        val a = LudusModel(application, { Phone() }, Tor(application))
        val b = LudusModel(application, { Phone() }, Tor(application))
        fun view() = host.view!!
        host.set(Game.RIOT)
        view().seats.filter { it.bot }.forEach { host.remove(it.key) }
        host.open(true)
        a.rename("Ann"); a.look()
        b.rename("Bob"); b.look()
        wait("both can see the table", 20, {
            a.join(a.games[0]); b.join(b.games[0])
            wait("both have sat down", 60, {
                check(host.start())
                wait("everyone has cards", 30, {
                    links.last().let { runCatching { it.shutdownInput() }; runCatching { it.shutdownOutput() }; it.close() }
                    broken = true
                    wait("one is missed, and knows it", 60, {
                        broken = false; phones.forEach { it.hear() }
                        wait("they get back to their own cards", 90, {
                            host.leave()
                            wait("closing the table tells everyone", 30, { Log.i("Party", "done") }) { a.step == Step.ENDED && b.step == Step.ENDED }
                        }) { view().seats.all { it.here } && a.step == Step.IN && b.step == Step.IN && b.view!!.show!!.mine!!.hand.isNotEmpty() }
                    }) { view().seats.any { !it.here } && (a.step == Step.LOST || b.step == Step.LOST) }
                }) { a.view?.show?.mine?.hand?.size == 7 && b.view?.show?.mine?.hand?.size == 7 }
            }) { view().seats.map { it.name }.containsAll(listOf("Ann", "Bob")) && a.step == Step.IN && b.step == Step.IN }
        }) { a.games.isNotEmpty() && b.games.isNotEmpty() }
    }
}
