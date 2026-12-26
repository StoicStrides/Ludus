package app.ludus

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.ludus.core.Base32
import app.ludus.core.Code
import app.ludus.core.Far
import app.ludus.core.Friend
import app.ludus.core.Game
import app.ludus.core.Guest
import app.ludus.core.Guise
import app.ludus.core.Handshake
import app.ludus.core.Host
import app.ludus.core.Line
import app.ludus.core.Message
import app.ludus.core.Node
import app.ludus.core.Onion
import app.ludus.core.Streams
import app.ludus.core.View
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Ludus with somebody far away who only exists inside it, so that everything to do with friends can be looked at without
 * the internet. Once this phone's online, she asks to be friends, then sends an invitation to her own table.
 */
class FarCheck : ComponentActivity() {
    /** What goes in at one end comes out at the other. */
    private class Tube {
        private val bytes = java.util.concurrent.LinkedBlockingQueue<Int>()
        @Volatile private var gone = false
        fun shut() { gone = true; bytes.put(-1) }
        val input = object : java.io.InputStream() {
            override fun read(): Int { if (gone && bytes.isEmpty()) return -1; return bytes.take().also { if (it < 0) bytes.put(-1) } }
            override fun read(b: ByteArray, o: Int, l: Int): Int { if (l == 0) return 0; val x = read(); if (x < 0) return -1; b[o] = x.toByte(); var n = 1; while (n < l) { val y = bytes.peek() ?: break; if (y < 0) break; b[o + n++] = bytes.take().toByte() }; return n }
        }
        val output = object : java.io.OutputStream() { override fun write(b: Int) { if (gone) throw IOException("closed"); bytes.put(b and 255) } }
    }

    /** The whole of Tor, in one phone. */
    private object Net {
        val doors = ConcurrentHashMap<String, (Streams) -> Unit>()
        fun phone() = object : Node {
            override fun open(onProgress: (Int) -> Unit) { onProgress(100) }
            override fun close() = Unit
            override fun host(seed: ByteArray, onStreams: (Streams) -> Unit): AutoCloseable { val at = Onion.address(Onion.publicKey(seed)); doors[at] = onStreams; return AutoCloseable { doors.remove(at) } }
            override fun dial(address: String, seconds: Long, lane: Int): Streams {
                val door = doors[address]
                android.util.Log.i("FarCheck", "call to ${address.take(6)}: ${if (door == null) "nobody there" else "through"}")
                if (door == null) throw IOException("nobody there")
                val a = Tube(); val b = Tube()
                val near = Streams(b.input, a.output) { a.shut(); b.shut() }
                door(Streams(a.input, b.output) { a.shut(); b.shut() })
                return near
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())

    private inner class Mum : Far.Events {
        val seed = Handshake.random(32)
        val far = Far(seed, Base32.write(Onion.publicKey(seed)), Base32.write(Handshake.random(Code.TOKEN)), emptyList(), Net.phone(), { main.post(it) }, this, 2_000L..5_000L)
        var table: View? = null
        val host = Host(33, "mum", "Mabel", { android.os.SystemClock.elapsedRealtime() }, guise = Guise(4, 6)) { table = it }
        private fun here(open: Boolean) = Message.Here("Mabel", Guise(4, 6), 9, if (open) "TASTE" else "", if (open) 3 else 0, open = open)
        fun begin(code: String) {
            far.say(here(false)); far.add(code, "Sam"); far.open()
            host.choose(Game.TASTE, emptySet()); host.addBot(); host.addBot()
            fun tick() { host.tick(); main.postDelayed({ tick() }, 33) }
            tick()
        }
        private var asked = false
        override fun onChange() {
            val friend = far.friends.singleOrNull() ?: return
            android.util.Log.i("FarCheck", "Mum: waiting ${friend.waiting}, online ${far.online(friend.key)}, turned away ${far.stranger(friend.key)}, no ${friend.refused}")
            if (asked || friend.waiting || !far.online(friend.key)) return
            asked = true
            main.postDelayed({ far.table = true; far.say(here(true)); far.invite(friend.key, "TASTE") }, 6_000)
        }
        override fun onKeep() = Unit
        /** She always says yes, and sits straight down. */
        override fun onInvite(from: Friend, game: String) {
            val guest = Guest("mum", "Mabel", Guise(4, 6), onView = {}, onRefused = {})
            far.visit(from.key) { s, _ -> if (s != null) Line(s, true, { main.post(it) }, { guest.open(it) }, { l, m -> guest.hear(l, m) }, { guest.lost(it) }, far = true).start() }
        }
        override fun onGuest(from: Friend, streams: Streams, rope: String?) { Line(streams, false, { main.post(it) }, {}, { l, m -> host.hear(l, m) }, { host.lost(it) }, far = true).start() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = LudusModel(application, { BleRadio(application, it) }, Net.phone())
        Mum().begin(model.friends.code)
        setContent { Dressed(model.choices.look) { LudusApp(model) } }
    }
}
