package com.mcpengu1.countdownclocksale.time

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The QS tile's handoff to MainActivity: a request set in the (shared) app
 * process must survive a cold start (process created for the tap) but not a
 * later normal launch minutes afterwards.
 */
class PipRequestTest {

    @Test
    fun freshRequest_isConsumable() {
        assertTrue(PipRequest.isFresh(unsetAt = 1_000L, nowUptime = 1_000L + PipRequest.TTL_MS - 1))
    }

    @Test
    fun expiredRequest_isNotConsumable() {
        assertFalse(PipRequest.isFresh(unsetAt = 1_000L, nowUptime = 1_000L + PipRequest.TTL_MS))
        assertFalse(PipRequest.isFresh(unsetAt = 1_000L, nowUptime = 1_000L + PipRequest.TTL_MS + 60_000))
    }

    @Test
    fun noRequest_isNotConsumable() {
        assertFalse(PipRequest.isFresh(unsetAt = -1L, nowUptime = 0))
    }

    /** Note the parameter names: [isFresh]'s default reads the real flag. */
    @Test
    fun consumedByTheDefaultSignature() {
        PipRequest.request()
        try {
            assertTrue(PipRequest.isFresh())
        } finally {
            PipRequest.clear()
        }
    }

    /** The focus-time consumption: true once, then the request is gone. */
    @Test
    fun consumeIfFresh_consumesExactlyOnce() {
        PipRequest.request()
        try {
            assertTrue(PipRequest.consumeIfFresh())
            assertFalse(PipRequest.consumeIfFresh())
        } finally {
            PipRequest.clear()
        }
    }

    @Test
    fun consumeIfFresh_expiredConsumesNothing() {
        PipRequest.request()
        try {
            // Not really expired, but far enough in the past for this flag.
            assertFalse(
                PipRequest.consumeIfFresh(
                    unsetAt = 0L, nowUptime = PipRequest.TTL_MS
                )
            )
        } finally {
            PipRequest.clear()
        }
    }
}
