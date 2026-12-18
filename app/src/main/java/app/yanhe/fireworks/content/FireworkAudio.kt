package app.yanhe.fireworks.content

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.math.Vector3
import kotlin.random.Random

/** A bounded spatial voice. Resources belong to the enclosing sound bank. */
private class SpatialSoundVoice(owner: Entity, name: String, volume: Float, reverb: Float) : AutoCloseable {
    private val entity = Entity().apply { setName(name) }
    private var player: AudioPlayerController? = null
    private var resource: AudioResource? = null
    private var gain = -1f
    private var paused = false
    var active = false
        private set

    init {
        try {
            check(owner.addChild(entity))
            entity.components[ObjectAudioComponent::class.java] = ObjectAudioComponent().apply {
                this.volume = volume
                reverbVolume = reverb
                distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED
            }
        } catch (error: Exception) {
            runCatching { entity.destroy() }
            throw error
        }
    }

    fun position(value: Vector3) {
        entity.components[TransformComponent::class.java]?.position = value
    }

    var extraRise = 0f

    fun follow(shot: ProgramShot, age: Float, lane: Int, pitch: Int) {
        val point = FireworkSoundPath.position(shot, age, lane, pitch, extraRise)
        position(Vector3(point.x, point.y, point.z))
    }

    fun play(clip: AudioResource, loop: Boolean, initialGain: Float) {
        prepare(clip, loop, initialGain, allowRewind = true)
        begin()
    }

    // Prepare all objects first to avoid loading a new controller between play calls.
    fun prepare(clip: AudioResource, loop: Boolean, initialGain: Float, allowRewind: Boolean = false) {
        stop()
        withPlayerCleanup {
            // A completed PICO controller can reject seekTo(0), e.g. Ring then
            // Heart share their companion clips. Keep resources but use fresh
            // controllers for programme shots. Rapid handheld pulses may reuse
            // a controller only if it actually rewinds.
            val previous = player
            val rewound = allowRewind && resource === clip && previous != null &&
                runCatching { previous.valid && previous.seekTo(0L) }.getOrDefault(false)
            if (!rewound) {
                player?.close()
                player = null
                resource = null
                player = entity.prepareAudio(clip)
                resource = clip
            }
            val ready = checkNotNull(player)
            check(ready.valid) { "Invalid spatial audio controller" }
            check(ready.setLoop(loop)) { "Setting spatial audio loop failed" }
            check(ready.setVolume(initialGain)) { "Setting spatial audio volume failed" }
            gain = initialGain
        }
    }

    fun begin() {
        withPlayerCleanup {
            check(player?.play() == true) { "Playing spatial audio failed" }
            active = true
        }
    }

    private inline fun withPlayerCleanup(action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            runCatching { player?.stop() }
            runCatching { player?.close() }
            player = null
            resource = null
            throw error
        }
    }

    fun gain(value: Float) {
        val next = value.coerceIn(0f, 1f)
        if (!active || kotlin.math.abs(next - gain) < 0.0001f) return
        check(player?.setVolume(next) == true) { "Changing spatial audio volume failed" }
        gain = next
    }

    fun seek(seconds: Float) {
        if (active && seconds > 0f) {
            check(player?.seekTo((seconds * 1000f).toLong()) == true) { "Seeking spatial audio failed" }
        }
    }

    fun pause(value: Boolean) {
        if (!active || paused == value) return
        check(if (value) player?.pause() == true else player?.resume() == true)
        paused = value
    }

    fun stop() {
        try {
            val ready = player
            if (active && ready != null && !ready.isCompleted()) {
                check(ready.stop()) { "Stopping spatial audio failed" }
            }
        } finally {
            active = false
            paused = false
        }
    }

    override fun close() {
        runCatching { stop() }
        runCatching { player?.close() }
        player = null
        resource = null
        runCatching { if (entity.valid) entity.destroy() }
    }
}

