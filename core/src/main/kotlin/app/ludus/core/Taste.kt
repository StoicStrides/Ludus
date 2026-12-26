package app.ludus.core

import kotlin.random.Random

/** The cards in Poor Taste. A prompt has a gap in it, written as an underscore, or two. */
data class Words(
    val prompts: List<String> = emptyList(),
    val answers: List<String> = emptyList(),
    /** Cards that people here have seen before, as [mark]s, with how many others have been seen since. The lowest is the latest. */
    val seen: Map<Int, Int> = emptyMap(),
    /** Which of them somebody at the table wrote. They go nearer the top, or they'd be lost among all the others. */
    val own: Set<String> = emptySet(),
) {
    operator fun plus(more: Words) = Words((prompts + more.prompts).distinct(), (answers + more.answers).distinct(), latest(seen, more.seen), own + more.own)

    /** The same cards, as ones that were written by someone who's playing. */
    fun written() = copy(own = (prompts + answers).toSet())

    companion object {
        /** The most lines that anybody can bring with them. */
        const val MOST_OWN = 400

        /** The most that anybody's phone remembers, or tells a host about. */
        const val MOST_SEEN = 1_500

        /** From a list that starts with whatever was seen last. */
        fun seen(marks: List<Int>): Map<Int, Int> = HashMap<Int, Int>().also { for ((i, m) in marks.withIndex()) it.putIfAbsent(m, i) }

        private fun latest(a: Map<Int, Int>, b: Map<Int, Int>) = if (b.isEmpty()) a else a + b.mapValues { (mark, ago) -> minOf(ago, a[mark] ?: ago) }

        /** Stands for a card without saying what it says, so that nobody else's jokes are kept on this phone. */
        fun mark(card: String) = card.hashCode()

        /**
         * Reads a pack with one card on each line. Prompts have a gap, written as one or more underscores, and anything
         * else is an answer. Lines that start with # are notes. Rude cards start with an exclamation mark, and [rude]
         * says whether to take only those, only the others, or everything.
         */
        fun read(lines: Sequence<String>, rude: Boolean? = null): Words {
            val cards = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && (rude == null || it.startsWith("!") == rude) }
                .map { it.removePrefix("!").trim().replace(Regex("_+"), "_").take(160) }.filter { it.isNotEmpty() }.distinct().toList()
            val (prompts, answers) = cards.partition { '_' in it }
            return Words(prompts, answers)
        }
    }
}

class Taste(names: List<String>, house: Set<House>, random: Random, private val words: Words) : Rules(names, house, random) {
    private val texts = HashMap<Int, String>()
    private val hands = List(size) { ArrayList<Card>() }
    private var answers = ArrayDeque<Card>()
    private var prompts = ArrayDeque<Card>()
    private var prompt = Card(0, Face.Prompt)
    private val scores = IntArray(size)
    private val given = LinkedHashMap<Int, List<Card>>()
    /** The order that the answers are turned over in, once they're all here. */
    private var order: List<Int> = emptyList()
    /** Which of them have been turned over, in whatever order the judge likes. */
    private val opened = HashSet<Int>()
    private var openedAt = 0L
    /** Every card that has come up in this game. */
    val used = HashSet<Int>()
    private var won = -1
    private var round = 0

    private val need: Int get() = texts[prompt.id].orEmpty().count { it == '_' }.coerceIn(1, 2)
    private val judging: Boolean get() = order.isNotEmpty()

    private fun make(lines: List<String>, face: Face): ArrayDeque<Card> {
        // First whatever nobody here has ever seen, and then whatever was longest ago. The order's only rough, so that nothing comes round in step.
        fun ago(card: String) = Words.mark(card).let { if (it in used) -1 else words.seen[it] ?: Int.MAX_VALUE }
        val (old, fresh) = lines.shuffled(random).partition { ago(it) < Int.MAX_VALUE }
        val stale = old.sortedByDescending(::ago).chunked(24).flatMap { it.shuffled(random) }
        val (own, rest) = fresh.partition { it in words.own }
        // Somewhere among the cards that even a short game gets through.
        val among = if (own.isEmpty()) 0 else maxOf(if (face == Face.Prompt) 4 else size * (HAND + 3) - own.size, own.size)
        val shuffled = (own + rest.take(among)).shuffled(random) + rest.drop(among) + stale
        return ArrayDeque(dealer.shuffle(List(shuffled.size) { face }).onEachIndexed { i, card -> texts[card.id] = shuffled[i] })
    }

    override fun deal() {
        turn = random.nextInt(size)
        open()
    }

