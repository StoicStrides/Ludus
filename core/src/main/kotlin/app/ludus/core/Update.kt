package app.ludus.core

/**
 * Passing Ludus itself from one phone to another, over the same encrypted connection as the game. The phone that needs it
 * asks for one piece at a time, with a few always on their way, so it can carry on where it left off if the connection drops.
 */
object Update {
    const val PIECE = 16 * 1024
    /** How many pieces are asked for before the first has arrived. */
    const val AHEAD = 6
    /** Nothing we'd make is bigger than this. */
    const val MOST = 60 * 1024 * 1024

    /** The phone that has it. [read] gives part of its own copy. */
    fun answer(want: Message.Want, size: Int, read: (Int, Int) -> ByteArray): Message.Piece? {
        if (want.from !in 0 until size || want.length !in 1..PIECE) return null
        return Message.Piece(want.from, read(want.from, minOf(want.length, size - want.from)))
    }

    /** The phone that's getting it. [write] keeps each piece, and they always come in order. */
    class Fetch(val build: Int, val size: Int, private val write: (ByteArray) -> Unit) {
        var got = 0
            private set
        private var asked = 0
        /** How many pieces to have on their way. While there's a game on it's only one, because the cards have to wait behind them. */
        var ahead = AHEAD
        val done: Boolean get() = got == size

        /** Starts, or starts again on a new connection. */
        fun begin(ask: (Message.Want) -> Unit) {
            asked = got
            more(ask)
        }

        private fun more(ask: (Message.Want) -> Unit) {
            while (asked < size && asked - got < PIECE * ahead) {
                val n = minOf(PIECE, size - asked)
                ask(Message.Want(asked, n))
                asked += n
            }
        }

        /** Says whether that was the piece it was waiting for. */
        fun take(piece: Message.Piece, ask: (Message.Want) -> Unit): Boolean {
            if (piece.from != got || piece.bytes.isEmpty() || got + piece.bytes.size > size) return false
            write(piece.bytes)
            got += piece.bytes.size
            more(ask)
            return true
        }
    }
}
