package com.stayaccountable.engine

import java.io.File

/**
 * Beta only: what the monitor saw, kept on the device to tune matching. One JSON object per line.
 * The newest screens are kept, in two files that together stay within [maxBytes].
 */
class TuningLog(private val directory: File, private val maxBytes: Long) {
    private val current = File(directory, "current.jsonl")
    private val previous = File(directory, "previous.jsonl")
    private val lastText = HashMap<String, Int>()

    @Synchronized
    fun record(at: Long, app: String, text: String, hits: List<String>, nodes: Int, millis: Long) {
        if (lastText.put(app, text.hashCode()) == text.hashCode()) return
        val line = buildString {
            append("{\"at\":").append(at).append(",\"app\":").quote(app)
            append(",\"nodes\":").append(nodes).append(",\"ms\":").append(millis)
            append(",\"hits\":[")
            hits.forEachIndexed { i, hit -> if (i > 0) append(','); quote(hit) }
            append("],\"text\":").quote(text).append("}\n")
        }.toByteArray()
        if (line.size > maxBytes / 2) return
        directory.mkdirs()
        if (current.length() + line.size > maxBytes / 2) {
            previous.delete()
            current.renameTo(previous)
        }
        current.appendBytes(line)
    }

    @Synchronized
    fun clear() {
        current.delete()
        previous.delete()
        lastText.clear()
    }

    private fun StringBuilder.quote(value: String): StringBuilder {
        append('"')
        for (c in value) {
            when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c == '\n' -> append("\\n")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        return append('"')
    }
}
