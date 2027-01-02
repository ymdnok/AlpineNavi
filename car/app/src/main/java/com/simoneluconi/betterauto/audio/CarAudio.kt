package com.simoneluconi.betterauto.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.speech.tts.TextToSpeech
import androidx.core.content.edit
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.aap.AudioSinkChannel
import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.media.MediaApps
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.settings.LauncherSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlin.math.abs

internal const val AUDIO_CHUNKS_PER_SECOND = 50

data class PcmFormat(val sampleRate: Int, val channels: Int, val bits: Int) {
    override fun toString() = "PCM $sampleRate Hz $bits-bit ${if (channels == 1) "mono" else "${channels}ch"}"
}

/** Receives captured phone audio, already in [format]. */
interface AudioSink {
    val format: PcmFormat

    /** Called on the capture thread with one chunk of PCM; [silent] when the chunk carries no sound. */
    fun onPcm(data: ByteArray, timestampUs: Long, silent: Boolean)

    /** Read on the capture thread: whether a silent chunk is of any use now; when not, capture skips it. */
    val wantsSilence: Boolean

    /** Level to play at, read on the capture thread for each chunk (below 1 while the music is ducked). */
    val gain: Float get() = 1f
}

/**
 * Routes eligible phone playback audio into the head unit's AAP media channel.
 * Audio is copied with Android AudioPlaybackCapture after the user's MediaProjection consent;
 * this path records no display frames and never opens the phone microphone.
 */
object CarAudio {
    private lateinit var appContext: Context
    private var sink: AudioSink? = null
    private var guidanceSink: AudioSink? = null
    private var shizuku: ShizukuCapture? = null
    private var shizukuGuidance: ShizukuCapture? = null
    private var playbackCapture: PlaybackCapture? = null
    private var playbackProjection: MediaProjection? = null
    /** A video-share projection is replacing the audio-only projection; do not request another token mid-handoff. */
    private var projectionHandoff = false
    private var prompts: NavPrompts? = null
    /** Shizuku failed during this car connection: use playback capture until the next one. */
    private var shizukuFailed = false
    /** Bounded retries when the optional system audio router fails during this connection. */
    private var shizukuRetries = 0
    private var autoPlayed = false
    private val main = Handler(Looper.getMainLooper())
    private var playbackCaptureRetryJob: Job? = null
    private var playbackCaptureHealthyJob: Job? = null
    private var playbackCaptureRetryCount = 0


    /**
     * Call on the main thread when the service or the app starts. If the app died while the phone was
     * muted, the music may still be playing: pause it first, so restoring the volume never blasts the phone.
     */
    fun init(context: Context) {
        appContext = context.applicationContext
        if (PhoneSpeakerMute.isMuted(appContext)) {
            NowPlaying.acquire(appContext)
            NowPlaying.pause()
            NowPlaying.release()
            PhoneSpeakerMute.release(appContext)
        }
    }

    /** The kinds of sound that go to the car: music, and per setting apps that don't say. */
    fun carUsages(): IntArray = buildList {
        add(AudioAttributes.USAGE_MEDIA)
        if (LauncherSettings.get(appContext).unknownAudio.value) add(AudioAttributes.USAGE_UNKNOWN)
    }.toIntArray()

    /**
     * Only the music apps go to the car when Shizuku moves the audio: the players BetterAuto lists (they
     * offer a media browser) and the one playing now. Videos in a social app, for instance, keep playing
     * on the phone. Also BetterAuto itself (the voice chimes) and the speech engines, which speak the voice
     * replies in their own process: left out, both were heard from the phone.
     */
    private fun musicApps(): IntArray {
        val packages = (MediaApps.installed(appContext) + listOfNotNull(NowPlaying.track.value?.packageName) +
            speechEngines()).distinct()
        return (packages.mapNotNull { runCatching { appContext.packageManager.getApplicationInfo(it, 0).uid }.getOrNull() } +
            Process.myUid()).distinct().toIntArray()
    }

    private fun speechEngines(): List<String> = runCatching {
        appContext.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            .map { it.serviceInfo.packageName }
    }.getOrDefault(emptyList())

