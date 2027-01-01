package app.ludus

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Every vibration and sound in Ludus. The vibrations are layered the way they are in Sonus, Filex and Quid. The phone's
 * own touch-vibration switch still wins, and there are no sounds while the phone is set to silent or vibrate.
 */
object Feel {
    /** 0 is off, 1 is light and 2 is full. */
    @Volatile var vibration = 2
    @Volatile var sounds = true
    @Volatile var look = Look.CLASSIC
        set(value) { if (field != value) { field = value; synchronized(waves) { waves.clear() } } }

    private class P(val prim: Int, val scale: Float, val delay: Int = 0)

    private const val TICK = Composition.PRIMITIVE_TICK
    private const val LOW = Composition.PRIMITIVE_LOW_TICK
    private const val CLICK = Composition.PRIMITIVE_CLICK
    private const val THUD = Composition.PRIMITIVE_THUD
    private const val RISE = Composition.PRIMITIVE_QUICK_RISE
    private const val FALL = Composition.PRIMITIVE_QUICK_FALL
    private const val SPIN = Composition.PRIMITIVE_SPIN

    private var motor: Vibrator? = null
    private var audio: AudioManager? = null
    private var can: Set<Int> = emptySet()
    @Volatile private var lastTick = 0L
    @Volatile private var busyUntil = 0L

