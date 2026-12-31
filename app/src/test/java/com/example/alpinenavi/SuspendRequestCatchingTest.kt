package com.example.alpinenavi

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SuspendRequestCatchingTest {
    @Test
    fun returnsSuccessfulRequestValue() = runBlocking {
        val result = runSuspendCatching { "route-ready" }

        assertEquals("route-ready", result.getOrNull())
        assertTrue(result.isSuccess)
    }

    @Test
    fun capturesOrdinaryRequestFailure() = runBlocking {
        val result = runSuspendCatching<String> {
            throw IllegalStateException("network unavailable")
        }

        assertTrue(result.isFailure)
        assertEquals("network unavailable", result.exceptionOrNull()?.message)
    }

    @Test(expected = CancellationException::class)
    fun propagatesCoroutineCancellationInsteadOfReturningFailure() {
        runBlocking {
            runSuspendCatching<String> {
                throw CancellationException("route request superseded")
            }
        }
    }
}
