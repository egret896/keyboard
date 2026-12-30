package io.github.soichi11208.zinna.keyboard

import kotlin.math.abs
import kotlin.math.max

/**
 * 指のクセ（キーの真ん中から、いつもどれだけズレて押すか）を覚えて、当たり判定の境目をずらす。
 *
 *   見た目： [ あ ][ か ][ さ ]   ← 変わらない
 *   中身：   [あ ][  か ][ さ ]   ← 「か」の左寄りを押す人は、境目が左へ動く
 *
 * 覚えるのは、キーの場所ごとの「ズレの平均」と回数だけ。打った文字や順番は残さない。
 * Android の部品を使わない計算だけのクラスなので、そのままテストできる。
 */
class TapModel {

    /** キー1つぶんの場所（すき間も含めた、となりのキーとぴったり接する四角）。 */
    class Cell(val left: Float, val top: Float, val right: Float, val bottom: Float, val learns: Boolean) {
        val cx get() = (left + right) / 2f
        val cy get() = (top + bottom) / 2f
        val w get() = right - left
        val h get() = bottom - top
        fun contains(x: Float, y: Float) = x >= left && x <= right && y >= top && y <= bottom
    }

    /** ズレは、キーの幅・高さを 1 とした割合で持つ（キーの大きさを変えても使えるように）。 */
    private class Mean(var n: Int = 0, var x: Float = 0f, var y: Float = 0f)

    private class Sample(
        val surface: String, val index: Int, val ox: Float, val oy: Float,
        val x: Float, val y: Float, val direction: FlickDirection,
    )

    private val surfaces = LinkedHashMap<String, HashMap<Int, Mean>>()

    /** まだ覚えていない、直前の数回。すぐ ⌫ で消されたら捨てる。 */
    private val pending = ArrayDeque<Sample>()

    /** ⌫ で消したばかりの1回。すぐ隣のキーを打ち直したら「本当はそっちを押したかった」と数える。 */
    private var deleted: Sample? = null
    private var deletedAt = 0L
    private var deletedCount = 0

    /** 前に保存してから変わったか。 */
    var dirty = false
        private set

    val isEmpty: Boolean get() = surfaces.isEmpty()

    // ------------------------------------------------------------ 当たり判定

    /**
     * 押した位置のキーの番号を返す。[plain] はクセを考えないときのキー。
     * 何も覚えていなければ、必ず [plain] と同じになる。
     */
    fun resolve(surface: String, cells: List<Cell>, plain: Int, x: Float, y: Float): Int {
        val learned = surfaces[surface] ?: return plain
        val own = cells.getOrNull(plain) ?: return plain
        // キーボードの端の余白や、左右分割の真ん中は、いままでどおり
        if (!own.contains(x, y)) return plain
        // キーの真ん中は、何を覚えていても必ずそのキー（打てないキーを作らないため）
        if (abs(x - own.cx) <= own.w * ANCHOR && abs(y - own.cy) <= own.h * ANCHOR) return plain
        var best = plain
        var bestDistance = distance(own, learned[plain], x, y)
        for (i in cells.indices) {
            if (i == plain) continue
            val d = distance(cells[i], learned[i], x, y)
            if (d < bestDistance - 1e-4f) { best = i; bestDistance = d }
        }
        return best
    }

    /** クセのぶんだけ中心をずらしたキーからの遠さ。1 がちょうどキーの縁。 */
    private fun distance(c: Cell, m: Mean?, x: Float, y: Float): Float {
        val dx = (x - c.cx) / c.w - shift(m, m?.x)
        val dy = (y - c.cy) / c.h - shift(m, m?.y)
        return 2f * max(abs(dx), abs(dy))
    }

    /** はじめは動かさず、回数がたまるにつれて少しずつ効かせる。動く幅には上限がある。 */
    private fun shift(m: Mean?, mean: Float?): Float {
        if (m == null || mean == null) return 0f
        val trust = ((m.n - MIN_TAPS).toFloat() / (FULL_TAPS - MIN_TAPS)).coerceIn(0f, 1f)
        return (mean * trust).coerceIn(-MAX_SHIFT, MAX_SHIFT)
    }

    // ------------------------------------------------------------ 覚える

