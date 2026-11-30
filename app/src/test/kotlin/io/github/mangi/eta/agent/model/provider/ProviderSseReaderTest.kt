package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderSseReaderTest {
    @Test
    fun framingHandlesCommentsMultilineDataAndOptionalFinalFrameWithoutBlankLine() {
        val source = ": keepalive\r\n\r\nevent: delta\r\ndata: 第一行\r\ndata: 第二行\r\n\r\n" +
            "event: done\ndata: 终态"
        for (dispatchPartial in listOf(false, true)) {
            val events = mutableListOf<Pair<String, String>>()
            readProviderSse(
                source.byteInputStream(), AgentRunController(), dispatchPartialFrameAtEof = dispatchPartial,
            ) { name, data, _ ->
                events += name to data
                true
            }
            val expected = listOf("delta" to "第一行\n第二行", "done" to "终态")
            assertEquals(if (dispatchPartial) expected else expected.take(1), events)
        }
    }

    @Test
    fun terminalEventClosesStreamWithoutReadingAgain() {
        val stream = TrackedStream("data: completed\n\n", rejectEofRead = true)
        readProviderSse(stream, AgentRunController()) { _, data, _ ->
            assertEquals("completed", data)
            false
        }
        assertTrue(stream.closed)
    }

    @Test
    fun cancellationStopsBufferedEventsAndClosesStream() {
        val stream = TrackedStream("data: first\n\ndata: second\n\n")
        val controller = AgentRunController()
        val received = mutableListOf<String>()
        val failure = runCatching {
            readProviderSse(stream, controller) { _, data, _ ->
                received += data
                controller.cancel()
                true
            }
        }.exceptionOrNull()
        assertTrue(failure is AgentRunCancelledException)
        assertEquals(listOf("first"), received)
        assertTrue(stream.closed)
    }

    @Test
    fun consumerFailurePropagatesAndClosesStream() {
        val stream = TrackedStream("data: invalid\n\n")
        val expected = IllegalArgumentException("Invalid fixture")
        val failure = runCatching {
            readProviderSse(stream, AgentRunController()) { _, _, _ -> throw expected }
        }.exceptionOrNull()
        assertSame(expected, failure)
        assertTrue(stream.closed)
    }

    @Test
    fun receiptUsesPayloadReadsNotCallbacksOrDelayedLineEndings() {
        var clock = 0L
        val stream = TimedStream(
            listOf(
                100L to "data: first\n\ndata: coalesced",
                300L to "\n\n",
                600L to "data: separate\n",
                900L to "\n",
            ).map { (at, data) -> at to data.toByteArray(Charsets.UTF_8) },
        ) { clock = it }
        val received = mutableListOf<Pair<String, Long?>>()
        readProviderSse(stream, AgentRunController(), nowNanos = { clock }) { _, data, receipt ->
            received += data to receipt
            // Client-side parsing / delivery between frames must not advance the receipt time.
            clock += 150_000_000L
            true
        }

        assertEquals(listOf("first" to 100_000_000L, "coalesced" to 100_000_000L, "separate" to 600_000_000L), received)
    }

    @Test
    fun splitUtf8AndCrlfKeepTheLastNonblankPayloadByteReceipt() {
        var clock = 0L
        val character = "界".toByteArray(Charsets.UTF_8)
        val prefix = "event: delta\r\ndata: 第一行\r\ndata: ".toByteArray(Charsets.UTF_8)
        val stream = TimedStream(
            listOf(
                100L to (prefix + character.copyOfRange(0, 1)),
                300L to character.copyOfRange(1, character.size),
                500L to "\u3000\t\r".toByteArray(Charsets.UTF_8),
                700L to "\n\r".toByteArray(Charsets.UTF_8),
                900L to "\nevent: done\rdata: 终态".toByteArray(Charsets.UTF_8),
            ),
        ) { clock = it }
        val received = mutableListOf<Triple<String, String, Long?>>()
        readProviderSse(stream, AgentRunController(), nowNanos = { clock }) { name, data, receipt ->
            received += Triple(name, data, receipt)
            true
        }

        assertEquals(listOf(Triple("delta", "第一行\n界\u3000\t", 300_000_000L), Triple("done", "终态", 900_000_000L)), received)
    }

    private class TimedStream(
        reads: List<Pair<Long, ByteArray>>,
        private val onRead: (Long) -> Unit,
    ) : InputStream() {
        private val reads = reads.iterator()

        override fun read(): Int = error("Expected a buffered read")

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (!reads.hasNext()) return -1
            val (timeMs, bytes) = reads.next()
            check(bytes.size <= length)
            bytes.copyInto(buffer, offset)
            onRead(timeMs * 1_000_000L)
            return bytes.size
        }
    }

    private class TrackedStream(
        content: String,
        private val rejectEofRead: Boolean = false,
    ) : ByteArrayInputStream(content.toByteArray(Charsets.UTF_8)) {
        var closed = false
            private set

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            check(!rejectEofRead || available() > 0) { "Reader waited beyond terminal event" }
            return super.read(buffer, offset, length)
        }

        override fun close() {
            closed = true
            super.close()
        }
    }
}
