package io.ulfa.launcher.core.model

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AppResultTest {
    @Test fun cancellationAfterSuspensionEscapesUnchanged() {
        val cancelled = CancellationException("cancel")
        val thrown = try {
            runBlocking { appResult { yield(); throw cancelled } }
            null
        } catch (e: CancellationException) {
            e
        }
        assertSame(cancelled, thrown)
    }

    @Test fun failuresPreserveUserMessagesAndFallback() {
        val io = IOException("读取失败")
        val failure = appResult { throw io } as AppResult.Failure
        assertSame(io, (failure.error as DomainError.Storage).cause)
        assertEquals("读取失败", failure.error.message)
        assertEquals("IllegalStateException", (appResult { throw IllegalStateException() } as AppResult.Failure).error.message)
    }
}
