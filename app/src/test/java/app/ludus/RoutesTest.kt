package app.ludus

import app.ludus.core.Handshake
import app.ludus.core.Knock
import app.ludus.core.Line
import app.ludus.core.Message
import app.ludus.core.Onion
import app.ludus.core.Rope
import app.ludus.core.Seat
import app.ludus.core.Streams
import app.ludus.core.View
import app.ludus.core.Wire
import net.freehaven.tor.control.TorControlConnection
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One way through Tor against several, side by side, over the real network. GitHub runs it when it's asked to. */
class RoutesTest {
    private class Real(private val n: Int) : TorNode() {
        private val loop = InetAddress.getLoopbackAddress()
        override val port = 9100 + n
        private val c by lazy { TorControlConnection(Socket(loop, 9200 + n)).apply { launchThread(true); authenticate(ByteArray(0)) } }
        @Synchronized override fun control() = c
        override fun door(onStreams: (Streams) -> Unit): Pair<String, AutoCloseable> {
            val d = ServerSocket(0, 50, loop)
            thread(isDaemon = true) { while (true) { val s = runCatching { d.accept() }.getOrNull() ?: break; s.tcpNoDelay = true; onStreams(Streams(s.getInputStream(), s.getOutputStream(), s::close)) } }
            return "127.0.0.1:${d.localPort}" to d
        }
    }
    private val jobs = LinkedBlockingQueue<() -> Unit>()
    private val main: (() -> Unit) -> Unit = { jobs.put(it) }
    private fun run(seconds: Double, until: () -> Boolean = { false }) { val end = System.nanoTime() + (seconds * 1e9).toLong(); while (System.nanoTime() < end && !until()) jobs.poll(2, TimeUnit.MILLISECONDS)?.invoke() }

    @Test fun `one way against several`() {
        assumeTrue(System.getenv("LUDUS_ROUTES") != null)
        val (host, guest) = List(2) { Real(it) }
        val up = IntArray(2)
        host.open { up[0] = it }; guest.open { up[1] = it }
        while (up.any { it < 100 }) Thread.sleep(200)
        val out = StringBuilder()
        // One address for each, so that it's plain which is which.
        val seeds = List(2) { Handshake.random(32) }
        // What comes back is the size of a table, like the real thing.
        fun back(w: Wire, m: Message) { if (m is Message.Ping) w.send(Message.Table(View(1, "${m.stamp}", "b", List(8) { Seat("0123456789abcdef$it", "Somebody $it") }))) }
        val theirs = Rope(main, {}, ::back, {}).also { main { it.start() } }
        host.host(seeds[0]) { s -> main { theirs.add(s) } }
        host.host(seeds[1]) { s -> main { Line(s, false, main, {}, ::back, {}, far = true).start() } }
        val heard = List(2) { HashMap<Long, Double>() }
        val sent = HashMap<Long, Long>()
        fun got(k: Int, m: Message) { if (m is Message.Table) m.view.you.toLong().let { n -> heard[k][n] = (System.nanoTime() - sent.getValue(n)) / 1e6 } }
        val pool = java.util.concurrent.Executors.newCachedThreadPool()
        var lanes = 0; var dialled = 0
        fun dial(k: Int, done: (Streams?) -> Unit) { val lane = ++lanes; pool.execute { val s = runCatching { guest.dial(Onion.address(Onion.publicKey(seeds[k])), 40, lane) }.getOrNull(); main { if (k == 0) dialled++; done(s) } } }
        var rope: Rope? = null; var line: Line? = null
        val began = System.nanoTime()
        while (System.nanoTime() - began < 150e9 && (rope?.strands ?: 0) == 0) {
            var over = false
            main { rope = Rope(main, {}, { _, m -> got(0, m) }, { over = true }, dial = { done -> dial(0) { done(it, null) } }).also { it.start() } }
            run(60.0) { over || (rope?.strands ?: 0) > 0 }
            if (over) { guest.forget(); run(5.0) }
        }
        out.append("several: in after ${(System.nanoTime() - began) / 1_000_000_000} s\n")
        val b2 = System.nanoTime()
        while (System.nanoTime() - b2 < 150e9 && line == null) {
            var failed = false
            main { dial(1) { s -> if (s == null) failed = true else Line(s, true, main, { line = it }, { _, m -> got(1, m) }, {}, far = true).start() } }
            run(50.0) { failed || line != null }
            if (failed) run(3.0)
        }
        out.append("one: in after ${(System.nanoTime() - b2) / 1_000_000_000} s\n")
        var n = 0L
        for ((name, seconds) in listOf("first 30 s" to 30, "next minute" to 60, "two minutes after" to 120, "last minute" to 60)) {
            val from = n
            repeat(seconds) { sent[n] = System.nanoTime(); val m = Message.Ping(n); main { rope?.send(m); line?.send(m) }; n++; run(1.0) }
            run(4.0)
            for (k in 0..1) { val v = (from until n).mapNotNull { heard[k][it] }.sorted(); if (v.isNotEmpty()) out.append("$name, ${if (k == 0) "several" else "one"}: half within ${v[v.size / 2].toInt()}, nearly all ${v[(v.size * 0.95).toInt().coerceAtMost(v.size - 1)].toInt()}, worst ${v.last().toInt()} (${v.size}/$seconds)\n") }
            out.append("   strands ${rope?.times}, $dialled tried\n")
        }
        println(out)
        java.io.File("build/routes.txt").apply { parentFile.mkdirs(); writeText(out.toString()) }
        host.close(); guest.close()
    }
}
