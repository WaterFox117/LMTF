package app.listentogether.core.lyrics

import app.listentogether.core.LyricLine
import app.listentogether.core.LyricWord
import app.listentogether.core.Lyrics

/**
 * 解析 LRC / 网易云 YRC。支持一行多个时间标签、翻译行按时间合并。
 */
object LyricsParser {

    private val LRC_TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val YRC_LINE = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val YRC_WORD = Regex("""\((\d+),(\d+),\d+\)([^()]*)""")
    private val META_TAG = Regex("""^\[[a-zA-Z]+:.*]$""")

    fun parse(lrc: String?, translation: String? = null, yrc: String? = null): Lyrics {
        val translations = parseTranslation(translation)
        val lrcLines = parseLrc(lrc, translations)
        if (lrcLines.isNotEmpty()) {
            return Lyrics(lrcLines.sortedBy { it.timeMs }, synced = true)
        }
        val yrcLines = parseYrc(yrc, translations)
        if (yrcLines.isNotEmpty()) {
            return Lyrics(yrcLines.sortedBy { it.timeMs }, synced = true)
        }
        // 没有任何时间标签时，按纯文本显示（不滚动）
        val plain = (lrc ?: yrc ?: "").lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !META_TAG.matches(it) }
            .mapIndexed { index, s -> LyricLine(index * 4000L, s) }
            .toList()
        return Lyrics(plain, synced = plain.isNotEmpty())
    }

    private fun parseTranslation(text: String?): Map<Long, String> {
        if (text.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<Long, String>()
        text.lineSequence().forEach { line ->
            val matches = LRC_TAG.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val content = line.substring(matches.last().range.last + 1).trim()
            if (content.isEmpty()) return@forEach
            matches.forEach { m ->
                val ms = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                out.putIfAbsent(ms, content)
            }
        }
        return out
    }

    private fun parseLrc(text: String?, translations: Map<Long, String>): List<LyricLine> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<LyricLine>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || META_TAG.matches(line)) return@forEach
            val matches = LRC_TAG.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val content = line.substring(matches.last().range.last + 1).trim()
            if (content.isEmpty()) return@forEach
            matches.forEach { m ->
                val ms = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                out += LyricLine(ms, content, translations[ms].orEmpty())
            }
        }
        return out
    }

    private fun parseYrc(text: String?, translations: Map<Long, String>): List<LyricLine> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<LyricLine>()
        text.lineSequence().forEach { raw ->
            val m = YRC_LINE.find(raw.trim()) ?: return@forEach
            val start = m.groupValues[1].toLongOrNull() ?: return@forEach
            val body = m.groupValues[3]
            val words = ArrayList<LyricWord>()
            var textBuilder = StringBuilder()
            YRC_WORD.findAll(body).forEach { w ->
                val ws = w.groupValues[1].toLongOrNull() ?: 0L
                val wd = w.groupValues[2].toLongOrNull() ?: 0L
                val t = w.groupValues[3]
                words += LyricWord(ws, ws + wd, t)
                textBuilder.append(t)
            }
            val content = textBuilder.toString().trim()
            if (content.isEmpty()) return@forEach
            // YRC 的时间戳是绝对毫秒；个别接口返回的是相对值，这里按行首做兜底。
            val lineText = if (words.isNotEmpty() && words.first().startMs < start) content else content
            out += LyricLine(start, lineText, translations[start].orEmpty(), words)
        }
        return out
    }

    private fun toMs(min: String, sec: String, frac: String?): Long {
        val m = min.toLongOrNull() ?: 0L
        val s = sec.toLongOrNull() ?: 0L
        val f = when {
            frac.isNullOrEmpty() -> 0L
            frac.length == 1 -> frac.toLongOrNull()?.times(100) ?: 0L
            frac.length == 2 -> frac.toLongOrNull()?.times(10) ?: 0L
            else -> frac.take(3).toLongOrNull() ?: 0L
        }
        return m * 60_000L + s * 1000L + f
    }
}
