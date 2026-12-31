package com.dvaosem.phone28

import org.fossify.phone.helpers.FlipToSilence
import org.fossify.phone.helpers.Reminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class CallHelpTest {
    @Test
    fun onlyTurningThePhoneSilencesIt() {
        val turned = FlipToSilence.Flip()
        assertFalse(turned.isTurned(9.8f, 1000))
        assertFalse(turned.isTurned(-9.6f, 1100))
        assertFalse(turned.isTurned(-9.6f, 1300))
        assertTrue(turned.isTurned(-9.6f, 1400))

        // it was lying like that before the call
        val lying = FlipToSilence.Flip()
        assertFalse((0..20).any { lying.isTurned(-9.8f, 1000L + it * 100) })

        // a swing of the hand is too short
        val swing = FlipToSilence.Flip()
        swing.isTurned(5f, 1000)
        assertFalse(swing.isTurned(-9f, 1100))
        assertFalse(swing.isTurned(2f, 1200))
        assertFalse(swing.isTurned(-9f, 1450))
    }

    @Test
    fun moments() {
        fun at(hour: Int) = Reminders.getMoments(LocalDateTime.of(2026, 12, 31, hour, 30)).associate { it.first to it.second }
        assertEquals(LocalDateTime.of(2027, 1, 1, 9, 0), at(10)[Reminders.Moment.MORNING])
        assertEquals(LocalDateTime.of(2026, 12, 31, 18, 0), at(10)[Reminders.Moment.EVENING])
        assertEquals(null, at(17)[Reminders.Moment.EVENING])
        assertEquals(LocalDateTime.of(2026, 12, 31, 9, 0), at(1)[Reminders.Moment.MORNING])
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 30), at(23)[Reminders.Moment.HOUR])
    }
}
