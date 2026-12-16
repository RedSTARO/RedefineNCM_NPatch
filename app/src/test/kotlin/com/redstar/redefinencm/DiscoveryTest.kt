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
        assertFalse(inScope("", "", true))
        assertTrue(inScope("example.main", "example.client", true, "example.main"))
        assertFalse(inScope("example.client", "example.client", true, "example.main"))
    }

    @Test fun selectedPackageDeterminesProcessAndMediaOwnership() {
        val installed = "com.redstar.redefinencm.music"
        val original = "com.netease.cloudmusic"
        assertTrue(inScope(installed, installed, true))
        assertTrue(inScope(original, original, true))
        assertFalse(inScope(installed, original, true))
        assertFalse(inScope(original, installed, true))
        val own = Candidate(1, installed, Origin.OWN_PROCESS)
        val other = Candidate(2, original, Origin.ACTIVITY)
        assertEquals(listOf(own), ownCandidates(installed, listOf(own, other)))
        assertTrue(ownCandidates(installed, listOf(other)).isEmpty())
        assertEquals(listOf(other), ownCandidates(original, listOf(own, other)))
        val dynamic = discoverCandidates(original, 1, { listOf(2) }, { emptyList() }, { emptyList() }) {
            if (it == 1) installed else original
        }
        assertEquals(2, dynamic.single().token)
    }

    @Test fun uniqueOwnedSessionOnly() {
        val a = Candidate(1, HOST, Origin.ACTIVITY)
        val foreign = Candidate(3, "other", Origin.OWN_NOTIFICATION)
        val duplicate = a.copy(origin = Origin.OWN_NOTIFICATION)
        assertEquals(a, ownCandidates(HOST, listOf(foreign, a, duplicate)).singleOrNull())
        assertNull(ownCandidates(HOST, listOf(a, a.copy(token = 2))).singleOrNull())
        assertNull(ownCandidates(HOST, listOf(foreign)).singleOrNull())
    }

    @Test fun restrictedPackageApiAndMissingNotificationsDoNotEraseLocalSessions() {
        val local = discoverCandidates<Int>(HOST, null, { listOf(1) },
            { throw SecurityException() }, { emptyList() }, { HOST })
        assertEquals(Candidate(1, HOST, Origin.OWN_PROCESS), local.single())

        val activity = discoverCandidates(HOST, 2, { emptyList() },
            { throw NoSuchMethodError() }, { throw SecurityException() }, { HOST })
        assertEquals(Candidate(2, HOST, Origin.ACTIVITY), activity.single())
    }

    @Test fun oneBadControllerDoesNotHideOtherTokensOrResolveAmbiguity() {
        val verified = discoverCandidates(HOST, 1, { listOf(2, 3) }, { listOf(4, 5) },
            { throw AssertionError("Verified package session needs no notification access") }) { token ->
            when (token) {
                1 -> throw IllegalStateException("released")
                2 -> null
                4 -> "com.netease.cloudmusic"
                else -> HOST
            }
        }
        assertEquals(listOf(3, 5), verified.map { it.token })
        assertNull(verified.singleOrNull())
    }

    @Test fun foreignAndDeadTokensCannotSuppressNotificationFallback() {
        val result = discoverCandidates(HOST, 1, { emptyList() }, { listOf(2) }, { listOf(3, 4) }) { token ->
            when (token) {
                1 -> "other"
                2 -> throw SecurityException()
                3 -> throw IllegalArgumentException()
                else -> HOST
            }
        }
        assertEquals(Candidate(4, HOST, Origin.OWN_NOTIFICATION), result.single())
    }

    @Test fun duplicateTokensAreCheckedOnlyOnceAndDistinctHostsRemainAmbiguous() {
        val reads = mutableListOf<Int>()
        val result = discoverCandidates(HOST, 1, { listOf(1) }, { throw SecurityException() },
            { listOf(1, 2, 2) }) { token -> reads.add(token); HOST }
        assertEquals(listOf(1, 2), reads)
        assertNull(result.singleOrNull())
    }

    @Test fun releaseDuringVerificationInvalidatesEvenAnActivityDuplicate() {
        var active = listOf(1, 2)
        val result = discoverCandidates(HOST, 1, { active }, { listOf(1, 2) }, { emptyList() }) {
            active = listOf(2)
            HOST
        }
        assertEquals(Candidate(2, HOST, Origin.OWN_PROCESS), result.single())
    }

    @Test fun newLocalSessionDuringVerificationDefersSelectionUntilNextPoll() {
        var active = listOf(1)
        val result = discoverCandidates(HOST, 1, { active }, { listOf(1) }, { emptyList() }) {
            active = listOf(1, 2)
            HOST
        }
        assertTrue(result.isEmpty())
    }
}