/** A short layer follows the current centre slot. Failure retires only this layer. */
private class SpatialCompanions(
    private val surface: String,
    private val label: String,
    private val lanes: IntRange,
    private val assetFile: (Int, Int) -> String,
) : AutoCloseable {
    private val voices = mutableListOf<SpatialSoundVoice>()
    private val tracks = mutableMapOf<String, AudioResource>()
    // Lane 0 follows the centre and takes its pitch. Side and depth files use
    // their lane as the second lookup key and are shared by the three pitches.
    private val isAscent = lanes.first == 0
    private var pitch = 1
    private var slot = -1
    val size: Int get() = voices.size
    val assetCount: Int get() = tracks.size

    private fun inWindow(age: Float) = if (isAscent) FireworkSoundVariation.ascentActive(age)
        else FireworkSpatialMix.active(age)

    fun setRise(rise: Float) = voices.forEach { it.extraRise = rise }

    fun load(owner: Entity) = protect {
        for (lane in lanes) {
            // The spatial trajectories and baked timbre supply the depth cues.
            val reverb = when (lane) {
                0 -> FireworkSpatialMix.MainReverb
                FireworkSpatialMix.NearLane -> .02f
                FireworkSpatialMix.FarLane -> .05f
                else -> .06f
            }
            val volume = if (isAscent) FireworkSpatialMix.MainLevel else FireworkSpatialMix.companionLevel(lane)
            voices += SpatialSoundVoice(owner, "firework-$surface-$label-$lane", volume, reverb)
        }
        val count = if (isAscent) FireworkSoundVariation.AscentCount else FireworkSoundVariation.Count
        val options = if (isAscent) 0 until FireworkSoundVariation.PitchCount else lanes
        repeat(count) { profile ->
            for (option in options) {
                val filename = assetFile(profile, option)
                // The four near tracks are shared by eight profiles, including on close.
                tracks.getOrPut(filename) {
                    AudioResource.load("yanhe-$surface-$label-$profile-$option",
                        "asset://audio/$filename", LoadType.FROM_ASSETS)
                }
            }
        }
    }

    fun prepare(shot: ProgramShot, profile: Int, centreSlot: Int, selectedPitch: Int, age: Float, gain: Float) = protect {
        stopActive()
        if (voices.isEmpty() || !inWindow(age)) return@protect
        voices.forEachIndexed { i, voice ->
            val lane = lanes.first + i
            voice.follow(shot, age, lane, selectedPitch)
            val filename = assetFile(profile, if (isAscent) selectedPitch else lane)
            voice.prepare(tracks.getValue(filename), false, gain)
        }
        pitch = selectedPitch
        slot = centreSlot
    }

    fun follows(centreSlot: Int) = slot == centreSlot

    fun begin() = protect {
        if (slot >= 0) voices.forEach { it.begin() }
    }

    fun seek(age: Float) = protect {
        if (slot >= 0) voices.forEach { it.seek(age) }
    }

    fun update(centreSlot: Int, shot: ProgramShot, age: Float, paused: Boolean, gain: Float) = protect {
        if (slot != centreSlot) return@protect
        if (!inWindow(age)) {
            stopActive()
            return@protect
        }
        voices.forEachIndexed { i, voice ->
            voice.pause(paused)
            voice.gain(gain)
            if (!paused) voice.follow(shot, age, lanes.first + i, pitch)
        }
    }

    fun stop() = protect { stopActive() }

    private fun stopActive() {
        slot = -1
        voices.forEach { it.stop() }
    }

    private inline fun protect(action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            Log.w("YanheAudio", "$surface $label layer unavailable, retaining other audio", error)
            close()
        }
    }

    override fun close() {
        slot = -1
        voices.forEach { it.close() }
        voices.clear()
        tracks.values.forEach { runCatching { it.close() } }
        tracks.clear()
    }
}

