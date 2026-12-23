package com.shopledger.pos.core.voice

import android.content.Intent
import android.speech.RecognizerIntent

/** Speech search that listens in the language the item names are written in, so what it hears can match them. */
object VoiceSearch {
    /** Hindi when most item names are in Hindi letters, otherwise Indian English ("fevicol", "one inch screw"). */
    fun languageFor(itemNames: List<String>): String {
        val hindi = itemNames.count { name -> name.any { it in '\u0900'..'\u097F' } }
        return if (hindi * 2 > itemNames.size) "hi-IN" else "en-IN"
    }

    fun intent(prompt: String, language: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
}
