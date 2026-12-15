package io.github.soichi11208.zinna.ime

import android.content.Context
import android.util.Log

/**
 * 変換候補に絵文字を足す（てんし → 👼 😇、きんにく → 💪）。
 *
 * Mozc も絵文字を出すが、打った読みが辞書の読みと「ぴったり同じ」ときだけなので、
 * てんし では 😇（読みは てんしのわ）が出ない。ここでは同じ表（assets/emoji_readings.tsv）を
 * こちらで引き直して、次の3つで探す。
 *   ① 読みがぴったり同じ     てんし → 👼
 *   ② 変換候補のことばが同じ   天使  → 👼（「天使」というキーワードを持つ絵文字）
 *   ③ 読みの前の部分が同じ    てんし → 😇（てんしのわ）  ※3文字以上のときだけ
 * 読み込みは裏で1回だけ。読み込み中は何も出さない（打つのを待たせない）。
 */
object EmojiCandidates {

    internal class Table(
        val byReading: Map<String, List<String>>,
        val sortedReadings: Array<String>,
        val byKeyword: Map<String, List<String>>,
    )

    @Volatile
    private var table: Table? = null
    @Volatile
    private var loading = false

    fun preload(context: Context) {
        if (table != null || loading) return
        loading = true
        val app = context.applicationContext
        Thread {
            table = runCatching {
                app.assets.open(ASSET).bufferedReader().useLines { parse(it) }
            }.onFailure { Log.w(TAG, "no emoji table", it) }.getOrNull()
            loading = false
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    internal fun parse(lines: Sequence<String>): Table {
        val byReading = HashMap<String, MutableList<String>>(16_000)
        val byKeyword = HashMap<String, MutableList<String>>(8_000)
        for (line in lines) {
            val cols = line.split('\t')
            if (cols.size < 2 || cols[0].isEmpty()) continue
            val emoji = cols[0]
            for (r in cols[1].split(' ')) if (r.isNotEmpty()) byReading.getOrPut(r) { mutableListOf() }.add(emoji)
            if (cols.size >= 3) for (k in cols[2].split(' ')) {
                if (k.isNotEmpty()) byKeyword.getOrPut(k) { mutableListOf() }.add(emoji)
            }
        }
        return Table(byReading, byReading.keys.sorted().toTypedArray(), byKeyword)
    }

    /** 今の読みと、変換候補のことば（猫・寝子 など）に合う絵文字。 */
    fun lookup(reading: String, texts: List<String>): List<String> {
        val t = table ?: return emptyList()
        return find(t, reading, texts)
    }

    internal fun find(t: Table, reading: String, texts: List<String>): List<String> {
        if (reading.length < 2) return emptyList()
        val out = LinkedHashSet<String>()
        t.byReading[reading]?.let { out.addAll(it.take(MAX_EXACT)) }
        for (text in texts) {
            if (text.length >= 2) t.byKeyword[text]?.let { out.addAll(it.take(MAX_EXACT)) }
        }
        if (reading.length >= 3 && out.size < MAX) {
            // 並べた読みの中から、reading で始まるものを前から順に拾う（二分探索で始まりを見つける）
            var i = lowerBound(t.sortedReadings, reading)
            var seen = 0
            while (i < t.sortedReadings.size && seen < MAX_PREFIX_READINGS && out.size < MAX) {
                val key = t.sortedReadings[i]
                if (!key.startsWith(reading)) break
                if (key != reading) { t.byReading[key]?.let { out.addAll(it.take(2)) }; seen++ }
                i++
            }
        }
        return out.take(MAX)
    }

    private fun lowerBound(a: Array<String>, key: String): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (a[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private const val ASSET = "emoji_readings.tsv"
    private const val TAG = "EmojiCandidates"
    private const val MAX = 6
    private const val MAX_EXACT = 4
    private const val MAX_PREFIX_READINGS = 6
}
