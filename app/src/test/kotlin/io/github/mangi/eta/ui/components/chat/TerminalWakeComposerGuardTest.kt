package io.github.mangi.eta.ui.components.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalWakeComposerGuardTest {
    @Test
    fun onlyASettledAndCleanComposerCanBeLeft() {
        val guard = TerminalWakeComposerGuard()
        assertFalse(guard.canLeave()) // A missing composer is not proof that there is no local draft.
        var unsentLocalText = false
        var pickingAttachment = false
        val closeComposer = guard.register(composer = true) { unsentLocalText }
        val closePicker = guard.register(composer = false) { pickingAttachment }
        assertTrue(guard.canLeave())
        unsentLocalText = true
        assertFalse(guard.canLeave())
        unsentLocalText = false
        pickingAttachment = true
        assertFalse(guard.canLeave())
        closePicker()
        assertTrue(guard.canLeave())
        closeComposer()
        assertFalse(guard.canLeave())
    }
}
