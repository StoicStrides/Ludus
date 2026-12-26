package app.ludus.core

import java.io.DataInputStream
import java.io.IOException
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** A private way from one phone to another over the internet. */
interface Node {
    /** Opens the way. [onProgress] hears on any thread how far that is. It's open at 100. */
    fun open(onProgress: (Int) -> Unit)
    fun close()

    /** Forgets the ways to others, which may be out of date. What's connected stays connected. */
    fun forget() = Unit

    /** Answers at the address that belongs to [seed]. Takes a moment. */
    fun host(seed: ByteArray, onStreams: (Streams) -> Unit): AutoCloseable

    /** Calls an address, and gives up after so many [seconds]. Every [lane] takes a way of its own through the network. */
    fun dial(address: String, seconds: Long, lane: Int = 0): Streams
}

/**
 * How a phone that calls from far away says who it is and what it wants, before anything else is said. In a room, everybody
 * can see who's there, so Bluetooth doesn't need this.
 *
 * The caller already knows that it has the right phone, because nobody else can answer at that address. Here it proves that
 * it knows the secret as well, without giving it away, and hears the same back.
 */
object Knock {
    /**
     * [LINK] keeps friends in touch, [TABLE] is a seat at a game, and [ASK] is somebody new with a code. [STRAND] is a seat as
     * well, or one more way to one that's already taken: see [Rope].
     */
    enum class Kind { LINK, TABLE, ASK, STRAND }

    enum class Reply { STRANGER, WELCOME, NO_TABLE }

    /** The [rope] is which connection a strand belongs to. */
    class Caller(val kind: Kind, val key: String, val rope: String = "")

    private val MAGIC = "LUDUSFAR".toByteArray()

    fun call(s: Streams, kind: Kind, mine: String, theirs: String, secret: ByteArray, rope: ByteArray = ByteArray(16)): Reply {
        val inp = DataInputStream(s.input)
        val nonce = Handshake.random(32)
        val me = Base32.read(mine, 32)!!
        s.output.write(MAGIC + kind.ordinal.toByte() + nonce)
        s.output.flush()
        val salt = nonce + ByteArray(32).also(inp::readFully) + if (kind == Kind.STRAND) rope else ByteArray(0)
        s.output.write(me + proof(secret, "knock", kind, mine, theirs, salt) + if (kind == Kind.STRAND) rope else ByteArray(0))
        s.output.flush()
        val reply = Reply.entries.getOrNull(inp.readUnsignedByte()) ?: throw IOException("what?")
        if (reply == Reply.STRANGER) return reply
        val back = ByteArray(32).also(inp::readFully)
        if (!MessageDigest.isEqual(back, proof(secret, "welcome $reply", kind, mine, theirs, salt))) throw IOException("not who they say they are")
        return reply
    }

    /** [who] gives the secret that a caller should know and what to tell them, or null for a stranger. Gives null if they aren't let in. */
    fun answer(s: Streams, mine: String, who: (Kind, String) -> Pair<ByteArray, Reply>?): Caller? {
        val inp = DataInputStream(s.input)
        if (!ByteArray(MAGIC.size).also(inp::readFully).contentEquals(MAGIC)) throw IOException("not Ludus")
        val kind = Kind.entries.getOrNull(inp.readUnsignedByte()) ?: throw IOException("what?")
        var salt = ByteArray(32).also(inp::readFully) + Handshake.random(32)
        s.output.write(salt, 32, 32)
        s.output.flush()
        val key = Base32.write(ByteArray(32).also(inp::readFully))
        val said = ByteArray(32).also(inp::readFully)
        val rope = if (kind == Kind.STRAND) ByteArray(16).also(inp::readFully) else ByteArray(0)
        salt += rope
        val (secret, reply) = who(kind, key) ?: (Handshake.random(32) to Reply.STRANGER)
        // The same work either way, so that a stranger can't even tell whether they guessed a name right.
        val right = MessageDigest.isEqual(said, proof(secret, "knock", kind, key, mine, salt))
        if (!right || reply == Reply.STRANGER) {
            s.output.write(Reply.STRANGER.ordinal)
            s.output.flush()
            return null
        }
        s.output.write(byteArrayOf(reply.ordinal.toByte()) + proof(secret, "welcome $reply", kind, key, mine, salt))
        s.output.flush()
        return Caller(kind, key, Far.hex(rope)).takeIf { reply == Reply.WELCOME }
    }

    private fun proof(secret: ByteArray, what: String, kind: Kind, caller: String, callee: String, salt: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(secret, "HmacSHA256")); doFinal("ludus $what $kind $caller $callee ".toByteArray() + salt) }
}
