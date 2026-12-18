package app.yanhe.fireworks.content

import kotlin.random.Random

internal object FireworkSoundVariation {
    const val Count = 8
    const val PitchCount = 3
    const val AssetCount = Count * PitchCount
    const val AscentCount = 6
    const val AscentAssetCount = AscentCount * PitchCount

    fun assetIndex(profile: Int, pitch: Int): Int {
        require(profile in 0 until Count) { "Unknown firework audio profile $profile" }
        require(pitch in 0 until PitchCount) { "Unknown firework audio pitch $pitch" }
        return profile * PitchCount + pitch
    }

    fun assetFile(profile: Int, pitch: Int): String {
        assetIndex(profile, pitch)
        val stem = if (profile == 0) "firework" else "firework-${profile + 1}"
        return "$stem${pitchSuffix(pitch)}.wav"
    }

    fun ascentFile(style: Int, pitch: Int): String {
        require(style in 0 until AscentCount) { "Unknown ascent style $style" }
        return "ascent-${style + 1}${pitchSuffix(pitch)}.wav"
    }

    fun ascentActive(age: Float) = age >= 0f && age < FireworkTiming.LaunchSeconds

    private fun pitchSuffix(pitch: Int): String = when (pitch) {
        0 -> "-low"
        1 -> ""
        2 -> "-high"
        else -> throw IllegalArgumentException("Unknown firework audio pitch $pitch")
    }

    fun pitchSemitones(pitch: Int): Float {
        require(pitch in 0 until PitchCount) { "Unknown firework audio pitch $pitch" }
        return (pitch - 1) * .5f
    }

    fun forSeed(seed: Int): Int = Random(seed).nextInt(4)

    fun forShot(shot: ProgramShot): Int = when (shot.shape) {
        BurstShape.DoublePeony -> 4
        BurstShape.Crossette -> 5
        BurstShape.Crackling -> 6
        BurstShape.Palm -> 7
        BurstShape.Willow -> 1
        BurstShape.Chrysanthemum -> 2
        BurstShape.Heart, BurstShape.Ring, BurstShape.Saturn -> 3
        BurstShape.Sphere -> if (shot.seed % 3 == 0) 2 else 0
    }
}

/** Both unpitched companion pairs run on the same launch clock. */
internal object FireworkSpatialMix {
    const val MainLevel = 0.78f
    const val MainReverb = 0.12f
    const val EmberLevel = 0.58f
    const val NearLevel = 0.25f
    const val FarLevel = 0.72f
    const val EmberSeconds = 2.60f
    const val EmberCount = 2
    const val DepthCount = 2
    const val NearLane = EmberCount + 1
    const val FarLane = EmberCount + DepthCount
    private val nearFamilies = intArrayOf(0, 1, 2, 3, 0, 2, 2, 1)

    fun index(profile: Int, lane: Int): Int {
        require(profile in 0 until FireworkSoundVariation.Count && lane in 1..EmberCount)
        return profile * EmberCount + lane - 1
    }

    fun assetFile(profile: Int, lane: Int): String {
        index(profile, lane)
        return "ember-${profile + 1}-$lane.wav"
    }

    fun depthAssetFile(profile: Int, lane: Int): String {
        require(profile in 0 until FireworkSoundVariation.Count)
        return when (lane) {
            NearLane -> "near-${nearFamilies[profile] + 1}.wav"
            FarLane -> "far-${profile + 1}.wav"
            else -> throw IllegalArgumentException("Unknown depth lane $lane")
        }
    }

    fun companionLevel(lane: Int): Float = when (lane) {
        in 1..EmberCount -> EmberLevel
        NearLane -> NearLevel
        FarLane -> FarLevel
        else -> throw IllegalArgumentException("Unknown companion lane $lane")
    }

    fun active(age: Float) = age >= 0f && age < EmberSeconds
}

/** Draw every choice once, avoiding duplicates across successive refills. */
private class SoundShuffleBag(private val count: Int, private val random: Random) {
    private val bag = mutableListOf<Int>()
    private var previous = -1

    init { require(count > 1) }

    fun next(): Int {
        if (bag.isEmpty()) {
            bag.addAll(0 until count)
            bag.shuffle(random)
            // Pop from the end. Choose another slot uniformly so the
            // previous choice has no preferred position in the next group.
            if (bag.last() == previous) {
                val other = random.nextInt(bag.lastIndex)
                val replacement = bag[other]
                bag[other] = bag.last()
                bag[bag.lastIndex] = replacement
            }
        }
        return bag.removeAt(bag.lastIndex).also { previous = it }
    }
}

