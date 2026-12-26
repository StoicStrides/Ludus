package app.ludus

import app.ludus.core.Act
import app.ludus.core.Base32
import app.ludus.core.Code
import app.ludus.core.Far
import app.ludus.core.Friend
import app.ludus.core.Game
import app.ludus.core.Guest
import app.ludus.core.Guise
import app.ludus.core.Handshake
import app.ludus.core.Host
import app.ludus.core.Message
import app.ludus.core.Onion
import app.ludus.core.Rope
import app.ludus.core.Streams
import app.ludus.core.Do
import app.ludus.core.Update
import app.ludus.core.Copy
import app.ludus.core.View
import net.freehaven.tor.control.TorControlConnection
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

/** Friends on three phones over real Tor, in a private network on this computer. See src/test/tor/network.py. */
class TorTest {
    private val jobs = LinkedBlockingQueue<() -> Unit>()
    private val main: (() -> Unit) -> Unit = { jobs.put(it) }
    private fun run(seconds: Long, each: () -> Unit = {}, until: () -> Boolean): Boolean {
        val end = System.nanoTime() + seconds * 1_000_000_000
        while (System.nanoTime() < end) { jobs.poll(5, TimeUnit.MILLISECONDS)?.invoke(); each(); if (until()) return true }
        return false
    }
    private fun timed(what: String, block: () -> Unit) { val t = System.nanoTime(); block(); println("TOR $what: ${(System.nanoTime() - t) / 100_000_000 / 10.0} s") }

    /** Everything that Ludus does with Tor, apart from starting it, which is Android's business. */
    private class Real(private val n: Int) : TorNode() {
        private val loop = InetAddress.getLoopbackAddress()
        override val port = 9100 + n
        private val connection by lazy { TorControlConnection(Socket(loop, 9200 + n)).apply { launchThread(true); authenticate(ByteArray(0)) } }
        @Synchronized public override fun control() = connection
        override fun dial(address: String, seconds: Long, lane: Int): Streams {
            val t = System.nanoTime()
            val got = runCatching { super.dial(address, seconds, lane) }
            println("TOR   call by $n: ${got.exceptionOrNull() ?: "through"} after ${(System.nanoTime() - t) / 100_000_000 / 10.0} s")
            return got.getOrThrow()
        }
        override fun door(onStreams: (Streams) -> Unit): Pair<String, AutoCloseable> {
            val d = ServerSocket(0, 8, loop)
            thread(isDaemon = true) { while (true) { val s = runCatching { d.accept() }.getOrNull() ?: break; onStreams(Streams(s.getInputStream(), s.getOutputStream(), s::close)) } }
            return "127.0.0.1:${d.localPort}" to d
        }
    }

    private inner class Person(val name: String, n: Int) : Far.Events {
        val seed = Handshake.random(32)
        val key = Base32.write(Onion.publicKey(seed))
        val invites = ArrayList<String>()
        val guests = ArrayList<Pair<Streams, String>>()
        val far = Far(seed, key, Base32.write(Handshake.random(Code.TOKEN)), emptyList<Friend>(), Real(n), main, this).also { it.say(Message.Here(name, Guise(n, n), 9)) }
        override fun onChange() = Unit
        override fun onKeep() = Unit
        override fun onInvite(from: Friend, game: String) { invites += "${from.name} $game" }
        override fun onGuest(from: Friend, streams: Streams, rope: String?) { guests += streams to from.key + rope }
        fun sees(o: Person) = far.online(o.key) && far.friends.any { it.key == o.key && !it.waiting }
    }

