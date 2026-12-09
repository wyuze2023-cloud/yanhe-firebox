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

internal object FireworkSoundVariation {
    const val Count = 4

    fun forSeed(seed: Int): Int = Random(seed).nextInt(Count)
}

/** One scene-owned voice reuses its sound set and prepares the matching clip for each shot. */
internal class FireworkAudio(owner: Entity, private val surface: String) : AutoCloseable {
    private var source: Entity? = null
    private val resources = mutableListOf<AudioResource>()
    private var controller: AudioPlayerController? = null
    private var variation = -1
    private var active = false
    private var paused = false
    private var muted = false
    private var positionX = 0f

    init {
        try {
            val entity = Entity().apply { setName("firework-$surface-audio") }
            source = entity
            check(owner.addChild(entity))
            entity.components[ObjectAudioComponent::class.java] = ObjectAudioComponent().apply {
                volume = 0.85f
                reverbVolume = 0.12f
                distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED
            }
            for (index in 0 until FireworkSoundVariation.Count) {
                val filename = if (index == 0) "firework.wav" else "firework-${index + 1}.wav"
                resources += AudioResource.load(
                    "yanhe-$surface-firework-${index + 1}",
                    "asset://audio/$filename",
                    LoadType.FROM_ASSETS,
                )
            }
            Log.i(Tag, "$surface ready variations=${resources.size} controller=deferred")
        } catch (error: Exception) {
            Log.e(Tag, "$surface prepare failed", error)
            close()
        }
    }

    fun start(shot: ProgramShot, soundEnabled: Boolean) = control("start") {
        if (source == null) return@control
        selectVariation(FireworkSoundVariation.forSeed(shot.seed))
        val selectedPlayer = controller ?: return@control
        positionX = shot.position.x
        updatePosition(0f)
        muted = !soundEnabled
        check(selectedPlayer.setVolume(if (muted) 0f else 1f)) { "Setting clip volume failed" }
        check(selectedPlayer.play()) { "Starting prepared clip failed" }
        active = true
        paused = false
        Log.i(Tag, "$surface start id=${shot.id} x=$positionX variation=$variation muted=$muted " +
            "playing=${selectedPlayer.isPlaying()}")
    }

    fun update(age: Float, isPaused: Boolean, soundEnabled: Boolean) = control("update") {
        val player = controller ?: return@control
        if (muted == soundEnabled) {
            muted = !soundEnabled
            check(player.setVolume(if (muted) 0f else 1f)) { "Changing clip volume failed" }
            Log.i(Tag, "$surface muted=$muted")
        }
        if (!active) return@control
        updatePosition(age)
        if (paused != isPaused) {
            check(if (isPaused) player.pause() else player.resume()) { "Changing audio pause state failed" }
            paused = isPaused
            Log.i(Tag, "$surface paused=$paused playing=${player.isPlaying()}")
        }
    }

    private fun updatePosition(age: Float) {
        val launch = (age / FireworkTiming.LaunchSeconds).coerceIn(0f, 1f)
        source?.components?.get(TransformComponent::class.java)?.position =
            Vector3(positionX, FireworkTiming.launchHeight(-0.15f, launch), 0f)
    }

    fun stop() = control("stop") {
        val player = controller ?: return@control
        if (active) {
            check(player.stop()) { "Stopping clip failed" }
            Log.i(Tag, "$surface stop playing=${player.isPlaying()}")
        }
        player.close()
        controller = null
        active = false
        paused = false
        Log.i(Tag, "$surface controller released")
    }

    private fun selectVariation(index: Int) {
        if (index == variation && controller != null) return
        controller?.close()
        variation = index
        controller = checkNotNull(source).prepareAudio(resources[index])
        check(controller?.valid == true) { "Audio controller is invalid" }
        Log.i(Tag, "$surface controller prepared variation=$variation")
    }

    private inline fun control(operation: String, action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            // Audio failure is isolated from visual playback and releases its own resources.
            Log.e(Tag, "$surface $operation failed", error)
            close()
        }
    }

    override fun close() {
        val player = controller
        controller = null
        runCatching { if (active) player?.stop() }
            .onFailure { Log.e(Tag, "$surface stop on close failed", it) }
        active = false
        paused = false
        runCatching { player?.close() }.onFailure { Log.e(Tag, "$surface controller close failed", it) }
        resources.forEach { clip ->
            runCatching { clip.close() }.onFailure { Log.e(Tag, "$surface resource close failed", it) }
        }
        resources.clear()
        val entity = source
        source = null
        runCatching { if (entity?.valid == true) entity.destroy() }
            .onFailure { Log.e(Tag, "$surface source close failed", it) }
        if (entity != null) Log.i(Tag, "$surface closed")
    }

    private companion object {
        const val Tag = "YanheAudio"
    }
}

