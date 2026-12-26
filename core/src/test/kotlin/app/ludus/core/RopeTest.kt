package app.ludus.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

/** Several ways to the same phone, each as slow and unreliable as Tor can be. */
class RopeTest {
    private val jobs = LinkedBlockingQueue<() -> Unit>()
    private val main: (() -> Unit) -> Unit = { jobs.put(it) }
    private fun run(ms: Long, each: () -> Unit = {}, until: () -> Boolean): Boolean {
        val end = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < end) { jobs.poll(2, TimeUnit.MILLISECONDS)?.invoke(); each(); if (until()) return true }
        return false
    }

    /** One way there. [lag] is for each direction, and nothing gets through while it's [stuck]. */
    private class Way(var lag: Long) {
        @Volatile var stuck = false
        val sockets = CopyOnWriteArrayList<Socket>()
        var carried = 0L
        fun ends(): Pair<Streams, Streams> = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { d ->
            val a = Socket(d.inetAddress, d.localPort); val b = d.accept()
            a.tcpNoDelay = true; b.tcpNoDelay = true
            sockets += a; sockets += b
            slow(a) to slow(b)
        }
        fun cut() = sockets.forEach { runCatching { it.close() } }
        private fun slow(s: Socket): Streams {
            val q = LinkedBlockingQueue<Pair<Long, ByteArray>>()
            thread(isDaemon = true) { runCatching { while (true) { val (at, b) = q.take(); val w = (at - System.nanoTime()) / 1_000_000; if (w > 0) Thread.sleep(w); while (stuck) Thread.sleep(5); s.getOutputStream().write(b) } } }
            return Streams(s.getInputStream(), object : java.io.OutputStream() {
                override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                override fun write(b: ByteArray, o: Int, l: Int) { if (s.isClosed) throw IOException("closed"); carried += l; q.put(System.nanoTime() + lag * 1_000_000 to b.copyOfRange(o, o + l)) }
            }, s::close)
        }
    }

    /** Two ends of a rope over whatever ways [next] comes up with. */
    private inner class Pair2(val patience: Long = 25_000, val next: () -> Way?) {
        val ways = ArrayList<Way>()
        val heardByHost = ArrayList<Message>(); val heardByGuest = ArrayList<Message>()
        var hostGone = 0; var guestGone = 0; var opened = 0
        val host = Rope(main, {}, { _, m -> heardByHost += m }, { hostGone++ }, patienceMs = patience)
        val guest = Rope(main, { opened++ }, { _, m -> heardByGuest += m }, { guestGone++ }, dial = { done ->
            val w = next()
            // Getting there takes a while.
            Pipe.timer.schedule({ main { if (w == null) done(null, null) else { ways += w; val (a, b) = w.ends(); host.add(b); done(a, Knock.Reply.WELCOME) } } }, 30, TimeUnit.MILLISECONDS)
        }, patienceMs = patience)
        init { host.start(); guest.start() }
    }

    private fun stamps(l: List<Message>) = l.map { (it as Message.Ping).stamp }

    @Test fun `everything arrives once and in order, whatever happens to the strands`() {
        val r = Random(5)
        val p = Pair2 { Way(5 + r.nextLong(60)) }
        assertTrue(run(5_000) { p.opened == 1 })
        var n = 0L; var at = System.nanoTime()
        assertTrue(run(40_000, {
            if (n < 1_500 && System.nanoTime() > at) {
                at = System.nanoTime() + 3_000_000
                p.guest.send(Message.Ping(n)); p.host.send(Message.Ping(n)); n++
                if (n % 90 == 0L) p.ways.filter { w -> w.sockets.none { it.isClosed } }.randomOrNull(r)?.cut()
                if (n % 130 == 0L) p.ways.filter { w -> w.sockets.none { it.isClosed } }.randomOrNull(r)?.let { it.stuck = true }
                if (n == 700L) p.ways.forEach { it.cut() }
            }
        }) { n == 1_500L && p.heardByHost.size >= 1_500 && p.heardByGuest.size >= 1_500 })
        assertEquals((0L until 1_500L).toList(), stamps(p.heardByHost))
        assertEquals((0L until 1_500L).toList(), stamps(p.heardByGuest))
        assertEquals(0, p.hostGone + p.guestGone)
        p.guest.close()
        assertTrue(run(4_000) { p.hostGone == 1 && p.guestGone == 1 })
    }

    @Test fun `the quickest ways are the ones that get used, and slow ones are swapped`() {
        val lags = ArrayDeque(listOf(500L, 420L, 450L, 480L, 60L, 470L, 80L, 90L, 100L))
        val p = Pair2 { Way(lags.removeFirstOrNull() ?: 70L) }
        assertTrue(run(5_000) { p.opened == 1 })
        assertTrue("it finds a quick one", run(45_000) { p.guest.quickest in 0..200 && p.guest.strands >= 4 })
        run(3_500) { false }
        val before = p.ways.map { it.carried }
        val t = System.nanoTime()
        p.guest.send(Message.Ping(1))
        assertTrue(run(3_000) { p.heardByHost.isNotEmpty() })
        assertTrue("and uses it", (System.nanoTime() - t) / 1_000_000 < 200)
        repeat(20) { p.host.send(Message.Table(View(1, "a", "b", List(8) { Seat("k$it", "Somebody $it") }))) }
        assertTrue(run(4_000) { p.heardByGuest.size == 20 })
        val used = p.ways.indices.count { p.ways[it].carried - (before.getOrNull(it) ?: 0) > 4_000 }
        assertTrue("two of them carry it, not all ($used)", used in 1..3)
    }

    @Test fun `one that goes quiet doesn't hold anything up`() {
        val p = Pair2 { Way(20) }
        assertTrue(run(5_000) { p.guest.strands == 4 })
        run(2_500) { false }
        // The two that it's using, both at once, without either of them closing.
        p.ways.take(3).forEach { it.stuck = true }
        val t = System.nanoTime()
        for (n in 0L until 10L) p.host.send(Message.Ping(n))
        assertTrue(run(6_000) { p.heardByGuest.size == 10 })
        val took = (System.nanoTime() - t) / 1_000_000
        assertTrue("$took ms", took < 2_500)
        assertEquals((0L until 10L).toList(), stamps(p.heardByGuest))
    }

    @Test fun `it survives having no strands at all, but not for ever`() {
        var on = true
        val p = Pair2(4_000) { if (on) Way(15) else null }
        assertTrue(run(5_000) { p.guest.strands == 4 })
        on = false
        p.guest.cut(); p.host.cut()
        assertTrue(run(2_000) { p.guest.strands == 0 })
        for (n in 0L until 5L) { p.host.send(Message.Ping(n)); p.guest.send(Message.Ping(n)) }
        run(1_000) { false }
        on = true
        assertTrue("it picks up where it was", run(5_000) { p.heardByGuest.size == 5 && p.heardByHost.size == 5 })
        assertEquals(1, p.opened)
        on = false
        p.guest.cut(); p.host.cut()
        assertTrue(run(9_000) { p.hostGone == 1 && p.guestGone == 1 })
    }

    @Test fun `a new Ludus is shared out between them, and nothing's missing`() {
        val r = Random(2)
        val p = Pair2 { Way(20 + r.nextLong(40)) }
        assertTrue(run(5_000) { p.guest.strands == 4 })
        val app = Random.nextBytes(3_000_000)
        val copy = Copy(9, app.size) { at, n -> app.copyOfRange(at, at + n) }
        val got = java.io.ByteArrayOutputStream()
        val fetch = Update.Fetch(9, app.size) { got.write(it) }
        var heard = 0
        fetch.begin(p.guest::send)
        assertTrue(run(40_000, {
            while (p.heardByHost.isNotEmpty()) copy.answer(p.heardByHost.removeAt(0) as Message.Want)?.let(p.host::send)
            while (p.heardByGuest.isNotEmpty()) { fetch.take(p.heardByGuest.removeAt(0) as Message.Piece, p.guest::send); if (heard++ == 60) p.ways.first { w -> w.sockets.none { it.isClosed } }.cut() }
        }) { fetch.done })
        assertArrayEquals(app, got.toByteArray())
        assertTrue("each piece only went one way", p.ways.sumOf { it.carried } < app.size * 1.35)
        assertTrue("and they all did some of it", p.ways.count { it.carried > 200_000 } >= 3)
    }

    @Test fun `cards don't wait for a new Ludus`() {
        val p = Pair2 { Way(30) }
        assertTrue(run(5_000) { p.guest.strands == 4 })
        run(2_500) { false }
        // A piece that's stuck, and a card straight after it.
        p.ways.forEach { it.lag = 700 }
        p.host.send(Message.Piece(0, ByteArray(16_000)))
        p.ways.forEach { it.lag = 30 }
        val t = System.nanoTime()
        p.host.send(Message.Ping(1))
        assertTrue(run(3_000) { p.heardByGuest.any { it is Message.Ping } })
        assertTrue("$t", p.heardByGuest.none { it is Message.Piece })
        assertTrue(run(4_000) { p.heardByGuest.any { it is Message.Piece } })
    }

    @Test fun `what was said last still arrives before it closes`() {
        val p = Pair2 { Way(40) }
        assertTrue(run(5_000) { p.guest.strands >= 2 })
        for (n in 0L until 30L) p.host.send(Message.Ping(n))
        p.host.close()
        assertTrue(run(4_000) { p.guestGone == 1 && p.hostGone == 1 })
        assertEquals(30, p.heardByGuest.size)
    }

    @Test fun `it gives up if there's no way there to begin with`() {
        val p = Pair2 { null }
        assertTrue(run(3_000) { p.guestGone == 1 })
        assertEquals(0, p.opened)
    }
}