    /** The audio is moved to the car through Shizuku, so no capture consent is needed. */
    val movesAudio: Boolean
        @Synchronized get() = shizuku != null || playbackCapture != null

    /** Told when a connected car needs the user to grant playback-capture access. */
    @Volatile
    var onAudioCapturePermissionRequired: (() -> Unit)? = null

    /** True when audio capture could not be started and playback remains on the phone (any thread). */
    @Volatile
    var onAudioOnPhone: ((onPhone: Boolean) -> Unit)? = null

    /**
     * Call when the car disconnects, before the music is paused. Back within [RESUME_MEMORY_MS], the
     * music comes back as it was: still paused if the driver had paused it, playing if it was playing.
     * Only real sessions count (the car's audio channel was set up), not failed connection attempts.
     */
    @Synchronized
    fun onDisconnected() {
        if (sink == null) return
        val now = System.currentTimeMillis()
        val playingNow = NowPlaying.track.value?.playing == true
        // Cars switching off pause the music themselves a little before they go: that was not the driver
        val pausedBySwitchOff = !playingNow && playingBeforeCarPause && now - carPausedAt < SWITCH_OFF_PAUSE_MS
        val playing = playingNow || pausedBySwitchOff
        prefs().edit { putLong(KEY_DISCONNECTED_AT, now).putBoolean(KEY_WAS_PLAYING, playing) }
        val how = if (playingNow) "playing" else if (pausedBySwitchOff) "paused by the car switching off" else "paused"
        EventLog.log("Car audio: disconnected, music was $how")
        carPausedAt = 0L
    }

    /** When the car last sent a plain pause, and whether the music was playing then. */
    private var carPausedAt = 0L
    private var playingBeforeCarPause = false

    /** The car sent a pause (not play/pause): maybe the driver, maybe the car switching off. */
    @Synchronized
    fun onCarPause() {
        playingBeforeCarPause = NowPlaying.track.value?.playing == true
        carPausedAt = System.currentTimeMillis()
        checkSwitchOff()
    }

    /** When the car last dropped the phone's calls connection during this session. */
    private var callsDroppedAt = 0L
    /** When the car paused the music switching off while the session went on (a quick stop); 0 when it did not. */
    private var switchOffPauseAt = 0L
    private var driveOffWatch: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The car dropped the phone's calls connection: with a pause at the same moment, the car is switching off. */
    @Synchronized
    fun onCarCallsDropped() {
        callsDroppedAt = System.currentTimeMillis()
        checkSwitchOff()
    }

    /** The car connected the phone for calls again: back from a quick stop, if it was one. */
    @Synchronized
    fun onCarCallsBack() = resumeAfterSwitchOff("the car connected the phone again")

    /**
     * A pause together with the calls dropped is the car switching off: a driver's pause never drops the
     * Bluetooth. A dongle may keep the session through a quick stop, so no reconnection brings the music back:
     * it plays again when the car drives off (or connects the phone again), unless the driver started and
     * stopped it meanwhile.
     */
    private fun checkSwitchOff() {
        if (sink == null || !playingBeforeCarPause || switchOffPauseAt != 0L) return
        if (carPausedAt == 0L || callsDroppedAt == 0L || abs(carPausedAt - callsDroppedAt) > SWITCH_OFF_TOGETHER_MS) return
        switchOffPauseAt = System.currentTimeMillis()
        EventLog.log("Car audio: the car paused the music switching off, it plays again when the car drives off")
        driveOffWatch?.cancel()
        driveOffWatch = scope.launch {
            val playingByHand = NowPlaying.track.map { it?.playing == true }.distinctUntilChanged().dropWhile { it }.filter { it }.map { null }
            val drivesOff = CarMotionState.state.filter { it == CarMotion.MOVING }.map { "the car drives off" }
            val why = merge(playingByHand, drivesOff).first()
            synchronized(this@CarAudio) {
                if (why != null) resumeAfterSwitchOff(why) else switchOffPauseAt = 0L
            }
        }
    }