/** Three spatial main slots, independent lateral and depth pairs, and one short ascent per renderer. */
internal class FireworkAudio(
    owner: Entity,
    private val surface: String,
    random: Random = Random.Default,
) : AutoCloseable {
    private val voices = mutableListOf<SpatialSoundVoice>()
    private val resources = mutableListOf<AudioResource>()
    private val shots = arrayOfNulls<ProgramShot>(3)
    private val ages = FloatArray(shots.size)
    private val levels = FloatArray(shots.size)
    private var nextVoice = 0
    private val pitchShuffle = FireworkPitchShuffle(random)
    private val embers = SpatialCompanions(surface, "ember",
        1..FireworkSpatialMix.EmberCount, FireworkSpatialMix::assetFile)
    private val depth = SpatialCompanions(surface, "depth",
        FireworkSpatialMix.NearLane..FireworkSpatialMix.FarLane, FireworkSpatialMix::depthAssetFile)
    private val ascent = SpatialCompanions(surface, "ascent", 0..0, FireworkSoundVariation::ascentFile)

    init {
        try {
            repeat(shots.size) { index ->
                voices += SpatialSoundVoice(owner, "firework-$surface-audio-$index",
                    FireworkSpatialMix.MainLevel, FireworkSpatialMix.MainReverb)
            }
            repeat(FireworkSoundVariation.Count) { profile ->
                repeat(FireworkSoundVariation.PitchCount) { pitch ->
                    val filename = FireworkSoundVariation.assetFile(profile, pitch)
                    resources += AudioResource.load("yanhe-$surface-firework-$profile-pitch-$pitch",
                        "asset://audio/$filename", LoadType.FROM_ASSETS)
                }
            }
            embers.load(owner)
            depth.load(owner)
            ascent.load(owner)
            Log.i(Tag, "$surface ready profiles=${FireworkSoundVariation.Count} embers=${embers.size} depth=${depth.size} " +
                "ascentAssets=${ascent.assetCount} ascentStyles=${FireworkSoundVariation.AscentCount} " +
                "pitches=${FireworkSoundVariation.PitchCount} assets=${resources.size} voices=${voices.size}")
        } catch (error: Exception) {
            Log.e(Tag, "$surface prepare failed", error)
            close()
        }
    }

    fun setRise(rise: Float) {
        voices.forEach { it.extraRise = rise }
        embers.setRise(rise)
        depth.setRise(rise)
        ascent.setRise(rise)
    }

    fun startCue(round: List<ProgramShot>, shot: ProgramShot, enabled: Boolean, age: Float) {
        // One shared ascent and reflection bed, one spatial main voice per launch point.
        val lead = if (shot.formation.chase) round.minBy { it.delaySeconds }
            else round.firstOrNull { it.position == LaunchPosition.Center } ?: round.first()
        val level = 1f / kotlin.math.sqrt(round.size.toFloat())
        start(shot, enabled, age, level, shot === lead)
    }

    fun start(shot: ProgramShot, soundEnabled: Boolean, ageSeconds: Float = 0f,
              level: Float = 1f, companions: Boolean = true) = control("start") {
        if (resources.size != FireworkSoundVariation.AssetCount || voices.size != shots.size) return@control
        if (ageSeconds >= FireworkSpatialMix.EmberSeconds) return@control
        val slot = nextVoice
        nextVoice = (nextVoice + 1) % voices.size
        val variation = FireworkSoundVariation.forShot(shot)
        // A positive age aligns a newly crossed launch time. Pause/resume uses
        // update() and keeps this selection, with no playback-rate changes.
        val pitch = pitchShuffle.next(variation)
        val resourceIndex = FireworkSoundVariation.assetIndex(variation, pitch)
        val voice = voices[slot]
        val age = ageSeconds.coerceAtLeast(0f)
        levels[slot] = level
        val gain = if (soundEnabled) level else 0f
        voice.follow(shot, age, 0, pitch)
        voice.prepare(resources[resourceIndex], loop = false, initialGain = gain)
        val style = if (companions && ascent.size > 0 && FireworkSoundVariation.ascentActive(age))
            pitchShuffle.nextAscent() else -1
        if (companions) {
            embers.prepare(shot, variation, slot, pitch, age, gain)
            depth.prepare(shot, variation, slot, pitch, age, gain)
            ascent.prepare(shot, style, slot, pitch, age, gain)
        }
        voice.begin()
        voice.seek(age)
        if (companions) {
            embers.begin()
            depth.begin()
            ascent.begin()
            embers.seek(age)
            depth.seek(age)
            ascent.seek(age)
        }
        shots[slot] = shot
        ages[slot] = age
        Log.i(Tag, "$surface start id=${shot.id} profile=$variation pitch=$pitch " +
            "pitchSemitones=${FireworkSoundVariation.pitchSemitones(pitch)} " +
            "file=${FireworkSoundVariation.assetFile(variation, pitch)} voice=$slot " +
            "ascentStyle=$style ascentFile=${if (style >= 0) FireworkSoundVariation.ascentFile(style, pitch) else "none"} " +
            "ascentActive=${ascent.follows(slot)} " +
            "spatialPair=${embers.follows(slot)} depthPair=${depth.follows(slot)} muted=${!soundEnabled}")
    }

    fun update(deltaSeconds: Float, isPaused: Boolean, soundEnabled: Boolean) = control("update") {
        voices.forEachIndexed { index, voice ->
            val shot = shots[index] ?: return@forEachIndexed
            voice.pause(isPaused)
            val gain = if (soundEnabled) levels[index] else 0f
            voice.gain(gain)
            if (!isPaused) ages[index] += deltaSeconds.coerceAtLeast(0f)
            voice.follow(shot, ages[index], 0, 1)
            embers.update(index, shot, ages[index], isPaused, gain)
            depth.update(index, shot, ages[index], isPaused, gain)
            ascent.update(index, shot, ages[index], isPaused, gain)
            if (ages[index] >= FireworkSpatialMix.EmberSeconds) {
                voice.stop()
                shots[index] = null
            }
        }
    }

    fun stop() {
        embers.stop()
        depth.stop()
        ascent.stop()
        voices.forEach { voice ->
            runCatching { voice.stop() }.onFailure { Log.e(Tag, "$surface stop failed", it) }
        }
        shots.fill(null)
        ages.fill(0f)
        nextVoice = 0
    }

    private inline fun control(operation: String, action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            Log.e(Tag, "$surface $operation failed", error)
            stop()
        }
    }

    override fun close() {
        stop()
        embers.close()
        depth.close()
        ascent.close()
        voices.forEach { it.close() }
        voices.clear()
        resources.forEach { runCatching { it.close() } }
        resources.clear()
    }

    private companion object { const val Tag = "YanheAudio" }
}

