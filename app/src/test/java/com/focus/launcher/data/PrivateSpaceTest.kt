package com.focus.launcher.data

import android.os.UserManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which profile an app is in, and where Focus may list it (issue 15, Android 15's private space). */
class PrivateSpaceTest {
    @Test fun `the written-out user type is Android's`() {
        assertEquals(UserManager.USER_TYPE_PROFILE_PRIVATE, USER_TYPE_PRIVATE)
    }

    @Test fun `the phone's own profile is personal whatever its type`() {
        assertEquals(ProfileKind.PERSONAL, profileKind(isMain = true, userType = null))
        assertEquals(ProfileKind.PERSONAL, profileKind(isMain = true, userType = "android.os.usertype.full.SYSTEM"))
    }

    @Test fun `the private profile is private, never work`() {
        assertEquals(ProfileKind.PRIVATE, profileKind(isMain = false, userType = USER_TYPE_PRIVATE))
    }

    @Test fun `every other profile is work, as before Android 15`() {
        assertEquals(ProfileKind.WORK, profileKind(isMain = false, userType = UserManager.USER_TYPE_PROFILE_MANAGED))
        assertEquals(ProfileKind.WORK, profileKind(isMain = false, userType = UserManager.USER_TYPE_PROFILE_CLONE))
        // Android 14 and older say nothing about the type.
        assertEquals(ProfileKind.WORK, profileKind(isMain = false, userType = null))
    }

    @Test fun `a private space alone is no work profile, so the calendar notes about one stay away`() {
        assertFalse(anyWorkProfile(listOf(ProfileKind.PERSONAL)))
        assertFalse(anyWorkProfile(listOf(ProfileKind.PERSONAL, ProfileKind.PRIVATE)))
    }

    @Test fun `a work profile counts, with or without a private space`() {
        assertTrue(anyWorkProfile(listOf(ProfileKind.PERSONAL, ProfileKind.WORK)))
        assertTrue(anyWorkProfile(listOf(ProfileKind.PERSONAL, ProfileKind.PRIVATE, ProfileKind.WORK)))
    }

    @Test fun `personal and work apps go everywhere, a paused work profile included`() {
        for (locked in listOf(false, true)) {
            assertEquals(AppPlace.EVERYWHERE, placeOf(ProfileKind.PERSONAL, locked))
            assertEquals(AppPlace.EVERYWHERE, placeOf(ProfileKind.WORK, locked))
        }
    }

    @Test fun `private apps go to the Private tab while unlocked and nowhere while locked`() {
        assertEquals(AppPlace.PRIVATE_TAB, placeOf(ProfileKind.PRIVATE, locked = false))
        assertEquals(AppPlace.NOWHERE, placeOf(ProfileKind.PRIVATE, locked = true))
    }
}
