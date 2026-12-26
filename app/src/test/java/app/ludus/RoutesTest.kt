package app.ludus

import app.ludus.core.Handshake
import app.ludus.core.Onion
import app.ludus.core.Streams
import net.freehaven.tor.control.TorControlConnection
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** How long a card takes over different routes, and how long it would take if the first copy to arrive won. */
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

    private fun List<Double>.at(p: Double) = sorted().let { it[((it.size - 1) * p).toInt()] }

    @Test fun `time the routes`() {
        assumeTrue(System.getenv("LUDUS_ROUTES") != null)
        val (host, guest) = List(2) { Real(it) }
        val up = IntArray(2)
        host.open { up[0] = it }; guest.open { up[1] = it }
        while (up.any { it < 100 }) Thread.sleep(200)
        val seed = Handshake.random(32)
        // Everything comes straight back, on the route that it came by.
        host.host(seed) { s -> thread(isDaemon = true) { runCatching { val i = DataInputStream(s.input); val b = ByteArray(900); while (true) { i.readFully(b); s.output.write(b); s.output.flush() } } } }
        val address = Onion.address(Onion.publicKey(seed))
        val lanes = ArrayList<Streams>()
        val began = System.nanoTime()
        while (System.nanoTime() - began < 180_000_000_000 && lanes.size < 8) {
            val got = List(8 - lanes.size) { k -> val r = arrayOfNulls<Streams>(1); thread { r[0] = runCatching { guest.dial(address, 45, lanes.size * 10 + k + 1) }.getOrNull() } to r }.map { (t, r) -> t.join(); r[0] }.filterNotNull()
            lanes += got
            if (got.isEmpty()) { guest.forget(); Thread.sleep(3_000) }
        }
        println("ROUTES ${lanes.size} open after ${(System.nanoTime() - began) / 1_000_000_000} s")
        val back = Array(lanes.size) { ConcurrentHashMap<Int, Double>() }
        val sent = ConcurrentHashMap<Int, Long>()
        lanes.forEachIndexed { k, s -> thread(isDaemon = true) { runCatching { val i = DataInputStream(s.input); val b = ByteArray(900); while (true) { i.readFully(b); val n = java.nio.ByteBuffer.wrap(b).int; back[k][n] = (System.nanoTime() - sent.getValue(n)) / 1e6 } } } }
        val rounds = 90
        for (n in 0 until rounds) {
            sent[n] = System.nanoTime()
            val b = java.nio.ByteBuffer.allocate(900).putInt(n).array()
            for (s in lanes) thread { runCatching { s.output.write(b); s.output.flush() } }
            Thread.sleep(1_000)
        }
        Thread.sleep(8_000)
        val out = StringBuilder()
        fun line(what: String, v: List<Double>) { out.append("$what: half within ${v.at(0.5).toInt()} ms, nearly all within ${v.at(0.95).toInt()}, worst ${v.at(1.0).toInt()}, ${v.size} of $rounds\n") }
        lanes.indices.forEach { k -> if (back[k].isNotEmpty()) line("route ${k + 1}", back[k].values.toList()) }
        for (count in listOf(1, 2, 3, 4, 6, 8).filter { it <= lanes.size }) {
            // Every way of choosing that many, or a good few of them, as somebody wouldn't know beforehand which are quick.
            val ways = List(60) { lanes.indices.shuffled(kotlin.random.Random(it)).take(count) }
            line("first of $count", ways.flatMap { w -> (0 until rounds).mapNotNull { n -> w.mapNotNull { back[it][n] }.minOrNull() } }.let { it })
        }
        println(out.lines().joinToString("\n") { "ROUTES $it" })
        java.io.File("build/routes.txt").apply { parentFile.mkdirs(); writeText("${lanes.size} routes\n$out") }
        lanes.forEach { it.close() }
        host.close(); guest.close()
    }
}
