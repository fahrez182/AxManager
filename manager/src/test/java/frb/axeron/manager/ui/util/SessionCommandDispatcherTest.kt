package frb.axeron.manager.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SessionCommandDispatcherTest {
    @Test fun actionIsRejectedWhileInputRemainsAvailable() {
        val submitted = mutableListOf<String>()
        val dispatcher = SessionCommandDispatcher { submitted.add(it) }
        assertTrue(dispatcher.start("first"))
        assertFalse(dispatcher.start("second"))
        assertTrue(dispatcher.input("response"))
        assertEquals(listOf("first", "response"), submitted)
        dispatcher.complete()
        assertFalse(dispatcher.input("orphan"))
        assertTrue(dispatcher.start("second"))
        assertEquals(listOf("first", "response", "second"), submitted)
    }

    @Test fun failedStartDoesNotLeaveDispatcherBusy() {
        var fail = true
        val dispatcher = SessionCommandDispatcher {
            if (fail) throw IllegalStateException("failed")
        }
        try { dispatcher.start("first"); throw AssertionError("Expected failure") }
        catch (_: IllegalStateException) { }
        fail = false
        assertTrue(dispatcher.start("second"))
    }

    @Test fun concurrentStartsSubmitOnlyOneCommand() {
        val submitted = CopyOnWriteArrayList<String>()
        val dispatcher = SessionCommandDispatcher { submitted.add(it) }
        val pool = Executors.newFixedThreadPool(8)
        val gate = CountDownLatch(1)
        try {
            val futures = (0 until 16).map { i -> pool.submit<Boolean> { gate.await(); dispatcher.start("command-$i") } }
            gate.countDown()
            assertEquals(1, futures.count { it.get(5, TimeUnit.SECONDS) })
            assertEquals(1, submitted.size)
        } finally { pool.shutdownNow() }
    }
}
