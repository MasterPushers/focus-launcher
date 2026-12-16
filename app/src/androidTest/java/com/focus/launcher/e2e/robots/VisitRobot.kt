package com.focus.launcher.e2e.robots

import androidx.test.uiautomator.By
import com.focus.launcher.e2e.support.Device
import com.focus.launcher.e2e.support.Evidence
import com.focus.launcher.e2e.support.FixtureApp
import com.focus.launcher.ui.TestTags
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The visit card ("pause before opening"): before a visit, at its end, and while an app is locked. */
class VisitRobot(private val evidence: Evidence) {
    // UI Automator's selectors change in place when narrowed (hasDescendant adds to the same
    // object), so every lookup starts from a fresh one.
    private fun card() = By.res(TestTags.VISIT_CARD)

    fun appearsWithin(timeout: Duration): VisitRobot = apply {
        Device.waitFor(card(), "The visit card", timeout)
        evidence.step("visit-card")
    }

    /** Nothing interrupts the app for [duration]. */
    fun staysAwayFor(duration: Duration): VisitRobot = apply {
        if (Device.appears(card(), duration)) {
            evidence.step("visit-card-too-early")
            throw AssertionError("The visit card came up within $duration, and should not have")
        }
    }

    /** Before a visit: the requester's question, about [app]. */
    fun asksToOpen(app: FixtureApp): VisitRobot = apply {
        Device.waitFor(card().hasDescendant(By.text("Are you sure you want to open this app?")), "\"Are you sure you want to open this app?\"")
        Device.waitFor(card().hasDescendant(By.text("Close ${app.label}")), "\"Close ${app.label}\" on the visit card")
    }

    /** At the end of a visit, over [app]. */
    fun asksToContinue(app: FixtureApp): VisitRobot = apply {
        Device.waitFor(card().hasDescendant(By.text("Are you sure you want to continue?")), "\"Are you sure you want to continue?\"")
        Device.waitFor(card().hasDescendant(By.text("Close ${app.label}")), "\"Close ${app.label}\" on the visit card")
    }

    fun saysLocked(app: FixtureApp): VisitRobot = apply {
        Device.waitFor(card().hasDescendant(By.textStartsWith("${app.label} is locked for")), "\"${app.label} is locked for …\"")
        evidence.step("visit-locked")
    }

    /** Waits out the pause, then picks [minutes]. The card goes. */
    fun choose(minutes: Int) {
        val choice = "$minutes min"
        // The button is what gets enabled, not its text: a text node always reports itself enabled,
        // so waiting on the text would tap the button while it is still locked.
        fun button() = By.clickable(true).enabled(true).hasDescendant(By.text(choice))
        Device.waitFor(card().hasDescendant(button()), "\"$choice\", unlocked once the pause is over", 30.seconds)
            .findObject(button()).click()
        Device.waitGone(card(), "The visit card")
    }

    /** "Close …", the card's main button. */
    fun close(app: FixtureApp) {
        Device.waitFor(card().hasDescendant(By.text("Close ${app.label}")), "\"Close ${app.label}\" on the visit card")
            .findObject(By.text("Close ${app.label}")).click()
        Device.waitGone(card(), "The visit card")
    }

    /** "Go back", on the card of a locked app. */
    fun goBack() {
        Device.waitFor(card().hasDescendant(By.text("Go back")), "\"Go back\" on the visit card")
            .findObject(By.text("Go back")).click()
        Device.waitGone(card(), "The visit card")
    }
}