/** Only whole programmes own these two sources. Isolate failures from the aerial sound bank. */
internal class GroundAudio(owner: Entity, private val surface: String) : AutoCloseable {
    private val voices = mutableListOf<SpatialSoundVoice>()
    private val tracks = mutableMapOf<GroundStyle, MutableList<AudioResource>>()
    private val beats = intArrayOf(-1, -1)
    private val offsets = FloatArray(2)
    private var current: GroundCue? = null

    init {
        protect {
            for (side in -1..1 step 2) {
                val voice = SpatialSoundVoice(owner, "firework-$surface-ground-$side", GroundSound.Level, .045f)
                voices += voice
                voice.position(Vector3(GroundCue.origin(side), GroundCue.Base, 0f))
            }
            for (style in GroundStyle.entries) {
                val clips = mutableListOf<AudioResource>()
                tracks[style] = clips
                repeat(GroundSound.count(style)) { take ->
                    val file = GroundSound.file(style, take)
                    clips += AudioResource.load("yanhe-$surface-$file", "asset://audio/$file", LoadType.FROM_ASSETS)
                }
            }
            Log.i("YanheAudio", "$surface ground ready clips=${tracks.values.sumOf { it.size }}")
        }
    }

    fun update(cue: GroundCue, elapsed: Float, paused: Boolean, enabled: Boolean) = protect {
        if (voices.isEmpty()) return@protect
        if (current !== cue) {
            stop()
            current = cue
        }
        val gain = if (enabled) GroundSound.gain(cue, elapsed) else 0f
        // Prepare both controllers before a simultaneous launch. Never queue a
        // missed beat or advance another timer while the show is paused.
        var starts = 0
        voices.forEachIndexed { index, voice ->
            val side = 2 * index - 1
            val local = elapsed - cue.offset(side)
            val beat = GroundSound.beat(cue.style, local)
            if (beats[index] != beat) {
                voice.stop()
                beats[index] = beat
                if (beat >= 0) {
                    offsets[index] = GroundSound.startAt(cue.style, local - beat * GroundCue.CandleBeat)
                    if (offsets[index] < 0f) return@forEachIndexed
                    val take = GroundSound.take(cue, side, beat)
                    voice.prepare(tracks.getValue(cue.style)[take], false, gain)
                    starts = starts or (1 shl index)
                }
            } else if (voice.active) {
                voice.gain(gain)
                voice.pause(paused)
            }
        }
        if (starts != 0) {
            voices.forEachIndexed { i, voice -> if (starts and (1 shl i) != 0) voice.begin() }
            voices.forEachIndexed { i, voice ->
                if (starts and (1 shl i) == 0) return@forEachIndexed
                voice.seek(offsets[i])
                if (paused) voice.pause(true)
            }
            Log.i("YanheAudio", "$surface ground play style=${cue.style} sides=$starts elapsed=$elapsed muted=${!enabled}")
        }
    }

    fun stop() {
        current = null
        beats.fill(-1)
        voices.forEach { runCatching { it.stop() } }
    }

