package com.example.vault.android.ui.reveal

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Sound for the reveal. `DESIGN.md` §7 — *"Sound is opt-in, off by default. A reveal may be opened
 * on a train."*
 *
 * Three rules, all enforced here rather than in a screen:
 *
 * 1. **Off by default, always.** [isEnabled] starts false on every device and stays false until
 *    the reader touches the control. The preference is a single boolean in the app's own
 *    preferences and never leaves the phone.
 * 2. **`soundOptIn` is a ceiling, not a setting.** At `gentle` and `none` the ceremony tokens set
 *    it false, so the control is not even offered — a reveal for someone going through a hard time
 *    does not get to make a noise. That is [RevealPlan.soundOffered]'s job; this class is only
 *    asked to play once both agree.
 * 3. **Nothing is fetched, and nothing is bundled.** The tone is synthesised, so there is no audio
 *    asset in the APK, no request on a bad 3am connection, and nothing to fail silently.
 *
 * Synthesis also keeps it honest about §3: a soft struck tone that decays, matching a card coming
 * to rest. It is not a chime, a fanfare, or anything that would read as a notification — and the
 * numbers below are the web's, from `web/src/lib/motion/sound.ts`, so the two platforms make the
 * same sound.
 */
internal class RevealSound(context: Context) {

    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    private var track: AudioTrack? = null

    /** False unless the reader has said otherwise, on this device, in a previous session. */
    fun isEnabled(): Boolean = runCatching { preferences.getBoolean(KEY, false) }.getOrDefault(false)

    fun setEnabled(enabled: Boolean) {
        // The preference not persisting is survivable; failing the reveal is not.
        runCatching { preferences.edit().putBoolean(KEY, enabled).apply() }
    }

    /** A card coming to rest. Silent unless the reader opted in. */
    fun playSettle(enabled: Boolean) {
        if (!enabled) return
        runCatching {
            val audio = track ?: build().also { track = it }
            audio.stop()
            audio.reloadStaticData()
            audio.play()
        }
    }

    /** Called from the screen's teardown. A tone outliving its screen is a bug you cannot see. */
    fun release() {
        runCatching {
            track?.stop()
            track?.release()
        }
        track = null
    }

    private fun build(): AudioTrack {
        val samples = tone()
        val bytes = samples.size * Short.SIZE_BYTES
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val attributes = AudioAttributes.Builder()
            // Not USAGE_NOTIFICATION: this is not an alert, it must not duck other audio the way
            // one does, and it must not ring through a Do Not Disturb exemption.
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        return AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            // API 26, which is this app's floor.
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
            .apply { write(samples, 0, samples.size) }
    }

    /** One struck, decaying sine. No sustain and nothing that rings. */
    private fun tone(): ShortArray {
        val count = (SAMPLE_RATE * DECAY_SECONDS).toInt()
        val peak = Short.MAX_VALUE * PEAK_GAIN
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            // A short linear attack so the onset is a strike rather than a click, then an
            // exponential decay — the same envelope the web's oscillator is given.
            val attack = (t / ATTACK_SECONDS).coerceAtMost(1.0)
            val decay = exp(-t / (DECAY_SECONDS / DECAY_CONSTANTS))
            (sin(2.0 * PI * FREQUENCY_HZ * t) * peak * attack * decay).toInt().toShort()
        }
    }

    private companion object {
        const val PREFERENCES = "av_reveal"
        const val KEY = "sound"

        const val SAMPLE_RATE = 44_100

        /** Low and warm; a high tone reads as an alert. */
        const val FREQUENCY_HZ = 174.0
        const val DECAY_SECONDS = 0.55
        const val ATTACK_SECONDS = 0.012

        /** Quiet on purpose. This plays over a phone speaker in a room with someone in it. */
        const val PEAK_GAIN = 0.06

        /** How many time constants of decay fit in [DECAY_SECONDS]; e^-5 is silence. */
        const val DECAY_CONSTANTS = 5.0
    }
}