    @Test fun `three phones make friends and play over real Tor`() {
        assumeTrue(System.getenv("LUDUS_TOR_NET") != null)
        val (dave, sam, nan) = listOf("Dave", "Sam", "Nan").mapIndexed { i, s -> Person(s, i) }
        val all = listOf(dave, sam, nan)
        sam.far.add(dave.far.code, "Dad"); nan.far.add(dave.far.code, "Our Dave")
        timed("connected") { all.forEach { it.far.open() }; assertTrue(run(120) { all.all { it.far.percent == 100 } }) }
        timed("both asked to be friends") { assertTrue(run(180) { dave.far.requests.size == 2 }) }
        dave.far.requests.toList().forEach { dave.far.answer(it.key, true, "real ${it.name}") }
        timed("and are") { assertTrue(run(60) { dave.sees(sam) && dave.sees(nan) && sam.sees(dave) && nan.sees(dave) }) }

        val app = Random.nextBytes(1_500_000)
        var mine: View? = null
        val host = Host(10, "dave", "Dave", { System.nanoTime() / 1_000_000 }, copy = Copy(9, app.size) { at, n -> app.copyOfRange(at, at + n) }) { mine = it }
        dave.far.table = true
        dave.far.invite(sam.key, "RIOT"); dave.far.invite(nan.key, "RIOT")
        timed("invited") { assertTrue(run(30) { sam.invites == listOf("Dave RIOT") && nan.invites == listOf("Dave RIOT") }) }

        val ropes = HashMap<String, Rope>()
        val views = HashMap<String, View>()
        val seats = HashMap<String, Guest>()
        val got = java.io.ByteArrayOutputStream()
        // Nan has an older Ludus, so she can get Dave's while they're at it.
        val fetch = Update.Fetch(9, app.size) { got.write(it) }.apply { ahead = 1 }
        fun sit(p: Person) {
            val g = seats.getOrPut(p.name) {
                Guest(p.key.take(8), p.name, copy = Copy(if (p === nan) 8 else 9, 10), onNewer = { w, _ -> fetch.begin(w::send) }, onPiece = { w, x -> fetch.take(x, w::send) }, onView = { views[p.name] = it }, onRefused = {})
            }
            val id = Handshake.random(16)
            Rope(main, { g.open(it) }, { r, m -> g.hear(r, m) }, { g.lost(it); views.remove(p.name) }, dial = { done -> p.far.visit(dave.key, id, done) }).start()
        }
        val each = {
            while (dave.guests.isNotEmpty()) { val (s, id) = dave.guests.removeAt(0); ropes.getOrPut(id) { Rope(main, {}, { r, m -> host.hear(r, m) }, { host.lost(it) }).also { it.start() } }.add(s) }
            host.tick()
        }
        timed("sat down") { sit(sam); sit(nan); assertTrue(run(90, each) { mine!!.seats.size == 3 && views.size == 2 }) }
        host.choose(Game.RIOT, emptySet())
        assertTrue(host.start())
        assertTrue(run(30, each) { views.values.count { it.show != null } == 2 })
        // How long it takes from somebody playing a card until they see it land.
        val times = ArrayList<Long>()
        val since = HashMap<String, Pair<Long, Int>>()
        assertTrue("they all get to play", run(240, {
            each()
            for ((who, v) in views.toMap()) v.show?.let { s ->
                val what = s.playable.firstOrNull()?.let { Act(s.play, listOf(it), if (it in s.asks) 1 else -1) } ?: s.buttons.firstOrNull { it.act == Do.DRAW || it.act == Do.PASS }?.let { Act(it.act) }
                val waiting = since[who]
                if (waiting != null && (s.turn != s.me || s.round != waiting.second || System.nanoTime() - waiting.first > 8_000_000_000)) { since.remove(who); times += (System.nanoTime() - waiting.first) / 1_000_000 }
                if (s.turn == s.me && what != null && who !in since) { since[who] = System.nanoTime() to s.round; seats[who]!!.act(what) }
            }
            mine!!.show?.let { s -> if (s.turn == s.me) { val c = s.playable.firstOrNull(); host.act(if (c != null) Act(s.play, listOf(c), if (c in s.asks) 1 else -1) else Act(s.buttons.firstOrNull()?.act ?: Do.PASS)) } }
        }) { times.size >= 24 || mine!!.show?.over == true })
        println("TOR a card landed after ${times.sorted().let { "${it[it.size / 2]} ms, or ${it.last()} at worst" }}, over ${times.size}")
        assertTrue(mine!!.seats.all { it.here })
        timed("a new Ludus passed across") { assertTrue(run(200, each) { fetch.done }) }
        assertArrayEquals(app, got.toByteArray())
        assertEquals(3, mine!!.seats.count { it.here })
        host.close()
        all.forEach { it.far.close() }
        run(3) { false }
    }
}
