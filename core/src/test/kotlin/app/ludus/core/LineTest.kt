package app.ludus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Real encrypted connections between a host and several guests, all in one place. */
class LineTest {
    private val jobs = LinkedBlockingQueue<() -> Unit>()
    private val main: (() -> Unit) -> Unit = { jobs.put(it) }
    private fun run(ms: Long, until: () -> Boolean): Boolean {
        val end = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < end) { jobs.poll(5, TimeUnit.MILLISECONDS)?.invoke(); if (until()) return true }
        return false
    }
    private fun Socket.streams() = Streams(getInputStream(), getOutputStream(), ::close)
    private fun ends(): Pair<Socket, Socket> = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { door ->
        val near = Socket(door.inetAddress, door.localPort).apply { tcpNoDelay = true }
        near to door.accept().apply { tcpNoDelay = true }
    }

    @Test fun `seven phones play over encrypted connections, and one drops out and comes back`() {
        var mine: View? = null
        val host = Host(10, "host", "Host", { System.nanoTime() / 1_000_000 }, Random(1)) { mine = it }
        host.haste = 0.02
        val views = HashMap<Int, View>()
        val sockets = HashMap<Int, Socket>()
        fun join(k: Int) {
            val (near, far) = ends()
            sockets[k] = near
            val guest = Guest("id$k", "Guest $k", onView = { views[k] = it }, onRefused = {})
            Line(far.streams(), false, main, {}, { l, m -> host.hear(l, m) }, { host.lost(it) }).start()
            Line(near.streams(), true, main, { guest.open(it) }, { l, m -> guest.hear(l, m) }, { guest.lost(it) }).start()
        }
        (1..7).forEach(::join)
        assertTrue("everyone's in", run(15_000) { mine!!.seats.size == 8 && views.size == 7 })
        host.choose(Game.CHEAT, emptySet())
        assertTrue(host.start())
        assertTrue(run(5_000) { host.tick(); views.values.all { it.show != null } })
        for ((k, v) in views) {
            val s = v.show!!
            assertEquals("Guest $k", v.seat(s.me)!!.name)
            assertTrue(s.mine!!.hand.all { it.face != Face.Back })
            assertTrue("nobody else's cards were even sent", s.places.filterIndexed { p, _ -> p != s.me }.all { p -> p.hand.all { it.face == Face.Back } })
        }
        val place = views[3]!!.show!!.me
        sockets[3]!!.close()
        assertTrue("they're missed", run(8_000) { host.tick(); mine!!.seat(place)?.here == false })
        val old = views.remove(3)
        join(3)
        assertTrue("and they're back", run(8_000) { host.tick(); mine!!.seat(place)?.here == true && views[3]?.show?.me == place })
        assertNotEquals(null, old)
        host.close()
    }

    @Test fun `what goes over the air can't be read`() {
        val (near, far) = ends()
        val sent = java.io.ByteArrayOutputStream()
        val out = near.getOutputStream()
        val tapped = Streams(near.getInputStream(), object : java.io.OutputStream() {
            override fun write(b: Int) { sent.write(b); out.write(b) }
            override fun write(b: ByteArray, o: Int, l: Int) { sent.write(b, o, l); out.write(b, o, l) }
        }, near::close)
        var heard: Message? = null
        Line(far.streams(), false, main, {}, { _, m -> heard = m }, {}).start()
        Line(tapped, true, main, { it.send(Message.Hello(VERSION, "secret-id", "Mabel")) }, { _, _ -> }, {}).start()
        assertTrue(run(8_000) { heard != null })
        assertEquals("Mabel", (heard as Message.Hello).name)
        val raw = sent.toByteArray().toString(Charsets.ISO_8859_1)
        assertTrue("Mabel" !in raw && "secret-id" !in raw)
        near.close(); far.close()
    }
}
