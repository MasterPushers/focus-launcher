package com.focus.launcher.e2e.journeys

import com.focus.launcher.e2e.support.FixtureApp.GAME
import com.focus.launcher.e2e.support.Given
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Test

/**
 * "Pause before opening" (issues 65-67): a pause and a chosen length before each visit to an app
 * with a timer, and what happens when the visit is over. The last two wait for a one-minute visit
 * to run out in real time.
 */
class VisitJourney : Journey() {
    /** The pause comes before the game; the length chosen opens it, and coming back inside the visit needs no new pause. */
    @Test
    fun aPauseComesFirstAndAChosenVisitOpensTheGame() {
        Given.visits(pauseSeconds = 3, lengths = listOf(1, 5))
        Given.minutesLeftToday(GAME, 30)
        home.openAppList().search("dummy g").open(GAME)
        visit.appearsWithin(10.seconds).asksToOpen(GAME).choose(5)
        app.isOpen(GAME)
        home.pressHome().isShown().openAppList().search("dummy g").open(GAME)
        visit.staysAwayFor(5.seconds)
        app.isOpen(GAME)
    }

    /** "Close" on the pause: the game does not open, the app list is still there. */
    @Test
    fun closingThePauseLeavesTheGameShut() {
        Given.visits(pauseSeconds = 3, lengths = listOf(1, 5))
        Given.minutesLeftToday(GAME, 30)
        home.openAppList().search("dummy g").open(GAME)
        visit.appearsWithin(10.seconds).asksToOpen(GAME).close(GAME)
        appList.isShown()
    }

    /** With the accessibility service, a visit that runs out asks again over the game. */
    @Test
    fun aVisitThatRunsOutAsksAgain() {
        Given.accessibilityService(on = true)
        Given.visits(pauseSeconds = 3, lengths = listOf(1, 5))
        Given.minutesLeftToday(GAME, 30)
        home.openAppList().search("dummy g").open(GAME)
        visit.appearsWithin(10.seconds).asksToOpen(GAME).choose(1)
        app.isOpen(GAME)
        visit.staysAwayFor(30.seconds)
        visit.appearsWithin(2.minutes).asksToContinue(GAME).close(GAME)
        home.isShown()
    }

    /** Set to lock: when the visit runs out the game goes, and stays shut from Focus too. */
    @Test
    fun aVisitThatRunsOutLocksTheGame() {
        Given.accessibilityService(on = true)
        Given.visits(pauseSeconds = 3, lengths = listOf(1, 5), lockMinutes = 5)
        Given.minutesLeftToday(GAME, 30)
        home.openAppList().search("dummy g").open(GAME)
        visit.appearsWithin(10.seconds).asksToOpen(GAME).choose(1)
        app.isOpen(GAME)
        visit.appearsWithin(2.minutes).saysLocked(GAME).goBack()
        home.isShown().openAppList().search("dummy g").open(GAME)
        visit.appearsWithin(10.seconds).saysLocked(GAME).goBack()
    }
}
