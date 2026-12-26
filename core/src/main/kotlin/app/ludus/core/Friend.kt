package app.ludus.core

import java.security.MessageDigest

/** Somebody whose phone this one knows. */
data class Friend(
    /** Their phone's public key, which is also how to find it. */
    val key: String,
    /** What only these two phones know, which is how each can tell that it's really the other. */
    val secret: String,
    /** What they call themselves in games, and how they look, the last time they were heard from. */
    val name: String = "",
    val guise: Guise = Guise(),
    /** Who they really are, in this phone's owner's words. It's for the menus, and it never leaves this phone. */
    val real: String = "",
    /** The part of their code that lets this phone ask, for as long as they haven't said yes. */
    val token: String? = null,
    /** They said no. */
    val refused: Boolean = false,
) {
    val waiting: Boolean get() = token != null
}

/** Letters and numbers that survive being read, typed and sent, and nothing that looks like something else. */
object Base32 {
    private const val LETTERS = "abcdefghijklmnopqrstuvwxyz234567"

    fun write(b: ByteArray) = buildString {
        var held = 0; var bits = 0
        for (x in b) {
            held = (held shl 8) or (x.toInt() and 255)
            bits += 8
            while (bits >= 5) { bits -= 5; append(LETTERS[(held shr bits) and 31]) }
            held = held and ((1 shl bits) - 1)
        }
        if (bits > 0) append(LETTERS[(held shl (5 - bits)) and 31])
    }

    /** Gives null if it isn't [size] bytes. */
    fun read(s: String, size: Int): ByteArray? {
        val out = ByteArray(size)
        var held = 0; var bits = 0; var n = 0
        for (c in s) {
            val v = LETTERS.indexOf(c.lowercaseChar())
            if (v < 0) return null
            held = (held shl 5) or v
            bits += 5
            if (bits >= 8) { bits -= 8; if (n == size) return null; out[n++] = (held shr bits).toByte(); held = held and ((1 shl bits) - 1) }
        }
        return out.takeIf { n == size && bits < 5 && held == 0 }
    }
}

/**
 * What people send each other to become friends: how to find a phone, and a token that lets them ask. The same one works for
 * a whole family, because its owner still says yes to each of them. A new token stops the old codes from working.
 */
object Code {
    const val TOKEN = 10
    private const val START = "LUDUS-"
    private const val LENGTH = 71

    fun write(key: String, token: String): String {
        val both = Base32.read(key, 32)!! + Base32.read(token, TOKEN)!!
        return START + Base32.write(both + check(both))
    }

    /** Finds a code anywhere in what was pasted, and gives the key and the token. A whole message will do. */
    fun read(text: String): Pair<String, String>? {
        var from = text.indexOf(START, ignoreCase = true)
        while (from >= 0) {
            val letters = text.substring(from + START.length).filterNot { it.isWhitespace() }.take(LENGTH)
            Base32.read(letters, 44)?.let { b ->
                val both = b.copyOf(42)
                if (check(both).contentEquals(b.copyOfRange(42, 44))) return Base32.write(b.copyOf(32)) to Base32.write(b.copyOfRange(32, 42))
            }
            from = text.indexOf(START, from + 1, ignoreCase = true)
        }
        return null
    }

    private fun check(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).copyOf(2)
}
