package cl.porticoschile.overlay

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Avisos hablados. Pide a la música que baje mientras suenan, también en Android Auto, y la devuelve al terminar. */
class TripVoice(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()
    private val tts = TextToSpeech(context) { if (it == TextToSpeech.SUCCESS) prepare() }
    private var count = 0

    private fun prepare() {
        tts.language = Locale.forLanguageTag("es-CL")
        tts.setAudioAttributes(attributes)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) = release(id)
            override fun onStop(id: String, interrupted: Boolean) = release(id)
            override fun onError(id: String, code: Int) = release(id)

            @Deprecated("Lo exige la clase base")
            override fun onError(id: String) = release(id)
        })
    }

    @Synchronized
    fun say(text: String) {
        count++
        audio.requestAudioFocus(focus)
        // Los silencios dan tiempo a que la música baje antes de la primera palabra y a que el auto reproduzca la última
        tts.playSilentUtterance(300, TextToSpeech.QUEUE_ADD, null)
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, null)
        if (tts.playSilentUtterance(300, TextToSpeech.QUEUE_ADD, "$count") == TextToSpeech.ERROR) release("$count")
    }

    /** Con varios avisos en cola, la música vuelve recién después del último. */
    @Synchronized
    private fun release(id: String) {
        if (id == "$count") audio.abandonAudioFocusRequest(focus)
    }

    fun close() {
        tts.shutdown()
        audio.abandonAudioFocusRequest(focus)
    }
}
