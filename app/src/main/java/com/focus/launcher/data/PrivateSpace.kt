package com.focus.launcher.data

import android.content.pm.LauncherApps
import android.os.Build
import android.os.Process
import android.os.UserHandle

/**
 * Android 15's private space (issue 15), as the drawer's Private tab shows it. Android lets only
 * the default home app see it, and only because the manifest declares ACCESS_HIDDEN_PROFILES.
 * Its apps live here and nowhere else: never in [AppRepository.apps], so no other list, picker,
 * search, sort, fast app or review can come across them, and never in the remembered app list.
 */
data class PrivateSpace(
    val user: UserHandle,
    /** Locked = the profile is in quiet mode: stopped, its apps hidden. */
    val locked: Boolean,
    /** "Hide private space when it's locked", the user's choice in Android's settings (Android 16+). */
    val hiddenWhileLocked: Boolean,
    /** Its apps, by name. Always empty while locked. */
    val apps: List<AppEntry>,
)

/** The kind of Android profile an app lives in. */
enum class ProfileKind { PERSONAL, WORK, PRIVATE }

/** Where Focus may show the apps of a profile. */
enum class AppPlace {
    /** Every list, the search, the pickers and the home screen (work apps under the Work tab). */
    EVERYWHERE,
    /** The drawer's Private tab, and nothing else. */
    PRIVATE_TAB,
    /** Nowhere at all. */
    NOWHERE,
}

/** `UserManager.USER_TYPE_PROFILE_PRIVATE` (API 35), written out so that the rules below can be unit tested. */
const val USER_TYPE_PRIVATE = "android.os.usertype.profile.PRIVATE"

/**
 * Which kind of profile a user is, from `LauncherApps.getLauncherUserInfo(user).userType`. Any
 * other profile Android hands a launcher counts as work, as all of them did before Android 15.
 */
internal fun profileKind(isMain: Boolean, userType: String?): ProfileKind = when {
    isMain -> ProfileKind.PERSONAL
    userType == USER_TYPE_PRIVATE -> ProfileKind.PRIVATE
    else -> ProfileKind.WORK
}

/**
 * What kind of profile [user] is, as Android tells a launcher: one binder call on Android 15 and
 * newer, none before (there is no private space before 15). Android answers only about profiles
 * this app may see; [LauncherApps.getProfiles] lists the private space only to the default home
 * app that declares ACCESS_HIDDEN_PROFILES.
 */
fun LauncherApps.kindOf(user: UserHandle): ProfileKind {
    if (user == Process.myUserHandle()) return ProfileKind.PERSONAL
    val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        try {
            getLauncherUserInfo(user)?.userType
        } catch (_: Exception) {
            null
        }
    } else {
        null
    }
    return profileKind(isMain = false, userType = type)
}

/** True when one of the phone's profiles is a work profile. A private space alone is not one. */
internal fun anyWorkProfile(kinds: List<ProfileKind>): Boolean = kinds.any { it == ProfileKind.WORK }

/**
 * Where the apps of a profile may appear. A paused work profile keeps its apps listed, as before;
 * a locked private space shows none (Android: "while locked, no apps in the private space
 * container should be visible or discoverable through mechanisms such as search").
 */
internal fun placeOf(kind: ProfileKind, locked: Boolean): AppPlace = when (kind) {
    ProfileKind.PERSONAL, ProfileKind.WORK -> AppPlace.EVERYWHERE
    ProfileKind.PRIVATE -> if (locked) AppPlace.NOWHERE else AppPlace.PRIVATE_TAB
}
