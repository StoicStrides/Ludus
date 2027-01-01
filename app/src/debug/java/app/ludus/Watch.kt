package app.ludus

import android.app.Activity
import android.graphics.Canvas
import android.os.Bundle
import android.util.Log
import android.view.View
import app.ludus.core.Game
import app.ludus.core.House
import app.ludus.core.Rules
import app.ludus.core.Seat
import app.ludus.core.Words
import kotlin.random.Random

/** The computers play every game on this phone's real screen, at many times the usual speed, so that any effect it can't draw shows up. */
class Watch : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Feel.vibration = 0; Feel.sounds = false
        setContentView(Screen(this))
    }

    private inner class Screen(activity: Activity) : View(activity) {
        private val shelf = Shelf(activity)
        private val games = Game.entries.map { g -> g to Look.entries[(g.ordinal + 1) % 8] }.iterator()
        private var rules: Rules? = null
        private var stage: Stage? = null
        private var now = 0L
        private var over = 0
        /** Pictures still to be taken closely, since something new has just happened. */
        private var fuss = 0
        private var frames = 0
        private var name = ""
        private val seen = HashSet<String>()
        private val plans = HashMap<Int, Pair<Long, app.ludus.core.Act>>()
        private var thought = -1
        private lateinit var tell: () -> Unit

        private fun next(): Boolean {
            if (!games.hasNext()) return false
            val (game, look) = games.next()
            name = "$game $look"
            val house = game.house.filter { it.usual }.toSet()
            val names = List(4) { listOf("Alex", "Biscuit", "Mabel", "Gravy")[it] }
            val r = Rules.of(game, names, house, Random(5), if (game == Game.TASTE) Store(context).words(setOf(House.RUDE)) else Words())
            val s = Stage(shelf, resources.displayMetrics.density)
            s.dress(Style.of(look, shelf)); s.size(width.toFloat(), height.toFloat(), 80f, 60f)
            tell = { if (r.beats.any { it.fx !in listOf(app.ludus.core.Fx.PLAY, app.ludus.core.Fx.PASS, app.ludus.core.Fx.CLAIM, app.ludus.core.Fx.FLIP, app.ludus.core.Fx.SINGE) && seen.add(name + it.fx.name) }) fuss = 3; s.show(app.ludus.core.View(1, "0", "0", names.mapIndexed { i, n -> Seat("$i", n, bot = i > 0, place = i) }, game, house, show = r.view(0), beats = r.beats.toList())); r.beats.clear() }
            rules = r; stage = s; now = 0; over = 0; thought = -1; plans.clear()
            r.begin(now); tell()
            return true
        }

        override fun onDraw(c: Canvas) {
            if (width == 0) return
            if (rules == null || over > 5 || frames > 130) {
                if (rules != null) Log.i("Watch", "ok: $name, $frames pictures")
                frames = 0
                if (!next()) { Log.i("Watch", "done, saw ${seen.map { it.substringAfterLast(' ').removePrefix("CLASSIC").removePrefix("LIVELY").removePrefix("NEON").removePrefix("PUB") }.toSet().sorted()}"); finish(); return }
            }
            val r = rules!!; val s = stage!!
            frames++
            // Slower just after something happens, so that its effect gets drawn.
            val until = if (r.over) 8 else if (fuss > 0) { fuss--; 9 } else 110
            for (k in 0 until until) {
                if (fuss == 3) break
                now += 20
                var changed = r.tick(now)
                if (thought != r.version) { thought = r.version; plans.clear(); for (p in 0 until 4) r.plan(p)?.let { plans[p] = now + it.delay to it.act } }
                for ((p, plan) in plans.entries.toList()) if (now >= plan.first) { plans.remove(p); if (r.act(p, plan.second, now)) { changed = true; break } }
                if (changed) tell()
                s.step(0.02f)
            }
            if (r.over) over++
            s.draw(c)
            postInvalidateOnAnimation()
        }
    }
}
