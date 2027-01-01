package app.ludus

import android.graphics.Bitmap
import android.graphics.Canvas
import app.ludus.core.Beat
import app.ludus.core.Decks
import app.ludus.core.Do
import app.ludus.core.Face
import app.ludus.core.Fx
import app.ludus.core.Game
import app.ludus.core.Guise
import app.ludus.core.House
import app.ludus.core.Rules
import app.ludus.core.Seat
import app.ludus.core.Suit
import app.ludus.core.Trick
import app.ludus.core.View
import app.ludus.core.Words
import java.io.File
import kotlin.random.Random

/** Plays whole games against the clock, as fast as they'll go, and saves pictures of the moments worth checking. */
class Gallery(private val shelf: Shelf, private val out: File, private val words: () -> Words, private val say: (String) -> Unit, private val picture: (Int, Int, (Canvas) -> Unit) -> Bitmap) {

    fun run(want: String) { Feel.sounds = false; Feel.vibration = 0; out.mkdirs(); when (want) { "cards" -> sheets(); "folk" -> folk(); "bench" -> bench(); "grow" -> grow(); "leak" -> leak(); "sounds" -> sounds(); "touch" -> touch(); "aim" -> aim(); else -> games(want) } }

    private val guises = List(8) { Guise(listOf(10, 1, 14, Guise.ROBOT, 6, 15, Guise.ROBOT, 9)[it], listOf(5, 1, 7, 4, 0, 6, 2, 9)[it]) }