    /** 文字のキーを1回打った（[x],[y] は指を置いた位置）。 */
    fun onTap(
        surface: String, cells: List<Cell>, index: Int,
        x: Float, y: Float, direction: FlickDirection, now: Long,
    ) {
        val cell = cells.getOrNull(index) ?: return
        val miss = deleted
        val single = deletedCount == 1
        forgetDeleted()
        if (!cell.learns) return
        if (miss != null && single && now - deletedAt <= RETYPE_MS && miss.surface == surface &&
            miss.index != index && miss.direction == direction
        ) {
            // 「か」→ ⌫ → 「あ」のように、隣を同じ向きで打ち直した：前の1回は「あ」のつもりだった
            sample(surface, cell, index, miss.x, miss.y, direction)?.let(::learn)
        }
        val s = sample(surface, cell, index, x, y, direction) ?: return
        pending.addLast(s)
        while (pending.size > PENDING) learn(pending.removeFirst())
    }

    private fun sample(surface: String, c: Cell, index: Int, x: Float, y: Float, d: FlickDirection): Sample? {
        val ox = (x - c.cx) / c.w
        val oy = (y - c.cy) / c.h
        // キーから大きく外れたものは、クセではなく別のものとみて数えない
        if (abs(ox) > OUTLIER || abs(oy) > OUTLIER) return null
        return Sample(surface, index, ox, oy, x, y, d)
    }

    /** ⌫：直前の1回は打ち間違いだったとみて、覚えない。 */
    fun onBackspace(now: Long) {
        deletedCount++
        deleted = pending.removeLastOrNull()
        deletedAt = now
    }

    private fun forgetDeleted() { deleted = null; deletedCount = 0 }

    /** 全削除・パスワード欄など：待っているぶんを覚えずに捨てる。 */
    fun discardPending() { pending.clear(); forgetDeleted() }

    /** 入力が終わった：消されずに残ったぶんを覚える。 */
    fun flush() {
        while (pending.isNotEmpty()) learn(pending.removeFirst())
        forgetDeleted()
    }

    private fun learn(s: Sample) {
        val m = surfaces.getOrPut(s.surface) { HashMap() }.getOrPut(s.index) { Mean() }
        // 最近の打ち方を重く見る（持ち方が変わっても、だんだん追いつく）
        m.n = minOf(m.n + 1, WINDOW)
        m.x += (s.ox - m.x) / m.n
        m.y += (s.oy - m.y) / m.n
        dirty = true
    }

    // ------------------------------------------------------------ 保存

    fun clear() {
        surfaces.clear()
        discardPending()
        dirty = false
    }

    fun save(): String {
        dirty = false
        return surfaces.entries.joinToString("\n") { (surface, keys) ->
            keys.entries.joinToString("\n") { (i, m) -> "$surface\t$i\t${m.n}\t${m.x}\t${m.y}" }
        }
    }

    fun load(text: String) {
        clear()
        for (line in text.split('\n')) {
            val p = line.split('\t')
            if (p.size != 5) continue
            val i = p[1].toIntOrNull() ?: continue
            val n = p[2].toIntOrNull()?.takeIf { it > 0 } ?: continue
            val x = p[3].toFloatOrNull()?.takeIf { it.isFinite() } ?: continue
            val y = p[4].toFloatOrNull()?.takeIf { it.isFinite() } ?: continue
            surfaces.getOrPut(p[0]) { HashMap() }[i] = Mean(minOf(n, WINDOW), x, y)
        }
    }

    companion object {
        const val FILE = "tap_model.enc"

        /** この回数までは境目を動かさない。[FULL_TAPS] 回で全部効く。 */
        const val MIN_TAPS = 20
        const val FULL_TAPS = 60
        /** 平均に使う、だいたいの回数。 */
        private const val WINDOW = 300
        /** 動かす幅の上限（キーの幅・高さに対する割合）。 */
        const val MAX_SHIFT = 0.25f
        /** 真ん中から上下左右この割合まで（＝真ん中の半分）は、必ずそのキー。 */
        const val ANCHOR = 0.25f
        private const val OUTLIER = 0.9f
        private const val PENDING = 3
        private const val RETYPE_MS = 3000L

        /**
         * どの画面・どの形で覚えたクセか。配列、Fold の開閉、片手モードごとに分ける。
         * 左右分割では左右のキーの番号が違うので、左手と右手も自然に分かれる。
         * 配列を自分で書きかえたら、番号がずれるので別のものとして覚え直す。
         */
        fun surfaceId(layout: KeyboardLayout, wide: Boolean, oneHand: Int): String {
            val shape = layout.rows.joinToString("/") { r ->
                r.keys.joinToString(",") { "${it.center.label}:${it.weight}" }
            }.hashCode()
            return "${layout.id.filter { it != '\t' && it != '\n' }}|$shape|${if (wide) "wide" else "narrow"}|$oneHand"
        }
    }
}
