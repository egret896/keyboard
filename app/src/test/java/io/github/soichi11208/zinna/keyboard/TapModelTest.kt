package io.github.soichi11208.zinna.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class TapModelTest {

    /** 100×100 のキーが 5列×4段。 */
    private val cells = List(20) { i ->
        val c = i % 5; val r = i / 5
        TapModel.Cell(c * 100f, r * 100f, c * 100f + 100f, r * 100f + 100f, learns = true)
    }
    private val s = "test"
    private fun plain(x: Float, y: Float) =
        (y / 100).toInt().coerceIn(0, 3) * 5 + (x / 100).toInt().coerceIn(0, 4)

    private fun TapModel.tap(i: Int, dx: Float, dy: Float = 0f, now: Long = 0, d: FlickDirection = FlickDirection.CENTER) =
        onTap(s, cells, i, cells[i].cx + dx, cells[i].cy + dy, d, now)
    private fun TapModel.hit(x: Float, y: Float) = resolve(s, cells, plain(x, y), x, y)

    @Test
    fun nothingLearnedMeansNothingChanges() {
        val m = TapModel()
        for (x in 1..499 step 7) for (y in 1..399 step 7)
            assertEquals(plain(x.toFloat(), y.toFloat()), m.hit(x.toFloat(), y.toFloat()))
    }

    @Test
    fun boundaryMovesOnlyAfterEnoughTaps() {
        val m = TapModel()
        // キー7（左端 200、中心 250）の左寄りをいつも押す人。190 は見た目では左隣のキー6
        repeat(TapModel.MIN_TAPS) { m.tap(7, -30f) }
        m.flush()
        assertEquals(6, m.hit(190f, 150f))
        repeat(TapModel.FULL_TAPS) { m.tap(7, -30f) }
        m.flush()
        assertEquals(7, m.hit(190f, 150f))
        assertEquals(6, m.hit(180f, 150f))
    }

    @Test
    fun centreOfEveryKeyAlwaysStaysItsOwn() {
        val r = Random(1)
        repeat(30) {
            val m = TapModel()
            for (i in cells.indices) {
                val dx = r.nextInt(170) - 85f; val dy = r.nextInt(170) - 85f
                repeat(100) { m.tap(i, dx, dy) }
            }
            m.flush()
            for (i in cells.indices) for (dx in -25..25 step 5) for (dy in -25..25 step 5)
                assertEquals(i, m.hit(cells[i].cx + dx, cells[i].cy + dy))
        }
    }

    @Test
    fun deletedTapIsNotLearned() {
        val m = TapModel()
        repeat(200) { m.tap(7, -40f); m.onBackspace(0) }
        m.flush()
        assertFalse(m.dirty)
    }

    @Test
    fun retypingTheNeighbourCountsForTheNeighbour() {
        val m = TapModel()
        // キー7 のつもりで 190（キー6の右端）を押す → ⌫ → キー7 を打ち直す
        repeat(100) {
            m.onTap(s, cells, 6, 190f, 150f, FlickDirection.LEFT, 0)
            m.onBackspace(100)
            m.tap(7, 0f, now = 500, d = FlickDirection.LEFT)
        }
        m.flush()
        assertEquals(7, m.hit(190f, 150f))
        // フリックの向きが違えば、別の文字に書き直しただけとみる
        val other = TapModel()
        repeat(100) {
            other.onTap(s, cells, 6, 190f, 150f, FlickDirection.LEFT, 0)
            other.onBackspace(100)
            other.tap(7, 0f, now = 500, d = FlickDirection.UP)
        }
        other.flush()
        assertEquals(6, other.hit(190f, 150f))
    }

    @Test
    fun survivesSaveAndLoad() {
        val m = TapModel()
        repeat(100) { m.tap(7, -30f) }
        m.flush()
        assertTrue(m.dirty)
        val copy = TapModel().apply { load(m.save()) }
        assertEquals(7, copy.hit(190f, 150f))
        assertFalse(m.dirty)
        TapModel().load("こわれた\tデータ\n\n1\t2")
    }

    /** 自分で決めた結果から覚えるので、暴走しないこと・ちゃんと減ることを、まねた指で確かめる。 */
    private fun missRate(biasX: Float, biasY: Float, adapt: Boolean, seed: Long): Double {
        val r = Random(seed)
        val m = TapModel()
        var miss = 0; val total = 20000
        repeat(total) { n ->
            val want = r.nextInt(20)
            val x = (cells[want].cx + biasX + r.nextGaussian().toFloat() * 22f).coerceIn(0f, 499f)
            val y = (cells[want].cy + biasY + r.nextGaussian().toFloat() * 22f).coerceIn(0f, 399f)
            val got = if (adapt) m.hit(x, y) else plain(x, y)
            if (got != want) miss++
            m.onTap(s, cells, got, x, y, FlickDirection.CENTER, n * 1000L)
            // 間違いに気づいて直すのは、半分だけとする
            if (got != want && r.nextBoolean()) {
                m.onBackspace(n * 1000L + 300)
                m.tap(want, biasX, biasY, n * 1000L + 600)
            }
        }
        return miss.toDouble() / total
    }

    @Test
    fun simulatedFingerMissesLess() {
        val before = missRate(15f, 15f, false, 3); val after = missRate(15f, 15f, true, 3)
        println("ズレあり: $before -> $after")
        assertTrue("$before -> $after", after < before * 0.75)
        val b0 = missRate(0f, 0f, false, 4); val a0 = missRate(0f, 0f, true, 4)
        println("ズレなし: $b0 -> $a0")
        assertTrue("$b0 -> $a0", a0 < b0 * 1.1)
    }

    @Test
    fun foldShapesAreSeparate() {
        val key = KeySpec(center = KeyOutput("あ", KeyAction.Input("1")))
        val l = KeyboardLayout("k", "k", rows = listOf(KeyRow(List(5) { key })))
        val ids = setOf(
            TapModel.surfaceId(l, false, 0), TapModel.surfaceId(l, true, 0),
            TapModel.surfaceId(l, false, 1), TapModel.surfaceId(SplitLayout.split(l), true, 0),
        )
        assertEquals(4, ids.size)
    }
}
