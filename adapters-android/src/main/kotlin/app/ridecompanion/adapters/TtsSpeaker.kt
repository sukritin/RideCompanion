package app.ridecompanion.adapters

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import app.ridecompanion.core.Speaker

/** Short spoken confirmations ("Paused", "Calling Rahul") through the helmet headset. */
class TtsSpeaker(context: Context) : Speaker {

    private var ready = false
    private val tts = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }.apply {
        // Navigation-guidance usage ducks music instead of stopping it.
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
    }

    override fun say(text: String) {
        if (ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, text)
    }

    fun shutdown() = tts.shutdown()
}
