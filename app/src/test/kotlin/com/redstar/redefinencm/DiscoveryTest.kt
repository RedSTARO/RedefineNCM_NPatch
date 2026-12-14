package com.redstar.redefinencm

import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    @Test fun requiresHostMainProcessAndFirstPackage() {
        assertTrue(inScope(HOST, HOST, true))
        assertFalse(inScope("$HOST:play", HOST, true))
        assertFalse(inScope(HOST, HOST, false))
        assertFalse(inScope(null, HOST, true))
        assertFalse(inScope(HOST, "other", true))
    }

    @Test fun renamedPackageUsesOriginalClassesButNotOriginalProcessOrMedia() {
        val installed = "com.redstar.redefinencm.music"
        val original = "com.netease.cloudmusic"
        assertTrue(inScope(installed, installed, true))
        assertFalse(inScope(original, original, true))
        assertFalse(inScope(installed, original, true))
        assertFalse(inScope(original, installed, true))
        assertEquals(SurfaceKind.HOME, surfaceFor("$original.activity.MainActivity", SUPPORTED_BUILD))
        assertEquals(SurfaceKind.PLAYER, surfaceFor("$original.activity.PlayerActivity", SUPPORTED_BUILD))
        assertNull(surfaceFor("$installed.activity.PlayerActivity", SUPPORTED_BUILD))
        val own = Candidate(1, installed, Origin.OWN_PROCESS)
        val other = Candidate(2, original, Origin.ACTIVITY)
        assertEquals(listOf(own), ownCandidates(listOf(own, other)))
        assertTrue(ownCandidates(listOf(other)).isEmpty())
    }

    @Test fun uniqueOwnedSessionOnly() {
        val a = Candidate(1, HOST, Origin.ACTIVITY)
        val foreign = Candidate(3, "other", Origin.OWN_NOTIFICATION)
        val duplicate = a.copy(origin = Origin.OWN_NOTIFICATION)
        assertEquals(a, ownCandidates(listOf(foreign, a, duplicate)).singleOrNull())
        assertNull(ownCandidates(listOf(a, a.copy(token = 2))).singleOrNull())
        assertNull(ownCandidates(listOf(foreign)).singleOrNull())
    }

}