    private fun open() {
        if (round++ > 0) turn = next(turn)
        given.clear()
        order = emptyList()
        opened.clear()
        won = -1
        if (prompts.isEmpty()) prompts = make(words.prompts.ifEmpty { listOf("Nothing ruins Christmas like _.") }, Face.Prompt)
        prompt = prompts.removeFirst()
        used += Words.mark(texts.getValue(prompt.id))
        for (hand in hands) while (hand.size < HAND) {
            if (answers.isEmpty()) {
                // Never two of the same in play, unless there simply aren't enough.
                val held = hands.flatten().map { texts[it.id] }.toSet()
                answers = make(words.answers.filterNot { it in held }.ifEmpty { words.answers.ifEmpty { listOf("A blank card") } }, Face.Text)
            }
            hand += answers.removeFirst().also { used += Words.mark(texts.getValue(it.id)) }
        }
    }

    override fun does(who: Int, act: Act): Boolean {
        if (busy) return false
        return when (act.what) {
            Do.PLAY -> {
                if (judging || who == turn || who in given || act.cards.size != need) return false
                given[who] = hands[who].pull(act.cards) ?: return false
                beat(Fx.PLAY, who, n = act.cards.size)
                if (given.size == size - 1) after(700) {
                    order = given.keys.shuffled(random)
                    beat(Fx.SHUFFLE)
                }
                true
            }
            Do.READY -> {
                if (who != turn || !judging || act.choice !in order.indices || !opened.add(act.choice)) return false
                openedAt = now
                beat(Fx.REVEAL, who, n = act.choice)
                true
            }
            Do.PICK -> {
                // A tap that was meant to turn the last one over mustn't pick it as well.
                if (who != turn || !judging || opened.size < order.size || act.choice !in order.indices || now - openedAt < 500) return false
                won = order[act.choice]
                scores[won]++
                beat(Fx.PICKED, who, won, scores[won])
                after(5_000) {
                    if (scores[won] >= POINTS) finish(all.sortedByDescending { scores[it] }) else {
                        open()
                        beat(Fx.ROUND, turn, n = round)
                    }
                }
                true
            }
            else -> false
        }
    }

    override fun show(me: Int): Show {
        val playing = me in all && me != turn && !judging && me !in given && !busy && !over
        val judge = me == turn && judging && won < 0 && !busy && !over
        val shown = order.mapIndexed { i, p -> Answer(given.getValue(p).map { if (i in opened) it else it.hidden }, if (won >= 0) p else -1, p == won) }
        val mine = if (me in all) hands[me] + if (judging) emptyList() else given[me].orEmpty() else emptyList()
        val seen = listOf(prompt) + mine + shown.flatMap { it.cards }.filter { it.face != Face.Back }
        return Show(
            Game.TASTE, me,
            all.map { p ->
                // How many each person has left doesn't matter here, and leaving it out keeps the messages small.
                Place(if (p == me) hands[p].toList() else emptyList(), score = scores[p], mark = when {
                    p == turn -> Mark.JUDGE
                    p in given -> Mark.READY
                    !judging -> Mark.THINKING
                    else -> Mark.NONE
                })
            },
            if (over) -1 else turn, pile = listOf(prompt),
            playable = if (playing) hands[me].map { it.id }.toSet() else emptySet(),
            need = need, together = Together.ANY,
            // Before they're all in, everyone can see that an answer is down, but not whose cards they are.
            answers = if (judging) shown else given.map { (p, cards) -> Answer(cards.map { if (p == me) it else it.hidden }) },
            texts = seen.mapNotNull { c -> texts[c.id]?.let { c.id to it } }.toMap(),
            line = when {
                over -> ""
                won >= 0 -> if (won == me) "That was you!" else "${name(won)} wins that one"
                judge && opened.size == order.size -> "Tap your favourite"
                judge -> if (opened.isEmpty()) "Tap an answer to turn it over" else "Read it out, then tap another"
                judging -> if (opened.size == order.size) "${name(turn)} is choosing…" else "${name(turn)} is reading them out"
                me == turn -> "You’re the judge. Waiting for ${size - 1 - given.size}"
                playing -> if (need == 1) "Pick your answer" else "Pick $need, in order"
                else -> "Waiting for ${size - 1 - given.size}"
            },
            judging = judging, round = round, ranking = ranking,
        )
    }

    override fun awaited(): Set<Int> = if (judging) setOf(turn) else (all - turn - given.keys).toSet()

    override fun think(who: Int): Plan? = when {
        busy -> null
        who != turn -> if (judging || who in given) null else Plan(pause(1_500, 6_000), Act(Do.PLAY, hands[who].shuffled(random).take(need).map { it.id }))
        !judging -> null
        opened.size < order.size -> Plan(if (opened.isEmpty()) 900 else 2_600, Act(Do.READY, choice = (order.indices - opened).random(random)))
        else -> Plan(pause(3_000, 4_500), Act(Do.PICK, choice = order.indices.random(random)))
    }

    companion object {
        const val HAND = 7
        const val POINTS = 5
    }
}
