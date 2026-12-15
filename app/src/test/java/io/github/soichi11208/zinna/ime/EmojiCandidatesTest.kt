package io.github.soichi11208.zinna.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiCandidatesTest {
    // assets/emoji_readings.tsv と同じ形（絵文字 ⇥ 読み ⇥ キーワード）
    private val table = EmojiCandidates.parse(
        sequenceOf(
            "👼\tあかちゃんてんし えんじぇる てんし かお\tエンジェル 天使 顔",
            "😇\tえがお かお てんしのわ\t天使の輪 笑顔",
            "💪\tうで きんにく ちからこぶ\t筋肉 力こぶ",
            "🍦\tあいす そふとくりーむ\tアイス",
            "🍨\tあいすくりーむ\tアイスクリーム",
        )
    )

    @Test
    fun exactAndPrefixReading() {
        val r = EmojiCandidates.find(table, "てんし", emptyList())
        assertEquals("👼", r.first())     // 読みがぴったり
        assertTrue("😇" in r)             // てんしのわ の前の部分
    }

    @Test
    fun byConvertedWord() {
        assertTrue("👼" in EmojiCandidates.find(table, "てんしさま", listOf("天使")))
        assertEquals(listOf("💪"), EmojiCandidates.find(table, "きんにく", listOf("筋肉")))
    }

    @Test
    fun shortReadingsOnlyMatchExactly() {
        // 2文字の読みで前方一致すると、あい → あいす…と関係ない絵文字が出てしまう
        assertFalse("🍦" in EmojiCandidates.find(table, "あい", emptyList()))
        assertTrue("🍦" in EmojiCandidates.find(table, "あいす", emptyList()))
        assertTrue(EmojiCandidates.find(table, "あ", emptyList()).isEmpty())
        assertTrue(EmojiCandidates.find(table, "ねこ", listOf("猫")).isEmpty())
    }
}