    private inline fun protect(action: () -> Unit) {
        try { action() } catch (error: Exception) {
            Log.w("YanheAudio", "$surface ground audio unavailable", error)
            close()
        }
    }

    override fun close() {
        stop()
        voices.forEach { it.close() }
        voices.clear()
        tracks.values.forEach { group -> group.forEach { runCatching { it.close() } } }
        tracks.clear()
    }
}

/** Four native loops and a two-voice, emission-triggered Gatling sound with bounded release. */
internal class HandheldFireworkAudio(owner: Entity) : AutoCloseable {
    private val voices = mutableListOf<SpatialSoundVoice>()
    private val resources = mutableMapOf<HandheldSoundClip, AudioResource>()
    private val pulseAges = FloatArray(2) { HandheldSoundClip.SalvoDurationSeconds }
    private var activeClip: HandheldSoundClip? = null
    private var nextPulse = 0
    private val envelope = HandheldSoundEnvelope()

    init {
        try {
            repeat(2) { index ->
                voices += SpatialSoundVoice(owner, "firework-handheld-audio-$index", .59f, .07f)
            }
            HandheldSoundClip.entries.forEach { clip ->
                resources[clip] = AudioResource.load("yanhe-handheld-${clip.name.lowercase()}",
                    "asset://audio/${clip.assetFile}", LoadType.FROM_ASSETS)
            }
            Log.i(Tag, "handheld ready clips=${resources.size} voices=${voices.size} nativeLoop=true")
        } catch (error: Exception) {
            Log.e(Tag, "handheld prepare failed", error)
            close()
        }
    }

    /** Called even after the last visual spark so a release cannot get stranded. */
    fun advance(deltaSeconds: Float, soundEnabled: Boolean) = control {
        if (!soundEnabled) {
            stop()
            return@control
        }
        val delta = deltaSeconds.coerceAtLeast(0f)
        val clip = activeClip ?: return@control
        if (clip == HandheldSoundClip.Salvo) {
            voices.forEachIndexed { index, voice ->
                pulseAges[index] += delta
                if (voice.active && pulseAges[index] >= HandheldSoundClip.SalvoDurationSeconds) voice.stop()
            }
            if (envelope.releasing && voices.none { it.active }) activeClip = null
        } else {
            val gain = envelope.advance(delta, clip.releaseSeconds)
            voices.firstOrNull()?.gain(gain)
            if (envelope.releasing && gain <= 0f) stop()
        }
    }

    fun update(type: HandheldFireworkType, emitter: Vector3, soundEnabled: Boolean, emissions: Int) = control {
        if (!soundEnabled || resources.size != HandheldSoundClip.entries.size || voices.size != 2) return@control
        val clip = HandheldSoundClip.forType(type)
        if (activeClip != clip) {
            stop()
            activeClip = clip
            if (clip != HandheldSoundClip.Salvo) {
                voices[0].position(emitter)
                voices[0].play(resources.getValue(clip), loop = true, initialGain = 0f)
            }
            Log.i(Tag, "handheld start type=$type clip=${clip.assetFile}")
        }
        envelope.hold()
        if (clip == HandheldSoundClip.Salvo) {
            // Coalesce catch-up emissions within a frame instead of stacking a burst of late sounds.
            if (emissions > 0) {
                val slot = nextPulse
                nextPulse = (nextPulse + 1) % voices.size
                voices[slot].position(emitter)
                voices[slot].play(resources.getValue(clip), loop = false, initialGain = .86f)
                pulseAges[slot] = 0f
            }
        } else {
            voices[0].position(emitter)
        }
    }

    fun release() {
        envelope.release()
    }

    fun stop() {
        voices.forEach { runCatching { it.stop() }.onFailure { Log.e(Tag, "handheld stop failed", it) } }
        activeClip = null
        envelope.reset()
        nextPulse = 0
        pulseAges.fill(HandheldSoundClip.SalvoDurationSeconds)
    }

    private inline fun control(action: () -> Unit) {
        try { action() } catch (error: Exception) {
            Log.e(Tag, "handheld audio failed", error)
            stop()
        }
    }

    override fun close() {
        stop()
        voices.forEach { it.close() }
        voices.clear()
        resources.values.forEach { runCatching { it.close() } }
        resources.clear()
    }

    private companion object {
        const val Tag = "YanheAudio"
    }
}
