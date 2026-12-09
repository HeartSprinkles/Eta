package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** 只处理 SSE 分帧；各协议自行解释事件并在终态返回 false，不等待服务端关闭连接。 */
internal fun readProviderSse(
    stream: InputStream,
    runController: AgentRunController,
    dispatchPartialFrameAtEof: Boolean = true,
    onEvent: (event: String, data: String) -> Boolean,
) = readProviderSse(stream, runController, dispatchPartialFrameAtEof) { event, data, _ ->
    onEvent(event, data)
}

internal fun readProviderSse(
    stream: InputStream,
    runController: AgentRunController,
    dispatchPartialFrameAtEof: Boolean = true,
    nowNanos: () -> Long = System::nanoTime,
    onEvent: (event: String, data: String, receivedAtNanos: Long?) -> Boolean,
) {
    var event = ""
    var dataReceivedAt: Long? = null
    val dataLines = mutableListOf<String>()

    fun dispatch(): Boolean {
        val name = event
        val payload = dataLines.joinToString("\n")
        val receivedAt = dataReceivedAt
        event = ""
        dataReceivedAt = null
        dataLines.clear()
        if (payload.isBlank()) return true
        runController.throwIfCancelled()
        return onEvent(name, payload, receivedAt)
    }

    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    val lineBytes = ByteArrayOutputStream()
    val lineReads = mutableListOf<SseLineRead>()

    fun acceptLine(): Boolean {
        if (lineBytes.size() == 0) return dispatch()
        // CR and LF cannot occur inside a UTF-8 sequence, so decode after joining all byte fragments.
        val line = lineBytes.toString(Charsets.UTF_8.name())
        when {
            line.startsWith("event:") -> event = line.removePrefix("event:").trim()
            line.startsWith("data:") -> {
                val data = line.removePrefix("data:").removePrefix(" ")
                dataLines += data
                val lastContent = data.indexOfLast { !it.isWhitespace() }
                if (lastContent >= 0) {
                    dataReceivedAt = if (lineReads.size == 1 || lastContent == data.lastIndex) {
                        lineReads.last().receivedAtNanos
                    } else {
                        // Keep trailing whitespace in the payload, but not in the timing boundary.
                        val trailingBytes = data.substring(lastContent + 1).toByteArray(Charsets.UTF_8).size
                        val payloadEnd = lineBytes.size() - trailingBytes
                        lineReads.first { it.endOffset >= payloadEnd }.receivedAtNanos
                    }
                }
            }
        }
        lineBytes.reset()
        lineReads.clear()
        return true
    }

    stream.use {
        var skipLf = false
        while (true) {
            runController.throwIfCancelled()
            val count = stream.read(buffer)
            if (count < 0) {
                if (dispatchPartialFrameAtEof) {
                    if (lineBytes.size() > 0) acceptLine()
                    dispatch()
                }
                break
            }
            if (count == 0) continue
            // Stamp a successful client body read, not a network packet, server time, or dispatch.
            val receivedAtNanos = nowNanos()
            var offset = 0
            while (offset < count) {
                runController.throwIfCancelled()
                if (skipLf) {
                    skipLf = false
                    if (buffer[offset] == LF) {
                        offset++
                        continue
                    }
                }
                val start = offset
                while (offset < count && buffer[offset] != CR && buffer[offset] != LF) offset++
                if (offset > start) {
                    lineBytes.write(buffer, start, offset - start)
                    lineReads += SseLineRead(lineBytes.size(), receivedAtNanos)
                }
                if (offset < count) {
                    skipLf = buffer[offset++] == CR
                    if (!acceptLine()) return
                }
            }
        }
    }
}

private data class SseLineRead(val endOffset: Int, val receivedAtNanos: Long)
private const val CR: Byte = 13
private const val LF: Byte = 10
