package com.sajibsarder.ss_player

/** Pure-Kotlin external subtitle parsers (original code). */
object Subtitles {
    fun parse(text: String, fileName: String = ""): List<Cue> {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val cues = when (ext) {
            "ass", "ssa" -> parseAss(text)
            "vtt" -> parseVtt(text)
            "smi", "sami" -> parseSami(text)
            "sub" -> parseSub(text)
            "mpl2", "mpl" -> parseMpl2(text)
            "pjs" -> parsePjs(text)
            "txt" -> parseTmPlayer(text).ifEmpty { parseSrt(text) }
            else -> when {
                text.contains("[Events]") || text.contains("Dialogue:") -> parseAss(text)
                text.trimStart().startsWith("WEBVTT") -> parseVtt(text)
                text.contains("<SYNC", ignoreCase = true) -> parseSami(text)
                Regex("""(?m)^\{\d+\}\{\d+\}""").containsMatchIn(text) -> parseSub(text)
                Regex("""(?m)^\[\d+\]\[\d+\]""").containsMatchIn(text) -> parseMpl2(text)
                else -> parseSrt(text)
            }
        }
        return cues.filter { it.text.isNotBlank() && it.endMs > it.startMs }.sortedBy { it.startMs }
    }

    fun clean(s: String): String = s
        .replace(Regex("<[^>]+>"), "")
        .replace(Regex("\\{[^}]+}"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .trim()

    /** hh:mm:ss,mmm / mm:ss.mmm / hh:mm:ss */
    fun timestampMs(s: String): Long {
        val p = s.trim().replace(',', '.').split(":", ".")
        if (p.size < 2) return 0
        if (p.size == 2) return ((p[0].toLongOrNull() ?: 0) * 60 + (p[1].toLongOrNull() ?: 0)) * 1000
        val nums = p.map { it.toLongOrNull() ?: 0 }
        if (nums.size == 3 && s.count { it == ':' } == 1) {
            // mm:ss.mmm
            val frac = p[2].padEnd(3, '0').take(3).toLongOrNull() ?: 0
            return (nums[0] * 60 + nums[1]) * 1000 + frac
        }
        val frac = if (nums.size >= 4) p[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0 else 0
        return if (nums.size >= 4 || s.count { it == ':' } >= 2)
            ((nums[0] * 3600 + nums[1] * 60 + nums[2]) * 1000 + frac)
        else ((nums[0] * 60 + nums[1]) * 1000 + frac)
    }

    fun parseVtt(text: String): List<Cue> {
        val out = mutableListOf<Cue>()
        for (block in text.replace("\r\n", "\n").split("\n\n")) {
            val lines = block.lines().filter { it.isNotBlank() }
            val ti = lines.indexOfFirst { it.contains("-->") }
            if (ti < 0) continue
            val parts = lines[ti].split("-->")
            if (parts.size != 2) continue
            val end = parts[1].trim().split(" ").first()
            val body = clean(lines.drop(ti + 1).joinToString("\n"))
            if (body.isNotBlank()) out += Cue(timestampMs(parts[0]), timestampMs(end), body)
        }
        return out
    }

    fun parseSami(text: String): List<Cue> {
        val out = mutableListOf<Cue>()
        val re = Regex("""<SYNC\s+Start\s*=\s*(\d+)[^>]*>(.*?)(?=<SYNC\s+Start\s*=|</BODY>|$)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val matches = re.findAll(text).toList()
        for ((i, m) in matches.withIndex()) {
            val start = m.groupValues[1].toLongOrNull() ?: continue
            val body = clean(m.groupValues[2].replace(Regex("(?i)<br\\s*/?>"), "\n"))
            if (body.isBlank() || body == "&nbsp;") continue
            val end = matches.getOrNull(i + 1)?.groupValues?.get(1)?.toLongOrNull() ?: (start + 4000)
            out += Cue(start, end, body)
        }
        return out
    }

    /** MicroDVD {startFrame}{endFrame}text (25fps default, {DEFAULT} fps honored if present)
     *  and SubViewer [hh:mm:ss.cc]text blocks. */
    fun parseSub(text: String): List<Cue> {
        val out = mutableListOf<Cue>()
        var fps = 25.0
        val micro = Regex("""^\{(\d+)\}\{(\d+)\}(.*)$""")
        val viewer = Regex("""^\[(\d+:\d+:\d+[.,]\d+)\]\s*(.*)$""")
        var pendingStart: Long? = null; var pendingText = StringBuilder()
        fun flush(end: Long) {
            val st = pendingStart ?: return
            val body = clean(pendingText.toString().replace("|", "\n"))
            if (body.isNotBlank()) out += Cue(st, end, body)
            pendingStart = null; pendingText = StringBuilder()
        }
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.startsWith("{DEFAULT}")) {
                Regex("""fps[:=]\s*([\d.]+)""").find(line)?.groupValues?.get(1)?.toDoubleOrNull()?.let { fps = it }
                continue
            }
            val m = micro.find(line)
            if (m != null) {
                val s = (m.groupValues[1].toLong() * 1000 / fps).toLong()
                val e = (m.groupValues[2].toLong() * 1000 / fps).toLong()
                val body = clean(m.groupValues[3].replace("|", "\n"))
                if (body.isNotBlank()) out += Cue(s, e, body)
                continue
            }
            val v = viewer.find(line)
            if (v != null) {
                flush(timestampMs(v.groupValues[1]))
                pendingStart = timestampMs(v.groupValues[1])
                if (v.groupValues[2].isNotBlank()) pendingText.append(v.groupValues[2])
                continue
            }
            if (pendingStart != null && line.isNotBlank()) {
                if (pendingText.isNotEmpty()) pendingText.append("\n")
                pendingText.append(line)
            }
        }
        flush((pendingStart ?: 0) + 4000)
        return out
    }

    /** MPL2 [startDecisec][endDecisec]text */
    fun parseMpl2(text: String): List<Cue> {
        val out = mutableListOf<Cue>()
        val re = Regex("""^\[(\d+)\]\[(\d+)\](.*)$""")
        for (raw in text.lines()) {
            val m = re.find(raw.trim()) ?: continue
            val body = clean(m.groupValues[3].replace("|", "\n"))
            if (body.isNotBlank())
                out += Cue(m.groupValues[1].toLong() * 100, m.groupValues[2].toLong() * 100, body)
        }
        return out
    }

    /** PJS (Phoenix): startFrame,endFrame,"text" at 30fps. */
    fun parsePjs(text: String): List<Cue> {
        val out = mutableListOf<Cue>()
        val re = Regex("""^(\d+)\s*,\s*(\d+)\s*,\s*"(.*)"\s*$""")
        for (raw in text.lines()) {
            val m = re.find(raw.trim()) ?: continue
            val body = clean(m.groupValues[3].replace("[br]", "\n", ignoreCase = true))
            if (body.isNotBlank())
                out += Cue(m.groupValues[1].toLong() * 1000 / 30, m.groupValues[2].toLong() * 1000 / 30, body)
        }
        return out
    }

    /** TMPlayer: hh:mm:ss:hh:mm:ss:text  or  time=hh:mm:ss:text variants. */
    fun parseTmPlayer(text: String): List<Cue> {
        val out = mutableListOf<Cue>()
        val range = Regex("""^(\d+:\d+:\d+)\s*[-:]\s*(\d+:\d+:\d+)\s*[:=]\s*(.+)$""")
        val single = Regex("""^(?:time\s*=\s*)?(\d+:\d+:\d+)\s*[:=]\s*(.+)$""")
        var pendingStart: Long? = null; var pendingText = ""
        fun flush(end: Long) {
            val st = pendingStart ?: return
            if (pendingText.isNotBlank()) out += Cue(st, end, clean(pendingText))
            pendingStart = null; pendingText = ""
        }
        for (raw in text.lines()) {
            val line = raw.trim()
            val r = range.find(line)
            if (r != null) {
                flush(timestampMs(r.groupValues[1]))
                val body = clean(r.groupValues[3].replace("|", "\n"))
                if (body.isNotBlank())
                    out += Cue(timestampMs(r.groupValues[1]), timestampMs(r.groupValues[2]), body)
                continue
            }
            val s = single.find(line) ?: continue
            flush(timestampMs(s.groupValues[1]))
            pendingStart = timestampMs(s.groupValues[1]); pendingText = s.groupValues[2]
        }
        flush((pendingStart ?: 0) + 4000)
        return out
    }
}

/** Effective subtitle clock: delay shifts, speed scales. */
fun subtitleClockMs(positionMs: Long, delayMs: Long, speed: Float): Long =
    ((positionMs + delayMs) * speed.coerceIn(0.25f, 4f)).toLong()
