package com.glasslauncher.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two copies of the home screen can be open (Home's own and one in an app's task): a search goes to the one asked. */
class AskForTest {
    @Test fun theCopyAskedTakesIt() = assertTrue(AskFor.takes(owner = 7, me = 7))
    @Test fun anotherCopyLeavesIt() = assertFalse(AskFor.takes(owner = 7, me = 9))
    @Test fun noneNamedAnyCopyTakesIt() = assertTrue(AskFor.takes(owner = 0, me = 9))
    @Test fun noneNamedGoesToTheOneLastInFront() = assertEquals(5, AskFor.owner(asked = 0, front = 5))
    @Test fun theOneNamedWinsOverTheFront() = assertEquals(7, AskFor.owner(asked = 7, front = 5))
    @Test fun theCopyOutOfSightLeavesATitle() = assertFalse(AskFor.takes(AskFor.owner(asked = 0, front = 5), me = 9))
    @Test fun aPlainLaunchGoesToTheHomeCopy() = assertTrue(AskFor.toHomeCopy(homeLaunch = false))
    @Test fun aHomeLaunchStaysWhereItIs() = assertFalse(AskFor.toHomeCopy(homeLaunch = true))
    @Test fun aHandedOverLaunchHoldsWhatItAskedFor() = assertTrue(AskFor.EXTRA_HANDED in AskFor.REQUESTS)
    @Test fun thePhonesLaunchHoldsAgainstHome() = assertTrue(AskFor.EXTRA_PHONE in AskFor.REQUESTS)
    @Test fun aSearchAskedForHoldsAgainstHome() = assertTrue("open_search" in AskFor.REQUESTS)
}