    // Never on the drawing thread.
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "ludus-feel").apply { isDaemon = true } }

    fun start(context: Context) {
        if (motor != null) return
        motor = context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
        audio = context.getSystemService(AudioManager::class.java)
        can = listOf(TICK, LOW, CLICK, THUD, RISE, FALL, SPIN).filter { motor?.areAllPrimitivesSupported(it) == true }.toSet()
    }

    val canVibrate: Boolean get() = motor != null && vibration > 0

    /** [ms] is how long it needs to be left alone for, so that small ticks don't cut it short. */
    private fun send(fallback: Int, ms: Int, vararg ps: P) {
        val level = vibration
        val v = motor ?: return
        if (level == 0) return
        val now = SystemClock.uptimeMillis()
        if (ms == 0 && now < busyUntil) return
        if (ms > 0) busyUntil = now + ms
        worker.execute {
            runCatching {
                val effect = if (TICK in can && CLICK in can) VibrationEffect.startComposition().also { c ->
                    for (p in ps) {
                        val prim = if (p.prim in can) p.prim else if (p.prim == LOW) TICK else CLICK
                        c.addPrimitive(prim, (p.scale * if (level == 1) 0.5f else 1f).coerceIn(0.05f, 1f), p.delay)
                    }
                }.compose() else VibrationEffect.createPredefined(fallback)
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            }
        }
    }

    private const val SMALL = VibrationEffect.EFFECT_TICK
    private const val MEDIUM = VibrationEffect.EFFECT_CLICK
    private const val BIG = VibrationEffect.EFFECT_HEAVY_CLICK
    private const val TWICE = VibrationEffect.EFFECT_DOUBLE_CLICK

    // --- Your finger ---

    fun tap() = send(SMALL, 0, P(TICK, 0.6f))
    fun toggle(on: Boolean) = send(SMALL, 0, if (on) P(THUD, 0.5f) else P(TICK, 0.4f))

    /** Your finger moving from one card to the next. */
    fun riffle() {
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < 18) return
        lastTick = now
        send(SMALL, 0, P(TICK, 0.45f))
        play(Noise.RIFFLE, 0.25f)
    }

    fun lift() = send(SMALL, 0, P(LOW, 0.5f), P(TICK, 0.5f, 10))
    fun fling() { send(SMALL, 0, P(RISE, 0.35f)); play(Noise.SWISH, 0.6f) }
    fun nope() { send(TWICE, 90, P(LOW, 0.9f), P(LOW, 0.7f, 45)); play(Noise.NOPE, 0.5f) }

    // --- Cards ---

    /** A card landing on the pile. Yours are firmer than other people's. */
    fun land(mine: Boolean) { send(if (mine) MEDIUM else SMALL, 0, P(THUD, if (mine) 0.75f else 0.28f), P(TICK, if (mine) 0.4f else 0.15f, 12)); play(Noise.CARD, if (mine) 1f else 0.7f) }
    fun deal() { send(SMALL, 0, P(TICK, 0.35f)); play(Noise.SWISH, 0.4f) }
    fun spoon() { send(MEDIUM, 0, P(CLICK, 0.8f), P(TICK, 0.5f, 30)); play(Noise.SPOON, 0.8f) }
    fun yourGo() { send(MEDIUM, 0, P(TICK, 0.5f), P(CLICK, 0.65f, 70)); play(Noise.TURN, 0.45f) }
    fun shuffle() { send(MEDIUM, 420, *Array(9) { P(TICK, 0.2f + it * 0.07f, 26) }); play(Noise.SHUFFLE, 0.8f) }

    /** A whole pile coming your way, one card after another. */
    fun pileOn(n: Int) { send(BIG, 500, *Array(n.coerceIn(2, 14)) { P(LOW, 0.4f + 0.5f * it / 14, 16) }, P(THUD, 1f, 40)); play(Noise.SHUFFLE, 1f) }
    fun burn() { send(BIG, 700, P(RISE, 1f), P(THUD, 0.9f, 20), *Array(12) { P(TICK, 0.75f * (1f - it / 13f), 22 + it * 3) }); play(Noise.FIRE, 1f) }
    fun clear() { send(MEDIUM, 160, P(RISE, 0.4f), P(TICK, 0.5f, 30)); play(Noise.SWISH, 0.9f) }
    fun power(up: Boolean) { send(MEDIUM, 120, if (up) P(RISE, 0.7f) else P(FALL, 0.8f), P(CLICK, 0.6f, 20)); play(if (up) Noise.UP else Noise.DOWN, 0.6f) }
    fun hit(n: Int) { send(BIG, 260, *Array(n.coerceIn(2, 8)) { P(CLICK, (0.5f + it * 0.1f).coerceAtMost(1f), 38) }); play(Noise.ZAP, 0.8f) }
    fun spin() { send(MEDIUM, 200, P(SPIN, 0.6f), P(TICK, 0.5f, 20)); play(Noise.UP, 0.5f) }

    // --- Moments ---

    fun shout() { send(BIG, 200, P(CLICK, 1f), P(THUD, 1f, 50)); play(Noise.SHOUT, 0.8f) }
    fun suspense() { send(MEDIUM, 1_200, *Array(7) { P(LOW, 0.4f + it * 0.09f, 130 - it * 10) }); play(Noise.ROLL, 0.7f) }
    fun guilty() { send(BIG, 500, P(THUD, 1f), P(THUD, 1f, 90), P(FALL, 1f, 60)); play(Noise.GUILTY, 0.9f) }
    fun innocent() { send(TWICE, 300, P(CLICK, 0.6f), P(CLICK, 0.9f, 80), P(TICK, 0.5f, 60)); play(Noise.DING, 0.8f) }

    /** One tick of the bomb. It's silent, or everyone in the room would know as well. */
    fun fuse(heat: Int) = when (heat) {
        0 -> send(SMALL, 0, P(LOW, 0.35f))
        1 -> send(SMALL, 0, P(LOW, 0.6f))
        2 -> send(SMALL, 0, P(TICK, 0.7f), P(LOW, 0.5f, 30))
        3 -> send(MEDIUM, 0, P(CLICK, 0.7f))
        else -> send(BIG, 0, P(CLICK, 1f))
    }

    fun boom() { send(BIG, 1_400, P(THUD, 1f), P(CLICK, 1f), P(THUD, 1f, 30), P(SPIN, 1f, 20), P(THUD, 0.9f, 40), *Array(8) { P(LOW, 0.9f - it * 0.1f, 40 + it * 12) }); play(Noise.BOOM, 1f) }
    fun splash() { send(MEDIUM, 160, P(FALL, 0.8f), P(TICK, 0.5f, 30)); play(Noise.SPLASH, 0.8f) }
    fun splat() { send(BIG, 200, P(THUD, 1f), P(LOW, 0.6f, 60)); play(Noise.SPLAT, 0.9f) }
    fun slam() { send(BIG, 250, P(THUD, 1f), P(CLICK, 1f), P(TICK, 0.6f, 40)); play(Noise.SLAM, 1f) }
    fun arrive() { send(MEDIUM, 0, P(TICK, 0.5f), P(THUD, 0.5f, 60)); play(Noise.TURN, 0.5f) }
    fun win() { send(TWICE, 900, P(CLICK, 0.7f), P(CLICK, 0.8f, 90), P(CLICK, 0.9f, 90), P(THUD, 1f, 120), *Array(6) { P(TICK, 0.6f - it * 0.08f, 60) }); play(Noise.WIN, 0.9f) }
    fun lose() { send(BIG, 500, P(FALL, 1f), P(THUD, 0.8f, 100)); play(Noise.LOSE, 0.8f) }
    fun bounce() { send(SMALL, 0, P(TICK, 0.25f)) }

    /** Someone's finger has stopped on one of your cards. Nobody else can hear it. */
    fun touched() = send(MEDIUM, 0, P(LOW, 0.8f), P(TICK, 0.8f, 30))
    /** You've picked up the joker, and mustn't let on. */
    fun secret() = send(BIG, 700, P(THUD, 1f), P(FALL, 1f, 60), P(THUD, 0.8f, 160), P(THUD, 0.6f, 160))
    fun relief() = send(TWICE, 300, P(RISE, 0.5f), P(TICK, 0.7f, 40), P(TICK, 0.5f, 70))
    /** Order! Order! */
    fun gavel() { send(BIG, 700, P(THUD, 1f), P(CLICK, 1f), P(THUD, 1f, 240), P(CLICK, 1f)); play(Noise.GAVEL, 1f) }

    /** Every sound that an emote can have is one of the noises here, with the same name. */
    fun noise(sound: app.ludus.core.Sound): Noise? = Noise.entries.firstOrNull { it.name == sound.name }
    fun sample(sound: app.ludus.core.Sound) { noise(sound)?.let { play(it, 0.8f) } }
    /** Your time's nearly up. [n] is how many seconds are left. */
    fun hurry(n: Int) { send(MEDIUM, 0, P(CLICK, 1f - n * 0.1f), P(TICK, 0.7f, 90)); play(Noise.TICK, 1.05f - n * 0.13f) }

    private var cheeredAt = 0L
    /** Making a scene. Your own you can feel, and a lot of them at once only sound like a lot. */
    fun cheer(sound: app.ludus.core.Sound, mine: Boolean, big: Boolean) {
        val noise = noise(sound)
        if (big) send(BIG, 200, P(THUD, 1f), P(CLICK, 0.9f, 30)) else if (mine) send(SMALL, 0, P(TICK, 0.7f))
        val now = SystemClock.uptimeMillis()
        if (noise == null || !big && now - cheeredAt < 85) return
        cheeredAt = now
        play(noise, if (big) 1f else if (mine) 0.75f else 0.55f)
    }

    // --- Sounds, made here rather than kept as files ---

    enum class Noise { RIFFLE, SWISH, CARD, SHUFFLE, NOPE, TURN, FIRE, UP, DOWN, ZAP, SHOUT, ROLL, GUILTY, DING, BOOM, SPLASH, SPLAT, SLAM, WIN, LOSE, GAVEL, HAHA, BONE, HONK, BOING, SOB, WHOOSH, CLAP, CLUCK, FART, HORN, WOMP, SNORE, KISS, SPOON, BADUM, CRICKETS, DOOM, SIREN, BARK, MEOW, MOO, BURP, POP, TILL, TADA, SCREAM, GLUG, OOH, BUZZER, TICK,
        QUACK, OINK, NEIGH, BAA, RIBBIT, CHIRP, ROAR, HOWL, HISS, BUZZ, SQUEAK, MWAHAHA, GIGGLE,
        GASP, SNEEZE, COUGH, RASPBERRY, SLURP, CRUNCH, SLAP, PUNCH, GHOST, ROBOT, LASER, COIN, LEVEL,
        GAMEOVER, DRUMS, GONG, BELL, JINGLE, WHISTLE, PHWOAR, SLIDE, KAZOO, VUVUZELA, GUITAR, THUNDER, SMASH,
        HEART, SCRATCH, PHONE, DOORBELL, KNOCK, VROOM, TRAIN, UFO, MAGIC, BOO, CROWD, CAMERA,
    }

    private const val RATE = 32_000
    private val waves = HashMap<Noise, ShortArray>()
    private var playing = 0

    private fun play(noise: Noise, volume: Float) {
        if (!sounds || audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val style = look
        worker.execute {
            // More than a handful at once is just mush.
            if (playing > 9) return@execute
            runCatching {
                val pcm = synchronized(waves) { waves.getOrPut(noise) { pcm(make(noise, style).also { if (noise >= Noise.HAHA && noise != Noise.SPOON) level(it) }) } }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
                track.write(pcm, 0, pcm.size)
                // No two cards ever sound quite the same.
                if (noise == Noise.CARD || noise == Noise.RIFFLE || noise == Noise.SWISH || noise >= Noise.HAHA && noise != Noise.SPOON && noise != Noise.TICK) track.playbackRate = (RATE * (0.9f + Random.nextFloat() * 0.22f)).toInt()
                track.setVolume(volume)
                track.play()
                playing++
                worker.schedule({ playing--; runCatching { track.release() } }, pcm.size * 1_150L / RATE + 120, TimeUnit.MILLISECONDS)
            }
        }
    }

    /** Makes the emotes about as loud as each other, going by the loudest tenth of a second of each. */
    fun level(wave: FloatArray) {
        val n = (RATE / 10).coerceAtMost(wave.size)
        var sum = 0.0; var most = 0.0
        for (i in wave.indices) { sum += wave[i] * wave[i]; if (i >= n) sum -= wave[i - n] * wave[i - n]; most = maxOf(most, sum) }
        val gain = minOf(0.2f / kotlin.math.sqrt(most / n).toFloat().coerceAtLeast(0.001f), 0.8f / wave.maxOf { abs(it) }.coerceAtLeast(0.001f), 12f)
        for (i in wave.indices) wave[i] *= gain
    }

    private fun pcm(wave: FloatArray): ShortArray {
        val top = wave.maxOf { abs(it) }.coerceAtLeast(0.01f)
        val gain = if (top > 0.95f) 0.95f / top else 1f
        return ShortArray(wave.size) { (wave[it] * gain * Short.MAX_VALUE).toInt().toShort() }
    }

    /** A place to mix a sound out of hiss and notes. */
    private class Mix(ms: Int) {
        val wave = FloatArray(RATE * ms / 1000)
        private val random = Random(7)

        /** Hiss between two pitches, which dies away. [grain] breaks it up into crackles. */
        fun hiss(at: Int, ms: Int, low: Float, high: Float, volume: Float, fade: Float = 5f, attack: Float = 0.002f, grain: Float = 0f, toHigh: Float = high) {
            var a = 0f; var b = 0f; var hold = 1f
            val n = RATE * ms / 1000
            for (i in 0 until n) {
                val at0 = RATE * at / 1000 + i
                if (at0 >= wave.size) break
                val t = i / n.toFloat()
                val h = high * (toHigh / high).pow(t)
                val x = random.nextFloat() * 2 - 1
                a += (x - a) * (1 - exp(-2 * PI.toFloat() * h / RATE))
                b += (a - b) * (1 - exp(-2 * PI.toFloat() * low / RATE))
                if (grain > 0f && i % 90 == 0) hold = if (random.nextFloat() < grain) random.nextFloat() * 0.15f else 0.5f + random.nextFloat()
                wave[at0] += (a - b) * volume * exp(-fade * t) * (i / (attack * RATE)).coerceAtMost(1f) * ((1 - t) * 12).coerceAtMost(1f) * if (grain > 0f) hold else 1f
            }
        }

        /** A note that slides from one pitch to another. [edge] makes it buzz. */
        fun note(at: Int, ms: Int, from: Float, to: Float = from, volume: Float = 0.3f, fade: Float = 5f, edge: Float = 0f, wobble: Float = 0f) {
            var turn = 0f
            val n = RATE * ms / 1000
            for (i in 0 until n) {
                val at0 = RATE * at / 1000 + i
                if (at0 >= wave.size) break
                val t = i / n.toFloat()
                val pitch = from * (to / from).pow(t) * (1 + wobble * sin(i * 38f / RATE))
                turn = (turn + 2 * PI.toFloat() * pitch / RATE) % (2 * PI.toFloat())
                val pure = sin(turn)
                val body = pure + edge * (sin(3 * turn) / 3 + sin(5 * turn) / 5 + sin(7 * turn) / 7) + 0.18f * sin(2 * turn)
                wave[at0] += body * volume * exp(-fade * t) * (i / (0.003f * RATE)).coerceAtMost(1f) * ((1 - t) * 14).coerceAtMost(1f)
            }
        }
    }

    /** A note with a mouth round it, more or less: buzzing, with one part of it louder than the rest. */
    private fun Mix.voice(at: Int, ms: Int, from: Float, to: Float, volume: Float, open: Float, wobble: Float = 0f) {
        var turn = 0f; var y1 = 0f; var y2 = 0f
        val n = RATE * ms / 1000
        val r = exp(-PI.toFloat() * 170f / RATE); val c = 2 * r * kotlin.math.cos(2 * PI.toFloat() * open / RATE)
        for (i in 0 until n) {
            val k = RATE * at / 1000 + i
            if (k >= wave.size) break
            val t = i / n.toFloat()
            turn = (turn + from * (to / from).pow(t) * (1 + wobble * sin(i * 34f / RATE)) / RATE) % 1f
            val buzz = turn * 2 - 1
            val y = buzz * (1 - r) * 1.6f + c * y1 - r * r * y2
            y2 = y1; y1 = y
            wave[k] += (y * 0.7f + buzz * 0.22f) * volume * (i / (0.012f * RATE)).coerceAtMost(1f) * ((1 - t) * 7).coerceAtMost(1f)
        }
    }

    /** Something flapping, unevenly. */
    private fun Mix.rasp(at: Int, ms: Int, from: Float, to: Float, volume: Float, open: Float = 520f) {
        val random = Random(3); var turn = 0f; var a = 0f; var b = 0f; var rate = 1f
        val n = RATE * ms / 1000
        for (i in 0 until n) {
            val k = RATE * at / 1000 + i
            if (k >= wave.size) break
            val t = i / n.toFloat()
            val step = from * (to / from).pow(t) * rate / RATE
            if (turn + step >= 1f) rate = 0.72f + random.nextFloat() * 0.6f
            turn = (turn + step) % 1f
            val x = (if (turn < 0.42f) 1f else -0.6f) + (random.nextFloat() - 0.5f) * 0.7f
            a += (x - a) * (1 - exp(-2 * PI.toFloat() * open / RATE)); b += (a - b) * (1 - exp(-2 * PI.toFloat() * 70f / RATE))
            wave[k] += (a - b) * volume * (i / (0.01f * RATE)).coerceAtMost(1f) * ((1 - t) * 6).coerceAtMost(1f)
        }
    }

    private fun mix(ms: Int, what: Mix.() -> Unit) = Mix(ms).apply(what).wave

    /** Paper for Classic, squeaks for Personality, circuits for Neon, and oak and brass for the pub. */
    fun make(noise: Noise, look: Look): FloatArray {
        val toy = look == Look.LIVELY
        val neon = look == Look.NEON
        val pub = look == Look.PUB || look == Look.CASINO
        val dots = look == Look.PIXEL
        val snow = look == Look.FESTIVE
        val biro = look == Look.DOODLE
        val edge = if (dots) 1.2f else if (neon) 0.9f else if (toy) 0.15f else 0.05f
        return when (noise) {
            Noise.RIFFLE -> mix(28) { hiss(0, 24, 2_500f, 9_000f, 0.8f, 7f); if (neon) note(0, 22, 1_800f, 2_300f, 0.12f, edge = 0.6f) }
            Noise.SWISH -> mix(130) { hiss(0, 120, 900f, 2_500f, 1.2f, 3f, 0.03f, toHigh = 7_000f); if (neon) note(0, 90, 500f, 1_500f, 0.07f, edge = 0.8f) }
            Noise.CARD -> when {
                toy -> mix(150) { hiss(0, 40, 600f, 5_000f, 0.7f, 8f); note(0, 90, 420f, 640f, 0.34f, 5f) }
                neon -> mix(140) { note(0, 110, 880f, 330f, 0.26f, 6f, 0.9f); hiss(0, 30, 1_500f, 9_000f, 0.5f, 8f) }
                dots -> mix(90) { note(0, 40, 620f, 620f, 0.2f, 1f, 1.2f); note(40, 45, 310f, 310f, 0.2f, 2f, 1.2f) }
                snow -> mix(260) { hiss(0, 70, 300f, 2_200f, 1f, 7f); for (k in 0..1) note(20 + k * 45, 190, 2_350f + k * 420f, volume = 0.07f, fade = 6f) }
                biro -> mix(130) { hiss(0, 110, 1_800f, 6_500f, 0.9f, 3f, grain = 0.5f); note(0, 40, 180f, 130f, 0.3f, 9f) }
                look == Look.CASINO -> mix(150) { hiss(0, 55, 600f, 5_600f, 1f, 8f); for (k in 0..1) note(30 + k * 28, 80, 2_900f - k * 500f, volume = 0.09f, fade = 9f) }
                pub -> mix(170) { note(0, 130, 150f, 95f, 0.8f, 9f); hiss(0, 45, 300f, 3_200f, 0.9f, 8f) }
                else -> mix(110) { hiss(0, 60, 500f, 5_200f, 1.1f, 9f); note(0, 60, 210f, 140f, 0.35f, 9f) }
            }
            Noise.SHUFFLE -> mix(480) { repeat(13) { hiss(it * 32 + (it % 3) * 4, 42, 900f, 6_500f, 0.45f + 0.03f * it, 7f) }; if (toy) repeat(6) { note(it * 70, 50, 380f + it * 70, 460f + it * 80, 0.12f) } }
            Noise.NOPE -> mix(240) { note(0, 100, if (toy) 330f else 185f, if (toy) 250f else 170f, 0.34f, 3f, edge + 0.3f); note(110, 120, if (toy) 260f else 150f, if (toy) 170f else 135f, 0.34f, 4f, edge + 0.3f) }
            Noise.TURN -> mix(420) {
                if (pub) { note(0, 400, 1_046f, volume = 0.24f); note(0, 300, 2_810f, volume = 0.1f, fade = 7f) } else { note(0, 160, 660f, volume = 0.22f, edge = edge); note(90, 300, 990f, volume = 0.24f, edge = edge) }
            }
            Noise.FIRE -> mix(1_300) {
                hiss(0, 1_250, 120f, 700f, 1.3f, 2.4f, 0.09f, toHigh = 2_400f)
                hiss(60, 1_150, 1_800f, 7_500f, 0.9f, 2.6f, 0.05f, grain = 0.86f)
                note(0, 380, 70f, 45f, 0.7f, 3f)
                if (neon) note(0, 900, 1_900f, 90f, 0.24f, 2f, 1f, 0.05f)
                if (toy) note(80, 500, 900f, 260f, 0.25f, 2f, 0.1f, 0.12f)
            }
            Noise.UP -> mix(300) { note(0, 280, 330f, 990f, 0.3f, 2.5f, edge); if (pub) hiss(0, 40, 300f, 2_500f, 0.5f) }
            Noise.DOWN -> mix(320) { note(0, 300, 700f, 175f, 0.32f, 2.5f, edge); if (pub) hiss(0, 40, 300f, 2_500f, 0.5f) }
            Noise.ZAP -> mix(360) {
                if (pub) repeat(2) { note(it * 110, 150, 130f, 85f, 0.9f, 8f); hiss(it * 110, 50, 250f, 2_600f, 0.9f, 7f) }
                else { note(0, 300, 1_500f, 110f, 0.34f, 2.5f, edge + 0.4f, 0.08f); hiss(0, 110, 900f, 7_000f, 0.45f, 5f) }
            }
            Noise.SHOUT -> mix(460) { for ((i, f) in listOf(392f, 523f, 659f).withIndex()) note(i * 55, 330, f, f * 1.01f, 0.26f, 3f, edge + 0.45f); hiss(0, 60, 500f, 5_000f, 0.5f, 6f) }
            Noise.ROLL -> mix(1_350) { repeat(42) { i -> val v = 0.18f + 0.6f * i / 42; hiss((i * 30.5f).toInt(), 40, 200f, 2_600f, v, 6f); note((i * 30.5f).toInt(), 40, 175f, 150f, v * 0.5f, 6f) } }
            Noise.GUILTY -> mix(900) { for ((i, f) in listOf(311f, 294f, 277f, 247f).withIndex()) note(i * 150, if (i == 3) 430 else 160, f, if (i == 3) f * 0.86f else f, 0.32f, 1.6f, edge + 0.55f, if (i == 3) 0.03f else 0f) }
            Noise.DING -> mix(900) { note(0, 850, 1_318f, volume = 0.3f, fade = 5f, edge = edge * 0.5f); note(0, 600, 3_540f, volume = 0.1f, fade = 7f); note(120, 700, 1_760f, volume = 0.26f, fade = 5f, edge = edge * 0.5f) }
            Noise.BOOM -> mix(1_900) {
                note(0, 1_500, 120f, 28f, 1.1f, 2.6f)
                hiss(0, 1_800, 30f, 3_800f, 1.8f, 4.2f, 0.001f, toHigh = 160f)
                hiss(120, 1_600, 1_200f, 6_500f, 0.6f, 3.6f, grain = 0.9f)
                if (neon) note(0, 700, 2_400f, 50f, 0.3f, 2f, 1f)
                if (toy) note(250, 700, 700f, 180f, 0.25f, 2f, 0f, 0.15f)
            }
            Noise.SPLASH -> mix(480) { hiss(0, 440, 500f, 6_500f, 0.9f, 4f, 0.01f, toHigh = 1_100f); repeat(5) { note(60 + it * 55, 60, 500f + it * 130, 900f + it * 180, 0.13f) } }
            Noise.SPLAT -> mix(260) { hiss(0, 230, 150f, 2_600f, 1.3f, 6f, toHigh = 500f); note(0, 150, 240f, 80f, 0.6f, 5f) }
            Noise.SLAM -> mix(420) { note(0, 300, 170f, 55f, 1f, 6f); hiss(0, 130, 300f, 6_500f, 1.3f, 7f); if (neon) note(30, 330, 660f, 1_320f, 0.22f, 3f, 1f); if (toy) note(40, 240, 520f, 1_040f, 0.3f, 3f) }
            Noise.WIN -> mix(1_500) {
                for ((i, f) in listOf(523f, 659f, 784f, 1_047f, 1_319f).withIndex()) { note(i * 105, if (i == 4) 900 else 260, f, volume = 0.26f, fade = 3f, edge = edge + 0.15f); if (pub) note(i * 105, 300, f * 2.7f, volume = 0.06f, fade = 7f) }
                note(420, 950, 784f, volume = 0.16f, fade = 3f, edge = edge); note(420, 950, 262f, volume = 0.24f, fade = 3f, edge = edge)
            }
            Noise.LOSE -> mix(1_000) { for ((i, f) in listOf(392f, 370f, 349f).withIndex()) note(i * 170, 180, f, volume = 0.28f, fade = 2f, edge = edge + 0.4f); note(510, 460, 330f, 220f, 0.3f, 2f, edge + 0.4f, 0.04f) }
            Noise.GAVEL -> mix(900) { for (at in listOf(0, 265)) { note(at, 160, 230f, 120f, 1f, 9f); note(at, 90, 780f, 640f, 0.4f, 10f); hiss(at, 60, 400f, 4_500f, 1.2f, 8f); hiss(at + 40, 500, 200f, 900f, 0.25f, 5f) } }
            Noise.SPOON -> mix(700) { for ((k, f) in listOf(2_100f, 3_370f, 5_240f).withIndex()) note(0, 640 - k * 140, f, volume = 0.24f - k * 0.06f, fade = 6f); hiss(0, 25, 2_000f, 9_000f, 0.7f, 8f) }
            Noise.HAHA -> mix(560) { repeat(4) { k -> voice(k * 125, 95, 390f - k * 32, 300f - k * 25, 0.5f, 900f); hiss(k * 125, 40, 1_200f, 4_000f, 0.25f, 5f) } }
            Noise.BONE -> mix(330) { for ((k, f) in listOf(880f, 740f, 988f).withIndex()) { note(k * 75, 90, f, volume = 0.4f, fade = 11f); hiss(k * 75, 20, 1_500f, 6_000f, 0.5f, 9f) } }
            Noise.HONK -> mix(420) { voice(0, 150, 440f, 415f, 0.55f, 1_100f); voice(190, 200, 370f, 330f, 0.55f, 950f) }
            Noise.BOING -> mix(420) { note(0, 400, 170f, 420f, 0.5f, 3f, 0.3f, 0.35f) }
            Noise.SOB -> mix(720) { for (k in 0..2) voice(k * 220, 200, 620f - k * 60, 390f - k * 40, 0.42f, 1_300f) }
            Noise.WHOOSH -> mix(420) { hiss(0, 400, 200f, 900f, 1.6f, 2.5f, 0.12f, toHigh = 4_200f) }
            Noise.CLAP -> mix(330) { for (k in 0..5) hiss(k * 47 + k % 2 * 9, 34, 900f, 4_200f, 1.3f, 9f, 0.0005f) }
            Noise.CLUCK -> mix(560) { for (k in 0..2) voice(k * 105, 55, 520f, 690f, 0.42f, 1_700f); voice(325, 215, 610f, 980f, 0.6f, 1_900f) }
            Noise.FART -> mix(620) { rasp(0, 590, 118f, 62f, 1f) }
            Noise.HORN -> mix(900) { for ((at, ms) in listOf(0 to 120, 150 to 120, 300 to 560)) for (f in listOf(466f, 587f, 699f)) note(at, ms, f, f * 0.985f, 0.26f, 0.5f, 1.6f) }
            Noise.WOMP -> mix(1_250) { for ((k, f) in listOf(311f, 294f, 277f, 262f).withIndex()) voice(k * 215, if (k == 3) 560 else 190, f, if (k == 3) f * 0.8f else f * 0.97f, 0.55f, 900f, if (k == 3) 0.05f else 0f) }
            Noise.SNORE -> mix(1_050) { rasp(0, 520, 62f, 74f, 0.7f, 900f); hiss(560, 460, 900f, 2_600f, 0.5f, 2.5f, 0.12f) }
            Noise.KISS -> mix(190) { hiss(0, 90, 1_400f, 2_600f, 0.7f, 2f, 0.05f, toHigh = 6_500f); note(80, 90, 900f, 1_900f, 0.3f, 6f) }
            Noise.BADUM -> mix(1_050) { for ((at, f) in listOf(0 to 190f, 150 to 140f)) { note(at, 130, f, f * 0.6f, 0.9f, 7f); hiss(at, 50, 300f, 3_000f, 0.7f, 8f) }; hiss(330, 700, 4_500f, 11_000f, 1.1f, 5f); note(330, 60, 120f, 60f, 0.7f, 6f) }
            Noise.CRICKETS -> mix(1_300) { for (set in 0..2) for (k in 0..3) note(set * 430 + k * 48, 36, 4_350f, 4_500f, 0.16f, 3f, 0.4f) }
            Noise.DOOM -> mix(1_500) { for ((k, f) in listOf(196f, 185f, 139f).withIndex()) for (m in listOf(1f, 1.5f, 2f, 3.01f)) note(k * 270, if (k == 2) 950 else 230, f * m, volume = 0.3f / m, fade = if (k == 2) 2.2f else 3f, edge = 1.4f) }
            Noise.SIREN -> mix(1_300) { for (k in 0..1) for (h in listOf(1f, 2f)) { note(k * 620, 310, 700f * h, 700f * h, 0.32f / h, 0.4f, 1.3f); note(k * 620 + 310, 310, 930f * h, 930f * h, 0.32f / h, 0.4f, 1.3f) } }
            Noise.BARK -> mix(420) { for (k in 0..1) { voice(k * 200, 120, 430f, 190f, 0.9f, 1_000f); hiss(k * 200, 70, 500f, 2_600f, 0.6f, 7f) } }
            Noise.MEOW -> mix(640) { voice(0, 210, 480f, 760f, 0.5f, 1_250f); voice(200, 400, 760f, 430f, 0.55f, 1_750f, 0.03f) }
            Noise.MOO -> mix(1_050) { voice(0, 330, 128f, 168f, 0.75f, 380f); voice(320, 690, 168f, 116f, 0.8f, 640f, 0.02f) }
            Noise.BURP -> mix(720) { rasp(0, 700, 92f, 58f, 0.95f, 820f); voice(0, 680, 105f, 70f, 0.4f, 620f, 0.12f) }
            Noise.POP -> mix(150) { note(0, 90, 320f, 1_250f, 0.8f, 9f); hiss(20, 60, 900f, 5_000f, 0.6f, 9f) }
            Noise.TILL -> mix(720) { hiss(0, 60, 900f, 5_500f, 0.8f, 7f); hiss(90, 60, 700f, 4_000f, 0.7f, 7f); for (f in listOf(2_093f, 3_136f, 4_186f)) note(180, 520, f, volume = 0.24f, fade = 6f) }
            Noise.TADA -> mix(1_150) { for (f in listOf(392f, 494f, 587f)) { note(0, 130, f, volume = 0.26f, fade = 2f, edge = 1.2f); note(160, 950, f * 1.335f, volume = 0.28f, fade = 2.4f, edge = 1.2f) } }
            Noise.SCREAM -> mix(760) { voice(0, 180, 620f, 1_180f, 0.6f, 2_100f, 0.04f); voice(170, 570, 1_180f, 820f, 0.65f, 2_300f, 0.09f); hiss(60, 600, 1_800f, 5_000f, 0.25f, 3f, 0.05f) }
            Noise.GLUG -> mix(620) { for (k in 0..3) note(k * 145, 110, 210f + k * 45, 420f + k * 60, 0.65f, 5f) }
            Noise.OOH -> mix(620) { voice(0, 190, 290f, 430f, 0.55f, 480f); voice(180, 420, 430f, 270f, 0.6f, 560f, 0.015f) }
            Noise.BUZZER -> mix(640) { for (f in listOf(117f, 124f, 233f)) note(0, 610, f, f, 0.32f, 0.4f, 2f) }
            Noise.TICK -> mix(60) { note(0, 50, 1_850f, 1_500f, 0.7f, 10f); hiss(0, 14, 2_000f, 9_000f, 0.8f, 8f) }
            Noise.QUACK -> mix(430) { for (k in 0..1) voice(k * 200, 165, 330f, 235f, 0.7f, 1_450f) }
            Noise.OINK -> mix(520) { for (k in 0..1) { rasp(k * 230, 130, 95f, 120f, 0.7f, 1_100f); voice(k * 230 + 70, 120, 240f, 400f, 0.5f, 800f) } }
            Noise.NEIGH -> mix(1_050) { voice(0, 1_020, 980f, 430f, 0.7f, 1_500f, 0.16f); hiss(700, 320, 300f, 1_600f, 0.5f, 3f, 0.05f, grain = 0.4f) }
            Noise.BAA -> mix(760) { voice(0, 740, 390f, 330f, 0.7f, 1_150f, 0.07f) }
            Noise.RIBBIT -> mix(560) { rasp(0, 170, 130f, 175f, 0.9f, 1_200f); rasp(230, 290, 150f, 290f, 0.95f, 1_500f) }
            Noise.CHIRP -> mix(620) { for ((at, f) in listOf(0 to 2_500f, 130 to 3_100f, 300 to 2_700f, 390 to 2_700f, 480 to 3_300f)) note(at, 80, f, f * 1.28f, 0.4f, 3f) }
            Noise.ROAR -> mix(1_250) { rasp(0, 1_220, 70f, 46f, 1f, 950f); voice(0, 1_200, 150f, 82f, 0.6f, 620f, 0.09f); hiss(50, 1_050, 200f, 1_500f, 0.6f, 2f, 0.1f) }
            Noise.HOWL -> mix(1_500) { voice(0, 420, 300f, 610f, 0.5f, 620f); voice(400, 1_080, 610f, 360f, 0.55f, 700f, 0.012f) }
            Noise.HISS -> mix(800) { hiss(0, 780, 3_200f, 9_500f, 1.1f, 1.4f, 0.07f) }
            Noise.BUZZ -> mix(850) { voice(0, 430, 215f, 265f, 0.55f, 2_300f, 0.05f); voice(410, 430, 265f, 190f, 0.55f, 2_300f, 0.05f) }
            Noise.SQUEAK -> mix(330) { voice(0, 130, 1_150f, 1_900f, 0.5f, 2_800f); voice(150, 160, 1_750f, 1_050f, 0.5f, 2_600f) }
            Noise.MWAHAHA -> mix(1_450) { voice(0, 290, 125f, 175f, 0.7f, 560f); for (k in 0..4) { voice(300 + k * 215, 165, 205f - k * 17, 145f - k * 11, 0.75f, 760f); hiss(300 + k * 215, 60, 700f, 2_400f, 0.22f, 5f) } }
            Noise.GIGGLE -> mix(640) { repeat(7) { k -> voice(k * 84, 58, 690f + k % 2 * 90 - k * 18, 590f - k * 15, 0.45f, 1_700f); hiss(k * 84, 26, 2_000f, 6_000f, 0.2f, 5f) } }
            Noise.GASP -> mix(620) { hiss(0, 400, 700f, 1_500f, 1.2f, 0.6f, 0.16f, toHigh = 5_200f); voice(40, 330, 300f, 640f, 0.16f, 1_200f) }
            Noise.SNEEZE -> mix(900) { voice(0, 330, 290f, 430f, 0.4f, 900f); hiss(0, 320, 900f, 2_600f, 0.5f, 0.5f, 0.15f); hiss(430, 380, 1_100f, 8_500f, 1.7f, 5f, 0.002f, toHigh = 2_600f); voice(430, 260, 520f, 250f, 0.6f, 1_250f) }
            Noise.COUGH -> mix(560) { for (k in 0..1) { hiss(k * 260, 190, 350f, 2_800f, 1.6f, 6f); voice(k * 260, 150, 260f, 170f, 0.55f, 850f, 0.1f) } }
            Noise.RASPBERRY -> mix(760) { rasp(0, 740, 210f, 125f, 0.9f, 2_300f); hiss(0, 720, 1_500f, 5_500f, 0.3f, 1.5f, 0.02f) }
            Noise.SLURP -> mix(740) { hiss(0, 620, 600f, 1_500f, 1.3f, 0.5f, 0.08f, grain = 0.55f, toHigh = 5_500f); note(560, 130, 420f, 1_500f, 0.4f, 4f) }
            Noise.CRUNCH -> mix(620) { for (k in 0..2) hiss(k * 190, 130, 500f, 5_500f, 1.7f, 5f, 0.001f, grain = 0.75f) }
            Noise.SLAP -> mix(300) { hiss(0, 90, 600f, 7_500f, 2f, 9f, 0.0004f); note(0, 70, 320f, 120f, 0.7f, 8f); hiss(60, 220, 500f, 2_200f, 0.35f, 5f) }
            Noise.PUNCH -> mix(380) { hiss(0, 120, 300f, 900f, 0.8f, 0.5f, 0.06f, toHigh = 2_800f); note(120, 210, 170f, 48f, 1.1f, 6f); hiss(120, 70, 250f, 3_600f, 1.7f, 8f) }
            Noise.GHOST -> mix(1_500) { voice(0, 720, 290f, 500f, 0.35f, 520f, 0.03f); voice(700, 780, 500f, 250f, 0.35f, 520f, 0.03f); note(0, 1_450, 590f, 510f, 0.16f, 1f, 0f, 0.03f); hiss(0, 1_400, 500f, 1_400f, 0.3f, 1f, 0.3f) }
            Noise.ROBOT -> mix(660) { for ((k, f) in listOf(880f, 1_320f, 590f, 1_760f, 440f).withIndex()) note(k * 125, 105, f, f, 0.3f, 0.6f, 1.3f) }
            Noise.LASER -> mix(560) { for (k in 0..1) note(k * 240, 230, 2_900f, 190f, 0.45f, 2.6f, 0.8f) }
            Noise.COIN -> mix(520) { note(0, 75, 988f, 988f, 0.34f, 0.5f, 1.2f); note(75, 430, 1_319f, 1_319f, 0.34f, 3f, 1.2f) }
            Noise.LEVEL -> mix(820) { for ((k, f) in listOf(392f, 494f, 587f, 784f, 988f, 1_175f, 1_568f).withIndex()) note(k * 72, if (k == 6) 370 else 82, f, f, 0.3f, if (k == 6) 3f else 0.6f, 1.2f) }
            Noise.GAMEOVER -> mix(1_250) { for ((k, f) in listOf(523f, 392f, 330f, 262f).withIndex()) note(k * 190, if (k == 3) 650 else 175, f, if (k == 3) f * 0.94f else f, 0.32f, if (k == 3) 2f else 0.8f, 1.3f, if (k == 3) 0.02f else 0f) }
            Noise.DRUMS -> mix(1_500) { repeat(38) { k -> hiss(k * 29, 42, 250f, 3_400f, 0.35f + k * 0.014f, 6f); note(k * 29, 40, 190f, 165f, 0.2f + k * 0.01f, 6f) }; hiss(1_110, 380, 3_500f, 10_500f, 1.3f, 4f); note(1_110, 190, 130f, 55f, 1f, 6f) }
            Noise.GONG -> mix(2_200) { for ((f, v) in listOf(165f to 0.36f, 248f to 0.34f, 392f to 0.34f, 523f to 0.26f, 737f to 0.2f, 1_043f to 0.13f)) note(0, 2_150, f, f * 0.985f, v, 3f, 0f, 0.006f); hiss(0, 700, 400f, 4_200f, 0.5f, 4f, 0.02f) }
            Noise.BELL -> mix(2_000) { for ((m, v) in listOf(0.5f to 0.24f, 1f to 0.36f, 1.19f to 0.2f, 1.5f to 0.16f, 2f to 0.24f, 2.66f to 0.1f)) note(0, 1_950, 330f * m, volume = v, fade = 2f + m * 1.4f); hiss(0, 25, 1_500f, 7_000f, 0.5f, 8f) }
            Noise.JINGLE -> mix(960) { for (k in 0..4) for ((j, f) in listOf(3_900f, 4_870f, 6_100f).withIndex()) { note(k * 175 + j * 9, 150, f, volume = if (k % 2 == 0) 0.2f else 0.12f, fade = 6f); if (j == 0) hiss(k * 175, 70, 5_000f, 11_000f, 0.35f, 7f) } }
            Noise.WHISTLE -> mix(900) { for ((at, ms) in listOf(0 to 190, 260 to 600)) { note(at, ms, 2_750f, 2_820f, 0.38f, 0.4f, 0f, 0.05f); note(at, ms, 2_900f, 2_860f, 0.25f, 0.4f, 0f, 0.05f); hiss(at, ms, 2_200f, 6_000f, 0.16f, 0.5f) } }
            Noise.PHWOAR -> mix(1_050) { note(0, 330, 1_050f, 2_350f, 0.5f, 0.6f); note(430, 200, 1_050f, 1_950f, 0.5f, 0.5f); note(625, 400, 1_950f, 820f, 0.5f, 0.9f) }
            Noise.SLIDE -> mix(900) { note(0, 420, 480f, 1_750f, 0.5f, 0.5f, 0f, 0.012f); note(430, 450, 1_750f, 400f, 0.5f, 0.8f, 0f, 0.012f) }
            Noise.KAZOO -> mix(1_000) { for ((k, f) in listOf(392f, 392f, 440f, 392f, 523f, 494f).withIndex()) voice(listOf(0, 110, 210, 400, 590, 780)[k], listOf(95, 90, 170, 170, 170, 210)[k], f, f * 1.01f, 0.6f, 2_000f, 0.02f) }
            Noise.VUVUZELA -> mix(1_250) { for (f in listOf(233f, 235f, 466f)) { voice(0, 1_220, f * 0.97f, f, 0.45f, 900f) } }
            Noise.GUITAR -> mix(1_500) { for ((at, f) in listOf(0 to 82f, 190 to 82f, 380 to 98f)) for (m in listOf(1f, 1.5f, 2f, 3f)) note(at, if (at == 380) 1_080 else 165, f * m, f * m * 1.002f, 0.34f, if (at == 380) 1.6f else 2f, 2.4f) }
            Noise.THUNDER -> mix(2_100) { hiss(0, 260, 500f, 7_000f, 1.8f, 4f, 0.001f, grain = 0.6f); hiss(120, 1_950, 160f, 900f, 2.8f, 2.6f, 0.05f, grain = 0.4f, toHigh = 320f); note(120, 1_300, 95f, 50f, 0.4f, 2.4f, 0.8f) }
            Noise.SMASH -> mix(950) { hiss(0, 130, 1_500f, 10_500f, 1.7f, 6f, 0.0005f); val at = Random(5); repeat(16) { k -> note(30 + k * 38 + at.nextInt(30), 130, 2_600f + at.nextInt(4_600), volume = 0.3f * (1 - k / 18f), fade = 8f) } }
            Noise.HEART -> mix(1_250) { for (k in 0..1) { note(k * 620, 130, 330f, 170f, 1f, 5f, 0.7f); hiss(k * 620, 60, 150f, 900f, 0.9f, 7f); note(k * 620 + 190, 150, 270f, 140f, 0.85f, 5f, 0.7f); hiss(k * 620 + 190, 60, 150f, 800f, 0.7f, 7f) } }
            Noise.SCRATCH -> mix(560) { hiss(0, 150, 500f, 1_200f, 1.5f, 0.6f, 0.01f, toHigh = 5_500f); note(0, 150, 300f, 1_400f, 0.4f, 1f, 1f); hiss(170, 330, 400f, 6_000f, 1.6f, 1.4f, 0.01f, toHigh = 700f); note(170, 320, 1_700f, 140f, 0.4f, 1.4f, 1f) }
            Noise.PHONE -> mix(1_150) { for (k in 0..1) for (j in 0..9) note(k * 570 + j * 42, 40, if (j % 2 == 0) 1_180f else 1_480f, volume = 0.36f, fade = 1.2f, edge = 0.3f) }
            Noise.DOORBELL -> mix(1_500) { note(0, 850, 659f, volume = 0.45f, fade = 4f); note(0, 500, 1_977f, volume = 0.1f, fade = 6f); note(480, 1_000, 523f, volume = 0.45f, fade = 3.5f); note(480, 500, 1_569f, volume = 0.1f, fade = 6f) }
            Noise.KNOCK -> mix(700) { for (at in listOf(0, 150, 300, 500)) { note(at, 95, 260f, 165f, 0.9f, 8f); hiss(at, 32, 400f, 3_200f, 1f, 8f) } }
            Noise.VROOM -> mix(1_400) { rasp(0, 520, 62f, 165f, 0.9f, 900f); rasp(500, 870, 95f, 235f, 1f, 1_100f); voice(0, 1_370, 62f, 200f, 0.3f, 500f) }
            Noise.TRAIN -> mix(1_200) { for ((at, ms) in listOf(0 to 280, 380 to 790)) { for (f in listOf(370f, 440f, 554f, 740f)) note(at, ms, f, f * 0.98f, 0.24f, 0.7f, 0.5f); hiss(at, ms, 900f, 4_500f, 0.35f, 0.8f, 0.03f) } }
            Noise.UFO -> mix(1_300) { note(0, 640, 520f, 1_150f, 0.42f, 0.4f, 0f, 0.14f); note(620, 660, 1_150f, 420f, 0.42f, 0.7f, 0f, 0.14f) }
            Noise.MAGIC -> mix(1_250) { for (k in 0..11) note(k * 58, 500, 1_047f * 2f.pow(listOf(0, 2, 4, 7, 9, 12, 14, 16, 19, 21, 24, 28)[k] / 12f), volume = 0.2f, fade = 6f) }
            Noise.BOO -> mix(1_300) { for ((k, f) in listOf(150f, 178f, 205f, 237f, 271f).withIndex()) voice(k * 35, 1_100, f, f * 0.86f, 0.28f, 400f + k * 25, 0.014f); hiss(0, 1_200, 200f, 900f, 0.3f, 1f, 0.1f) }
            Noise.CROWD -> mix(1_700) { for ((k, f) in listOf(310f, 385f, 440f, 520f, 610f).withIndex()) voice(k * 45, 1_400, f, f * 1.12f, 0.2f, 1_000f + k * 130, 0.03f); hiss(0, 1_650, 700f, 4_200f, 0.9f, 1.2f, 0.15f, grain = 0.25f) }
            Noise.CAMERA -> mix(260) { hiss(0, 28, 1_500f, 9_000f, 1.4f, 8f); note(0, 24, 900f, 500f, 0.4f, 8f); hiss(95, 45, 1_000f, 7_000f, 1.2f, 8f) }
        }
    }
}
