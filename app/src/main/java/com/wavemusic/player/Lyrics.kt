package com.wavemusic.player

data class Caption(val ms: Long, val text: String)

object Lyrics {
    private val timestamp = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
    private val offset = Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): List<Caption> {
        val shift = offset.find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val timed = mutableListOf<Caption>()
        for (line in raw.lineSequence()) {
            val value = timestamp.replace(line, "").trim()
            if (value.isEmpty()) continue
            for (m in timestamp.findAll(line)) {
                val (min, sec, part) = m.destructured
                val time = min.toLong() * 60000 + sec.toLong() * 1000 + part.padEnd(3, '0').toInt()
                timed.add(Caption((time - shift).coerceAtLeast(0L), value))
            }
        }
        if (timed.isNotEmpty()) return timed.sortedBy { it.ms }
        return raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("[") }
            .map { Caption(-1, it) }.toList()
    }
}
