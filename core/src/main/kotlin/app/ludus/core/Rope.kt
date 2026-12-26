package app.ludus.core

import java.io.IOException
import java.nio.ByteBuffer
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * One connection to somebody far away, made of several strands that each take a way of their own through Tor.
 *
 * Some ways are three times as quick as others, and any of them can stall for seconds or break. So a few are kept open,
 * everything goes over the two that are quickest at the time, and whichever copy arrives first is the one that counts. What
 * hasn't been acknowledged is sent again. A strand that breaks isn't noticed, and even if they all do, the game carries on
 * where it was once there's a new one. Big things only go over one strand each, and take turns. A new Ludus has a queue of
 * its own as well, so that no card ever waits behind it.
 *
 * The phone that joins looks after the strands, with [dial]. Everything has to be called from the thread behind [main].
 */
class Rope(
    private val main: (() -> Unit) -> Unit,
    private val onOpen: (Rope) -> Unit,
    private val onMessage: (Rope, Message) -> Unit,
    private val onClosed: (Rope) -> Unit,
    /** Finds another way there. */
    private val dial: (((Streams?, Knock.Reply?) -> Unit) -> Unit)? = null,
    /** How long it lasts without any strands at all. */
    private val patienceMs: Long = 25_000,
    /** Whether there haven't been any for long enough that somebody ought to know. */
    private val onWeak: (Boolean) -> Unit = {},
) : Wire {
    override val far get() = true

    /** What the other phone said last when it wouldn't let this one in. */
    var refused: Knock.Reply? = null
        private set
    /** How many strands there are right now. */
    val strands: Int get() = lanes.count { it.up }
    /** How long the quickest one takes, there and back. */
    val quickest: Int get() = lanes.filter { it.up && it.rtt >= 0 }.minOfOrNull { it.rtt.toInt() } ?: -1

    /** How long each strand takes, there and back, for the tests. */
    val times: List<Int> get() = lanes.filter { it.up }.map { it.rtt.toInt() }.sorted()

    private class Sent(val queue: Int, val seq: Int, val bytes: ByteArray) { var at = 0L; var again = 0 }

    /** Things that have to arrive in the order that they were sent. */
    private class Queue {
        var seq = 0
        /** What's been sent, and not heard of since. */
        val kept = ArrayDeque<Sent>()
        /** What's arrived so far without any gaps, and what came too early. */
        var next = 0
        val early = TreeMap<Int, ByteArray>()
        /** How many there'll ever be, once that's known. */
        var last = -1
        val lowest: Int get() = kept.firstOrNull()?.seq ?: seq
        fun acked(upTo: Int) { while (kept.isNotEmpty() && kept.first().seq < upTo) kept.removeFirst() }
    }

    private inner class Lane(private val streams: Streams, private val first: Boolean) : Pipe.Handler {
        @Volatile private var pipe: Pipe? = null
        var up = false
        /** Milliseconds there and back, or -1 if nobody knows yet. */
        var rtt = -1f
        var tried = 0
        var askedAt = 0L
        var askAt = 0L
        var heardAt = now()

        fun start() = thread(name = "ludus-strand", isDaemon = true) {
            val tooLong = Pipe.timer.schedule({ runCatching { streams.close() } }, 45, TimeUnit.SECONDS)
            try {
                val keys = Handshake.run(streams.input, streams.output, first)
                Pipe(streams, keys, this, quietMs = 25_000).also { pipe = it }.start()
            } catch (_: IOException) {
                runCatching { streams.close() }
                main { gone(this) }
            } finally {
                tooLong.cancel(false)
            }
        }.let { }

        fun post(type: Int, vararg parts: Any) {
            var n = 0
            for (p in parts) n += when (p) { is Int -> 4; is Long -> 8; else -> (p as ByteArray).size }
            val b = ByteBuffer.allocate(n)
            for (p in parts) when (p) { is Int -> b.putInt(p); is Long -> b.putLong(p); else -> b.put(p as ByteArray) }
            pipe?.post(type, b.array())
        }

        fun data(s: Sent) = post(DATA, s.queue, s.seq, queues[0].next, queues[1].next, s.bytes)

        fun cut() { val p = pipe; thread(isDaemon = true) { if (p != null) p.close() else runCatching { streams.close() } } }

        /** The lower the better. One that's gone quiet gets worse by the moment. */
        fun score(): Float {
            val t = now()
            val slow = if (askedAt > 0) (t - askedAt).toFloat() else 0f
            return maxOf(if (rtt < 0) 900f else rtt, slow) + if (t - heardAt > 8_000) 5_000 else 0
        }

        override fun onUp(pipe: Pipe) = main { up(this) }
        override fun onFrame(pipe: Pipe, type: Int, data: ByteBuffer) { val copy = ByteArray(data.remaining()).also { data.get(it) }; main { frame(this, type, ByteBuffer.wrap(copy)) } }
        override fun onClosed(pipe: Pipe) = main { gone(this) }
    }

    private val lanes = ArrayList<Lane>()
    private var opened = false
    private var closing = false
    private var done = false
    private var emptySince = now()

    private val queues = listOf(Queue(), Queue())
    private val kept: List<Sent> get() = queues.flatMap { it.kept }
    private var turn = 0
    /** When something arrived that hasn't been acknowledged yet. */
    private var owes = 0L
    private var weak = false

    private fun now() = System.nanoTime() / 1_000_000
    private fun later(ms: Long, what: () -> Unit) { Pipe.timer.schedule({ main(what) }, ms, TimeUnit.MILLISECONDS) }

    fun start() {
        emptySince = now()
        if (dial != null) repeat(WANTED) { open() }
        tick()
    }

    /** One more way there. */
    fun add(streams: Streams, first: Boolean = dial != null) {
        if (done) return Unit.also { thread(isDaemon = true) { runCatching { streams.close() } } }
        lanes += Lane(streams, first).also { it.start() }
    }

    private fun up(lane: Lane) {
        if (done) return lane.cut()
        if (lane !in lanes) return
        val alone = lanes.none { it.up }
        lane.up = true
        lane.heardAt = now()
        lane.post(STATE, queues[0].next, queues[0].lowest, queues[1].next, queues[1].lowest)
        // Whatever was on its way when the others went.
        if (alone) for (s in kept) { s.at = now(); lane.data(s) }
        if (!opened) { opened = true; onOpen(this) }
    }

    private fun gone(lane: Lane) {
        if (!lanes.remove(lane) || done) return
        if (lanes.none { it.up }) { emptySince = now(); return }
        // It may have taken the only copy of something with it.
        if (lane.up) for (s in kept) if (s.again == 0) { s.again = 1; ship(s) }
    }

    // --- Sending ---

    override fun send(message: Message) {
        if (done || closing) return
        val n = if (message is Message.Piece) 1 else 0
        val s = Sent(n, queues[n].seq++, message.bytes())
        queues[n].kept.addLast(s)
        ship(s)
    }

    private fun best() = lanes.filter { it.up }.sortedBy { it.score() }

    private fun ship(s: Sent, everywhere: Boolean = false) {
        s.at = now()
        owes = 0
        val ways = best()
        if (ways.isEmpty()) return
        if (s.bytes.size > BIG) ways[turn++ % ways.size].data(s)
        else for (l in if (everywhere) ways else ways.take(COPIES)) l.data(s)
    }

    // --- Hearing ---

    private fun frame(lane: Lane, type: Int, b: ByteBuffer) {
        if (done || lane !in lanes) return
        lane.heardAt = now()
        try {
            when (type) {
                DATA -> {
                    val q = queues[b.int]
                    val n = b.int
                    queues.forEach { it.acked(b.int) }
                    if (n >= q.next && n !in q.early) { q.early[n] = ByteArray(b.remaining()).also { b.get(it) }; if (q.early.size > 5_000) throw IOException("too much") }
                    if (owes == 0L) owes = now()
                    while (true) {
                        val m = q.early.remove(q.next) ?: break
                        q.next++
                        onMessage(this, Message.read(m))
                        if (done) return
                    }
                    ended()
                }
                ACK -> queues.forEach { it.acked(b.int) }
                // If they've forgotten something that never got here, they're not who they were.
                STATE -> if (queues.map { it.acked(b.int); b.int > it.next }.any { it }) finish()
                PROBE -> { val at = b.long; val rtt = b.int; if (rtt >= 0) lane.rtt = rtt.toFloat(); lane.post(ECHO, at) }
                ECHO -> {
                    val took = (now() - b.long).toFloat()
                    lane.rtt = if (lane.rtt < 0) took else lane.rtt * 0.6f + took * 0.4f
                    lane.askedAt = 0; lane.tried++
                }
                END -> { queues.forEach { it.last = b.int }; ended(); later(2_000) { finish() } }
            }
        } catch (_: Exception) {
            // Whatever that was, it can't be trusted to carry on.
            finish()
        }
    }

    /** They've said goodbye. The last cards count, but nobody's going to wait for the rest of a new Ludus. */
    private fun ended() { if (queues[0].last in 0..queues[0].next) finish() }

    // --- Looking after it ---

    private var dialling = 0
    private var openAt = 0L
    private var swaps = 0

    private fun open() {
        dialling++
        dial!! { streams, reply ->
            dialling--
            if (reply != null) refused = reply
            if (streams != null) { refused = null; add(streams) }
            // There's no table there any more, or they don't know this phone. Asking again won't change that.
            else if (!done && (reply == Knock.Reply.NO_TABLE || reply == Knock.Reply.STRANGER) && lanes.isEmpty()) finish()
            else if (!done && !opened && dialling == 0 && lanes.isEmpty()) finish()
        }
    }

    private fun tick() {
        if (done) return
        val t = now()
        val ways = best()
        val nothing = opened && ways.isEmpty() && t - emptySince > 2_500
        if (nothing != weak) { weak = nothing; onWeak(nothing) }
        if (ways.isEmpty()) { if (opened && t - emptySince > patienceMs) return finish() } else {
            // Only the oldest few, as what comes after them is probably waiting for the same thing.
            val quick = ways.first().score()
            for (s in queues.flatMap { it.kept.take(20) }) if (t - s.at > (maxOf(900f, quick * 2 + 500) * (if (s.bytes.size > BIG) 4 else 1) * (1 + minOf(s.again, 4))).toLong()) { s.again++; ship(s, everywhere = true) }
            if (owes > 0 && t - owes > 200) { owes = 0; for (l in ways.take(COPIES)) l.post(ACK, queues[0].next, queues[1].next) }
        }
        if (dial != null) manage(t, ways)
        later(150, ::tick)
    }

    private fun manage(t: Long, ways: List<Lane>) {
        for (l in ways) {
            if (l.askedAt > 0) { if (t - l.askedAt > 12_000) l.cut() }
            else if (t >= l.askAt) { l.askedAt = t; l.askAt = t + if (l.tried < 3) 700 else 3_000; l.post(PROBE, t, l.rtt.toInt()) }
        }
        if (!opened || closing) return
        val all = lanes.size + dialling
        if (all > WANTED) {
            // One of them has to go, once they've all had a fair chance.
            if (dialling == 0 && ways.size == all && ways.all { it.tried >= 3 }) ways.last().cut()
        } else if (t >= openAt) {
            if (all < WANTED) { openAt = t + if (ways.isEmpty()) 1_500 else 5_000; repeat(if (ways.isEmpty()) WANTED - all else 1) { open() } }
            // There may be a quicker one. It's not worth looking for ever, or when it's quick enough.
            else if (dialling == 0 && ways.size == WANTED && ways.all { it.tried >= 3 } && ways[1].rtt > ENOUGH) { openAt = t + if (swaps++ < SWAPS) 6_000 else 60_000; open() }
        }
    }

    /** The network has changed, so what's there is dead, even if nobody's noticed yet. The game isn't. */
    fun cut() { for (l in lanes) l.cut(); openAt = now() + 500 }

    /** Lets what has already been sent go out first. */
    override fun close() {
        if (closing || done) return
        closing = true
        for (l in lanes) if (l.up) l.post(END, queues[0].seq, queues[1].seq)
        later(if (lanes.any { it.up }) 700 else 0) { finish() }
    }

    private fun finish() {
        if (done) return
        done = true
        lanes.forEach { it.cut() }
        lanes.clear()
        queues.forEach { it.kept.clear(); it.early.clear() }
        onClosed(this)
    }

    companion object {
        /** The first version that knows how to do this. */
        const val SINCE = 10
        private const val DATA = 1
        private const val ACK = 2
        private const val STATE = 3
        private const val PROBE = 4
        private const val ECHO = 5
        private const val END = 6

        private const val WANTED = 4
        private const val COPIES = 2
        private const val SWAPS = 8
        /** Quick enough, in milliseconds there and back. */
        private const val ENOUGH = 330
        /** What's bigger than this only goes one way at a time. */
        private const val BIG = 6_000
    }
}
