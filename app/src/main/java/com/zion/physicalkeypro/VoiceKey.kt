package com.zion.physicalkeypro

/**
 * Voice key: one button for talking, like the Prompt Key on the Clicks Communicator.
 * In a text box it starts or stops voice typing; anywhere else it takes a voice note.
 *
 * The phone's side button can open an app, so the voice key is a tiny "app" of its own
 * ([VoiceKeyActivity]) that you pick for that button in the phone's Shortcut keys settings.
 */
object VoiceKey {
    enum class Action { START_TYPING, STOP_TYPING, TAKE_NOTE }

    /** Opening the voice key can take focus from the app first. Changes this recent still count. */
    const val GRACE_MS = 700L
    /** How long a text box must have been back before voice typing starts in it. */
    const val SETTLE_MS = 250L

    fun decide(voiceOn: Boolean, sinceVoiceStopped: Long, inTextBox: Boolean, sinceLeftTextBox: Long): Action = when {
        voiceOn || sinceVoiceStopped < GRACE_MS -> Action.STOP_TYPING
        inTextBox || sinceLeftTextBox < GRACE_MS -> Action.START_TYPING
        else -> Action.TAKE_NOTE
    }

    /** Adds the next piece of speech to a note, with a space between pieces unless there's a line break. */
    fun join(soFar: String, next: String): String {
        val n = next.trim(' ')
        return when {
            n.isEmpty() -> soFar
            soFar.isEmpty() || soFar.last().isWhitespace() || n.first() in "\n,.?!:" -> soFar + n
            else -> "$soFar $n"
        }
    }
}