internal enum class HandheldSoundClip(val assetFile: String) {
    Sparkle("handheld_sparkle.wav"),
    Salvo("handheld_salvo.wav");

    companion object {
        fun forType(type: HandheldFireworkType): HandheldSoundClip = when (type) {
            HandheldFireworkType.FairyWand,
            HandheldFireworkType.LightPainting,
            HandheldFireworkType.StarfallScepter -> Sparkle
            HandheldFireworkType.Gatling,
            HandheldFireworkType.FlameFan -> Salvo
        }
    }
}

/** Lazy spatial audio voice for handheld fireworks; prepares a controller only while pinched. */
internal class HandheldFireworkAudio(owner: Entity) : AutoCloseable {
    private var source: Entity? = null
    private val resources = mutableMapOf<HandheldSoundClip, AudioResource>()
    private var controller: AudioPlayerController? = null
    private var activeClip: HandheldSoundClip? = null
    private var playElapsed = 0f
    private var playing = false

    init {
        try {
            val entity = Entity().apply { setName("firework-handheld-audio") }
            source = entity
            check(owner.addChild(entity))
            entity.components[ObjectAudioComponent::class.java] = ObjectAudioComponent().apply {
                volume = 0.72f
                reverbVolume = 0.08f
                distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED
            }
            for (clip in HandheldSoundClip.entries) {
                resources[clip] = AudioResource.load(
                    "yanhe-handheld-${clip.name.lowercase()}",
                    "asset://audio/${clip.assetFile}",
                    LoadType.FROM_ASSETS,
                )
            }
            Log.i(Tag, "handheld ready clips=${resources.size} controller=deferred")
        } catch (error: Exception) {
            Log.e(Tag, "handheld prepare failed", error)
            close()
        }
    }

    fun update(type: HandheldFireworkType, emitter: Vector3, deltaSeconds: Float, soundEnabled: Boolean) {
        if (!soundEnabled || source == null) {
            stop()
            return
        }
        val clip = HandheldSoundClip.forType(type)
        try {
            source?.components?.get(TransformComponent::class.java)?.position = emitter
            if (activeClip != clip || controller == null) {
                stop()
                val resource = resources[clip] ?: return
                val prepared = checkNotNull(source).prepareAudio(resource)
                check(prepared.valid) { "Handheld audio controller is invalid" }
                controller = prepared
                activeClip = clip
                playElapsed = 0f
                check(prepared.setVolume(1f)) { "Setting handheld clip volume failed" }
                check(prepared.play()) { "Starting handheld clip failed" }
                playing = true
                Log.i(Tag, "handheld start type=$type clip=${clip.assetFile}")
            } else {
                playElapsed += deltaSeconds
                if (playElapsed >= LoopRetriggerSeconds) {
                    playElapsed = 0f
                    val player = controller ?: return
                    player.stop()
                    check(player.play()) { "Restarting handheld clip failed" }
                }
            }
        } catch (error: Exception) {
            Log.e(Tag, "handheld update failed", error)
            stop()
        }
    }

    fun stop() {
        val player = controller ?: return
        controller = null
        activeClip = null
        playElapsed = 0f
        val wasPlaying = playing
        playing = false
        runCatching { if (wasPlaying) player.stop() }
        runCatching { player.close() }
        Log.i(Tag, "handheld controller released")
    }

    override fun close() {
        stop()
        resources.values.forEach { clip ->
            runCatching { clip.close() }.onFailure { Log.e(Tag, "handheld resource close failed", it) }
        }
        resources.clear()
        val entity = source
        source = null
        runCatching { if (entity?.valid == true) entity.destroy() }
            .onFailure { Log.e(Tag, "handheld source close failed", it) }
        if (entity != null) Log.i(Tag, "handheld closed")
    }

    private companion object {
        const val Tag = "YanheAudio"
        const val LoopRetriggerSeconds = 1.12f
    }
}