    private fun resumeAfterSwitchOff(why: String) {
        if (switchOffPauseAt == 0L) return
        val away = System.currentTimeMillis() - switchOffPauseAt
        switchOffPauseAt = 0L
        driveOffWatch?.cancel()
        driveOffWatch = null
        if (sink == null || away > RESUME_MEMORY_MS || NowPlaying.track.value?.playing == true) return
        EventLog.log("Car audio: back from a quick stop ($why), the music plays again")
        main.post { NowPlaying.resume() }
    }

    private fun shouldAutoPlay(): Boolean {
        val prefs = prefs()
        val away = System.currentTimeMillis() - prefs.getLong(KEY_DISCONNECTED_AT, 0L)
        if (away in 0 until RESUME_MEMORY_MS) {
            val wasPlaying = prefs.getBoolean(KEY_WAS_PLAYING, false)
            EventLog.log("Car audio: back after ${away / 1000} s, music ${if (wasPlaying) "resumes" else "stays paused"} as it was")
            return wasPlaying
        }
        return LauncherSettings.get(appContext).autoPlay.value
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val PREFS = "car_audio_state"
    private const val KEY_DISCONNECTED_AT = "disconnected_at"
    private const val KEY_WAS_PLAYING = "was_playing"
    /** How long a disconnection keeps the music as it was, instead of the auto-play setting. */
    private const val RESUME_MEMORY_MS = 15 * 60 * 1000L
    /** A car's pause this close to its going away is the car switching off (seen 40-50 s before on VW group cars). */
    private const val SWITCH_OFF_PAUSE_MS = 2 * 60 * 1000L
    /** A car switching off pauses and drops the calls within half a second (Audi MMX2): a little margin. */
    private const val SWITCH_OFF_TOGETHER_MS = 3_000L
    private const val SHIZUKU_RETRIES = 2
    private const val SHIZUKU_RETRY_MS = 1_500L
    private const val MAX_PLAYBACK_CAPTURE_RETRIES = 3
    private const val PLAYBACK_CAPTURE_RETRY_BASE_MS = 700L


    /** Reserve the consent handoff without interrupting currently playing audio. */
    @Synchronized
    fun reserveProjectionHandoff() {
        projectionHandoff = true
        EventLog.log("Car audio: reserved projection handoff while waiting for moviLink consent")
    }

    /**
     * Prepare for the app-only moviLink projection. Android permits only one active MediaProjection
     * session per device, so the old audio-only token must be released before the new consent flow.
     * Audio restarts from the new projection once the video session is established.
     */
    @Synchronized
    fun prepareForScreenShare() {
        projectionHandoff = true
        playbackCaptureRetryJob?.cancel()
        playbackCaptureRetryJob = null
        playbackCaptureHealthyJob?.cancel()
        playbackCaptureHealthyJob = null
        playbackCapture?.stop()
        playbackCapture = null
        playbackProjection = null
        PhoneSpeakerMute.release(appContext)
        EventLog.log("Car audio: pausing audio projection for the app-only screen-share handoff")
    }

    /** A single shared MediaProjection is used for both the selected app's video and car audio. */
    @Synchronized
    fun setPlaybackProjection(value: MediaProjection?) {
        if (playbackProjection === value) return
        playbackProjection = value
        if (value != null) projectionHandoff = false
        if (sink != null && shizuku == null) restart()
    }

    /** A stopped service may clear only the projection instance it created, never a newer replacement. */
    @Synchronized
    fun clearPlaybackProjection(expected: MediaProjection?) {
        if (expected == null || playbackProjection !== expected) return
        playbackProjection = null
        projectionHandoff = false
        if (sink != null && shizuku == null) restart()
    }

    /** Resume the normal audio-only permission flow when the app-share permission was declined or failed. */
    @Synchronized
    fun finishProjectionHandoff() {
        if (!projectionHandoff) return
        projectionHandoff = false
        if (sink != null && playbackProjection == null && shizuku == null) restart()
    }

    @Synchronized
    fun setSink(value: AudioSink?) {
        // A new car audio channel is a new connection: allow auto-play again, and Shizuku another try
        if (value == null) {
            autoPlayed = false
            shizukuFailed = false
            shizukuRetries = 0
            shizukuRetries = 0
            // The session is over: the next connection's own auto-play decides
            switchOffPauseAt = 0L
            callsDroppedAt = 0L
            driveOffWatch?.cancel()
            driveOffWatch = null
        }
        sink = value
        restart()
    }

    /**
     * The car's guidance stream (navigation prompts), when it offers one. It comes right after the media
     * one: only the prompts' part changes, the music keeps going.
     */
    /** The negotiated AAP guidance format, available independently of Shizuku. */
    @Synchronized
    fun guidanceFormat(): PcmFormat? = guidanceSink?.format

    /** Sends one already-converted PCM chunk to the car's navigation channel. */
    @Synchronized
    fun sendGuidancePcm(data: ByteArray, timestampUs: Long, silent: Boolean): Boolean {
        val target = guidanceSink ?: return false
        target.onPcm(data, timestampUs, silent)
        return true
    }

    /** Ends a synthesized prompt cleanly and releases the temporary guidance focus. */
    @Synchronized
    fun finishGuidancePcm() {
        (guidanceSink as? AudioSinkChannel)?.finishAudio()
    }

    @Synchronized
    fun setGuidanceSink(value: AudioSink?) {
        guidanceSink = value
        if (shizuku == null) return // copying: the prompts stay on the phone either way
        shizukuGuidance?.stop()
        shizukuGuidance = null
        stopPrompts()
        startGuidance()
    }

    private fun restart() {
        playbackCaptureRetryJob?.cancel()
        playbackCaptureRetryJob = null
        playbackCaptureHealthyJob?.cancel()
        playbackCaptureHealthyJob = null
        playbackCaptureRetryCount = 0
        shizuku?.stop()
        shizuku = null
        playbackCapture?.stop()
        playbackCapture = null
        shizukuGuidance?.stop()
        shizukuGuidance = null
        stopPrompts()

        val mediaSink = sink
        if (mediaSink == null) {
            PhoneSpeakerMute.release(appContext)
            onAudioOnPhone?.invoke(false)
            return
        }

        // Use the user's explicit Android playback-capture consent for every car session.
        // No Shizuku shell route, display capture, or microphone input is used here.
        startPlaybackCapture(mediaSink)
    }

    /** With Shizuku: the prompts to the car's guidance stream, or, without one, left on the phone with the music lowered. */
    private fun startGuidance() {
        val g = guidanceSink
        if (g == null) {
            EventLog.log("Car audio: no guidance stream from the car (yet), navigation prompts stay on the phone")
            startPrompts(liftSpeaker = false)
            return
        }
        lateinit var started: ShizukuCapture
        started = ShizukuCapture(
            appContext, g, { IntArray(0) }, intArrayOf(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE),
            onStarted = { EventLog.log("Car audio: navigation prompts go to the car's guidance stream") },
            onFailed = { onGuidanceFailed(started) },
        )
        shizukuGuidance = started.also { it.start() }
    }

    /** The prompts' route failed: they stay on the phone (not muted with Shizuku), the music still steps aside. */
    @Synchronized
    private fun onGuidanceFailed(failed: ShizukuCapture) {
        if (shizukuGuidance !== failed) return
        shizukuGuidance = null
        failed.stop()
        EventLog.log("Car audio: navigation prompts could not be moved, they stay on the phone")
        startPrompts(liftSpeaker = false)
    }

    /** Follows prompts playing on the phone: the music in the car lowered under them, and the muted speaker lifted. */
    private fun startPrompts(liftSpeaker: Boolean) {
        val media = sink as? AudioSinkChannel ?: return
        prompts = NavPrompts(appContext) { speaking ->
            EventLog.log("Car audio: navigation prompt ${if (speaking) "on the phone, music lowered" else "over"}")
            media.ducked = speaking
            if (liftSpeaker) {
                if (speaking) PhoneSpeakerMute.lift(appContext) else PhoneSpeakerMute.lower(appContext)
            }
        }.also { p -> main.post { p.start() } }
    }

    private fun stopPrompts() {
        val p = prompts ?: return
        prompts = null
        (sink as? AudioSinkChannel)?.ducked = false
        main.post { p.stop() }
    }

    /**
     * Shizuku stopped working: retry briefly, then leave playback on the phone.
     * There is deliberately no screen-capture fallback.
     */
    @Synchronized
    private fun onShizukuFailed(failed: ShizukuCapture) {
        if (shizuku !== failed) return
        val currentSink = sink
        if (shizukuRetries < SHIZUKU_RETRIES) {
            shizukuRetries++
            EventLog.log("Car audio: Shizuku route failed, retrying ($shizukuRetries of $SHIZUKU_RETRIES)")
            failed.stop()
            shizuku = null
            scope.launch {
                delay(SHIZUKU_RETRY_MS)
                synchronized(this@CarAudio) {
                    if (sink === currentSink && currentSink != null && shizuku == null && !shizukuFailed) restart()
                }
            }
            return
        }
        shizukuFailed = true
        failed.stop()
        shizuku = null
        if (currentSink != null) startPlaybackCapture(currentSink)
        else {
            PhoneSpeakerMute.release(appContext)
            onAudioOnPhone?.invoke(true)
        }
    }

    /** Uses the same MediaProjection consent as Mirror Link; no second screen-capture prompt is needed. */
    @Synchronized
    private fun startPlaybackCapture(mediaSink: AudioSink) {
        val projection = playbackProjection
        if (projection == null) {
            PhoneSpeakerMute.release(appContext)
            if (projectionHandoff) {
                EventLog.log("Car audio: waiting for the shared screen/audio projection")
                return
            }
            EventLog.log("Car audio: playback-capture permission is not active; asking the phone to approve it")
            onAudioCapturePermissionRequired?.invoke()
            return
        }
        lateinit var capture: PlaybackCapture
        capture = PlaybackCapture(
            projection, mediaSink, carUsages(),
            onStarted = {
                synchronized(this@CarAudio) {
                    if (playbackCapture === capture) {
                        playbackCaptureRetryJob?.cancel()
                        playbackCaptureRetryJob = null
                        playbackCaptureHealthyJob?.cancel()
                        playbackCaptureHealthyJob = scope.launch {
                            delay(8_000L)
                            synchronized(this@CarAudio) {
                                if (playbackCapture === capture) playbackCaptureRetryCount = 0
                            }
                        }
                    }
                }
                PhoneSpeakerMute.engage(appContext)
                EventLog.log("Car audio: Android playback capture is sending media to the car")
                autoPlayOnce()
                onAudioOnPhone?.invoke(false)
            },
            onFailed = {
                synchronized(this@CarAudio) {
                    if (playbackCapture === capture) {
                        playbackCapture = null
                        PhoneSpeakerMute.release(appContext)
                        if (sink != null && playbackProjection != null &&
                            playbackCaptureRetryCount < MAX_PLAYBACK_CAPTURE_RETRIES
                        ) {
                            playbackCaptureRetryCount++
                            val attempt = playbackCaptureRetryCount
                            val retryDelay = PLAYBACK_CAPTURE_RETRY_BASE_MS * attempt
                            EventLog.log("Car audio: playback capture failed; retrying in " + retryDelay + "ms (" + attempt + "/" + MAX_PLAYBACK_CAPTURE_RETRIES + ")")
                            playbackCaptureRetryJob?.cancel()
                            playbackCaptureRetryJob = scope.launch {
                                delay(retryDelay)
                                synchronized(this@CarAudio) {
                                    if (sink != null && playbackCapture == null &&
                                        playbackProjection != null
                                    ) {
                                        startPlaybackCapture(mediaSink)
                                    }
                                }
                            }
                        } else {
                            EventLog.log("Car audio: playback capture retries exhausted; media remains on the phone")
                            onAudioOnPhone?.invoke(true)
                            if (sink != null && playbackProjection != null) {
                                EventLog.log("Car audio: requesting fresh audio-only consent after repeated capture failures")
                                onAudioCapturePermissionRequired?.invoke()
                            }
                        }
                    }
                }
            },
        )
        playbackCapture = capture
        capture.start()
    }

    /** Like Android Auto: start the music once per connection, only when it really goes to the car. */
    @Synchronized
    private fun autoPlayOnce() {
        if (autoPlayed) return
        autoPlayed = true
        if (shouldAutoPlay()) {
            EventLog.log("Car audio: auto-play on connect")
            main.post { NowPlaying.resume() }
        }
    }
}
