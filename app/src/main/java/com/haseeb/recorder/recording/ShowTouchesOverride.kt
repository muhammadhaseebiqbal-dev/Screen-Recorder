package com.haseeb.recorder.recording

/** Owns only an off-to-on change successfully made for this recording session. */
internal class ShowTouchesOverride(
    private val readEnabled: () -> Boolean?,
    private val writeEnabled: (Boolean) -> Boolean,
    private val onOwnershipChanged: (Boolean) -> Unit = {}
) {
    private var changedByRecording = false

    @Synchronized
    fun enableForRecording() {
        if (changedByRecording) return
        // Unknown state is left alone, because we cannot safely restore it later.
        if (readEnabled() != false) return
        // Persist ownership first so a process kill cannot strand Show Taps enabled.
        onOwnershipChanged(true)
        if (writeEnabled(true)) {
            changedByRecording = true
        } else {
            onOwnershipChanged(false)
        }
    }

    @Synchronized
    fun restore() {
        if (!changedByRecording) return
        when (readEnabled()) {
            false -> clearOwnership() // Already restored outside the recorder.
            true -> if (writeEnabled(false)) clearOwnership()
            null -> Unit // Retain ownership so a later cleanup can retry.
        }
    }

    private fun clearOwnership() {
        changedByRecording = false
        onOwnershipChanged(false)
    }
}
