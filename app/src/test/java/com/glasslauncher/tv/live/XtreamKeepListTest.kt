package com.glasslauncher.tv.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A channel list read with no channels in it never replaces one that has channels. */
class XtreamKeepListTest {
    @Test fun `an empty read keeps the list that has channels`() {
        assertTrue(Xtream.keepOld(0, 4210))
    }

    @Test fun `a read with channels replaces the list`() {
        assertFalse(Xtream.keepOld(4198, 4210))
        assertFalse(Xtream.keepOld(12, 0))
    }

    @Test fun `an empty read with nothing saved is saved (an account with no channels)`() {
        assertFalse(Xtream.keepOld(0, 0))
    }
}