    private fun save(name: String, b: Bitmap) = File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun sheets() {
        val some = listOf(2 to Suit.HEARTS, 7 to Suit.SPADES, 8 to Suit.CLUBS, 10 to Suit.DIAMONDS, 11 to Suit.CLUBS, 12 to Suit.HEARTS, 13 to Suit.SPADES, 14 to Suit.SPADES).map { (r, s) -> Face.plain(r, s) }
        val riot = listOf(Face.riot(0, 7), Face.riot(1, 0), Face.riot(2, 10), Face.riot(3, 11), Face.riot(0, 12), Face.riot(4, 13), Face.riot(4, 14), Face.riot(1, 9))
        val fuse = Trick.entries.filter { it != Trick.BURN2 && it != Trick.BURN4 }.map { Face.of(it) }
        for (look in Look.entries) {
            val w = 150; val h = 213
            val style = Style.of(look, shelf)
            val art = CardArt(shelf, style, w)
            val all = (Decks.plain + Face.Joker + Decks.riot.distinct() + Decks.fuse.distinct()).map { f -> art.front(f, null).let { b -> IntArray(b.width * b.height).also { px -> b.getPixels(px, 0, b.width, 0, 0, b.width, b.height) }.contentHashCode() } }
            say("$look: ${all.size} cards, ${all.size - all.toSet().size} look the same as another")
            val b = Bitmap.createBitmap(10 * (w + 8), 4 * (h + 8), Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(style.table)
            fun put(i: Int, j: Int, m: Bitmap) = c.drawBitmap(Bitmap.createScaledBitmap(m, w, h, true), 4f + i * (w + 8), 4f + j * (h + 8), null)
            some.forEachIndexed { i, f -> put(i, 0, art.front(f, null)) }; put(8, 0, art.back); put(9, 0, art.front(Face.Joker, null))
            riot.forEachIndexed { i, f -> put(i, 1, art.front(f, null)) }
            fuse.forEachIndexed { i, f -> put(i, 2, art.front(f, null)) }
            put(0, 3, art.front(Face.Prompt, "Grandad’s last words were “_.”")); put(1, 3, art.front(Face.Text, "One very angry goose"))
            put(2, 3, art.front(Face.Text, "Shagging in a tent with the lantern on")); put(3, 3, art.front(Face.Prompt, "Dear Sir, I am writing to complain about the _ I found in my hotel bed."))
            save("cards-$look", b)
        }
    }

    /** Everyone there is, in every theme, and some of them having feelings. */
    private fun folk() {
        for (look in Look.entries) {
            val style = Style.of(look, shelf); val z = 96
            save("folk-$look", picture(9 * z, 4 * z) { c ->
                c.drawColor(style.table)
                fun put(i: Int, j: Int, g: Guise, m: Mood = Mood.HAPPY, wig: Boolean = false) { c.save(); c.translate((i + 0.5f) * z, (j + 0.62f) * z); Folk.draw(c, style, g, z * 0.29f, m, time = 1.1f, wig = wig); c.restore() }
                for (k in 0..16) put(k % 9, k / 9, Guise(k, k % 12))
                for (k in 0..6) put(k, 2, Guise(k * 2 + 1, (k + 5) % 12), Mood.entries[k])
                for (k in 0..8) put(k, 3, Guise(listOf(0, 1, 3, 4, 8, 10, 12, 15, 16)[k], k), Mood.SMUG, true)
            })
        }
    }

    private fun rss(): Long { repeat(3) { System.gc(); System.runFinalization(); Thread.sleep(60) }; return java.io.File("/proc/self/statm").readText().split(" ")[1].toLong() * 4 / 1024 }

    /** What's left behind by drawing the same thing a few hundred times. */
    private fun leak() {
        val style = Style.of(Look.CLASSIC, shelf)
        val p = android.graphics.Paint()
        fun over(n: Int, what: String, f: () -> Unit) { val was = rss(); val at = System.nanoTime(); repeat(n) { f() }; val took = (System.nanoTime() - at) / n / 1000; say("$what: ${rss() - was} MB after $n, $took us each") }
        over(20, "warming up") { style.body.on(p) }
        over(1_000, "empty picture") { val x = android.graphics.Picture(); x.beginRecording(1080, 2400); x.endRecording() }
        over(1_000, "setting the font") { p.reset(); style.body.on(p) }
        over(1_000, "setting the font and measuring") { p.reset(); style.body.on(p); p.textSize = 30f; p.measureText("Hello there") }
        for ((game, look, loud) in listOf(Triple(Game.SHITHEAD, Look.CLASSIC, false), Triple(Game.RIOT, Look.LIVELY, false), Triple(Game.TASTE, Look.PUB, false), Triple(Game.SEVENS, Look.NEON, false), Triple(Game.RIOT, Look.LIVELY, true))) {
            val rules = Rules.of(game, List(5) { "P$it" }, setOf(), Random(4), words()); rules.begin(0)
            val stage = Stage(shelf, 2.625f); stage.dress(Style.of(look, shelf)); stage.size(1080f, 2400f, 80f, 60f)
            stage.show(View(12, "0", "0", List(5) { Seat("$it", "P$it", place = it, guise = guises[it]) }, game, setOf(), show = rules.view(0), beats = rules.beats.toList()))
            repeat(400) { stage.step(1 / 60f) }
            fun frame() { stage.step(1 / 120f); val x = android.graphics.Picture(); stage.draw(x.beginRecording(1080, 2400)); x.endRecording() }
            repeat(60) { frame() }
            var k = 0
            over(300, "$game $look${if (loud) ", with everyone shouting" else ""}") { if (loud && k++ % 10 == 0) for (q in 0 until 4) stage.cheer("$q", app.ludus.core.Cheers.USUAL[q * 5], 1); frame() }
        }
    }

    /** Everything that a thing is holding on to, by name, if there's more than a little of it. */
    private fun held(o: Any): String = o.javaClass.declaredFields.mapNotNull { f ->
        f.isAccessible = true
        val n = when (val v = f.get(o)) { is Collection<*> -> v.size; is Map<*, *> -> v.size; else -> 0 }
        if (n > 0) "${f.name}=$n" else null
    }.joinToString(" ")

    /** Plays one game after another at the same table, as people do, to see whether the last minute costs more than the first. */
    private fun grow() {
        for ((game, look) in listOf(Game.SHITHEAD to Look.LIVELY, Game.TASTE to Look.PUB, Game.SNAP to Look.CLASSIC, Game.RIOT to Look.NEON)) {
            val names = List(5) { "P$it" }
            val random = Random(4)
            val stage = Stage(shelf, 2.625f)
            stage.dress(Style.of(look, shelf)); stage.size(1080f, 2400f, 80f, 60f)
            var now = 0L; var n = 0
            fun fresh() = Rules.of(game, names, game.house.filter { it.usual }.toSet(), random, words()).also { it.begin(now); n++ }
            var rules = fresh(); var over = 0L; var biggest = 0
            fun tell() {
                val v = View(12, "0", "0", names.mapIndexed { i, s -> Seat("$i", s, place = i, guise = guises[i]) }, game, game.house.toSet(), show = rules.view(0), beats = rules.beats.toList())
                stage.show(v); rules.beats.clear()
            }
            tell()
            repeat(8) { minute ->
                var step = 0L; var draw = 0L
                repeat(60 * 60) { k ->
                    now += 16
                    var changed = rules.tick(now)
                    if (k % 45 == 0 && !rules.over) for (p in 0 until 5) if (rules.plan(p)?.let { rules.act(p, it.act, now) } == true) { changed = true; break }
                    if (rules.over) { if (over == 0L) over = now + 6_000 else if (now > over) { over = 0; rules = fresh(); changed = true } }
                    if (changed) tell()
                    if (k % 120 == 0) stage.cheer("${k / 120 % 5}", app.ludus.core.Cheers.USUAL[k / 120 % 22], 1)
                    val a = System.nanoTime(); stage.step(1 / 60f); val b = System.nanoTime()
                    val picture = android.graphics.Picture(); stage.draw(picture.beginRecording(1080, 2400)); picture.endRecording()
                    step += b - a; draw += System.nanoTime() - b
                    if (k % 900 == 0) System.gc()
                }
                say("$game minute ${minute + 1} (game $n): step ${step / 3600_000} us, draw ${draw / 3600_000} us; " + held(stage) + " | " + listOf("fx", "cries", "art").joinToString(" | ") { f -> Stage::class.java.getDeclaredField(f).let { it.isAccessible = true; held(it.get(stage)!!) } })
            }
        }
    }

    /** How long the phone's own processor would spend on each frame, more or less, and how much rubbish it leaves behind. */
    private fun bench() {
        val beans = java.lang.Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val alloc = java.lang.Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        fun bytes() = alloc.invoke(beans, Thread.currentThread().id) as Long
        for ((game, look) in listOf(Game.SEVENS to Look.LIVELY, Game.RIOT to Look.NEON, Game.TASTE to Look.PUB, Game.FUSE to Look.FESTIVE)) for (loud in listOf(false, true)) {
            val names = List(8) { "P$it" }
            val rules = Rules.of(game, names, game.house.filter { it.usual }.toSet(), Random(4), words())
            val stage = Stage(shelf, 2.625f)
            stage.dress(Style.of(look, shelf)); stage.size(1080f, 2400f, 80f, 60f)
            var now = 0L; rules.begin(now)
            var shown = 0L; var shows = 0
            fun tell() { val at = System.nanoTime(); stage.show(View(12, "0", "0", names.mapIndexed { i, s -> Seat("$i", s, place = i, guise = guises[i]) }, game, rules.view(0).let { game.house.toSet() }, show = rules.view(0), beats = rules.beats.toList())); shown += System.nanoTime() - at; shows++; rules.beats.clear() }
            tell()
            var step = 0L; var draw = 0L; var junk = 0L; var frames = 0; var worst = 0L
            repeat(4_000) { k ->
                now += 8
                var changed = rules.tick(now)
                if (k % 90 == 0 && !rules.over) for (p in 0 until 8) if (rules.plan(p)?.let { rules.act(p, it.act, now) } == true) { changed = true; break }
                if (changed) tell()
                if (loud && k % 9 == 0) for (p in 0 until 4) stage.cheer("$p", app.ludus.core.Cheers.USUAL[(k / 200 + p * 5) % 22].copy(move = app.ludus.core.Move.entries[(k / 300 + p) % 6]), 1)
                val was = bytes(); val a = System.nanoTime()
                stage.step(1 / 120f)
                val b = System.nanoTime()
                val picture = android.graphics.Picture(); stage.draw(picture.beginRecording(1080, 2400)); picture.endRecording()
                val c = System.nanoTime()
                if (k % 900 == 0) System.gc()
                if (k > 1_500) { step += b - a; draw += c - b; junk += bytes() - was; frames++; worst = maxOf(worst, c - a) }
            }
            say("$game $look ${if (loud) "loud " else "quiet"}: step ${step / frames / 1000} us, draw ${draw / frames / 1000} us, worst ${worst / 1000} us, ${junk / frames / 1024} KB a frame, each change ${shown / shows / 1000} us")
        }
    }

    /** Raw sound, to be measured and listened to on a computer. */
    private fun sounds() {
        for (s in app.ludus.core.Sound.entries) if (s != app.ludus.core.Sound.NONE && Feel.noise(s) == null) say("$s makes no sound")
        for (look in Look.entries) for (n in Feel.Noise.entries) {
            val wave = Feel.make(n, look)
            if (n >= Feel.Noise.HAHA && n != Feel.Noise.SPOON) Feel.level(wave)
            File(out, "$look-$n.pcm").outputStream().buffered().use { o -> for (x in wave) { val v = (x.coerceIn(-2f, 2f) * 16_000).toInt(); o.write(v and 255); o.write((v shr 8) and 255) } }
        }
    }

    /** Presses all over hands of every size, with a thumb that wobbles, and checks that it always gets the card that shows there. */
    private fun aim() {
        for ((wide, tall, dense) in listOf(Triple(720, 1600, 1.75f), Triple(1080, 2340, 3f), Triple(1440, 3168, 3.5f))) for (n in listOf(3, 7, 9, 13, 14, 18, 24, 33)) {
            val stage = Stage(shelf, dense)
            stage.dress(Style.of(Look.CLASSIC, shelf)); stage.size(wide.toFloat(), tall.toFloat(), 40 * dense, 24 * dense)
            val faces = Decks.plain.shuffled(Random(n)).take(n).sortedBy { it.rank }
            val hand = faces.mapIndexed { i, f -> app.ludus.core.Card(i + 1, f) }
            val show = app.ludus.core.Show(Game.CHEAT, 0, listOf(app.ludus.core.Place(hand), app.ludus.core.Place(), app.ludus.core.Place()), turn = 0, playable = hand.map { it.id }.toSet(), together = app.ludus.core.Together.ANY)
            val view = View(1, "0", "0", List(3) { Seat("$it", "P$it", place = it) }, Game.CHEAT, show = show)
            stage.show(view)
            // With two already picked, because that's when the hand is at its least tidy.
            if (n > 7) { stage.tap(n / 3); stage.tap(n / 2) }
            repeat(200) { stage.step(0.02f) }
            val map = Bitmap.createBitmap(wide, tall, Bitmap.Config.ARGB_8888)
            stage.drawNumbers(Canvas(map))
            var right = 0; var wrong = 0; var old = 0; val room = HashMap<Int, Int>()
            val step = (4 * dense).toInt()
            for (y in tall / 3 until tall step step) for (x in 0 until wide step step) {
                val there = map.getPixel(x, y) and 0xFFFFFF
                if (map.getPixel(x, y) ushr 24 == 0) continue
                room.merge(there, 1, Int::plus)
                // How version 0.1.4 chose: whichever card's middle was nearest.
                if (stage.spots.minBy { kotlin.math.abs(it.box.centerX() - x) }.id != there) old++
                val before = stage.picked.toSet()
                stage.down(x.toFloat(), y.toFloat())
                for (k in 1..4) stage.move(x + (if (k % 2 == 0) 3 else -3) * dense, y + 2 * dense)
                stage.up(x + 2 * dense, y - 2 * dense)
                val after = stage.picked.toSet()
                if (there in before && there !in after && after.size == before.size - 1 || there !in before && there in after) right++ else wrong++
                stage.drop(); for (id in before) stage.tap(id)
            }
            say("%dx%d, %2d cards: %d presses, %d on the wrong card (%d%% before). Smallest target %d square dp".format(wide, tall, n, right + wrong, wrong, old * 100 / (right + wrong), room.values.min() * 16))
        }
    }

    /** Plays every game with a clumsy finger on the real table, and counts what the rules made of it. */
    private fun touch() {
        for (game in Game.entries) for (seed in 1..6) {
            val random = Random(seed)
            val n = if (seed == 1) game.least else random.nextInt(game.least, game.most + 1)
            val house = if (seed == 2) game.house.toSet() else game.house.filter { it.usual }.toSet()
            val names = List(n) { "P$it" }
            val rules = Rules.of(game, names, house, random, words())
            val seats = names.mapIndexed { i, s -> Seat("$i", s, bot = i > 0, place = i) }
            // Some tables are in a hurry, and some have to work it out for themselves.
            rules.hints = seed % 3 != 1; if (seed > 3) rules.limit = 9_000
            var late = 0
            val stage = Stage(shelf, 1.75f)
            stage.dress(Style.of(Look.entries[(seed + game.ordinal) % 8], shelf)); stage.size(720f, if (seed % 2 == 0) 1600f else 1280f, 42f, 42f)
            var now = 0L; var yes = 0; var no = 0; var asked: Pair<List<Int>, app.ludus.core.Ask>? = null
            fun tell() { late += rules.beats.count { it.fx == app.ludus.core.Fx.LATE && it.who == 0 }; stage.show(View(12, "0", if (seed == 3) "1" else "0", seats, game, house, hints = rules.hints, show = rules.view(0), beats = rules.beats.toList())); rules.beats.clear() }
            stage.onAct = { act -> if (rules.act(0, act, now)) { yes++; tell() } else { no++; if (no < 3) say("  refused $act in ${rules.show(0).line}") } }
            stage.onAsk = { cards, ask -> asked = cards to ask }
            rules.begin(now); tell()
            val plans = HashMap<Int, Pair<Long, app.ludus.core.Act>>()
            var thought = -1; var finger = 0L; var drags = 0; var misses = 0
            while (!rules.over && now < 7_200_000) {
                now += 20
                var changed = rules.tick(now)
                if (thought != rules.version) { thought = rules.version; plans.clear(); for (p in 1 until n) rules.plan(p)?.let { plans[p] = now + it.delay to it.act } }
                for ((p, plan) in plans.entries.toList()) if (now >= plan.first) { plans.remove(p); if (rules.act(p, plan.second, now)) { changed = true; break } }
                if (changed) tell()
                stage.step(0.02f)
                if (now < finger) continue
                finger = now + 500 + random.nextInt(900)
                val s = rules.show(0)
                val waiting = asked
                if (waiting != null) {
                    asked = null
                    stage.send(app.ludus.core.Act(s.play, waiting.first, when (waiting.second) { app.ludus.core.Ask.COLOUR -> random.nextInt(4); app.ludus.core.Ask.PLAYER -> (1 until n).filter { s.places[it].mark != app.ludus.core.Mark.OUT && (game != Game.FISH || s.places[it].hand.isNotEmpty()) }.random(random); app.ludus.core.Ask.RANK -> s.claims.random(random) }))
                    continue
                }
                val can = stage.spots.filter { it.playable }
                // The part of a card that isn't covered by the next one.
                val card = can.randomOrNull(random)
                if (card == null || random.nextInt(9) == 0) {
                    s.buttons.randomOrNull(random)?.let { b -> if (b.act == Do.SNAP || b.act == Do.GRAB) stage.onAct(app.ludus.core.Act(b.act, if (b.act == Do.SNAP) s.pile.takeLast(1).map { it.id } else emptyList(), 500)) else stage.press(b.act) }
                    // A finger that wanders about without doing anything.
                    if (stage.down(random.nextInt(720).toFloat(), 1300f)) { stage.move(random.nextInt(720).toFloat(), 1305f); stage.cancel() }
                    continue
                }
                if (stage.favourite >= 0) { stage.crown(); continue }
                if (game == Game.SPOONS && random.nextInt(5) == 0 && s.buttons.any { it.act == Do.GRAB && it.hot }) { stage.grab(); continue }
                if (game == Game.MAID && s.target > 0) {
                    // Along the hand, then either pull one down or press it again.
                    val a = can.random(random)
                    if (!stage.down(a.box.centerX(), a.box.centerY())) { misses++; continue }
                    drags++; stage.move(card.box.centerX(), card.box.centerY())
                    if (random.nextBoolean()) { for (k in 1..12) { stage.move(card.box.centerX(), card.box.centerY() + k * 25f); stage.step(0.016f) }; stage.up(card.box.centerX(), card.box.centerY() + 300) }
                    else { stage.up(card.box.centerX(), card.box.centerY()); stage.step(0.02f); if (stage.ready) stage.play() }
                    continue
                }
                val x = card.box.left + 12; val y = card.box.top + if (card.id < 0) 60 else 40
                if (card.id < 0) { stage.poke(x + 30, y); continue }
                if (!stage.down(x, y)) { misses++; continue }
                drags++
                if (s.together == app.ludus.core.Together.SWAP) { stage.up(x, y); if (random.nextInt(4) == 0) stage.onAct(app.ludus.core.Act(Do.READY)) }
                else if (random.nextBoolean()) { for (k in 1..12) { stage.move(x + k, y - k * 25f); stage.step(0.016f) }; stage.up(x + 12, y - 300) }
                else {
                    stage.up(x, y)
                    // Some people press the person, and others press the button.
                    if (stage.ready && s.asks.isNotEmpty() && random.nextBoolean()) { val who = stage.seatsAt().random(random); stage.poke(who.first, who.second) } else if (stage.ready) stage.play()
                }
            }
            say("${if (rules.over) "ok  " else "STUCK"} $game, $n players, seed $seed: $drags touches, $yes accepted, $no refused, $misses missed, $late late, ${now / 60_000} min")
        }
    }

    /** "SHITHEAD NEON 4 7 BURN,OVER" is that game in that theme, with four players and seed 7, stopping at those moments. */
    private fun games(want: String) {
        for (one in want.split(";")) {
            val (g, l, n, seed, moments) = one.trim().split(" ")
            game(Game.valueOf(g), Look.valueOf(l), n.toInt(), seed.toInt(), moments.split(",").toMutableList())
        }
    }

    private fun game(game: Game, look: Look, players: Int, seed: Int, moments: MutableList<String>) {
        val w = 720; val h = 1600
        val names = listOf("Alex", "Biscuit", "Mabel", "Gravy", "Dodger", "Nettle", "Otis", "Pickle").take(players)
        val words = if (game == Game.TASTE) words() else Words()
        val rules = Rules.of(game, names, game.house.filter { it.usual }.toSet(), Random(seed), words)
        // Higher numbers are for looking at the clocks, and at a table that gives nothing away.
        if (seed >= 50) rules.limit = 12_000; rules.hints = seed < 80
        val seats = names.mapIndexed { i, s -> Seat("$i", s, bot = guises[i].who == Guise.ROBOT, place = i, guise = guises[i]) }
        val stage = Stage(shelf, 1.75f)
        stage.dress(Style.of(look, shelf))
        stage.size(w.toFloat(), h.toFloat(), 42f, 42f)
        var now = 0L
        fun tell() {
            stage.show(View(12, "0", "0", seats, game, game.house.filter { it.usual }.toSet(), hints = rules.hints, show = rules.view(0), beats = rules.beats.toList()))
            rules.beats.clear()
        }
        rules.begin(now); tell()
        val plans = HashMap<Int, Pair<Long, app.ludus.core.Act>>()
        var thought = -1
        var wait = -1f
        var name = ""
        var shot = 0
        while (now < 3_600_000) {
            now += 20
            var changed = rules.tick(now)
            if (thought != rules.version) { thought = rules.version; plans.clear(); for (p in names.indices) rules.plan(p)?.let { plans[p] = now + it.delay to it.act } }
            for ((p, plan) in plans.entries.toList()) if (now >= plan.first) { plans.remove(p); if (rules.act(p, plan.second, now)) { changed = true; break } }
            if (changed) {
                val seen = rules.beats.map { it.fx.name }
                val show = rules.show(0)
                val state = buildList { if (show.turn == 0 && !show.over) add("MINE"); if (show.turn == 0 && show.pile.isNotEmpty() && show.game == Game.SEVENS && show.pile.size > 22) add("LATE"); if (show.game == Game.TASTE && show.turn == 0) add(if (show.judging) "JUDGING" else "JUDGE"); if (show.places[0].mark == app.ludus.core.Mark.OUT && !show.over) add("GONE"); if (show.over) add("OVER"); if (show.answers.any { it.cards.any { c -> c.face != Face.Back } } && show.answers.none { it.won }) add("ANSWERS"); if (show.places[0].hand.size > 13) add("BIG"); if (show.places[0].hand.isEmpty() && show.places[0].up.isNotEmpty()) add("FRONT") }
                tell()
                if (wait < 0) (seen + state).firstOrNull { it in moments }?.let { name = it; moments.remove(it); wait = when (it) { "BURN" -> 0.42f; "BOOM" -> 0.22f; "OVER" -> 2.2f; "DEAL" -> 0.35f; "PLAY" -> 0.1f; "MINE", "BIG", "FRONT" -> 0.9f; "ANSWERS" -> 7f; "JUDGE" -> 0.5f; "JUDGING" -> 2.2f; "LIAR", "HONEST", "SNAP", "CHAOS", "REVOLT", "PICKED" -> 0.5f; else -> 0.4f } }
            }
            stage.step(0.02f)
            if (wait >= 0) {
                wait -= 0.02f
                if (name == "GONE" && wait > 0 && wait < 0.36f) { val e = app.ludus.core.Emote(listOf("🎉", "Bollocks!", "🐔", "🍆")[(wait * 50).toInt() % 4], move = app.ludus.core.Move.entries[(wait * 50).toInt() % 6]); stage.cheer("0", e, 1); stage.cheer("2", app.ludus.core.Cheers.CLOWN, 2) }
                if (wait < 0) { save("$game-$look-$name", picture(w, h) { stage.draw(it) }); say("$game $look $name line='${rules.show(0).line}'"); if (++shot > 0 && moments.isEmpty()) return }
            }
            if (rules.over && wait < 0) { say("$game $look never saw $moments"); return }
        }
    }
}
