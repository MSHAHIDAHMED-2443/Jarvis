package com.shahid.jarvis.ai

/**
 * Incrementally extracts completed sentences from the "reply" field of a streaming JSON response
 * OR from a plain text stream, so TTS can begin speaking immediately on the first sentence.
 */
class StreamingSentenceExtractor(private val isJsonMode: Boolean) {

    private val rawBuffer = StringBuilder()
    private val decodedReply = StringBuilder()
    private var emittedUpTo = 0
    private var replyStartIndex = -1
    private var replyFinished = false

    /**
     * Appends a new streamed chunk and returns any newly completed sentences ready for TTS.
     */
    fun feed(chunk: String): List<String> {
        if (chunk.isEmpty()) return emptyList()
        rawBuffer.append(chunk)

        if (isJsonMode) {
            extractReplyFromJson()
        } else {
            decodedReply.append(chunk)
        }

        return pullReadySentences(flushRemainder = false)
    }

    /**
     * Flushes any trailing unspoken text once the stream completes.
     */
    fun finish(): List<String> {
        if (isJsonMode && !replyFinished) {
            extractReplyFromJson()
        }
        return pullReadySentences(flushRemainder = true)
    }

    fun fullReply(): String = decodedReply.toString().trim()

    fun fullRaw(): String = rawBuffer.toString()

    private fun extractReplyFromJson() {
        if (replyFinished) return
        val s = rawBuffer.toString()

        if (replyStartIndex < 0) {
            val match = REPLY_KEY_REGEX.find(s) ?: return
            replyStartIndex = match.range.last + 1
        }

        decodedReply.setLength(0)
        var i = replyStartIndex
        while (i < s.length) {
            val ch = s[i]
            if (ch == '"') {
                replyFinished = true
                break
            }
            if (ch == '\\') {
                if (i + 1 >= s.length) break // wait for next chunk
                val next = s[i + 1]
                when (next) {
                    '"' -> decodedReply.append('"')
                    '\\' -> decodedReply.append('\\')
                    '/' -> decodedReply.append('/')
                    'n' -> decodedReply.append(' ')
                    'r' -> decodedReply.append(' ')
                    't' -> decodedReply.append(' ')
                    'b', 'f' -> {}
                    'u' -> {
                        if (i + 5 >= s.length) break // wait for full \uXXXX
                        val hex = s.substring(i + 2, i + 6)
                        hex.toIntOrNull(16)?.let { decodedReply.append(it.toChar()) }
                        i += 4
                    }
                    else -> decodedReply.append(next)
                }
                i += 2
            } else {
                decodedReply.append(ch)
                i += 1
            }
        }
    }

    private fun pullReadySentences(flushRemainder: Boolean): List<String> {
        val text = decodedReply.toString()
        val ready = mutableListOf<String>()

        var cursor = emittedUpTo
        while (cursor < text.length) {
            val boundary = findSentenceBoundary(text, cursor)
            if (boundary >= 0) {
                val sentence = text.substring(cursor, boundary + 1).trim()
                if (sentence.isNotEmpty()) {
                    ready.add(sentence)
                }
                cursor = boundary + 1
                while (cursor < text.length && text[cursor].isWhitespace()) cursor++
                emittedUpTo = cursor
            } else {
                break
            }
        }

        if (flushRemainder && emittedUpTo < text.length) {
            val tail = text.substring(emittedUpTo).trim()
            if (tail.isNotEmpty()) {
                ready.add(tail)
            }
            emittedUpTo = text.length
        }

        return ready
    }

    private fun findSentenceBoundary(text: String, start: Int): Int {
        for (i in start until text.length) {
            val ch = text[i]
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                // Avoid splitting abbreviations/decimals like "3.5" or "7.30"
                val isDecimal = ch == '.' &&
                    i > 0 && text[i - 1].isDigit() &&
                    i + 1 < text.length && text[i + 1].isDigit()
                if (isDecimal) continue

                val hasSpaceAfter = i + 1 < text.length && text[i + 1].isWhitespace()
                val endsAtCompletedReply = replyFinished && i == text.lastIndex
                val longEnough = (i - start) >= 8 || endsAtCompletedReply
                if ((hasSpaceAfter && longEnough) || (ch == '\n' && longEnough) || endsAtCompletedReply) {
                    return i
                }
            }
        }
        return -1
    }

    companion object {
        private val REPLY_KEY_REGEX = Regex("\"(?:reply|spoken_reply)\"\\s*:\\s*\"")
    }
}
