package app.ludus.core

import kotlin.random.Random

/** The cards in Poor Taste. A prompt has a gap in it, written as an underscore, or two. */
data class Words(val prompts: List<String> = emptyList(), val answers: List<String> = emptyList()) {
    operator fun plus(more: Words) = Words((prompts + more.prompts).distinct(), (answers + more.answers).distinct())

    companion object {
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
    private var opened = 0
    private var won = -1
    private var round = 0

    private val need: Int get() = texts[prompt.id].orEmpty().count { it == '_' }.coerceIn(1, 2)
    private val judging: Boolean get() = order.isNotEmpty()

    private fun make(lines: List<String>, face: Face): ArrayDeque<Card> {
        val shuffled = lines.shuffled(random)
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
        opened = 0
        won = -1
        if (prompts.isEmpty()) prompts = make(words.prompts.ifEmpty { listOf("Nothing ruins Christmas like _.") }, Face.Prompt)
        prompt = prompts.removeFirst()
        for (hand in hands) while (hand.size < HAND) {
            if (answers.isEmpty()) {
                // Never two of the same in play, unless there simply aren't enough.
                val held = hands.flatten().map { texts[it.id] }.toSet()
                answers = make(words.answers.filterNot { it in held }.ifEmpty { words.answers.ifEmpty { listOf("A blank card") } }, Face.Text)
            }
            hand += answers.removeFirst()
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
                if (who != turn || !judging || opened == order.size) return false
                opened++
                beat(Fx.REVEAL, who, n = opened)
                true
            }
            Do.PICK -> {
                if (who != turn || !judging || opened < order.size || act.choice !in order.indices) return false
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
        val shown = order.mapIndexed { i, p -> Answer(given.getValue(p).map { if (i < opened) it else it.hidden }, if (won >= 0) p else -1, p == won) }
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
            buttons = if (judge && opened < order.size) listOf(Button(Do.READY, if (opened == 0) "Turn over the first" else "Next one", true)) else emptyList(),
            texts = seen.mapNotNull { c -> texts[c.id]?.let { c.id to it } }.toMap(),
            line = when {
                over -> ""
                won >= 0 -> if (won == me) "That was you!" else "${name(won)} wins that one"
                judge && opened == order.size -> "Tap your favourite"
                judge -> "Read it out"
                judging -> if (opened == order.size) "${name(turn)} is choosing…" else "${name(turn)} is reading them out"
                me == turn -> "You’re the judge. Waiting for ${size - 1 - given.size}"
                playing -> if (need == 1) "Pick your answer" else "Pick $need, in order"
                else -> "Waiting for ${size - 1 - given.size}"
            },
            round = round, ranking = ranking,
        )
    }

    override fun think(who: Int): Plan? = when {
        busy -> null
        who != turn -> if (judging || who in given) null else Plan(pause(1_500, 6_000), Act(Do.PLAY, hands[who].shuffled(random).take(need).map { it.id }))
        !judging -> null
        opened < order.size -> Plan(if (opened == 0) 900 else 2_600, Act(Do.READY))
        else -> Plan(pause(3_000, 4_500), Act(Do.PICK, choice = order.indices.random(random)))
    }

    companion object {
        const val HAND = 7
        const val POINTS = 5
    }
}