/** Pitch bags are per profile. The ascent bag is shared by all shots in a player. */
internal class FireworkPitchShuffle(random: Random = Random.Default) {
    private val bags = Array(FireworkSoundVariation.Count) {
        SoundShuffleBag(FireworkSoundVariation.PitchCount, random)
    }
    // A separate stream keeps the ascent sequence independent of profile and pitch draws.
    private val ascents = SoundShuffleBag(FireworkSoundVariation.AscentCount, Random(random.nextLong()))

    fun next(profile: Int): Int {
        require(profile in bags.indices) { "Unknown firework audio profile $profile" }
        return bags[profile].next()
    }

    fun nextAscent(): Int = ascents.next()
}

internal enum class HandheldSoundClip(val assetFile: String, val releaseSeconds: Float) {
    Sparkle("handheld_sparkle.wav", 0.20f),
    Salvo("handheld_salvo.wav", 0.10f),
    Flame("handheld_flame.wav", 0.24f),
    Painting("handheld_painting.wav", 0.32f),
    Starfall("handheld_starfall.wav", 0.38f);

    companion object {
        const val SalvoDurationSeconds = 0.20f

        fun forType(type: HandheldFireworkType): HandheldSoundClip = when (type) {
            HandheldFireworkType.FairyWand -> Sparkle
            HandheldFireworkType.Gatling -> Salvo
            HandheldFireworkType.FlameFan -> Flame
            HandheldFireworkType.LightPainting -> Painting
            HandheldFireworkType.StarfallScepter -> Starfall
        }
    }
}

/** Linear gain ramps keep input transitions independent of rendering frame rate. */
internal class HandheldSoundEnvelope {
    var gain = 0f
        private set
    var releasing = false
        private set

    fun hold() { releasing = false }
    fun release() { releasing = true }
    fun reset() {
        gain = 0f
        releasing = false
    }

    fun advance(deltaSeconds: Float, releaseSeconds: Float): Float {
        val delta = deltaSeconds.coerceAtLeast(0f)
        val step = delta / if (releasing) releaseSeconds.coerceAtLeast(.001f) else AttackSeconds
        gain = if (releasing) (gain - step).coerceAtLeast(0f) else (gain + step).coerceAtMost(1f)
        return gain
    }

    private companion object { const val AttackSeconds = .035f }
}

/** Ground sounds use the particle clock. A skipped frame cannot queue old candle beats. */
internal object GroundSound {
    const val FountainSeconds = 1.30f
    const val CandleSeconds = 0.245f
    const val LanceSeconds = 0.715f
    const val Level = 0.34f

    fun count(style: GroundStyle) = if (style == GroundStyle.Candle) 3 else 2
    fun file(style: GroundStyle, take: Int) = "ground-${style.name.lowercase()}-${take + 1}.wav"

    fun beat(style: GroundStyle, localTime: Float): Int {
        if (localTime < 0f) return -1
        val beat = if (style == GroundStyle.Candle) (localTime / GroundCue.CandleBeat).toInt() else 0
        val length = when (style) {
            GroundStyle.Fountain -> FountainSeconds
            GroundStyle.Candle -> CandleSeconds
            GroundStyle.Lance -> LanceSeconds
        }
        return if (beat < 3 && localTime - beat * GroundCue.CandleBeat < length) beat else -1
    }

    // A short tube puff loses its attack if we seek into it. Preserve a slightly
    // late strike, but leave a clear gap before the opposite side answers.
    fun startAt(style: GroundStyle, age: Float): Float = when {
        style == GroundStyle.Candle -> if (age <= .110f) 0f else -1f
        age <= .035f -> 0f
        else -> age
    }

    fun take(cue: GroundCue, side: Int, beat: Int): Int {
        val n = count(cue.style)
        return (cue.soundVariant % n + beat + if (side > 0) 1 else 0) % n
    }

    // Leave room for the main report, including the whole span of a travelling volley.
    fun gain(cue: GroundCue, elapsed: Float): Float {
        val before = sparkEase((cue.firstBurst - elapsed) / .055f)
        val after = sparkEase((elapsed - cue.lastBurst - .045f) / .16f)
        return .36f + .64f * maxOf(before, after)
    }
}
