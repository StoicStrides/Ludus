package app.ludus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private val words = Words(List(30) { "Prompt $it _." } + "Two _ and _.", List(120) { "Answer $it" })

/** Plays whole games with only computers, and checks that every phone's view makes sense all the way through. */
class GamesTest {
    private class Result(val ms: Long, val changes: Int, val beats: Map<Fx, Int>, val acts: Map<Do, Int>)

    private fun play(game: Game, size: Int, house: Set<House>, seed: Int): Result {
        val random = Random(seed)
        val names = List(size) { "P$it" }
        val rules = Rules.of(game, names, house, random, words)
        var now = 1_000L
        rules.begin(now)
        val total = cards(rules.show(0), rules, size)
        val plans = HashMap<Int, Pair<Long, Act>>()
        var thought = -1
        var changes = 0
        val beats = HashMap<Fx, Int>()
        val acts = HashMap<Do, Int>()
        while (!rules.over) {
            now += 40
            check(now < 3 * 3_600_000L) { "$game with $size (seed $seed, $house) never ends: ${rules.show(0)}" }
            var changed = rules.tick(now)
            if (thought != rules.version) {
                thought = rules.version
                plans.clear()
                for (p in 0 until size) rules.plan(p)?.let { plans[p] = now + it.delay to it.act }
                // Somebody must have something to do, or something must be on its way.
                if (plans.isEmpty() && !rules.over) check(rules.show(0).let { it.playable.isEmpty() || it.me != it.turn })
            }
            for ((p, plan) in plans.entries.toList()) if (now >= plan.first) {
                plans.remove(p)
                val before = rules.show(p)
                if (rules.act(p, plan.second, now)) {
                    acts.merge(plan.second.what, 1, Int::plus)
                    if (plan.second.what == Do.PLAY) assertTrue("$game played ${plan.second} but the phone only offered ${before.playable}", before.playable.containsAll(plan.second.cards))
                    changed = true
                    break
                } else error("$game: ${plan.second} was refused for $p in $before")
            }
            if (changed) {
                changes++
                rules.beats.forEach { beats.merge(it.fx, 1, Int::plus) }
                rules.beats.clear()
                for (p in -1 until size) inspect(rules, p, size)
                total?.let { assertEquals("$game lost a card", it, cards(rules.show(0), rules, size)) }
            }
        }
        assertEquals((0 until size).toSet(), rules.ranking.toSet())
        assertEquals(size, rules.ranking.size)
        return Result(now, changes, beats, acts)
    }

    /** Every card in the game, for the games that show how many there are of each. */
    private fun cards(show: Show, rules: Rules, size: Int): Int? = when (show.game) {
        Game.SHITHEAD -> show.places.sumOf { it.hand.size + it.up.size + it.down.size } + show.deck + show.pile.size + show.gone
        Game.CHEAT, Game.SEVENS -> show.places.sumOf { it.hand.size } + show.pile.size
        Game.FISH -> show.places.sumOf { it.hand.size + it.up.size * 4 } + show.deck
        else -> null
    }

    private fun inspect(rules: Rules, me: Int, size: Int) {
        val show = rules.show(me)
        assertEquals(size, show.places.size)
        val seen = show.places.flatMap { it.hand + it.up + it.down } + show.pile + show.answers.flatMap { it.cards }
        assertEquals("the same card twice in $show", seen.size, seen.map { it.id }.toSet().size)
        if (!show.over) show.places.forEachIndexed { p, place ->
            if (p != me) assertTrue("${show.game} shows $p's hand to $me", place.hand.all { it.face == Face.Back })
            assertTrue(place.down.all { it.face == Face.Back })
        }
        if (me < 0) assertTrue(show.playable.isEmpty() && show.buttons.isEmpty() && show.heat < 0)
        if (me != show.turn) assertTrue(show.heat < 0)
        // In Old Maid, it's somebody else's cards that you play with.
        val from = if (show.target >= 0 && me == show.turn) show.places[show.target] else show.mine
        assertTrue(show.playable.all { id -> from!!.run { hand + up + down }.any { it.id == id } })
        // It survives being sent.
        val view = View(12, "a", "b", emptyList(), show.game, show = show, beats = rules.beats.toList())
        assertEquals(view, (Message.read(Message.Table(view).bytes()) as Message.Table).view)
    }

    private fun many(game: Game, games: Int) {
        for (size in game.least..game.most) {
            val results = List(games) { seed ->
                val random = Random(seed * 31 + size)
                val house = if (seed % 3 == 0) game.house.filter { it.usual }.toSet() else game.house.filter { random.nextBoolean() }.toSet()
                play(game, size, house, seed)
            }
            val minutes = results.map { it.ms / 60_000.0 }.sorted()
            println("%-10s %d players: %.1f min typical, %.1f longest, %d changes".format(game, size, minutes[minutes.size / 2], minutes.last(), results.map { it.changes }.average().toInt()))
            if (size == 4) println("    " + results.flatMap { it.beats.entries }.groupBy({ it.key }, { it.value }).entries.joinToString { "${it.key} ${"%.1f".format(it.value.sum() / games.toDouble())}" })
        }
    }

    @Test fun shithead() = many(Game.SHITHEAD, 24)
    @Test fun riot() = many(Game.RIOT, 24)
    @Test fun cheat() = many(Game.CHEAT, 15)
    @Test fun president() = many(Game.PRESIDENT, 15)
    @Test fun snap() = many(Game.SNAP, 12)
    @Test fun fuse() = many(Game.FUSE, 24)
    @Test fun taste() = many(Game.TASTE, 10)
    @Test fun fish() = many(Game.FISH, 24)
    @Test fun maid() = many(Game.MAID, 24)
    @Test fun spoons() = many(Game.SPOONS, 20)
    @Test fun sevens() = many(Game.SEVENS, 24)
}
