package com.focus.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issues 65-67: a pause before each visit, its length, and what happens when it runs out. */
class VisitRulesTest {

    private val min = 60_000L
    private val now = 1_800_000_000_000L

    private fun decide(visitUntil: Long = 0L, lockedUntil: Long = 0L, inFrontSince: Long = now, pauseOn: Boolean = true) =
        VisitRules.decide(now, pauseOn, visitUntil, lockedUntil, inFrontSince)

    @Test fun `with the pause off nothing is asked, whatever is stored`() {
        assertEquals(VisitStep.OPEN, decide(pauseOn = false))
        assertEquals(VisitStep.OPEN, decide(pauseOn = false, lockedUntil = now + 5 * min))
        assertEquals(VisitStep.OPEN, decide(pauseOn = false, visitUntil = now - min, inFrontSince = now - 10 * min))
    }

    @Test fun `opening without a visit pauses first`() {
        assertEquals(VisitStep.PAUSE, decide())
        assertEquals(VisitStep.PAUSE, decide(visitUntil = now - 3 * min)) // an old visit is simply over
    }

    @Test fun `coming back inside a visit needs no new pause`() {
        assertEquals(VisitStep.OPEN, decide(visitUntil = now + 4 * min))
        assertEquals(VisitStep.OPEN, decide(visitUntil = now + 4 * min, inFrontSince = now - 11 * min))
    }

    @Test fun `a visit that runs out in front has ended`() {
        // Opened 15 minutes ago for 15 minutes; the timer fires right on time.
        assertEquals(VisitStep.ENDED, decide(visitUntil = now, inFrontSince = now - 15 * min))
        // The screen was off when it ran out; back on, the app is still in front.
        assertEquals(VisitStep.ENDED, decide(visitUntil = now - 2 * min, inFrontSince = now - 20 * min))
    }

    @Test fun `a visit that ran out before the app came back starts a new one`() {
        assertEquals(VisitStep.PAUSE, decide(visitUntil = now - 2 * min, inFrontSince = now - 30_000))
        assertEquals(VisitStep.PAUSE, decide(visitUntil = now - 2 * min, inFrontSince = now - 2 * min))
    }

    @Test fun `a lock holds until it runs out, even inside a visit`() {
        assertEquals(VisitStep.LOCKED, decide(lockedUntil = now + 5 * min))
        assertEquals(VisitStep.LOCKED, decide(lockedUntil = now + 1, visitUntil = now + 10 * min))
        assertEquals(VisitStep.PAUSE, decide(lockedUntil = now)) // just ran out
        assertEquals(VisitStep.PAUSE, decide(lockedUntil = now - min))
    }

    @Test fun `windows written before the clock was moved back are not trusted`() {
        val far = now + VisitRules.MAX_AHEAD_MS + min
        assertEquals(VisitStep.PAUSE, decide(lockedUntil = far))
        assertEquals(VisitStep.PAUSE, decide(visitUntil = far))
        assertTrue(VisitRules.running(now, now + VisitRules.MAX_AHEAD_MS))
        assertFalse(VisitRules.running(now, now))
    }

    @Test fun `minutes left are rounded up`() {
        assertEquals(5, VisitRules.minutesLeft(now, now + 5 * min))
        assertEquals(5, VisitRules.minutesLeft(now, now + 4 * min + 1))
        assertEquals(1, VisitRules.minutesLeft(now, now + 1_000))
        assertEquals(0, VisitRules.minutesLeft(now, now))
        assertEquals(0, VisitRules.minutesLeft(now, now - min))
    }

    @Test fun `the visit settings are off by default`() {
        val d = Settings()
        assertFalse(d.pauseBeforeOpening)
        assertEquals(10, d.pauseSeconds)
        assertEquals(listOf(5, 15, 30), d.visitOptions)
        assertEquals(0, d.lockAfterVisitMin)
        // Nothing that was there before changes.
        assertEquals(5, d.frictionSeconds)
        assertEquals(listOf(1, 5, 15), d.continueOptions)
    }

    @Test fun `the visit settings survive a round trip`() {
        val s = Settings(pauseBeforeOpening = true, pauseSeconds = 20, visitOptions = listOf(1, 10, 45, 60), lockAfterVisitMin = 15)
        val back = Settings.fromJson(JSONObject(s.toJson().toString()))
        assertEquals(s, back)
        assertTrue(back.pauseBeforeOpening)
        assertEquals(15, back.lockAfterVisitMin)
    }

    @Test fun `settings saved before visits existed load with them off`() {
        val old = JSONObject("""{"v":2,"timersEnabled":true,"frictionSeconds":20,"continueOptions":[5,15]}""")
        val s = Settings.fromJson(old)
        assertFalse(s.pauseBeforeOpening)
        assertEquals(10, s.pauseSeconds)
        assertEquals(listOf(5, 15, 30), s.visitOptions)
        assertEquals(0, s.lockAfterVisitMin)
        assertEquals(20, s.frictionSeconds)
        assertEquals(listOf(5, 15), s.continueOptions)
    }

    @Test fun `odd stored values are tamed`() {
        val odd = JSONObject("""{"pauseSeconds":-4,"visitOptions":[30,0,5,30,-1,15,60,1],"lockAfterVisitMin":-10}""")
        val s = Settings.fromJson(odd)
        assertEquals(0, s.pauseSeconds)
        assertEquals(listOf(1, 5, 15, 30), s.visitOptions) // sorted, no repeats, at most four
        assertEquals(0, s.lockAfterVisitMin)
        assertEquals(listOf(5, 15, 30), Settings.fromJson(JSONObject("""{"visitOptions":[]}""")).visitOptions)
    }

    @Test fun `extended visits are tallied apart from passes over the limit`() {
        val week = LimitStats(continued = 1, extended = 2) + LimitStats(bypassed = 1, extended = 1)
        assertEquals(3, week.extended)
        assertEquals(1, week.continued)
        assertEquals(1, week.bypassed)
    }
}
